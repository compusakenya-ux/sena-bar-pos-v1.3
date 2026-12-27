package com.senabar.pos.ui.screens.rooms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Hotel
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senabar.pos.core.security.AuthenticatedUser
import com.senabar.pos.core.security.AuthorizationGuard
import com.senabar.pos.core.security.Permission
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.entity.RoomBookingEntity
import com.senabar.pos.data.local.entity.RoomEntity
import com.senabar.pos.data.local.entity.RoomStatus
import com.senabar.pos.data.local.entity.SaleItemEntity
import com.senabar.pos.domain.repository.RoomsRepository
import com.senabar.pos.ui.theme.SenaGreenPrimary
import com.senabar.pos.ui.theme.SenaMintContainer
import com.senabar.pos.ui.theme.SenaTealContainer
import com.senabar.pos.ui.theme.SenaTealSecondary
import com.senabar.pos.ui.theme.StatusDanger
import com.senabar.pos.ui.theme.StatusDangerLight
import com.senabar.pos.ui.theme.StatusSuccess
import com.senabar.pos.ui.theme.StatusSuccessLight
import com.senabar.pos.ui.theme.StatusWarning
import com.senabar.pos.ui.theme.StatusWarningLight
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneOffset

private enum class RoomsSubTab(val label: String) {
  BOOK_ROOM("Book Room"),
  ACTIVE_GUESTS("Active Guests"),
  FACILITY_ROOMS("Facility Rooms")
}

