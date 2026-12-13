package models

import upickle.default.ReadWriter

case class AuthRequest(
  email: String = "",
  username: String = "",
  displayName: String = "",
  password: String = "",
  loginAsAdmin: Boolean = false
) derives ReadWriter

case class User(
  id: Long,
  email: String,
  username: String,
  displayName: String,
  role: String,
  createdAt: String,
  isActive: Boolean = true
) derives ReadWriter

case class AuthResponse(
  token: String,
  user: User
) derives ReadWriter

case class MessageResponse(
  message: String
) derives ReadWriter

case class ErrorResponse(
  error: String,
  message: String
) derives ReadWriter

case class Product(
  id: Long,
  userId: Long,
  name: String,
  category: String,
  unit: String,
  pricePerKg: Double,
  minStock: Double,
  date: String = ""
) derives ReadWriter

case class ProductWithStock(
  id: Long,
  userId: Long,
  name: String,
  category: String,
  unit: String,
  pricePerKg: Double,
  minStock: Double,
  stock: Double,
  lowStock: Boolean,
  date: String = ""
) derives ReadWriter

case class EnrichedProduct(
  id: Long,
  userId: Long,
  name: String,
  category: String,
  unit: String,
  pricePerKg: Double,
  minStock: Double,
  stock: Double,
  lowStock: Boolean,
  date: String = ""
) derives ReadWriter

case class ProductRequest(
  name: String,
  category: String,
  pricePerKg: Double,
  minStock: Double = 5.0,
  date: String = ""
) derives ReadWriter

case class Harvest(
  id: Long,
  userId: Long,
  productId: Long,
  productName: String,
  date: String,
  quantityKg: Double,
  note: String
) derives ReadWriter

case class HarvestRequest(
  productId: Long,
  date: String,
  quantityKg: Double,
  note: String = ""
) derives ReadWriter

case class Sale(
  id: Long,
  userId: Long,
  productId: Long,
  productName: String,
  date: String,
  quantityKg: Double,
  unitPrice: Double,
  totalPrice: Double
) derives ReadWriter

case class SaleRequest(
  productId: Long,
  date: String,
  quantityKg: Double
) derives ReadWriter

case class Cost(
  id: Long,
  userId: Long,
  date: String,
  need: String,
  category: String,
  amount: Double,
  note: String
) derives ReadWriter

case class CostRequest(
  date: String,
  need: String,
  category: String,
  amount: Double,
  note: String = ""
) derives ReadWriter

case class StockMovement(
  date: String,
  typeName: String,
  product: String,
  flow: String,
  quantity: Double
) derives ReadWriter

case class MonthlyRevenue(
  month: Int,
  revenue: Double
) derives ReadWriter

case class MonthlyRevenuePoint(
  month: Int,
  revenue: Double
) derives ReadWriter

case class DashboardResponse(
  productCount: Int,
  stock: Double,
  harvest: Double,
  sold: Double,
  revenue: Double,
  netRevenue: Double,
  annualRevenue: List[MonthlyRevenue]
) derives ReadWriter

case class DashboardSummary(
  productCount: Int,
  stock: Double,
  harvest: Double,
  sold: Double,
  revenue: Double,
  netRevenue: Double,
  annualRevenue: List[MonthlyRevenuePoint]
) derives ReadWriter

case class ProductReportRow(
  productId: Long,
  name: String,
  harvest: Double,
  sold: Double,
  stock: Double,
  revenue: Double
) derives ReadWriter

case class ReportResponse(
  revenue: Double,
  cost: Double,
  profit: Double,
  products: List[ProductReportRow]
) derives ReadWriter

case class BusinessReport(
  revenue: Double,
  cost: Double,
  profit: Double,
  products: List[ProductReportRow]
) derives ReadWriter

case class MemberMonitorSummary(
  userId: Long,
  email: String,
  username: String,
  displayName: String,
  role: String,
  createdAt: String,
  isActive: Boolean = true,
  productCount: Int,
  totalStockKg: Double,
  totalHarvestKg: Double,
  totalSoldKg: Double,
  totalRevenue: Double,
  totalCost: Double
) derives ReadWriter

case class AdminOverviewResponse(
  totalMembers: Int,
  totalProducts: Int,
  totalStockKg: Double,
  totalHarvestKg: Double,
  totalSoldKg: Double,
  totalRevenue: Double,
  members: List[MemberMonitorSummary]
) derives ReadWriter

case class AdminMemberDetailResponse(
  member: User,
  products: List[EnrichedProduct],
  harvests: List[Harvest],
  sales: List[Sale],
  costs: List[Cost]
) derives ReadWriter

case class AdminMemberSummaryResponse(
  member: User,
  year: Int,
  month: Int,
  dashboard: DashboardSummary,
  report: BusinessReport,
  products: List[EnrichedProduct],
  harvests: List[Harvest],
  sales: List[Sale],
  costs: List[Cost]
) derives ReadWriter

case class MemberStatusRequest(
  active: Boolean
) derives ReadWriter

case class ResetPasswordRequest(
  newPassword: String
) derives ReadWriter

case class UpdateMemberAccountRequest(
  email: String,
  displayName: String,
  active: Boolean,
  newPassword: Option[String] = None
) derives ReadWriter