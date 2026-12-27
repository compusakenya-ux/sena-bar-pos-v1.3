package com.senabar.pos.ui.screens.sales

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senabar.pos.core.security.AuthenticatedUser
import com.senabar.pos.core.security.AuthorizationGuard
import com.senabar.pos.core.security.Permission
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.entity.KitchenStatus
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.data.local.entity.SaleEntity
import com.senabar.pos.data.local.entity.SaleStatus
import com.senabar.pos.domain.repository.SaleWithItems
import com.senabar.pos.ui.components.HoldSettlePaymentDialog
import com.senabar.pos.ui.components.ManagerUnpaidSettleDialog
import com.senabar.pos.ui.components.PinOverrideDialog
import com.senabar.pos.ui.theme.BarStationTeal
import com.senabar.pos.ui.theme.BarStationTealLight
import com.senabar.pos.ui.theme.KitchenStationForest
import com.senabar.pos.ui.theme.KitchenStationForestLight
import com.senabar.pos.ui.theme.StatusDanger
import com.senabar.pos.ui.theme.StatusDangerLight
import com.senabar.pos.ui.theme.StatusSuccess
import com.senabar.pos.ui.theme.StatusSuccessLight
import com.senabar.pos.ui.theme.StatusWarning
import com.senabar.pos.ui.theme.StatusWarningLight

