package agristock

import cask.*
import ujson.*
import java.time.{LocalDate, YearMonth}
import scala.util.Try

object Main extends cask.MainRoutes {
  private val jsonHeaders = Seq("Content-Type" -> "application/json; charset=utf-8")

  private def json(v: Value) =
    cask.Response(ujson.write(v), headers = jsonHeaders)

  private def error(message: String, status: Int = 400) =
    cask.Response(ujson.write(Obj("error" -> message)), statusCode = status, headers = jsonHeaders)

  private def read(req: cask.Request): Either[String, Value] =
    Try(ujson.read(req.text())).toEither.left.map(_ => "Format JSON tidak valid.")

  private def str(d: Value, key: String, default: String = ""): String =
    d.obj.get(key).flatMap(_.strOpt).getOrElse(default).trim

  private def num(d: Value, key: String, default: Double = 0.0): Double =
    d.obj.get(key).flatMap(_.numOpt).getOrElse(default)

  private def longVal(d: Value, key: String): Long =
    num(d, key).toLong

  private def date(d: Value): Either[String, String] =
    DateService.validate(str(d, "date", LocalDate.now().toString))

  private def safeDate(d: Value)(f: String => cask.Response[String]): cask.Response[String] =
    date(d).fold(error(_), f)

  private def currentUser(req: cask.Request): Option[User] =
    req.cookies.get("token").map(_.value).flatMap(Database.findUserByToken)

  private def auth(req: cask.Request)(f: User => cask.Response[String]): cask.Response[String] =
    currentUser(req) match {
      case Some(user) => f(user)
      case None       => error("Sesi berakhir. Silakan login kembali.", 401)
    }

  private def productStock(userId: Long, productId: Long, harvests: List[Harvest], sales: List[Sale]): Double =
    InventoryService.stock(productId, harvests, sales)

  private def productJson(p: Product, stockVal: Double, isLowStock: Boolean): Obj =
    Obj(
      "id" -> p.id,
      "name" -> p.name,
      "category" -> p.category,
      "unit" -> p.unit,
      "pricePerKg" -> p.pricePerKg,
      "minStock" -> p.minStock,
      "stock" -> stockVal,
      "lowStock" -> isLowStock
    )

  private def harvestJson(h: Harvest, productMap: Map[Long, Product]): Obj =
    Obj(
      "id" -> h.id,
      "productId" -> h.productId,
      "productName" -> productMap.get(h.productId).map(_.name).getOrElse("-"),
      "date" -> h.date,
      "quantityKg" -> h.quantityKg,
      "note" -> h.note
    )

  private def saleJson(s: Sale, productMap: Map[Long, Product]): Obj =
    Obj(
      "id" -> s.id,
      "productId" -> s.productId,
      "productName" -> productMap.get(s.productId).map(_.name).getOrElse("-"),
      "date" -> s.date,
      "quantityKg" -> s.quantityKg,
      "unitPrice" -> s.unitPrice,
      "totalPrice" -> s.totalPrice
    )

  private def costJson(c: Cost): Obj =
    Obj(
      "id" -> c.id,
      "date" -> c.date,
      "need" -> c.need,
      "category" -> c.category,
      "amount" -> c.amount,
      "note" -> c.note
    )

  @cask.get("/")
  def index() =
    cask.Response(
      new String(getClass.getResourceAsStream("/index.html").readAllBytes, "UTF-8"),
      headers = Seq("Content-Type" -> "text/html; charset=utf-8")
    )

  @cask.get("/app.css")
  def css() =
    cask.Response(
      new String(getClass.getResourceAsStream("/app.css").readAllBytes, "UTF-8"),
      headers = Seq("Content-Type" -> "text/css; charset=utf-8")
    )

  @cask.get("/app.js")
  def js() =
    cask.Response(
      new String(getClass.getResourceAsStream("/app.js").readAllBytes, "UTF-8"),
      headers = Seq("Content-Type" -> "application/javascript; charset=utf-8")
    )

