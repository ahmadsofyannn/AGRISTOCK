package agristock

import java.time.LocalDate
import scala.util.Try
import scala.annotation.tailrec

object DateService {
  def validate(value: String): Either[String, String] = Try(LocalDate.parse(value)).toEither
    .left.map(_ => "Format tanggal tidak valid.")
    .flatMap(d => if (d.isAfter(LocalDate.now())) Left("Tanggal tidak boleh melebihi hari ini.") else Right(value))
}

object ProductService {
  val categories = List("Sayuran", "Buah", "Umbi-umbian", "Biji-bijian", "Lainnya")
  def validate(name: String, category: String, price: Double, minimum: Double): Either[String, Unit] =
    if (name.trim.isEmpty) Left("Nama produk wajib diisi.")
    else if (!categories.contains(category)) Left("Kategori produk tidak valid.")
    else if ((price.isNaN || price.isInfinity) || price <= 0) Left("Harga jual harus lebih dari 0.")
    else if ((minimum.isNaN || minimum.isInfinity) || minimum < 0) Left("Batas stok minimum tidak boleh negatif.")
    else Right(())
}

object InventoryService {
  def validateQuantity(q: Double): Either[String, Unit] =
    if ((q.isNaN || q.isInfinity) || q <= 0) Left("Jumlah harus lebih dari 0 kg.") else Right(())
  def stock(productId: Long, harvests: List[Harvest], sales: List[Sale]): Double =
    harvests.filter(_.productId == productId).map(_.quantityKg).sum - sales.filter(_.productId == productId).map(_.quantityKg).sum
  def lowStock(products: List[Product], harvests: List[Harvest], sales: List[Sale]): List[(Product, Double)] =
    products.map(p => p -> stock(p.id, harvests, sales)).filter((p, q) => q <= p.minStock)
  def validateSale(q: Double, available: Double): Either[String, Unit] =
    validateQuantity(q).flatMap(_ => if (q > available) Left(f"Stok tidak cukup. Tersedia ${available}%.2f kg.") else Right(()))
}

object CostService {
  val categories = Set("Produksi", "Operasional")
  def validate(need: String, category: String, amount: Double): Either[String, Unit] =
    if (need.trim.isEmpty) Left("Kebutuhan biaya wajib diisi.")
    else if (!categories.contains(category)) Left("Kategori biaya harus Produksi atau Operasional.")
    else if ((amount.isNaN || amount.isInfinity) || amount <= 0) Left("Nominal biaya harus lebih dari 0.") else Right(())
}

object ReportService {
  def totalHarvest(items: List[Harvest]): Double = items.map(_.quantityKg).sum
  def totalSales(items: List[Sale]): Double = items.map(_.quantityKg).sum

  // Rekursi (tail-recursive): menjumlahkan totalPrice dari setiap transaksi.
  // Dipakai oleh dashboard dan laporan agar pendapatan selalu memakai harga historis transaksi.
  def revenue(items: List[Sale]): Double = {
    @tailrec
    def accumulate(remaining: List[Sale], total: Double): Double = remaining match {
      case Nil => total
      case head :: tail => accumulate(tail, total + head.totalPrice)
    }

    accumulate(items, 0.0)
  }

  // Function Composition: filter transaksi berdasarkan periode, lalu hitung pendapatannya.
  // andThen menggabungkan dua fungsi dan hasilnya dipakai pada dashboard tahunan/bulanan.
  def revenueForPeriod(items: List[Sale], period: String): Double = {
    val selectPeriod: List[Sale] => List[Sale] =
      sales => sales.filter(_.date.startsWith(period))
    val calculateRevenue: List[Sale] => Double = revenue

    selectPeriod.andThen(calculateRevenue)(items)
  }

  def totalCost(items: List[Cost]): Double = items.map(_.amount).sum
  def productionCost(items: List[Cost]): Double = items.filter(_.category == "Produksi").map(_.amount).sum
  def operationalCost(items: List[Cost]): Double = items.filter(_.category == "Operasional").map(_.amount).sum
  def selectProducts(items: List[Product], predicate: Product => Boolean): List[Product] = items.filter(predicate)
}