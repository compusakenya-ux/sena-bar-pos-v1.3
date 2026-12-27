package com.senabar.pos.data.sync

import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.entity.AuditTrailEntity
import com.senabar.pos.data.local.entity.BranchConfigEntity
import com.senabar.pos.data.local.entity.CreditPaymentEntity
import com.senabar.pos.data.local.entity.ExpenseEntity
import com.senabar.pos.data.local.entity.PriceHistoryEntity
import com.senabar.pos.data.local.entity.ProductEntity
import com.senabar.pos.data.local.entity.ProductStation
import com.senabar.pos.data.local.entity.RoomBookingEntity
import com.senabar.pos.data.local.entity.RoomEntity
import com.senabar.pos.data.local.entity.RoomStatus
import com.senabar.pos.data.local.entity.SaleEntity
import com.senabar.pos.data.local.entity.SaleItemEntity
import com.senabar.pos.data.local.entity.StockMovementEntity
import com.senabar.pos.data.local.entity.SyncEntityType
import com.senabar.pos.data.local.entity.UserEntity
import java.util.Locale

/**
 * Maps local Room entities to and from Google Sheets rows across all SENA-BAR v2.0 workbook tabs:
 * BranchSummary, Users, Products, Sales, SaleItems, StockMovements, PriceHistory, Expenses,
 * AuditLogs, Rooms, RoomBookings, TabPayments.
 * AuditLogs tab is strictly simplified human-readable text (no raw JSON).
 */
object SheetsRowMapper {

  data class TabSchema(
    val tabName: String,
    val headers: List<String>
  )

  const val ROOMS_TAB_NAME = "Rooms"
  const val ROOM_BOOKINGS_TAB_NAME = "RoomBookings"
  const val TAB_PAYMENTS_TAB_NAME = "TabPayments"

  val BRANCH_SUMMARY_TAB = TabSchema(
    SyncEntityType.BRANCH_SUMMARY,
    listOf(
      "Branch ID", "Business Name", "Business Type", "Branch Name", "Branch Code",
      "Location", "Phone", "Till / Paybill", "KRA PIN", "Currency", "Receipt Note", "Created At (EAT)"
    )
  )

  val USERS_TAB = TabSchema(
    SyncEntityType.USER,
    listOf(
      "User ID", "Full Name", "Role", "PIN Hash",
      "Can Receive Stock", "Can Adjust Prices", "Can Void Sales", "Can Discount",
      "Can Manage Menu", "Can Record Expenses", "Can 86 Kitchen Items",
      "Active", "Created At", "Updated At"
    )
  )

  val PRODUCTS_TAB = TabSchema(
    SyncEntityType.PRODUCT,
    listOf(
      "Product ID", "SKU", "Item Name", "Category", "Station", "Unit",
      "Buying Cost (KES)", "Selling Price (KES)", "Current Stock", "Low Stock Alert",
      "Available (Not 86d)", "Active", "Updated At"
    )
  )

  val SALES_TAB = TabSchema(
    SyncEntityType.SALE,
    listOf(
      // Columns A-Y (1-25): backward-compatible v1.2 schema
      "Sale ID", "Receipt #", "Date", "Timestamp (EAT)", "Waiter ID", "Waiter Name",
      "Table / Tab", "Order Notes", "Kitchen Status", "Kitchen Updated By",
      "Payment Method", "M-Pesa / Ref", "Split Details", "Guest Name", "Guest Phone",
      "Subtotal (KES)", "Discount (KES)", "Total (KES)", "Paid (KES)", "Balance Due (KES)",
      "Override Approved By", "Status", "Voided At", "Voided By", "Void Reason",
      // Columns Z-AI (26-35): v2.0 Hold Bills, Room Tabs & Idempotency fields
      "Order Type", "Room #", "Booking ID", "Held At (EAT)", "Hold Expires At (EAT)",
      "Expired At (EAT)", "Hold Approver", "Settled At (EAT)", "Settled By Manager",
      "Idempotency Key"
    )
  )

  val SALE_ITEMS_TAB = TabSchema(
    SyncEntityType.SALE_ITEM,
    listOf(
      "Sale Item ID", "Sale ID", "Product ID", "Item Name", "Station", "Unit",
      "Quantity", "Unit Price (KES)", "Cost Snapshot (KES)", "Line Total (KES)"
    )
  )

  val STOCK_MOVEMENTS_TAB = TabSchema(
    SyncEntityType.STOCK_MOVEMENT,
    listOf(
      "Movement ID", "Timestamp (EAT)", "Product ID", "Item Name", "Type",
      "Qty Delta", "Stock Before", "Stock After", "Unit Cost (KES)", "Supplier / Note",
      "Actor ID", "Actor Name"
    )
  )

