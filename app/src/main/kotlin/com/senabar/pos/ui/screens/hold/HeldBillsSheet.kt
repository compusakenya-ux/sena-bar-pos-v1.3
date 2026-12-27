package com.senabar.pos.ui.screens.hold

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.entity.SaleStatus
import com.senabar.pos.domain.repository.HoldBillRepository
import com.senabar.pos.domain.repository.SaleWithItems
import com.senabar.pos.ui.theme.SenaOutline
import com.senabar.pos.ui.theme.SenaSurface
import com.senabar.pos.ui.theme.StatusDanger
import com.senabar.pos.ui.theme.StatusDangerLight
import com.senabar.pos.ui.theme.StatusSuccess
import com.senabar.pos.ui.theme.StatusSuccessLight
import com.senabar.pos.ui.theme.StatusWarning
import com.senabar.pos.ui.theme.StatusWarningLight
import com.senabar.pos.ui.theme.TextPrimary
import com.senabar.pos.ui.theme.TextSecondary
import kotlinx.coroutines.delay

/**
 * Bottom sheet displaying all active HELD bills (with live countdown timer, item list,
 * "Add Current Cart (+ Supervisor PIN)", and "Pay Now") alongside expired UNPAID (>3h)
 * bills (locked against additions, requiring "Manager Unlock & Pay").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeldBillsSheet(
  heldAndUnpaidBills: List<SaleWithItems>,
  hasItemsInCurrentCart: Boolean,
  currentCartTotalKes: Double = 0.0,
  nowMillis: Long = System.currentTimeMillis(),
  onDismiss: () -> Unit,
  onAddCurrentCartToHold: (SaleWithItems) -> Unit,
  onPayHeldBill: (SaleWithItems) -> Unit,
  onManagerUnlockAndPayUnpaid: (SaleWithItems) -> Unit,
  onRefreshExpiry: () -> Unit = {}
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var liveNowMillis by remember(nowMillis) { mutableLongStateOf(nowMillis) }

  LaunchedEffect(heldAndUnpaidBills) {
    while (true) {
      delay(30_000L)
      val current = System.currentTimeMillis()
      liveNowMillis = current
      val hasNewlyExpired = heldAndUnpaidBills.any { bill ->
        bill.sale.status == SaleStatus.HELD &&
          bill.sale.holdExpiresAt != null &&
          current >= bill.sale.holdExpiresAt
      }
      if (hasNewlyExpired) {
        onRefreshExpiry()
      }
    }
  }

  val unpaidBills = remember(heldAndUnpaidBills, liveNowMillis) {
    heldAndUnpaidBills.filter { bill ->
      bill.sale.status == SaleStatus.UNPAID ||
        (bill.sale.status == SaleStatus.HELD &&
          bill.sale.holdExpiresAt != null &&
          liveNowMillis >= bill.sale.holdExpiresAt)
    }
  }
  val activeHeldBills = remember(heldAndUnpaidBills, liveNowMillis) {
    heldAndUnpaidBills.filter { bill ->
      bill.sale.status == SaleStatus.HELD &&
        (bill.sale.holdExpiresAt == null || liveNowMillis < bill.sale.holdExpiresAt)
    }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.background
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp)
        .padding(bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      // Sheet Header
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Held & Unpaid Bills",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
          )
          Text(
            text = "Max 3-hour hold window • Supervisor PIN per addition • Manager unlock after 3h",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
          )
        }
        IconButton(onClick = onDismiss) {
          Icon(Icons.Default.Close, contentDescription = "Close held bills")
        }
      }

      // Summary Badges Row
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
          color = StatusSuccessLight,
          shape = RoundedCornerShape(20.dp)
        ) {
          Text(
            text = "${activeHeldBills.size} Active Held",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = StatusSuccess,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
          )
        }
        if (unpaidBills.isNotEmpty()) {
          Surface(
            color = StatusDangerLight,
            shape = RoundedCornerShape(20.dp)
          ) {
            Text(
              text = "${unpaidBills.size} Expired UNPAID (>3h)",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.Bold,
              color = StatusDanger,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
          }
        }
      }

      if (heldAndUnpaidBills.isEmpty()) {
        Surface(
          color = SenaSurface,
          shape = RoundedCornerShape(14.dp),
          border = BorderStroke(1.dp, SenaOutline),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
              .fillMaxWidth()
              .padding(28.dp)
          ) {
            Icon(
              Icons.AutoMirrored.Filled.ReceiptLong,
              contentDescription = null,
              tint = TextSecondary,
              modifier = Modifier.size(36.dp)
            )
            Text(
              text = "No Held or Unpaid Bills",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold,
              color = TextPrimary
            )
            Text(
              text = "Use 'Hold Bill (Supervisor PIN)' from the POS checkout bar to stage a customer's running tab for up to 3 hours.",
              style = MaterialTheme.typography.bodySmall,
              color = TextSecondary
            )
          }
        }
      } else {
        LazyColumn(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
          contentPadding = PaddingValues(bottom = 8.dp)
        ) {
          if (unpaidBills.isNotEmpty()) {
            item(key = "header_unpaid") {
              Text(
                text = "EXPIRED UNPAID BILLS (MANAGER UNLOCK REQUIRED)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = StatusDanger
              )
            }
            items(unpaidBills, key = { "unpaid_${it.sale.id}" }) { bill ->
              ExpiredUnpaidBillCard(
                bill = bill,
                nowMillis = liveNowMillis,
                onManagerUnlockAndPay = { onManagerUnlockAndPayUnpaid(bill) }
              )
            }
          }

          if (activeHeldBills.isNotEmpty()) {
            item(key = "header_held") {
              Text(
                text = "ACTIVE HELD BILLS (< 3 HOURS)",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                modifier = Modifier.padding(top = if (unpaidBills.isNotEmpty()) 6.dp else 0.dp)
              )
            }
            items(activeHeldBills, key = { "held_${it.sale.id}" }) { bill ->
              ActiveHeldBillCard(
                bill = bill,
                nowMillis = liveNowMillis,
                hasItemsInCurrentCart = hasItemsInCurrentCart,
                currentCartTotalKes = currentCartTotalKes,
                onAddCurrentCart = { onAddCurrentCartToHold(bill) },
                onPayNow = { onPayHeldBill(bill) }
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ActiveHeldBillCard(
  bill: SaleWithItems,
  nowMillis: Long,
  hasItemsInCurrentCart: Boolean,
  currentCartTotalKes: Double,
  onAddCurrentCart: () -> Unit,
  onPayNow: () -> Unit
) {
  val sale = bill.sale
  val expiresAt = sale.holdExpiresAt ?: ((sale.heldAt ?: sale.createdAt) + HoldBillRepository.HOLD_MAX_DURATION_MILLIS)
  val remainingMillis = (expiresAt - nowMillis).coerceAtLeast(0L)
  val isUrgent = remainingMillis <= 30L * 60L * 1000L // <= 30 minutes left
  val badgeBg = if (isUrgent) StatusWarningLight else StatusSuccessLight
  val badgeFg = if (isUrgent) StatusWarning else StatusSuccess

  Card(
    colors = CardDefaults.cardColors(containerColor = SenaSurface),
    border = BorderStroke(1.dp, if (isUrgent) StatusWarning else SenaOutline),
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = sale.tableOrTab + if (sale.customerName.isNotBlank()) " — ${sale.customerName}" else "",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "${sale.receiptNo} • Waiter: ${sale.waiterName}",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
          )
        }
        Surface(
          color = badgeBg,
          shape = RoundedCornerShape(16.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
          ) {
            Icon(
              Icons.Default.Schedule,
              contentDescription = null,
              tint = badgeFg,
              modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = formatRemainingCountdown(remainingMillis),
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = badgeFg
            )
          }
        }
      }

      if (!sale.holdApproverName.isNullOrBlank()) {
        Text(
          text = "Approved by Supervisor: ${sale.holdApproverName} • Opened ${KesFormatter.formatTimeOnly(sale.heldAt ?: sale.createdAt)}",
          style = MaterialTheme.typography.labelSmall,
          color = TextSecondary
        )
      }

      HorizontalDivider(color = SenaOutline.copy(alpha = 0.6f))

      BillItemsSummaryList(bill = bill)

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(
          text = "Running Total",
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
          fontWeight = FontWeight.Medium
        )
        Text(
          text = KesFormatter.format(sale.totalKes),
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = TextPrimary
        )
      }

      Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        if (hasItemsInCurrentCart) {
          OutlinedButton(
            onClick = onAddCurrentCart,
            modifier = Modifier.weight(1.25f)
          ) {
            Icon(Icons.Default.AddShoppingCart, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              text = if (currentCartTotalKes > 0.0) {
                "Add Cart (+${KesFormatter.formatCompact(currentCartTotalKes)})"
              } else {
                "Add Cart (+ PIN)"
              },
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        }
        Button(
          onClick = onPayNow,
          modifier = Modifier.weight(1f)
        ) {
          Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Pay Now")
        }
      }
    }
  }
}

@Composable
private fun ExpiredUnpaidBillCard(
  bill: SaleWithItems,
  nowMillis: Long,
  onManagerUnlockAndPay: () -> Unit
) {
  val sale = bill.sale
  val elapsedLabel = KesFormatter.formatElapsedMinutes(sale.heldAt ?: sale.createdAt, nowMillis)

  Card(
    colors = CardDefaults.cardColors(containerColor = SenaSurface),
    border = BorderStroke(1.5.dp, StatusDanger),
    shape = RoundedCornerShape(14.dp),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = sale.tableOrTab + if (sale.customerName.isNotBlank()) " — ${sale.customerName}" else "",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
          Text(
            text = "${sale.receiptNo} • Held $elapsedLabel ago • Waiter: ${sale.waiterName}",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
          )
        }
        Surface(
          color = StatusDangerLight,
          shape = RoundedCornerShape(16.dp)
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
          ) {
            Icon(
              Icons.Default.Warning,
              contentDescription = null,
              tint = StatusDanger,
              modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
              text = "UNPAID — EXPIRED (>3h)",
              style = MaterialTheme.typography.labelSmall,
              fontWeight = FontWeight.Bold,
              color = StatusDanger
            )
          }
        }
      }

      Surface(
        color = StatusDangerLight,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(
          text = "Adding further items is locked. Only Manager credentials can settle this bill.",
          style = MaterialTheme.typography.bodySmall,
          fontWeight = FontWeight.Medium,
          color = StatusDanger,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
      }

      BillItemsSummaryList(bill = bill)

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(
          text = "Unpaid Balance",
          style = MaterialTheme.typography.bodyMedium,
          color = StatusDanger,
          fontWeight = FontWeight.SemiBold
        )
        Text(
          text = KesFormatter.format(sale.totalKes),
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          color = StatusDanger
        )
      }

      Spacer(Modifier.height(2.dp))

      Button(
        onClick = onManagerUnlockAndPay,
        colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
        modifier = Modifier.fillMaxWidth()
      ) {
        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Manager Unlock & Pay")
      }
    }
  }
}

@Composable
private fun BillItemsSummaryList(bill: SaleWithItems) {
  Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    bill.items.forEach { item ->
      Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(
          text = "${KesFormatter.formatQty(item.quantity)}x ${item.productName}",
          style = MaterialTheme.typography.bodySmall,
          color = TextPrimary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
          text = KesFormatter.formatCompact(item.lineTotalKes),
          style = MaterialTheme.typography.bodySmall,
          color = TextSecondary,
          fontWeight = FontWeight.Medium
        )
      }
    }
  }
}

internal fun formatRemainingCountdown(remainingMillis: Long): String {
  val totalMinutes = ((remainingMillis.coerceAtLeast(0L)) + 59_999L) / 60_000L
  val hours = totalMinutes / 60L
  val minutes = totalMinutes % 60L
  return when {
    totalMinutes <= 0L -> "Expired"
    hours > 0L -> "${hours}h ${minutes}m left"
    else -> "${minutes}m left"
  }
}