@Composable
fun SalesHistoryScreen(
  user: AuthenticatedUser,
  sales: List<SaleEntity>,
  heldAndUnpaidBills: List<SaleWithItems> = emptyList(),
  isCheckingOut: Boolean = false,
  liveClockMillis: Long = System.currentTimeMillis(),
  onViewReceipt: (String) -> Unit,
  onVoidSale: (saleId: String, reason: String, overridePin: String?, onDone: (Boolean, String?) -> Unit) -> Unit,
  onRecordTabPayment: (saleId: String, amountKes: Double, method: String, ref: String, note: String) -> Unit,
  onSettleHoldOrUnpaid: (
    saleId: String,
    paymentMethod: String,
    paymentRef: String,
    amountPaidKes: Double,
    managerPinForUnpaid: String?,
    managerReason: String,
    onCompleted: () -> Unit,
    onError: (String) -> Unit
  ) -> Unit = { _, _, _, _, _, _, _, _ -> }
) {
  val canDirectVoid = AuthorizationGuard.hasPermission(user, Permission.APPROVE_VOID_OR_REFUND)
  val needsOverrideToVoid = AuthorizationGuard.requiresOverrideFor(user, Permission.APPROVE_VOID_OR_REFUND)
  val todayKey = KesFormatter.todayDateKey()

  val heldById = remember(heldAndUnpaidBills) { heldAndUnpaidBills.associateBy { it.sale.id } }

  // Waiters see their own shift orders today; Supervisors & Managers see venue-wide history
  val visiblePool = remember(sales, user.id, user.isWaiter, todayKey) {
    if (user.isWaiter) {
      sales.filter { it.dateKey == todayKey && it.waiterId == user.id }
    } else {
      sales
    }
  }

  var filter by remember { mutableStateOf("All") }
  var saleToVoid by remember { mutableStateOf<SaleEntity?>(null) }
  var voidError by remember { mutableStateOf<String?>(null) }
  var saleToSettleTab by remember { mutableStateOf<SaleEntity?>(null) }
  var holdToPay by remember { mutableStateOf<SaleWithItems?>(null) }
  var unpaidToUnlock by remember { mutableStateOf<SaleWithItems?>(null) }
  var holdSettleError by remember { mutableStateOf<String?>(null) }

  val filteredSales = remember(visiblePool, filter) {
    when (filter) {
      "Completed" -> visiblePool.filter { it.status == SaleStatus.COMPLETED }
      "Held / Unpaid" -> visiblePool.filter { it.status == SaleStatus.HELD || it.status == SaleStatus.UNPAID }
      "Room Tabs" -> visiblePool.filter { it.status == SaleStatus.ROOM_OPEN || !it.roomNumber.isNullOrBlank() }
      "Voided" -> visiblePool.filter { it.status == SaleStatus.VOIDED }
      "Open Tabs" -> visiblePool.filter { it.balanceDueKes > 0.0 && it.status == SaleStatus.COMPLETED }
      else -> visiblePool
    }
  }

  Column(modifier = Modifier.fillMaxSize()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .background(MaterialTheme.colorScheme.surface)
        .padding(horizontal = 12.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      Text(
        text = if (user.isWaiter) "My Shift Orders (${KesFormatter.displayDate(todayKey)})"
        else "Venue Orders & Tabs Ledger",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
      )
      LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(listOf("All", "Completed", "Held / Unpaid", "Room Tabs", "Voided", "Open Tabs")) { chip ->
          FilterChip(
            selected = filter == chip,
            onClick = { filter = chip },
            label = { Text(chip, maxLines = 1, softWrap = false) }
          )
        }
      }
    }

    LazyColumn(
      modifier = Modifier.weight(1f),
      contentPadding = PaddingValues(12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      if (filteredSales.isEmpty()) {
        item {
          Text(
            "No orders recorded for this filter yet.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(24.dp)
          )
        }
      }

      items(filteredSales, key = { it.id }) { sale ->
        val isVoided = sale.status == SaleStatus.VOIDED
        val isExpiredUnpaid = sale.status == SaleStatus.UNPAID ||
          (sale.status == SaleStatus.HELD && sale.holdExpiresAt != null && liveClockMillis >= sale.holdExpiresAt)
        val isHeld = sale.status == SaleStatus.HELD && !isExpiredUnpaid
        val isRoomOpen = sale.status == SaleStatus.ROOM_OPEN

        val (badgeBg, badgeFg, badgeLabel) = when {
          isVoided -> Triple(StatusDangerLight, StatusDanger, "VOIDED")
          isExpiredUnpaid -> Triple(StatusDangerLight, StatusDanger, "UNPAID (>3H)")
          isHeld -> Triple(StatusWarningLight, StatusWarning, "HELD (≤3H)")
          isRoomOpen -> Triple(BarStationTealLight, BarStationTeal, "ROOM TAB #${sale.roomNumber.orEmpty()}")
          else -> Triple(StatusSuccessLight, StatusSuccess, PaymentMethod.displayLabel(sale.paymentMethod))
        }

        Card(
          modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(
            1.dp,
            when {
              isVoided || isExpiredUnpaid -> StatusDanger.copy(alpha = 0.55f)
              isHeld -> StatusWarning.copy(alpha = 0.55f)
              isRoomOpen -> BarStationTeal.copy(alpha = 0.55f)
              else -> MaterialTheme.colorScheme.outline
            }
          ),
          shape = RoundedCornerShape(12.dp)
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.Top
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  "${sale.tableOrTab.ifBlank { "Bar Counter" }} • ${sale.receiptNo}",
                  fontSize = 14.sp,
                  lineHeight = 19.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
                Text(
                  "${KesFormatter.formatTimestamp(sale.createdAt)} • ${sale.waiterName}",
                  fontSize = 11.sp,
                  lineHeight = 14.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              }
              Spacer(Modifier.width(8.dp))
              Surface(
                color = badgeBg,
                shape = RoundedCornerShape(6.dp)
              ) {
                Text(
                  badgeLabel,
                  color = badgeFg,
                  fontSize = 10.sp,
                  lineHeight = 13.sp,
                  fontWeight = FontWeight.Bold,
                  maxLines = 1,
                  softWrap = false,
                  modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically
            ) {
              Text(
                KesFormatter.format(sale.totalKes),
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                color = if (isVoided || isExpiredUnpaid) StatusDanger else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (isVoided) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 1,
                softWrap = false
              )
              if (sale.kitchenStatus != KitchenStatus.NONE) {
                val kdsLabel = when (sale.kitchenStatus) {
                  KitchenStatus.PREPARING -> "Cooking"
                  KitchenStatus.READY -> "Pick Up Ready"
                  KitchenStatus.SERVED -> "Picked Up"
                  else -> KitchenStatus.displayLabel(sale.kitchenStatus)
                }
                Surface(color = KitchenStationForestLight, shape = RoundedCornerShape(6.dp)) {
                  Text(
                    "KDS: $kdsLabel",
                    color = KitchenStationForest,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                  )
                }
              }
            }

            if (isExpiredUnpaid) {
              Surface(color = StatusDangerLight, shape = RoundedCornerShape(6.dp)) {
                Text(
                  "Expired after 3h hold — Manager credentials required to settle.",
                  color = StatusDanger,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
              }
            } else if (isHeld && !sale.holdApproverName.isNullOrBlank()) {
              Text(
                "Hold approved by Supervisor: ${sale.holdApproverName}",
                fontSize = 11.sp,
                color = StatusWarning,
                fontWeight = FontWeight.Medium
              )
            } else if (isRoomOpen) {
              Text(
                "Accrued to Room #${sale.roomNumber.orEmpty()} folio — settle at Room Check-Out.",
                fontSize = 11.sp,
                color = BarStationTeal,
                fontWeight = FontWeight.Medium
              )
            }

            if (sale.paymentRef.isNotBlank()) {
              Text(
                "Ref: ${sale.paymentRef}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }

            if (!sale.settledByManagerName.isNullOrBlank() && sale.status == SaleStatus.COMPLETED) {
              Text(
                "Manager Settlement: ${sale.settledByManagerName}",
                fontSize = 11.sp,
                color = StatusSuccess,
                fontWeight = FontWeight.SemiBold
              )
            }

            if (sale.status == SaleStatus.COMPLETED && sale.balanceDueKes > 0.0) {
              Surface(color = StatusWarningLight, shape = RoundedCornerShape(6.dp)) {
                Text(
                  "Open Tab Due: ${KesFormatter.format(sale.balanceDueKes)}" +
                    if (sale.customerName.isNotBlank()) " (${sale.customerName})" else "",
                  color = StatusWarning,
                  fontSize = 11.sp,
                  fontWeight = FontWeight.SemiBold,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
              }
            }

            if (isVoided) {
              Text(
                "Voided by ${sale.voidedByName.orEmpty()}" +
                  (if (!sale.overrideApprovedBy.isNullOrBlank()) " (Approved: ${sale.overrideApprovedBy})" else "") +
                  " — Reason: ${sale.voidReason.orEmpty()}",
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = StatusDanger
              )
            }

            LazyRow(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
            ) {
              item {
                OutlinedButton(
                  onClick = { onViewReceipt(sale.id) },
                  contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                  Text("Receipt", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
              }

              // Expired UNPAID -> STRICTLY Manager Unlock & Pay (never normal Settle Tab!)
              if (isExpiredUnpaid) {
                item {
                  Button(
                    enabled = !isCheckingOut,
                    onClick = {
                      holdSettleError = null
                      unpaidToUnlock = heldById[sale.id] ?: SaleWithItems(sale, emptyList())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                  ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Manager Unlock & Pay", fontSize = 12.sp, maxLines = 1, softWrap = false)
                  }
                }
              } else if (isHeld) {
                item {
                  Button(
                    enabled = !isCheckingOut,
                    onClick = {
                      holdSettleError = null
                      holdToPay = heldById[sale.id] ?: SaleWithItems(sale, emptyList())
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                  ) {
                    Text("Pay Held Bill", fontSize = 12.sp, maxLines = 1, softWrap = false)
                  }
                }
              } else if (sale.status == SaleStatus.COMPLETED && sale.balanceDueKes > 0.0) {
                item {
                  OutlinedButton(
                    enabled = !isCheckingOut,
                    onClick = { saleToSettleTab = sale },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                  ) {
                    Text("Settle Tab", fontSize = 12.sp, maxLines = 1, softWrap = false)
                  }
                }
              }

              if (sale.status == SaleStatus.COMPLETED && (canDirectVoid || needsOverrideToVoid)) {
                item {
                  OutlinedButton(
                    enabled = !isCheckingOut,
                    onClick = { voidError = null; saleToVoid = sale },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusDanger),
                    border = BorderStroke(1.dp, StatusDanger.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                  ) {
                    Text(
                      if (needsOverrideToVoid) "Void (PIN)" else "Void Order",
                      fontSize = 12.sp,
                      maxLines = 1,
                      softWrap = false
                    )
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  saleToVoid?.let { sale ->
    if (needsOverrideToVoid) {
      PinOverrideDialog(
        title = "Supervisor Void Approval",
        description = "Voiding ${sale.receiptNo} (${sale.tableOrTab} — ${KesFormatter.format(sale.totalKes)}) requires a Supervisor or Manager PIN. Stock will be restored and logged permanently.",
        confirmLabel = "Approve Void",
        isDestructive = true,
        errorMessage = voidError,
        onDismiss = { if (!isCheckingOut) { saleToVoid = null; voidError = null } },
        onSubmit = { pin, reason ->
          onVoidSale(sale.id, reason, pin) { ok, err ->
            if (ok) {
              saleToVoid = null
              voidError = null
            } else {
              voidError = err ?: "Override failed."
            }
          }
        }
      )
    } else {
      var reason by remember(sale.id) { mutableStateOf("") }
      AlertDialog(
        onDismissRequest = { if (!isCheckingOut) saleToVoid = null },
        title = { Text("Void Order ${sale.receiptNo}?") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              "This order (${KesFormatter.format(sale.totalKes)}) will NOT be deleted. Its status changes to VOIDED, stock is restored, and your action is permanently recorded in the Audit Trail.",
              style = MaterialTheme.typography.bodyMedium
            )
            OutlinedTextField(
              value = reason,
              onValueChange = { reason = it },
              label = { Text("Mandatory Void Reason *") },
              placeholder = { Text("e.g. Guest changed drink / kitchen error") },
              enabled = !isCheckingOut,
              modifier = Modifier.fillMaxWidth()
            )
          }
        },
        confirmButton = {
          Button(
            onClick = {
              if (reason.trim().length >= 3) {
                onVoidSale(sale.id, reason.trim(), null) { ok, _ ->
                  if (ok) saleToVoid = null
                }
              }
            },
            enabled = !isCheckingOut && reason.trim().length >= 3,
            colors = ButtonDefaults.buttonColors(containerColor = StatusDanger)
          ) {
            Text("Confirm Void")
          }
        },
        dismissButton = {
          TextButton(enabled = !isCheckingOut, onClick = { saleToVoid = null }) { Text("Back") }
        }
      )
    }
  }

  saleToSettleTab?.let { sale ->
    var amountStr by remember(sale.id) { mutableStateOf(sale.balanceDueKes.toString()) }
    var method by remember(sale.id) { mutableStateOf(PaymentMethod.MPESA) }
    var ref by remember(sale.id) { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { if (!isCheckingOut) saleToSettleTab = null },
      title = { Text("Settle Tab — ${sale.tableOrTab}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Outstanding Tab: ${KesFormatter.format(sale.balanceDueKes)}", fontWeight = FontWeight.Bold)
          OutlinedTextField(
            value = amountStr,
            onValueChange = { amountStr = it },
            label = { Text("Amount Paid (KES)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            enabled = !isCheckingOut,
            modifier = Modifier.fillMaxWidth()
          )
          LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(listOf(PaymentMethod.CASH, PaymentMethod.MPESA, PaymentMethod.CARD)) { m ->
              FilterChip(
                selected = method == m,
                enabled = !isCheckingOut,
                onClick = { method = m },
                label = { Text(PaymentMethod.displayLabel(m), maxLines = 1, softWrap = false) }
              )
            }
          }
          if (method != PaymentMethod.CASH) {
            OutlinedTextField(
              value = ref,
              onValueChange = { ref = it.uppercase() },
              label = { Text("M-Pesa / Card Ref") },
              singleLine = true,
              enabled = !isCheckingOut,
              modifier = Modifier.fillMaxWidth()
            )
          }
        }
      },
      confirmButton = {
        Button(
          enabled = !isCheckingOut,
          onClick = {
            val amt = amountStr.toDoubleOrNull() ?: 0.0
            if (amt > 0.0) {
              onRecordTabPayment(sale.id, amt, method, ref.trim(), "Tab settlement (${sale.tableOrTab})")
              saleToSettleTab = null
            }
          }
        ) {
          Text("Save Payment")
        }
      },
      dismissButton = {
        TextButton(enabled = !isCheckingOut, onClick = { saleToSettleTab = null }) { Text("Cancel") }
      }
    )
  }

  holdToPay?.let { targetBill ->
    HoldSettlePaymentDialog(
      saleWithItems = targetBill,
      isSubmitting = isCheckingOut,
      errorMessage = holdSettleError,
      onDismiss = {
        holdToPay = null
        holdSettleError = null
      },
      onConfirm = { method, ref, amountPaid ->
        holdSettleError = null
        onSettleHoldOrUnpaid(
          targetBill.sale.id,
          method,
          ref,
          amountPaid,
          null,
          "",
          {
            holdToPay = null
            holdSettleError = null
          },
          { err -> holdSettleError = err }
        )
      }
    )
  }

  unpaidToUnlock?.let { targetBill ->
    ManagerUnpaidSettleDialog(
      saleWithItems = targetBill,
      nowMillis = liveClockMillis,
      isSubmitting = isCheckingOut,
      errorMessage = holdSettleError,
      onDismiss = {
        unpaidToUnlock = null
        holdSettleError = null
      },
      onConfirm = { method, ref, amountPaid, managerPin, reason ->
        holdSettleError = null
        onSettleHoldOrUnpaid(
          targetBill.sale.id,
          method,
          ref,
          amountPaid,
          managerPin,
          reason,
          {
            unpaidToUnlock = null
            holdSettleError = null
          },
          { err -> holdSettleError = err }
        )
      }
    )
  }
}
