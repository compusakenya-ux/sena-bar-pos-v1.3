package com.senabar.pos.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.senabar.pos.core.security.PinHasher
import com.senabar.pos.core.util.KesFormatter
import com.senabar.pos.data.local.entity.PaymentMethod
import com.senabar.pos.domain.repository.SaleWithItems
import com.senabar.pos.ui.theme.SenaGreenDeep
import com.senabar.pos.ui.theme.SenaMintContainer
import com.senabar.pos.ui.theme.StatusDanger
import com.senabar.pos.ui.theme.StatusDangerLight
import com.senabar.pos.ui.theme.StatusSuccess
import com.senabar.pos.ui.theme.StatusWarning
import com.senabar.pos.ui.theme.StatusWarningLight
import com.senabar.pos.ui.theme.TextSecondary

/**
 * Mandatory Supervisor Approval PIN modal for placing a new bill on HOLD
 * OR adding a subsequent order batch to an existing HOLD bill.
 */
@Composable
fun SupervisorHoldPinDialog(
  title: String = "Supervisor Approval Required",
  actionSummary: String,
  tableOrTabLabel: String,
  customerName: String = "",
  amountSummaryKes: Double? = null,
  confirmLabel: String = "Approve HOLD",
  isSubmitting: Boolean = false,
  errorMessage: String? = null,
  onDismiss: () -> Unit,
  onConfirm: (supervisorPin: String) -> Unit
) {
  var pin by remember { mutableStateOf("") }
  var localError by remember { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = { if (!isSubmitting) onDismiss() },
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          Icons.Default.AdminPanelSettings,
          contentDescription = null,
          tint = StatusWarning,
          modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState())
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
            Text(
              text = actionSummary,
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
              color = SenaGreenDeep
            )
            Text(
              text = buildString {
                append("Table/Tab: $tableOrTabLabel")
                if (customerName.isNotBlank()) append("  •  Guest: $customerName")
              },
              style = MaterialTheme.typography.bodySmall,
              color = SenaGreenDeep
            )
            if (amountSummaryKes != null) {
              Text(
                text = "Order Amount: ${KesFormatter.format(amountSummaryKes)}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = SenaGreenDeep
              )
            }
          }
        }

        Surface(
          color = StatusWarningLight,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Text(
            text = "HOLD bills accrue for max 3 hours. Every additional order batch also requires a Supervisor PIN. After 3 hours, unpaid bills lock and require Manager credentials to settle.",
            style = MaterialTheme.typography.bodySmall,
            color = StatusWarning,
            modifier = Modifier.padding(10.dp)
          )
        }

        OutlinedTextField(
          value = pin,
          onValueChange = { input ->
            if (input.length <= 6 && input.all(Char::isDigit)) {
              pin = input
              localError = null
            }
          },
          label = { Text("Supervisor Approval PIN (4-6 digits) *") },
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          singleLine = true,
          enabled = !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )

        val shownError = localError ?: errorMessage
        if (!shownError.isNullOrBlank()) {
          Surface(
            color = StatusDangerLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = shownError,
              color = StatusDanger,
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.SemiBold,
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
          if (!PinHasher.isValidPinFormat(pin)) {
            localError = "Enter a valid 4 to 6 digit Supervisor approval PIN."
          } else {
            onConfirm(pin)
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
        }
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(
        enabled = !isSubmitting,
        onClick = onDismiss
      ) {
        Text("Cancel")
      }
    }
  )
}

/**
 * High-contrast warning modal for settling expired UNPAID (>3 hours) bills.
 * Strictly requires active MANAGER credentials — Supervisors and Waiters are rejected.
 */