@Composable
fun RoomsScreen(
  user: AuthenticatedUser,
  rooms: List<RoomEntity>,
  activeBookings: List<RoomBookingEntity>,
  allBookings: List<RoomBookingEntity> = activeBookings,
  onCreateBooking: suspend (
    guestName: String,
    idNumber: String,
    roomId: String,
    checkInMillis: Long,
    checkOutMillis: Long,
    occupants: Int,
    pricePerNightKes: Double,
    notes: String
  ) -> Result<RoomBookingEntity>,
  onLoadFolioItems: suspend (bookingId: String) -> List<SaleItemEntity>,
  onOpenPosForRoom: (RoomBookingEntity) -> Unit,
  onCheckoutBooking: suspend (
    bookingId: String,
    paymentMethod: String,
    paymentRef: String,
    amountPaidKes: Double,
    notes: String
  ) -> Result<RoomBookingEntity>,
  onCancelBooking: suspend (
    bookingId: String,
    reason: String
  ) -> Result<RoomBookingEntity>,
  onSaveFacilityRoom: suspend (
    roomId: String?,
    roomNumber: String,
    roomName: String,
    briefDescription: String,
    roomType: String,
    maxOccupants: Int,
    pricePerNightKes: Double,
    status: String
  ) -> Result<RoomEntity>,
  modifier: Modifier = Modifier
) {
  val canBookRooms = AuthorizationGuard.hasPermission(user, Permission.BOOK_ROOMS)
  val canManageRooms = AuthorizationGuard.hasPermission(user, Permission.MANAGE_ROOMS)
  val canProcessPayment = AuthorizationGuard.hasPermission(user, Permission.PROCESS_PAYMENT)

  var selectedTab by remember { mutableStateOf(RoomsSubTab.BOOK_ROOM) }
  var folioTarget by remember { mutableStateOf<RoomBookingEntity?>(null) }
  var checkoutTarget by remember { mutableStateOf<RoomBookingEntity?>(null) }
  var cancelTarget by remember { mutableStateOf<RoomBookingEntity?>(null) }
  var showManageRoomDialog by remember { mutableStateOf(false) }
  var editRoomTarget by remember { mutableStateOf<RoomEntity?>(null) }

  val activeRooms = remember(rooms) { rooms.filter { it.isActive } }
  val totalRoomsCount = activeRooms.size
  val availableRoomsCount = activeRooms.count { it.status == RoomStatus.AVAILABLE }
  val occupiedRoomsCount = activeRooms.count { it.status == RoomStatus.OCCUPIED }

  Column(modifier = modifier.fillMaxSize()) {
    // Top Facility KPI Strip + Manage Rooms button
    Surface(
      color = MaterialTheme.colorScheme.surface,
      tonalElevation = 1.dp,
      modifier = Modifier.fillMaxWidth()
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          RoomKpiCard(
            label = "Total Rooms",
            value = totalRoomsCount.toString(),
            containerColor = SenaTealContainer,
            valueColor = SenaTealSecondary,
            modifier = Modifier.weight(1f)
          )
          RoomKpiCard(
            label = "Available",
            value = availableRoomsCount.toString(),
            containerColor = StatusSuccessLight,
            valueColor = StatusSuccess,
            modifier = Modifier.weight(1f)
          )
          RoomKpiCard(
            label = "Occupied",
            value = occupiedRoomsCount.toString(),
            containerColor = StatusWarningLight,
            valueColor = StatusWarning,
            modifier = Modifier.weight(1f)
          )
          if (canManageRooms) {
            OutlinedButton(
              onClick = {
                editRoomTarget = null
                showManageRoomDialog = true
              },
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
            ) {
              Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Manage Rooms", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
          }
        }

        // Clean 3-pill sub-navigation inside RoomsScreen
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          RoomsSubTab.entries.forEach { tab ->
            val selected = selectedTab == tab
            val badgeText = when (tab) {
              RoomsSubTab.BOOK_ROOM -> tab.label
              RoomsSubTab.ACTIVE_GUESTS -> "${tab.label} (${activeBookings.size})"
              RoomsSubTab.FACILITY_ROOMS -> "${tab.label} ($totalRoomsCount)"
            }
            Surface(
              color = if (selected) SenaGreenPrimary else MaterialTheme.colorScheme.surfaceVariant,
              contentColor = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
              shape = RoundedCornerShape(50),
              modifier = Modifier
                .weight(1f)
                .clickable { selectedTab = tab }
            ) {
              Text(
                text = badgeText,
                style = MaterialTheme.typography.labelLarge,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                  .padding(horizontal = 8.dp, vertical = 9.dp)
                  .fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
              )
            }
          }
        }
      }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

    when (selectedTab) {
      RoomsSubTab.BOOK_ROOM -> {
        BookRoomFormPane(
          rooms = activeRooms,
          totalRoomsCount = totalRoomsCount,
          availableRoomsCount = availableRoomsCount,
          occupiedRoomsCount = occupiedRoomsCount,
          canBookRooms = canBookRooms,
          onCreateBooking = onCreateBooking,
          onGoToActiveGuests = { selectedTab = RoomsSubTab.ACTIVE_GUESTS },
          modifier = Modifier.weight(1f)
        )
      }

      RoomsSubTab.ACTIVE_GUESTS -> {
        ActiveGuestsPane(
          activeBookings = activeBookings,
          totalCheckedOutCount = allBookings.count { it.status != "ACTIVE" },
          canProcessPayment = canProcessPayment,
          onViewFolio = { folioTarget = it },
          onOpenPosForRoom = onOpenPosForRoom,
          onCheckout = { checkoutTarget = it },
          onCancel = { cancelTarget = it },
          onBookNewRoom = { selectedTab = RoomsSubTab.BOOK_ROOM },
          modifier = Modifier.weight(1f)
        )
      }

      RoomsSubTab.FACILITY_ROOMS -> {
        FacilityRoomsPane(
          rooms = rooms,
          canManageRooms = canManageRooms,
          onAddRoom = {
            editRoomTarget = null
            showManageRoomDialog = true
          },
          onEditRoom = {
            editRoomTarget = it
            showManageRoomDialog = true
          },
          modifier = Modifier.weight(1f)
        )
      }
    }
  }

  folioTarget?.let { booking ->
    RoomFolioItemsDialog(
      booking = booking,
      onLoadFolioItems = onLoadFolioItems,
      onOpenPosForRoom = onOpenPosForRoom,
      onDismiss = { folioTarget = null }
    )
  }

  checkoutTarget?.let { booking ->
    RoomCheckoutDialog(
      booking = booking,
      onLoadFolioItems = onLoadFolioItems,
      onConfirmCheckout = { method, ref, paid, notes ->
        onCheckoutBooking(booking.bookingId, method, ref, paid, notes)
      },
      onDismiss = { checkoutTarget = null }
    )
  }

  cancelTarget?.let { booking ->
    CancelBookingDialog(
      booking = booking,
      isManager = user.isManager,
      onConfirmCancel = { reason ->
        onCancelBooking(booking.bookingId, reason)
      },
      onDismiss = { cancelTarget = null }
    )
  }

  if (showManageRoomDialog) {
    ManageRoomDialog(
      existingRoom = editRoomTarget,
      onSave = onSaveFacilityRoom,
      onDismiss = {
        showManageRoomDialog = false
        editRoomTarget = null
      }
    )
  }
}

