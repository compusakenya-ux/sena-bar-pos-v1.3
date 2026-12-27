package com.senabar.pos.domain.repository

import androidx.room.withTransaction
import com.senabar.pos.core.security.AuthenticatedUser
import com.senabar.pos.core.security.AuthorizationGuard
import com.senabar.pos.core.security.Permission
import com.senabar.pos.core.security.UnauthorizedActionException
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.AuditHashChain
import com.senabar.pos.data.local.RoomCatalogSeed
import com.senabar.pos.data.local.SenaBarDatabase
import com.senabar.pos.data.local.entity.AuditActionType
import com.senabar.pos.data.local.entity.AuditTrailEntity
import com.senabar.pos.data.local.entity.BookingStatus
import com.senabar.pos.data.local.entity.CreditPaymentEntity
import com.senabar.pos.data.local.entity.KitchenStatus
import com.senabar.pos.data.local.entity.OrderType
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.data.local.entity.ProductEntity
import com.senabar.pos.data.local.entity.ProductStation
import com.senabar.pos.data.local.entity.RoomBookingEntity
import com.senabar.pos.data.local.entity.RoomEntity
import com.senabar.pos.data.local.entity.RoomStatus
import com.senabar.pos.data.local.entity.SaleEntity
import com.senabar.pos.data.local.entity.SaleItemEntity
import com.senabar.pos.data.local.entity.SaleStatus
import com.senabar.pos.data.local.entity.StockMovementEntity
import com.senabar.pos.data.local.entity.StockMovementType
import com.senabar.pos.data.local.entity.SyncEntityType
import com.senabar.pos.data.local.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.max

/**
 * Independent Facility Rooms & Guest Booking repository for SENA-BAR v2.
 * Supports facility room management, guest check-in/out, and accruing Bar & Kitchen
 * POS orders onto a single persistent ROOM_OPEN folio sale per active booking.
 */
