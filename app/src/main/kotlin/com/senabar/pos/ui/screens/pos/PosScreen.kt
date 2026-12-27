package com.senabar.pos.ui.screens.pos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.LocalBar
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.TableRestaurant
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senabar.pos.core.security.AuthenticatedUser
import com.senabar.pos.core.security.AuthorizationGuard
import com.senabar.pos.core.security.Permission
import com.senabar.pos.core.security.PinHasher
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.SenaBarCatalogSeed
import com.senabar.pos.data.local.entity.BranchConfigEntity
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.data.local.entity.ProductEntity
import com.senabar.pos.data.local.entity.ProductStation
import com.senabar.pos.data.local.entity.RoomBookingEntity
import com.senabar.pos.data.local.entity.SaleStatus
import com.senabar.pos.domain.repository.SaleWithItems
import com.senabar.pos.ui.CartItem
import com.senabar.pos.ui.components.HoldSettlePaymentDialog
import com.senabar.pos.ui.components.ManagerUnpaidSettleDialog
import com.senabar.pos.ui.components.SupervisorHoldPinDialog
import com.senabar.pos.ui.screens.hold.HeldBillsSheet
import com.senabar.pos.ui.theme.BarStationTeal
import com.senabar.pos.ui.theme.BarStationTealLight
import com.senabar.pos.ui.theme.KitchenStationForest
import com.senabar.pos.ui.theme.KitchenStationForestLight
import com.senabar.pos.ui.theme.SenaGreenDeep
import com.senabar.pos.ui.theme.SenaMintContainer
import com.senabar.pos.ui.theme.StatusDanger
import com.senabar.pos.ui.theme.StatusDangerLight
import com.senabar.pos.ui.theme.StatusSuccess
import com.senabar.pos.ui.theme.StatusSuccessLight
import com.senabar.pos.ui.theme.StatusWarning
import com.senabar.pos.ui.theme.StatusWarningLight
import java.util.UUID

