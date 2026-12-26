package com.senabar.pos.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object RoomStatus {
  const val AVAILABLE = "AVAILABLE"
  const val OCCUPIED = "OCCUPIED"
  const val MAINTENANCE = "MAINTENANCE"

  val ALL = listOf(AVAILABLE, OCCUPIED, MAINTENANCE)

  fun displayLabel(status: String): String = when (status.uppercase()) {
    AVAILABLE -> "Available"
    OCCUPIED -> "Occupied"
    MAINTENANCE -> "Maintenance"
    else -> status
  }
}

object BookingStatus {
  const val ACTIVE = "ACTIVE"
  const val CHECKED_OUT = "CHECKED_OUT"
  const val CANCELLED = "CANCELLED"

  val ALL = listOf(ACTIVE, CHECKED_OUT, CANCELLED)

  fun displayLabel(status: String): String = when (status.uppercase()) {
    ACTIVE -> "Checked In"
    CHECKED_OUT -> "Checked Out"
    CANCELLED -> "Cancelled"
    else -> status
  }
}

@Entity(
  tableName = "rooms",
  indices = [Index(value = ["roomNumber"], unique = true)]
)
data class RoomEntity(
  @PrimaryKey val roomId: String,
  val roomNumber: String,
  val roomName: String,
  val briefDescription: String,
  val roomType: String,
  val maxOccupants: Int,
  val pricePerNightKes: Double,
  val status: String = RoomStatus.AVAILABLE,
  val isActive: Boolean = true,
  val createdAt: Long,
  val updatedAt: Long
)

@Entity(
  tableName = "room_bookings",
  indices = [
    Index(value = ["roomId"]),
    Index(value = ["status"]),
    Index(value = ["folioSaleId"])
  ]
)
data class RoomBookingEntity(
  @PrimaryKey val bookingId: String,
  val roomId: String,
  val roomNumber: String,
  val guestName: String,
  val idNumber: String,
  val checkInMillis: Long,
  val checkOutMillis: Long,
  val nights: Int,
  val occupants: Int,
  val pricePerNightKes: Double,
  val roomTotalKes: Double,
  val accruedBarKitchenKes: Double = 0.0,
  val grandTotalKes: Double,
  val amountPaidKes: Double = 0.0,
  val paymentMethod: String = "",
  val paymentRef: String = "",
  val status: String = BookingStatus.ACTIVE,
  val folioSaleId: String? = null,
  val bookedByUserId: String,
  val bookedByName: String,
  val notes: String = "",
  val createdAt: Long,
  val updatedAt: Long,
  val checkedOutAt: Long? = null
)