@Composable
fun ManagerUnpaidSettleDialog(
  saleWithItems: SaleWithItems,
  nowMillis: Long = System.currentTimeMillis(),
  isSubmitting: Boolean = false,
  errorMessage: String? = null,
  onDismiss: () -> Unit,
  onConfirm: (
    paymentMethod: String,
    paymentRef: String,
    amountPaidKes: Double,
    managerPin: String,
    reason: String
  ) -> Unit
) {
  val sale = saleWithItems.sale
  var selectedMethod by remember { mutableStateOf(PaymentMethod.CASH) }
  var paymentRef by remember { mutableStateOf("") }
  var amountText by remember(sale.id, sale.totalKes) {
    mutableStateOf(
      if (sale.totalKes % 1.0 == 0.0) sale.totalKes.toLong().toString()
      else "%.2f".format(java.util.Locale.US, sale.totalKes)
    )
  }
  var managerPin by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("") }
  var localError by remember { mutableStateOf<String?>(null) }

  val parsedAmount = amountText.trim().toDoubleOrNull() ?: 0.0
  val changeKes = (parsedAmount - sale.totalKes).coerceAtLeast(0.0)
  val elapsedLabel = KesFormatter.formatElapsedMinutes(sale.heldAt ?: sale.createdAt, nowMillis)

  AlertDialog(
    onDismissRequest = { if (!isSubmitting) onDismiss() },
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          Icons.Default.Lock,
          contentDescription = null,
          tint = StatusDanger,
          modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
          "Manager Unlock & Settle",
          style = MaterialTheme.typography.titleLarge,
          color = StatusDanger,
          fontWeight = FontWeight.Bold
        )
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState())
      ) {
        // High-contrast UNPAID warning banner
        Surface(
          color = StatusDangerLight,
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = StatusDanger,
                modifier = Modifier.size(18.dp)
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = "EXPIRED UNPAID BILL (> 3 Hours)",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = StatusDanger
              )
            }
            Text(
              text = "${sale.receiptNo}  •  ${sale.tableOrTab}" +
                if (sale.customerName.isNotBlank()) " (${sale.customerName})" else "",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
              color = StatusDanger
            )
            Text(
              text = "Held $elapsedLabel ago  •  ${saleWithItems.items.size} item line(s)",
              style = MaterialTheme.typography.bodySmall,
              color = StatusDanger
            )
            Text(
              text = "Total Due: ${KesFormatter.format(sale.totalKes)}",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = StatusDanger
            )
            Text(
              text = "Manager credentials ONLY — Supervisor and Waiter PINs cannot unlock or complete expired UNPAID bills.",
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.Medium,
              color = StatusDanger
            )
          }
        }

        // Payment Method selector (Cash / M-Pesa / Card)
        Text(
          "Payment Method",
          style = MaterialTheme.typography.labelMedium,
          color = TextSecondary,
          fontWeight = FontWeight.SemiBold
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          listOf(PaymentMethod.CASH, PaymentMethod.MPESA, PaymentMethod.CARD).forEach { method ->
            FilterChip(
              selected = selectedMethod == method,
              enabled = !isSubmitting,
              onClick = {
                selectedMethod = method
                localError = null
              },
              label = { Text(PaymentMethod.displayLabel(method)) }
            )
          }
        }

        if (selectedMethod != PaymentMethod.CASH) {
          OutlinedTextField(
            value = paymentRef,
            onValueChange = { paymentRef = it; localError = null },
            label = {
              Text(
                if (selectedMethod == PaymentMethod.MPESA) "M-Pesa Code / Ref"
                else "Card / PDQ Reference"
              )
            },
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
          )
        }

        OutlinedTextField(
          value = amountText,
          onValueChange = { input ->
            if (input.all { it.isDigit() || it == '.' }) {
              amountText = input
              localError = null
            }
          },
          label = { Text("Amount Tendered (KES) *") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          enabled = !isSubmitting,
          supportingText = {
            if (parsedAmount >= sale.totalKes && changeKes > 0.005) {
              Text(
                "Change due: ${KesFormatter.format(changeKes)}",
                color = StatusSuccess,
                fontWeight = FontWeight.SemiBold
              )
            }
          },
          modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
          value = managerPin,
          onValueChange = { input ->
            if (input.length <= 6 && input.all(Char::isDigit)) {
              managerPin = input
              localError = null
            }
          },
          label = { Text("Manager PIN ONLY (4-6 digits) *") },
          supportingText = { Text("Supervisors cannot approve expired UNPAID bills.") },
          visualTransformation = PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
          singleLine = true,
          enabled = !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
          value = reason,
          onValueChange = { reason = it; localError = null },
          label = { Text("Manager Settlement Note / Reason") },
          placeholder = { Text("e.g. Guest settled after 3h window") },
          singleLine = true,
          enabled = !isSubmitting,
          modifier = Modifier.fillMaxWidth()
        )

        val shownError = localError ?: errorMessage
        if (!shownError.isNullOrBlank()) {
          Surface(
            color = StatusDangerLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = shownError,
              color = StatusDanger,
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.SemiBold,
              modifier = Modifier.padding(10.dp)
            )
          }
        }
      }
    },
    confirmButton = {
      Button(
        enabled = !isSubmitting,
        colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
        onClick = {
          when {
            parsedAmount + 0.005 < sale.totalKes ->
              localError = "Amount tendered must be at least ${KesFormatter.format(sale.totalKes)}."
            !PinHasher.isValidPinFormat(managerPin) ->
              localError = "Enter a valid 4 to 6 digit Manager PIN."
            else -> onConfirm(
              selectedMethod,
              paymentRef.trim(),
              parsedAmount,
              managerPin,
              reason.trim()
            )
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
        }
        Text("Unlock & Complete Payment")
      }
    },
    dismissButton = {
      TextButton(
        enabled = !isSubmitting,
        onClick = onDismiss
      ) {
        Text("Cancel")
      }
    }
  )
}

