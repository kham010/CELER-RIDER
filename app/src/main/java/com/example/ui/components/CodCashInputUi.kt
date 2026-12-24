package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.domain.repository.MAX_COD_OVERAGE_CENTIMES
import com.example.domain.repository.ReportCodCashResult
import com.example.i18n.RiderStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import java.math.BigDecimal
import kotlin.math.abs

private val MAD_AMOUNT_REGEX = Regex("^\\d+(\\.\\d{1,2})?$")

/**
 * UI-only discrepancy reasons displayed when the collected COD amount differs from expected.
 * Not persisted to Room because no column exists yet.
 */
enum class CodDiscrepancyReason {
    CUSTOMER_SHORTAGE,
    CUSTOMER_REFUSED,
    CHANGE_ISSUE,
    OTHER
}

/**
 * Parses a decimal MAD input string (supporting both '.' and ',' separators, up to 2 decimal
 * places) into exact integer centimes using [BigDecimal]. Never uses Double or Float.
 */
fun parseMadToCentimes(rawInput: String): Long? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) return null
    val normalized = trimmed.replace(',', '.')
    if (!MAD_AMOUNT_REGEX.matches(normalized)) return null
    return try {
        BigDecimal(normalized).movePointRight(2).longValueExact()
    } catch (_: NumberFormatException) {
        null
    } catch (_: ArithmeticException) {
        null
    }
}

/**
 * Formats integer centimes into a MAD string using pure integer arithmetic (zero Double/Float).
 * Example: 12050L -> "120.50 MAD".
 */
fun formatCentimesToMadExact(centimes: Long): String {
    val isNegative = centimes < 0L
    val absValue = if (centimes == Long.MIN_VALUE) Long.MAX_VALUE else abs(centimes)
    val dirhams = absValue / 100L
    val remaining = absValue % 100L
    val sign = if (isNegative) "-" else ""
    return "$sign$dirhams.${remaining.toString().padStart(2, '0')} MAD"
}

private fun maxAllowedCodCentimes(expectedCodCentimes: Long): Long =
    if (expectedCodCentimes > Long.MAX_VALUE - MAX_COD_OVERAGE_CENTIMES) {
        Long.MAX_VALUE
    } else {
        expectedCodCentimes + MAX_COD_OVERAGE_CENTIMES
    }

