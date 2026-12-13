package models

import at.favre.lib.crypto.bcrypt.BCrypt
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}
import services.{InventoryService, ValidationService}

import java.nio.file.{Files, Paths}
import java.sql.{Connection, ResultSet, Timestamp}
import java.time.{Instant, LocalDate}
import java.time.temporal.ChronoUnit
import java.util.UUID
import scala.collection.mutable.ListBuffer
import scala.io.Source
import scala.util.Using

object Database:
  private lazy val dataSource: HikariDataSource =
    val dbUrl = resolveDatabaseUrl()
    val jdbcUrl = normalizeJdbcUrl(dbUrl)
    val config = new HikariConfig()
    config.setJdbcUrl(jdbcUrl)
    config.setMaximumPoolSize(8)
    config.setMinimumIdle(1)
    config.setConnectionTimeout(15000)
    new HikariDataSource(config)

  private def resolveDatabaseUrl(): String =
    val envVal = sys.env.get("DATABASE_URL").orElse(sys.env.get("NEON_DATABASE_URL")).filter(_.nonEmpty)
    envVal.getOrElse {
      val envPath = Paths.get(".env")
      if Files.exists(envPath) then
        val lines = Files.readAllLines(envPath)
        var found = ""
        lines.forEach { line =>
          val trimmed = line.trim
          if trimmed.startsWith("DATABASE_URL=") then
            found = trimmed.stripPrefix("DATABASE_URL=").trim.stripPrefix("\"").stripSuffix("\"")
          else if found.isEmpty && trimmed.startsWith("NEON_DATABASE_URL=") then
            found = trimmed.stripPrefix("NEON_DATABASE_URL=").trim.stripPrefix("\"").stripSuffix("\"")
        }
        if found.nonEmpty then found
        else throw new RuntimeException("DATABASE_URL / NEON_DATABASE_URL tidak ditemukan di .env")
      else
        throw new RuntimeException("Variabel environment DATABASE_URL tidak ditemukan")
    }

  private def normalizeJdbcUrl(raw: String): String =
    if raw.startsWith("jdbc:") then raw
    else if raw.startsWith("postgresql://") || raw.startsWith("postgres://") then
      val uri = new java.net.URI(raw.replaceFirst("^postgres://", "postgresql://"))
      val userInfo = Option(uri.getUserInfo).getOrElse("")
      val parts = userInfo.split(":", 2)
      val user = if parts.nonEmpty then parts(0) else ""
      val pass = if parts.length > 1 then parts(1) else ""
      val host = uri.getHost
      val port = if uri.getPort == -1 then 5432 else uri.getPort
      val path = Option(uri.getPath).getOrElse("/neondb")
      val query = Option(uri.getQuery).map("&" + _).getOrElse("&sslmode=require")
      s"jdbc:postgresql://$host:$port$path?user=$user&password=$pass$query"
    else raw

  private def hashPassword(plain: String): String =
    BCrypt.withDefaults().hashToString(10, plain.toCharArray)

  private def verifyPassword(plain: String, hash: String): Boolean =
    if hash == null || hash.isEmpty then false
    else BCrypt.verifyer().verify(plain.toCharArray, hash.toCharArray).verified

  def withConnection[T](block: Connection => T): T =
    Using.resource(dataSource.getConnection)(block)

  def init(): Unit =
    withConnection { conn =>
      val schemaPath = Paths.get("schema.sql")
      val sqlText =
        if Files.exists(schemaPath) then Files.readString(schemaPath)
        else Using.resource(Source.fromResource("schema.sql"))(_.mkString)

      Using.resource(conn.createStatement()) { stmt =>
        sqlText.split(";").map(_.trim).filter(_.nonEmpty).foreach { statement =>
          stmt.execute(statement)
        }
        stmt.execute("ALTER TABLE users ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE")
        stmt.execute("UPDATE users SET is_active = TRUE WHERE is_active IS NULL")
        stmt.execute("ALTER TABLE products ADD COLUMN IF NOT EXISTS date VARCHAR(20) NOT NULL DEFAULT ''")
      }
      ensureDefaultAdmin(conn)
    }

  private def ensureDefaultAdmin(conn: Connection): Unit =
    val checkSql = "SELECT COUNT(*) FROM users WHERE role = 'admin'"
    val adminCount = Using.resource(conn.prepareStatement(checkSql)) { ps =>
      Using.resource(ps.executeQuery()) { rs =>
        if rs.next() then rs.getInt(1) else 0
      }
    }
    if adminCount == 0 then
      val defaultEmail = sys.env.getOrElse("ADMIN_DEFAULT_EMAIL", "admin@agristock.id").trim.toLowerCase
      val defaultPass  = sys.env.getOrElse("ADMIN_DEFAULT_PASSWORD", "admin12345")
      val hash = hashPassword(defaultPass)
      val insertSql =
        """INSERT INTO users (email, username, display_name, password_hash, role, is_active)
          |VALUES (?, ?, 'Administrator AgriStock', ?, 'admin', TRUE)
          |ON CONFLICT (username) DO UPDATE SET role = 'admin', email = EXCLUDED.email, is_active = TRUE""".stripMargin
      Using.resource(conn.prepareStatement(insertSql)) { ps =>
        ps.setString(1, defaultEmail)
        ps.setString(2, defaultEmail)
        ps.setString(3, hash)
        ps.executeUpdate()
      }

  def registerUser(rawEmail: String, displayName: String, password: String): Either[String, AuthResponse] =
    val cleanEmail = rawEmail.trim.toLowerCase
    val cleanName  = Option(displayName).map(_.trim).getOrElse("")
    if cleanName.isEmpty then
      Left("Nama usaha wajib diisi.")
    else if !ValidationService.isValidEmail(cleanEmail) then
      Left("Format email tidak valid.")
    else if password == null || password.length < 8 then
      Left("Password minimal 8 karakter.")
    else
      withConnection { conn =>
        val existsSql = "SELECT id FROM users WHERE LOWER(email) = ? OR LOWER(username) = ?"
        val exists = Using.resource(conn.prepareStatement(existsSql)) { ps =>
          ps.setString(1, cleanEmail)
          ps.setString(2, cleanEmail)
          Using.resource(ps.executeQuery())(_.next())
        }
        if exists then Left("Email sudah terdaftar.")
        else
          val hash = hashPassword(password)
          val insertSql =
            """INSERT INTO users (email, username, display_name, password_hash, role, is_active)
              |VALUES (?, ?, ?, ?, 'member', TRUE)
              |RETURNING id, COALESCE(email, username) AS email, username, display_name, role, is_active, created_at""".stripMargin
          val user = Using.resource(conn.prepareStatement(insertSql)) { ps =>
            ps.setString(1, cleanEmail)
            ps.setString(2, cleanEmail)
            ps.setString(3, cleanName)
            ps.setString(4, hash)
            Using.resource(ps.executeQuery()) { rs =>
              rs.next()
              mapUser(rs)
            }
          }
          val token = createSession(conn, user.id)
          Right(AuthResponse(token, user))
      }

  def loginUser(identifier: String, password: String): Either[String, AuthResponse] =
    val cleanId = identifier.trim.toLowerCase
    if cleanId.isEmpty || password == null || password.length < 8 then
      Left("Email tidak valid atau password minimal 8 karakter.")
    else
      withConnection { conn =>
        val sql =
          """SELECT id, COALESCE(email, username) AS email, username, display_name, password_hash, role, is_active, created_at
            |FROM users
            |WHERE LOWER(email) = ? OR LOWER(username) = ?""".stripMargin
        Using.resource(conn.prepareStatement(sql)) { ps =>
          ps.setString(1, cleanId)
          ps.setString(2, cleanId)
          Using.resource(ps.executeQuery()) { rs =>
            if !rs.next() then Left("Email atau password salah.")
            else
              val active = try rs.getBoolean("is_active") catch case _: Exception => true
              val hash   = rs.getString("password_hash")
              if !verifyPassword(password, hash) then Left("Email atau password salah.")
              else if !active then Left("Akun ini sedang dinonaktifkan oleh admin.")
              else
                val user  = mapUser(rs)
                val token = createSession(conn, user.id)
                Right(AuthResponse(token, user))
          }
        }
      }

  private def createSession(conn: Connection, userId: Long): String =
    val token     = UUID.randomUUID().toString.replace("-", "") + UUID.randomUUID().toString.replace("-", "")
    val expiresAt = Timestamp.from(Instant.now().plus(7, ChronoUnit.DAYS))
    val sql       = "INSERT INTO sessions (token, user_id, expires_at) VALUES (?, ?, ?)"
    Using.resource(conn.prepareStatement(sql)) { ps =>
      ps.setString(1, token)
      ps.setLong(2, userId)
      ps.setTimestamp(3, expiresAt)
      ps.executeUpdate()
    }
    token

  def getUserByToken(token: String): Option[User] =
    if token == null || token.trim.isEmpty then None
    else
      withConnection { conn =>
        val sql =
          """SELECT u.id, COALESCE(u.email, u.username) AS email, u.username, u.display_name, u.role, u.is_active, u.created_at
            |FROM sessions s
            |JOIN users u ON u.id = s.user_id
            |WHERE s.token = ? AND s.expires_at > NOW() AND u.is_active = TRUE""".stripMargin
        Using.resource(conn.prepareStatement(sql)) { ps =>
          ps.setString(1, token.trim)
          Using.resource(ps.executeQuery()) { rs =>
            if rs.next() then Some(mapUser(rs)) else None
          }
        }
      }

  def deleteSession(token: String): Unit =
    withConnection { conn =>
      Using.resource(conn.prepareStatement("DELETE FROM sessions WHERE token = ?")) { ps =>
        ps.setString(1, token)
        ps.executeUpdate()
      }
    }

  private def mapUser(rs: ResultSet): User =
    val active =
      try rs.getBoolean("is_active")
      catch case _: Exception => true
    User(
      id          = rs.getLong("id"),
      email       = Option(rs.getString("email")).getOrElse(""),
      username    = rs.getString("username"),
      displayName = rs.getString("display_name"),
      role        = Option(rs.getString("role")).getOrElse("member"),
      createdAt   = rs.getTimestamp("created_at").toInstant.toString.take(10),
      isActive    = active
    )

  private def mapProduct(rs: ResultSet): Product =
    val d =
      try Option(rs.getString("date")).getOrElse("")
      catch case _: Exception => ""
    Product(
      id         = rs.getLong("id"),
      userId     = rs.getLong("user_id"),
      name       = rs.getString("name"),
      category   = rs.getString("category"),
      unit       = rs.getString("unit"),
      pricePerKg = rs.getDouble("price_per_kg"),
      minStock   = rs.getDouble("min_stock"),
      date       = d
    )

  def listProducts(userId: Long): List[Product] =
    withConnection { conn =>
      val sql = "SELECT id, user_id, name, category, unit, price_per_kg, min_stock, date FROM products WHERE user_id = ? ORDER BY id DESC"
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        Using.resource(ps.executeQuery()) { rs =>
          val buf = ListBuffer.empty[Product]
          while rs.next() do buf += mapProduct(rs)
          buf.toList
        }
      }
    }

  def createProduct(userId: Long, req: ProductRequest): Product =
    val cleanDate =
      if req.date != null && req.date.trim.nonEmpty then req.date.trim
      else LocalDate.now().toString
    withConnection { conn =>
      val sql =
        """INSERT INTO products (user_id, name, category, unit, price_per_kg, min_stock, date)
          |VALUES (?, ?, ?, 'kg', ?, ?, ?)
          |RETURNING id, user_id, name, category, unit, price_per_kg, min_stock, date""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        ps.setString(2, req.name.trim)
        ps.setString(3, req.category.trim)
        ps.setDouble(4, req.pricePerKg)
        ps.setDouble(5, req.minStock)
        ps.setString(6, cleanDate)
        Using.resource(ps.executeQuery()) { rs =>
          rs.next()
          mapProduct(rs)
        }
      }
    }

  def updateProduct(userId: Long, productId: Long, req: ProductRequest): Either[String, Unit] =
    withConnection { conn =>
      val existingDate = Using.resource(conn.prepareStatement("SELECT date FROM products WHERE id = ? AND user_id = ?")) { ps =>
        ps.setLong(1, productId)
        ps.setLong(2, userId)
        Using.resource(ps.executeQuery()) { rs =>
          if rs.next() then Option(rs.getString("date")).getOrElse("") else ""
        }
      }
      val finalDate =
        if req.date != null && req.date.trim.nonEmpty then req.date.trim
        else if existingDate.nonEmpty then existingDate
        else LocalDate.now().toString

      val sql =
        """UPDATE products
          |SET name = ?, category = ?, price_per_kg = ?, min_stock = ?, date = ?
          |WHERE id = ? AND user_id = ?""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setString(1, req.name.trim)
        ps.setString(2, req.category.trim)
        ps.setDouble(3, req.pricePerKg)
        ps.setDouble(4, req.minStock)
        ps.setString(5, finalDate)
        ps.setLong(6, productId)
        ps.setLong(7, userId)
        if ps.executeUpdate() > 0 then Right(()) else Left("Produk tidak ditemukan.")
      }
    }

  def deleteProduct(userId: Long, productId: Long): Either[String, Unit] =
    withConnection { conn =>
      val hasHarvest = Using.resource(conn.prepareStatement("SELECT 1 FROM harvests WHERE product_id = ? AND user_id = ? LIMIT 1")) { ps =>
        ps.setLong(1, productId)
        ps.setLong(2, userId)
        Using.resource(ps.executeQuery())(_.next())
      }
      val hasSale = Using.resource(conn.prepareStatement("SELECT 1 FROM sales WHERE product_id = ? AND user_id = ? LIMIT 1")) { ps =>
        ps.setLong(1, productId)
        ps.setLong(2, userId)
        Using.resource(ps.executeQuery())(_.next())
      }
      if hasHarvest || hasSale then
        Left("Produk tidak dapat dihapus karena sudah memiliki riwayat panen atau penjualan.")
      else
        Using.resource(conn.prepareStatement("DELETE FROM products WHERE id = ? AND user_id = ?")) { ps =>
          ps.setLong(1, productId)
          ps.setLong(2, userId)
          if ps.executeUpdate() > 0 then Right(()) else Left("Produk tidak ditemukan.")
        }
    }

  def listHarvests(userId: Long): List[Harvest] =
    withConnection { conn =>
      val sql =
        """SELECT h.id, h.user_id, h.product_id, p.name AS product_name, h.date, h.quantity_kg, h.note
          |FROM harvests h
          |JOIN products p ON p.id = h.product_id
          |WHERE h.user_id = ?
          |ORDER BY h.date DESC, h.id DESC""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        Using.resource(ps.executeQuery()) { rs =>
          val buf = ListBuffer.empty[Harvest]
          while rs.next() do
            buf += Harvest(
              rs.getLong("id"),
              rs.getLong("user_id"),
              rs.getLong("product_id"),
              rs.getString("product_name"),
              rs.getString("date"),
              rs.getDouble("quantity_kg"),
              rs.getString("note")
            )
          buf.toList
        }
      }
    }

  def createHarvest(userId: Long, req: HarvestRequest): Either[String, Unit] =
    withConnection { conn =>
      val checkProd = Using.resource(conn.prepareStatement("SELECT 1 FROM products WHERE id = ? AND user_id = ?")) { ps =>
        ps.setLong(1, req.productId)
        ps.setLong(2, userId)
        Using.resource(ps.executeQuery())(_.next())
      }
      if !checkProd then Left("Produk tidak ditemukan.")
      else
        val sql = "INSERT INTO harvests (user_id, product_id, date, quantity_kg, note) VALUES (?, ?, ?, ?, ?)"
        Using.resource(conn.prepareStatement(sql)) { ps =>
          ps.setLong(1, userId)
          ps.setLong(2, req.productId)
          ps.setString(3, req.date)
          ps.setDouble(4, req.quantityKg)
          ps.setString(5, req.note.trim)
          ps.executeUpdate()
          Right(())
        }
    }

  def updateHarvest(userId: Long, harvestId: Long, req: HarvestRequest): Either[String, Unit] =
    val harvests = listHarvests(userId)
    val sales    = listSales(userId)
    harvests.find(_.id == harvestId) match
      case None => Left("Data panen tidak ditemukan.")
      case Some(oldHarvest) =>
        val simulated = harvests.map { h =>
          if h.id == harvestId then h.copy(productId = req.productId, date = req.date, quantityKg = req.quantityKg, note = req.note)
          else h
        }
        val rawInOld  = simulated.filter(_.productId == oldHarvest.productId).map(_.quantityKg).sum
        val rawOutOld = sales.filter(_.productId == oldHarvest.productId).map(_.quantityKg).sum
        val rawInNew  = simulated.filter(_.productId == req.productId).map(_.quantityKg).sum
        val rawOutNew = sales.filter(_.productId == req.productId).map(_.quantityKg).sum
        if rawInOld < rawOutOld || rawInNew < rawOutNew then
          Left("Perubahan ditolak karena menyebabkan stok produk menjadi negatif.")
        else
          withConnection { conn =>
            val sql =
              """UPDATE harvests
                |SET product_id = ?, date = ?, quantity_kg = ?, note = ?
                |WHERE id = ? AND user_id = ?""".stripMargin
            Using.resource(conn.prepareStatement(sql)) { ps =>
              ps.setLong(1, req.productId)
              ps.setString(2, req.date)
              ps.setDouble(3, req.quantityKg)
              ps.setString(4, req.note.trim)
              ps.setLong(5, harvestId)
              ps.setLong(6, userId)
              if ps.executeUpdate() > 0 then Right(()) else Left("Data panen tidak ditemukan.")
            }
          }

  def deleteHarvest(userId: Long, harvestId: Long): Either[String, Unit] =
    val harvests = listHarvests(userId)
    val sales    = listSales(userId)
    harvests.find(_.id == harvestId) match
      case None => Left("Data panen tidak ditemukan.")
      case Some(target) =>
        val remaining = harvests.filterNot(_.id == harvestId)
        val totalIn   = remaining.filter(_.productId == target.productId).map(_.quantityKg).sum
        val totalOut  = sales.filter(_.productId == target.productId).map(_.quantityKg).sum
        if totalIn < totalOut then
          Left("Data panen tidak dapat dihapus karena stok sudah terpakai untuk penjualan.")
        else
          withConnection { conn =>
            Using.resource(conn.prepareStatement("DELETE FROM harvests WHERE id = ? AND user_id = ?")) { ps =>
              ps.setLong(1, harvestId)
              ps.setLong(2, userId)
              if ps.executeUpdate() > 0 then Right(()) else Left("Data panen tidak ditemukan.")
            }
          }

  def listSales(userId: Long): List[Sale] =
    withConnection { conn =>
      val sql =
        """SELECT s.id, s.user_id, s.product_id, p.name AS product_name, s.date, s.quantity_kg, s.unit_price, s.total_price
          |FROM sales s
          |JOIN products p ON p.id = s.product_id
          |WHERE s.user_id = ?
          |ORDER BY s.date DESC, s.id DESC""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        Using.resource(ps.executeQuery()) { rs =>
          val buf = ListBuffer.empty[Sale]
          while rs.next() do
            buf += Sale(
              rs.getLong("id"),
              rs.getLong("user_id"),
              rs.getLong("product_id"),
              rs.getString("product_name"),
              rs.getString("date"),
              rs.getDouble("quantity_kg"),
              rs.getDouble("unit_price"),
              rs.getDouble("total_price")
            )
          buf.toList
        }
      }
    }

  def createSale(userId: Long, req: SaleRequest): Either[String, Unit] =
    val products = listProducts(userId)
    val harvests = listHarvests(userId)
    val sales    = listSales(userId)
    products.find(_.id == req.productId) match
      case None => Left("Produk tidak ditemukan.")
      case Some(prod) =>
        val available = InventoryService.stock(prod.id, harvests, sales)
        if req.quantityKg > available then
          Left(f"Stok tidak cukup. Sisa stok tersedia: $available%.2f kg.")
        else
          val total = req.quantityKg * prod.pricePerKg
          withConnection { conn =>
            val sql =
              """INSERT INTO sales (user_id, product_id, date, quantity_kg, unit_price, total_price)
                |VALUES (?, ?, ?, ?, ?, ?)""".stripMargin
            Using.resource(conn.prepareStatement(sql)) { ps =>
              ps.setLong(1, userId)
              ps.setLong(2, prod.id)
              ps.setString(3, req.date)
              ps.setDouble(4, req.quantityKg)
              ps.setDouble(5, prod.pricePerKg)
              ps.setDouble(6, total)
              ps.executeUpdate()
              Right(())
            }
          }

  def updateSale(userId: Long, saleId: Long, req: SaleRequest): Either[String, Unit] =
    val products = listProducts(userId)
    val harvests = listHarvests(userId)
    val sales    = listSales(userId)
    (sales.find(_.id == saleId), products.find(_.id == req.productId)) match
      case (None, _) => Left("Transaksi penjualan tidak ditemukan.")
      case (_, None) => Left("Produk tidak ditemukan.")
      case (Some(oldSale), Some(prod)) =>
        val withoutOld = sales.filterNot(_.id == saleId)
        val available  = InventoryService.stock(prod.id, harvests, withoutOld)
        if req.quantityKg > available then
          Left(f"Stok tidak cukup. Sisa stok tersedia: $available%.2f kg.")
        else
          val unitPrice = if oldSale.productId == prod.id then oldSale.unitPrice else prod.pricePerKg
          val total     = req.quantityKg * unitPrice
          withConnection { conn =>
            val sql =
              """UPDATE sales
                |SET product_id = ?, date = ?, quantity_kg = ?, unit_price = ?, total_price = ?
                |WHERE id = ? AND user_id = ?""".stripMargin
            Using.resource(conn.prepareStatement(sql)) { ps =>
              ps.setLong(1, prod.id)
              ps.setString(2, req.date)
              ps.setDouble(3, req.quantityKg)
              ps.setDouble(4, unitPrice)
              ps.setDouble(5, total)
              ps.setLong(6, saleId)
              ps.setLong(7, userId)
              if ps.executeUpdate() > 0 then Right(()) else Left("Transaksi tidak ditemukan.")
            }
          }

  def deleteSale(userId: Long, saleId: Long): Either[String, Unit] =
    withConnection { conn =>
      Using.resource(conn.prepareStatement("DELETE FROM sales WHERE id = ? AND user_id = ?")) { ps =>
        ps.setLong(1, saleId)
        ps.setLong(2, userId)
        if ps.executeUpdate() > 0 then Right(()) else Left("Transaksi tidak ditemukan.")
      }
    }

  def listCosts(userId: Long): List[Cost] =
    withConnection { conn =>
      val sql =
        """SELECT id, user_id, date, need, category, amount, note
          |FROM costs
          |WHERE user_id = ?
          |ORDER BY date DESC, id DESC""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        Using.resource(ps.executeQuery()) { rs =>
          val buf = ListBuffer.empty[Cost]
          while rs.next() do
            buf += Cost(
              rs.getLong("id"),
              rs.getLong("user_id"),
              rs.getString("date"),
              rs.getString("need"),
              rs.getString("category"),
              rs.getDouble("amount"),
              rs.getString("note")
            )
          buf.toList
        }
      }
    }

  def createCost(userId: Long, req: CostRequest): Unit =
    withConnection { conn =>
      val sql = "INSERT INTO costs (user_id, date, need, category, amount, note) VALUES (?, ?, ?, ?, ?, ?)"
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        ps.setString(2, req.date)
        ps.setString(3, req.need.trim)
        ps.setString(4, req.category)
        ps.setDouble(5, req.amount)
        ps.setString(6, req.note.trim)
        ps.executeUpdate()
      }
    }

  def deleteCost(userId: Long, costId: Long): Either[String, Unit] =
    withConnection { conn =>
      Using.resource(conn.prepareStatement("DELETE FROM costs WHERE id = ? AND user_id = ?")) { ps =>
        ps.setLong(1, costId)
        ps.setLong(2, userId)
        if ps.executeUpdate() > 0 then Right(()) else Left("Data biaya tidak ditemukan.")
      }
    }

  def listAllMembers(): List[User] =
    withConnection { conn =>
      val sql =
        """SELECT id, COALESCE(email, username) AS email, username, display_name, role, is_active, created_at
          |FROM users
          |WHERE role = 'member'
          |ORDER BY id ASC""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        Using.resource(ps.executeQuery()) { rs =>
          val buf = ListBuffer.empty[User]
          while rs.next() do buf += mapUser(rs)
          buf.toList
        }
      }
    }

  private def toEnrichedProducts(products: List[Product], harvests: List[Harvest], sales: List[Sale]): List[EnrichedProduct] =
    val _ = InventoryService.enrichProducts(products, harvests, sales)
    products.map { p =>
      val st = InventoryService.stock(p.id, harvests, sales)
      EnrichedProduct(
        id         = p.id,
        userId     = p.userId,
        name       = p.name,
        category   = p.category,
        unit       = p.unit,
        pricePerKg = p.pricePerKg,
        minStock   = p.minStock,
        stock      = st,
        lowStock   = st <= p.minStock,
        date       = p.date
      )
    }

  def getAdminOverview(): AdminOverviewResponse =
    val members = listAllMembers()
    val summaries = members.map { m =>
      val products = listProducts(m.id)
      val harvests = listHarvests(m.id)
      val sales    = listSales(m.id)
      val costs    = listCosts(m.id)
      val enriched = toEnrichedProducts(products, harvests, sales)
      MemberMonitorSummary(
        userId         = m.id,
        email          = m.email,
        username       = m.username,
        displayName    = m.displayName,
        role           = m.role,
        createdAt      = m.createdAt,
        isActive       = m.isActive,
        productCount   = products.size,
        totalStockKg   = enriched.map(_.stock).sum,
        totalHarvestKg = harvests.map(_.quantityKg).sum,
        totalSoldKg    = sales.map(_.quantityKg).sum,
        totalRevenue   = sales.map(_.totalPrice).sum,
        totalCost      = costs.map(_.amount).sum
      )
    }

    AdminOverviewResponse(
      totalMembers   = summaries.size,
      totalProducts  = summaries.map(_.productCount).sum,
      totalStockKg   = summaries.map(_.totalStockKg).sum,
      totalHarvestKg = summaries.map(_.totalHarvestKg).sum,
      totalSoldKg    = summaries.map(_.totalSoldKg).sum,
      totalRevenue   = summaries.map(_.totalRevenue).sum,
      members        = summaries
    )

  def getAdminMemberDetail(memberId: Long): Either[String, AdminMemberDetailResponse] =
    withConnection { conn =>
      val sql =
        """SELECT id, COALESCE(email, username) AS email, username, display_name, role, is_active, created_at
          |FROM users WHERE id = ? AND role = 'member'""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, memberId)
        Using.resource(ps.executeQuery()) { rs =>
          if !rs.next() then Left("Akun anggota tidak ditemukan.")
          else
            val member = mapUser(rs)
            if !member.isActive then Left("Akun anggota sedang nonaktif. Aktifkan terlebih dahulu untuk melihat data dan laporan.")
            else
              val products = listProducts(member.id)
              val harvests = listHarvests(member.id)
              val sales    = listSales(member.id)
              val costs    = listCosts(member.id)
              val enriched = toEnrichedProducts(products, harvests, sales)
              Right(AdminMemberDetailResponse(member, enriched, harvests, sales, costs))
        }
      }
    }

  def setMemberActiveStatus(memberId: Long, active: Boolean): Either[String, Unit] =
    withConnection { conn =>
      val updateSql = "UPDATE users SET is_active = ? WHERE id = ? AND role = 'member'"
      val updated = Using.resource(conn.prepareStatement(updateSql)) { ps =>
        ps.setBoolean(1, active)
        ps.setLong(2, memberId)
        ps.executeUpdate()
      }
      if updated == 0 then Left("Akun anggota tidak ditemukan.")
      else
        if !active then
          Using.resource(conn.prepareStatement("DELETE FROM sessions WHERE user_id = ?")) { ps =>
            ps.setLong(1, memberId)
            ps.executeUpdate()
          }
        Right(())
    }

  def adminResetMemberPassword(memberId: Long, newPassword: String): Either[String, Unit] =
    if newPassword == null || newPassword.trim.length < 8 then
      Left("Password baru minimal 8 karakter.")
    else
      withConnection { conn =>
        val hash = hashPassword(newPassword.trim)
        val updateSql = "UPDATE users SET password_hash = ? WHERE id = ? AND role = 'member'"
        val updated = Using.resource(conn.prepareStatement(updateSql)) { ps =>
          ps.setString(1, hash)
          ps.setLong(2, memberId)
          ps.executeUpdate()
        }
        if updated == 0 then Left("Akun anggota tidak ditemukan.")
        else
          Using.resource(conn.prepareStatement("DELETE FROM sessions WHERE user_id = ?")) { ps =>
            ps.setLong(1, memberId)
            ps.executeUpdate()
          }
          Right(())
      }

  def adminUpdateMemberAccount(
    memberId: Long,
    rawEmail: String,
    rawDisplayName: String,
    active: Boolean,
    newPasswordOpt: Option[String]
  ): Either[String, User] =
    val cleanEmail = Option(rawEmail).map(_.trim.toLowerCase).getOrElse("")
    val cleanName  = Option(rawDisplayName).map(_.trim).getOrElse("")
    val cleanPass  = newPasswordOpt.map(_.trim).filter(_.nonEmpty)

    if cleanName.isEmpty then
      Left("Nama usaha wajib diisi.")
    else if !ValidationService.isValidEmail(cleanEmail) then
      Left("Format email tidak valid.")
    else if cleanPass.exists(_.length < 8) then
      Left("Password baru minimal 8 karakter.")
    else
      withConnection { conn =>
        val checkMemberSql = "SELECT id FROM users WHERE id = ? AND role = 'member'"
        val memberExists = Using.resource(conn.prepareStatement(checkMemberSql)) { ps =>
          ps.setLong(1, memberId)
          Using.resource(ps.executeQuery())(_.next())
        }
        if !memberExists then Left("Akun anggota tidak ditemukan.")
        else
          val dupSql = "SELECT id FROM users WHERE (LOWER(email) = ? OR LOWER(username) = ?) AND id <> ?"
          val isDuplicate = Using.resource(conn.prepareStatement(dupSql)) { ps =>
            ps.setString(1, cleanEmail)
            ps.setString(2, cleanEmail)
            ps.setLong(3, memberId)
            Using.resource(ps.executeQuery())(_.next())
          }
          if isDuplicate then Left("Email sudah digunakan oleh akun lain.")
          else
            val updatedUser = cleanPass match
              case Some(pwd) =>
                val hash = hashPassword(pwd)
                val sql =
                  """UPDATE users
                    |SET email = ?, username = ?, display_name = ?, is_active = ?, password_hash = ?
                    |WHERE id = ? AND role = 'member'
                    |RETURNING id, COALESCE(email, username) AS email, username, display_name, role, is_active, created_at""".stripMargin
                Using.resource(conn.prepareStatement(sql)) { ps =>
                  ps.setString(1, cleanEmail)
                  ps.setString(2, cleanEmail)
                  ps.setString(3, cleanName)
                  ps.setBoolean(4, active)
                  ps.setString(5, hash)
                  ps.setLong(6, memberId)
                  Using.resource(ps.executeQuery()) { rs =>
                    rs.next()
                    mapUser(rs)
                  }
                }
              case None =>
                val sql =
                  """UPDATE users
                    |SET email = ?, username = ?, display_name = ?, is_active = ?
                    |WHERE id = ? AND role = 'member'
                    |RETURNING id, COALESCE(email, username) AS email, username, display_name, role, is_active, created_at""".stripMargin
                Using.resource(conn.prepareStatement(sql)) { ps =>
                  ps.setString(1, cleanEmail)
                  ps.setString(2, cleanEmail)
                  ps.setString(3, cleanName)
                  ps.setBoolean(4, active)
                  ps.setLong(5, memberId)
                  Using.resource(ps.executeQuery()) { rs =>
                    rs.next()
                    mapUser(rs)
                  }
                }

            if !active || cleanPass.isDefined then
              Using.resource(conn.prepareStatement("DELETE FROM sessions WHERE user_id = ?")) { ps =>
                ps.setLong(1, memberId)
                ps.executeUpdate()
              }

            Right(updatedUser)
      }