class RoomsRepository(
  private val db: SenaBarDatabase,
  private val deviceId: String = "POS"
) {
  private val roomDao = db.roomDao()
  private val roomBookingDao = db.roomBookingDao()
  private val saleDao = db.saleDao()
  private val productDao = db.productDao()
  private val stockMovementDao = db.stockMovementDao()
  private val creditPaymentDao = db.creditPaymentDao()
  private val branchDao = db.branchConfigDao()
  private val auditDao = db.auditTrailDao()
  private val syncQueueDao = db.syncQueueDao()

  // ==================== REACTIVE STREAMS ====================

  fun observeAllRooms(): Flow<List<RoomEntity>> = roomDao.observeAllRooms()

  fun observeActiveBookings(): Flow<List<RoomBookingEntity>> = roomBookingDao.observeActiveBookings()

  fun observeAllBookings(): Flow<List<RoomBookingEntity>> = roomBookingDao.observeAllBookings()

  // ==================== SEEDING & FACILITY ROOMS ====================

  suspend fun ensureRoomsSeeded(nowMillis: Long = System.currentTimeMillis()) {
    if (roomDao.countRooms() > 0) return
    db.withTransaction {
      if (roomDao.countRooms() == 0) {
        val defaults = RoomCatalogSeed.defaultRooms(nowMillis)
        roomDao.insertAllIgnore(defaults)
        defaults.forEach { room ->
          enqueueSyncCoalesced(SyncEntityType.ROOM, room.roomId, "UPSERT", nowMillis)
        }
      }
    }
  }

  suspend fun saveFacilityRoom(
    actor: AuthenticatedUser,
    roomId: String?,
    roomNumber: String,
    roomName: String,
    briefDescription: String,
    roomType: String,
    maxOccupants: Int,
    pricePerNightKes: Double,
    status: String = RoomStatus.AVAILABLE,
    nowMillis: Long = System.currentTimeMillis(),
    isActive: Boolean = true
  ): RoomEntity {
    enforceAndAuditPermission(actor, Permission.MANAGE_ROOMS, nowMillis)

    val cleanRoomNumber = roomNumber.trim()
    val cleanRoomName = roomName.trim()
    val cleanDescription = briefDescription.trim()
    val cleanRoomType = roomType.trim().ifBlank { RoomCatalogSeed.ROOM_TYPES.first() }
    val normalizedStatus = status.trim().uppercase()

    require(cleanRoomNumber.isNotBlank()) { "Room number is required." }
    require(pricePerNightKes > 0.0) { "Price per night must be greater than KES 0." }
    require(maxOccupants >= 1) { "Room capacity must be at least 1 occupant." }
    require(normalizedStatus in RoomStatus.ALL) { "Invalid room status: $status" }

    return db.withTransaction {
      val existing = roomId?.takeIf { it.isNotBlank() }?.let { roomDao.getById(it) }
      val targetRoomId = existing?.roomId ?: roomId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

      val duplicateByNumber = roomDao.getByNumber(cleanRoomNumber)
      if (duplicateByNumber != null && duplicateByNumber.roomId != targetRoomId) {
        throw IllegalArgumentException("Room $cleanRoomNumber already exists.")
      }

      if (existing != null) {
        val activeBooking = roomBookingDao.getActiveBookingForRoom(existing.roomId)
        if (activeBooking != null && normalizedStatus != RoomStatus.OCCUPIED) {
          throw IllegalArgumentException(
            "Room ${existing.roomNumber} has an active guest (${activeBooking.guestName}). Check out the guest before changing room status."
          )
        }
      }

      val resolvedName = cleanRoomName.ifBlank { "Room $cleanRoomNumber ($cleanRoomType)" }
      val entity = RoomEntity(
        roomId = targetRoomId,
        roomNumber = cleanRoomNumber,
        roomName = resolvedName,
        briefDescription = cleanDescription,
        roomType = cleanRoomType,
        maxOccupants = maxOccupants,
        pricePerNightKes = pricePerNightKes,
        status = normalizedStatus,
        isActive = isActive,
        createdAt = existing?.createdAt ?: nowMillis,
        updatedAt = nowMillis
      )

      roomDao.upsert(entity)
      enqueueSyncCoalesced(SyncEntityType.ROOM, entity.roomId, "UPSERT", nowMillis)

      val isNew = existing == null
      appendAuditEntry(
        actionType = if (isNew) AuditActionType.ROOM_CREATED else AuditActionType.ROOM_UPDATED,
        entityType = SyncEntityType.ROOM,
        entityId = entity.roomId,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = if (isNew) {
          "Added facility Room ${entity.roomNumber} (${entity.roomName})"
        } else {
          "Updated facility Room ${entity.roomNumber} (${entity.roomName})"
        },
        details = "Type: ${entity.roomType} | Capacity: ${entity.maxOccupants} | Rate: ${KesFormatter.format(entity.pricePerNightKes)}/night | Status: ${entity.status} | Active: ${entity.isActive}",
        reason = "",
        nowMillis = nowMillis
      )

      entity
    }
  }

  // ==================== BOOKINGS & CHECK-IN ====================

  suspend fun createBooking(
    actor: AuthenticatedUser,
    guestName: String,
    idNumber: String,
    roomId: String,
    checkInMillis: Long,
    checkOutMillis: Long,
    occupants: Int,
    pricePerNightKes: Double,
    notes: String = "",
    nowMillis: Long = System.currentTimeMillis()
  ): RoomBookingEntity {
    enforceAndAuditPermission(actor, Permission.BOOK_ROOMS, nowMillis)

    val cleanGuestName = guestName.trim()
    val cleanIdNumber = idNumber.trim()
    val cleanNotes = notes.trim()

    require(cleanGuestName.isNotBlank()) { "Guest full names are required." }
    require(cleanIdNumber.isNotBlank()) { "Guest ID / Passport number is required." }
    require(checkOutMillis > checkInMillis) { "Check-out date must be after check-in date." }
    require(pricePerNightKes > 0.0) { "Price per night must be greater than KES 0." }

    val nights = calculateNights(checkInMillis, checkOutMillis)
    val roomTotalKes = nights * pricePerNightKes

    return db.withTransaction {
      val room = roomDao.getById(roomId)
        ?: throw IllegalArgumentException("Selected room not found.")
      require(room.isActive) { "Room ${room.roomNumber} is currently inactive." }
      require(room.status == RoomStatus.AVAILABLE) {
        "Room ${room.roomNumber} is currently ${RoomStatus.displayLabel(room.status)} and cannot be booked."
      }
      require(roomBookingDao.getActiveBookingForRoom(room.roomId) == null) {
        "Room ${room.roomNumber} already has an active guest booking."
      }
      require(occupants in 1..room.maxOccupants) {
        "Occupants must be between 1 and ${room.maxOccupants} for Room ${room.roomNumber}."
      }

      val booking = RoomBookingEntity(
        bookingId = UUID.randomUUID().toString(),
        roomId = room.roomId,
        roomNumber = room.roomNumber,
        guestName = cleanGuestName,
        idNumber = cleanIdNumber,
        checkInMillis = checkInMillis,
        checkOutMillis = checkOutMillis,
        nights = nights,
        occupants = occupants,
        pricePerNightKes = pricePerNightKes,
        roomTotalKes = roomTotalKes,
        accruedBarKitchenKes = 0.0,
        grandTotalKes = roomTotalKes,
        amountPaidKes = 0.0,
        paymentMethod = "",
        paymentRef = "",
        status = BookingStatus.ACTIVE,
        folioSaleId = null,
        bookedByUserId = actor.id,
        bookedByName = actor.fullName,
        notes = cleanNotes,
        createdAt = nowMillis,
        updatedAt = nowMillis,
        checkedOutAt = null
      )

      roomBookingDao.insert(booking)
      roomDao.updateStatus(room.roomId, RoomStatus.OCCUPIED, nowMillis)

      enqueueSyncCoalesced(SyncEntityType.ROOM, room.roomId, "UPSERT", nowMillis)
      enqueueSyncCoalesced(SyncEntityType.ROOM_BOOKING, booking.bookingId, "UPSERT", nowMillis)

      val checkInLabel = KesFormatter.displayDate(KesFormatter.dateKeyFor(checkInMillis))
      val checkOutLabel = KesFormatter.displayDate(KesFormatter.dateKeyFor(checkOutMillis))
      appendAuditEntry(
        actionType = AuditActionType.ROOM_BOOKED,
        entityType = SyncEntityType.ROOM_BOOKING,
        entityId = booking.bookingId,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = "Room ${room.roomNumber} booked for $cleanGuestName ($nights night${if (nights == 1) "" else "s"})",
        details = "ID: $cleanIdNumber | Stay: $checkInLabel to $checkOutLabel | Occupants: $occupants | Rate: ${KesFormatter.format(pricePerNightKes)}/night | Room Total: ${KesFormatter.format(roomTotalKes)}",
        reason = cleanNotes,
        nowMillis = nowMillis
      )

      booking
    }
  }

  // ==================== ACCRUE BAR & KITCHEN ORDERS TO ROOM FOLIO ====================

  /**
   * Charges a Bar and/or Kitchen order to an active room booking using ONE persistent
   * ROOM_OPEN SaleEntity per booking, deducting inventory immediately and routing
   * newly added Kitchen items to the KDS queue.
   */
  suspend fun chargeBarKitchenOrderToRoom(
    actor: AuthenticatedUser,
    bookingId: String,
    cartLines: List<CartLineInput>,
    orderNotes: String = "",
    idempotencyKey: String? = null,
    nowMillis: Long = System.currentTimeMillis()
  ): SaleWithItems {
    enforceAndAuditPermission(actor, Permission.TAKE_ORDERS, nowMillis)
    require(cartLines.isNotEmpty()) { "Order ticket cannot be empty." }

    val cleanIdempotencyKey = idempotencyKey?.trim()?.ifBlank { null }
    val coalescedQuantities = linkedMapOf<String, Double>()
    for (line in cartLines) {
      require(line.quantity > 0.0) { "Quantity must be greater than zero." }
      coalescedQuantities[line.productId] = (coalescedQuantities[line.productId] ?: 0.0) + line.quantity
    }

    val cleanNotes = orderNotes.trim()

    return db.withTransaction {
      if (cleanIdempotencyKey != null) {
        val existingByKey = saleDao.getByIdempotencyKey(cleanIdempotencyKey)
        if (existingByKey != null) {
          return@withTransaction SaleWithItems(
            sale = existingByKey,
            items = saleDao.getItemsForSale(existingByKey.id)
          )
        }
      }

      val booking = roomBookingDao.getById(bookingId)
        ?: throw IllegalArgumentException("Room booking not found.")
      require(booking.status == BookingStatus.ACTIVE) {
        "Cannot charge orders to Room ${booking.roomNumber} because booking is ${BookingStatus.displayLabel(booking.status)}."
      }

      val existingFolioSale = booking.folioSaleId?.let { saleDao.getSaleById(it) }
      if (existingFolioSale != null) {
        require(existingFolioSale.status == SaleStatus.ROOM_OPEN) {
          "Room folio ${existingFolioSale.receiptNo} is no longer open."
        }
      }

      val dateKey = KesFormatter.todayDateKey(nowMillis)
      val folioSaleId = existingFolioSale?.id ?: UUID.randomUUID().toString()
      val receiptNo = existingFolioSale?.receiptNo ?: generateRoomFolioReceiptNo(dateKey, nowMillis)
      val roomTabLabel = "Room ${booking.roomNumber} - ${booking.guestName}"

      val newSaleItems = mutableListOf<SaleItemEntity>()
      val stockMovements = mutableListOf<StockMovementEntity>()
      val updatedProducts = mutableListOf<ProductEntity>()
      var addedSubtotal = 0.0
      var hasNewKitchenItems = false

      for ((productId, qty) in coalescedQuantities) {
        val product = productDao.getById(productId)
          ?: throw IllegalArgumentException("Menu item not found: $productId")
        require(product.isActive) { "${product.name} is archived and cannot be ordered." }
        require(product.isAvailable) {
          "${product.name} is currently 86'd / Out of Stock in ${ProductStation.displayLabel(product.station)}."
        }
        require(product.stockQty >= qty) {
          "Insufficient stock for ${product.name}. Available: ${KesFormatter.formatQty(product.stockQty)} ${product.unit}."
        }

        if (product.station.equals(ProductStation.KITCHEN, ignoreCase = true)) {
          hasNewKitchenItems = true
        }

        val lineTotal = product.sellingPriceKes * qty
        addedSubtotal += lineTotal

        newSaleItems += SaleItemEntity(
          id = UUID.randomUUID().toString(),
          saleId = folioSaleId,
          productId = product.id,
          productName = product.name,
          station = product.station,
          unit = product.unit,
          quantity = qty,
          unitPriceKes = product.sellingPriceKes,
          buyingPriceSnapshotKes = product.buyingPriceKes,
          lineTotalKes = lineTotal
        )

        val newStock = product.stockQty - qty
        updatedProducts += product.copy(stockQty = newStock, updatedAt = nowMillis)
        stockMovements += StockMovementEntity(
          id = UUID.randomUUID().toString(),
          createdAt = nowMillis,
          productId = product.id,
          productName = product.name,
          type = StockMovementType.SALE_OUT,
          qtyDelta = -qty,
          stockBefore = product.stockQty,
          stockAfter = newStock,
          unitCostKes = product.buyingPriceKes,
          note = "Room Folio $receiptNo ($roomTabLabel)",
          actorId = actor.id,
          actorName = actor.fullName
        )
      }

      val finalSale: SaleEntity = if (existingFolioSale == null) {
        val createdSale = SaleEntity(
          id = folioSaleId,
          receiptNo = receiptNo,
          dateKey = dateKey,
          createdAt = nowMillis,
          waiterId = actor.id,
          waiterName = actor.fullName,
          tableOrTab = roomTabLabel,
          orderNotes = cleanNotes,
          kitchenStatus = if (hasNewKitchenItems) KitchenStatus.PENDING else KitchenStatus.NONE,
          kitchenUpdatedAt = if (hasNewKitchenItems) nowMillis else null,
          kitchenUpdatedByName = if (hasNewKitchenItems) actor.fullName else null,
          paymentMethod = OrderType.ROOM_TAB,
          paymentRef = "",
          splitPaymentDetails = "",
          customerName = booking.guestName,
          customerPhone = "",
          subtotalKes = addedSubtotal,
          discountKes = 0.0,
          totalKes = addedSubtotal,
          amountPaidKes = 0.0,
          balanceDueKes = addedSubtotal,
          overrideApprovedBy = null,
          status = SaleStatus.ROOM_OPEN,
          idempotencyKey = cleanIdempotencyKey,
          orderType = OrderType.ROOM_TAB,
          roomId = booking.roomId,
          roomNumber = booking.roomNumber,
          bookingId = booking.bookingId,
          updatedAt = nowMillis
        )
        saleDao.insertSale(createdSale)
        saleDao.insertSaleItems(newSaleItems)
        createdSale
      } else {
        val mergedNotes = when {
          cleanNotes.isBlank() -> existingFolioSale.orderNotes
          existingFolioSale.orderNotes.isBlank() -> cleanNotes
          else -> "${existingFolioSale.orderNotes} | $cleanNotes"
        }
        val newSubtotal = existingFolioSale.subtotalKes + addedSubtotal
        val newTotal = (newSubtotal - existingFolioSale.discountKes).coerceAtLeast(0.0)
        val newBalanceDue = (newTotal - existingFolioSale.amountPaidKes).coerceAtLeast(0.0)

        val updatedSale = existingFolioSale.copy(
          orderNotes = mergedNotes,
          subtotalKes = newSubtotal,
          totalKes = newTotal,
          balanceDueKes = newBalanceDue,
          kitchenStatus = if (hasNewKitchenItems) KitchenStatus.PENDING else existingFolioSale.kitchenStatus,
          kitchenUpdatedAt = if (hasNewKitchenItems) nowMillis else existingFolioSale.kitchenUpdatedAt,
          kitchenUpdatedByName = if (hasNewKitchenItems) actor.fullName else existingFolioSale.kitchenUpdatedByName,
          idempotencyKey = cleanIdempotencyKey ?: existingFolioSale.idempotencyKey,
          updatedAt = nowMillis
        )
        saleDao.insertSaleItems(newSaleItems)
        saleDao.updateSale(updatedSale)
        updatedSale
      }

      updatedProducts.forEach { productDao.update(it) }
      stockMovements.forEach { stockMovementDao.insert(it) }

      val newAccruedKes = booking.accruedBarKitchenKes + addedSubtotal
      val newGrandTotalKes = booking.roomTotalKes + newAccruedKes
      if (booking.folioSaleId == null) {
        roomBookingDao.update(
          booking.copy(
            folioSaleId = finalSale.id,
            accruedBarKitchenKes = newAccruedKes,
            grandTotalKes = newGrandTotalKes,
            updatedAt = nowMillis
          )
        )
      } else {
        roomBookingDao.updateAccruedTotals(
          bookingId = booking.bookingId,
          accruedBarKitchenKes = newAccruedKes,
          grandTotalKes = newGrandTotalKes,
          updatedAt = nowMillis
        )
      }

      // Enqueue sync: SALE UPSERT, ONLY newly added SALE_ITEM APPENDs, stock movements, products, booking UPSERT
      enqueueSyncCoalesced(SyncEntityType.SALE, finalSale.id, "UPSERT", nowMillis)
      newSaleItems.forEach { item ->
        enqueueSyncAppend(SyncEntityType.SALE_ITEM, item.id, nowMillis)
      }
      stockMovements.forEach { movement ->
        enqueueSyncAppend(SyncEntityType.STOCK_MOVEMENT, movement.id, nowMillis)
      }
      updatedProducts.forEach { product ->
        enqueueSyncCoalesced(SyncEntityType.PRODUCT, product.id, "UPSERT", nowMillis)
      }
      enqueueSyncCoalesced(SyncEntityType.ROOM_BOOKING, booking.bookingId, "UPSERT", nowMillis)

      val itemsSummary = newSaleItems.joinToString(", ") {
        "${KesFormatter.formatQty(it.quantity)}x ${it.productName} [${it.station}]"
      }
      appendAuditEntry(
        actionType = AuditActionType.ROOM_CHARGE_ADDED,
        entityType = SyncEntityType.ROOM_BOOKING,
        entityId = booking.bookingId,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = "Charged ${KesFormatter.format(addedSubtotal)} to Room ${booking.roomNumber} (${booking.guestName})",
        details = "Folio: ${finalSale.receiptNo} | Items: $itemsSummary | Accrued Bar/Kitchen: ${KesFormatter.format(newAccruedKes)} | Grand Total: ${KesFormatter.format(newGrandTotalKes)}",
        reason = cleanNotes,
        nowMillis = nowMillis
      )

      SaleWithItems(
        sale = finalSale,
        items = saleDao.getItemsForSale(finalSale.id)
      )
    }
  }

  suspend fun getBookingFolioItems(bookingId: String): List<SaleItemEntity> {
    val booking = roomBookingDao.getById(bookingId) ?: return emptyList()
    val folioSaleId = booking.folioSaleId ?: return emptyList()
    return saleDao.getItemsForSale(folioSaleId)
  }

  suspend fun getBookingFolioSale(bookingId: String): SaleWithItems? {
    val booking = roomBookingDao.getById(bookingId) ?: return null
    val folioSaleId = booking.folioSaleId ?: return null
    val sale = saleDao.getSaleById(folioSaleId) ?: return null
    return SaleWithItems(sale = sale, items = saleDao.getItemsForSale(folioSaleId))
  }

  // ==================== CHECKOUT & SETTLEMENT ====================

  suspend fun checkoutAndSettleBooking(
    actor: AuthenticatedUser,
    bookingId: String,
    paymentMethod: String,
    paymentRef: String = "",
    amountPaidKes: Double,
    notes: String = "",
    nowMillis: Long = System.currentTimeMillis()
  ): RoomBookingEntity {
    enforceAndAuditPermission(actor, Permission.PROCESS_PAYMENT, nowMillis)

    val cleanMethod = paymentMethod.trim().uppercase()
    val cleanRef = paymentRef.trim()
    val cleanNotes = notes.trim()
    require(cleanMethod.isNotBlank()) { "Payment method is required." }

    return db.withTransaction {
      val booking = roomBookingDao.getById(bookingId)
        ?: throw IllegalArgumentException("Room booking not found.")
      require(booking.status == BookingStatus.ACTIVE) {
        "Room ${booking.roomNumber} booking is already ${BookingStatus.displayLabel(booking.status)}."
      }
      require(amountPaidKes + 0.01 >= booking.grandTotalKes) {
        "Amount paid (${KesFormatter.format(amountPaidKes)}) is less than grand total (${KesFormatter.format(booking.grandTotalKes)})."
      }

      if (booking.folioSaleId != null) {
        val folioSale = saleDao.getSaleById(booking.folioSaleId)
          ?: error("Linked room folio sale not found.")
        require(folioSale.status == SaleStatus.ROOM_OPEN) {
          "Linked folio sale ${folioSale.receiptNo} is not open."
        }

        val settledSale = folioSale.copy(
          status = SaleStatus.COMPLETED,
          paymentMethod = cleanMethod,
          paymentRef = cleanRef,
          amountPaidKes = folioSale.totalKes,
          balanceDueKes = 0.0,
          settledAt = nowMillis,
          updatedAt = nowMillis
        )
        saleDao.updateSale(settledSale)

        val tabPayment = CreditPaymentEntity(
          id = UUID.randomUUID().toString(),
          saleId = settledSale.id,
          receiptNo = settledSale.receiptNo,
          customerName = booking.guestName,
          amountKes = settledSale.totalKes,
          paymentMethod = cleanMethod,
          paymentRef = cleanRef,
          note = cleanNotes.ifBlank { "Room ${booking.roomNumber} checkout folio settlement" },
          createdAt = nowMillis,
          actorId = actor.id,
          actorName = actor.fullName
        )
        creditPaymentDao.insert(tabPayment)

        // Transition SALE only and append TAB_PAYMENT; NEVER re-enqueue prior SaleItems or re-deduct stock
        enqueueSyncCoalesced(SyncEntityType.SALE, settledSale.id, "UPSERT", nowMillis)
        enqueueSyncAppend(SyncEntityType.TAB_PAYMENT, tabPayment.id, nowMillis)
      }

      val mergedNotes = when {
        cleanNotes.isBlank() -> booking.notes
        booking.notes.isBlank() -> cleanNotes
        else -> "${booking.notes} | Checkout: $cleanNotes"
      }

      val settledBooking = booking.copy(
        amountPaidKes = amountPaidKes,
        paymentMethod = cleanMethod,
        paymentRef = cleanRef,
        status = BookingStatus.CHECKED_OUT,
        notes = mergedNotes,
        updatedAt = nowMillis,
        checkedOutAt = nowMillis
      )
      roomBookingDao.update(settledBooking)
      roomDao.updateStatus(booking.roomId, RoomStatus.AVAILABLE, nowMillis)

      enqueueSyncCoalesced(SyncEntityType.ROOM_BOOKING, settledBooking.bookingId, "UPSERT", nowMillis)
      enqueueSyncCoalesced(SyncEntityType.ROOM, booking.roomId, "UPSERT", nowMillis)

      val refPart = if (cleanRef.isNotBlank()) " (Ref: $cleanRef)" else ""
      appendAuditEntry(
        actionType = AuditActionType.ROOM_CHECKED_OUT,
        entityType = SyncEntityType.ROOM_BOOKING,
        entityId = settledBooking.bookingId,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = "Room ${booking.roomNumber} checked out & settled (${KesFormatter.format(booking.grandTotalKes)})",
        details = "Guest: ${booking.guestName} | Room: ${KesFormatter.format(booking.roomTotalKes)} | Bar/Kitchen: ${KesFormatter.format(booking.accruedBarKitchenKes)} | Paid: ${KesFormatter.format(amountPaidKes)} via ${PaymentMethod.displayLabel(cleanMethod)}$refPart",
        reason = cleanNotes,
        nowMillis = nowMillis
      )

      settledBooking
    }
  }

  // ==================== BOOKING CANCELLATION ====================

  suspend fun cancelBooking(
    actor: AuthenticatedUser,
    bookingId: String,
    reason: String,
    nowMillis: Long = System.currentTimeMillis()
  ): RoomBookingEntity {
    enforceAndAuditPermission(actor, Permission.BOOK_ROOMS, nowMillis)
    val cleanReason = reason.trim()
    require(cleanReason.length >= 3) { "A clear cancellation reason is required." }

    // Pre-check manager requirement outside transaction so SECURITY_DENIED audit entry persists on rejection
    val precheck = roomBookingDao.getById(bookingId)
      ?: throw IllegalArgumentException("Room booking not found.")
    if (precheck.status == BookingStatus.ACTIVE && precheck.accruedBarKitchenKes > 0.0 && !actor.isManager) {
      logSecurityDenied(actor, Permission.APPROVE_VOID_OR_REFUND, nowMillis)
      throw UnauthorizedActionException(actor.fullName, actor.role, Permission.APPROVE_VOID_OR_REFUND)
    }

    return db.withTransaction {
      val booking = roomBookingDao.getById(bookingId)
        ?: throw IllegalArgumentException("Room booking not found.")
      require(booking.status == BookingStatus.ACTIVE) {
        "Room ${booking.roomNumber} booking is already ${BookingStatus.displayLabel(booking.status)}."
      }
      if (booking.accruedBarKitchenKes > 0.0 && !actor.isManager) {
        throw UnauthorizedActionException(actor.fullName, actor.role, Permission.APPROVE_VOID_OR_REFUND)
      }

      // If Manager cancels a booking with an open folio sale, immutably void that folio and restore stock
      if (booking.folioSaleId != null) {
        val folioSale = saleDao.getSaleById(booking.folioSaleId)
        if (folioSale != null && folioSale.status == SaleStatus.ROOM_OPEN) {
          val items = saleDao.getItemsForSale(folioSale.id)
          saleDao.markSaleVoided(
            saleId = folioSale.id,
            voidedAt = nowMillis,
            voidedById = actor.id,
            voidedByName = actor.fullName,
            reason = "Room booking cancelled: $cleanReason",
            overrideApprovedBy = null
          )
          for (item in items) {
            val product = productDao.getById(item.productId) ?: continue
            val restoredQty = product.stockQty + item.quantity
            productDao.update(product.copy(stockQty = restoredQty, updatedAt = nowMillis))
            val restoreMovement = StockMovementEntity(
              id = UUID.randomUUID().toString(),
              createdAt = nowMillis,
              productId = product.id,
              productName = product.name,
              type = StockMovementType.SALE_VOID_RESTORE,
              qtyDelta = item.quantity,
              stockBefore = product.stockQty,
              stockAfter = restoredQty,
              unitCostKes = item.buyingPriceSnapshotKes,
              note = "Restored from cancelled Room ${booking.roomNumber} folio ${folioSale.receiptNo}",
              actorId = actor.id,
              actorName = actor.fullName
            )
            stockMovementDao.insert(restoreMovement)
            enqueueSyncAppend(SyncEntityType.STOCK_MOVEMENT, restoreMovement.id, nowMillis)
            enqueueSyncCoalesced(SyncEntityType.PRODUCT, product.id, "UPSERT", nowMillis)
          }
          enqueueSyncCoalesced(SyncEntityType.SALE, folioSale.id, "UPSERT", nowMillis)
        }
      }

      val mergedNotes = when {
        booking.notes.isBlank() -> "Cancelled: $cleanReason"
        else -> "${booking.notes} | Cancelled: $cleanReason"
      }

      val cancelledBooking = booking.copy(
        status = BookingStatus.CANCELLED,
        notes = mergedNotes,
        updatedAt = nowMillis
      )
      roomBookingDao.update(cancelledBooking)
      roomDao.updateStatus(booking.roomId, RoomStatus.AVAILABLE, nowMillis)

      enqueueSyncCoalesced(SyncEntityType.ROOM_BOOKING, cancelledBooking.bookingId, "UPSERT", nowMillis)
      enqueueSyncCoalesced(SyncEntityType.ROOM, booking.roomId, "UPSERT", nowMillis)

      appendAuditEntry(
        actionType = AuditActionType.ROOM_BOOKING_CANCELLED,
        entityType = SyncEntityType.ROOM_BOOKING,
        entityId = cancelledBooking.bookingId,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = "Cancelled booking for Room ${booking.roomNumber} (${booking.guestName})",
        details = "Room released to AVAILABLE | Prior accrued Bar/Kitchen: ${KesFormatter.format(booking.accruedBarKitchenKes)}",
        reason = cleanReason,
        nowMillis = nowMillis
      )

      cancelledBooking
    }
  }

  // ==================== INTERNAL HELPERS ====================

  private suspend fun generateRoomFolioReceiptNo(dateKey: String, nowMillis: Long): String {
    val branch = branchDao.getBranch()
    val branchCode = branch?.branchCode?.ifBlank { branch.branchName } ?: "SEN"
    val nextSeq = saleDao.countSalesForDate(dateKey) + 1
    val base = KesFormatter.generateReceiptNumber(branchCode, nextSeq, nowMillis)
    val cleanDevice = deviceId.uppercase().filter { it.isLetterOrDigit() }.takeLast(4).ifBlank { "POS" }
    return "$base-RM-$cleanDevice"
  }

  private suspend fun enqueueSyncCoalesced(
    entityType: String,
    entityId: String,
    operation: String,
    nowMillis: Long,
    payloadJson: String = ""
  ) {
    val existing = syncQueueDao.findPendingOrFailedByEntity(entityType, entityId)
    if (existing.isNotEmpty()) {
      val primary = existing.first()
      syncQueueDao.updateQueuePayload(
        queueId = primary.queueId,
        operation = operation,
        payloadJson = payloadJson,
        updatedAt = nowMillis
      )
      if (existing.size > 1) {
        syncQueueDao.markCoalesced(existing.drop(1).map { it.queueId }, nowMillis)
      }
    } else {
      syncQueueDao.enqueue(
        SyncQueueEntity(
          entityType = entityType,
          entityId = entityId,
          operation = operation,
          createdAt = nowMillis,
          payloadJson = payloadJson,
          updatedAt = nowMillis
        )
      )
    }
  }

  private suspend fun enqueueSyncAppend(
    entityType: String,
    entityId: String,
    nowMillis: Long,
    payloadJson: String = ""
  ) {
    syncQueueDao.enqueue(
      SyncQueueEntity(
        entityType = entityType,
        entityId = entityId,
        operation = "APPEND",
        createdAt = nowMillis,
        payloadJson = payloadJson,
        updatedAt = nowMillis
      )
    )
  }

  private suspend fun enforceAndAuditPermission(
    actor: AuthenticatedUser,
    permission: Permission,
    nowMillis: Long
  ) {
    try {
      AuthorizationGuard.requirePermission(actor, permission)
    } catch (ex: UnauthorizedActionException) {
      logSecurityDenied(actor, permission, nowMillis)
      throw ex
    }
  }

  private suspend fun logSecurityDenied(
    actor: AuthenticatedUser,
    permission: Permission,
    nowMillis: Long
  ) {
    db.withTransaction {
      appendAuditEntry(
        actionType = AuditActionType.SECURITY_DENIED,
        entityType = "Security",
        entityId = actor.id,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = "Blocked unauthorized action: ${permission.label}",
        details = "${actor.fullName} (${actor.role.displayName}) attempted restricted action '${permission.label}'",
        reason = "Enforced by SENA-BAR 4-role RBAC policy",
        nowMillis = nowMillis
      )
    }
  }

  private suspend fun appendAuditEntry(
    actionType: String,
    entityType: String,
    entityId: String,
    actorId: String,
    actorName: String,
    actorRole: String,
    summary: String,
    details: String,
    reason: String,
    nowMillis: Long
  ) {
    val latest = auditDao.getLatest()
    val seqNo = (latest?.seqNo ?: 0L) + 1L
    val prevHash = latest?.entryHash ?: AuditHashChain.GENESIS_HASH
    val entryHash = AuditHashChain.computeHash(
      seqNo = seqNo,
      createdAt = nowMillis,
      actionType = actionType,
      entityType = entityType,
      entityId = entityId,
      actorId = actorId,
      actorName = actorName,
      actorRole = actorRole,
      summary = summary,
      details = details,
      reason = reason,
      prevHash = prevHash
    )
    val entry = AuditTrailEntity(
      id = UUID.randomUUID().toString(),
      seqNo = seqNo,
      createdAt = nowMillis,
      actionType = actionType,
      entityType = entityType,
      entityId = entityId,
      actorId = actorId,
      actorName = actorName,
      actorRole = actorRole,
      summary = summary,
      details = details,
      reason = reason,
      deviceId = deviceId,
      prevHash = prevHash,
      entryHash = entryHash
    )
    auditDao.insert(entry)
    enqueueSyncAppend(SyncEntityType.AUDIT_LOG, entry.id, nowMillis)
  }

  companion object {
    const val MILLIS_PER_DAY = 86_400_000.0

    fun calculateNights(checkInMillis: Long, checkOutMillis: Long): Int {
      val diffMillis = (checkOutMillis - checkInMillis).coerceAtLeast(0L)
      return max(1, ceil(diffMillis / MILLIS_PER_DAY).toInt())
    }
  }
}
