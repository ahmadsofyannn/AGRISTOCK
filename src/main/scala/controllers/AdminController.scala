package controllers

import cask.*
import models.*
import services.{InventoryService, ReportService}
import upickle.default.{read, write}

class AdminController extends Routes:
  private def toProductWithStock(
    products: List[Product],
    harvests: List[Harvest],
    sales: List[Sale]
  ): List[ProductWithStock] =
    InventoryService.enrichProducts(products, harvests, sales)

  private def buildMemberDashboard(
    year: Int,
    month: Int,
    products: List[Product],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost]
  ): DashboardSummary =
    val ymPrefix = f"$year%04d-$month%02d"
    val enriched = toProductWithStock(products, harvests, sales)
    val periodProducts = enriched.filter(_.date.trim.startsWith(ymPrefix))
    val base = ReportService.buildDashboard(periodProducts, harvests, sales, costs, year, month)
    DashboardSummary(
      productCount  = base.productCount,
      stock         = base.stock,
      harvest       = base.harvest,
      sold          = base.sold,
      revenue       = base.revenue,
      netRevenue    = base.netRevenue,
      annualRevenue = base.annualRevenue.map(pt => MonthlyRevenuePoint(pt.month, pt.revenue))
    )

  private def buildMemberReport(
    products: List[Product],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost]
  ): BusinessReport =
    val enriched = toProductWithStock(products, harvests, sales)
    val base = ReportService.buildReport(enriched, harvests, sales, costs)
    BusinessReport(
      revenue  = base.revenue,
      cost     = base.cost,
      profit   = base.profit,
      products = base.products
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
            val now = java.time.LocalDate.now()
            val y = if year >= 1 && year <= 9999 then year else now.getYear
            val m = if month >= 1 && month <= 12 then month else now.getMonthValue
            val rawProducts = Database.listProducts(id)
            val dash = buildMemberDashboard(y, m, rawProducts, detail.harvests, detail.sales, detail.costs)
            val rep  = buildMemberReport(rawProducts, detail.harvests, detail.sales, detail.costs)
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