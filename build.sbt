ThisBuild / scalaVersion := "3.3.6"
ThisBuild / version := "1.0.0"
ThisBuild / organization := "id.agristock"

lazy val root = (project in file(".")).settings(
  name := "AgriStock",
  fork := true,
  libraryDependencies ++= Seq(
    "com.lihaoyi" %% "cask" % "0.10.2",
    "com.lihaoyi" %% "upickle" % "4.1.0",
    "org.postgresql" % "postgresql" % "42.7.4",
    "com.zaxxer" % "HikariCP" % "6.2.1",
    "at.favre.lib" % "bcrypt" % "0.10.2"
  )
)