  val PRICE_HISTORY_TAB = TabSchema(
    SyncEntityType.PRICE_HISTORY,
    listOf(
      "Change ID", "Timestamp (EAT)", "Product ID", "Item Name",
      "Old Buying (KES)", "New Buying (KES)", "Old Selling (KES)", "New Selling (KES)",
      "Reason", "Actor ID", "Actor Name"
    )
  )

  val EXPENSES_TAB = TabSchema(
    SyncEntityType.EXPENSE,
    listOf(
      "Expense ID", "Date", "Timestamp (EAT)", "Category", "Description",
      "Amount (KES)", "Payment Method", "Actor ID", "Actor Name",
      "Status", "Voided By", "Void Reason"
    )
  )

  val AUDIT_LOGS_TAB = TabSchema(
    SyncEntityType.AUDIT_LOG,
    listOf(
      "Audit ID", "Seq #", "Timestamp (EAT)", "Action", "Record Type", "Record ID",
      "Staff Name", "Role", "Summary", "Details", "Reason", "Device", "Integrity Hash"
    )
  )

  val ROOMS_TAB = TabSchema(
    ROOMS_TAB_NAME,
    listOf(
      "Room ID", "Room #", "Room Name", "Description", "Room Type",
      "Max Occupants", "Price/Night (KES)", "Status", "Active",
      "Created At (EAT)", "Updated At"
    )
  )

  val ROOM_BOOKINGS_TAB = TabSchema(
    ROOM_BOOKINGS_TAB_NAME,
    listOf(
      "Booking ID", "Room ID", "Room #", "Guest Name", "ID Number",
      "Check-In (EAT)", "Check-Out (EAT)", "Nights", "Occupants",
      "Price/Night (KES)", "Room Total (KES)", "Accrued Bar/Kitchen (KES)",
      "Grand Total (KES)", "Paid (KES)", "Payment Method", "Payment Ref",
      "Status", "Folio Sale ID", "Booked By ID", "Booked By", "Notes",
      "Created At (EAT)", "Checked Out At (EAT)", "Updated At"
    )
  )

  val TAB_PAYMENTS_TAB = TabSchema(
    TAB_PAYMENTS_TAB_NAME,
    listOf(
      "Payment ID", "Sale ID", "Receipt #", "Guest / Tab", "Amount (KES)",
      "Payment Method", "Payment Ref", "Note", "Timestamp (EAT)",
      "Actor ID", "Actor Name"
    )
  )

  val ALL_TABS: List<TabSchema> = listOf(
    BRANCH_SUMMARY_TAB,
    USERS_TAB,
    PRODUCTS_TAB,
    SALES_TAB,
    SALE_ITEMS_TAB,
    STOCK_MOVEMENTS_TAB,
    PRICE_HISTORY_TAB,
    EXPENSES_TAB,
    AUDIT_LOGS_TAB,
    ROOMS_TAB,
    ROOM_BOOKINGS_TAB,
    TAB_PAYMENTS_TAB
  )

  /**
   * Canonical Google Sheets tab name for a [SyncEntityType] constant.
   */
  fun tabNameForEntityType(entityType: String): String = when (entityType) {
    SyncEntityType.ROOM, ROOMS_TAB_NAME -> ROOMS_TAB_NAME
    SyncEntityType.ROOM_BOOKING, ROOM_BOOKINGS_TAB_NAME -> ROOM_BOOKINGS_TAB_NAME
    SyncEntityType.TAB_PAYMENT, TAB_PAYMENTS_TAB_NAME -> TAB_PAYMENTS_TAB_NAME
    else -> entityType
  }

  /**
   * Append-only immutable tables are deduplicated strictly against Column A and batch-appended
   * once per ID. All other tables (including Sales) are strictly upserted by Column A primary ID.
   */
  fun isAppendOnlyEntityType(entityType: String): Boolean = when (entityType) {
    SyncEntityType.SALE_ITEM,
    SyncEntityType.STOCK_MOVEMENT,
    SyncEntityType.PRICE_HISTORY,
    SyncEntityType.AUDIT_LOG,
    SyncEntityType.TAB_PAYMENT,
    TAB_PAYMENTS_TAB_NAME -> true
    else -> false
  }

  private fun formatAmount(value: Double): String = String.format(Locale.US, "%.2f", value)

