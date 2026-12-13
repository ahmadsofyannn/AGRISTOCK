package services

import models.*
import scala.annotation.tailrec
import java.time.LocalDate
import scala.util.Try

object ValidationService:
  def isValidEmail(email: String): Boolean =
    email != null && email.trim.matches("""^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$""")

  def isValidDate(dateStr: String): Boolean =
    dateStr != null && dateStr.matches("""^\d{4}-\d{2}-\d{2}$""") && Try(LocalDate.parse(dateStr)).isSuccess

  def validateProduct(req: ProductRequest): Either[String, Unit] =
    if req.name.trim.isEmpty then Left("Nama produk wajib diisi.")
    else if req.category.trim.isEmpty then Left("Kategori produk wajib diisi.")
    else if req.pricePerKg <= 0 then Left("Harga per kg harus lebih dari 0.")
    else if req.minStock < 0 then Left("Batas minimum stok tidak boleh negatif.")
    else Right(())

  def validateHarvest(req: HarvestRequest): Either[String, Unit] =
    if req.productId <= 0 then Left("Produk harus dipilih.")
    else if !isValidDate(req.date) then Left("Format tanggal tidak valid (YYYY-MM-DD).")
    else if req.quantityKg <= 0 then Left("Jumlah panen harus lebih dari 0 kg.")
    else Right(())

  def validateCost(req: CostRequest): Either[String, Unit] =
    if !isValidDate(req.date) then Left("Format tanggal tidak valid (YYYY-MM-DD).")
    else if req.need.trim.isEmpty then Left("Kebutuhan biaya wajib diisi.")
    else if req.category != "Produksi" && req.category != "Operasional" then
      Left("Kategori biaya harus Produksi atau Operasional.")
    else if req.amount <= 0 then Left("Nominal biaya harus lebih dari 0.")
    else Right(())

object InventoryService:
  def stock(productId: Long, harvests: List[Harvest], sales: List[Sale]): Double =
    val totalIn  = harvests.filter(_.productId == productId).map(_.quantityKg).sum
    val totalOut = sales.filter(_.productId == productId).map(_.quantityKg).sum
    math.max(0.0, totalIn - totalOut)

  def enrichProducts(
    products: List[Product],
    harvests: List[Harvest],
    sales: List[Sale]
  ): List[ProductWithStock] =
    products.map { p =>
      val currentStock = stock(p.id, harvests, sales)
      ProductWithStock(
        id         = p.id,
        name       = p.name,
        category   = p.category,
        unit       = p.unit,
        pricePerKg = p.pricePerKg,
        minStock   = p.minStock,
        stock      = currentStock,
        lowStock   = currentStock <= p.minStock
      )
    }

  def movements(harvests: List[Harvest], sales: List[Sale]): List[StockMovement] =
    val inMoves = harvests.map(h => StockMovement(h.date, "Panen", h.productName, "Masuk", h.quantityKg))
    val outMoves = sales.map(s => StockMovement(s.date, "Penjualan", s.productName, "Keluar", -s.quantityKg))
    (inMoves ++ outMoves).sortBy(_.date).reverse

object ReportService:
  def revenue(sales: List[Sale]): Double =
    @tailrec
    def accumulate(remaining: List[Sale], total: Double): Double = remaining match
      case Nil          => total
      case head :: tail => accumulate(tail, total + head.totalPrice)
    accumulate(sales, 0.0)

  def revenueForPeriod(items: List[Sale], period: String): Double =
    val selectPeriod: List[Sale] => List[Sale] = sales => sales.filter(_.date.startsWith(period))
    val calculateRevenue: List[Sale] => Double = revenue
    selectPeriod.andThen(calculateRevenue)(items)

  def buildDashboard(
    products: List[ProductWithStock],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost],
    year: Int,
    month: Int
  ): DashboardResponse =
    val periodPrefix = f"$year%04d-$month%02d"
    val harvestsUpTo = harvests.filter(_.date.take(7) <= periodPrefix)
    val salesUpTo    = sales.filter(_.date.take(7) <= periodPrefix)
    val stockAtMonth = products.map(p => stockAt(p.id, harvestsUpTo, salesUpTo)).sum

    val monthHarvest = harvests.filter(_.date.startsWith(periodPrefix)).map(_.quantityKg).sum
    val monthSold    = sales.filter(_.date.startsWith(periodPrefix)).map(_.quantityKg).sum
    val monthRev     = revenueForPeriod(sales, periodPrefix)
    val monthCost    = costs.filter(_.date.startsWith(periodPrefix)).map(_.amount).sum

    val annual = (1 to 12).toList.map { m =>
      val p = f"$year%04d-$m%02d"
      MonthlyRevenue(m, revenueForPeriod(sales, p))
    }

    DashboardResponse(
      productCount  = products.size,
      stock         = stockAtMonth,
      harvest       = monthHarvest,
      sold          = monthSold,
      revenue       = monthRev,
      netRevenue    = monthRev - monthCost,
      annualRevenue = annual
    )

  def buildReport(
    products: List[ProductWithStock],
    harvests: List[Harvest],
    sales: List[Sale],
    costs: List[Cost]
  ): ReportResponse =
    val totalRev  = revenue(sales)
    val totalCost = costs.map(_.amount).sum
    val rows = products.map { p =>
      val pHarvest = harvests.filter(_.productId == p.id).map(_.quantityKg).sum
      val pSold    = sales.filter(_.productId == p.id).map(_.quantityKg).sum
      val pRev     = revenue(sales.filter(_.productId == p.id))
      ProductReportRow(p.id, p.name, pHarvest, pSold, p.stock, pRev)
    }
    ReportResponse(totalRev, totalCost, totalRev - totalCost, rows)

  private def stockAt(productId: Long, harvests: List[Harvest], sales: List[Sale]): Double =
    val in  = harvests.filter(_.productId == productId).map(_.quantityKg).sum
    val out = sales.filter(_.productId == productId).map(_.quantityKg).sum
    math.max(0.0, in - out)