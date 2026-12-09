package agristock

import java.time.Instant

case class User(
  id: Long,
  username: String,
  displayName: String,
  passwordHash: String
)

case class Session(
  token: String,
  userId: Long,
  expiresAt: Instant
)

case class Product(
  id: Long,
  userId: Long,
  name: String,
  category: String,
  unit: String,
  pricePerKg: Double,
  minStock: Double
)

case class Harvest(
  id: Long,
  userId: Long,
  productId: Long,
  date: String,
  quantityKg: Double,
  note: String
)

case class Sale(
  id: Long,
  userId: Long,
  productId: Long,
  date: String,
  quantityKg: Double,
  unitPrice: Double,
  totalPrice: Double
)

case class Cost(
  id: Long,
  userId: Long,
  date: String,
  need: String,
  category: String,
  amount: Double,
  note: String
)