  @cask.post("/api/register")
  def register(req: cask.Request) = {
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val u = str(d, "username")
        val p = str(d, "password")
        val name = str(d, "displayName", u)
        Database.registerUser(u, p, name) match {
          case Left(msg) => error(msg)
          case Right(user) =>
            val sess = Database.createSession(user.id)
            cask.Response(
              ujson.write(Obj("message" -> "Registrasi berhasil", "username" -> user.username, "displayName" -> user.displayName)),
              headers = jsonHeaders :+ ("Set-Cookie" -> s"token=${sess.token}; HttpOnly; Path=/; SameSite=Lax")
            )
        }
    }
  }

  @cask.post("/api/login")
  def login(req: cask.Request) = {
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val u = str(d, "username")
        val p = str(d, "password")
        Database.authenticateUser(u, p) match {
          case Some(user) =>
            val sess = Database.createSession(user.id)
            cask.Response(
              ujson.write(Obj("message" -> "Login berhasil", "username" -> user.username, "displayName" -> user.displayName)),
              headers = jsonHeaders :+ ("Set-Cookie" -> s"token=${sess.token}; HttpOnly; Path=/; SameSite=Lax")
            )
          case None => error("Username atau password salah.", 401)
        }
    }
  }

  @cask.post("/api/logout")
  def logout(req: cask.Request) = {
    req.cookies.get("token").foreach(c => Database.deleteSession(c.value))
    cask.Response(
      ujson.write(Obj("message" -> "Logout")),
      headers = jsonHeaders :+ ("Set-Cookie" -> "token=; Max-Age=0; Path=/; HttpOnly; SameSite=Lax")
    )
  }

  @cask.get("/api/session")
  def session(req: cask.Request) =
    currentUser(req) match {
      case Some(user) => json(Obj("authenticated" -> true, "username" -> user.username, "displayName" -> user.displayName))
      case None       => error("Belum login", 401)
    }

  @cask.get("/api/dashboard/:year/:month")
  def dashboard(year: Int, month: String, req: cask.Request) = auth(req) { user =>
    val normalizedMonth = if (month.length == 1) "0" + month else month
    Try(YearMonth.parse(f"$year%04d-$normalizedMonth")).toOption match {
      case None => error("Periode bulan atau tahun tidak valid.")
      case Some(selected) =>
        val monthKey = selected.toString
        val endDate = selected.atEndOfMonth().toString
        val productsList = Database.listProducts(user.id)
        val harvestsAsc = Database.listHarvestsAsc(user.id)
        val salesAsc = Database.listSalesAsc(user.id)
        val costsAsc = Database.listCostsAsc(user.id)

        val monthHarvests = harvestsAsc.filter(_.date.startsWith(monthKey))
        val monthSales = salesAsc.filter(_.date.startsWith(monthKey))
        val monthCosts = costsAsc.filter(_.date.startsWith(monthKey))

        val stockAtMonthEnd = productsList.map { p =>
          val hUntil = harvestsAsc.filter(h => h.productId == p.id && h.date <= endDate)
          val sUntil = salesAsc.filter(s => s.productId == p.id && s.date <= endDate)
          productStock(user.id, p.id, hUntil, sUntil)
        }.sum

        val revenue = ReportService.revenueForPeriod(salesAsc, monthKey)
        val netRevenue = revenue - ReportService.totalCost(monthCosts)
        val annualRevenue = (1 to 12).map { m =>
          val key = f"$year%04d-$m%02d"
          val amount = ReportService.revenueForPeriod(salesAsc, key)
          Obj("month" -> m, "revenue" -> amount)
        }

        json(Obj(
          "year" -> year,
          "month" -> monthKey,
          "productCount" -> productsList.size,
          "stock" -> stockAtMonthEnd,
          "harvest" -> ReportService.totalHarvest(monthHarvests),
          "sold" -> ReportService.totalSales(monthSales),
          "revenue" -> revenue,
          "netRevenue" -> netRevenue,
          "annualRevenue" -> Arr.from(annualRevenue)
        ))
    }
  }

  @cask.get("/api/products")
  def products(req: cask.Request) = auth(req) { user =>
    val productsList = Database.listProducts(user.id)
    val harvestsAsc = Database.listHarvestsAsc(user.id)
    val salesAsc = Database.listSalesAsc(user.id)
    val stockByProduct = productsList.map(p => p.id -> productStock(user.id, p.id, harvestsAsc, salesAsc)).toMap

    // HOF: selectProducts menerima lambda untuk memilih produk yang stoknya rendah.
    val lowStockIds = ReportService.selectProducts(
      productsList,
      product => stockByProduct.getOrElse(product.id, 0.0) <= product.minStock
    ).map(_.id).toSet

    json(Arr.from(productsList.map { product =>
      val st = stockByProduct.getOrElse(product.id, 0.0)
      productJson(product, st, lowStockIds.contains(product.id))
    }))
  }

  @cask.post("/api/products")
  def addProduct(req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val n = str(d, "name")
        val cat = str(d, "category", "Sayuran")
        val price = num(d, "pricePerKg")
        val min = num(d, "minStock", 5)
        ProductService.validate(n, cat, price, min).fold(
          error(_),
          _ => {
            val created = Database.createProduct(user.id, n, cat, "kg", price, min)
            json(productJson(created, 0.0, 0.0 <= created.minStock))
          }
        )
    }
  }

  @cask.put("/api/products/:id")
  def updateProduct(id: Long, req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        Database.findProduct(user.id, id) match {
          case None => error("Produk tidak ditemukan.")
          case Some(old) =>
            val n = str(d, "name")
            val cat = str(d, "category")
            val price = num(d, "pricePerKg")
            val min = num(d, "minStock", old.minStock)
            ProductService.validate(n, cat, price, min).fold(
              error(_),
              _ => Database.updateProduct(user.id, id, n, cat, price, min) match {
                case None => error("Produk tidak ditemukan.")
                case Some(updated) =>
                  val st = productStock(user.id, id, Database.listHarvestsAsc(user.id), Database.listSalesAsc(user.id))
                  json(productJson(updated, st, st <= updated.minStock))
              }
            )
        }
    }
  }

  @cask.delete("/api/products/:id")
  def deleteProduct(id: Long, req: cask.Request) = auth(req) { user =>
    Database.deleteProduct(user.id, id).fold(
      error(_),
      _ => json(Obj("message" -> "Produk dihapus."))
    )
  }

  @cask.get("/api/harvests")
  def harvests(req: cask.Request) = auth(req) { user =>
    val productMap = Database.listProducts(user.id).map(p => p.id -> p).toMap
    val list = Database.listHarvests(user.id).map(harvestJson(_, productMap))
    json(Arr.from(list))
  }

  @cask.post("/api/harvests")
  def addHarvest(req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val pid = longVal(d, "productId")
        val q = num(d, "quantityKg")
        InventoryService.validateQuantity(q).fold(
          error(_),
          _ => safeDate(d) { dt =>
            Database.createHarvest(user.id, pid, dt, q, str(d, "note")) match {
              case Left(msg) => error(msg)
              case Right(created) =>
                val productMap = Database.listProducts(user.id).map(p => p.id -> p).toMap
                json(harvestJson(created, productMap))
            }
          }
        )
    }
  }

  @cask.put("/api/harvests/:id")
  def updateHarvest(id: Long, req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val pid = longVal(d, "productId")
        val q = num(d, "quantityKg")
        InventoryService.validateQuantity(q).fold(
          error(_),
          _ => safeDate(d) { dt =>
            Database.updateHarvest(user.id, id, pid, dt, q, str(d, "note")) match {
              case Left(msg) => error(msg)
              case Right(updated) =>
                val productMap = Database.listProducts(user.id).map(p => p.id -> p).toMap
                json(harvestJson(updated, productMap))
            }
          }
        )
    }
  }

  @cask.delete("/api/harvests/:id")
  def deleteHarvest(id: Long, req: cask.Request) = auth(req) { user =>
    Database.deleteHarvest(user.id, id).fold(
      error(_),
      _ => json(Obj("message" -> "Data panen dihapus."))
    )
  }

  @cask.get("/api/sales")
  def sales(req: cask.Request) = auth(req) { user =>
    val productMap = Database.listProducts(user.id).map(p => p.id -> p).toMap
    val list = Database.listSales(user.id).map(saleJson(_, productMap))
    json(Arr.from(list))
  }

  @cask.post("/api/sales")
  def addSale(req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val pid = longVal(d, "productId")
        val q = num(d, "quantityKg")
        safeDate(d) { dt =>
          Database.saveSale(user.id, None, pid, dt, q) match {
            case Left(msg) => error(msg)
            case Right(created) =>
              val productMap = Database.listProducts(user.id).map(p => p.id -> p).toMap
              json(saleJson(created, productMap))
          }
        }
    }
  }

  @cask.put("/api/sales/:id")
  def updateSale(id: Long, req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val pid = longVal(d, "productId")
        val q = num(d, "quantityKg")
        safeDate(d) { dt =>
          Database.saveSale(user.id, Some(id), pid, dt, q) match {
            case Left(msg) => error(msg)
            case Right(updated) =>
              val productMap = Database.listProducts(user.id).map(p => p.id -> p).toMap
              json(saleJson(updated, productMap))
          }
        }
    }
  }

  @cask.delete("/api/sales/:id")
  def deleteSale(id: Long, req: cask.Request) = auth(req) { user =>
    Database.deleteSale(user.id, id).fold(
      error(_),
      _ => json(Obj("message" -> "Transaksi dihapus dan stok dihitung ulang."))
    )
  }

  @cask.get("/api/costs")
  def costs(req: cask.Request) = auth(req) { user =>
    json(Arr.from(Database.listCosts(user.id).map(costJson)))
  }

  @cask.post("/api/costs")
  def addCost(req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val need = str(d, "need")
        val cat = str(d, "category")
        val amount = num(d, "amount")
        CostService.validate(need, cat, amount).fold(
          error(_),
          _ => safeDate(d) { dt =>
            val created = Database.createCost(user.id, dt, need, cat, amount, str(d, "note"))
            json(costJson(created))
          }
        )
    }
  }

  @cask.put("/api/costs/:id")
  def updateCost(id: Long, req: cask.Request) = auth(req) { user =>
    read(req) match {
      case Left(err) => error(err)
      case Right(d) =>
        val need = str(d, "need")
        val cat = str(d, "category")
        val amount = num(d, "amount")
        CostService.validate(need, cat, amount).fold(
          error(_),
          _ => safeDate(d) { dt =>
            Database.updateCost(user.id, id, dt, need, cat, amount, str(d, "note")) match {
              case None          => error("Biaya tidak ditemukan.")
              case Some(updated) => json(costJson(updated))
            }
          }
        )
    }
  }

  @cask.delete("/api/costs/:id")
  def deleteCost(id: Long, req: cask.Request) = auth(req) { user =>
    Database.deleteCost(user.id, id).fold(
      error(_),
      _ => json(Obj("message" -> "Biaya dihapus."))
    )
  }

  @cask.get("/api/movements")
  def movements(req: cask.Request) = auth(req) { user =>
    val productMap = Database.listProducts(user.id).map(p => p.id -> p.name).toMap
    val h = Database.listHarvestsAsc(user.id).map { x =>
      (x.date, x.id, "Panen", productMap.getOrElse(x.productId, "-"), x.quantityKg, "Masuk")
    }
    val s = Database.listSalesAsc(user.id).map { x =>
      (x.date, x.id, "Penjualan", productMap.getOrElse(x.productId, "-"), -x.quantityKg, "Keluar")
    }
    val all = (h ++ s).sortBy(_._1).reverse.map { (dt, id, kind, name, q, flow) =>
      Obj("date" -> dt, "id" -> id, "type" -> kind, "product" -> name, "quantity" -> q, "flow" -> flow)
    }
    json(Arr.from(all))
  }

  @cask.get("/api/reports")
  def reports(req: cask.Request) = auth(req) { user =>
    val productsList = Database.listProducts(user.id)
    val harvestsAsc = Database.listHarvestsAsc(user.id)
    val salesAsc = Database.listSalesAsc(user.id)
    val costsAsc = Database.listCostsAsc(user.id)

    val productRows = productsList.map { p =>
      val pHarvests = harvestsAsc.filter(_.productId == p.id)
      val pSales = salesAsc.filter(_.productId == p.id)
      Obj(
        "id" -> p.id,
        "name" -> p.name,
        "stock" -> productStock(user.id, p.id, harvestsAsc, salesAsc),
        "harvest" -> ReportService.totalHarvest(pHarvests),
        "sold" -> ReportService.totalSales(pSales),
        "revenue" -> ReportService.revenue(pSales)
      )
    }

    val totalRev = ReportService.revenue(salesAsc)
    val totalCst = ReportService.totalCost(costsAsc)

    json(Obj(
      "products" -> Arr.from(productRows),
      "revenue" -> totalRev,
      "cost" -> totalCst,
      "profit" -> (totalRev - totalCst)
    ))
  }

  initialize()
}