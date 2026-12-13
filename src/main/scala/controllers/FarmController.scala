package controllers

import cask.*
import models.*
import services.{InventoryService, ReportService, ValidationService}
import upickle.default.{read, write}

class FarmController extends Routes:

  @get("/api/dashboard/:year/:month")
  def getDashboard(year: Int, month: Int, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        val products = Database.listProducts(user.id)
        val harvests = Database.listHarvests(user.id)
        val sales    = Database.listSales(user.id)
        val costs    = Database.listCosts(user.id)
        val enriched = InventoryService.enrichProducts(products, harvests, sales)
        val dash     = ReportService.buildDashboard(enriched, harvests, sales, costs, year, month)
        Response(write(dash), statusCode = 200)

  @get("/api/products")
  def getProducts(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        val products = Database.listProducts(user.id)
        val harvests = Database.listHarvests(user.id)
        val sales    = Database.listSales(user.id)
        Response(write(InventoryService.enrichProducts(products, harvests, sales)), statusCode = 200)

  @post("/api/products")
  def postProduct(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        try
          val body = read[ProductRequest](req.text())
          ValidationService.validateProduct(body) match
            case Left(err) => AuthHelper.errResp(err, 400)
            case Right(_) =>
              val created = Database.createProduct(user.id, body)
              Response(write(created), statusCode = 200)
        catch
          case _: Exception => AuthHelper.errResp("Data produk tidak valid.", 400)

  @put("/api/products/:id")
  def putProduct(id: Long, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        try
          val body = read[ProductRequest](req.text())
          ValidationService.validateProduct(body) match
            case Left(err) => AuthHelper.errResp(err, 400)
            case Right(_) =>
              Database.updateProduct(user.id, id, body) match
                case Right(_)  => Response(write(MessageResponse("Produk berhasil diperbarui.")), statusCode = 200)
                case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Data produk tidak valid.", 400)

  @delete("/api/products/:id")
  def delProduct(id: Long, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        Database.deleteProduct(user.id, id) match
          case Right(_)  => Response(write(MessageResponse("Produk berhasil dihapus.")), statusCode = 200)
          case Left(err) => AuthHelper.errResp(err, 400)

  @get("/api/harvests")
  def getHarvests(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp)  => resp
      case Right(user) => Response(write(Database.listHarvests(user.id)), statusCode = 200)

  @post("/api/harvests")
  def postHarvest(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        try
          val body = read[HarvestRequest](req.text())
          ValidationService.validateHarvest(body) match
            case Left(err) => AuthHelper.errResp(err, 400)
            case Right(_) =>
              Database.createHarvest(user.id, body) match
                case Right(_)  => Response(write(MessageResponse("Data panen berhasil dicatat.")), statusCode = 200)
                case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Data panen tidak valid.", 400)

  @put("/api/harvests/:id")
  def putHarvest(id: Long, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        try
          val body = read[HarvestRequest](req.text())
          ValidationService.validateHarvest(body) match
            case Left(err) => AuthHelper.errResp(err, 400)
            case Right(_) =>
              Database.updateHarvest(user.id, id, body) match
                case Right(_)  => Response(write(MessageResponse("Data panen berhasil diperbarui.")), statusCode = 200)
                case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Data panen tidak valid.", 400)

  @delete("/api/harvests/:id")
  def delHarvest(id: Long, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        Database.deleteHarvest(user.id, id) match
          case Right(_)  => Response(write(MessageResponse("Data panen berhasil dihapus.")), statusCode = 200)
          case Left(err) => AuthHelper.errResp(err, 400)

  @get("/api/sales")
  def getSales(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp)  => resp
      case Right(user) => Response(write(Database.listSales(user.id)), statusCode = 200)

  @post("/api/sales")
  def postSale(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        try
          val body = read[SaleRequest](req.text())
          if !ValidationService.isValidDate(body.date) || body.quantityKg <= 0 then
            AuthHelper.errResp("Tanggal atau jumlah penjualan tidak valid.", 400)
          else
            Database.createSale(user.id, body) match
              case Right(_)  => Response(write(MessageResponse("Transaksi penjualan berhasil dicatat.")), statusCode = 200)
              case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Data penjualan tidak valid.", 400)

  @put("/api/sales/:id")
  def putSale(id: Long, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        try
          val body = read[SaleRequest](req.text())
          if !ValidationService.isValidDate(body.date) || body.quantityKg <= 0 then
            AuthHelper.errResp("Tanggal atau jumlah penjualan tidak valid.", 400)
          else
            Database.updateSale(user.id, id, body) match
              case Right(_)  => Response(write(MessageResponse("Transaksi penjualan berhasil diperbarui.")), statusCode = 200)
              case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Data penjualan tidak valid.", 400)

  @delete("/api/sales/:id")
  def delSale(id: Long, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        Database.deleteSale(user.id, id) match
          case Right(_)  => Response(write(MessageResponse("Transaksi penjualan berhasil dihapus.")), statusCode = 200)
          case Left(err) => AuthHelper.errResp(err, 400)

  @get("/api/costs")
  def getCosts(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp)  => resp
      case Right(user) => Response(write(Database.listCosts(user.id)), statusCode = 200)

  @post("/api/costs")
  def postCost(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        try
          val body = read[CostRequest](req.text())
          ValidationService.validateCost(body) match
            case Left(err) => AuthHelper.errResp(err, 400)
            case Right(_) =>
              Database.createCost(user.id, body)
              Response(write(MessageResponse("Biaya usaha berhasil dicatat.")), statusCode = 200)
        catch
          case _: Exception => AuthHelper.errResp("Data biaya tidak valid.", 400)

  @delete("/api/costs/:id")
  def delCost(id: Long, req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        Database.deleteCost(user.id, id) match
          case Right(_)  => Response(write(MessageResponse("Data biaya berhasil dihapus.")), statusCode = 200)
          case Left(err) => AuthHelper.errResp(err, 400)

  @get("/api/movements")
  def getMovements(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        val harvests = Database.listHarvests(user.id)
        val sales    = Database.listSales(user.id)
        Response(write(InventoryService.movements(harvests, sales)), statusCode = 200)

  @get("/api/reports")
  def getReports(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Left(resp) => resp
      case Right(user) =>
        val products = Database.listProducts(user.id)
        val harvests = Database.listHarvests(user.id)
        val sales    = Database.listSales(user.id)
        val costs    = Database.listCosts(user.id)
        val enriched = InventoryService.enrichProducts(products, harvests, sales)
        Response(write(ReportService.buildReport(enriched, harvests, sales, costs)), statusCode = 200)

  initialize()