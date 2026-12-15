package services

import models.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import scala.annotation.tailrec

object ValidationService:
  private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
  private val emailRegex    = "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$".r

  def isValidEmail(email: String): Boolean =
    email != null && emailRegex.pattern.matcher(email.trim).matches()

  def isValidDate(dateStr: String): Boolean =
    try
      if dateStr == null || dateStr.trim.isEmpty then false
      else
        LocalDate.parse(dateStr.trim, dateFormatter)
        true
    catch
      case _: Exception => false

  def isPositiveNumber(value: Double): Boolean =
    !value.isNaN && !value.isInfinite && value > 0.0

  def isNonNegativeNumber(value: Double): Boolean =
    !value.isNaN && !value.isInfinite && value >= 0.0

  def isValidCategory(category: String): Boolean =
    category == "Produksi" || category == "Operasional"

  def validateProduct(req: ProductRequest): Either[String, Unit] =
    if req.name == null || req.name.trim.isEmpty then
      Left("Nama produk wajib diisi.")
    else if req.category == null || req.category.trim.isEmpty then
      Left("Kategori produk wajib diisi.")
    else if !isPositiveNumber(req.pricePerKg) then
      Left("Harga per kg harus lebih dari 0.")
    else if !isNonNegativeNumber(req.minStock) then
      Left("Batas stok minimum tidak boleh negatif.")
    else if req.date != null && req.date.trim.nonEmpty && !isValidDate(req.date) then
      Left("Tanggal produk tidak valid (gunakan format YYYY-MM-DD).")
    else
      Right(())

  def validateHarvest(req: HarvestRequest): Either[String, Unit] =
    if req.productId <= 0 then
      Left("Produk panen wajib dipilih.")
    else if !isValidDate(req.date) then
      Left("Tanggal panen tidak valid (gunakan format YYYY-MM-DD).")
    else if !isPositiveNumber(req.quantityKg) then
      Left("Jumlah panen harus lebih dari 0.")
    else
      Right(())

  def validateSale(req: SaleRequest): Either[String, Unit] =
    if req.productId <= 0 then
      Left("Produk penjualan wajib dipilih.")
    else if !isValidDate(req.date) then
      Left("Tanggal penjualan tidak valid (gunakan format YYYY-MM-DD).")
    else if !isPositiveNumber(req.quantityKg) then
      Left("Jumlah penjualan harus lebih dari 0.")
    else
      Right(())

  def validateCost(req: CostRequest): Either[String, Unit] =
    if req.need == null || req.need.trim.isEmpty then
      Left("Kebutuhan biaya wajib diisi.")
    else if !isValidDate(req.date) then
      Left("Tanggal biaya tidak valid (gunakan format YYYY-MM-DD).")
    else if !isValidCategory(req.category) then
      Left("Kategori biaya harus 'Produksi' atau 'Operasional'.")
    else if !isPositiveNumber(req.amount) then
      Left("Nominal biaya harus lebih dari 0.")
    else
      Right(())

object InventoryService:
  def harvestTotal(productId: Long, harvests: List[Harvest]): Double =
    harvests.filter(_.productId == productId).map(_.quantityKg).sum

  def soldTotal(productId: Long, sales: List[Sale]): Double =
    sales.filter(_.productId == productId).map(_.quantityKg).sum

  def stock(productId: Long, harvests: List[Harvest], sales: List[Sale]): Double =
    harvestTotal(productId, harvests) - soldTotal(productId, sales)

  def enrichProducts(
    products: List[Product],
    harvests: List[Harvest],
    sales: List[Sale]
  ): List[ProductWithStock] =
    products.map { p =>
      val currentStock = stock(p.id, harvests, sales)
      ProductWithStock(
        id         = p.id,
        userId     = p.userId,
        name       = p.name,
        category   = p.category,
        unit       = p.unit,
        pricePerKg = p.pricePerKg,
        minStock   = p.minStock,
        stock      = currentStock,
        lowStock   = currentStock <= p.minStock,
        date       = p.date
      )
    }

  def movements(harvests: List[Harvest], sales: List[Sale]): List[StockMovement] =
    val inMovements = harvests.map { h =>
      StockMovement(
        date     = h.date,
        typeName = "Panen",
        product  = h.productName,
        flow     = "Masuk",
        quantity = h.quantityKg
      )
    }
    val outMovements = sales.map { s =>
      StockMovement(
        date     = s.date,
        typeName = "Penjualan",
        product  = s.productName,
        flow     = "Keluar",
        quantity = s.quantityKg
      )
    }
    (inMovements ++ outMovements).sortBy(_.date).reverse

  def buildDashboard(
    year: Int,
    month: Int,
    products: List[ProductWithStock],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost]
  ): DashboardResponse =
    val ymPrefix = f"$year%04d-$month%02d"
    val yPrefix  = f"$year%04d"

    val totalStock   = products.map(_.stock).sum
    val monthHarvest = harvests.filter(_.date.startsWith(ymPrefix)).map(_.quantityKg).sum
    val monthSold    = sales.filter(_.date.startsWith(ymPrefix)).map(_.quantityKg).sum
    val monthRevenue = ReportService.revenueForPeriod(sales, ymPrefix)
    val monthCost    = costs.filter(_.date.startsWith(ymPrefix)).map(_.amount).sum
    val monthNet     = monthRevenue - monthCost

    val annualSeries = (1 to 12).map { m =>
      val p = f"$yPrefix-$m%02d"
      MonthlyRevenue(m, ReportService.revenueForPeriod(sales, p))
    }.toList

    DashboardResponse(
      productCount  = products.size,
      stock         = totalStock,
      harvest       = monthHarvest,
      sold          = monthSold,
      revenue       = monthRevenue,
      netRevenue    = monthNet,
      annualRevenue = annualSeries
    )

object ReportService:
  @tailrec
  def sumSalesRecursive(sales: List[Sale], acc: Double = 0.0): Double =
    sales match
      case Nil          => acc
      case head :: tail => sumSalesRecursive(tail, acc + head.totalPrice)

  def revenueForPeriod(sales: List[Sale], periodPrefix: String): Double =
    val selectSalesForPeriod: List[Sale] => List[Sale] =
      _.filter(_.date.startsWith(periodPrefix))
    val calculateRevenue: List[Sale] => Double =
      selected => sumSalesRecursive(selected)
    (selectSalesForPeriod andThen calculateRevenue)(sales)

  def buildDashboard(
    products: List[ProductWithStock],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost],
    year: Int,
    month: Int
  ): DashboardResponse =
    InventoryService.buildDashboard(year, month, products, harvests, sales, costs)

  def buildReport(
    products: List[ProductWithStock],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost]
  ): ReportResponse =
    val totalRev  = sumSalesRecursive(sales)
    val totalCost = costs.map(_.amount).sum
    val rows = products.map { p =>
      val h   = InventoryService.harvestTotal(p.id, harvests)
      val s   = InventoryService.soldTotal(p.id, sales)
      val rev = sumSalesRecursive(sales.filter(_.productId == p.id))
      ProductReportRow(p.id, p.name, h, s, p.stock, rev)
    }
    ReportResponse(totalRev, totalCost, totalRev - totalCost, rows)