@Composable
fun PosScreen(
  user: AuthenticatedUser,
  branch: BranchConfigEntity?,
  products: List<ProductEntity>,
  cart: List<CartItem>,
  activeBookings: List<RoomBookingEntity> = emptyList(),
  selectedRoomBooking: RoomBookingEntity? = null,
  heldAndUnpaidBills: List<SaleWithItems> = emptyList(),
  isCheckingOut: Boolean = false,
  liveClockMillis: Long = System.currentTimeMillis(),
  onSelectRoomBooking: (RoomBookingEntity?) -> Unit = {},
  onAddToCart: (ProductEntity, Double) -> Unit,
  onClearCart: () -> Unit,
  onCheckout: (
    paymentMethod: String,
    tableOrTab: String,
    orderNotes: String,
    paymentRef: String,
    splitPaymentDetails: String,
    customerName: String,
    customerPhone: String,
    discountKes: Double,
    amountPaidKes: Double?,
    discountOverridePin: String?,
    discountOverrideReason: String,
    idempotencyKey: String,
    onCompleted: () -> Unit,
    onError: (String) -> Unit
  ) -> Unit,
  onHoldNewBill: (
    tableOrTab: String,
    customerName: String,
    customerPhone: String,
    orderNotes: String,
    supervisorPin: String,
    idempotencyKey: String,
    onCompleted: () -> Unit,
    onError: (String) -> Unit
  ) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onAddCartToHold: (
    saleId: String,
    orderNotes: String,
    supervisorPin: String,
    onCompleted: () -> Unit,
    onError: (String) -> Unit
  ) -> Unit = { _, _, _, _, _ -> },
  onSettleHoldOrUnpaid: (
    saleId: String,
    paymentMethod: String,
    paymentRef: String,
    amountPaidKes: Double,
    managerPinForUnpaid: String?,
    managerReason: String,
    onCompleted: () -> Unit,
    onError: (String) -> Unit
  ) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onChargeCartToRoom: (
    bookingId: String,
    orderNotes: String,
    idempotencyKey: String,
    onCompleted: () -> Unit,
    onError: (String) -> Unit
  ) -> Unit = { _, _, _, _, _ -> },
  onRefreshHoldExpiry: () -> Unit = {}
) {
  var searchQuery by remember { mutableStateOf("") }
  var selectedStation by remember { mutableStateOf("ALL") }
  var selectedCategory by remember { mutableStateOf("All") }
  var selectedTable by remember { mutableStateOf(SenaBarCatalogSeed.DEFAULT_TABLES_AND_TABS.first()) }
  var customTableName by remember { mutableStateOf("") }
  var showCustomTableDialog by remember { mutableStateOf(false) }
  var showCheckoutDialog by remember { mutableStateOf(false) }
  var showRoomMenu by remember { mutableStateOf(false) }
  var showRoomChargeConfirm by remember { mutableStateOf(false) }

  // Hold Bills UI state
  var showHeldBillsSheet by remember { mutableStateOf(false) }
  var showNewHoldSetupDialog by remember { mutableStateOf(false) }
  var pendingNewHoldGuestName by remember { mutableStateOf("") }
  var pendingNewHoldGuestPhone by remember { mutableStateOf("") }
  var pendingNewHoldNotes by remember { mutableStateOf("") }
  var pendingNewHoldIdempotencyKey by remember { mutableStateOf("") }
  var showNewHoldPinDialog by remember { mutableStateOf(false) }
  var holdToAddCart by remember { mutableStateOf<SaleWithItems?>(null) }
  var holdToPay by remember { mutableStateOf<SaleWithItems?>(null) }
  var unpaidToUnlock by remember { mutableStateOf<SaleWithItems?>(null) }
  var holdModalError by remember { mutableStateOf<String?>(null) }

  // Keep selected room synced with live activeBookings (auto-clear if checked out)
  val liveSelectedRoom = remember(selectedRoomBooking, activeBookings) {
    selectedRoomBooking?.let { sel -> activeBookings.firstOrNull { it.bookingId == sel.bookingId } }
  }

  val activeTableLabel = liveSelectedRoom?.let { "Room ${it.roomNumber} - ${it.guestName}" }
    ?: customTableName.ifBlank { selectedTable }

  val unpaidHoldCount = remember(heldAndUnpaidBills, liveClockMillis) {
    heldAndUnpaidBills.count { bill ->
      bill.sale.status == SaleStatus.UNPAID ||
        (bill.sale.status == SaleStatus.HELD &&
          bill.sale.holdExpiresAt != null &&
          liveClockMillis >= bill.sale.holdExpiresAt)
    }
  }
  val totalHoldCount = heldAndUnpaidBills.size

  val categories = remember(products, selectedStation) {
    val stationFiltered = if (selectedStation == "ALL") products
    else products.filter { it.station.equals(selectedStation, ignoreCase = true) }
    listOf("All") + stationFiltered.map { it.category }.distinct()
  }

  val filteredProducts = remember(products, searchQuery, selectedStation, selectedCategory) {
    products.filter { p ->
      val matchesStation = selectedStation == "ALL" || p.station.equals(selectedStation, ignoreCase = true)
      val matchesCat = selectedCategory == "All" || p.category == selectedCategory
      val matchesSearch = searchQuery.isBlank() ||
        p.name.contains(searchQuery, ignoreCase = true) ||
        p.sku.contains(searchQuery, ignoreCase = true) ||
        p.category.contains(searchQuery, ignoreCase = true)
      matchesStation && matchesCat && matchesSearch
    }
  }

  val cartSubtotal = remember(cart) { cart.sumOf { it.lineTotalKes } }
  val cartCount = remember(cart) { cart.sumOf { it.quantity } }
  val kitchenItemCount = remember(cart) {
    cart.count { it.product.station.equals(ProductStation.KITCHEN, ignoreCase = true) }
  }

  Column(modifier = Modifier.fillMaxSize()) {
    // Top Filter Console: Held Bills + Room Link Strip, Table/Tab Selector, Search, Station & Category Chips
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .background(MaterialTheme.colorScheme.surface)
        .padding(horizontal = 12.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      // Quick Ops Strip: Held Bills Pill + Active Room Link Selector
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        val holdBg = when {
          unpaidHoldCount > 0 -> StatusDangerLight
          totalHoldCount > 0 -> StatusWarningLight
          else -> MaterialTheme.colorScheme.surfaceVariant
        }
        val holdFg = when {
          unpaidHoldCount > 0 -> StatusDanger
          totalHoldCount > 0 -> StatusWarning
          else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Surface(
          color = holdBg,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(
            width = 1.dp,
            color = if (unpaidHoldCount > 0) StatusDanger else if (totalHoldCount > 0) StatusWarning else MaterialTheme.colorScheme.outline
          ),
          onClick = {
            onRefreshHoldExpiry()
            showHeldBillsSheet = true
          },
          modifier = Modifier.weight(1f)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
          ) {
            Icon(
              if (unpaidHoldCount > 0) Icons.Default.Warning else Icons.Default.Schedule,
              contentDescription = null,
              tint = holdFg,
              modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
              text = when {
                unpaidHoldCount > 0 -> "Held ($totalHoldCount) • $unpaidHoldCount UNPAID"
                totalHoldCount > 0 -> "Held Bills ($totalHoldCount)"
                else -> "Held Bills (0)"
              },
              color = holdFg,
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }

        // Link to Occupied Room Dropdown
        Box(modifier = Modifier.weight(1f)) {
          val roomBg = if (liveSelectedRoom != null) BarStationTealLight else MaterialTheme.colorScheme.surfaceVariant
          val roomFg = if (liveSelectedRoom != null) BarStationTeal else MaterialTheme.colorScheme.onSurfaceVariant
          Surface(
            color = roomBg,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(
              1.dp,
              if (liveSelectedRoom != null) BarStationTeal else MaterialTheme.colorScheme.outline
            ),
            onClick = { if (activeBookings.isNotEmpty()) showRoomMenu = true },
            modifier = Modifier.fillMaxWidth()
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.Center,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
              Icon(
                Icons.Default.Hotel,
                contentDescription = null,
                tint = roomFg,
                modifier = Modifier.size(16.dp)
              )
              Spacer(Modifier.width(5.dp))
              Text(
                text = when {
                  liveSelectedRoom != null -> "Room ${liveSelectedRoom.roomNumber} Linked"
                  activeBookings.isNotEmpty() -> "Link Room (${activeBookings.size})"
                  else -> "No Occupied Rooms"
                },
                color = roomFg,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }
          DropdownMenu(
            expanded = showRoomMenu,
            onDismissRequest = { showRoomMenu = false }
          ) {
            if (liveSelectedRoom != null) {
              DropdownMenuItem(
                text = { Text("Clear Room Link (Counter / Table Order)", fontWeight = FontWeight.SemiBold) },
                onClick = {
                  showRoomMenu = false
                  onSelectRoomBooking(null)
                }
              )
              HorizontalDivider()
            }
            activeBookings.forEach { booking ->
              DropdownMenuItem(
                text = {
                  Column {
                    Text(
                      "Room ${booking.roomNumber} — ${booking.guestName}",
                      fontWeight = FontWeight.Bold,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                    Text(
                      "Accrued Bar/Kitchen: ${KesFormatter.formatCompact(booking.accruedBarKitchenKes)} • Folio: ${KesFormatter.formatCompact(booking.grandTotalKes)}",
                      fontSize = 11.sp,
                      color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                  }
                },
                onClick = {
                  showRoomMenu = false
                  onSelectRoomBooking(booking)
                }
              )
            }
          }
        }
      }

      // Active Room Folio Banner when linked
      if (liveSelectedRoom != null) {
        Surface(
          color = BarStationTealLight,
          shape = RoundedCornerShape(10.dp),
          border = BorderStroke(1.dp, BarStationTeal),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 10.dp, vertical = 6.dp)
          ) {
            Icon(Icons.Default.Hotel, contentDescription = null, tint = BarStationTeal, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(
                "Billing to Room ${liveSelectedRoom.roomNumber} — ${liveSelectedRoom.guestName}",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = BarStationTeal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                "Current Bar/Kitchen accrued: ${KesFormatter.format(liveSelectedRoom.accruedBarKitchenKes)} (Payable at check-out)",
                fontSize = 10.sp,
                color = BarStationTeal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
            IconButton(
              onClick = { onSelectRoomBooking(null) },
              modifier = Modifier.size(28.dp)
            ) {
              Icon(Icons.Default.Close, contentDescription = "Unlink Room", tint = BarStationTeal, modifier = Modifier.size(16.dp))
            }
          }
        }
      }

      // Table / Tab Selector Row (when not linked to a room)
      if (liveSelectedRoom == null) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(
            Icons.Default.TableRestaurant,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp)
          )
          Text(
            "Tab:",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            softWrap = false,
            maxLines = 1
          )
          LazyRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.weight(1f)
          ) {
            items(SenaBarCatalogSeed.DEFAULT_TABLES_AND_TABS) { tab ->
              val isSel = customTableName.isBlank() && selectedTable == tab
              FilterChip(
                selected = isSel,
                onClick = {
                  selectedTable = tab
                  customTableName = ""
                },
                label = { Text(tab, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) }
              )
            }
            item {
              FilterChip(
                selected = customTableName.isNotBlank(),
                onClick = { showCustomTableDialog = true },
                label = {
                  Text(
                    if (customTableName.isNotBlank()) "Custom: $customTableName" else "+ Custom Tab",
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    softWrap = false
                  )
                }
              )
            }
          }
        }
      }

      // Search Input
      OutlinedTextField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        placeholder = {
          Text(
            "Search Tusker, White Cap, Mbuzi Choma, Tilapia...",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium
          )
        },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
      )

      // Station Filter (All / Bar / Kitchen)
      LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
          FilterChip(
            selected = selectedStation == "ALL",
            onClick = { selectedStation = "ALL"; selectedCategory = "All" },
            label = { Text("All Menu", maxLines = 1, softWrap = false) }
          )
        }
        item {
          FilterChip(
            selected = selectedStation == ProductStation.BAR,
            onClick = { selectedStation = ProductStation.BAR; selectedCategory = "All" },
            leadingIcon = { Icon(Icons.Default.LocalBar, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("Bar", maxLines = 1, softWrap = false) }
          )
        }
        item {
          FilterChip(
            selected = selectedStation == ProductStation.KITCHEN,
            onClick = { selectedStation = ProductStation.KITCHEN; selectedCategory = "All" },
            leadingIcon = { Icon(Icons.Default.Restaurant, contentDescription = null, modifier = Modifier.size(16.dp)) },
            label = { Text("Kitchen", maxLines = 1, softWrap = false) }
          )
        }
      }

      // Category Chips
      LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(categories) { cat ->
          FilterChip(
            selected = selectedCategory == cat,
            onClick = { selectedCategory = cat },
            label = { Text(cat, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) }
          )
        }
      }
    }

    // Menu Item List
    LazyColumn(
      modifier = Modifier.weight(1f),
      contentPadding = PaddingValues(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      if (filteredProducts.isEmpty()) {
        item {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .padding(32.dp),
            contentAlignment = Alignment.Center
          ) {
            Text(
              "No bar or restaurant items match your filter.",
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
      }

      items(filteredProducts, key = { it.id }) { product ->
        val inCartQty = cart.find { it.product.id == product.id }?.quantity ?: 0.0
        val is86d = !product.isAvailable
        val isOut = is86d || product.stockQty <= 0.0
        val isLow = !isOut && product.stockQty <= product.lowStockThreshold
        val isKitchen = product.station.equals(ProductStation.KITCHEN, ignoreCase = true)

        Card(
          modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
            .clickable(enabled = !isOut) { onAddToCart(product, 1.0) },
          colors = CardDefaults.cardColors(
            containerColor = if (isOut) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.surface
          ),
          border = BorderStroke(
            width = if (inCartQty > 0.0) 1.5.dp else 1.dp,
            color = if (inCartQty > 0.0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
          ),
          shape = RoundedCornerShape(12.dp)
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
              Surface(
                color = if (isKitchen) KitchenStationForestLight else BarStationTealLight,
                shape = RoundedCornerShape(6.dp)
              ) {
                Text(
                  text = if (isKitchen) "KITCHEN" else "BAR",
                  color = if (isKitchen) KitchenStationForest else BarStationTeal,
                  fontSize = 10.sp,
                  lineHeight = 12.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
              }
              Text(
                text = product.category,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
              )
              val (bg, fg, label) = when {
                is86d -> Triple(StatusDangerLight, StatusDanger, "86'd")
                product.stockQty <= 0.0 -> Triple(StatusDangerLight, StatusDanger, "Out")
                isLow -> Triple(StatusWarningLight, StatusWarning, "Low: ${KesFormatter.formatQty(product.stockQty)}")
                else -> Triple(StatusSuccessLight, StatusSuccess, "${KesFormatter.formatQty(product.stockQty)} left")
              }
              Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                Text(
                  text = label,
                  color = fg,
                  fontSize = 11.sp,
                  lineHeight = 13.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  softWrap = false,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
              }
            }

            Text(
              text = product.name,
              fontSize = 14.sp,
              lineHeight = 19.sp,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis
            )

            Text(
              text = "${product.unit} • ${product.sku}",
              fontSize = 11.sp,
              lineHeight = 14.sp,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = KesFormatter.formatCompact(product.sellingPriceKes),
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
              )

              Spacer(Modifier.width(8.dp))

              if (inCartQty > 0.0) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                      .size(34.dp)
                      .clickable { onAddToCart(product, -1.0) }
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(Icons.Default.Remove, contentDescription = "Decrease", modifier = Modifier.size(18.dp))
                    }
                  }
                  Text(
                    text = KesFormatter.formatQty(inCartQty),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                  )
                  Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                      .size(34.dp)
                      .clickable { onAddToCart(product, 1.0) }
                  ) {
                    Box(contentAlignment = Alignment.Center) {
                      Icon(
                        Icons.Default.Add,
                        contentDescription = "Increase",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                      )
                    }
                  }
                }
              } else {
                Button(
                  onClick = { onAddToCart(product, 1.0) },
                  enabled = !isOut,
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.heightIn(min = 34.dp)
                ) {
                  Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Add", fontSize = 13.sp, maxLines = 1, softWrap = false)
                }
              }
            }
          }
        }
      }
    }

    // Docked Order Ticket Bar: Pay Now | HOLD (<= 3h) | Charge to Room
    if (cart.isNotEmpty()) {
      Surface(
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            IconButton(
              onClick = onClearCart,
              enabled = !isCheckingOut,
              modifier = Modifier.size(34.dp)
            ) {
              Icon(Icons.Default.DeleteOutline, contentDescription = "Clear Ticket", tint = StatusDanger)
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "$activeTableLabel • ${KesFormatter.formatQty(cartCount)} items" +
                  if (kitchenItemCount > 0) " • KOT" else "",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = KesFormatter.format(cartSubtotal),
                fontSize = 16.sp,
                lineHeight = 20.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
              )
            }
          }

          if (liveSelectedRoom != null) {
            Button(
              onClick = { showRoomChargeConfirm = true },
              enabled = !isCheckingOut,
              colors = ButtonDefaults.buttonColors(containerColor = BarStationTeal),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.fillMaxWidth()
            ) {
              if (isCheckingOut) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(6.dp))
              } else {
                Icon(Icons.Default.Hotel, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
              }
              Text(
                "Charge to Room ${liveSelectedRoom.roomNumber} (${KesFormatter.formatCompact(cartSubtotal)})",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          } else {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              OutlinedButton(
                onClick = { showNewHoldSetupDialog = true },
                enabled = !isCheckingOut,
                border = BorderStroke(1.2.dp, StatusWarning),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Default.PauseCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("HOLD (≤3h)", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
              }
              Button(
                onClick = { showCheckoutDialog = true },
                enabled = !isCheckingOut,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1.25f)
              ) {
                if (isCheckingOut) {
                  CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                  Spacer(Modifier.width(6.dp))
                } else {
                  Icon(Icons.Default.ShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(5.dp))
                }
                Text("Pay Now", fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
              }
            }
          }
        }
      }
    }
  }

  // Custom Table Dialog
  if (showCustomTableDialog) {
    var draftTab by remember { mutableStateOf(customTableName) }
    AlertDialog(
      onDismissRequest = { showCustomTableDialog = false },
      title = { Text("Custom Table / Guest Tab") },
      text = {
        OutlinedTextField(
          value = draftTab,
          onValueChange = { draftTab = it },
          label = { Text("Tab or Table Name") },
          placeholder = { Text("e.g. Terrace 3 / Benson Tab") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )
      },
      confirmButton = {
        Button(onClick = {
          customTableName = draftTab.trim()
          showCustomTableDialog = false
        }) { Text("Set Tab") }
      },
      dismissButton = {
        TextButton(onClick = { showCustomTableDialog = false }) { Text("Cancel") }
      }
    )
  }

  // Charge Cart to Room Confirmation Dialog
  if (showRoomChargeConfirm && liveSelectedRoom != null && cart.isNotEmpty()) {
    val chargeIdempotencyKey = remember(liveSelectedRoom.bookingId, cart.size) { UUID.randomUUID().toString() }
    var roomOrderNotes by remember { mutableStateOf("") }
    var roomChargeError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
      onDismissRequest = { if (!isCheckingOut) showRoomChargeConfirm = false },
      title = {
        Text(
          "Charge to Room ${liveSelectedRoom.roomNumber}",
          fontWeight = FontWeight.Bold
        )
      },
      text = {
        Column(
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
          Surface(
            color = BarStationTealLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(
                "Guest: ${liveSelectedRoom.guestName} (ID: ${liveSelectedRoom.idNumber})",
                fontWeight = FontWeight.SemiBold,
                color = BarStationTeal,
                style = MaterialTheme.typography.bodyMedium
              )
              Text(
                "Adding ${KesFormatter.format(cartSubtotal)} to Room Folio (payable at check-out).",
                color = BarStationTeal,
                style = MaterialTheme.typography.bodySmall
              )
            }
          }
          cart.forEach { item ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                "${KesFormatter.formatQty(item.quantity)}x ${item.product.name}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
              Text(KesFormatter.formatCompact(item.lineTotalKes), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
          }
          OutlinedTextField(
            value = roomOrderNotes,
            onValueChange = { roomOrderNotes = it },
            label = { Text("Order / Kitchen Notes (optional)") },
            placeholder = { Text("e.g. Deliver to Room ${liveSelectedRoom.roomNumber}") },
            enabled = !isCheckingOut,
            modifier = Modifier.fillMaxWidth()
          )
          if (!roomChargeError.isNullOrBlank()) {
            Text(roomChargeError!!, color = StatusDanger, style = MaterialTheme.typography.bodySmall)
          }
        }
      },
      confirmButton = {
        Button(
          enabled = !isCheckingOut,
          colors = ButtonDefaults.buttonColors(containerColor = BarStationTeal),
          onClick = {
            roomChargeError = null
            onChargeCartToRoom(
              liveSelectedRoom.bookingId,
              roomOrderNotes.trim(),
              chargeIdempotencyKey,
              { showRoomChargeConfirm = false },
              { err -> roomChargeError = err }
            )
          }
        ) {
          if (isCheckingOut) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(6.dp))
          }
          Text("Confirm Room Charge")
        }
      },
      dismissButton = {
        TextButton(enabled = !isCheckingOut, onClick = { showRoomChargeConfirm = false }) { Text("Cancel") }
      }
    )
  }

  // Pay Now Checkout Dialog
  if (showCheckoutDialog && cart.isNotEmpty()) {
    val checkoutIdempotencyKey = remember(showCheckoutDialog) { UUID.randomUUID().toString() }
    var submitError by remember { mutableStateOf<String?>(null) }
    OrderCheckoutDialog(
      user = user,
      branch = branch,
      tableOrTab = activeTableLabel,
      cart = cart,
      subtotalKes = cartSubtotal,
      isSubmitting = isCheckingOut,
      serverError = submitError,
      onDismiss = { if (!isCheckingOut) showCheckoutDialog = false },
      onSwitchToHold = {
        showCheckoutDialog = false
        showNewHoldSetupDialog = true
      },
      onConfirm = { method, notes, ref, splitDetails, guestName, guestPhone, discount, paid, overridePin, overrideReason ->
        submitError = null
        onCheckout(
          method, activeTableLabel, notes, ref, splitDetails,
          guestName, guestPhone, discount, paid,
          overridePin, overrideReason,
          checkoutIdempotencyKey,
          { showCheckoutDialog = false },
          { err -> submitError = err }
        )
      }
    )
  }

  // HOLD Setup Dialog: Start a New HOLD Bill OR add current cart to an Existing HOLD Bill
  if (showNewHoldSetupDialog && cart.isNotEmpty()) {
    var guestName by remember { mutableStateOf("") }
    var guestPhone by remember { mutableStateOf("") }
    var holdNotes by remember { mutableStateOf("") }
    val activeHeld = remember(heldAndUnpaidBills, liveClockMillis) {
      heldAndUnpaidBills.filter {
        it.sale.status == SaleStatus.HELD &&
          (it.sale.holdExpiresAt == null || liveClockMillis < it.sale.holdExpiresAt)
      }
    }

    AlertDialog(
      onDismissRequest = { showNewHoldSetupDialog = false },
      title = { Text("Hold Bill (Max 3 Hours)", fontWeight = FontWeight.Bold) },
      text = {
        Column(
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
          Surface(
            color = StatusWarningLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              "Start a new HOLD bill for $activeTableLabel (${KesFormatter.format(cartSubtotal)}) or add these items to an existing HOLD bill. Supervisor Approval PIN is required every time.",
              style = MaterialTheme.typography.bodySmall,
              color = StatusWarning,
              modifier = Modifier.padding(10.dp)
            )
          }
          OutlinedTextField(
            value = guestName,
            onValueChange = { guestName = it },
            label = { Text("Customer Name (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
          OutlinedTextField(
            value = guestPhone,
            onValueChange = { guestPhone = it },
            label = { Text("Phone (optional)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
          OutlinedTextField(
            value = holdNotes,
            onValueChange = { holdNotes = it },
            label = { Text("Order / Kitchen Notes") },
            modifier = Modifier.fillMaxWidth()
          )
          if (activeHeld.isNotEmpty()) {
            HorizontalDivider()
            OutlinedButton(
              onClick = {
                showNewHoldSetupDialog = false
                showHeldBillsSheet = true
              },
              modifier = Modifier.fillMaxWidth()
            ) {
              Text("Or Add to Existing Held Bill (${activeHeld.size} active)")
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            pendingNewHoldGuestName = guestName.trim()
            pendingNewHoldGuestPhone = guestPhone.trim()
            pendingNewHoldNotes = holdNotes.trim()
            pendingNewHoldIdempotencyKey = UUID.randomUUID().toString()
            holdModalError = null
            showNewHoldSetupDialog = false
            showNewHoldPinDialog = true
          }
        ) {
          Text("Continue to Supervisor PIN")
        }
      },
      dismissButton = {
        TextButton(onClick = { showNewHoldSetupDialog = false }) { Text("Cancel") }
      }
    )
  }

  // Supervisor PIN Dialog for creating a NEW HOLD bill
  if (showNewHoldPinDialog && cart.isNotEmpty()) {
    SupervisorHoldPinDialog(
      title = "Supervisor Approval — New HOLD",
      actionSummary = "Open a 3-hour HOLD bill (${KesFormatter.formatQty(cartCount)} item(s))",
      tableOrTabLabel = activeTableLabel,
      customerName = pendingNewHoldGuestName,
      amountSummaryKes = cartSubtotal,
      confirmLabel = "Approve & Hold Bill",
      isSubmitting = isCheckingOut,
      errorMessage = holdModalError,
      onDismiss = {
        showNewHoldPinDialog = false
        holdModalError = null
      },
      onConfirm = { supervisorPin ->
        holdModalError = null
        onHoldNewBill(
          activeTableLabel,
          pendingNewHoldGuestName,
          pendingNewHoldGuestPhone,
          pendingNewHoldNotes,
          supervisorPin,
          pendingNewHoldIdempotencyKey,
          {
            showNewHoldPinDialog = false
            holdModalError = null
          },
          { err -> holdModalError = err }
        )
      }
    )
  }

  // Held & Unpaid Bills Sheet
  if (showHeldBillsSheet) {
    HeldBillsSheet(
      heldAndUnpaidBills = heldAndUnpaidBills,
      hasItemsInCurrentCart = cart.isNotEmpty(),
      currentCartTotalKes = cartSubtotal,
      nowMillis = liveClockMillis,
      onDismiss = { showHeldBillsSheet = false },
      onAddCurrentCartToHold = { bill ->
        showHeldBillsSheet = false
        holdModalError = null
        holdToAddCart = bill
      },
      onPayHeldBill = { bill ->
        showHeldBillsSheet = false
        holdModalError = null
        holdToPay = bill
      },
      onManagerUnlockAndPayUnpaid = { bill ->
        showHeldBillsSheet = false
        holdModalError = null
        unpaidToUnlock = bill
      },
      onRefreshExpiry = onRefreshHoldExpiry
    )
  }

  // Supervisor PIN Dialog for adding subsequent items to an existing HOLD bill
  holdToAddCart?.let { targetBill ->
    SupervisorHoldPinDialog(
      title = "Supervisor Approval — Add to HOLD",
      actionSummary = "Add ${KesFormatter.formatQty(cartCount)} new item(s) to ${targetBill.sale.receiptNo}",
      tableOrTabLabel = targetBill.sale.tableOrTab,
      customerName = targetBill.sale.customerName,
      amountSummaryKes = cartSubtotal,
      confirmLabel = "Approve Addition",
      isSubmitting = isCheckingOut,
      errorMessage = holdModalError,
      onDismiss = {
        holdToAddCart = null
        holdModalError = null
      },
      onConfirm = { supervisorPin ->
        holdModalError = null
        onAddCartToHold(
          targetBill.sale.id,
          "",
          supervisorPin,
          {
            holdToAddCart = null
            holdModalError = null
          },
          { err -> holdModalError = err }
        )
      }
    )
  }

  // Pay Active Held Bill Dialog
  holdToPay?.let { targetBill ->
    HoldSettlePaymentDialog(
      saleWithItems = targetBill,
      isSubmitting = isCheckingOut,
      errorMessage = holdModalError,
      onDismiss = {
        holdToPay = null
        holdModalError = null
      },
      onConfirm = { method, ref, amountPaid ->
        holdModalError = null
        onSettleHoldOrUnpaid(
          targetBill.sale.id,
          method,
          ref,
          amountPaid,
          null,
          "",
          {
            holdToPay = null
            holdModalError = null
          },
          { err -> holdModalError = err }
        )
      }
    )
  }

  // Manager-Only Unlock & Settle Dialog for Expired UNPAID (>3h) Bills
  unpaidToUnlock?.let { targetBill ->
    ManagerUnpaidSettleDialog(
      saleWithItems = targetBill,
      nowMillis = liveClockMillis,
      isSubmitting = isCheckingOut,
      errorMessage = holdModalError,
      onDismiss = {
        unpaidToUnlock = null
        holdModalError = null
      },
      onConfirm = { method, ref, amountPaid, managerPin, reason ->
        holdModalError = null
        onSettleHoldOrUnpaid(
          targetBill.sale.id,
          method,
          ref,
          amountPaid,
          managerPin,
          reason,
          {
            unpaidToUnlock = null
            holdModalError = null
          },
          { err -> holdModalError = err }
        )
      }
    )
  }
}

@Composable
private fun OrderCheckoutDialog(
  user: AuthenticatedUser,
  branch: BranchConfigEntity?,
  tableOrTab: String,
  cart: List<CartItem>,
  subtotalKes: Double,
  isSubmitting: Boolean,
  serverError: String?,
  onDismiss: () -> Unit,
  onSwitchToHold: () -> Unit,
  onConfirm: (
    paymentMethod: String,
    orderNotes: String,
    paymentRef: String,
    splitPaymentDetails: String,
    customerName: String,
    customerPhone: String,
    discountKes: Double,
    amountPaidKes: Double?,
    discountOverridePin: String?,
    discountOverrideReason: String
  ) -> Unit
) {
  val canDirectDiscount = AuthorizationGuard.hasPermission(user, Permission.APPLY_DISCOUNT)
  val needsDiscountOverride = AuthorizationGuard.requiresOverrideFor(user, Permission.APPLY_DISCOUNT)
  val hasKitchenItems = cart.any { it.product.station.equals(ProductStation.KITCHEN, ignoreCase = true) }

  var selectedMethod by remember { mutableStateOf(PaymentMethod.MPESA) }
  var orderNotes by remember { mutableStateOf("") }
  var paymentRef by remember { mutableStateOf("") }
  var splitDetails by remember { mutableStateOf("") }
  var customerName by remember { mutableStateOf("") }
  var customerPhone by remember { mutableStateOf("") }
  var discountInput by remember { mutableStateOf("") }
  var overridePin by remember { mutableStateOf("") }
  var amountPaidInput by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }

  val discountVal = (discountInput.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
  val totalDue = (subtotalKes - discountVal).coerceAtLeast(0.0)
  val paidVal = amountPaidInput.toDoubleOrNull()
  val changeKes = if (selectedMethod == PaymentMethod.CASH && paidVal != null && paidVal > totalDue) {
    paidVal - totalDue
  } else 0.0

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column {
        Text(
          "Pay Now — $tableOrTab",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          "Total Due: ${KesFormatter.format(totalDue)}",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          softWrap = false
        )
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        if (hasKitchenItems) {
          Surface(
            color = SenaMintContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              "Food items in this order will automatically route to the Kitchen Display (KDS).",
              style = MaterialTheme.typography.labelSmall,
              color = SenaGreenDeep,
              fontWeight = FontWeight.SemiBold,
              modifier = Modifier.padding(8.dp)
            )
          }
        }

        cart.forEach { item ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
          ) {
            Text(
              "${KesFormatter.formatQty(item.quantity)}x ${item.product.name}",
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.weight(1f),
              maxLines = 2,
              overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(
              KesFormatter.formatCompact(item.lineTotalKes),
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              softWrap = false
            )
          }
        }
        HorizontalDivider()

        OutlinedTextField(
          value = orderNotes,
          onValueChange = { orderNotes = it },
          label = { Text("Order / Kitchen Notes") },
          placeholder = { Text("e.g. Well done, extra kachumbari, ice cold") },
          enabled = !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )

        Text("Payment Method", style = MaterialTheme.typography.labelLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          items(PaymentMethod.ALL) { method ->
            FilterChip(
              selected = selectedMethod == method,
              enabled = !isSubmitting,
              onClick = { selectedMethod = method; errorText = null },
              label = { Text(PaymentMethod.displayLabel(method), maxLines = 1, softWrap = false) }
            )
          }
        }

        if (selectedMethod == PaymentMethod.MPESA) {
          val till = branch?.tillOrPaybill
          if (!till.isNullOrBlank()) {
            Text(
              "Venue M-Pesa Till/Paybill: $till",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary
            )
          }
          OutlinedTextField(
            value = paymentRef,
            onValueChange = { paymentRef = it.uppercase() },
            label = { Text("M-Pesa Code (e.g. SJL8K2...)") },
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
          )
        } else if (selectedMethod == PaymentMethod.CARD) {
          OutlinedTextField(
            value = paymentRef,
            onValueChange = { paymentRef = it },
            label = { Text("PDQ / Card Auth Ref") },
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
          )
        } else if (selectedMethod == PaymentMethod.SPLIT) {
          OutlinedTextField(
            value = splitDetails,
            onValueChange = { splitDetails = it },
            label = { Text("Split Breakdown *") },
            placeholder = { Text("e.g. Cash 1000 + M-Pesa 1500 (SJL8...)") },
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
          )
        }

        if (selectedMethod == PaymentMethod.CASH) {
          OutlinedTextField(
            value = amountPaidInput,
            onValueChange = { amountPaidInput = it },
            label = { Text("Cash Received (KES) — optional") },
            placeholder = { Text(KesFormatter.formatCompact(totalDue)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
          )
          if (changeKes > 0.0) {
            Text(
              "Change to give guest: ${KesFormatter.format(changeKes)}",
              style = MaterialTheme.typography.titleMedium,
              color = StatusSuccess,
              fontWeight = FontWeight.Bold
            )
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = customerName,
            onValueChange = { customerName = it },
            label = { Text("Guest Name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.weight(1f)
          )
          OutlinedTextField(
            value = customerPhone,
            onValueChange = { customerPhone = it },
            label = { Text("Phone", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.weight(1f)
          )
        }

        if (canDirectDiscount || needsDiscountOverride) {
          OutlinedTextField(
            value = discountInput,
            onValueChange = { discountInput = it; errorText = null },
            label = {
              Text(if (needsDiscountOverride) "Discount (KES — needs Supervisor PIN)" else "Discount (KES)")
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
          )
          if (discountVal > 0.0 && needsDiscountOverride) {
            OutlinedTextField(
              value = overridePin,
              onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) overridePin = it },
              label = { Text("Supervisor / Manager Override PIN *") },
              visualTransformation = PasswordVisualTransformation(),
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
              singleLine = true,
              enabled = !isSubmitting,
              modifier = Modifier.fillMaxWidth()
            )
          }
        }

        OutlinedButton(
          onClick = onSwitchToHold,
          enabled = !isSubmitting,
          border = BorderStroke(1.dp, StatusWarning),
          colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Default.PauseCircleOutline, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Or Hold Bill (≤3h • Supervisor PIN)", fontSize = 12.sp)
        }

        val displayErr = errorText ?: serverError
        if (!displayErr.isNullOrBlank()) {
          Text(displayErr, color = StatusDanger, style = MaterialTheme.typography.bodyMedium)
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !isSubmitting,
        onClick = {
          val err = when {
            discountVal > subtotalKes -> "Discount cannot exceed subtotal."
            discountVal > 0.0 && needsDiscountOverride && !PinHasher.isValidPinFormat(overridePin) ->
              "Enter a valid 4-6 digit Supervisor or Manager PIN to approve this discount."
            selectedMethod == PaymentMethod.SPLIT && splitDetails.isBlank() ->
              "Enter split payment details (e.g. Cash + M-Pesa amounts)."
            selectedMethod == PaymentMethod.CASH && paidVal != null && paidVal + 0.01 < totalDue ->
              "Cash received is less than ${KesFormatter.format(totalDue)}."
            else -> null
          }
          if (err != null) {
            errorText = err
          } else {
            onConfirm(
              selectedMethod,
              orderNotes.trim(),
              paymentRef.trim(),
              splitDetails.trim(),
              customerName.trim(),
              customerPhone.trim(),
              discountVal,
              paidVal,
              overridePin.takeIf { it.isNotBlank() },
              "Waiter discount for $tableOrTab"
            )
          }
        }
      ) {
        if (isSubmitting) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
          Spacer(Modifier.width(6.dp))
        }
        Text(if (hasKitchenItems) "Send KOT & Pay" else "Confirm & Print", maxLines = 1, softWrap = false)
      }
    },
    dismissButton = {
      TextButton(enabled = !isSubmitting, onClick = onDismiss) { Text("Cancel") }
    }
  )
}
