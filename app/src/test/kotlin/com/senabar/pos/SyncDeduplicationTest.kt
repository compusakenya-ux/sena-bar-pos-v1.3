package com.senabar.pos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.senabar.pos.data.local.SenaBarDatabase
import com.senabar.pos.data.local.entity.BookingStatus
import com.senabar.pos.data.local.entity.BranchConfigEntity
import com.senabar.pos.data.local.entity.CreditPaymentEntity
import com.senabar.pos.data.local.entity.KitchenStatus
import com.senabar.pos.data.local.entity.OrderType
import com.senabar.pos.data.local.entity.PaymentMethod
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
import com.senabar.pos.data.local.entity.SyncStatus
import com.senabar.pos.data.sync.SheetsRowMapper
import com.senabar.pos.data.sync.SheetsTransport
import com.senabar.pos.data.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncDeduplicationTest {

  private lateinit var db: SenaBarDatabase
  private lateinit var transport: FakeSheetsTransport

  /**
   * Thread-safe in-memory Google Sheets simulator supporting fault injection:
   * - artificial network latency to expose concurrent race conditions
   * - failAfterAppendOnTab: commits rows remotely, then throws IOException before returning
   *   (simulates crash/timeout right before local `markSynced`)
   * - failColumnAReadWith: simulates HTTP 429 / 500 on Column A lookup
   */
  private class FakeSheetsTransport : SheetsTransport {
    // tabName -> list of data rows (row 1 is header, so data row index 0 == sheet row 2)
    val tabs = ConcurrentHashMap<String, MutableList<List<String>>>()
    val appendCallCount = AtomicInteger(0)
    val updateCallCount = AtomicInteger(0)
    val columnAReadCallCount = AtomicInteger(0)

    @Volatile var simulatedLatencyMs: Long = 0L
    @Volatile var failAfterAppendOnTab: String? = null
    @Volatile var failColumnAReadException: IOException? = null
    @Volatile var ensureTabsCalls = 0

    @Synchronized
    fun rowsFor(tabName: String): List<List<String>> = tabs[tabName]?.toList().orEmpty()

    override suspend fun ensureTabsExist(
      accessToken: String,
      spreadsheetId: String,
      tabs: List<SheetsRowMapper.TabSchema>
    ) {
      ensureTabsCalls++
      tabs.forEach { schema ->
        this.tabs.computeIfAbsent(schema.tabName) { mutableListOf() }
      }
    }

    override suspend fun readColumnAIdsStrict(
      accessToken: String,
      spreadsheetId: String,
      tabName: String
    ): Map<String, Int> {
      columnAReadCallCount.incrementAndGet()
      if (simulatedLatencyMs > 0L) delay(simulatedLatencyMs)
      failColumnAReadException?.let { throw it }

      synchronized(this) {
        val list = tabs.computeIfAbsent(tabName) { mutableListOf() }
        val result = LinkedHashMap<String, Int>()
        list.forEachIndexed { idx, row ->
          val id = row.firstOrNull().orEmpty()
          if (id.isNotBlank()) {
            result.putIfAbsent(id, idx + 2) // 1-based sheet row; row 1 is header
          }
        }
        return result
      }
    }

    override suspend fun appendRowsBatch(
      accessToken: String,
      spreadsheetId: String,
      tabName: String,
      rows: List<List<String>>
    ) {
      appendCallCount.incrementAndGet()
      if (simulatedLatencyMs > 0L) delay(simulatedLatencyMs)
      synchronized(this) {
        val list = tabs.computeIfAbsent(tabName) { mutableListOf() }
        list.addAll(rows)
      }
      if (failAfterAppendOnTab == tabName) {
        failAfterAppendOnTab = null
        throw IOException("Simulated timeout AFTER Google Sheets committed $tabName append")
      }
    }

    override suspend fun batchUpdateRows(
      accessToken: String,
      spreadsheetId: String,
      tabName: String,
      rowUpdates: List<Pair<Int, List<String>>>
    ) {
      updateCallCount.incrementAndGet()
      if (simulatedLatencyMs > 0L) delay(simulatedLatencyMs)
      synchronized(this) {
        val list = tabs.computeIfAbsent(tabName) { mutableListOf() }
        for ((sheetRowNum, row) in rowUpdates) {
          val dataIndex = sheetRowNum - 2
          require(dataIndex in list.indices) {
            "Invalid sheetRowNum $sheetRowNum for $tabName (size=${list.size})"
          }
          list[dataIndex] = row
        }
      }
    }

    override suspend fun readTabRows(
      accessToken: String,
      spreadsheetId: String,
      tabName: String
    ): List<List<String>> = rowsFor(tabName)
  }

  @Before
  fun setUp() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, SenaBarDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    transport = FakeSheetsTransport()
  }

  @After
  fun tearDown() {
    db.close()
  }

  private suspend fun seedBranch(spreadsheetId: String = "sheet-test-001") {
    db.branchConfigDao().upsert(
      BranchConfigEntity(
        branchId = "branch-1",
        businessName = "Sena Bar & Lodge",
        businessType = "Bar, Grill & Rooms",
        branchName = "Westlands",
        branchCode = "WST",
        location = "Nairobi",
        phone = "0712345678",
        tillOrPaybill = "554433",
        googleSpreadsheetId = spreadsheetId,
        googleSpreadsheetName = "Sena Westlands v2.0",
        createdAt = 1_750_000_000_000L
      )
    )
  }

  private fun buildSale(
    id: String,
    receiptNo: String,
    status: String = SaleStatus.COMPLETED,
    orderType: String = OrderType.COUNTER,
    totalKes: Double = 700.0,
    amountPaidKes: Double = 700.0,
    balanceDueKes: Double = 0.0,
    paymentMethod: String = PaymentMethod.MPESA,
    roomId: String? = null,
    roomNumber: String? = null,
    bookingId: String? = null,
    heldAt: Long? = null,
    holdExpiresAt: Long? = null,
    expiredAt: Long? = null,
    holdApproverName: String? = null,
    settledAt: Long? = null,
    settledByManagerName: String? = null,
    idempotencyKey: String? = "idem-$id"
  ) = SaleEntity(
    id = id,
    receiptNo = receiptNo,
    dateKey = "2026-12-26",
    createdAt = 1_750_000_000_000L,
    waiterId = "waiter-1",
    waiterName = "Faith Muthoni",
    tableOrTab = roomNumber?.let { "Room $it" } ?: "Table 4",
    paymentMethod = paymentMethod,
    subtotalKes = totalKes,
    totalKes = totalKes,
    amountPaidKes = amountPaidKes,
    balanceDueKes = balanceDueKes,
    status = status,
    idempotencyKey = idempotencyKey,
    orderType = orderType,
    roomId = roomId,
    roomNumber = roomNumber,
    bookingId = bookingId,
    heldAt = heldAt,
    holdExpiresAt = holdExpiresAt,
    expiredAt = expiredAt,
    holdApproverName = holdApproverName,
    settledAt = settledAt,
    settledByManagerName = settledByManagerName,
    updatedAt = 1_750_000_000_000L
  )

  private fun buildSaleItem(
    id: String,
    saleId: String,
    productName: String,
    qty: Double = 1.0,
    unitPriceKes: Double = 350.0,
    station: String = ProductStation.BAR
  ) = SaleItemEntity(
    id = id,
    saleId = saleId,
    productId = "prod-$productName",
    productName = productName,
    station = station,
    unit = "500ml",
    quantity = qty,
    unitPriceKes = unitPriceKes,
    buyingPriceSnapshotKes = 200.0,
    lineTotalKes = qty * unitPriceKes
  )

  @Test
  fun concurrentSyncPendingCallsNeverDuplicateSalesOrSaleItems() = runBlocking {
    seedBranch()
    transport.simulatedLatencyMs = 25L

    val sale1 = buildSale("sale-race-1", "WST-001", totalKes = 700.0)
    val item1 = buildSaleItem("item-race-1", sale1.id, "Tusker Lager", qty = 2.0, unitPriceKes = 350.0)
    val mov1 = StockMovementEntity(
      id = "mov-race-1",
      createdAt = 1_750_000_000_000L,
      productId = item1.productId,
      productName = item1.productName,
      type = StockMovementType.SALE_OUT,
      qtyDelta = -2.0,
      stockBefore = 20.0,
      stockAfter = 18.0,
      unitCostKes = 200.0,
      note = "Order WST-001",
      actorId = "waiter-1",
      actorName = "Faith Muthoni"
    )
    db.saleDao().insertSale(sale1)
    db.saleDao().insertSaleItems(listOf(item1))
    db.stockMovementDao().insert(mov1)

    // Enqueue with legacy APPEND operations to verify even legacy rows cannot duplicate
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = sale1.id, operation = "APPEND", createdAt = 1L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = item1.id, operation = "APPEND", createdAt = 2L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.STOCK_MOVEMENT, entityId = mov1.id, operation = "APPEND", createdAt = 3L))

    // Race 5 concurrent sync runners across MULTIPLE SyncEngine instances (simulating periodic + immediate + manual)
    val outcomes = (1..5).map { idx ->
      async(Dispatchers.Default) {
        val engine = SyncEngine(db, transport)
        engine.syncPending("token-$idx")
      }
    }.awaitAll()

    assertTrue("All 5 racing sync calls must finish cleanly", outcomes.all { it.success })
    assertEquals("Sales tab must contain sale-race-1 EXACTLY once", listOf("sale-race-1"), transport.rowsFor(SyncEntityType.SALE).map { it[0] })
    assertEquals("SaleItems tab must contain item-race-1 EXACTLY once", listOf("item-race-1"), transport.rowsFor(SyncEntityType.SALE_ITEM).map { it[0] })
    assertEquals("StockMovements tab must contain mov-race-1 EXACTLY once", listOf("mov-race-1"), transport.rowsFor(SyncEntityType.STOCK_MOVEMENT).map { it[0] })
    assertTrue("Sync queue must be completely drained", db.syncQueueDao().getPendingItems().isEmpty())
  }

  @Test
  fun crashAfterRemoteAppendBeforeLocalMarkSyncedRetriesWithZeroDuplicates() = runTest {
    seedBranch()

    val sale = buildSale("sale-crash-1", "WST-002", totalKes = 1050.0)
    val item1 = buildSaleItem("item-crash-1", sale.id, "Tusker Lager", qty = 2.0, unitPriceKes = 350.0)
    val item2 = buildSaleItem("item-crash-2", sale.id, "White Cap", qty = 1.0, unitPriceKes = 350.0)
    db.saleDao().insertSale(sale)
    db.saleDao().insertSaleItems(listOf(item1, item2))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = sale.id, operation = "APPEND", createdAt = 1L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = item1.id, operation = "APPEND", createdAt = 2L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = item2.id, operation = "APPEND", createdAt = 3L))

    // Inject crash AFTER remote SaleItems append succeeded on Google's server, BEFORE markSynced!
    transport.failAfterAppendOnTab = SyncEntityType.SALE_ITEM

    val engine = SyncEngine(db, transport)
    val firstAttempt = engine.syncPending("token-1")
    assertFalse("First attempt should fail due to simulated post-append crash", firstAttempt.success)

    // Remote already has both SaleItems committed, while local queue still thinks they FAILED
    assertEquals(2, transport.rowsFor(SyncEntityType.SALE_ITEM).size)
    val stillPending = db.syncQueueDao().getPendingItems()
    assertEquals(2, stillPending.size)
    assertTrue(stillPending.all { it.status == SyncStatus.FAILED })

    // Retry sync: remote Column-A deduplication MUST recognize both IDs and append ZERO duplicates!
    val retryAttempt = engine.syncPending("token-2")
    assertTrue("Retry must succeed cleanly", retryAttempt.success)
    assertEquals("Both already-present items must be deduplicated", 2, retryAttempt.deduplicatedCount)
    assertEquals("Sales must still have exactly 1 row", listOf("sale-crash-1"), transport.rowsFor(SyncEntityType.SALE).map { it[0] })
    assertEquals(
      "SaleItems must have ZERO duplicates after retry",
      listOf("item-crash-1", "item-crash-2"),
      transport.rowsFor(SyncEntityType.SALE_ITEM).map { it[0] }
    )
    assertTrue(db.syncQueueDao().getPendingItems().isEmpty())
  }

  @Test
  fun http429OnColumnAReadFailsCleanlyWithoutFallingThroughToBlindAppend() = runTest {
    seedBranch()

    val sale = buildSale("sale-429-1", "WST-003", totalKes = 500.0)
    val item = buildSaleItem("item-429-1", sale.id, "Guinness", qty = 1.0, unitPriceKes = 500.0)
    db.saleDao().insertSale(sale)
    db.saleDao().insertSaleItems(listOf(item))

    // Pre-populate remote sheet with existing sale (simulating an UPSERT after prior sync)
    transport.tabs[SyncEntityType.SALE] = mutableListOf(SheetsRowMapper.toRow(sale))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = sale.id, operation = "UPSERT", createdAt = 1L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = item.id, operation = "APPEND", createdAt = 2L))

    // Inject HTTP 429 rate-limit failure on Column-A lookup
    transport.failColumnAReadException = IOException("Sheets readColumnA failed (429): Rate Limit Exceeded")

    val engine = SyncEngine(db, transport)
    val failedOutcome = engine.syncPending("token-429")
    assertFalse("Sync MUST fail when Column A returns HTTP 429", failedOutcome.success)
    assertEquals("ZERO append calls may occur when Column A fails", 0, transport.appendCallCount.get())
    assertEquals("ZERO update calls may occur when Column A fails", 0, transport.updateCallCount.get())
    assertEquals("Remote Sales must NOT receive a duplicate row", 1, transport.rowsFor(SyncEntityType.SALE).size)

    // Clear 429 and retry: existing sale updates in-place, missing item appends once
    transport.failColumnAReadException = null
    val recovered = engine.syncPending("token-ok")
    assertTrue("Recovered sync must succeed", recovered.success)
    assertEquals("Sales must still have exactly 1 row (updated in place)", 1, transport.rowsFor(SyncEntityType.SALE).size)
    assertEquals("SaleItems must have exactly 1 row", 1, transport.rowsFor(SyncEntityType.SALE_ITEM).size)
  }

  @Test
  fun duplicateSyncQueueEntriesAreCoalescedIntoSingleRemoteWrite() = runTest {
    seedBranch()

    val sale = buildSale("sale-dupq-1", "WST-004", totalKes = 1200.0)
    val item = buildSaleItem("item-dupq-1", sale.id, "Mbuzi Choma", qty = 1.0, unitPriceKes = 1200.0, station = ProductStation.KITCHEN)
    db.saleDao().insertSale(sale)
    db.saleDao().insertSaleItems(listOf(item))

    // Enqueue 4 duplicate queue entries for the SAME saleId and 3 for the SAME saleItemId
    repeat(4) { i ->
      db.syncQueueDao().enqueue(
        SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = sale.id, operation = if (i == 0) "APPEND" else "UPSERT", createdAt = i.toLong())
      )
    }
    repeat(3) { i ->
      db.syncQueueDao().enqueue(
        SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = item.id, operation = "APPEND", createdAt = 10L + i)
      )
    }

    val engine = SyncEngine(db, transport)
    val outcome = engine.syncPending("token-coalesce")

    assertTrue(outcome.success)
    assertEquals("3 redundant Sale + 2 redundant SaleItem queue rows must be coalesced", 5, outcome.deduplicatedCount)
    assertEquals("Only 2 net entity pushes (1 Sale + 1 SaleItem)", 2, outcome.pushedCount)
    assertEquals(listOf("sale-dupq-1"), transport.rowsFor(SyncEntityType.SALE).map { it[0] })
    assertEquals(listOf("item-dupq-1"), transport.rowsFor(SyncEntityType.SALE_ITEM).map { it[0] })
    assertTrue(db.syncQueueDao().getPendingItems().isEmpty())
  }

  @Test
  fun holdBillLifecycleHeldAddItemsUnpaidSettledNeverDuplicatesSalesOrItems() = runTest {
    seedBranch()
    val engine = SyncEngine(db, transport)
    val t0 = 1_750_000_000_000L
    val t3h = t0 + 3L * 60L * 60L * 1000L

    // Stage 1: Bill placed on HOLD with Round 1 items (2 items)
    val heldSale = buildSale(
      id = "sale-hold-1",
      receiptNo = "WST-HOLD-001",
      status = SaleStatus.HELD,
      orderType = OrderType.HOLD_BILL,
      totalKes = 700.0,
      amountPaidKes = 0.0,
      balanceDueKes = 700.0,
      paymentMethod = "HOLD",
      heldAt = t0,
      holdExpiresAt = t3h,
      holdApproverName = "Brian Otieno (Supervisor)"
    )
    val r1ItemA = buildSaleItem("hold-item-1", heldSale.id, "Tusker Lager", qty = 1.0, unitPriceKes = 350.0)
    val r1ItemB = buildSaleItem("hold-item-2", heldSale.id, "White Cap", qty = 1.0, unitPriceKes = 350.0)
    db.saleDao().insertSale(heldSale)
    db.saleDao().insertSaleItems(listOf(r1ItemA, r1ItemB))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = heldSale.id, operation = "UPSERT", createdAt = t0))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = r1ItemA.id, operation = "APPEND", createdAt = t0 + 1))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = r1ItemB.id, operation = "APPEND", createdAt = t0 + 2))

    assertTrue(engine.syncPending("tok-1").success)
    assertEquals(1, transport.rowsFor(SyncEntityType.SALE).size)
    assertEquals(SaleStatus.HELD, transport.rowsFor(SyncEntityType.SALE)[0][21])
    assertEquals(2, transport.rowsFor(SyncEntityType.SALE_ITEM).size)

    // Stage 2: Round 2 item added to SAME held bill (even if an accidental re-enqueue of r1ItemA happens, dedup protects it!)
    val r2ItemC = buildSaleItem("hold-item-3", heldSale.id, "Mbuzi Choma", qty = 1.0, unitPriceKes = 1200.0, station = ProductStation.KITCHEN)
    val updatedHeld = heldSale.copy(subtotalKes = 1900.0, totalKes = 1900.0, balanceDueKes = 1900.0, kitchenStatus = KitchenStatus.PENDING, updatedAt = t0 + 60_000L)
    db.saleDao().updateSale(updatedHeld)
    db.saleDao().insertSaleItems(listOf(r2ItemC))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = heldSale.id, operation = "UPSERT", createdAt = t0 + 60_000L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = r2ItemC.id, operation = "APPEND", createdAt = t0 + 60_001L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = r1ItemA.id, operation = "APPEND", createdAt = t0 + 60_002L)) // stray duplicate enqueue

    assertTrue(engine.syncPending("tok-2").success)
    assertEquals("Sales must still have ONLY 1 row (upserted in place)", 1, transport.rowsFor(SyncEntityType.SALE).size)
    assertEquals("1900.00", transport.rowsFor(SyncEntityType.SALE)[0][17]) // Total (KES)
    assertEquals(
      "SaleItems must have exactly 3 unique items (stray r1ItemA skipped)",
      listOf("hold-item-1", "hold-item-2", "hold-item-3"),
      transport.rowsFor(SyncEntityType.SALE_ITEM).map { it[0] }
    )

    // Stage 3: 3-hour expiry -> UNPAID
    val unpaidSale = updatedHeld.copy(status = SaleStatus.UNPAID, expiredAt = t3h, updatedAt = t3h)
    db.saleDao().updateSale(unpaidSale)
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = heldSale.id, operation = "UPSERT", createdAt = t3h))

    assertTrue(engine.syncPending("tok-3").success)
    assertEquals(1, transport.rowsFor(SyncEntityType.SALE).size)
    assertEquals(SaleStatus.UNPAID, transport.rowsFor(SyncEntityType.SALE)[0][21])

    // Stage 4: Manager settles UNPAID bill -> COMPLETED + TabPayment recorded
    val settledSale = unpaidSale.copy(
      status = SaleStatus.COMPLETED,
      paymentMethod = PaymentMethod.MPESA,
      paymentRef = "SJL999888",
      amountPaidKes = 1900.0,
      balanceDueKes = 0.0,
      settledAt = t3h + 600_000L,
      settledByManagerName = "Grace Wanjiku",
      updatedAt = t3h + 600_000L
    )
    val tabPayment = CreditPaymentEntity(
      id = "pay-hold-1",
      saleId = heldSale.id,
      receiptNo = heldSale.receiptNo,
      customerName = "Table 4",
      amountKes = 1900.0,
      paymentMethod = PaymentMethod.MPESA,
      paymentRef = "SJL999888",
      note = "Manager settled overdue UNPAID bill",
      createdAt = t3h + 600_000L,
      actorId = "mgr-1",
      actorName = "Grace Wanjiku"
    )
    db.saleDao().updateSale(settledSale)
    db.creditPaymentDao().insert(tabPayment)
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = heldSale.id, operation = "UPSERT", createdAt = t3h + 600_000L))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.TAB_PAYMENT, entityId = tabPayment.id, operation = "APPEND", createdAt = t3h + 600_001L))

    assertTrue(engine.syncPending("tok-4").success)
    val finalSales = transport.rowsFor(SyncEntityType.SALE)
    assertEquals("Entire HOLD->UNPAID->COMPLETED lifecycle must produce EXACTLY 1 Sales row", 1, finalSales.size)
    assertEquals(SaleStatus.COMPLETED, finalSales[0][21])
    assertEquals("1900.00", finalSales[0][18]) // Paid (KES)
    assertEquals("0.00", finalSales[0][19]) // Balance Due (KES)
    assertEquals("Grace Wanjiku", finalSales[0][33]) // Settled By Manager
    assertEquals("SaleItems must still have EXACTLY 3 unique rows", 3, transport.rowsFor(SyncEntityType.SALE_ITEM).size)
    assertEquals("TabPayments must have EXACTLY 1 row", listOf("pay-hold-1"), transport.rowsFor(SheetsRowMapper.TAB_PAYMENTS_TAB_NAME).map { it[0] })
  }

  @Test
  fun roomsBookingsAndTabPaymentsSyncAndUpdateWithoutDuplicates() = runTest {
    seedBranch()
    val engine = SyncEngine(db, transport)
    val t0 = 1_750_000_000_000L

    val room = RoomEntity(
      roomId = "room-101",
      roomNumber = "101",
      roomName = "Acacia Standard",
      briefDescription = "Queen bed, hot shower, Wi-Fi",
      roomType = "Standard Double",
      maxOccupants = 2,
      pricePerNightKes = 4500.0,
      status = RoomStatus.OCCUPIED,
      isActive = true,
      createdAt = t0,
      updatedAt = t0
    )
    val folioSale = buildSale(
      id = "sale-room-101",
      receiptNo = "WST-RM101-001",
      status = SaleStatus.ROOM_OPEN,
      orderType = OrderType.ROOM_TAB,
      totalKes = 1550.0,
      amountPaidKes = 0.0,
      balanceDueKes = 1550.0,
      paymentMethod = "ROOM_TAB",
      roomId = room.roomId,
      roomNumber = room.roomNumber,
      bookingId = "booking-101"
    )
    val booking = RoomBookingEntity(
      bookingId = "booking-101",
      roomId = room.roomId,
      roomNumber = room.roomNumber,
      guestName = "John Kamau",
      idNumber = "28445566",
      checkInMillis = t0,
      checkOutMillis = t0 + 2L * 86_400_000L,
      nights = 2,
      occupants = 2,
      pricePerNightKes = 4500.0,
      roomTotalKes = 9000.0,
      accruedBarKitchenKes = 1550.0,
      grandTotalKes = 10550.0,
      status = BookingStatus.ACTIVE,
      folioSaleId = folioSale.id,
      bookedByUserId = "waiter-1",
      bookedByName = "Faith Muthoni",
      createdAt = t0,
      updatedAt = t0
    )
    val roomItem = buildSaleItem("room-item-1", folioSale.id, "Whole Tilapia Fry", qty = 1.0, unitPriceKes = 1550.0, station = ProductStation.KITCHEN)

    db.roomDao().upsert(room)
    db.roomBookingDao().insert(booking)
    db.saleDao().insertSale(folioSale)
    db.saleDao().insertSaleItems(listOf(roomItem))

    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.ROOM, entityId = room.roomId, operation = "UPSERT", createdAt = t0))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.ROOM_BOOKING, entityId = booking.bookingId, operation = "UPSERT", createdAt = t0 + 1))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = folioSale.id, operation = "UPSERT", createdAt = t0 + 2))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE_ITEM, entityId = roomItem.id, operation = "APPEND", createdAt = t0 + 3))

    assertTrue(engine.syncPending("tok-room-1").success)
    assertEquals(listOf("room-101"), transport.rowsFor(SheetsRowMapper.ROOMS_TAB_NAME).map { it[0] })
    assertEquals(listOf("booking-101"), transport.rowsFor(SheetsRowMapper.ROOM_BOOKINGS_TAB_NAME).map { it[0] })
    assertEquals(listOf("sale-room-101"), transport.rowsFor(SyncEntityType.SALE).map { it[0] })
    assertEquals(listOf("room-item-1"), transport.rowsFor(SyncEntityType.SALE_ITEM).map { it[0] })

    // Checkout & Settle: room -> AVAILABLE, booking -> CHECKED_OUT, folioSale -> COMPLETED, TabPayment added
    val tOut = t0 + 2L * 86_400_000L
    db.roomDao().updateStatus(room.roomId, RoomStatus.AVAILABLE, tOut)
    db.roomBookingDao().update(
      booking.copy(
        status = BookingStatus.CHECKED_OUT,
        amountPaidKes = 10550.0,
        paymentMethod = PaymentMethod.CARD,
        paymentRef = "PDQ-7788",
        checkedOutAt = tOut,
        updatedAt = tOut
      )
    )
    db.saleDao().updateSale(
      folioSale.copy(
        status = SaleStatus.COMPLETED,
        paymentMethod = PaymentMethod.CARD,
        paymentRef = "PDQ-7788",
        amountPaidKes = 1550.0,
        balanceDueKes = 0.0,
        settledAt = tOut,
        updatedAt = tOut
      )
    )
    val payment = CreditPaymentEntity(
      id = "pay-room-101",
      saleId = folioSale.id,
      receiptNo = folioSale.receiptNo,
      customerName = "John Kamau",
      amountKes = 1550.0,
      paymentMethod = PaymentMethod.CARD,
      paymentRef = "PDQ-7788",
      note = "Room 101 checkout settlement",
      createdAt = tOut,
      actorId = "waiter-1",
      actorName = "Faith Muthoni"
    )
    db.creditPaymentDao().insert(payment)

    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.ROOM, entityId = room.roomId, operation = "UPSERT", createdAt = tOut))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.ROOM_BOOKING, entityId = booking.bookingId, operation = "UPSERT", createdAt = tOut + 1))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = folioSale.id, operation = "UPSERT", createdAt = tOut + 2))
    db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.TAB_PAYMENT, entityId = payment.id, operation = "APPEND", createdAt = tOut + 3))

    assertTrue(engine.syncPending("tok-room-2").success)
    assertEquals("Rooms tab must have 1 row updated to AVAILABLE", 1, transport.rowsFor(SheetsRowMapper.ROOMS_TAB_NAME).size)
    assertEquals(RoomStatus.AVAILABLE, transport.rowsFor(SheetsRowMapper.ROOMS_TAB_NAME)[0][7])
    assertEquals("RoomBookings tab must have 1 row updated to CHECKED_OUT", 1, transport.rowsFor(SheetsRowMapper.ROOM_BOOKINGS_TAB_NAME).size)
    assertEquals(BookingStatus.CHECKED_OUT, transport.rowsFor(SheetsRowMapper.ROOM_BOOKINGS_TAB_NAME)[0][16])
    assertEquals("Sales tab must have 1 row updated to COMPLETED", 1, transport.rowsFor(SyncEntityType.SALE).size)
    assertEquals(SaleStatus.COMPLETED, transport.rowsFor(SyncEntityType.SALE)[0][21])
    assertEquals("SaleItems must still have 1 unique item", 1, transport.rowsFor(SyncEntityType.SALE_ITEM).size)
    assertEquals("TabPayments must have 1 unique settlement", listOf("pay-room-101"), transport.rowsFor(SheetsRowMapper.TAB_PAYMENTS_TAB_NAME).map { it[0] })
  }

  @Test
  fun syncUpdatesBranchStatusWithoutClobberingAndFormatsNumbersWithLocaleUs() = runTest {
    seedBranch()
    val originalLocale = Locale.getDefault()
    try {
      Locale.setDefault(Locale.FRANCE) // Comma decimal locale
      val sale = buildSale("sale-loc-1", "WST-005", totalKes = 1234.50, amountPaidKes = 1234.50)
      val row = SheetsRowMapper.toRow(sale)
      assertEquals("1234.50", row[17])
      assertEquals("1234.50", row[18])

      db.saleDao().insertSale(sale)
      db.syncQueueDao().enqueue(SyncQueueEntity(entityType = SyncEntityType.SALE, entityId = sale.id, operation = "UPSERT", createdAt = 1L))

      val engine = SyncEngine(db, transport)
      assertTrue(engine.syncPending("tok-loc").success)
      val updatedBranch = db.branchConfigDao().getBranch()!!
      assertTrue(updatedBranch.lastSyncedAt > 0L)
      assertTrue(updatedBranch.lastSyncMessage.contains("Synced 1 records"))
      assertEquals("Westlands", updatedBranch.branchName)
      assertEquals("554433", updatedBranch.tillOrPaybill)
    } finally {
      Locale.setDefault(originalLocale)
    }
  }
}