@Composable
private fun RoomKpiCard(
  label: String,
  value: String,
  containerColor: Color,
  valueColor: Color,
  modifier: Modifier = Modifier
) {
  Surface(
    color = containerColor,
    shape = RoundedCornerShape(10.dp),
    modifier = modifier
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
      horizontalAlignment = Alignment.Start
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
      Text(
        text = value,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = valueColor
      )
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookRoomFormPane(
  rooms: List<RoomEntity>,
  totalRoomsCount: Int,
  availableRoomsCount: Int,
  occupiedRoomsCount: Int,
  canBookRooms: Boolean,
  onCreateBooking: suspend (
    guestName: String,
    idNumber: String,
    roomId: String,
    checkInMillis: Long,
    checkOutMillis: Long,
    occupants: Int,
    pricePerNightKes: Double,
    notes: String
  ) -> Result<RoomBookingEntity>,
  onGoToActiveGuests: () -> Unit,
  modifier: Modifier = Modifier
) {
  val scope = rememberCoroutineScope()
  val todayUtcMillis = remember {
    LocalDate.now(KesFormatter.KENYA_ZONE).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
  }
  val tomorrowUtcMillis = remember(todayUtcMillis) { todayUtcMillis + 86_400_000L }

  var guestName by remember { mutableStateOf("") }
  var idNumber by remember { mutableStateOf("") }
  var selectedRoomId by remember { mutableStateOf<String?>(null) }
  var roomDropdownExpanded by remember { mutableStateOf(false) }
  var checkInMillis by remember { mutableLongStateOf(todayUtcMillis) }
  var checkOutMillis by remember { mutableLongStateOf(tomorrowUtcMillis) }
  var showCheckInPicker by remember { mutableStateOf(false) }
  var showCheckOutPicker by remember { mutableStateOf(false) }
  var occupants by remember { mutableIntStateOf(1) }
  var pricePerNightText by remember { mutableStateOf("") }
  var notes by remember { mutableStateOf("") }

  var isSubmitting by remember { mutableStateOf(false) }
  var errorMessage by remember { mutableStateOf<String?>(null) }
  var confirmedBooking by remember { mutableStateOf<RoomBookingEntity?>(null) }

  val selectedRoom = remember(rooms, selectedRoomId) {
    rooms.firstOrNull { it.roomId == selectedRoomId && it.status == RoomStatus.AVAILABLE }
  }
  val nights = RoomsRepository.calculateNights(checkInMillis, checkOutMillis)
  val parsedPricePerNight = pricePerNightText.toDoubleOrNull() ?: 0.0
  val liveTotalKes = nights * parsedPricePerNight

  Column(
    modifier = modifier
      .fillMaxWidth()
      .verticalScroll(rememberScrollState())
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    if (confirmedBooking != null) {
      Surface(
        color = StatusSuccessLight,
        border = BorderStroke(1.dp, StatusSuccess),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusSuccess)
            Column {
              Text(
                text = "Room ${confirmedBooking!!.roomNumber} Booked!",
                style = MaterialTheme.typography.titleMedium,
                color = StatusSuccess
              )
              Text(
                text = "${confirmedBooking!!.guestName} • ${KesFormatter.format(confirmedBooking!!.roomTotalKes)}",
                style = MaterialTheme.typography.bodySmall
              )
            }
          }
          TextButton(onClick = onGoToActiveGuests) {
            Text("View Guests", fontWeight = FontWeight.Bold)
          }
        }
      }
    }

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      shape = RoundedCornerShape(14.dp),
      modifier = Modifier.fillMaxWidth()
    ) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
      ) {
        Text(
          text = "New Guest Room Booking",
          style = MaterialTheme.typography.titleLarge,
          color = SenaGreenPrimary
        )

        // 1. Guest Full Names
        OutlinedTextField(
          value = guestName,
          onValueChange = {
            guestName = it
            errorMessage = null
          },
          label = { Text("Guest Full Names *") },
          placeholder = { Text("e.g. Samuel Kamau Njoroge") },
          leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
          singleLine = true,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        )

        // 2. ID Number
        OutlinedTextField(
          value = idNumber,
          onValueChange = {
            idNumber = it
            errorMessage = null
          },
          label = { Text("ID Number (National ID / Passport) *") },
          placeholder = { Text("e.g. 34567890 or AK123456") },
          leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
          singleLine = true,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        )

        // 3. Room Number Dropdown pre-populated from facility rooms
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "Facility Availability: $totalRoomsCount Total • $availableRoomsCount Available • $occupiedRoomsCount Occupied",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          ExposedDropdownMenuBox(
            expanded = roomDropdownExpanded,
            onExpandedChange = { roomDropdownExpanded = !roomDropdownExpanded }
          ) {
            OutlinedTextField(
              value = selectedRoom?.let {
                "Room ${it.roomNumber} — ${it.roomName} (${KesFormatter.formatCompact(it.pricePerNightKes)}/night)"
              } ?: "",
              onValueChange = {},
              readOnly = true,
              label = { Text("Room Number *") },
              placeholder = { Text("Select an available facility room") },
              leadingIcon = { Icon(Icons.Default.Bed, contentDescription = null) },
              trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = roomDropdownExpanded) },
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
            )

            ExposedDropdownMenu(
              expanded = roomDropdownExpanded,
              onDismissRequest = { roomDropdownExpanded = false }
            ) {
              if (rooms.isEmpty()) {
                DropdownMenuItem(
                  text = { Text("No facility rooms configured yet.") },
                  enabled = false,
                  onClick = {}
                )
              } else {
                rooms.forEach { room ->
                  val isSelectable = room.status == RoomStatus.AVAILABLE && room.isActive
                  DropdownMenuItem(
                    enabled = isSelectable,
                    onClick = {
                      selectedRoomId = room.roomId
                      pricePerNightText = if (room.pricePerNightKes % 1.0 == 0.0) {
                        room.pricePerNightKes.toLong().toString()
                      } else {
                        room.pricePerNightKes.toString()
                      }
                      if (occupants > room.maxOccupants) {
                        occupants = room.maxOccupants
                      }
                      roomDropdownExpanded = false
                      errorMessage = null
                    },
                    text = {
                      Column(
                        modifier = Modifier
                          .fillMaxWidth()
                          .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                      ) {
                        Row(
                          modifier = Modifier.fillMaxWidth(),
                          horizontalArrangement = Arrangement.SpaceBetween,
                          verticalAlignment = Alignment.CenterVertically
                        ) {
                          Text(
                            text = "Room ${room.roomNumber} • ${room.roomName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSelectable) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.weight(1f)
                          )
                          Spacer(Modifier.width(6.dp))
                          RoomStatusBadge(room.status)
                        }
                        if (room.briefDescription.isNotBlank()) {
                          Text(
                            text = room.briefDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                          )
                        }
                        Text(
                          text = "${room.roomType} • Max ${room.maxOccupants} guest${if (room.maxOccupants == 1) "" else "s"} • ${KesFormatter.formatCompact(room.pricePerNightKes)}/night",
                          style = MaterialTheme.typography.labelSmall,
                          color = if (isSelectable) SenaGreenPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                      }
                    }
                  )
                  HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                }
              }
            }
          }

          if (selectedRoom != null) {
            Surface(
              color = SenaMintContainer.copy(alpha = 0.65f),
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp)
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
              ) {
                Text(
                  text = "${selectedRoom.roomType} • Max ${selectedRoom.maxOccupants} occupant${if (selectedRoom.maxOccupants == 1) "" else "s"}",
                  style = MaterialTheme.typography.labelLarge,
                  color = SenaGreenPrimary
                )
                if (selectedRoom.briefDescription.isNotBlank()) {
                  Text(
                    text = selectedRoom.briefDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                  )
                }
              }
            }
          }
        }

        // 4. Booking Dates from Calendar Menu (Check-in & Check-out + auto-computed Nights)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text("Booking Dates", style = MaterialTheme.typography.labelLarge)
            Surface(
              color = SenaTealContainer,
              shape = RoundedCornerShape(50)
            ) {
              Text(
                text = "$nights Night${if (nights == 1) "" else "s"}",
                color = SenaTealSecondary,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            OutlinedButton(
              onClick = { showCheckInPicker = true },
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
            ) {
              Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Column(horizontalAlignment = Alignment.Start) {
                Text("Check-in", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  text = KesFormatter.displayDate(KesFormatter.dateKeyFor(checkInMillis)),
                  fontSize = 12.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }

            OutlinedButton(
              onClick = { showCheckOutPicker = true },
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier.weight(1f),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp)
            ) {
              Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Column(horizontalAlignment = Alignment.Start) {
                Text("Check-out", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                  text = KesFormatter.displayDate(KesFormatter.dateKeyFor(checkOutMillis)),
                  fontSize = 12.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
            }
          }
        }

        // 5. Number of Occupants stepper with capacity indicator
        val maxCapacity = selectedRoom?.maxOccupants ?: 4
        Surface(
          color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              Icon(Icons.Default.Groups, contentDescription = null, tint = SenaGreenPrimary)
              Column {
                Text("Number of Occupants", style = MaterialTheme.typography.labelLarge)
                Text(
                  text = if (selectedRoom != null) {
                    "Room capacity: max ${selectedRoom.maxOccupants} guest${if (selectedRoom.maxOccupants == 1) "" else "s"}"
                  } else {
                    "Select a room to confirm capacity"
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              IconButton(
                onClick = { if (occupants > 1) occupants-- },
                enabled = occupants > 1
              ) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease occupants")
              }
              Text(
                text = "$occupants",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 8.dp)
              )
              IconButton(
                onClick = { if (occupants < maxCapacity) occupants++ },
                enabled = occupants < maxCapacity
              ) {
                Icon(Icons.Default.Add, contentDescription = "Increase occupants")
              }
            }
          }
        }

        // 6. Price per Night (KES) & Live Total (KES)
        OutlinedTextField(
          value = pricePerNightText,
          onValueChange = {
            pricePerNightText = it.filter { ch -> ch.isDigit() || ch == '.' }
            errorMessage = null
          },
          label = { Text("Price per Night (KES) *") },
          placeholder = { Text("Auto-filled when room is selected") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Booking Notes / Special Requests (Optional)") },
          singleLine = true,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        )

        Surface(
          color = SenaMintContainer,
          shape = RoundedCornerShape(12.dp),
          border = BorderStroke(1.dp, SenaGreenPrimary.copy(alpha = 0.35f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Column {
              Text(
                text = "Room Stay Total",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              Text(
                text = "$nights night${if (nights == 1) "" else "s"} × ${KesFormatter.formatCompact(parsedPricePerNight)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            Text(
              text = KesFormatter.format(liveTotalKes),
              style = MaterialTheme.typography.headlineSmall,
              fontWeight = FontWeight.Bold,
              color = SenaGreenPrimary
            )
          }
        }

        if (errorMessage != null) {
          Surface(
            color = StatusDangerLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = errorMessage!!,
              color = StatusDanger,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(10.dp)
            )
          }
        }

        // 7. Confirm Booking button with in-flight submitting guard
        Button(
          enabled = canBookRooms && !isSubmitting,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
          onClick = {
            if (isSubmitting) return@Button
            val room = selectedRoom
            if (guestName.trim().isBlank()) {
              errorMessage = "Please enter the guest's full names."
              return@Button
            }
            if (idNumber.trim().isBlank()) {
              errorMessage = "Please enter the guest's National ID or Passport number."
              return@Button
            }
            if (room == null) {
              errorMessage = "Please select an available room."
              return@Button
            }
            if (checkOutMillis <= checkInMillis) {
              errorMessage = "Check-out date must be after check-in date."
              return@Button
            }
            if (parsedPricePerNight <= 0.0) {
              errorMessage = "Enter a valid positive price per night in KES."
              return@Button
            }

            isSubmitting = true
            errorMessage = null
            confirmedBooking = null
            scope.launch {
              val result = onCreateBooking(
                guestName.trim(),
                idNumber.trim(),
                room.roomId,
                checkInMillis,
                checkOutMillis,
                occupants,
                parsedPricePerNight,
                notes.trim()
              )
              isSubmitting = false
              result.onSuccess { booking ->
                confirmedBooking = booking
                guestName = ""
                idNumber = ""
                selectedRoomId = null
                occupants = 1
                pricePerNightText = ""
                notes = ""
                checkInMillis = todayUtcMillis
                checkOutMillis = tomorrowUtcMillis
              }.onFailure { ex ->
                errorMessage = ex.message ?: "Unable to confirm booking."
              }
            }
          }
        ) {
          if (isSubmitting) {
            CircularProgressIndicator(
              modifier = Modifier.size(18.dp),
              strokeWidth = 2.dp,
              color = Color.White
            )
            Spacer(Modifier.width(8.dp))
            Text("Confirming Booking...", fontWeight = FontWeight.SemiBold)
          } else {
            Icon(Icons.Default.Hotel, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Confirm Booking", fontWeight = FontWeight.Bold)
          }
        }
      }
    }
  }

  if (showCheckInPicker) {
    RoomDatePickerDialog(
      title = "Select Check-in Date",
      initialDateMillis = checkInMillis,
      onConfirm = { picked ->
        checkInMillis = picked
        if (checkOutMillis <= picked) {
          checkOutMillis = picked + 86_400_000L
        }
        errorMessage = null
      },
      onDismiss = { showCheckInPicker = false }
    )
  }

  if (showCheckOutPicker) {
    RoomDatePickerDialog(
      title = "Select Check-out Date",
      initialDateMillis = checkOutMillis,
      onConfirm = { picked ->
        if (picked <= checkInMillis) {
          checkOutMillis = checkInMillis + 86_400_000L
          errorMessage = "Check-out date adjusted to at least 1 night after check-in."
        } else {
          checkOutMillis = picked
          errorMessage = null
        }
      },
      onDismiss = { showCheckOutPicker = false }
    )
  }
}

@Composable
private fun ActiveGuestsPane(
  activeBookings: List<RoomBookingEntity>,
  totalCheckedOutCount: Int,
  canProcessPayment: Boolean,
  onViewFolio: (RoomBookingEntity) -> Unit,
  onOpenPosForRoom: (RoomBookingEntity) -> Unit,
  onCheckout: (RoomBookingEntity) -> Unit,
  onCancel: (RoomBookingEntity) -> Unit,
  onBookNewRoom: () -> Unit,
  modifier: Modifier = Modifier
) {
  if (activeBookings.isEmpty()) {
    Column(
      modifier = modifier
        .fillMaxWidth()
        .padding(24.dp),
      verticalArrangement = Arrangement.Center,
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Icon(
        Icons.Default.Hotel,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(48.dp)
      )
      Spacer(Modifier.height(10.dp))
      Text(
        text = "No Active Checked-In Guests",
        style = MaterialTheme.typography.titleLarge
      )
      Text(
        text = if (totalCheckedOutCount > 0) {
          "All previous stays ($totalCheckedOutCount) have been checked out or closed."
        } else {
          "Book an available facility room to check in a guest and accrue Bar & Kitchen bills."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
      )
      Button(onClick = onBookNewRoom, shape = RoundedCornerShape(10.dp)) {
        Text("Book a Room")
      }
    }
    return
  }

  LazyColumn(
    modifier = modifier.fillMaxWidth(),
    contentPadding = PaddingValues(12.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    items(activeBookings, key = { it.bookingId }) { booking ->
      ActiveGuestCard(
        booking = booking,
        canProcessPayment = canProcessPayment,
        onViewFolio = { onViewFolio(booking) },
        onOpenPosForRoom = { onOpenPosForRoom(booking) },
        onCheckout = { onCheckout(booking) },
        onCancel = { onCancel(booking) }
      )
    }
  }
}

@Composable
private fun ActiveGuestCard(
  booking: RoomBookingEntity,
  canProcessPayment: Boolean,
  onViewFolio: () -> Unit,
  onOpenPosForRoom: () -> Unit,
  onCheckout: () -> Unit,
  onCancel: () -> Unit
) {
  val checkInLabel = KesFormatter.displayDate(KesFormatter.dateKeyFor(booking.checkInMillis))
  val checkOutLabel = KesFormatter.displayDate(KesFormatter.dateKeyFor(booking.checkOutMillis))

  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      // Header: Room # badge + Guest Name + Cancel link
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.weight(1f)
        ) {
          Surface(
            color = SenaGreenPrimary,
            shape = RoundedCornerShape(8.dp)
          ) {
            Text(
              text = "Room ${booking.roomNumber}",
              color = Color.White,
              style = MaterialTheme.typography.labelLarge,
              modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
            )
          }
          Column {
            Text(
              text = booking.guestName,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = "ID: ${booking.idNumber} • ${booking.occupants} occupant${if (booking.occupants == 1) "" else "s"}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }
        TextButton(
          onClick = onCancel,
          contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
          Text("Cancel", color = StatusDanger, fontSize = 12.sp)
        }
      }

      // Dates & Nights
      Text(
        text = "$checkInLabel → $checkOutLabel (${booking.nights} night${if (booking.nights == 1) "" else "s"} @ ${KesFormatter.formatCompact(booking.pricePerNightKes)}/night)",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )

      // Financial Breakdown (Accrued Bar & Kitchen row tappable to inspect itemized orders)
      Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(
          modifier = Modifier.padding(10.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text("Room Total", style = MaterialTheme.typography.bodyMedium)
            Text(
              KesFormatter.format(booking.roomTotalKes),
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold
            )
          }

          Surface(
            color = SenaTealContainer.copy(alpha = 0.6f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
              .fillMaxWidth()
              .clickable(onClick = onViewFolio)
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Icon(
                  Icons.AutoMirrored.Filled.ReceiptLong,
                  contentDescription = null,
                  tint = SenaTealSecondary,
                  modifier = Modifier.size(16.dp)
                )
                Column {
                  Text(
                    text = "Accrued Bar & Kitchen Bills",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = SenaTealSecondary
                  )
                  Text(
                    text = "Tap to view itemized orders",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
              Text(
                text = KesFormatter.format(booking.accruedBarKitchenKes),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = SenaTealSecondary
              )
            }
          }

          HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
          ) {
            Text(
              text = "Grand Total",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold
            )
            Text(
              text = KesFormatter.format(booking.grandTotalKes),
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold,
              color = SenaGreenPrimary
            )
          }
        }
      }

      // Action buttons: Add Bar/Kitchen Order + Check Out & Settle
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedButton(
          onClick = onOpenPosForRoom,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.weight(1f),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
        ) {
          Icon(Icons.Default.RestaurantMenu, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Add Bar/Kitchen Order", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        Button(
          enabled = canProcessPayment,
          onClick = onCheckout,
          shape = RoundedCornerShape(10.dp),
          colors = ButtonDefaults.buttonColors(containerColor = SenaGreenPrimary),
          modifier = Modifier.weight(1f),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)
        ) {
          Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Check Out & Settle", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
      }
    }
  }
}

@Composable
private fun FacilityRoomsPane(
  rooms: List<RoomEntity>,
  canManageRooms: Boolean,
  onAddRoom: () -> Unit,
  onEditRoom: (RoomEntity) -> Unit,
  modifier: Modifier = Modifier
) {
  var statusFilter by remember { mutableStateOf("ALL") }

  val filtered = remember(rooms, statusFilter) {
    if (statusFilter == "ALL") rooms
    else rooms.filter { it.status.equals(statusFilter, ignoreCase = true) }
  }

  Column(modifier = modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .background(MaterialTheme.colorScheme.surface)
        .padding(horizontal = 12.dp, vertical = 8.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically
    ) {
      LazyRow(
        modifier = Modifier.weight(1f),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        item {
          FilterChip(
            selected = statusFilter == "ALL",
            onClick = { statusFilter = "ALL" },
            label = { Text("All (${rooms.size})") }
          )
        }
        item {
          FilterChip(
            selected = statusFilter == RoomStatus.AVAILABLE,
            onClick = { statusFilter = RoomStatus.AVAILABLE },
            label = { Text("Available (${rooms.count { it.status == RoomStatus.AVAILABLE }})") }
          )
        }
        item {
          FilterChip(
            selected = statusFilter == RoomStatus.OCCUPIED,
            onClick = { statusFilter = RoomStatus.OCCUPIED },
            label = { Text("Occupied (${rooms.count { it.status == RoomStatus.OCCUPIED }})") }
          )
        }
        item {
          FilterChip(
            selected = statusFilter == RoomStatus.MAINTENANCE,
            onClick = { statusFilter = RoomStatus.MAINTENANCE },
            label = { Text("Maintenance (${rooms.count { it.status == RoomStatus.MAINTENANCE }})") }
          )
        }
      }

      if (canManageRooms) {
        Spacer(Modifier.width(8.dp))
        Button(
          onClick = onAddRoom,
          shape = RoundedCornerShape(10.dp),
          contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        ) {
          Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Room", maxLines = 1, softWrap = false)
        }
      }
    }

    LazyColumn(
      modifier = Modifier.weight(1f),
      contentPadding = PaddingValues(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      items(filtered, key = { it.roomId }) { room ->
        Card(
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
              ) {
                Text(
                  text = "Room ${room.roomNumber}",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = SenaGreenPrimary
                )
                RoomStatusBadge(room.status)
              }
              Text(
                text = "${KesFormatter.formatCompact(room.pricePerNightKes)} / night",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
              )
            }

            Text(
              text = "${room.roomName} • ${room.roomType}",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold
            )

            if (room.briefDescription.isNotBlank()) {
              Text(
                text = room.briefDescription,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                text = "Capacity: up to ${room.maxOccupants} occupant${if (room.maxOccupants == 1) "" else "s"}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
              if (canManageRooms) {
                TextButton(
                  onClick = { onEditRoom(room) },
                  contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                  Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Edit Room", fontSize = 12.sp)
                }
              }
            }
          }
        }
      }
    }
  }
}
