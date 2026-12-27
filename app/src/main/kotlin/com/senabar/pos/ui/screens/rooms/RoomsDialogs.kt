package com.senabar.pos.ui.screens.rooms

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.RoomCatalogSeed
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.data.local.entity.ProductStation
import com.senabar.pos.data.local.entity.RoomBookingEntity
import com.senabar.pos.data.local.entity.RoomEntity
import com.senabar.pos.data.local.entity.RoomStatus
import com.senabar.pos.data.local.entity.SaleItemEntity
import com.senabar.pos.ui.theme.BarStationTeal
import com.senabar.pos.ui.theme.BarStationTealLight
import com.senabar.pos.ui.theme.KitchenStationForest
import com.senabar.pos.ui.theme.KitchenStationForestLight
import com.senabar.pos.ui.theme.SenaGreenPrimary
import com.senabar.pos.ui.theme.SenaMintContainer
import com.senabar.pos.ui.theme.StatusDanger
import com.senabar.pos.ui.theme.StatusDangerLight
import com.senabar.pos.ui.theme.StatusSuccess
import com.senabar.pos.ui.theme.StatusSuccessLight
import com.senabar.pos.ui.theme.StatusWarning
import com.senabar.pos.ui.theme.StatusWarningLight
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomDatePickerDialog(
  title: String,
  initialDateMillis: Long,
  onConfirm: (Long) -> Unit,
  onDismiss: () -> Unit
) {
  val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialDateMillis)

  DatePickerDialog(
    onDismissRequest = onDismiss,
    confirmButton = {
      TextButton(
        onClick = {
          datePickerState.selectedDateMillis?.let(onConfirm)
          onDismiss()
        }
      ) {
        Text("Select Date", fontWeight = FontWeight.SemiBold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    }
  ) {
    DatePicker(
      state = datePickerState,
      title = {
        Text(
          text = title,
          style = MaterialTheme.typography.titleMedium,
          modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)
        )
      }
    )
  }
}

