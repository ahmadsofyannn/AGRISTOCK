package agristock

import java.net.URI
import java.nio.file.{Files, Paths}
import java.sql.{Connection, PreparedStatement, ResultSet, Timestamp}
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import scala.collection.mutable.ListBuffer
import scala.io.Source
import scala.util.{Try, Using}
import com.zaxxer.hikari.{HikariConfig, HikariDataSource}
import at.favre.lib.crypto.bcrypt.BCrypt

object Database {
  private val sessionTtlDays: Long = 7L

  private lazy val dotEnv: Map[String, String] = {
    val path = Paths.get(".env")
    if (!Files.exists(path)) Map.empty
    else {
      Using.resource(Source.fromFile(path.toFile, "UTF-8")) { src =>
        src.getLines().toList.flatMap { raw =>
          val line = raw.trim
          if (line.isEmpty || line.startsWith("#") || !line.contains("=")) None
          else {
            val idx = line.indexOf('=')
            val key = line.substring(0, idx).trim
            val value = line
              .substring(idx + 1)
              .trim
              .stripPrefix("\"")
              .stripSuffix("\"")
              .stripPrefix("'")
              .stripSuffix("'")
            if (key.nonEmpty) Some(key -> value) else None
          }
        }.toMap
      }
    }
  }

  private def getConfig(key: String): Option[String] =
    sys.env.get(key).orElse(dotEnv.get(key)).map(_.trim).filter(_.nonEmpty)

  private lazy val dataSource: HikariDataSource = {
    val rawUrl = getConfig("DATABASE_URL")
      .orElse(getConfig("NEON_DATABASE_URL"))
      .getOrElse(
        throw new IllegalStateException(
          "DATABASE_URL (atau NEON_DATABASE_URL) belum diatur di environment maupun file .env."
        )
      )

    val (jdbcUrl, username, password) = parseConnectionString(rawUrl)

    val cfg = new HikariConfig()
    cfg.setJdbcUrl(jdbcUrl)
    if (username.nonEmpty) cfg.setUsername(username)
    if (password.nonEmpty) cfg.setPassword(password)
    cfg.setMaximumPoolSize(6)
    cfg.setMinimumIdle(1)
    cfg.setConnectionTimeout(15000)
    cfg.setIdleTimeout(300000)
    cfg.setMaxLifetime(1800000)
    cfg.addDataSourceProperty("prepareThreshold", "0")
    new HikariDataSource(cfg)
  }

  private def parseConnectionString(raw: String): (String, String, String) = {
    if (raw.startsWith("jdbc:postgresql://")) {
      (raw, getConfig("PGUSER").getOrElse(""), getConfig("PGPASSWORD").getOrElse(""))
    } else {
      val normalized =
        if (raw.startsWith("postgres://")) "postgresql://" + raw.stripPrefix("postgres://")
        else raw
      val uri = new URI(normalized)
      val userInfo = Option(uri.getUserInfo).getOrElse("")
      val parts = userInfo.split(":", 2)
      val user = if (parts.length > 0) urlDecode(parts(0)) else ""
      val pass = if (parts.length > 1) urlDecode(parts(1)) else ""
      val port = if (uri.getPort > 0) uri.getPort else 5432
      val rawQuery = Option(uri.getRawQuery).getOrElse("")
      val queryParams =
        if (rawQuery.isEmpty) Map.empty[String, String]
        else rawQuery.split("&").flatMap { pair =>
          pair.split("=", 2) match {
            case Array(k, v) if k.nonEmpty => Some(urlDecode(k) -> urlDecode(v))
            case Array(k) if k.nonEmpty    => Some(urlDecode(k) -> "")
            case _                         => None
          }
        }.toMap

      val sslMode = queryParams.getOrElse("sslmode", "require")
      val extraParams = (queryParams - "sslmode").toList.map { case (k, v) => s"$k=$v" }
      val allParams = (s"sslmode=$sslMode" :: extraParams).mkString("&")
      val jdbcUrl = s"jdbc:postgresql://${uri.getHost}:$port${uri.getPath}?$allParams"
      (jdbcUrl, user, pass)
    }
  }