  fun toRow(b: BranchConfigEntity): List<String> = listOf(
    b.branchId, b.businessName, b.businessType, b.branchName, b.branchCode,
    b.location, b.phone, b.tillOrPaybill, b.kraPin, b.currency,
    b.customReceiptNote, KesFormatter.formatIsoTimestamp(b.createdAt)
  )

  fun toRow(u: UserEntity): List<String> = listOf(
    u.id, u.fullName, u.role, u.pinHash,
    u.canReceiveStock.toString(), u.canAdjustPrices.toString(), u.canVoidSales.toString(),
    u.canApplyDiscounts.toString(), u.canManageMenu.toString(),
    u.canRecordExpenses.toString(), u.canToggleKitchenAvailability.toString(),
    u.isActive.toString(), u.createdAt.toString(), u.updatedAt.toString()
  )

  fun toRow(p: ProductEntity): List<String> = listOf(
    p.id, p.sku, p.name, p.category, p.station, p.unit,
    formatAmount(p.buyingPriceKes), formatAmount(p.sellingPriceKes),
    KesFormatter.formatQty(p.stockQty), KesFormatter.formatQty(p.lowStockThreshold),
    p.isAvailable.toString(), p.isActive.toString(), p.updatedAt.toString()
  )

  fun toRow(s: SaleEntity): List<String> = listOf(
    s.id, s.receiptNo, s.dateKey, KesFormatter.formatIsoTimestamp(s.createdAt),
    s.waiterId, s.waiterName, s.tableOrTab, s.orderNotes,
    s.kitchenStatus, s.kitchenUpdatedByName.orEmpty(),
    s.paymentMethod, s.paymentRef, s.splitPaymentDetails,
    s.customerName, s.customerPhone,
    formatAmount(s.subtotalKes), formatAmount(s.discountKes), formatAmount(s.totalKes),
    formatAmount(s.amountPaidKes), formatAmount(s.balanceDueKes),
    s.overrideApprovedBy.orEmpty(),
    s.status,
    s.voidedAt?.let { KesFormatter.formatIsoTimestamp(it) }.orEmpty(),
    s.voidedByName.orEmpty(),
    s.voidReason.orEmpty(),
    s.orderType,
    s.roomNumber.orEmpty(),
    s.bookingId.orEmpty(),
    s.heldAt?.let { KesFormatter.formatIsoTimestamp(it) }.orEmpty(),
    s.holdExpiresAt?.let { KesFormatter.formatIsoTimestamp(it) }.orEmpty(),
    s.expiredAt?.let { KesFormatter.formatIsoTimestamp(it) }.orEmpty(),
    s.holdApproverName.orEmpty(),
    s.settledAt?.let { KesFormatter.formatIsoTimestamp(it) }.orEmpty(),
    s.settledByManagerName.orEmpty(),
    s.idempotencyKey.orEmpty()
  )

  fun toRow(i: SaleItemEntity): List<String> = listOf(
    i.id, i.saleId, i.productId, i.productName, i.station, i.unit,
    KesFormatter.formatQty(i.quantity),
    formatAmount(i.unitPriceKes),
    formatAmount(i.buyingPriceSnapshotKes),
    formatAmount(i.lineTotalKes)
  )

  fun toRow(m: StockMovementEntity): List<String> = listOf(
    m.id, KesFormatter.formatIsoTimestamp(m.createdAt), m.productId, m.productName,
    m.type, KesFormatter.formatQty(m.qtyDelta),
    KesFormatter.formatQty(m.stockBefore), KesFormatter.formatQty(m.stockAfter),
    formatAmount(m.unitCostKes), m.note, m.actorId, m.actorName
  )

  fun toRow(p: PriceHistoryEntity): List<String> = listOf(
    p.id, KesFormatter.formatIsoTimestamp(p.createdAt), p.productId, p.productName,
    formatAmount(p.oldBuyingKes), formatAmount(p.newBuyingKes),
    formatAmount(p.oldSellingKes), formatAmount(p.newSellingKes),
    p.reason, p.actorId, p.actorName
  )

  fun toRow(e: ExpenseEntity): List<String> = listOf(
    e.id, e.dateKey, KesFormatter.formatIsoTimestamp(e.createdAt), e.category,
    e.description, formatAmount(e.amountKes), e.paymentMethod,
    e.actorId, e.actorName, e.status, e.voidedByName.orEmpty(), e.voidReason.orEmpty()
  )

