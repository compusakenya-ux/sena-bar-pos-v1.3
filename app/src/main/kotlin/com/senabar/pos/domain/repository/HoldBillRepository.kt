package com.senabar.pos.domain.repository

import androidx.room.withTransaction
import com.senabar.pos.core.security.AuthenticatedUser
import com.senabar.pos.core.security.AuthorizationGuard
import com.senabar.pos.core.security.Permission
import com.senabar.pos.core.security.UnauthorizedActionException
import com.senabar.pos.core.security.UserRole
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.AuditHashChain
import com.senabar.pos.data.local.SenaBarDatabase
import com.senabar.pos.data.local.entity.AuditActionType
import com.senabar.pos.data.local.entity.AuditTrailEntity
import com.senabar.pos.data.local.entity.CreditPaymentEntity
import com.senabar.pos.data.local.entity.KitchenStatus
import com.senabar.pos.data.local.entity.OrderType
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.data.local.entity.ProductEntity
import com.senabar.pos.data.local.entity.ProductStation
import com.senabar.pos.data.local.entity.SaleEntity
import com.senabar.pos.data.local.entity.SaleItemEntity
import com.senabar.pos.data.local.entity.SaleStatus
import com.senabar.pos.data.local.entity.StockMovementEntity
import com.senabar.pos.data.local.entity.StockMovementType
import com.senabar.pos.data.local.entity.SyncEntityType
import com.senabar.pos.data.local.entity.SyncQueueEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Dedicated repository managing SENA-BAR v2.0 HOLD & Staged Payments:
 * - Customers can place bills on HOLD for at most 3 hours (10,800,000 ms) while continuing
 *   to accrue items, without blocking receipt generation for other counter customers.
 * - Supervisor approval PIN (Supervisor or Manager) is strictly required when creating a
 *   HOLD bill AND for EACH subsequent order batch added to an existing HOLD bill.
 * - After 3 hours (`nowMillis >= heldAt + 3h`), held bills automatically transition to
 *   [SaleStatus.UNPAID], locking out any further item additions and strictly requiring
 *   MANAGER-only credentials ([UserRole.MANAGER]) to settle.
 */