  private def urlDecode(s: String): String =
    java.net.URLDecoder.decode(s, "UTF-8")

  private def withConnection[A](block: Connection => A): A =
    Using.resource(dataSource.getConnection())(block)

  private def withTransaction[A](block: Connection => A): A =
    withConnection { conn =>
      val previousAutoCommit = conn.getAutoCommit
      conn.setAutoCommit(false)
      try {
        val result = block(conn)
        conn.commit()
        result
      } catch {
        case ex: Throwable =>
          Try(conn.rollback())
          throw ex
      } finally {
        Try(conn.setAutoCommit(previousAutoCommit))
      }
    }

  private def setLongOrNull(ps: PreparedStatement, idx: Int, value: Option[Long]): Unit =
    value match {
      case Some(v) => ps.setLong(idx, v)
      case None    => ps.setNull(idx, java.sql.Types.BIGINT)
    }

  private def mapUser(rs: ResultSet): User = User(
    id = rs.getLong("id"),
    username = rs.getString("username"),
    displayName = rs.getString("display_name"),
    passwordHash = rs.getString("password_hash")
  )

  private def mapProduct(rs: ResultSet): Product = Product(
    id = rs.getLong("id"),
    userId = rs.getLong("user_id"),
    name = rs.getString("name"),
    category = rs.getString("category"),
    unit = rs.getString("unit"),
    pricePerKg = rs.getDouble("price_per_kg"),
    minStock = rs.getDouble("min_stock")
  )

  private def mapHarvest(rs: ResultSet): Harvest = Harvest(
    id = rs.getLong("id"),
    userId = rs.getLong("user_id"),
    productId = rs.getLong("product_id"),
    date = rs.getString("date"),
    quantityKg = rs.getDouble("quantity_kg"),
    note = rs.getString("note")
  )

  private def mapSale(rs: ResultSet): Sale = Sale(
    id = rs.getLong("id"),
    userId = rs.getLong("user_id"),
    productId = rs.getLong("product_id"),
    date = rs.getString("date"),
    quantityKg = rs.getDouble("quantity_kg"),
    unitPrice = rs.getDouble("unit_price"),
    totalPrice = rs.getDouble("total_price")
  )

  private def mapCost(rs: ResultSet): Cost = Cost(
    id = rs.getLong("id"),
    userId = rs.getLong("user_id"),
    date = rs.getString("date"),
    need = rs.getString("need"),
    category = rs.getString("category"),
    amount = rs.getDouble("amount"),
    note = rs.getString("note")
  )

  // --- Autentikasi & Sesi Multi-User ---

  def registerUser(rawUsername: String, rawPassword: String, rawDisplayName: String): Either[String, User] = {
    val username = rawUsername.trim.toLowerCase
    val displayName = if (rawDisplayName.trim.isEmpty) rawUsername.trim else rawDisplayName.trim

    if (username.length < 3 || username.length > 50)
      Left("Username harus terdiri dari 3 sampai 50 karakter.")
    else if (!username.matches("^[a-z0-9._-]+$"))
      Left("Username hanya boleh berisi huruf kecil, angka, titik, underscore, atau tanda hubung.")
    else if (rawPassword.length < 6)
      Left("Password minimal 6 karakter.")
    else {
      val hash = BCrypt.withDefaults().hashToString(10, rawPassword.toCharArray)
      withConnection { conn =>
        val checkSql = "SELECT 1 FROM users WHERE username = ?"
        val exists = Using.resource(conn.prepareStatement(checkSql)) { ps =>
          ps.setString(1, username)
          Using.resource(ps.executeQuery())(_.next())
        }
        if (exists) {
          Left("Username sudah digunakan.")
        } else {
          val insertSql =
            """INSERT INTO users (username, display_name, password_hash)
               |VALUES (?, ?, ?)
               |RETURNING id, username, display_name, password_hash""".stripMargin
          Using.resource(conn.prepareStatement(insertSql)) { ps =>
            ps.setString(1, username)
            ps.setString(2, displayName)
            ps.setString(3, hash)
            Using.resource(ps.executeQuery()) { rs =>
              if (rs.next()) Right(mapUser(rs))
              else Left("Gagal mendaftarkan akun.")
            }
          }
        }
      }
    }
  }