  fun toRow(a: AuditTrailEntity): List<String> = listOf(
    a.id, a.seqNo.toString(), KesFormatter.formatIsoTimestamp(a.createdAt),
    a.actionType, a.entityType, a.entityId,
    a.actorName, a.actorRole, a.summary, a.details, a.reason,
    a.deviceId, a.entryHash
  )

  fun toRow(r: RoomEntity): List<String> = listOf(
    r.roomId, r.roomNumber, r.roomName, r.briefDescription, r.roomType,
    r.maxOccupants.toString(), formatAmount(r.pricePerNightKes),
    r.status, r.isActive.toString(),
    KesFormatter.formatIsoTimestamp(r.createdAt), r.updatedAt.toString()
  )

  fun toRow(b: RoomBookingEntity): List<String> = listOf(
    b.bookingId, b.roomId, b.roomNumber, b.guestName, b.idNumber,
    KesFormatter.formatIsoTimestamp(b.checkInMillis),
    KesFormatter.formatIsoTimestamp(b.checkOutMillis),
    b.nights.toString(), b.occupants.toString(),
    formatAmount(b.pricePerNightKes), formatAmount(b.roomTotalKes),
    formatAmount(b.accruedBarKitchenKes), formatAmount(b.grandTotalKes),
    formatAmount(b.amountPaidKes), b.paymentMethod, b.paymentRef,
    b.status, b.folioSaleId.orEmpty(), b.bookedByUserId, b.bookedByName, b.notes,
    KesFormatter.formatIsoTimestamp(b.createdAt),
    b.checkedOutAt?.let { KesFormatter.formatIsoTimestamp(it) }.orEmpty(),
    b.updatedAt.toString()
  )

  fun toRow(p: CreditPaymentEntity): List<String> = listOf(
    p.id, p.saleId, p.receiptNo, p.customerName, formatAmount(p.amountKes),
    p.paymentMethod, p.paymentRef, p.note,
    KesFormatter.formatIsoTimestamp(p.createdAt), p.actorId, p.actorName
  )

  fun productFromRow(row: List<String>): ProductEntity? {
    if (row.size < 13 || row[0].isBlank()) return null
    return ProductEntity(
      id = row[0],
      sku = row[1],
      name = row[2],
      category = row[3],
      station = row[4].ifBlank { ProductStation.BAR },
      unit = row[5],
      buyingPriceKes = row[6].toDoubleOrNull() ?: 0.0,
      sellingPriceKes = row[7].toDoubleOrNull() ?: 0.0,
      stockQty = row[8].toDoubleOrNull() ?: 0.0,
      lowStockThreshold = row[9].toDoubleOrNull() ?: 0.0,
      isAvailable = row[10].equals("true", ignoreCase = true),
      isActive = row[11].equals("true", ignoreCase = true),
      updatedAt = row[12].toLongOrNull() ?: System.currentTimeMillis()
    )
  }

  fun userFromRow(row: List<String>): UserEntity? {
    if (row.size < 14 || row[0].isBlank()) return null
    return UserEntity(
      id = row[0],
      fullName = row[1],
      role = row[2],
      pinHash = row[3],
      canReceiveStock = row[4].equals("true", ignoreCase = true),
      canAdjustPrices = row[5].equals("true", ignoreCase = true),
      canVoidSales = row[6].equals("true", ignoreCase = true),
      canApplyDiscounts = row[7].equals("true", ignoreCase = true),
      canManageMenu = row[8].equals("true", ignoreCase = true),
      canRecordExpenses = row[9].equals("true", ignoreCase = true),
      canToggleKitchenAvailability = row[10].equals("true", ignoreCase = true),
      isActive = row[11].equals("true", ignoreCase = true),
      createdAt = row[12].toLongOrNull() ?: System.currentTimeMillis(),
      updatedAt = row[13].toLongOrNull() ?: System.currentTimeMillis()
    )
  }

  fun roomFromRow(row: List<String>): RoomEntity? {
    if (row.size < 11 || row[0].isBlank()) return null
    val now = System.currentTimeMillis()
    val updatedAt = row[10].toLongOrNull() ?: now
    return RoomEntity(
      roomId = row[0],
      roomNumber = row[1],
      roomName = row[2],
      briefDescription = row[3],
      roomType = row[4],
      maxOccupants = row[5].toIntOrNull()?.coerceAtLeast(1) ?: 1,
      pricePerNightKes = row[6].toDoubleOrNull() ?: 0.0,
      status = row[7].ifBlank { RoomStatus.AVAILABLE },
      isActive = row[8].equals("true", ignoreCase = true),
      createdAt = updatedAt,
      updatedAt = updatedAt
    )
  }
}
