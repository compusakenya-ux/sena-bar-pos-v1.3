package com.senabar.pos

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.senabar.pos.core.security.AuthenticatedUser
import com.senabar.pos.core.security.UnauthorizedActionException
import com.senabar.pos.core.security.UserRole
import com.senabar.pos.data.local.AuditHashChain
import com.senabar.pos.data.local.SenaBarDatabase
import com.senabar.pos.data.local.entity.AuditActionType
import com.senabar.pos.data.local.entity.BookingStatus
import com.senabar.pos.data.local.entity.KitchenStatus
import com.senabar.pos.data.local.entity.OrderType
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.data.local.entity.ProductStation
import com.senabar.pos.data.local.entity.RoomStatus
import com.senabar.pos.data.local.entity.SaleStatus
import com.senabar.pos.data.local.entity.StockMovementType
import com.senabar.pos.data.local.entity.SyncEntityType
import com.senabar.pos.domain.repository.CartLineInput
import com.senabar.pos.domain.repository.DefaultStaffSetup
import com.senabar.pos.domain.repository.PosRepository
import com.senabar.pos.domain.repository.RoomsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomsBookingRepositoryTest {
  private lateinit var db: SenaBarDatabase
  private lateinit var posRepo: PosRepository
  private lateinit var roomsRepo: RoomsRepository

  private lateinit var manager: AuthenticatedUser
  private lateinit var supervisor: AuthenticatedUser
  private lateinit var waiter: AuthenticatedUser
  private lateinit var chef: AuthenticatedUser

  private val baseTime = 1_760_000_000_000L
  private val dayMillis = 86_400_000L

  @Before
  fun setUp() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, SenaBarDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    posRepo = PosRepository(db, deviceId = "TEST-POS-01")
    roomsRepo = RoomsRepository(db, deviceId = "TEST-POS-01")

    manager = posRepo.setupBranchAndInitialManager(
      businessName = "Sena Resort & Lounge",
      businessType = "Bar, Grill & Rooms",
      branchName = "Naivasha Branch",
      branchCode = "NVS",
      location = "Moi South Lake Rd",
      phone = "0712345678",
      tillOrPaybill = "554433",
      managerName = "Grace Wanjiku",
      managerPin = "2580",
      seedStarterCatalog = true,
      defaultStaff = DefaultStaffSetup(
        supervisorName = "Brian Otieno",
        supervisorPin = "3690",
        waiterName = "Faith Muthoni",
        waiterPin = "4826",
        chefName = "Chef Kamau",
        chefPin = "7410"
      ),
      nowMillis = baseTime
    )

    val users = db.userDao().getAllUsers()
    supervisor = users.first { it.role == UserRole.SUPERVISOR.name }.toAuthenticatedUser()
    waiter = users.first { it.role == UserRole.WAITER.name }.toAuthenticatedUser()
    chef = users.first { it.role == UserRole.CHEF_KITCHEN.name }.toAuthenticatedUser()
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun ensureRoomsSeededPopulatesTenDefaultRoomsIdempotentlyAndSupportsFacilityCrud() = runTest {
    roomsRepo.ensureRoomsSeeded(baseTime)
    assertEquals(10, db.roomDao().countRooms())

    // Calling again does not duplicate rooms
    roomsRepo.ensureRoomsSeeded(baseTime + 1_000L)
    val seededRooms = roomsRepo.observeAllRooms().first()
    assertEquals(10, seededRooms.size)
    assertTrue(seededRooms.all { it.status == RoomStatus.AVAILABLE && it.isActive })

    // Waiter cannot manage facility rooms
    var waiterBlocked = false
    try {
      roomsRepo.saveFacilityRoom(
        actor = waiter,
        roomId = null,
        roomNumber = "501",
        roomName = "Penthouse",
        briefDescription = "Top floor suite",
        roomType = "Executive Suite",
        maxOccupants = 4,
        pricePerNightKes = 20_000.0,
        status = RoomStatus.AVAILABLE,
        nowMillis = baseTime + 2_000L
      )
    } catch (_: UnauthorizedActionException) {
      waiterBlocked = true
    }
    assertTrue("Waiter must be blocked from MANAGE_ROOMS", waiterBlocked)

    // Supervisor can create & update facility rooms; sync queue coalesces UPSERTs for the same room
    val created = roomsRepo.saveFacilityRoom(
      actor = supervisor,
      roomId = null,
      roomNumber = "501",
      roomName = "Lakeview Suite",
      briefDescription = "Panoramic lake balcony with king bed",
      roomType = "Executive Suite",
      maxOccupants = 3,
      pricePerNightKes = 15_000.0,
      status = RoomStatus.AVAILABLE,
      nowMillis = baseTime + 3_000L
    )
    assertEquals(11, db.roomDao().countRooms())

    val updated = roomsRepo.saveFacilityRoom(
      actor = manager,
      roomId = created.roomId,
      roomNumber = "501",
      roomName = "Lakeview Royal Suite",
      briefDescription = "Panoramic lake balcony with king bed & jacuzzi",
      roomType = "Executive Suite",
      maxOccupants = 4,
      pricePerNightKes = 16_500.0,
      status = RoomStatus.AVAILABLE,
      nowMillis = baseTime + 4_000L
    )
    assertEquals(16_500.0, updated.pricePerNightKes, 0.001)
    assertEquals(4, updated.maxOccupants)

    val pendingForRoom = db.syncQueueDao().findPendingOrFailedByEntity(SyncEntityType.ROOM, created.roomId)
    assertEquals("Coalesced sync queue should keep exactly 1 pending UPSERT for room", 1, pendingForRoom.size)
  }

  @Test
  fun createBookingMarksRoomOccupiedPreventsDoubleBookingAndValidatesOccupants() = runTest {
    roomsRepo.ensureRoomsSeeded(baseTime)
    val room101 = db.roomDao().getByNumber("101")!! // Standard Single, maxOccupants = 1, KES 3500
    val room103 = db.roomDao().getByNumber("103")!! // Standard Double, maxOccupants = 2, KES 5000

    // Rejects occupants exceeding maxOccupants
    var overCapacityRejected = false
    try {
      roomsRepo.createBooking(
        actor = waiter,
        guestName = "John Mwangi",
        idNumber = "28441122",
        roomId = room101.roomId,
        checkInMillis = baseTime,
        checkOutMillis = baseTime + (2 * dayMillis),
        occupants = 2, // exceeds room101 maxOccupants = 1
        pricePerNightKes = room101.pricePerNightKes,
        nowMillis = baseTime + 500L
      )
    } catch (_: IllegalArgumentException) {
      overCapacityRejected = true
    }
    assertTrue("Must reject occupants > room.maxOccupants", overCapacityRejected)

    // Chef cannot book rooms
    var chefBlocked = false
    try {
      roomsRepo.createBooking(
        actor = chef,
        guestName = "John Mwangi",
        idNumber = "28441122",
        roomId = room103.roomId,
        checkInMillis = baseTime,
        checkOutMillis = baseTime + (2 * dayMillis),
        occupants = 2,
        pricePerNightKes = 5000.0,
        nowMillis = baseTime + 600L
      )
    } catch (_: UnauthorizedActionException) {
      chefBlocked = true
    }
    assertTrue("Chef must be blocked from booking rooms", chefBlocked)

    // Valid booking for 3 nights
    val booking = roomsRepo.createBooking(
      actor = waiter,
      guestName = "Amina Hassan",
      idNumber = "31990044",
      roomId = room103.roomId,
      checkInMillis = baseTime,
      checkOutMillis = baseTime + (3 * dayMillis),
      occupants = 2,
      pricePerNightKes = 5_000.0,
      notes = "Early check-in",
      nowMillis = baseTime + 1_000L
    )

    assertEquals(BookingStatus.ACTIVE, booking.status)
    assertEquals(3, booking.nights)
    assertEquals(15_000.0, booking.roomTotalKes, 0.001)
    assertEquals(15_000.0, booking.grandTotalKes, 0.001)
    assertEquals(RoomStatus.OCCUPIED, db.roomDao().getById(room103.roomId)!!.status)

    // Double-booking the same OCCUPIED room must be rejected
    var doubleBookingRejected = false
    try {
      roomsRepo.createBooking(
        actor = supervisor,
        guestName = "Peter Njoroge",
        idNumber = "29001122",
        roomId = room103.roomId,
        checkInMillis = baseTime + dayMillis,
        checkOutMillis = baseTime + (2 * dayMillis),
        occupants = 1,
        pricePerNightKes = 5_000.0,
        nowMillis = baseTime + 2_000L
      )
    } catch (_: IllegalArgumentException) {
      doubleBookingRejected = true
    }
    assertTrue("Must prevent double-booking an OCCUPIED room", doubleBookingRejected)
  }

  @Test
  fun accrueMultipleBarKitchenOrdersOntoOnePersistentFolioAndCheckoutCleanly() = runTest {
    roomsRepo.ensureRoomsSeeded(baseTime)
    val room202 = db.roomDao().getByNumber("202")!! // Deluxe Queen, KES 7500/night
    val tusker = db.productDao().getAllProducts().first { it.name == "Tusker Lager 500ml" }
    val mbuzi = db.productDao().getAllProducts().first { it.name == "Mbuzi Choma (1 Kg)" }
    val initialTuskerStock = tusker.stockQty
    val initialMbuziStock = mbuzi.stockQty

    // 1. Check in guest for 2 nights (Room Total = 15,000 KES)
    val booking = roomsRepo.createBooking(
      actor = waiter,
      guestName = "Daniel Kipchoge",
      idNumber = "30112233",
      roomId = room202.roomId,
      checkInMillis = baseTime,
      checkOutMillis = baseTime + (2 * dayMillis),
      occupants = 2,
      pricePerNightKes = 7_500.0,
      nowMillis = baseTime + 1_000L
    )
    assertEquals(15_000.0, booking.roomTotalKes, 0.001)

    // 2. First room order: Bar drinks with duplicate productId lines coalesced
    val order1 = roomsRepo.chargeBarKitchenOrderToRoom(
      actor = waiter,
      bookingId = booking.bookingId,
      cartLines = listOf(
        CartLineInput(tusker.id, 1.0),
        CartLineInput(tusker.id, 2.0) // coalesces to 3.0 Tusker
      ),
      orderNotes = "Ice cold to room 202",
      idempotencyKey = "room-order-1-key",
      nowMillis = baseTime + 5_000L
    )

    val expectedOrder1Total = 3.0 * tusker.sellingPriceKes
    assertEquals(SaleStatus.ROOM_OPEN, order1.sale.status)
    assertEquals(OrderType.ROOM_TAB, order1.sale.orderType)
    assertEquals(KitchenStatus.NONE, order1.sale.kitchenStatus)
    assertEquals(room202.roomId, order1.sale.roomId)
    assertEquals(room202.roomNumber, order1.sale.roomNumber)
    assertEquals(booking.bookingId, order1.sale.bookingId)
    assertEquals("Room 202 - Daniel Kipchoge", order1.sale.tableOrTab)
    assertEquals(1, order1.items.size)
    assertEquals(3.0, order1.items.first().quantity, 0.001)
    assertEquals(expectedOrder1Total, order1.sale.totalKes, 0.001)
    assertEquals(initialTuskerStock - 3.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)

    // 3. Idempotent retry with SAME idempotencyKey must NOT add items or deduct stock again
    val order1Retry = roomsRepo.chargeBarKitchenOrderToRoom(
      actor = waiter,
      bookingId = booking.bookingId,
      cartLines = listOf(CartLineInput(tusker.id, 3.0)),
      orderNotes = "Duplicate tap",
      idempotencyKey = "room-order-1-key",
      nowMillis = baseTime + 5_500L
    )
    assertEquals(order1.sale.id, order1Retry.sale.id)
    assertEquals(1, order1Retry.items.size)
    assertEquals(initialTuskerStock - 3.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)

    // 4. Second room order: Kitchen food + more Bar drinks -> MUST reuse SAME persistent folio SaleEntity!
    val order2 = roomsRepo.chargeBarKitchenOrderToRoom(
      actor = supervisor,
      bookingId = booking.bookingId,
      cartLines = listOf(
        CartLineInput(mbuzi.id, 1.0),
        CartLineInput(tusker.id, 1.0)
      ),
      orderNotes = "Extra kachumbari",
      idempotencyKey = "room-order-2-key",
      nowMillis = baseTime + 10_000L
    )

    assertEquals("Must reuse ONE persistent SaleEntity per booking", order1.sale.id, order2.sale.id)
    assertEquals(1, db.saleDao().getAllSales().size)
    assertEquals(SaleStatus.ROOM_OPEN, order2.sale.status)
    assertEquals("Adding KITCHEN item must route folio to KDS as PENDING", KitchenStatus.PENDING, order2.sale.kitchenStatus)
    assertEquals("Should have 1 prior + 2 newly added SaleItemEntity rows with unique IDs", 3, order2.items.size)
    assertEquals(3, order2.items.map { it.id }.distinct().size)

    // Verify KDS observes this open room folio
    val kdsOrders = db.saleDao().observeKitchenOrders().first()
    assertEquals(1, kdsOrders.size)
    assertEquals(order1.sale.id, kdsOrders.first().id)

    val expectedAccrued = 4.0 * tusker.sellingPriceKes + mbuzi.sellingPriceKes
    assertEquals(expectedAccrued, order2.sale.totalKes, 0.001)
    assertEquals(expectedAccrued, order2.sale.balanceDueKes, 0.001)
    assertEquals(initialTuskerStock - 4.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)
    assertEquals(initialMbuziStock - 1.0, db.productDao().getById(mbuzi.id)!!.stockQty, 0.001)

    val updatedBooking = db.roomBookingDao().getById(booking.bookingId)!!
    assertEquals(order1.sale.id, updatedBooking.folioSaleId)
    assertEquals(expectedAccrued, updatedBooking.accruedBarKitchenKes, 0.001)
    assertEquals(15_000.0 + expectedAccrued, updatedBooking.grandTotalKes, 0.001)

    val folioItems = roomsRepo.getBookingFolioItems(booking.bookingId)
    assertEquals(3, folioItems.size)
    val folioSale = roomsRepo.getBookingFolioSale(booking.bookingId)
    assertNotNull(folioSale)
    assertEquals(order1.sale.id, folioSale!!.sale.id)

    // Count SALE_ITEM queue rows BEFORE checkout
    val saleItemQueueBeforeCheckout = db.syncQueueDao().getPendingItems()
      .filter { it.entityType == SyncEntityType.SALE_ITEM }
    assertEquals("Exactly 3 SALE_ITEM APPENDs should be queued", 3, saleItemQueueBeforeCheckout.size)

    // 5. Underpayment at checkout must be rejected
    var underpaymentRejected = false
    try {
      roomsRepo.checkoutAndSettleBooking(
        actor = waiter,
        bookingId = booking.bookingId,
        paymentMethod = PaymentMethod.CASH,
        amountPaidKes = updatedBooking.grandTotalKes - 500.0,
        nowMillis = baseTime + 20_000L
      )
    } catch (_: IllegalArgumentException) {
      underpaymentRejected = true
    }
    assertTrue("Checkout must reject underpayment", underpaymentRejected)

    // 6. Checkout & settle cleanly
    val settled = roomsRepo.checkoutAndSettleBooking(
      actor = waiter,
      bookingId = booking.bookingId,
      paymentMethod = PaymentMethod.MPESA,
      paymentRef = "SBA998877",
      amountPaidKes = updatedBooking.grandTotalKes,
      notes = "Settled in full at reception",
      nowMillis = baseTime + 25_000L
    )

    assertEquals(BookingStatus.CHECKED_OUT, settled.status)
    assertEquals(PaymentMethod.MPESA, settled.paymentMethod)
    assertEquals("SBA998877", settled.paymentRef)
    assertEquals(updatedBooking.grandTotalKes, settled.amountPaidKes, 0.001)
    assertEquals(baseTime + 25_000L, settled.checkedOutAt)

    // Room must return to AVAILABLE
    assertEquals(RoomStatus.AVAILABLE, db.roomDao().getById(room202.roomId)!!.status)

    // Persistent folio SaleEntity must transition ROOM_OPEN -> COMPLETED without duplicating SaleItems or re-deducting stock
    val completedSale = db.saleDao().getSaleById(order1.sale.id)!!
    assertEquals(SaleStatus.COMPLETED, completedSale.status)
    assertEquals(PaymentMethod.MPESA, completedSale.paymentMethod)
    assertEquals("SBA998877", completedSale.paymentRef)
    assertEquals(expectedAccrued, completedSale.amountPaidKes, 0.001)
    assertEquals(0.0, completedSale.balanceDueKes, 0.001)
    assertEquals(baseTime + 25_000L, completedSale.settledAt)
    assertEquals(3, db.saleDao().getItemsForSale(completedSale.id).size)

    // Stock must NOT be re-deducted at checkout
    assertEquals(initialTuskerStock - 4.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)
    assertEquals(initialMbuziStock - 1.0, db.productDao().getById(mbuzi.id)!!.stockQty, 0.001)

    // CreditPaymentEntity (TAB_PAYMENT) created & SALE_ITEMs NOT re-enqueued
    val tabPayments = db.creditPaymentDao().getAll()
    assertEquals(1, tabPayments.size)
    assertEquals(completedSale.id, tabPayments.first().saleId)
    assertEquals(expectedAccrued, tabPayments.first().amountKes, 0.001)

    val allPending = db.syncQueueDao().getPendingItems()
    val saleItemQueueAfterCheckout = allPending.filter { it.entityType == SyncEntityType.SALE_ITEM }
    assertEquals(
      "Prior SaleItems MUST NOT be re-enqueued on checkout",
      3,
      saleItemQueueAfterCheckout.size
    )
    assertEquals(
      "Coalesced SALE UPSERT should have 1 pending row for folio sale",
      1,
      allPending.count { it.entityType == SyncEntityType.SALE && it.entityId == completedSale.id }
    )
    assertEquals(
      "TAB_PAYMENT APPEND should be enqueued",
      1,
      allPending.count { it.entityType == SyncEntityType.TAB_PAYMENT && it.entityId == tabPayments.first().id }
    )

    // Verify full SHA-256 audit hash chain integrity across all room events
    val auditEntries = db.auditTrailDao().getAllAscending()
    assertTrue(auditEntries.any { it.actionType == AuditActionType.ROOM_BOOKED })
    assertTrue(auditEntries.any { it.actionType == AuditActionType.ROOM_CHARGE_ADDED })
    assertTrue(auditEntries.any { it.actionType == AuditActionType.ROOM_CHECKED_OUT })
    assertTrue("Audit details must be human-readable with no raw JSON", auditEntries.none { it.details.contains("{\"") })

    val verification = AuditHashChain.verifyChain(auditEntries)
    assertTrue("Audit SHA-256 hash chain must verify cleanly: ${verification.failureReason}", verification.isValid)
  }

  @Test
  fun cancelBookingEnforcesManagerOnlyWhenAccruedChargesExistAndRestoresStock() = runTest {
    roomsRepo.ensureRoomsSeeded(baseTime)
    val room104 = db.roomDao().getByNumber("104")!!
    val tusker = db.productDao().getAllProducts().first { it.name == "Tusker Lager 500ml" }
    val initialStock = tusker.stockQty

    // Booking with Bar charges
    val booking = roomsRepo.createBooking(
      actor = waiter,
      guestName = "Mary Njeri",
      idNumber = "27654321",
      roomId = room104.roomId,
      checkInMillis = baseTime,
      checkOutMillis = baseTime + dayMillis,
      occupants = 1,
      pricePerNightKes = 5_200.0,
      nowMillis = baseTime + 1_000L
    )
    val charge = roomsRepo.chargeBarKitchenOrderToRoom(
      actor = waiter,
      bookingId = booking.bookingId,
      cartLines = listOf(CartLineInput(tusker.id, 2.0)),
      nowMillis = baseTime + 2_000L
    )
    assertEquals(initialStock - 2.0, db.productDao().getById(tusker.id)!!.stockQty, 0.001)

    // Waiter & Supervisor MUST be rejected when accruedBarKitchenKes > 0
    var waiterBlocked = false
    try {
      roomsRepo.cancelBooking(waiter, booking.bookingId, "Guest left early", baseTime + 3_000L)
    } catch (_: UnauthorizedActionException) {
      waiterBlocked = true
    }
    assertTrue("Waiter cannot cancel booking with accrued charges", waiterBlocked)

    // Manager CAN cancel, voiding the folio sale, restoring stock, and freeing the room
    val cancelled = roomsRepo.cancelBooking(manager, booking.bookingId, "Emergency relocation approved", baseTime + 4_000L)
    assertEquals(BookingStatus.CANCELLED, cancelled.status)
    assertEquals(RoomStatus.AVAILABLE, db.roomDao().getById(room104.roomId)!!.status)
    assertEquals(SaleStatus.VOIDED, db.saleDao().getSaleById(charge.sale.id)!!.status)
    assertEquals(initialStock, db.productDao().getById(tusker.id)!!.stockQty, 0.001)
    assertTrue(db.stockMovementDao().getAll().any { it.type == StockMovementType.SALE_VOID_RESTORE })

    // Verify audit chain integrity including SECURITY_DENIED and ROOM_BOOKING_CANCELLED
    val audit = db.auditTrailDao().getAllAscending()
    assertTrue(audit.any { it.actionType == AuditActionType.SECURITY_DENIED })
    assertTrue(audit.any { it.actionType == AuditActionType.ROOM_BOOKING_CANCELLED })
    assertTrue(AuditHashChain.verifyChain(audit).isValid)
  }
}
