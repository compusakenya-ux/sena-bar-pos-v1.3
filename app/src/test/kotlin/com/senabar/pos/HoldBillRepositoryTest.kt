package com.senabar.pos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.senabar.pos.core.security.AuthenticatedUser
import com.senabar.pos.core.security.UserRole
import com.senabar.pos.data.local.AuditHashChain
import com.senabar.pos.data.local.SenaBarDatabase
import com.senabar.pos.data.local.entity.AuditActionType
import com.senabar.pos.data.local.entity.KitchenStatus
import com.senabar.pos.data.local.entity.OrderType
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.data.local.entity.ProductEntity
import com.senabar.pos.data.local.entity.SaleStatus
import com.senabar.pos.data.local.entity.SyncEntityType
import com.senabar.pos.domain.repository.CartLineInput
import com.senabar.pos.domain.repository.DefaultStaffSetup
import com.senabar.pos.domain.repository.HoldBillRepository
import com.senabar.pos.domain.repository.PosRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HoldBillRepositoryTest {
  private lateinit var db: SenaBarDatabase
  private lateinit var posRepo: PosRepository
  private lateinit var holdRepo: HoldBillRepository

  private lateinit var manager: AuthenticatedUser
  private lateinit var supervisor: AuthenticatedUser
  private lateinit var waiter: AuthenticatedUser

  private lateinit var tusker: ProductEntity
  private lateinit var whiteCap: ProductEntity
  private lateinit var mbuzi: ProductEntity

  private val managerPin = "2580"
  private val supervisorPin = "3690"
  private val waiterPin = "4826"
  private val chefPin = "7410"

  private val baseTime = 1_760_000_000_000L

  @Before
  fun setUp() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, SenaBarDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    posRepo = PosRepository(db, deviceId = "TERM-A1")
    holdRepo = HoldBillRepository(db, deviceId = "TERM-A1")

    manager = posRepo.setupBranchAndInitialManager(
      businessName = "Sena Lounge & Grill",
      businessType = "Bar & Grill",
      branchName = "Westlands",
      branchCode = "WST",
      location = "Woodvale Grove",
      phone = "0712345678",
      tillOrPaybill = "554433",
      managerName = "Grace Manager",
      managerPin = managerPin,
      seedStarterCatalog = true,
      defaultStaff = DefaultStaffSetup(
        supervisorName = "Brian Supervisor",
        supervisorPin = supervisorPin,
        waiterName = "Faith Waiter",
        waiterPin = waiterPin,
        chefName = "Chef Kamau",
        chefPin = chefPin
      ),
      nowMillis = baseTime
    )

    val users = db.userDao().getAllUsers()
    supervisor = users.first { it.role == UserRole.SUPERVISOR.name }.toAuthenticatedUser()
    waiter = users.first { it.role == UserRole.WAITER.name }.toAuthenticatedUser()

    val products = db.productDao().getAllProducts()
    tusker = products.first { it.name == "Tusker Lager 500ml" }
    whiteCap = products.first { it.name == "White Cap Lager 500ml" }
    mbuzi = products.first { it.name == "Mbuzi Choma (1 Kg)" }
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun createHeldBill_requiresSupervisorPin_coalescesCart_andProtectsIdempotency() = runTest {
    val initialTuskerStock = db.productDao().getById(tusker.id)!!.stockQty

    // 1. Blank PIN rejected
    var failedBlank = false
    try {
      holdRepo.createHeldBill(
        actor = waiter,
        cartLines = listOf(CartLineInput(tusker.id, 2.0)),
        tableOrTab = "Table 7",
        supervisorPin = "",
        nowMillis = baseTime
      )
    } catch (_: SecurityException) {
      failedBlank = true
    }
    assertTrue("Blank PIN must be rejected", failedBlank)

    // 2. Waiter PIN rejected
    var failedWaiterPin = false
    try {
      holdRepo.createHeldBill(
        actor = waiter,
        cartLines = listOf(CartLineInput(tusker.id, 2.0)),
        tableOrTab = "Table 7",
        supervisorPin = waiterPin,
        nowMillis = baseTime
      )
    } catch (_: SecurityException) {
      failedWaiterPin = true
    }
    assertTrue("Waiter PIN must be rejected for HOLD approval", failedWaiterPin)

    // Verify stock untouched and OVERRIDE_DENIED logged
    assertEquals(initialTuskerStock, db.productDao().getById(tusker.id)!!.stockQty, 0.001)
    assertTrue(db.auditTrailDao().getAllAscending().any { it.actionType == AuditActionType.OVERRIDE_DENIED })

    // 3. Valid Supervisor PIN succeeds (with duplicate productId coalescing + idempotencyKey)
    val idempKey = "hold-table-7-001"
    val created = holdRepo.createHeldBill(
      actor = waiter,
      cartLines = listOf(
        CartLineInput(tusker.id, 1.0),
        CartLineInput(tusker.id, 2.0) // duplicate productId -> coalesced to 3.0
      ),
      tableOrTab = "Table 7",
      customerName = "John Kamau",
      customerPhone = "0711223344",
      orderNotes = "Cold bottles",
      supervisorPin = supervisorPin,
      idempotencyKey = idempKey,
      nowMillis = baseTime
    )

    assertEquals(SaleStatus.HELD, created.sale.status)
    assertEquals(OrderType.HOLD_BILL, created.sale.orderType)
    assertEquals(HoldBillRepository.PAYMENT_METHOD_HOLD, created.sale.paymentMethod)
    assertEquals(baseTime, created.sale.heldAt)
    assertEquals(baseTime + HoldBillRepository.HOLD_MAX_DURATION_MILLIS, created.sale.holdExpiresAt)
    assertEquals(waiter.fullName, created.sale.heldByName)
    assertEquals(supervisor.fullName, created.sale.holdApproverName)
    assertEquals(0.0, created.sale.amountPaidKes, 0.001)
    assertEquals(3.0 * tusker.sellingPriceKes, created.sale.totalKes, 0.001)
    assertEquals(3.0 * tusker.sellingPriceKes, created.sale.balanceDueKes, 0.001)
    assertEquals(1, created.items.size)
    assertEquals(3.0, created.items.first().quantity, 0.001)
    assertEquals(initialTuskerStock - 3.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)

    // 4. Double-tap with same idempotencyKey returns existing bill without duplicating or re-deducting stock
    val duplicateTap = holdRepo.createHeldBill(
      actor = waiter,
      cartLines = listOf(CartLineInput(tusker.id, 3.0)),
      tableOrTab = "Table 7",
      supervisorPin = supervisorPin,
      idempotencyKey = idempKey,
      nowMillis = baseTime + 2_000L
    )
    assertEquals(created.sale.id, duplicateTap.sale.id)
    assertEquals(initialTuskerStock - 3.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)
    assertEquals(1, db.saleDao().getAllSales().size)
  }

  @Test
  fun addItemsToHeldBill_requiresSupervisorPinEachTime_updatesSameSale_andNeverExtendsExpiry() = runTest {
    val initialTuskerStock = db.productDao().getById(tusker.id)!!.stockQty
    val initialMbuziStock = db.productDao().getById(mbuzi.id)!!.stockQty
    val initialWhiteCapStock = db.productDao().getById(whiteCap.id)!!.stockQty

    val opened = holdRepo.createHeldBill(
      actor = waiter,
      cartLines = listOf(CartLineInput(tusker.id, 2.0)),
      tableOrTab = "VIP Lounge",
      customerName = "Mercy",
      supervisorPin = supervisorPin,
      nowMillis = baseTime
    )
    val originalExpiry = opened.sale.holdExpiresAt!!
    assertEquals(KitchenStatus.NONE, opened.sale.kitchenStatus)

    // 1st addition at +45m WITHOUT valid Supervisor PIN must fail
    val addTime1 = baseTime + 45L * 60L * 1000L
    var blockedAdd1 = false
    try {
      holdRepo.addItemsToHeldBill(
        actor = waiter,
        saleId = opened.sale.id,
        additionalCartLines = listOf(CartLineInput(mbuzi.id, 1.0)),
        supervisorPin = waiterPin,
        nowMillis = addTime1
      )
    } catch (_: SecurityException) {
      blockedAdd1 = true
    }
    assertTrue("Adding items with Waiter PIN must be rejected", blockedAdd1)
    assertEquals(initialMbuziStock, db.productDao().getById(mbuzi.id)!!.stockQty, 0.001)

    // 1st addition WITH valid Supervisor PIN succeeds
    val afterAdd1 = holdRepo.addItemsToHeldBill(
      actor = waiter,
      saleId = opened.sale.id,
      additionalCartLines = listOf(CartLineInput(mbuzi.id, 1.0)),
      orderNotes = "Extra pilipili",
      supervisorPin = supervisorPin,
      nowMillis = addTime1
    )
    assertEquals(opened.sale.id, afterAdd1.sale.id)
    assertEquals(2, afterAdd1.items.size)
    assertEquals(2.0 * tusker.sellingPriceKes + mbuzi.sellingPriceKes, afterAdd1.sale.totalKes, 0.001)
    assertEquals(2.0 * tusker.sellingPriceKes + mbuzi.sellingPriceKes, afterAdd1.sale.balanceDueKes, 0.001)
    assertEquals(KitchenStatus.PENDING, afterAdd1.sale.kitchenStatus)
    assertEquals("holdExpiresAt MUST NOT be extended when adding items", originalExpiry, afterAdd1.sale.holdExpiresAt)
    assertEquals(initialTuskerStock - 2.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)
    assertEquals(initialMbuziStock - 1.0, db.productDao().getById(mbuzi.id)!!.stockQty, 0.001)

    // 2nd addition at +90m ALSO requires Supervisor PIN (wrong PIN rejected, valid PIN succeeds)
    val addTime2 = baseTime + 90L * 60L * 1000L
    var blockedAdd2 = false
    try {
      holdRepo.addItemsToHeldBill(
        actor = waiter,
        saleId = opened.sale.id,
        additionalCartLines = listOf(CartLineInput(whiteCap.id, 2.0)),
        supervisorPin = "9999",
        nowMillis = addTime2
      )
    } catch (_: SecurityException) {
      blockedAdd2 = true
    }
    assertTrue("2nd addition must ALSO enforce Supervisor PIN", blockedAdd2)

    val afterAdd2 = holdRepo.addItemsToHeldBill(
      actor = waiter,
      saleId = opened.sale.id,
      additionalCartLines = listOf(CartLineInput(whiteCap.id, 2.0)),
      supervisorPin = supervisorPin,
      nowMillis = addTime2
    )
    assertEquals(opened.sale.id, afterAdd2.sale.id)
    assertEquals(3, afterAdd2.items.size)
    assertEquals(originalExpiry, afterAdd2.sale.holdExpiresAt)
    assertEquals(initialWhiteCapStock - 2.0, db.productDao().getById(whiteCap.id)!!.stockQty, 0.001)

    // Verify ONLY 3 SaleItem sync queue rows exist (one per added item, zero duplicates!)
    val saleItemQueue = db.syncQueueDao().getPendingItems()
      .filter { it.entityType == SyncEntityType.SALE_ITEM }
    assertEquals(3, saleItemQueue.size)
    assertEquals(3, saleItemQueue.map { it.entityId }.distinct().size)
  }

  @Test
  fun heldBills_doNotStopSubsequentReceiptGenerationForOtherCustomers() = runTest {
    val held = holdRepo.createHeldBill(
      actor = waiter,
      cartLines = listOf(CartLineInput(tusker.id, 2.0)),
      tableOrTab = "Table 1",
      supervisorPin = supervisorPin,
      nowMillis = baseTime
    )

    val counter1 = posRepo.completeSale(
      actor = waiter,
      cartLines = listOf(CartLineInput(whiteCap.id, 1.0)),
      paymentMethod = PaymentMethod.CASH,
      tableOrTab = "Bar Counter",
      nowMillis = baseTime + 60_000L
    )

    val counter2 = posRepo.completeSale(
      actor = waiter,
      cartLines = listOf(CartLineInput(tusker.id, 1.0)),
      paymentMethod = PaymentMethod.MPESA,
      tableOrTab = "Table 2",
      paymentRef = "SBA999001",
      nowMillis = baseTime + 120_000L
    )

    assertNotEquals(held.sale.receiptNo, counter1.sale.receiptNo)
    assertNotEquals(counter1.sale.receiptNo, counter2.sale.receiptNo)
    assertEquals(SaleStatus.HELD, db.saleDao().getSaleById(held.sale.id)!!.status)
    assertEquals(SaleStatus.COMPLETED, counter1.sale.status)
    assertEquals(SaleStatus.COMPLETED, counter2.sale.status)
  }

  @Test
  fun afterThreeHours_turnsUnpaid_blocksAdditions_rejectsWaiterAndSupervisor_andOnlyManagerCanSettle() = runTest {
    val opened = holdRepo.createHeldBill(
      actor = waiter,
      cartLines = listOf(CartLineInput(tusker.id, 4.0)),
      tableOrTab = "Table 9",
      customerName = "Peter",
      supervisorPin = supervisorPin,
      nowMillis = baseTime
    )

    // 1 second before 3-hour mark: NOT expired yet
    val justBeforeExpiry = baseTime + HoldBillRepository.HOLD_MAX_DURATION_MILLIS - 1_000L
    assertEquals(0, holdRepo.expireOverdueHeldBills(justBeforeExpiry))
    assertEquals(SaleStatus.HELD, db.saleDao().getSaleById(opened.sale.id)!!.status)

    // Exactly at 3-hour mark: automatically turns to UNPAID
    val exactThreeHours = baseTime + HoldBillRepository.HOLD_MAX_DURATION_MILLIS
    val expiredCount = holdRepo.expireOverdueHeldBills(exactThreeHours)
    assertEquals(1, expiredCount)

    val unpaidSale = db.saleDao().getSaleById(opened.sale.id)!!
    assertEquals(SaleStatus.UNPAID, unpaidSale.status)
    assertEquals(exactThreeHours, unpaidSale.expiredAt)
    assertTrue(db.auditTrailDao().getAllAscending().any { it.actionType == AuditActionType.HOLD_ORDER_EXPIRED })

    // Reactive feed exposes the UNPAID bill with its items
    val observed = holdRepo.observeHeldAndUnpaidBills().first()
    assertEquals(1, observed.size)
    assertEquals(SaleStatus.UNPAID, observed.first().sale.status)

    // 1. Adding items to expired UNPAID bill MUST be blocked even with a valid Supervisor PIN
    val stockBeforeBlockedAdd = db.productDao().getById(whiteCap.id)!!.stockQty
    var addBlocked = false
    try {
      holdRepo.addItemsToHeldBill(
        actor = waiter,
        saleId = opened.sale.id,
        additionalCartLines = listOf(CartLineInput(whiteCap.id, 1.0)),
        supervisorPin = supervisorPin,
        nowMillis = exactThreeHours + 60_000L
      )
    } catch (_: IllegalStateException) {
      addBlocked = true
    }
    assertTrue("Adding items to UNPAID bill must be blocked even with Supervisor PIN", addBlocked)
    assertEquals(stockBeforeBlockedAdd, db.productDao().getById(whiteCap.id)!!.stockQty, 0.001)

    // 2. Settling UNPAID bill WITHOUT PIN -> REJECTED
    var rejectedNoPin = false
    try {
      holdRepo.settleHeldOrUnpaidBill(
        actor = waiter,
        saleId = opened.sale.id,
        paymentMethod = PaymentMethod.CASH,
        amountPaidKes = unpaidSale.totalKes,
        managerPinForUnpaid = null,
        nowMillis = exactThreeHours + 120_000L
      )
    } catch (_: SecurityException) {
      rejectedNoPin = true
    }
    assertTrue("Settling UNPAID bill without Manager PIN must fail", rejectedNoPin)

    // 3. Settling UNPAID bill with WAITER PIN -> REJECTED
    var rejectedWaiterPin = false
    try {
      holdRepo.settleHeldOrUnpaidBill(
        actor = waiter,
        saleId = opened.sale.id,
        paymentMethod = PaymentMethod.CASH,
        amountPaidKes = unpaidSale.totalKes,
        managerPinForUnpaid = waiterPin,
        nowMillis = exactThreeHours + 130_000L
      )
    } catch (_: SecurityException) {
      rejectedWaiterPin = true
    }
    assertTrue("Waiter PIN must be rejected on UNPAID bill settlement", rejectedWaiterPin)

    // 4. Settling UNPAID bill with SUPERVISOR PIN -> STRICTLY REJECTED!
    var rejectedSupervisorPin = false
    try {
      holdRepo.settleHeldOrUnpaidBill(
        actor = supervisor,
        saleId = opened.sale.id,
        paymentMethod = PaymentMethod.CASH,
        amountPaidKes = unpaidSale.totalKes,
        managerPinForUnpaid = supervisorPin,
        nowMillis = exactThreeHours + 140_000L
      )
    } catch (_: SecurityException) {
      rejectedSupervisorPin = true
    }
    assertTrue("Supervisor PIN MUST be strictly rejected on UNPAID bill settlement", rejectedSupervisorPin)
    assertEquals(SaleStatus.UNPAID, db.saleDao().getSaleById(opened.sale.id)!!.status)

    // 5. Settling UNPAID bill with MANAGER PIN -> SUCCEEDS!
    val settleTime = exactThreeHours + 180_000L
    val settled = holdRepo.settleHeldOrUnpaidBill(
      actor = waiter,
      saleId = opened.sale.id,
      paymentMethod = PaymentMethod.MPESA,
      paymentRef = "SBA771234",
      amountPaidKes = unpaidSale.totalKes,
      managerPinForUnpaid = managerPin,
      managerReason = "Guest returned and settled late",
      nowMillis = settleTime
    )

    assertEquals(opened.sale.id, settled.sale.id)
    assertEquals(SaleStatus.COMPLETED, settled.sale.status)
    assertEquals(PaymentMethod.MPESA, settled.sale.paymentMethod)
    assertEquals("SBA771234", settled.sale.paymentRef)
    assertEquals(0.0, settled.sale.balanceDueKes, 0.001)
    assertEquals(settleTime, settled.sale.settledAt)
    assertEquals(manager.fullName, settled.sale.settledByManagerName)
    assertTrue(db.auditTrailDao().getAllAscending().any { it.actionType == AuditActionType.HOLD_ORDER_SETTLED })
  }

  @Test
  fun settleHeldBill_withinThreeHours_transitionsSameSaleToCompleted_withZeroDuplicateSaleItemQueueEntries() = runTest {
    val initialTuskerStock = db.productDao().getById(tusker.id)!!.stockQty
    val initialMbuziStock = db.productDao().getById(mbuzi.id)!!.stockQty

    val opened = holdRepo.createHeldBill(
      actor = waiter,
      cartLines = listOf(CartLineInput(tusker.id, 2.0)),
      tableOrTab = "Bar Counter",
      supervisorPin = supervisorPin,
      nowMillis = baseTime
    )
    val added = holdRepo.addItemsToHeldBill(
      actor = waiter,
      saleId = opened.sale.id,
      additionalCartLines = listOf(CartLineInput(mbuzi.id, 1.0)),
      supervisorPin = supervisorPin,
      nowMillis = baseTime + 30L * 60L * 1000L
    )

    val settleTime = baseTime + 60L * 60L * 1000L // 1 hour later (< 3h)
    val tendered = added.sale.totalKes + 500.0
    val settled = holdRepo.settleHeldOrUnpaidBill(
      actor = waiter,
      saleId = opened.sale.id,
      paymentMethod = PaymentMethod.CASH,
      amountPaidKes = tendered,
      nowMillis = settleTime
    )

    assertEquals(opened.sale.id, settled.sale.id)
    assertEquals(SaleStatus.COMPLETED, settled.sale.status)
    assertEquals(PaymentMethod.CASH, settled.sale.paymentMethod)
    assertEquals(tendered, settled.sale.amountPaidKes, 0.001)
    assertEquals(0.0, settled.sale.balanceDueKes, 0.001)
    assertEquals(settleTime, settled.sale.settledAt)
    assertNull("Manager unlock should not be stamped for normal <3h settlement", settled.sale.settledByManagerName)

    // Stock MUST NOT be re-deducted at settlement
    assertEquals(initialTuskerStock - 2.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)
    assertEquals(initialMbuziStock - 1.0, db.productDao().getById(mbuzi.id)!!.stockQty, 0.001)

    // Verify sync_queue deduplication: 1 SALE UPSERT, 2 unique SALE_ITEM APPENDs, 1 TAB_PAYMENT APPEND
    val pending = db.syncQueueDao().getPendingItems()
    val saleEntries = pending.filter { it.entityType == SyncEntityType.SALE && it.entityId == settled.sale.id }
    val saleItemEntries = pending.filter { it.entityType == SyncEntityType.SALE_ITEM }
    val paymentEntries = pending.filter { it.entityType == SyncEntityType.TAB_PAYMENT }

    assertEquals("Coalesced SALE queue entry should be exactly 1", 1, saleEntries.size)
    assertEquals("UPSERT", saleEntries.first().operation)
    assertEquals("Zero duplicate SaleItem queue entries allowed", 2, saleItemEntries.size)
    assertEquals(2, saleItemEntries.map { it.entityId }.distinct().size)
    assertEquals(1, paymentEntries.size)
    assertEquals("APPEND", paymentEntries.first().operation)

    val paymentRecord = db.creditPaymentDao().getById(paymentEntries.first().entityId)
    assertNotNull(paymentRecord)
    assertEquals(settled.sale.totalKes, paymentRecord!!.amountKes, 0.001)
    assertTrue(paymentRecord.note.contains("Change"))

    // Verify full SHA-256 audit hash chain integrity
    val auditEntries = db.auditTrailDao().getAllAscending()
    val verification = AuditHashChain.verifyChain(auditEntries)
    assertTrue("Audit hash chain must verify cleanly: ${verification.failureReason}", verification.isValid)
  }

  @Test
  fun settleAtExactThreeHourBoundary_autoExpiresAndRejectsNonManagerWithoutPriorWorkerRun() = runTest {
    val opened = holdRepo.createHeldBill(
      actor = waiter,
      cartLines = listOf(CartLineInput(tusker.id, 1.0)),
      tableOrTab = "Patio 3",
      supervisorPin = supervisorPin,
      nowMillis = baseTime
    )

    // Directly call settle at exact 3h boundary without pre-calling expireOverdueHeldBills
    var rejected = false
    try {
      holdRepo.settleHeldOrUnpaidBill(
        actor = supervisor,
        saleId = opened.sale.id,
        paymentMethod = PaymentMethod.CASH,
        amountPaidKes = opened.sale.totalKes,
        managerPinForUnpaid = supervisorPin,
        nowMillis = baseTime + HoldBillRepository.HOLD_MAX_DURATION_MILLIS
      )
    } catch (_: SecurityException) {
      rejected = true
    }

    assertTrue("Settling at >=3h must auto-expire to UNPAID and reject Supervisor PIN", rejected)
    assertEquals(SaleStatus.UNPAID, db.saleDao().getSaleById(opened.sale.id)!!.status)
  }
}
