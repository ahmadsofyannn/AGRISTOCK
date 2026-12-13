package controllers

import cask.*
import models.*
import services.ReportService
import upickle.default.{read, write, writeJs}

class AdminController extends Routes:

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
          case Left(err)     => AuthHelper.errResp(err, 404)

  @get("/api/admin/members/:id/summary")
  def memberSummary(id: Long, year: Int = 2026, month: Int = 12, req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        Database.getAdminMemberDetail(id) match
          case Left(err) => AuthHelper.errResp(err, 404)
          case Right(detail) =>
            val y      = if year >= 1 && year <= 9999 then year else 2026
            val m      = if month >= 1 && month <= 12 then month else 12
            val dash   = ReportService.buildDashboard(detail.products, detail.harvests, detail.sales, detail.costs, y, m)
            val report = ReportService.buildReport(detail.products, detail.harvests, detail.sales, detail.costs)
            val payload = ujson.Obj(
              "member"    -> writeJs(detail.member),
              "dashboard" -> writeJs(dash),
              "report"    -> writeJs(report),
              "products"  -> writeJs(detail.products),
              "harvests"  -> writeJs(detail.harvests),
              "sales"     -> writeJs(detail.sales),
              "costs"     -> writeJs(detail.costs)
            )
            Response(ujson.write(payload), statusCode = 200)

  @put("/api/admin/members/:id/password")
  def resetMemberPassword(id: Long, req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        try
          val body = read[ResetPasswordRequest](req.text())
          Database.adminResetMemberPassword(id, body.newPassword) match
            case Right(_)  => Response(write(MessageResponse("Kata sandi anggota berhasil diperbarui.")), statusCode = 200)
            case Left(err) => AuthHelper.errResp(err, 400)
        catch
          case _: Exception => AuthHelper.errResp("Permintaan reset sandi tidak valid.", 400)

  initialize()