class HoldBillRepository(
  private val db: SenaBarDatabase,
  private val deviceId: String = "POS"
) {
  companion object {
    const val HOLD_MAX_DURATION_MILLIS: Long = 3L * 60L * 60L * 1000L // 10,800,000 ms (3 hours)
    const val PAYMENT_METHOD_HOLD: String = "HOLD"
  }

  private val branchDao = db.branchConfigDao()
  private val userDao = db.userDao()
  private val productDao = db.productDao()
  private val saleDao = db.saleDao()
  private val stockMovementDao = db.stockMovementDao()
  private val creditPaymentDao = db.creditPaymentDao()
  private val auditDao = db.auditTrailDao()
  private val syncQueueDao = db.syncQueueDao()

  // ==================== REACTIVE & QUERY STREAMS ====================

  fun observeHeldAndUnpaidBills(): Flow<List<SaleWithItems>> =
    saleDao.observeHeldAndUnpaidSales().map { sales ->
      if (sales.isEmpty()) {
        emptyList()
      } else {
        val itemsBySaleId = saleDao.getSaleItemsBySaleIds(sales.map { it.id }).groupBy { it.saleId }
        sales.map { sale ->
          SaleWithItems(sale = sale, items = itemsBySaleId[sale.id].orEmpty())
        }
      }
    }

  suspend fun getHeldAndUnpaidBills(): List<SaleWithItems> {
    val sales = saleDao.getHeldAndUnpaidSales()
    if (sales.isEmpty()) return emptyList()
    val itemsBySaleId = saleDao.getSaleItemsBySaleIds(sales.map { it.id }).groupBy { it.saleId }
    return sales.map { sale ->
      SaleWithItems(sale = sale, items = itemsBySaleId[sale.id].orEmpty())
    }
  }

  suspend fun getHeldBillById(saleId: String): SaleWithItems? {
    val sale = saleDao.getSaleById(saleId) ?: return null
    val items = saleDao.getItemsForSale(saleId)
    return SaleWithItems(sale = sale, items = items)
  }

  // ==================== 3-HOUR AUTOMATIC EXPIRY ENFORCEMENT ====================

  /**
   * Transitions all overdue [SaleStatus.HELD] bills whose `holdExpiresAt <= nowMillis`
   * into [SaleStatus.UNPAID], enqueues coalesced `SALE` UPSERTs, and records tamper-evident
   * [AuditActionType.HOLD_ORDER_EXPIRED] audit entries.
   */
  suspend fun expireOverdueHeldBills(nowMillis: Long = System.currentTimeMillis()): Int {
    val overdue = saleDao.getOverdueHeldSales(nowMillis)
    if (overdue.isEmpty()) return 0

    return db.withTransaction {
      val stillOverdue = saleDao.getOverdueHeldSales(nowMillis)
      var expiredCount = 0
      for (sale in stillOverdue) {
        if (sale.status != SaleStatus.HELD) continue
        val expiredSale = sale.copy(
          status = SaleStatus.UNPAID,
          expiredAt = nowMillis,
          updatedAt = nowMillis
        )
        saleDao.updateSale(expiredSale)
        enqueueSyncCoalesced(SyncEntityType.SALE, expiredSale.id, "UPSERT", nowMillis)

        val heldTimestamp = sale.heldAt ?: sale.createdAt
        appendAuditEntry(
          actionType = AuditActionType.HOLD_ORDER_EXPIRED,
          entityType = SyncEntityType.SALE,
          entityId = expiredSale.id,
          actorId = "SYSTEM",
          actorName = "Hold Expiry Enforcer",
          actorRole = "System",
          summary = "Held bill ${sale.receiptNo} (${sale.tableOrTab}) expired after 3 hours -> UNPAID (${KesFormatter.format(sale.totalKes)})",
          details = "Original Waiter: ${sale.waiterName} | Held at: ${KesFormatter.formatTimestamp(heldTimestamp)} | Further additions locked; Manager PIN required to settle",
          reason = "Exceeded 3-hour maximum hold duration",
          nowMillis = nowMillis
        )
        expiredCount++
      }
      expiredCount
    }
  }

  // ==================== CREATE HELD BILL (SUPERVISOR PIN REQUIRED) ====================

  suspend fun createHeldBill(
    actor: AuthenticatedUser,
    cartLines: List<CartLineInput>,
    tableOrTab: String = "Bar Counter",
    customerName: String = "",
    customerPhone: String = "",
    orderNotes: String = "",
    supervisorPin: String,
    idempotencyKey: String? = null,
    nowMillis: Long = System.currentTimeMillis()
  ): SaleWithItems {
    expireOverdueHeldBills(nowMillis)
    enforceAndAuditPermission(actor, Permission.TAKE_ORDERS, nowMillis)
    require(cartLines.isNotEmpty()) { "Order ticket cannot be empty." }

    val approver = AuthorizationGuard.verifySupervisorApprovalPin(
      approvers = userDao.getActiveOverrideApprovers(),
      pin = supervisorPin
    )
    if (approver == null) {
      db.withTransaction {
        appendAuditEntry(
          actionType = AuditActionType.OVERRIDE_DENIED,
          entityType = SyncEntityType.SALE,
          entityId = "HOLD_BILL_CREATE",
          actorId = actor.id,
          actorName = actor.fullName,
          actorRole = actor.role.displayName,
          summary = "HOLD bill creation denied for ${actor.fullName} — invalid Supervisor approval PIN",
          details = "Table/Tab: ${tableOrTab.trim().ifBlank { "Bar Counter" }} | Supervisor or Manager PIN is required to place a bill on HOLD",
          reason = "Invalid Supervisor approval PIN",
          nowMillis = nowMillis
        )
      }
      throw SecurityException("Valid Supervisor approval PIN is required to place a bill on HOLD.")
    }

    val normalizedKey = idempotencyKey?.trim()?.takeIf { it.isNotEmpty() }
    if (normalizedKey != null) {
      val existing = saleDao.getByIdempotencyKey(normalizedKey)
      if (existing != null) {
        return SaleWithItems(existing, saleDao.getItemsForSale(existing.id))
      }
    }

    val branch = branchDao.getBranch() ?: error("Venue branch is not configured.")
    val coalescedLines = coalesceCartLines(cartLines)
    val cleanTable = tableOrTab.trim().ifBlank { "Bar Counter" }
    val dateKey = KesFormatter.todayDateKey(nowMillis)
    val approverRole = UserRole.fromString(approver.role)

    return db.withTransaction {
      if (normalizedKey != null) {
        val existing = saleDao.getByIdempotencyKey(normalizedKey)
        if (existing != null) {
          return@withTransaction SaleWithItems(existing, saleDao.getItemsForSale(existing.id))
        }
      }

      val saleId = UUID.randomUUID().toString()
      val nextSeq = saleDao.countSalesForDate(dateKey) + 1
      val receiptNo = buildHoldReceiptNo(
        branchCodeOrName = branch.branchCode.ifBlank { branch.branchName },
        sequenceToday = nextSeq,
        nowMillis = nowMillis
      )

      val resolvedItems = mutableListOf<SaleItemEntity>()
      val stockMovements = mutableListOf<StockMovementEntity>()
      val updatedProducts = mutableListOf<ProductEntity>()
      var subtotal = 0.0
      var hasKitchenItems = false

      for (line in coalescedLines) {
        val product = productDao.getById(line.productId)
          ?: error("Menu item not found: ${line.productId}")
        require(product.isActive) { "${product.name} is archived and cannot be ordered." }
        require(product.isAvailable) {
          "${product.name} is currently 86'd / Out of Stock in ${ProductStation.displayLabel(product.station)}."
        }
        require(product.stockQty >= line.quantity) {
          "Insufficient stock for ${product.name}. Available: ${KesFormatter.formatQty(product.stockQty)} ${product.unit}."
        }

        if (product.station.equals(ProductStation.KITCHEN, ignoreCase = true)) {
          hasKitchenItems = true
        }

        val lineTotal = product.sellingPriceKes * line.quantity
        subtotal += lineTotal

        resolvedItems += SaleItemEntity(
          id = UUID.randomUUID().toString(),
          saleId = saleId,
          productId = product.id,
          productName = product.name,
          station = product.station,
          unit = product.unit,
          quantity = line.quantity,
          unitPriceKes = product.sellingPriceKes,
          buyingPriceSnapshotKes = product.buyingPriceKes,
          lineTotalKes = lineTotal
        )

        val newStock = product.stockQty - line.quantity
        updatedProducts += product.copy(stockQty = newStock, updatedAt = nowMillis)
        stockMovements += StockMovementEntity(
          id = UUID.randomUUID().toString(),
          createdAt = nowMillis,
          productId = product.id,
          productName = product.name,
          type = StockMovementType.SALE_OUT,
          qtyDelta = -line.quantity,
          stockBefore = product.stockQty,
          stockAfter = newStock,
          unitCostKes = product.buyingPriceKes,
          note = "Hold Bill $receiptNo ($cleanTable)",
          actorId = actor.id,
          actorName = actor.fullName
        )
      }

      val holdExpiresAt = nowMillis + HOLD_MAX_DURATION_MILLIS
      val initialKitchenStatus = if (hasKitchenItems) KitchenStatus.PENDING else KitchenStatus.NONE
      val approverLabel = "${approver.fullName} (${approverRole.displayName})"

      val sale = SaleEntity(
        id = saleId,
        receiptNo = receiptNo,
        dateKey = dateKey,
        createdAt = nowMillis,
        waiterId = actor.id,
        waiterName = actor.fullName,
        tableOrTab = cleanTable,
        orderNotes = orderNotes.trim(),
        kitchenStatus = initialKitchenStatus,
        kitchenUpdatedAt = if (hasKitchenItems) nowMillis else null,
        kitchenUpdatedByName = if (hasKitchenItems) actor.fullName else null,
        paymentMethod = PAYMENT_METHOD_HOLD,
        paymentRef = "",
        splitPaymentDetails = "",
        customerName = customerName.trim(),
        customerPhone = customerPhone.trim(),
        subtotalKes = subtotal,
        discountKes = 0.0,
        totalKes = subtotal,
        amountPaidKes = 0.0,
        balanceDueKes = subtotal,
        overrideApprovedBy = approverLabel,
        status = SaleStatus.HELD,
        idempotencyKey = normalizedKey,
        orderType = OrderType.HOLD_BILL,
        heldAt = nowMillis,
        holdExpiresAt = holdExpiresAt,
        heldByName = actor.fullName,
        holdApproverName = approver.fullName,
        updatedAt = nowMillis
      )

      saleDao.insertSale(sale)
      saleDao.insertSaleItems(resolvedItems)
      updatedProducts.forEach { productDao.update(it) }
      stockMovements.forEach { stockMovementDao.insert(it) }

      enqueueSyncCoalesced(SyncEntityType.SALE, sale.id, "UPSERT", nowMillis)
      resolvedItems.forEach { enqueueSyncCoalesced(SyncEntityType.SALE_ITEM, it.id, "APPEND", nowMillis) }
      stockMovements.forEach { enqueueSyncCoalesced(SyncEntityType.STOCK_MOVEMENT, it.id, "APPEND", nowMillis) }
      updatedProducts.forEach { enqueueSyncCoalesced(SyncEntityType.PRODUCT, it.id, "UPSERT", nowMillis) }

      val itemsSummary = resolvedItems.joinToString(", ") {
        "${KesFormatter.formatQty(it.quantity)}x ${it.productName} [${it.station}]"
      }
      val details = buildString {
        append("Table/Tab: $cleanTable")
        if (customerName.isNotBlank()) append(" | Guest: ${customerName.trim()}")
        append(" | Approved by: $approverLabel")
        append(" | Expires at: ${KesFormatter.formatTimestamp(holdExpiresAt)} (3h max)")
        if (hasKitchenItems) append(" | Sent to Kitchen (PENDING)")
        if (orderNotes.isNotBlank()) append(" | Note: ${orderNotes.trim()}")
        append(" | Items: $itemsSummary")
      }

      appendAuditEntry(
        actionType = AuditActionType.HOLD_ORDER_CREATED,
        entityType = SyncEntityType.SALE,
        entityId = sale.id,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = "HOLD bill $receiptNo ($cleanTable) opened for ${KesFormatter.format(subtotal)} (approved by ${approver.fullName})",
        details = details,
        reason = "Customer chose HOLD (max 3 hours)",
        nowMillis = nowMillis
      )

      SaleWithItems(sale = sale, items = resolvedItems)
    }
  }

  // ==================== ADD ITEMS TO HELD BILL (SUPERVISOR PIN REQUIRED EACH TIME) ====================

  suspend fun addItemsToHeldBill(
    actor: AuthenticatedUser,
    saleId: String,
    additionalCartLines: List<CartLineInput>,
    orderNotes: String = "",
    supervisorPin: String,
    nowMillis: Long = System.currentTimeMillis()
  ): SaleWithItems {
    expireOverdueHeldBills(nowMillis)
    enforceAndAuditPermission(actor, Permission.TAKE_ORDERS, nowMillis)
    require(additionalCartLines.isNotEmpty()) { "At least one item is required to add to the held bill." }

    val preCheckSale = saleDao.getSaleById(saleId) ?: error("Held bill not found.")
    if (preCheckSale.status == SaleStatus.UNPAID ||
      (preCheckSale.status == SaleStatus.HELD && preCheckSale.holdExpiresAt != null && nowMillis >= preCheckSale.holdExpiresAt)
    ) {
      if (preCheckSale.status == SaleStatus.HELD) {
        expireOverdueHeldBills(nowMillis)
      }
      throw IllegalStateException(
        "This held bill has exceeded the 3-hour limit and is now UNPAID. No more items can be added; Manager credentials are required to settle."
      )
    }
    if (preCheckSale.status != SaleStatus.HELD) {
      throw IllegalStateException("Cannot add items because bill ${preCheckSale.receiptNo} is ${preCheckSale.status}.")
    }

    val approver = AuthorizationGuard.verifySupervisorApprovalPin(
      approvers = userDao.getActiveOverrideApprovers(),
      pin = supervisorPin
    )
    if (approver == null) {
      db.withTransaction {
        appendAuditEntry(
          actionType = AuditActionType.OVERRIDE_DENIED,
          entityType = SyncEntityType.SALE,
          entityId = saleId,
          actorId = actor.id,
          actorName = actor.fullName,
          actorRole = actor.role.displayName,
          summary = "Adding items to HOLD bill ${preCheckSale.receiptNo} denied — invalid Supervisor approval PIN",
          details = "Requested by: ${actor.fullName} (${actor.role.displayName}) | Every subsequent addition to a HOLD bill requires Supervisor PIN approval",
          reason = "Invalid Supervisor approval PIN",
          nowMillis = nowMillis
        )
      }
      throw SecurityException("Valid Supervisor approval PIN is required for each addition to a HOLD bill.")
    }

    val coalescedLines = coalesceCartLines(additionalCartLines)
    val approverRole = UserRole.fromString(approver.role)
    val approverLabel = "${approver.fullName} (${approverRole.displayName})"

    return db.withTransaction {
      val sale = saleDao.getSaleById(saleId) ?: error("Held bill not found.")
      if (sale.status == SaleStatus.UNPAID ||
        (sale.status == SaleStatus.HELD && sale.holdExpiresAt != null && nowMillis >= sale.holdExpiresAt)
      ) {
        throw IllegalStateException(
          "This held bill has exceeded the 3-hour limit and is now UNPAID. No more items can be added; Manager credentials are required to settle."
        )
      }
      if (sale.status != SaleStatus.HELD) {
        throw IllegalStateException("Cannot add items because bill ${sale.receiptNo} is ${sale.status}.")
      }

      val newItems = mutableListOf<SaleItemEntity>()
      val stockMovements = mutableListOf<StockMovementEntity>()
      val updatedProducts = mutableListOf<ProductEntity>()
      var addedSubtotal = 0.0
      var addedHasKitchen = false

      for (line in coalescedLines) {
        val product = productDao.getById(line.productId)
          ?: error("Menu item not found: ${line.productId}")
        require(product.isActive) { "${product.name} is archived and cannot be ordered." }
        require(product.isAvailable) {
          "${product.name} is currently 86'd / Out of Stock in ${ProductStation.displayLabel(product.station)}."
        }
        require(product.stockQty >= line.quantity) {
          "Insufficient stock for ${product.name}. Available: ${KesFormatter.formatQty(product.stockQty)} ${product.unit}."
        }

        if (product.station.equals(ProductStation.KITCHEN, ignoreCase = true)) {
          addedHasKitchen = true
        }

        val lineTotal = product.sellingPriceKes * line.quantity
        addedSubtotal += lineTotal

        newItems += SaleItemEntity(
          id = UUID.randomUUID().toString(),
          saleId = sale.id,
          productId = product.id,
          productName = product.name,
          station = product.station,
          unit = product.unit,
          quantity = line.quantity,
          unitPriceKes = product.sellingPriceKes,
          buyingPriceSnapshotKes = product.buyingPriceKes,
          lineTotalKes = lineTotal
        )

        val newStock = product.stockQty - line.quantity
        updatedProducts += product.copy(stockQty = newStock, updatedAt = nowMillis)
        stockMovements += StockMovementEntity(
          id = UUID.randomUUID().toString(),
          createdAt = nowMillis,
          productId = product.id,
          productName = product.name,
          type = StockMovementType.SALE_OUT,
          qtyDelta = -line.quantity,
          stockBefore = product.stockQty,
          stockAfter = newStock,
          unitCostKes = product.buyingPriceKes,
          note = "Hold Add-On ${sale.receiptNo} (${sale.tableOrTab})",
          actorId = actor.id,
          actorName = actor.fullName
        )
      }

      val trimmedNote = orderNotes.trim()
      val mergedNotes = when {
        trimmedNote.isBlank() -> sale.orderNotes
        sale.orderNotes.isBlank() -> trimmedNote
        else -> "${sale.orderNotes} | $trimmedNote"
      }

      val nextKitchenStatus = if (addedHasKitchen) KitchenStatus.PENDING else sale.kitchenStatus
      val nextKitchenUpdatedAt = if (addedHasKitchen) nowMillis else sale.kitchenUpdatedAt
      val nextKitchenUpdatedBy = if (addedHasKitchen) actor.fullName else sale.kitchenUpdatedByName

      // CRITICAL: Never extend holdExpiresAt or heldAt when adding subsequent items!
      val updatedSale = sale.copy(
        subtotalKes = sale.subtotalKes + addedSubtotal,
        totalKes = sale.totalKes + addedSubtotal,
        balanceDueKes = sale.balanceDueKes + addedSubtotal,
        holdApproverName = approver.fullName,
        overrideApprovedBy = approverLabel,
        orderNotes = mergedNotes,
        kitchenStatus = nextKitchenStatus,
        kitchenUpdatedAt = nextKitchenUpdatedAt,
        kitchenUpdatedByName = nextKitchenUpdatedBy,
        updatedAt = nowMillis
      )

      saleDao.updateSale(updatedSale)
      saleDao.insertSaleItems(newItems)
      updatedProducts.forEach { productDao.update(it) }
      stockMovements.forEach { stockMovementDao.insert(it) }

      // Enqueue ONLY the updated Sale header (coalesced UPSERT) and ONLY the newly added rows
      enqueueSyncCoalesced(SyncEntityType.SALE, updatedSale.id, "UPSERT", nowMillis)
      newItems.forEach { enqueueSyncCoalesced(SyncEntityType.SALE_ITEM, it.id, "APPEND", nowMillis) }
      stockMovements.forEach { enqueueSyncCoalesced(SyncEntityType.STOCK_MOVEMENT, it.id, "APPEND", nowMillis) }
      updatedProducts.forEach { enqueueSyncCoalesced(SyncEntityType.PRODUCT, it.id, "UPSERT", nowMillis) }

      val addedItemsSummary = newItems.joinToString(", ") {
        "${KesFormatter.formatQty(it.quantity)}x ${it.productName} [${it.station}]"
      }

      appendAuditEntry(
        actionType = AuditActionType.OVERRIDE_APPROVED,
        entityType = SyncEntityType.SALE,
        entityId = updatedSale.id,
        actorId = approver.id,
        actorName = approver.fullName,
        actorRole = approverRole.displayName,
        summary = "${approverRole.displayName} ${approver.fullName} approved add-on batch to HOLD bill ${updatedSale.receiptNo} for ${actor.fullName}",
        details = "Added: $addedItemsSummary (+${KesFormatter.format(addedSubtotal)}) | Original expiry preserved: ${KesFormatter.formatTimestamp(updatedSale.holdExpiresAt ?: nowMillis)}",
        reason = "Supervisor approval for HOLD bill addition",
        nowMillis = nowMillis
      )

      appendAuditEntry(
        actionType = AuditActionType.HOLD_ORDER_CREATED,
        entityType = SyncEntityType.SALE,
        entityId = updatedSale.id,
        actorId = actor.id,
        actorName = actor.fullName,
        actorRole = actor.role.displayName,
        summary = "Added ${KesFormatter.format(addedSubtotal)} to HOLD bill ${updatedSale.receiptNo} (${updatedSale.tableOrTab}); new total ${KesFormatter.format(updatedSale.totalKes)}",
        details = "Approved by: $approverLabel | New items: $addedItemsSummary" +
          if (addedHasKitchen) " | Kitchen re-queued (PENDING)" else "",
        reason = "Additional round added to active HOLD bill",
        nowMillis = nowMillis
      )

      SaleWithItems(sale = updatedSale, items = saleDao.getItemsForSale(updatedSale.id))
    }
  }

  // ==================== SETTLE HELD OR EXPIRED UNPAID BILL ====================

  suspend fun settleHeldOrUnpaidBill(
    actor: AuthenticatedUser,
    saleId: String,
    paymentMethod: String,
    paymentRef: String = "",
    splitPaymentDetails: String = "",
    amountPaidKes: Double,
    managerPinForUnpaid: String? = null,
    managerReason: String = "",
    nowMillis: Long = System.currentTimeMillis()
  ): SaleWithItems {
    // Atomically enforce exact 3-hour boundary before settlement check
    expireOverdueHeldBills(nowMillis)

    val sale = saleDao.getSaleById(saleId) ?: error("Bill not found.")

    val verifiedManager = when (sale.status) {
      SaleStatus.UNPAID -> {
        val manager = AuthorizationGuard.verifyManagerOnlyPin(
          managers = userDao.getActiveManagers(),
          pin = managerPinForUnpaid.orEmpty()
        )
        if (manager == null) {
          db.withTransaction {
            appendAuditEntry(
              actionType = AuditActionType.OVERRIDE_DENIED,
              entityType = SyncEntityType.SALE,
              entityId = sale.id,
              actorId = actor.id,
              actorName = actor.fullName,
              actorRole = actor.role.displayName,
              summary = "UNPAID bill ${sale.receiptNo} settlement rejected — Manager credentials required",
              details = "Attempted by ${actor.fullName} (${actor.role.displayName}) | Expired (>3h) UNPAID bills can ONLY be settled with an active Manager PIN (Supervisors and Waiters are rejected)",
              reason = managerReason.trim().ifBlank { "Invalid or non-Manager PIN supplied" },
              nowMillis = nowMillis
            )
          }
          throw SecurityException(
            "This bill expired after 3 hours (UNPAID) and can ONLY be settled with Manager credentials."
          )
        }
        manager
      }

      SaleStatus.HELD -> {
        enforceAndAuditPermission(actor, Permission.PROCESS_PAYMENT, nowMillis)
        null
      }

      else -> throw IllegalStateException("Bill is not open for settlement.")
    }

    val cleanMethod = paymentMethod.trim().uppercase()
    require(cleanMethod.isNotBlank() && cleanMethod != PAYMENT_METHOD_HOLD) {
      "Select a valid payment method (Cash, M-Pesa, Card, or Split)."
    }
    require(amountPaidKes + 0.005 >= sale.totalKes) {
      "Amount paid (${KesFormatter.format(amountPaidKes)}) must be at least the total due (${KesFormatter.format(sale.totalKes)})."
    }
    val changeKes = (amountPaidKes - sale.totalKes).coerceAtLeast(0.0)

    return db.withTransaction {
      val currentSale = saleDao.getSaleById(saleId) ?: error("Bill not found.")
      if (currentSale.status != SaleStatus.HELD && currentSale.status != SaleStatus.UNPAID) {
        throw IllegalStateException("Bill is not open for settlement.")
      }
      if (currentSale.status == SaleStatus.UNPAID && verifiedManager == null) {
        throw SecurityException(
          "This bill expired after 3 hours (UNPAID) and can ONLY be settled with Manager credentials."
        )
      }

      val wasUnpaid = currentSale.status == SaleStatus.UNPAID
      val settledSale = currentSale.copy(
        status = SaleStatus.COMPLETED,
        paymentMethod = cleanMethod,
        paymentRef = paymentRef.trim(),
        splitPaymentDetails = splitPaymentDetails.trim(),
        amountPaidKes = amountPaidKes,
        balanceDueKes = 0.0,
        settledAt = nowMillis,
        settledByManagerName = verifiedManager?.fullName,
        overrideApprovedBy = verifiedManager?.let {
          "${it.fullName} (${UserRole.MANAGER.displayName} — UNPAID Settlement)"
        } ?: currentSale.overrideApprovedBy,
        updatedAt = nowMillis
      )
      saleDao.updateSale(settledSale)

      val paymentNote = buildString {
        if (wasUnpaid) {
          append("Expired UNPAID (>3h) settled by Manager ${verifiedManager!!.fullName}")
          if (managerReason.isNotBlank()) append(" | Reason: ${managerReason.trim()}")
        } else {
          append("Held bill settled within 3-hour window")
        }
        if (changeKes > 0.005) append(" | Change: ${KesFormatter.format(changeKes)}")
      }

      val payment = CreditPaymentEntity(
        id = UUID.randomUUID().toString(),
        saleId = settledSale.id,
        receiptNo = settledSale.receiptNo,
        customerName = settledSale.customerName.ifBlank { settledSale.tableOrTab },
        amountKes = settledSale.totalKes,
        paymentMethod = cleanMethod,
        paymentRef = paymentRef.trim(),
        note = paymentNote,
        createdAt = nowMillis,
        actorId = verifiedManager?.id ?: actor.id,
        actorName = verifiedManager?.fullName ?: actor.fullName
      )
      creditPaymentDao.insert(payment)

      // CRITICAL: Enqueue ONLY SALE (UPSERT) and TAB_PAYMENT (APPEND).
      // NEVER re-enqueue SaleItemEntity rows and NEVER re-deduct stock!
      enqueueSyncCoalesced(SyncEntityType.SALE, settledSale.id, "UPSERT", nowMillis)
      enqueueSyncCoalesced(SyncEntityType.TAB_PAYMENT, payment.id, "APPEND", nowMillis)

      val details = buildString {
        append("Table/Tab: ${settledSale.tableOrTab} | Payment: ${PaymentMethod.displayLabel(cleanMethod)}")
        if (paymentRef.isNotBlank()) append(" (Ref: ${paymentRef.trim()})")
        if (splitPaymentDetails.isNotBlank()) append(" [Split: ${splitPaymentDetails.trim()}]")
        append(" | Tendered: ${KesFormatter.format(amountPaidKes)}")
        if (changeKes > 0.005) append(" | Change: ${KesFormatter.format(changeKes)}")
        if (wasUnpaid && verifiedManager != null) {
          append(" | Manager Unlock: ${verifiedManager.fullName}")
        }
      }

      appendAuditEntry(
        actionType = AuditActionType.HOLD_ORDER_SETTLED,
        entityType = SyncEntityType.SALE,
        entityId = settledSale.id,
        actorId = verifiedManager?.id ?: actor.id,
        actorName = verifiedManager?.fullName ?: actor.fullName,
        actorRole = if (verifiedManager != null) UserRole.MANAGER.displayName else actor.role.displayName,
        summary = "${if (wasUnpaid) "Expired UNPAID" else "HOLD"} bill ${settledSale.receiptNo} (${settledSale.tableOrTab}) settled for ${KesFormatter.format(settledSale.totalKes)}",
        details = details,
        reason = if (wasUnpaid) managerReason.trim().ifBlank { "Manager unlocked and settled expired UNPAID bill" } else "",
        nowMillis = nowMillis
      )

      SaleWithItems(sale = settledSale, items = saleDao.getItemsForSale(settledSale.id))
    }
  }

  // ==================== INTERNAL HELPERS ====================

  private fun coalesceCartLines(cartLines: List<CartLineInput>): List<CartLineInput> {
    val totals = LinkedHashMap<String, Double>()
    for (line in cartLines) {
      require(line.quantity > 0.0) { "Quantity must be greater than zero." }
      totals[line.productId] = (totals[line.productId] ?: 0.0) + line.quantity
    }
    return totals.entries.map { (productId, qty) -> CartLineInput(productId = productId, quantity = qty) }
  }

  private fun buildHoldReceiptNo(
    branchCodeOrName: String,
    sequenceToday: Int,
    nowMillis: Long
  ): String {
    val base = KesFormatter.generateReceiptNumber(branchCodeOrName, sequenceToday, nowMillis)
    val deviceTag = deviceId
      .uppercase()
      .filter { it.isLetterOrDigit() }
      .takeLast(4)
      .ifBlank { "POS" }
    return "$base-H$deviceTag"
  }

  private suspend fun enforceAndAuditPermission(
    actor: AuthenticatedUser,
    permission: Permission,
    nowMillis: Long
  ) {
    try {
      AuthorizationGuard.requirePermission(actor, permission)
    } catch (ex: UnauthorizedActionException) {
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
          reason = "Enforced by SENA-BAR RBAC policy",
          nowMillis = nowMillis
        )
      }
      throw ex
    }
  }

  private suspend fun enqueueSyncCoalesced(
    entityType: String,
    entityId: String,
    operation: String,
    nowMillis: Long,
    payloadJson: String = ""
  ) {
    val existing = syncQueueDao.findPendingOrFailedByEntity(entityType, entityId)
    if (existing.isEmpty()) {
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
      return
    }

    val keep = existing.first()
    val resolvedOperation = if (keep.operation == "UPSERT" || operation == "UPSERT") {
      "UPSERT"
    } else {
      operation
    }
    syncQueueDao.updateQueuePayload(
      queueId = keep.queueId,
      operation = resolvedOperation,
      payloadJson = payloadJson,
      updatedAt = nowMillis
    )
    if (existing.size > 1) {
      syncQueueDao.markCoalesced(
        queueIds = existing.drop(1).map { it.queueId },
        syncedAt = nowMillis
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
    enqueueSyncCoalesced(SyncEntityType.AUDIT_LOG, entry.id, "APPEND", nowMillis)
  }
}