@Composable
fun RoomFolioItemsDialog(
  booking: RoomBookingEntity,
  onLoadFolioItems: suspend (String) -> List<SaleItemEntity>,
  onOpenPosForRoom: (RoomBookingEntity) -> Unit,
  onDismiss: () -> Unit
) {
  var items by remember(booking.bookingId) { mutableStateOf<List<SaleItemEntity>>(emptyList()) }
  var isLoading by remember(booking.bookingId) { mutableStateOf(true) }

  LaunchedEffect(booking.bookingId, booking.accruedBarKitchenKes) {
    isLoading = true
    items = runCatching { onLoadFolioItems(booking.bookingId) }.getOrDefault(emptyList())
    isLoading = false
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Column {
        Text(
          text = "Room ${booking.roomNumber} — Bar & Kitchen Folio",
          style = MaterialTheme.typography.titleLarge
        )
        Text(
          text = "${booking.guestName} • ID ${booking.idNumber}",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        if (isLoading) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
          ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(10.dp))
            Text("Loading room orders...", style = MaterialTheme.typography.bodyMedium)
          }
        } else if (items.isEmpty()) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = "No Bar or Kitchen orders charged to Room ${booking.roomNumber} yet.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(12.dp)
            )
          }
        } else {
          items.forEach { item ->
            val isKitchen = item.station.equals(ProductStation.KITCHEN, ignoreCase = true)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                  Surface(
                    color = if (isKitchen) KitchenStationForestLight else BarStationTealLight,
                    shape = RoundedCornerShape(4.dp)
                  ) {
                    Text(
                      text = if (isKitchen) "KITCHEN" else "BAR",
                      color = if (isKitchen) KitchenStationForest else BarStationTeal,
                      fontSize = 10.sp,
                      fontWeight = FontWeight.Bold,
                      modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                  }
                  Text(
                    text = item.productName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                  )
                }
                Text(
                  text = "${KesFormatter.formatQty(item.quantity)} ${item.unit} × ${KesFormatter.formatCompact(item.unitPriceKes)}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              Text(
                text = KesFormatter.format(item.lineTotalKes),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold
              )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
          }
        }

        Spacer(Modifier.height(4.dp))
        Surface(
          color = SenaMintContainer,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            FolioSummaryLine("Room Charges (${booking.nights} night${if (booking.nights == 1) "" else "s"})", booking.roomTotalKes)
            FolioSummaryLine("Accrued Bar & Kitchen", booking.accruedBarKitchenKes)
            HorizontalDivider(color = SenaGreenPrimary.copy(alpha = 0.3f))
            FolioSummaryLine("Grand Total Due", booking.grandTotalKes, bold = true)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onDismiss()
          onOpenPosForRoom(booking)
        }
      ) {
        Icon(Icons.Default.RestaurantMenu, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Add Bar/Kitchen Order")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Close")
      }
    }
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoomCheckoutDialog(
  booking: RoomBookingEntity,
  onLoadFolioItems: suspend (String) -> List<SaleItemEntity>,
  onConfirmCheckout: suspend (
    paymentMethod: String,
    paymentRef: String,
    amountPaidKes: Double,
    notes: String
  ) -> Result<RoomBookingEntity>,
  onDismiss: () -> Unit
) {
  val scope = rememberCoroutineScope()
  var paymentMethod by remember { mutableStateOf(PaymentMethod.MPESA) }
  var paymentRef by remember { mutableStateOf("") }
  var amountPaidText by remember(booking.grandTotalKes) {
    mutableStateOf(
      if (booking.grandTotalKes % 1.0 == 0.0) booking.grandTotalKes.toLong().toString()
      else booking.grandTotalKes.toString()
    )
  }
  var notes by remember { mutableStateOf("") }
  var folioItems by remember(booking.bookingId) { mutableStateOf<List<SaleItemEntity>>(emptyList()) }
  var isSubmitting by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(booking.bookingId) {
    folioItems = runCatching { onLoadFolioItems(booking.bookingId) }.getOrDefault(emptyList())
  }

  val amountPaid = amountPaidText.toDoubleOrNull() ?: 0.0
  val changeDue = (amountPaid - booking.grandTotalKes).coerceAtLeast(0.0)
  val isAmountSufficient = amountPaid + 0.01 >= booking.grandTotalKes

  AlertDialog(
    onDismissRequest = { if (!isSubmitting) onDismiss() },
    title = {
      Column {
        Text("Check Out & Settle — Room ${booking.roomNumber}", style = MaterialTheme.typography.titleLarge)
        Text(
          text = "${booking.guestName} • ${booking.nights} night${if (booking.nights == 1) "" else "s"}",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant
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
        Surface(
          color = SenaMintContainer,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            FolioSummaryLine("Room Total (${booking.nights} × ${KesFormatter.formatCompact(booking.pricePerNightKes)})", booking.roomTotalKes)
            FolioSummaryLine("Accrued Bar & Kitchen (${folioItems.size} item${if (folioItems.size == 1) "" else "s"})", booking.accruedBarKitchenKes)
            HorizontalDivider(color = SenaGreenPrimary.copy(alpha = 0.3f))
            FolioSummaryLine("Grand Total to Settle", booking.grandTotalKes, bold = true)
          }
        }

        Text("Payment Method", style = MaterialTheme.typography.labelLarge)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          PaymentMethod.ALL.forEach { method ->
            FilterChip(
              selected = paymentMethod == method,
              onClick = { paymentMethod = method },
              label = { Text(PaymentMethod.displayLabel(method)) }
            )
          }
        }

        OutlinedTextField(
          value = amountPaidText,
          onValueChange = {
            amountPaidText = it.filter { ch -> ch.isDigit() || ch == '.' }
            errorText = null
          },
          label = { Text("Amount Paid (KES) *") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          supportingText = {
            if (!isAmountSufficient) {
              Text(
                "Minimum required: ${KesFormatter.format(booking.grandTotalKes)}",
                color = StatusDanger
              )
            } else if (changeDue > 0.0) {
              Text(
                "Change due: ${KesFormatter.format(changeDue)}",
                color = StatusSuccess,
                fontWeight = FontWeight.SemiBold
              )
            }
          },
          modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
          value = paymentRef,
          onValueChange = { paymentRef = it },
          label = {
            Text(
              when (paymentMethod) {
                PaymentMethod.MPESA -> "M-Pesa Transaction Code"
                PaymentMethod.CARD -> "Card / PDQ Reference"
                PaymentMethod.SPLIT -> "Split Breakdown (e.g. Cash + M-Pesa)"
                else -> "Receipt / Reference (Optional)"
              }
            )
          },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
          value = notes,
          onValueChange = { notes = it },
          label = { Text("Checkout Notes (Optional)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )

        if (errorText != null) {
          Surface(
            color = StatusDangerLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = errorText!!,
              color = StatusDanger,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(10.dp)
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !isSubmitting && isAmountSufficient,
        onClick = {
          if (isSubmitting) return@Button
          isSubmitting = true
          errorText = null
          scope.launch {
            val result = onConfirmCheckout(paymentMethod, paymentRef.trim(), amountPaid, notes.trim())
            isSubmitting = false
            result.onSuccess {
              onDismiss()
            }.onFailure { ex ->
              errorText = ex.message ?: "Unable to settle booking."
            }
          }
        }
      ) {
        if (isSubmitting) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary
          )
          Spacer(Modifier.width(8.dp))
          Text("Settling...")
        } else {
          Text("Confirm Checkout")
        }
      }
    },
    dismissButton = {
      TextButton(enabled = !isSubmitting, onClick = onDismiss) {
        Text("Cancel")
      }
    }
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManageRoomDialog(
  existingRoom: RoomEntity?,
  onSave: suspend (
    roomId: String?,
    roomNumber: String,
    roomName: String,
    briefDescription: String,
    roomType: String,
    maxOccupants: Int,
    pricePerNightKes: Double,
    status: String
  ) -> Result<RoomEntity>,
  onDismiss: () -> Unit
) {
  val scope = rememberCoroutineScope()
  var roomNumber by remember(existingRoom) { mutableStateOf(existingRoom?.roomNumber.orEmpty()) }
  var roomName by remember(existingRoom) { mutableStateOf(existingRoom?.roomName.orEmpty()) }
  var briefDescription by remember(existingRoom) { mutableStateOf(existingRoom?.briefDescription.orEmpty()) }
  var roomType by remember(existingRoom) { mutableStateOf(existingRoom?.roomType ?: RoomCatalogSeed.ROOM_TYPES.first()) }
  var maxOccupants by remember(existingRoom) { mutableIntStateOf(existingRoom?.maxOccupants ?: 2) }
  var priceText by remember(existingRoom) {
    val price = existingRoom?.pricePerNightKes
    mutableStateOf(
      when {
        price == null -> "5000"
        price % 1.0 == 0.0 -> price.toLong().toString()
        else -> price.toString()
      }
    )
  }
  var status by remember(existingRoom) { mutableStateOf(existingRoom?.status ?: RoomStatus.AVAILABLE) }
  var isSubmitting by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  val isCurrentlyOccupied = existingRoom?.status == RoomStatus.OCCUPIED

  AlertDialog(
    onDismissRequest = { if (!isSubmitting) onDismiss() },
    title = {
      Text(
        text = if (existingRoom == null) "Add Facility Room" else "Edit Room ${existingRoom.roomNumber}",
        style = MaterialTheme.typography.titleLarge
      )
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          OutlinedTextField(
            value = roomNumber,
            onValueChange = {
              roomNumber = it
              errorText = null
            },
            label = { Text("Room # *") },
            placeholder = { Text("e.g. 105") },
            singleLine = true,
            modifier = Modifier.weight(0.4f)
          )
          OutlinedTextField(
            value = priceText,
            onValueChange = {
              priceText = it.filter { ch -> ch.isDigit() || ch == '.' }
              errorText = null
            },
            label = { Text("Rate / Night (KES) *") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(0.6f)
          )
        }

        OutlinedTextField(
          value = roomName,
          onValueChange = { roomName = it },
          label = { Text("Room Name") },
          placeholder = { Text("e.g. Acacia Deluxe Double") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
          value = briefDescription,
          onValueChange = { briefDescription = it },
          label = { Text("Brief Description") },
          placeholder = { Text("Bed type, balcony, Wi-Fi, amenities...") },
          minLines = 2,
          maxLines = 3,
          modifier = Modifier.fillMaxWidth()
        )

        Text("Room Type", style = MaterialTheme.typography.labelLarge)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          RoomCatalogSeed.ROOM_TYPES.forEach { typeOption ->
            FilterChip(
              selected = roomType == typeOption,
              onClick = { roomType = typeOption },
              label = { Text(typeOption, fontSize = 12.sp) }
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically
        ) {
          Text("Max Occupants", style = MaterialTheme.typography.labelLarge)
          Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
              onClick = { if (maxOccupants > 1) maxOccupants-- },
              enabled = maxOccupants > 1
            ) {
              Icon(Icons.Default.Remove, contentDescription = "Decrease max occupants")
            }
            Text(
              text = "$maxOccupants",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 8.dp)
            )
            IconButton(
              onClick = { if (maxOccupants < 12) maxOccupants++ },
              enabled = maxOccupants < 12
            ) {
              Icon(Icons.Default.Add, contentDescription = "Increase max occupants")
            }
          }
        }

        Text("Room Status", style = MaterialTheme.typography.labelLarge)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
          RoomStatus.ALL.forEach { statusOption ->
            val selectable = !isCurrentlyOccupied || statusOption == RoomStatus.OCCUPIED
            FilterChip(
              selected = status == statusOption,
              enabled = selectable,
              onClick = { status = statusOption },
              label = { Text(RoomStatus.displayLabel(statusOption)) }
            )
          }
        }
        if (isCurrentlyOccupied) {
          Text(
            text = "Room is currently occupied. Check out the active guest to release it.",
            style = MaterialTheme.typography.bodySmall,
            color = StatusWarning
          )
        }

        if (errorText != null) {
          Surface(
            color = StatusDangerLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = errorText!!,
              color = StatusDanger,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(10.dp)
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !isSubmitting,
        onClick = {
          if (isSubmitting) return@Button
          val parsedPrice = priceText.toDoubleOrNull()
          if (roomNumber.trim().isBlank()) {
            errorText = "Room number is required."
            return@Button
          }
          if (parsedPrice == null || parsedPrice <= 0.0) {
            errorText = "Enter a valid positive nightly rate in KES."
            return@Button
          }
          isSubmitting = true
          errorText = null
          scope.launch {
            val result = onSave(
              existingRoom?.roomId,
              roomNumber.trim(),
              roomName.trim(),
              briefDescription.trim(),
              roomType,
              maxOccupants,
              parsedPrice,
              status
            )
            isSubmitting = false
            result.onSuccess {
              onDismiss()
            }.onFailure { ex ->
              errorText = ex.message ?: "Unable to save room."
            }
          }
        }
      ) {
        if (isSubmitting) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary
          )
          Spacer(Modifier.width(8.dp))
          Text("Saving...")
        } else {
          Text(if (existingRoom == null) "Add Room" else "Save Changes")
        }
      }
    },
    dismissButton = {
      TextButton(enabled = !isSubmitting, onClick = onDismiss) {
        Text("Cancel")
      }
    }
  )
}

@Composable
fun CancelBookingDialog(
  booking: RoomBookingEntity,
  isManager: Boolean,
  onConfirmCancel: suspend (reason: String) -> Result<RoomBookingEntity>,
  onDismiss: () -> Unit
) {
  val scope = rememberCoroutineScope()
  var reason by remember { mutableStateOf("") }
  var isSubmitting by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  val hasAccruedBills = booking.accruedBarKitchenKes > 0.0
  val blockedNonManager = hasAccruedBills && !isManager

  AlertDialog(
    onDismissRequest = { if (!isSubmitting) onDismiss() },
    title = {
      Text("Cancel Room ${booking.roomNumber} Booking?", style = MaterialTheme.typography.titleLarge)
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Guest: ${booking.guestName} (ID ${booking.idNumber})",
          style = MaterialTheme.typography.bodyMedium
        )
        if (hasAccruedBills) {
          Surface(
            color = if (blockedNonManager) StatusDangerLight else StatusWarningLight,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, if (blockedNonManager) StatusDanger else StatusWarning),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = if (blockedNonManager) {
                "This room has ${KesFormatter.format(booking.accruedBarKitchenKes)} in accrued Bar & Kitchen bills. Only a Manager can cancel a booking with accrued charges."
              } else {
                "Manager override: Cancelling will also void ${KesFormatter.format(booking.accruedBarKitchenKes)} in accrued Bar & Kitchen orders and restore stock."
              },
              color = if (blockedNonManager) StatusDanger else StatusWarning,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.padding(10.dp)
            )
          }
        }
        OutlinedTextField(
          value = reason,
          onValueChange = {
            reason = it
            errorText = null
          },
          label = { Text("Cancellation Reason *") },
          placeholder = { Text("e.g. Guest changed travel plans") },
          enabled = !blockedNonManager && !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )
        if (errorText != null) {
          Text(
            text = errorText!!,
            color = StatusDanger,
            style = MaterialTheme.typography.bodySmall
          )
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !blockedNonManager && !isSubmitting && reason.trim().length >= 3,
        colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
        onClick = {
          if (isSubmitting) return@Button
          isSubmitting = true
          errorText = null
          scope.launch {
            val result = onConfirmCancel(reason.trim())
            isSubmitting = false
            result.onSuccess {
              onDismiss()
            }.onFailure { ex ->
              errorText = ex.message ?: "Unable to cancel booking."
            }
          }
        }
      ) {
        if (isSubmitting) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onError
          )
          Spacer(Modifier.width(8.dp))
          Text("Cancelling...")
        } else {
          Text("Cancel Booking")
        }
      }
    },
    dismissButton = {
      OutlinedButton(enabled = !isSubmitting, onClick = onDismiss) {
        Text("Keep Active")
      }
    }
  )
}

@Composable
internal fun RoomStatusBadge(status: String) {
  val (bg, fg) = when (status.uppercase()) {
    RoomStatus.AVAILABLE -> StatusSuccessLight to StatusSuccess
    RoomStatus.OCCUPIED -> StatusWarningLight to StatusWarning
    RoomStatus.MAINTENANCE -> StatusDangerLight to StatusDanger
    else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
  }
  Surface(
    color = bg,
    shape = RoundedCornerShape(6.dp)
  ) {
    Text(
      text = status.uppercase(),
      color = fg,
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
    )
  }
}

@Composable
private fun FolioSummaryLine(
  label: String,
  amountKes: Double,
  bold: Boolean = false
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically
  ) {
    Text(
      text = label,
      style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
      fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal
    )
    Text(
      text = KesFormatter.format(amountKes),
      style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
      fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
      color = if (bold) SenaGreenPrimary else MaterialTheme.colorScheme.onSurface
    )
  }
}
