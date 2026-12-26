package com.senabar.pos.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.senabar.pos.data.local.entity.RoomBookingEntity
import com.senabar.pos.data.local.entity.RoomEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RoomDao {
  @Query("SELECT * FROM rooms ORDER BY roomNumber ASC")
  fun observeAllRooms(): Flow<List<RoomEntity>>

  @Query("SELECT * FROM rooms WHERE isActive = 1 ORDER BY roomNumber ASC")
  fun observeActiveRooms(): Flow<List<RoomEntity>>

  @Query("SELECT * FROM rooms WHERE isActive = 1 AND status = 'AVAILABLE' ORDER BY roomNumber ASC")
  fun observeAvailableRooms(): Flow<List<RoomEntity>>

  @Query("SELECT * FROM rooms ORDER BY roomNumber ASC")
  suspend fun getAllRooms(): List<RoomEntity>

  @Query("SELECT * FROM rooms WHERE roomId = :roomId LIMIT 1")
  suspend fun getById(roomId: String): RoomEntity?

  @Query("SELECT * FROM rooms WHERE roomNumber = :roomNumber LIMIT 1")
  suspend fun getByNumber(roomNumber: String): RoomEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(room: RoomEntity)

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertAllIgnore(rooms: List<RoomEntity>)

  @Query("UPDATE rooms SET status = :status, updatedAt = :updatedAt WHERE roomId = :roomId")
  suspend fun updateStatus(roomId: String, status: String, updatedAt: Long): Int

  @Query("SELECT COUNT(*) FROM rooms")
  suspend fun countRooms(): Int
}

@Dao
interface RoomBookingDao {
  @Query("SELECT * FROM room_bookings WHERE status = 'ACTIVE' ORDER BY checkInMillis DESC")
  fun observeActiveBookings(): Flow<List<RoomBookingEntity>>

  @Query("SELECT * FROM room_bookings ORDER BY createdAt DESC")
  fun observeAllBookings(): Flow<List<RoomBookingEntity>>

  @Query("SELECT * FROM room_bookings WHERE roomId = :roomId AND status = 'ACTIVE' LIMIT 1")
  suspend fun getActiveBookingForRoom(roomId: String): RoomBookingEntity?

  @Query("SELECT * FROM room_bookings WHERE bookingId = :bookingId LIMIT 1")
  suspend fun getById(bookingId: String): RoomBookingEntity?

  @Query("SELECT * FROM room_bookings ORDER BY createdAt DESC")
  suspend fun getAllBookings(): List<RoomBookingEntity>

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insert(booking: RoomBookingEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertFromSync(booking: RoomBookingEntity)

  @Update
  suspend fun update(booking: RoomBookingEntity)

  @Query(
    """
    UPDATE room_bookings
    SET accruedBarKitchenKes = :accruedBarKitchenKes,
        grandTotalKes = :grandTotalKes,
        updatedAt = :updatedAt
    WHERE bookingId = :bookingId
    """
  )
  suspend fun updateAccruedTotals(
    bookingId: String,
    accruedBarKitchenKes: Double,
    grandTotalKes: Double,
    updatedAt: Long
  ): Int
}
