package agristock

import cask.*
import controllers.*
import models.Database

import java.nio.file.{Files, Paths}
import scala.io.Source
import scala.util.Using

object Main extends MainRoutes:
  override def host: String = sys.env.getOrElse("HOST", "0.0.0.0")
  override def port: Int = sys.env.getOrElse("PORT", "8080").toInt

  private def readResource(fileName: String): String =
    val localPath = Paths.get("src/main/resources", fileName)
    if Files.exists(localPath) then Files.readString(localPath)
    else Using.resource(Source.fromResource(fileName))(_.mkString)

  @get("/")
  def index(): Response[String] =
    Response(
      readResource("index.html"),
      statusCode = 200,
      headers = Seq("Content-Type" -> "text/html; charset=utf-8")
    )

  @get("/admin")
  def adminPage(req: Request): Response[String] =
    AuthHelper.requireAdmin(req) match
      case Left(resp) => resp
      case Right(_) =>
        Response(
          readResource("index.html"),
          statusCode = 200,
          headers = Seq("Content-Type" -> "text/html; charset=utf-8")
        )

  @get("/app.css")
  def appCss(): Response[String] =
    Response(
      readResource("app.css"),
      statusCode = 200,
      headers = Seq("Content-Type" -> "text/css; charset=utf-8")
    )

  @get("/app.js")
  def appJs(): Response[String] =
    Response(
      readResource("app.js"),
      statusCode = 200,
      headers = Seq("Content-Type" -> "application/javascript; charset=utf-8")
    )

  @get("/admin.js")
  def adminJs(): Response[String] =
    Response(
      readResource("admin.js"),
      statusCode = 200,
      headers = Seq("Content-Type" -> "application/javascript; charset=utf-8")
    )

  override def allRoutes = Seq(
    this,
    new AuthController(),
    new FarmController(),
    new AdminController()
  )

  Database.init()
  initialize()