/**
 * Standard payment settlement dialog for an active HELD bill (within the 3-hour window).
 */
@Composable
fun HoldSettlePaymentDialog(
  saleWithItems: SaleWithItems,
  isSubmitting: Boolean = false,
  errorMessage: String? = null,
  onDismiss: () -> Unit,
  onConfirm: (
    paymentMethod: String,
    paymentRef: String,
    amountPaidKes: Double
  ) -> Unit
) {
  val sale = saleWithItems.sale
  var selectedMethod by remember { mutableStateOf(PaymentMethod.CASH) }
  var paymentRef by remember { mutableStateOf("") }
  var amountText by remember(sale.id, sale.totalKes) {
    mutableStateOf(
      if (sale.totalKes % 1.0 == 0.0) sale.totalKes.toLong().toString()
      else "%.2f".format(java.util.Locale.US, sale.totalKes)
    )
  }
  var localError by remember { mutableStateOf<String?>(null) }

  val parsedAmount = amountText.trim().toDoubleOrNull() ?: 0.0
  val changeKes = (parsedAmount - sale.totalKes).coerceAtLeast(0.0)

  AlertDialog(
    onDismissRequest = { if (!isSubmitting) onDismiss() },
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          Icons.Default.Payments,
          contentDescription = null,
          tint = StatusSuccess,
          modifier = Modifier.size(24.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text("Settle Held Bill", style = MaterialTheme.typography.titleLarge)
      }
    },
    text = {
      Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState())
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
            Text(
              text = "${sale.receiptNo}  •  ${sale.tableOrTab}",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.SemiBold,
              color = SenaGreenDeep
            )
            if (sale.customerName.isNotBlank()) {
              Text(
                text = "Guest: ${sale.customerName}",
                style = MaterialTheme.typography.bodySmall,
                color = SenaGreenDeep
              )
            }
            Text(
              text = "Total Due: ${KesFormatter.format(sale.totalKes)}",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
              color = SenaGreenDeep
            )
          }
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          listOf(PaymentMethod.CASH, PaymentMethod.MPESA, PaymentMethod.CARD).forEach { method ->
            FilterChip(
              selected = selectedMethod == method,
              enabled = !isSubmitting,
              onClick = {
                selectedMethod = method
                localError = null
              },
              label = { Text(PaymentMethod.displayLabel(method)) }
            )
          }
        }

        if (selectedMethod != PaymentMethod.CASH) {
          OutlinedTextField(
            value = paymentRef,
            onValueChange = { paymentRef = it; localError = null },
            label = {
              Text(
                if (selectedMethod == PaymentMethod.MPESA) "M-Pesa Code / Ref"
                else "Card / PDQ Reference"
              )
            },
            singleLine = true,
            enabled = !isSubmitting,
            modifier = Modifier.fillMaxWidth()
          )
        }

        OutlinedTextField(
          value = amountText,
          onValueChange = { input ->
            if (input.all { it.isDigit() || it == '.' }) {
              amountText = input
              localError = null
            }
          },
          label = { Text("Amount Tendered (KES) *") },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
          singleLine = true,
          enabled = !isSubmitting,
          supportingText = {
            if (parsedAmount >= sale.totalKes && changeKes > 0.005) {
              Text(
                "Change due: ${KesFormatter.format(changeKes)}",
                color = StatusSuccess,
                fontWeight = FontWeight.SemiBold
              )
            }
          },
          modifier = Modifier.fillMaxWidth()
        )

        val shownError = localError ?: errorMessage
        if (!shownError.isNullOrBlank()) {
          Surface(
            color = StatusDangerLight,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              text = shownError,
              color = StatusDanger,
              style = MaterialTheme.typography.bodySmall,
              fontWeight = FontWeight.SemiBold,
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
          if (parsedAmount + 0.005 < sale.totalKes) {
            localError = "Amount tendered must be at least ${KesFormatter.format(sale.totalKes)}."
          } else {
            onConfirm(selectedMethod, paymentRef.trim(), parsedAmount)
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
        }
        Text("Complete Payment")
      }
    },
    dismissButton = {
      TextButton(
        enabled = !isSubmitting,
        onClick = onDismiss
      ) {
        Text("Cancel")
      }
    }
  )
}
