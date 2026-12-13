package controllers

import cask.*
import models.*
import services.InventoryService
import upickle.default.{read, write}

class AdminController extends Routes:
  private def buildDashboard(
    year: Int,
    month: Int,
    products: List[Product],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost]
  ): DashboardSummary =
    val ymPrefix = f"$year%04d-$month%02d"

    val periodProducts = products.filter { p =>
      val d = Option(p.date).getOrElse("").trim
      d.startsWith(ymPrefix)
    }

    val harvestMonth = harvests.filter(_.date.startsWith(ymPrefix)).map(_.quantityKg).sum
    val soldMonth    = sales.filter(_.date.startsWith(ymPrefix)).map(_.quantityKg).sum
    val revMonth     = sales.filter(_.date.startsWith(ymPrefix)).map(_.totalPrice).sum
    val costMonth    = costs.filter(_.date.startsWith(ymPrefix)).map(_.amount).sum

    val stockTotal = periodProducts.map(p => InventoryService.stock(p.id, harvests, sales)).sum

    val annual = (1 to 12).map { m =>
      val pfx = f"$year%04d-$m%02d"
      val r   = sales.filter(_.date.startsWith(pfx)).map(_.totalPrice).sum
      MonthlyRevenuePoint(m, r)
    }.toList

    DashboardSummary(
      productCount  = periodProducts.size,
      stock         = stockTotal,
      harvest       = harvestMonth,
      sold          = soldMonth,
      revenue       = revMonth,
      netRevenue    = revMonth - costMonth,
      annualRevenue = annual
    )

  private def buildReport(
    products: List[Product],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost]
  ): BusinessReport =
    val totalRev  = sales.map(_.totalPrice).sum
    val totalCost = costs.map(_.amount).sum
    val rows = products.map { p =>
      val h  = harvests.filter(_.productId == p.id).map(_.quantityKg).sum
      val s  = sales.filter(_.productId == p.id).map(_.quantityKg).sum
      val r  = sales.filter(_.productId == p.id).map(_.totalPrice).sum
      val st = InventoryService.stock(p.id, harvests, sales)
      ProductReportRow(p.id, p.name, h, s, st, r)
    }
    BusinessReport(
      revenue  = totalRev,
      cost     = totalCost,
      profit   = totalRev - totalCost,
      products = rows
    )

  @get("/api/admin/overview")
  def overview(req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_)   => Response(write(Database.getAdminOverview()), statusCode = 200)

  @get("/api/admin/members/:id")
  def memberDetail(id: Long, req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        Database.getAdminMemberDetail(id) match
          case Right(detail) => Response(write(detail), statusCode = 200)
          case Left(err)     => AuthHelper.errResp(err, 403)

  @get("/api/admin/members/:id/summary")
  def memberSummary(id: Long, year: Int, month: Int, req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        Database.getAdminMemberDetail(id) match
          case Left(err) => AuthHelper.errResp(err, 403)
          case Right(detail) =>
            val y = if year >= 1 && year <= 9999 then year else java.time.LocalDate.now().getYear
            val m = if month >= 1 && month <= 12 then month else java.time.LocalDate.now().getMonthValue
            val rawProducts = Database.listProducts(id)
            val dash = buildDashboard(y, m, rawProducts, detail.harvests, detail.sales, detail.costs)
            val rep  = buildReport(rawProducts, detail.harvests, detail.sales, detail.costs)
            Response(
              write(
                AdminMemberSummaryResponse(
                  member    = detail.member,
                  year      = y,
                  month     = m,
                  dashboard = dash,
                  report    = rep,
                  products  = detail.products,
                  harvests  = detail.harvests,
                  sales     = detail.sales,
                  costs     = detail.costs
                )
              ),
              statusCode = 200
            )

  @put("/api/admin/members/:id")
  def updateMemberAccount(id: Long, req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        try
          val body = read[UpdateMemberAccountRequest](req.text())
          Database.adminUpdateMemberAccount(
            memberId       = id,
            rawEmail       = body.email,
            rawDisplayName = body.displayName,
            active         = body.active,
            newPasswordOpt = body.newPassword
          ) match
            case Right(_)  => Response(write(MessageResponse("Data akun anggota berhasil diperbarui.")), statusCode = 200)
            case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Format data pembaruan akun tidak valid.", 400)

  @put("/api/admin/members/:id/status")
  def setMemberStatus(id: Long, req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        try
          val body = read[MemberStatusRequest](req.text())
          Database.setMemberActiveStatus(id, body.active) match
            case Right(_) =>
              val msg = if body.active then "Akun anggota berhasil diaktifkan." else "Akun anggota berhasil dinonaktifkan."
              Response(write(MessageResponse(msg)), statusCode = 200)
            case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Format permintaan status akun tidak valid.", 400)

  @put("/api/admin/members/:id/password")
  def resetMemberPassword(id: Long, req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        try
          val body = read[ResetPasswordRequest](req.text())
          Database.adminResetMemberPassword(id, body.newPassword) match
            case Right(_)  => Response(write(MessageResponse("Kata sandi anggota berhasil direset.")), statusCode = 200)
            case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Format permintaan reset sandi tidak valid.", 400)

  initialize()