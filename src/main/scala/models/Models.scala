package models

import upickle.default.{ReadWriter, macroRW}

case class User(
  id: Long,
  email: String,
  username: String,
  displayName: String,
  role: String,
  createdAt: String
)
object User:
  given ReadWriter[User] = macroRW

case class Product(
  id: Long,
  userId: Long,
  name: String,
  category: String,
  unit: String,
  pricePerKg: Double,
  minStock: Double
)
object Product:
  given ReadWriter[Product] = macroRW

case class ProductWithStock(
  id: Long,
  name: String,
  category: String,
  unit: String,
  pricePerKg: Double,
  minStock: Double,
  stock: Double,
  lowStock: Boolean
)
object ProductWithStock:
  given ReadWriter[ProductWithStock] = macroRW

case class Harvest(
  id: Long,
  userId: Long,
  productId: Long,
  productName: String,
  date: String,
  quantityKg: Double,
  note: String
)
object Harvest:
  given ReadWriter[Harvest] = macroRW

case class Sale(
  id: Long,
  userId: Long,
  productId: Long,
  productName: String,
  date: String,
  quantityKg: Double,
  unitPrice: Double,
  totalPrice: Double
)
object Sale:
  given ReadWriter[Sale] = macroRW

case class Cost(
  id: Long,
  userId: Long,
  date: String,
  need: String,
  category: String,
  amount: Double,
  note: String
)
object Cost:
  given ReadWriter[Cost] = macroRW

case class StockMovement(
  date: String,
  `type`: String,
  product: String,
  flow: String,
  quantity: Double
)
object StockMovement:
  given ReadWriter[StockMovement] = macroRW

case class MonthlyRevenue(
  month: Int,
  revenue: Double
)
object MonthlyRevenue:
  given ReadWriter[MonthlyRevenue] = macroRW

case class DashboardResponse(
  productCount: Int,
  stock: Double,
  harvest: Double,
  sold: Double,
  revenue: Double,
  netRevenue: Double,
  annualRevenue: List[MonthlyRevenue]
)
object DashboardResponse:
  given ReadWriter[DashboardResponse] = macroRW

case class ProductReportRow(
  id: Long,
  name: String,
  harvest: Double,
  sold: Double,
  stock: Double,
  revenue: Double
)
object ProductReportRow:
  given ReadWriter[ProductReportRow] = macroRW

case class ReportResponse(
  revenue: Double,
  cost: Double,
  profit: Double,
  products: List[ProductReportRow]
)
object ReportResponse:
  given ReadWriter[ReportResponse] = macroRW

// Admin Models
case class MemberMonitorSummary(
  userId: Long,
  email: String,
  username: String,
  displayName: String,
  role: String,
  createdAt: String,
  productCount: Int,
  totalStockKg: Double,
  totalHarvestKg: Double,
  totalSoldKg: Double,
  totalRevenue: Double,
  totalCost: Double
)
object MemberMonitorSummary:
  given ReadWriter[MemberMonitorSummary] = macroRW

case class AdminOverviewResponse(
  totalMembers: Int,
  totalProducts: Int,
  totalStockKg: Double,
  totalHarvestKg: Double,
  totalSoldKg: Double,
  totalRevenue: Double,
  members: List[MemberMonitorSummary]
)
object AdminOverviewResponse:
  given ReadWriter[AdminOverviewResponse] = macroRW

case class AdminMemberDetailResponse(
  member: User,
  products: List[ProductWithStock],
  harvests: List[Harvest],
  sales: List[Sale],
  costs: List[Cost]
)
object AdminMemberDetailResponse:
  given ReadWriter[AdminMemberDetailResponse] = macroRW

// Request & Response DTOs
case class AuthRequest(
  email: String = "",
  username: String = "",
  password: String = "",
  displayName: String = "",
  loginAsAdmin: Boolean = false
)
object AuthRequest:
  given ReadWriter[AuthRequest] = macroRW

case class AuthResponse(
  token: String,
  user: User
)
object AuthResponse:
  given ReadWriter[AuthResponse] = macroRW

case class ProductRequest(
  name: String,
  category: String,
  pricePerKg: Double,
  minStock: Double
)
object ProductRequest:
  given ReadWriter[ProductRequest] = macroRW

case class HarvestRequest(
  productId: Long,
  date: String,
  quantityKg: Double,
  note: String = ""
)
object HarvestRequest:
  given ReadWriter[HarvestRequest] = macroRW

case class SaleRequest(
  productId: Long,
  date: String,
  quantityKg: Double
)
object SaleRequest:
  given ReadWriter[SaleRequest] = macroRW

case class CostRequest(
  date: String,
  need: String,
  category: String,
  amount: Double,
  note: String = ""
)
object CostRequest:
  given ReadWriter[CostRequest] = macroRW

case class ResetPasswordRequest(
  newPassword: String
)
object ResetPasswordRequest:
  given ReadWriter[ResetPasswordRequest] = macroRW

case class ErrorResponse(
  error: String,
  message: String
)
object ErrorResponse:
  given ReadWriter[ErrorResponse] = macroRW

case class MessageResponse(
  message: String
)
object MessageResponse:
  given ReadWriter[MessageResponse] = macroRW