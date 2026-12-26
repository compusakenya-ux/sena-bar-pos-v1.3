package com.senabar.pos.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.senabar.pos.data.local.dao.AuditTrailDao
import com.senabar.pos.data.local.dao.BranchConfigDao
import com.senabar.pos.data.local.dao.CreditPaymentDao
import com.senabar.pos.data.local.dao.ExpenseDao
import com.senabar.pos.data.local.dao.PriceHistoryDao
import com.senabar.pos.data.local.dao.ProductDao
import com.senabar.pos.data.local.dao.RoomBookingDao
import com.senabar.pos.data.local.dao.RoomDao
import com.senabar.pos.data.local.dao.SaleDao
import com.senabar.pos.data.local.dao.StockMovementDao
import com.senabar.pos.data.local.dao.SyncQueueDao
import com.senabar.pos.data.local.dao.UserDao
import com.senabar.pos.data.local.entity.AuditTrailEntity
import com.senabar.pos.data.local.entity.BranchConfigEntity
import com.senabar.pos.data.local.entity.CreditPaymentEntity
import com.senabar.pos.data.local.entity.ExpenseEntity
import com.senabar.pos.data.local.entity.PriceHistoryEntity
import com.senabar.pos.data.local.entity.ProductEntity
import com.senabar.pos.data.local.entity.RoomBookingEntity
import com.senabar.pos.data.local.entity.RoomEntity
import com.senabar.pos.data.local.entity.SaleEntity
import com.senabar.pos.data.local.entity.SaleItemEntity
import com.senabar.pos.data.local.entity.StockMovementEntity
import com.senabar.pos.data.local.entity.SyncQueueEntity
import com.senabar.pos.data.local.entity.UserEntity

@Database(
  entities = [
    BranchConfigEntity::class,
    UserEntity::class,
    ProductEntity::class,
    SaleEntity::class,
    SaleItemEntity::class,
    StockMovementEntity::class,
    PriceHistoryEntity::class,
    CreditPaymentEntity::class,
    ExpenseEntity::class,
    AuditTrailEntity::class,
    SyncQueueEntity::class,
    RoomEntity::class,
    RoomBookingEntity::class
  ],
  version = 2,
  exportSchema = true
)
abstract class SenaBarDatabase : RoomDatabase() {
  abstract fun branchConfigDao(): BranchConfigDao
  abstract fun userDao(): UserDao
  abstract fun productDao(): ProductDao
  abstract fun saleDao(): SaleDao
  abstract fun stockMovementDao(): StockMovementDao
  abstract fun priceHistoryDao(): PriceHistoryDao
  abstract fun creditPaymentDao(): CreditPaymentDao
  abstract fun expenseDao(): ExpenseDao
  abstract fun auditTrailDao(): AuditTrailDao
  abstract fun syncQueueDao(): SyncQueueDao
  abstract fun roomDao(): RoomDao
  abstract fun roomBookingDao(): RoomBookingDao

  companion object {
    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        // 1. Rooms inventory table (independent from Bar & Kitchen products)
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `rooms` (
            `roomId` TEXT NOT NULL,
            `roomNumber` TEXT NOT NULL,
            `roomName` TEXT NOT NULL,
            `briefDescription` TEXT NOT NULL,
            `roomType` TEXT NOT NULL,
            `maxOccupants` INTEGER NOT NULL,
            `pricePerNightKes` REAL NOT NULL,
            `status` TEXT NOT NULL,
            `isActive` INTEGER NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            PRIMARY KEY(`roomId`)
          )
          """.trimIndent()
        )
        db.execSQL(
          "CREATE UNIQUE INDEX IF NOT EXISTS `index_rooms_roomNumber` ON `rooms` (`roomNumber`)"
        )

        // 2. Room bookings & folio tracking table
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `room_bookings` (
            `bookingId` TEXT NOT NULL,
            `roomId` TEXT NOT NULL,
            `roomNumber` TEXT NOT NULL,
            `guestName` TEXT NOT NULL,
            `idNumber` TEXT NOT NULL,
            `checkInMillis` INTEGER NOT NULL,
            `checkOutMillis` INTEGER NOT NULL,
            `nights` INTEGER NOT NULL,
            `occupants` INTEGER NOT NULL,
            `pricePerNightKes` REAL NOT NULL,
            `roomTotalKes` REAL NOT NULL,
            `accruedBarKitchenKes` REAL NOT NULL,
            `grandTotalKes` REAL NOT NULL,
            `amountPaidKes` REAL NOT NULL,
            `paymentMethod` TEXT NOT NULL,
            `paymentRef` TEXT NOT NULL,
            `status` TEXT NOT NULL,
            `folioSaleId` TEXT,
            `bookedByUserId` TEXT NOT NULL,
            `bookedByName` TEXT NOT NULL,
            `notes` TEXT NOT NULL,
            `createdAt` INTEGER NOT NULL,
            `updatedAt` INTEGER NOT NULL,
            `checkedOutAt` INTEGER,
            PRIMARY KEY(`bookingId`)
          )
          """.trimIndent()
        )
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_room_bookings_roomId` ON `room_bookings` (`roomId`)"
        )
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_room_bookings_status` ON `room_bookings` (`status`)"
        )
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_room_bookings_folioSaleId` ON `room_bookings` (`folioSaleId`)"
        )

        // 3. Extend sales for idempotency, Hold Bills (3h TTL / Unpaid), and Room-linked tabs
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `idempotencyKey` TEXT")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `orderType` TEXT NOT NULL DEFAULT 'COUNTER'")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `roomId` TEXT")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `roomNumber` TEXT")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `bookingId` TEXT")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `heldAt` INTEGER")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `holdExpiresAt` INTEGER")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `expiredAt` INTEGER")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `heldByName` TEXT")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `holdApproverName` TEXT")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `settledAt` INTEGER")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `settledByManagerName` TEXT")
        db.execSQL("ALTER TABLE `sales` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")

        db.execSQL(
          "CREATE UNIQUE INDEX IF NOT EXISTS `index_sales_idempotencyKey` ON `sales` (`idempotencyKey`)"
        )
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_sales_roomId` ON `sales` (`roomId`)"
        )
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_sales_bookingId` ON `sales` (`bookingId`)"
        )
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_sales_holdExpiresAt` ON `sales` (`holdExpiresAt`)"
        )

        // 4. Extend sync_queue for coalescing & payload updates
        db.execSQL("ALTER TABLE `sync_queue` ADD COLUMN `payloadJson` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `sync_queue` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
          "CREATE INDEX IF NOT EXISTS `index_sync_queue_entityType_entityId` ON `sync_queue` (`entityType`, `entityId`)"
        )
      }
    }

    @Volatile
    private var INSTANCE: SenaBarDatabase? = null

    fun getInstance(context: Context): SenaBarDatabase {
      return INSTANCE ?: synchronized(this) {
        INSTANCE ?: Room.databaseBuilder(
          context.applicationContext,
          SenaBarDatabase::class.java,
          "sena_bar_pos.db"
        )
          .addMigrations(MIGRATION_1_2)
          .build()
          .also { INSTANCE = it }
      }
    }
  }
}
