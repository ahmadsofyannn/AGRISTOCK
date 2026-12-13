package controllers

import cask.*
import models.*
import upickle.default.{read, write}

object AuthHelper:
  def extractToken(req: Request): Option[String] =
    req.headers.get("authorization").flatMap(_.headOption) match
      case Some(h) if h.toLowerCase.startsWith("bearer ") =>
        Some(h.substring(7).trim).filter(_.nonEmpty)
      case _ =>
        req.cookies.get("agristock_token").map(_.value).filter(_.nonEmpty)

  def requireUser(req: Request): Either[Response[String], User] =
    extractToken(req).flatMap(Database.getUserByToken) match
      case Some(u) => Right(u)
      case None    => Left(errResp("Sesi tidak valid atau telah berakhir.", 401))

  def requireAdmin(req: Request): Either[Response[String], User] =
    requireUser(req).flatMap { user =>
      if user.role == "admin" then Right(user)
      else Left(errResp("Akses ditolak. Khusus administrator.", 403))
    }

  def errResp(msg: String, code: Int): Response[String] =
    Response(write(ErrorResponse(msg, msg)), statusCode = code)

  def sessionCookie(token: String, maxAgeSeconds: Int): Cookie =
    Cookie("agristock_token", token, path = "/", maxAge = maxAgeSeconds, httpOnly = true)

class AuthController extends Routes:
  @post("/api/register")
  def register(req: Request): Response[String] =
    try
      val body = read[AuthRequest](req.text())
      val emailVal = if body.email.trim.nonEmpty then body.email else body.username
      Database.registerUser(emailVal, body.displayName, body.password) match
        case Right(res) =>
          Database.deleteSession(res.token)
          Response(
            write(MessageResponse("daftar akun berhasil")),
            statusCode = 200,
            cookies = Seq(AuthHelper.sessionCookie("", 0))
          )
        case Left(err) => AuthHelper.errResp(err, 400)
    catch
      case _: Exception => AuthHelper.errResp("Format data pendaftaran tidak valid.", 400)

  @post("/api/login")
  def login(req: Request): Response[String] =
    try
      val body = read[AuthRequest](req.text())
      val idVal = if body.email.trim.nonEmpty then body.email else body.username
      Database.loginUser(idVal, body.password) match
        case Right(res) =>
          if body.loginAsAdmin && res.user.role != "admin" then
            Database.deleteSession(res.token)
            AuthHelper.errResp("Akun ini bukan akun administrator.", 403)
          else
            Response(
              write(res),
              statusCode = 200,
              cookies = Seq(AuthHelper.sessionCookie(res.token, 7 * 24 * 3600))
            )
        case Left(err) => AuthHelper.errResp(err, 401)
    catch
      case _: Exception => AuthHelper.errResp("Format data login tidak valid.", 400)

  @post("/api/logout")
  def logout(req: Request): Response[String] =
    AuthHelper.extractToken(req).foreach(Database.deleteSession)
    Response(
      write(MessageResponse("Berhasil keluar dari akun.")),
      statusCode = 200,
      cookies = Seq(AuthHelper.sessionCookie("", 0))
    )

  @get("/api/session")
  def session(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Right(user) => Response(write(user), statusCode = 200)
      case Left(resp)  => resp

  @get("/api/me")
  def me(req: Request): Response[String] =
    AuthHelper.requireUser(req) match
      case Right(user) => Response(write(user), statusCode = 200)
      case Left(resp)  => resp

  initialize()