/**
 * COD cash collection confirmation card rendered above verification controls strictly for
 * [DeliveryPaymentType.CASH_ON_DELIVERY] orders. Hidden entirely for PREPAID deliveries.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodCashInputCard(
    delivery: ActiveDelivery,
    isVerificationCompleted: Boolean,
    codCashError: ReportCodCashResult?,
    strings: RiderStrings,
    onReportCodCashCollected: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    if (delivery.paymentType != DeliveryPaymentType.CASH_ON_DELIVERY) return

    val expectedCentimes = delivery.expectedCodCentimes
    val reportedCentimes = delivery.reportedCashCollectedCentimes
    val maxAllowed = maxAllowedCodCentimes(expectedCentimes)

    var isEditing by rememberSaveable(delivery.deliveryId) { mutableStateOf(false) }
    var showCustomInput by rememberSaveable(delivery.deliveryId) { mutableStateOf(false) }
    var amountInput by rememberSaveable(delivery.deliveryId) { mutableStateOf("") }
    var selectedReason by rememberSaveable(delivery.deliveryId) {
        mutableStateOf(CodDiscrepancyReason.CUSTOMER_SHORTAGE)
    }

    val isConfirmed = reportedCentimes != null && !isEditing

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isConfirmed) {
                StatusSuccess.copy(alpha = 0.55f)
            } else {
                ZelligeArchGold.copy(alpha = 0.5f)
            }
        ),
        modifier = modifier.testTag("cod_cash_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isConfirmed) Icons.Filled.CheckCircle else Icons.Filled.Payments,
                    contentDescription = null,
                    tint = if (isConfirmed) StatusSuccess else ZelligeArchGold,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = strings.codCashCardTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            if (reportedCentimes != null && !isEditing) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${strings.codCashConfirmedPrefix} ${formatCentimesToMadExact(reportedCentimes)}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = StatusSuccess,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cod_confirmed_status_text")
                    )
                    if (!isVerificationCompleted) {
                        TextButton(
                            onClick = {
                                isEditing = true
                                showCustomInput = false
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cod_edit_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = strings.codCashEditAction,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(text = strings.codCashEditAction)
                        }
                    }
                }
            } else {
                Text(
                    text = "${strings.codCashExpectedPrefix} ${formatCentimesToMadExact(expectedCentimes)}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = ZelligeArchGold,
                    modifier = Modifier.testTag("cod_expected_amount_text")
                )

                Text(
                    text = strings.codCashRequiredHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!showCustomInput) {
                    Button(
                        onClick = {
                            onReportCodCashCollected(expectedCentimes)
                            isEditing = false
                            showCustomInput = false
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("cod_collect_full_btn")
                    ) {
                        Text(
                            text = strings.codCashCollectFullAction,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    TextButton(
                        onClick = { showCustomInput = true },
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .heightIn(min = 48.dp)
                            .testTag("cod_different_amount_btn")
                    ) {
                        Text(text = strings.codCashDifferentAmountAction)
                    }
                } else {
                    val parsedCentimes = parseMadToCentimes(amountInput)
                    val exceedsLimit = parsedCentimes != null && parsedCentimes > maxAllowed
                    val hasFormatError = amountInput.isNotBlank() && parsedCentimes == null
                    val validAmount = parsedCentimes?.takeIf { !exceedsLimit }
                    val diffCentimes = validAmount?.let { it - expectedCentimes }

                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text(strings.codCashCustomInputLabel) },
                        placeholder = { Text(strings.codCashCustomInputPlaceholder) },
                        singleLine = true,
                        isError = hasFormatError || exceedsLimit,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cod_custom_amount_input")
                    )

                    if (hasFormatError) {
                        Text(
                            text = strings.codCashInvalidFormatError,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusError,
                            modifier = Modifier.testTag("cod_input_error_text")
                        )
                    } else if (exceedsLimit) {
                        Text(
                            text = strings.codCashExceedsLimitError,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusError,
                            modifier = Modifier.testTag("cod_input_error_text")
                        )
                    }

                    if (diffCentimes != null) {
                        val diffText = when {
                            diffCentimes < 0L ->
                                "${strings.codCashDiffShortagePrefix} ${formatCentimesToMadExact(diffCentimes)}"
                            diffCentimes > 0L ->
                                "${strings.codCashDiffOveragePrefix} +${formatCentimesToMadExact(diffCentimes)}"
                            else -> strings.codCashDiffExactLabel
                        }
                        Text(
                            text = diffText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (diffCentimes == 0L) StatusSuccess else StatusWarning,
                            modifier = Modifier.testTag("cod_diff_preview_text")
                        )

                        if (diffCentimes != 0L) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = StatusWarning.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("cod_discrepancy_warning")
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Warning,
                                        contentDescription = null,
                                        tint = StatusWarning,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = strings.codCashDiscrepancyWarning,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            Text(
                                text = strings.codCashReasonLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                CodDiscrepancyReason.entries.forEach { reason ->
                                    val label = when (reason) {
                                        CodDiscrepancyReason.CUSTOMER_SHORTAGE -> strings.codCashReasonShortage
                                        CodDiscrepancyReason.CUSTOMER_REFUSED -> strings.codCashReasonRefused
                                        CodDiscrepancyReason.CHANGE_ISSUE -> strings.codCashReasonChangeIssue
                                        CodDiscrepancyReason.OTHER -> strings.codCashReasonOther
                                    }
                                    FilterChip(
                                        selected = selectedReason == reason,
                                        onClick = { selectedReason = reason },
                                        label = { Text(text = label) },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("cod_reason_${reason.name}")
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showCustomInput = false },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("cod_cancel_custom_btn")
                        ) {
                            Text(text = strings.codCashCancelCustomAction)
                        }
                        Button(
                            onClick = {
                                val confirmed = validAmount ?: return@Button
                                onReportCodCashCollected(confirmed)
                                isEditing = false
                                showCustomInput = false
                            },
                            enabled = validAmount != null,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("cod_confirm_custom_btn")
                        ) {
                            Text(
                                text = strings.codCashConfirmCustomAction,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }

            if (codCashError != null) {
                Text(
                    text = strings.codCashSaveError,
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusError,
                    modifier = Modifier.testTag("cod_save_error_text")
                )
            }
        }
    }
}