  def authenticateUser(rawUsername: String, rawPassword: String): Option[User] = {
    val username = rawUsername.trim.toLowerCase
    if (username.isEmpty || rawPassword.isEmpty) None
    else {
      withConnection { conn =>
        val sql = "SELECT id, username, display_name, password_hash FROM users WHERE username = ?"
        val maybeUser = Using.resource(conn.prepareStatement(sql)) { ps =>
          ps.setString(1, username)
          Using.resource(ps.executeQuery()) { rs =>
            if (rs.next()) Some(mapUser(rs)) else None
          }
        }
        maybeUser.filter { user =>
          BCrypt.verifyer().verify(rawPassword.toCharArray, user.passwordHash).verified
        }
      }
    }
  }

  def createSession(userId: Long): Session = {
    val token = UUID.randomUUID().toString + "-" + UUID.randomUUID().toString
    val expiresAt = Instant.now().plus(sessionTtlDays, ChronoUnit.DAYS)
    withConnection { conn =>
      val sql = "INSERT INTO sessions (token, user_id, expires_at) VALUES (?, ?, ?)"
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setString(1, token)
        ps.setLong(2, userId)
        ps.setTimestamp(3, Timestamp.from(expiresAt))
        ps.executeUpdate()
      }
      Session(token, userId, expiresAt)
    }
  }

  def findUserByToken(token: String): Option[User] = {
    if (token.trim.isEmpty) None
    else {
      withConnection { conn =>
        val sql =
          """SELECT u.id, u.username, u.display_name, u.password_hash
             |FROM sessions s
             |JOIN users u ON u.id = s.user_id
             |WHERE s.token = ? AND s.expires_at > NOW()""".stripMargin
        Using.resource(conn.prepareStatement(sql)) { ps =>
          ps.setString(1, token)
          Using.resource(ps.executeQuery()) { rs =>
            if (rs.next()) Some(mapUser(rs)) else None
          }
        }
      }
    }
  }

  def deleteSession(token: String): Unit = {
    if (token.trim.nonEmpty) {
      withConnection { conn =>
        Using.resource(conn.prepareStatement("DELETE FROM sessions WHERE token = ?")) { ps =>
          ps.setString(1, token)
          ps.executeUpdate()
        }
      }
    }
  }

  // --- Query Data Per User ---

  def listProducts(userId: Long): List[Product] = withConnection { conn =>
    val sql = "SELECT id, user_id, name, category, unit, price_per_kg, min_stock FROM products WHERE user_id = ? ORDER BY id ASC"
    queryList(conn, sql, _.setLong(1, userId), mapProduct)
  }

  def findProduct(userId: Long, productId: Long): Option[Product] = withConnection { conn =>
    val sql = "SELECT id, user_id, name, category, unit, price_per_kg, min_stock FROM products WHERE user_id = ? AND id = ?"
    Using.resource(conn.prepareStatement(sql)) { ps =>
      ps.setLong(1, userId)
      ps.setLong(2, productId)
      Using.resource(ps.executeQuery()) { rs =>
        if (rs.next()) Some(mapProduct(rs)) else None
      }
    }
  }

  def createProduct(userId: Long, name: String, category: String, unit: String, pricePerKg: Double, minStock: Double): Product =
    withConnection { conn =>
      val sql =
        """INSERT INTO products (user_id, name, category, unit, price_per_kg, min_stock)
           |VALUES (?, ?, ?, ?, ?, ?)
           |RETURNING id, user_id, name, category, unit, price_per_kg, min_stock""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        ps.setString(2, name)
        ps.setString(3, category)
        ps.setString(4, unit)
        ps.setDouble(5, pricePerKg)
        ps.setDouble(6, minStock)
        Using.resource(ps.executeQuery()) { rs =>
          rs.next()
          mapProduct(rs)
        }
      }
    }

  def updateProduct(userId: Long, productId: Long, name: String, category: String, pricePerKg: Double, minStock: Double): Option[Product] =
    withConnection { conn =>
      val sql =
        """UPDATE products
           |SET name = ?, category = ?, price_per_kg = ?, min_stock = ?
           |WHERE user_id = ? AND id = ?
           |RETURNING id, user_id, name, category, unit, price_per_kg, min_stock""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setString(1, name)
        ps.setString(2, category)
        ps.setDouble(3, pricePerKg)
        ps.setDouble(4, minStock)
        ps.setLong(5, userId)
        ps.setLong(6, productId)
        Using.resource(ps.executeQuery()) { rs =>
          if (rs.next()) Some(mapProduct(rs)) else None
        }
      }
    }

  def deleteProduct(userId: Long, productId: Long): Either[String, Unit] = withTransaction { conn =>
    val prodExists = Using.resource(conn.prepareStatement("SELECT 1 FROM products WHERE user_id = ? AND id = ?")) { ps =>
      ps.setLong(1, userId)
      ps.setLong(2, productId)
      Using.resource(ps.executeQuery())(_.next())
    }
    if (!prodExists) Left("Produk tidak ditemukan.")
    else {
      val hasHarvest = Using.resource(conn.prepareStatement("SELECT 1 FROM harvests WHERE user_id = ? AND product_id = ? LIMIT 1")) { ps =>
        ps.setLong(1, userId)
        ps.setLong(2, productId)
        Using.resource(ps.executeQuery())(_.next())
      }
      val hasSale = Using.resource(conn.prepareStatement("SELECT 1 FROM sales WHERE user_id = ? AND product_id = ? LIMIT 1")) { ps =>
        ps.setLong(1, userId)
        ps.setLong(2, productId)
        Using.resource(ps.executeQuery())(_.next())
      }
      if (hasHarvest || hasSale) {
        Left("Produk memiliki riwayat panen atau penjualan dan tidak dapat dihapus.")
      } else {
        Using.resource(conn.prepareStatement("DELETE FROM products WHERE user_id = ? AND id = ?")) { ps =>
          ps.setLong(1, userId)
          ps.setLong(2, productId)
          ps.executeUpdate()
        }
        Right(())
      }
    }
  }

  def listHarvests(userId: Long): List[Harvest] = withConnection { conn =>
    val sql = "SELECT id, user_id, product_id, date, quantity_kg, note FROM harvests WHERE user_id = ? ORDER BY id DESC"
    queryList(conn, sql, _.setLong(1, userId), mapHarvest)
  }

  def listHarvestsAsc(userId: Long): List[Harvest] = withConnection { conn =>
    val sql = "SELECT id, user_id, product_id, date, quantity_kg, note FROM harvests WHERE user_id = ? ORDER BY id ASC"
    queryList(conn, sql, _.setLong(1, userId), mapHarvest)
  }

  def createHarvest(userId: Long, productId: Long, date: String, quantityKg: Double, note: String): Either[String, Harvest] =
    withTransaction { conn =>
      val exists = Using.resource(conn.prepareStatement("SELECT 1 FROM products WHERE user_id = ? AND id = ?")) { ps =>
        ps.setLong(1, userId)
        ps.setLong(2, productId)
        Using.resource(ps.executeQuery())(_.next())
      }
      if (!exists) Left("Pilih produk yang tersedia.")
      else {
        val sql =
          """INSERT INTO harvests (user_id, product_id, date, quantity_kg, note)
             |VALUES (?, ?, ?, ?, ?)
             |RETURNING id, user_id, product_id, date, quantity_kg, note""".stripMargin
        Using.resource(conn.prepareStatement(sql)) { ps =>
          ps.setLong(1, userId)
          ps.setLong(2, productId)
          ps.setString(3, date)
          ps.setDouble(4, quantityKg)
          ps.setString(5, note)
          Using.resource(ps.executeQuery()) { rs =>
            rs.next()
            Right(mapHarvest(rs))
          }
        }
      }
    }

  def updateHarvest(userId: Long, harvestId: Long, productId: Long, date: String, quantityKg: Double, note: String): Either[String, Harvest] =
    withTransaction { conn =>
      val oldOpt = Using.resource(conn.prepareStatement("SELECT id, user_id, product_id, date, quantity_kg, note FROM harvests WHERE user_id = ? AND id = ?")) { ps =>
        ps.setLong(1, userId)
        ps.setLong(2, harvestId)
        Using.resource(ps.executeQuery()) { rs =>
          if (rs.next()) Some(mapHarvest(rs)) else None
        }
      }
      oldOpt match {
        case None => Left("Data panen tidak ditemukan.")
        case Some(old) =>
          val prodExists = Using.resource(conn.prepareStatement("SELECT 1 FROM products WHERE user_id = ? AND id = ?")) { ps =>
            ps.setLong(1, userId)
            ps.setLong(2, productId)
            Using.resource(ps.executeQuery())(_.next())
          }
          if (!prodExists) Left("Produk tidak ditemukan.")
          else {
            val otherSales = sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM sales WHERE user_id = ? AND product_id = ?", Seq(userId, productId))
            val otherHarvest =
              if (old.productId == productId)
                sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM harvests WHERE user_id = ? AND product_id = ? AND id <> ?", Seq(userId, productId, harvestId))
              else
                sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM harvests WHERE user_id = ? AND product_id = ?", Seq(userId, productId))

            if (otherHarvest + quantityKg < otherSales) {
              Left("Perubahan membuat stok menjadi negatif.")
            } else {
              val sql =
                """UPDATE harvests
                   |SET product_id = ?, date = ?, quantity_kg = ?, note = ?
                   |WHERE user_id = ? AND id = ?
                   |RETURNING id, user_id, product_id, date, quantity_kg, note""".stripMargin
              Using.resource(conn.prepareStatement(sql)) { ps =>
                ps.setLong(1, productId)
                ps.setString(2, date)
                ps.setDouble(3, quantityKg)
                ps.setString(4, note)
                ps.setLong(5, userId)
                ps.setLong(6, harvestId)
                Using.resource(ps.executeQuery()) { rs =>
                  rs.next()
                  Right(mapHarvest(rs))
                }
              }
            }
          }
      }
    }

  def deleteHarvest(userId: Long, harvestId: Long): Either[String, Unit] = withTransaction { conn =>
    val harvestOpt = Using.resource(conn.prepareStatement("SELECT id, user_id, product_id, date, quantity_kg, note FROM harvests WHERE user_id = ? AND id = ?")) { ps =>
      ps.setLong(1, userId)
      ps.setLong(2, harvestId)
      Using.resource(ps.executeQuery()) { rs =>
        if (rs.next()) Some(mapHarvest(rs)) else None
      }
    }
    harvestOpt match {
      case None => Left("Data panen tidak ditemukan.")
      case Some(h) =>
        val totalH = sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM harvests WHERE user_id = ? AND product_id = ?", Seq(userId, h.productId))
        val totalS = sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM sales WHERE user_id = ? AND product_id = ?", Seq(userId, h.productId))
        if (totalH - h.quantityKg - totalS < 0) {
          Left("Panen tidak dapat dihapus karena stok akan negatif.")
        } else {
          Using.resource(conn.prepareStatement("DELETE FROM harvests WHERE user_id = ? AND id = ?")) { ps =>
            ps.setLong(1, userId)
            ps.setLong(2, harvestId)
            ps.executeUpdate()
          }
          Right(())
        }
    }
  }

  def listSales(userId: Long): List[Sale] = withConnection { conn =>
    val sql = "SELECT id, user_id, product_id, date, quantity_kg, unit_price, total_price FROM sales WHERE user_id = ? ORDER BY id DESC"
    queryList(conn, sql, _.setLong(1, userId), mapSale)
  }

  def listSalesAsc(userId: Long): List[Sale] = withConnection { conn =>
    val sql = "SELECT id, user_id, product_id, date, quantity_kg, unit_price, total_price FROM sales WHERE user_id = ? ORDER BY id ASC"
    queryList(conn, sql, _.setLong(1, userId), mapSale)
  }

  def saveSale(userId: Long, existingSaleId: Option[Long], productId: Long, date: String, quantityKg: Double): Either[String, Sale] =
    withTransaction { conn =>
      val productOpt = Using.resource(conn.prepareStatement("SELECT id, user_id, name, category, unit, price_per_kg, min_stock FROM products WHERE user_id = ? AND id = ?")) { ps =>
        ps.setLong(1, userId)
        ps.setLong(2, productId)
        Using.resource(ps.executeQuery()) { rs =>
          if (rs.next()) Some(mapProduct(rs)) else None
        }
      }

      productOpt match {
        case None => Left("Produk tidak ditemukan.")
        case Some(currentProduct) =>
          val oldOpt: Option[Sale] = existingSaleId.flatMap { sid =>
            Using.resource(conn.prepareStatement("SELECT id, user_id, product_id, date, quantity_kg, unit_price, total_price FROM sales WHERE user_id = ? AND id = ?")) { ps =>
              ps.setLong(1, userId)
              ps.setLong(2, sid)
              Using.resource(ps.executeQuery()) { rs =>
                if (rs.next()) Some(mapSale(rs)) else None
              }
            }
          }

          if (existingSaleId.isDefined && oldOpt.isEmpty) {
            Left("Transaksi tidak ditemukan.")
          } else {
            val totalH = sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM harvests WHERE user_id = ? AND product_id = ?", Seq(userId, productId))
            val otherS = existingSaleId match {
              case Some(sid) =>
                sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM sales WHERE user_id = ? AND product_id = ? AND id <> ?", Seq(userId, productId, sid))
              case None =>
                sumQuantity(conn, "SELECT COALESCE(SUM(quantity_kg), 0.0) FROM sales WHERE user_id = ? AND product_id = ?", Seq(userId, productId))
            }
            val available = totalH - otherS

            InventoryService.validateSale(quantityKg, available).map { _ =>
              val unitPrice = oldOpt.filter(_.productId == productId).map(_.unitPrice).getOrElse(currentProduct.pricePerKg)
              val totalPrice = quantityKg * unitPrice

              oldOpt match {
                case Some(old) =>
                  val sql =
                    """UPDATE sales
                       |SET product_id = ?, date = ?, quantity_kg = ?, unit_price = ?, total_price = ?
                       |WHERE user_id = ? AND id = ?
                       |RETURNING id, user_id, product_id, date, quantity_kg, unit_price, total_price""".stripMargin
                  Using.resource(conn.prepareStatement(sql)) { ps =>
                    ps.setLong(1, productId)
                    ps.setString(2, date)
                    ps.setDouble(3, quantityKg)
                    ps.setDouble(4, unitPrice)
                    ps.setDouble(5, totalPrice)
                    ps.setLong(6, userId)
                    ps.setLong(7, old.id)
                    Using.resource(ps.executeQuery()) { rs =>
                      rs.next()
                      mapSale(rs)
                    }
                  }
                case None =>
                  val sql =
                    """INSERT INTO sales (user_id, product_id, date, quantity_kg, unit_price, total_price)
                       |VALUES (?, ?, ?, ?, ?, ?)
                       |RETURNING id, user_id, product_id, date, quantity_kg, unit_price, total_price""".stripMargin
                  Using.resource(conn.prepareStatement(sql)) { ps =>
                    ps.setLong(1, userId)
                    ps.setLong(2, productId)
                    ps.setString(3, date)
                    ps.setDouble(4, quantityKg)
                    ps.setDouble(5, unitPrice)
                    ps.setDouble(6, totalPrice)
                    Using.resource(ps.executeQuery()) { rs =>
                      rs.next()
                      mapSale(rs)
                    }
                  }
              }
            }
          }
      }
    }

  def deleteSale(userId: Long, saleId: Long): Either[String, Unit] = withConnection { conn =>
    val sql = "DELETE FROM sales WHERE user_id = ? AND id = ?"
    val affected = Using.resource(conn.prepareStatement(sql)) { ps =>
      ps.setLong(1, userId)
      ps.setLong(2, saleId)
      ps.executeUpdate()
    }
    if (affected == 0) Left("Transaksi tidak ditemukan.") else Right(())
  }

  def listCosts(userId: Long): List[Cost] = withConnection { conn =>
    val sql = "SELECT id, user_id, date, need, category, amount, note FROM costs WHERE user_id = ? ORDER BY id DESC"
    queryList(conn, sql, _.setLong(1, userId), mapCost)
  }

  def listCostsAsc(userId: Long): List[Cost] = withConnection { conn =>
    val sql = "SELECT id, user_id, date, need, category, amount, note FROM costs WHERE user_id = ? ORDER BY id ASC"
    queryList(conn, sql, _.setLong(1, userId), mapCost)
  }

  def createCost(userId: Long, date: String, need: String, category: String, amount: Double, note: String): Cost =
    withConnection { conn =>
      val sql =
        """INSERT INTO costs (user_id, date, need, category, amount, note)
           |VALUES (?, ?, ?, ?, ?, ?)
           |RETURNING id, user_id, date, need, category, amount, note""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setLong(1, userId)
        ps.setString(2, date)
        ps.setString(3, need)
        ps.setString(4, category)
        ps.setDouble(5, amount)
        ps.setString(6, note)
        Using.resource(ps.executeQuery()) { rs =>
          rs.next()
          mapCost(rs)
        }
      }
    }

  def updateCost(userId: Long, costId: Long, date: String, need: String, category: String, amount: Double, note: String): Option[Cost] =
    withConnection { conn =>
      val sql =
        """UPDATE costs
           |SET date = ?, need = ?, category = ?, amount = ?, note = ?
           |WHERE user_id = ? AND id = ?
           |RETURNING id, user_id, date, need, category, amount, note""".stripMargin
      Using.resource(conn.prepareStatement(sql)) { ps =>
        ps.setString(1, date)
        ps.setString(2, need)
        ps.setString(3, category)
        ps.setDouble(4, amount)
        ps.setString(5, note)
        ps.setLong(6, userId)
        ps.setLong(7, costId)
        Using.resource(ps.executeQuery()) { rs =>
          if (rs.next()) Some(mapCost(rs)) else None
        }
      }
    }

  def deleteCost(userId: Long, costId: Long): Either[String, Unit] = withConnection { conn =>
    val sql = "DELETE FROM costs WHERE user_id = ? AND id = ?"
    val affected = Using.resource(conn.prepareStatement(sql)) { ps =>
      ps.setLong(1, userId)
      ps.setLong(2, costId)
      ps.executeUpdate()
    }
    if (affected == 0) Left("Biaya tidak ditemukan.") else Right(())
  }

  private def queryList[A](conn: Connection, sql: String, bind: PreparedStatement => Unit, mapper: ResultSet => A): List[A] =
    Using.resource(conn.prepareStatement(sql)) { ps =>
      bind(ps)
      Using.resource(ps.executeQuery()) { rs =>
        val buf = ListBuffer.empty[A]
        while (rs.next()) {
          buf += mapper(rs)
        }
        buf.toList
      }
    }

  private def sumQuantity(conn: Connection, sql: String, params: Seq[Any]): Double =
    Using.resource(conn.prepareStatement(sql)) { ps =>
      params.zipWithIndex.foreach {
        case (v: Long, i)   => ps.setLong(i + 1, v)
        case (v: String, i) => ps.setString(i + 1, v)
        case (v: Double, i) => ps.setDouble(i + 1, v)
        case (None, i)      => setLongOrNull(ps, i + 1, None)
        case (other, i)     => ps.setObject(i + 1, other)
      }
      Using.resource(ps.executeQuery()) { rs =>
        if (rs.next()) rs.getDouble(1) else 0.0
      }
    }
}