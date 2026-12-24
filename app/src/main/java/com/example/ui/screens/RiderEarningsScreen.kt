package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.EarningsBreakdown
import com.example.i18n.RiderStrings
import com.example.ui.components.formatCentimesMad
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.components.CodCashBalanceCard
import com.example.ui.components.CodCashCardActions
import com.example.ui.components.CodEarningsWrapper
import com.example.ui.viewmodel.CodSettlementUiState
import com.example.ui.viewmodel.RiderActionError
import com.example.ui.viewmodel.RiderUiState

enum class EarningsPeriod {
    TODAY,
    THIS_WEEK,
    ALL_TIME
}

@Composable
fun RiderEarningsScreen(
    uiState: RiderUiState,
    onRefreshEarnings: () -> Unit,
    onDismissError: () -> Unit,
    formatTimestamp: (Long) -> String = ::defaultRiderTimestampFormat,
    modifier: Modifier = Modifier,
    codSettlementState: CodSettlementUiState = CodSettlementUiState(),
    codActions: CodCashCardActions? = null
) {
    val strings = LocalRiderStrings.current
    var selectedPeriod by rememberSaveable { mutableStateOf(EarningsPeriod.TODAY) }

    val activeBreakdown = when (selectedPeriod) {
        EarningsPeriod.TODAY -> uiState.earningsSummary.today
        EarningsPeriod.THIS_WEEK -> uiState.earningsSummary.thisWeek
        EarningsPeriod.ALL_TIME -> uiState.earningsSummary.allTime
    }
    val selectedPeriodLabel = when (selectedPeriod) {
        EarningsPeriod.TODAY -> strings.periodToday
        EarningsPeriod.THIS_WEEK -> strings.periodThisWeek
        EarningsPeriod.ALL_TIME -> strings.periodAllTime
    }

    val listContent: @Composable () -> Unit = {
        LazyColumn(
            modifier = modifier
                .fillMaxSize()
                .testTag("rider_earnings_screen"),
            contentPadding = PaddingValues(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
        if (uiState.isLoading) {
            item {
                EarningsLoadingCard(
                    loadingLabel = strings.loadingLabel,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
            return@LazyColumn
        }

        val actionError = uiState.actionError
        if (actionError != null) {
            item {
                EarningsErrorBanner(
                    error = actionError,
                    strings = strings,
                    onDismiss = onDismissError,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        }

        item {
            EarningsHeaderCard(
                isActionInProgress = uiState.isActionInProgress,
                strings = strings,
                onRefresh = onRefreshEarnings,
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        item {
            EarningsPeriodSelector(
                selectedPeriod = selectedPeriod,
                strings = strings,
                onSelectPeriod = { selectedPeriod = it },
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        item {
            EarningsMainSummaryCard(
                periodLabel = selectedPeriodLabel,
                breakdown = activeBreakdown,
                strings = strings,
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        item {
            EarningsBreakdownCard(
                breakdown = activeBreakdown,
                strings = strings,
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        if (codSettlementState.isVisible && codActions != null) {
            item {
                CodCashBalanceCard(
                    state = codSettlementState,
                    onRefresh = codActions.onRefresh,
                    onOpenHistory = codActions.onOpenHistory,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp),
                    onOpenDeposit = codActions.onOpenDeposit,
                    onOpenMyDeposits = codActions.onOpenMyDeposits
                )
            }
        }

        item {
            CodTransparencyCard(
                breakdown = activeBreakdown,
                strings = strings,
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        item {
            EarningsLedgerHeaderRow(
                count = uiState.deliveryHistory.size,
                strings = strings,
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        if (uiState.deliveryHistory.isEmpty()) {
            item {
                EarningsEmptyLedgerCard(
                    strings = strings,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        } else {
            items(uiState.deliveryHistory, key = { it.deliveryId }) { delivery ->
                EarningsLedgerItemCard(
                    delivery = delivery,
                    strings = strings,
                    formatTimestamp = formatTimestamp,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        }
    }
    }

    CodEarningsWrapper(codSettlementState, codActions, listContent)
}

@Composable
private fun EarningsLoadingCard(loadingLabel: String, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("rider_earnings_loading")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(color = ZelligeTerracottaStart, modifier = Modifier.size(32.dp))
            Text(
                text = loadingLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EarningsErrorBanner(
    error: RiderActionError,
    strings: RiderStrings,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = modifier.testTag("rider_earnings_error_banner")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = strings.actionErrorMessage(error),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp).testTag("rider_earnings_dismiss_error_btn")
            ) {
                Text(
                    text = strings.dismissLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun EarningsHeaderCard(
    isActionInProgress: Boolean,
    strings: RiderStrings,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
        modifier = modifier.testTag("rider_earnings_header")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = strings.earningsTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = strings.earningsSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = onRefresh,
                enabled = !isActionInProgress,
                modifier = Modifier.testTag("rider_earnings_refresh_btn")
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.35f))
                ) {
                    Box(modifier = Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                        if (isActionInProgress) {
                            CircularProgressIndicator(
                                color = ZelligeTerracottaStart,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp).testTag("rider_earnings_refresh_progress")
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = strings.refreshEarningsAction,
                                tint = ZelligeArchGold,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EarningsPeriodSelector(
    selectedPeriod: EarningsPeriod,
    strings: RiderStrings,
    onSelectPeriod: (EarningsPeriod) -> Unit,
    modifier: Modifier = Modifier
) {
    val options = listOf(
        Triple(EarningsPeriod.TODAY, strings.periodToday, "period_chip_today"),
        Triple(EarningsPeriod.THIS_WEEK, strings.periodThisWeek, "period_chip_this_week"),
        Triple(EarningsPeriod.ALL_TIME, strings.periodAllTime, "period_chip_all_time")
    )

    Row(
        modifier = modifier.testTag("rider_earnings_period_selector"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { (period, label, tag) ->
            val selected = selectedPeriod == period
            Surface(
                shape = RoundedCornerShape(50),
                color = if (selected) ZelligeTerracottaStart else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) ZelligeTerracottaStart else ZelligeArchGold.copy(alpha = 0.3f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable { onSelectPeriod(period) }
                    .testTag(tag)
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun EarningsMainSummaryCard(
    periodLabel: String,
    breakdown: EarningsBreakdown,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, ZelligeTerracottaStart.copy(alpha = 0.45f)),
        modifier = modifier.testTag("rider_earnings_summary_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ZelligeArchGold.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = periodLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ZelligeArchGold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Text(
                    text = "${strings.completedDeliveriesCountLabel}: ${breakdown.deliveryCount}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("earnings_delivery_count")
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = strings.totalEarningsLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatCentimesMad(breakdown.totalEarningsCentimes),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = ZelligeTerracottaStart,
                    modifier = Modifier.testTag("earnings_total_value")
                )
            }

            if (breakdown.totalEarningsCentimes > 0L) {
                val baseWeight = (breakdown.baseFeesCentimes.toFloat() / breakdown.totalEarningsCentimes.toFloat()).coerceIn(0f, 1f)
                val tipWeight = (1f - baseWeight).coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = strings.earningsCompositionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .testTag("earnings_composition_bar")
                    ) {
                        if (baseWeight > 0f) {
                            Box(modifier = Modifier.weight(baseWeight).fillMaxHeight().background(ZelligeTerracottaStart))
                        }
                        if (tipWeight > 0f) {
                            Box(modifier = Modifier.weight(tipWeight).fillMaxHeight().background(ZelligeGold))
                        }
                    }
                }
            } else if (breakdown.deliveryCount == 0) {
                Text(
                    text = strings.emptyEarningsPeriodHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("earnings_period_empty_hint")
                )
            }
        }
    }
}

@Composable
private fun EarningsBreakdownCard(
    breakdown: EarningsBreakdown,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("rider_earnings_breakdown_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(imageVector = Icons.Filled.AccountBalanceWallet, contentDescription = null, tint = ZelligeArchGold, modifier = Modifier.size(20.dp))
                Text(
                    text = strings.financialBreakdownTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            BreakdownValueRow(
                label = strings.todayBaseFeesLabel,
                value = formatCentimesMad(breakdown.baseFeesCentimes),
                valueTag = "earnings_base_fees_value",
                dotColor = ZelligeTerracottaStart
            )

            BreakdownValueRow(
                label = strings.todayTipsLabel,
                value = formatCentimesMad(breakdown.tipsCentimes),
                valueTag = "earnings_tips_value",
                dotColor = ZelligeGold
            )

            HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.16f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.totalEarningsLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = formatCentimesMad(breakdown.totalEarningsCentimes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ZelligeTerracottaStart,
                    modifier = Modifier.testTag("earnings_breakdown_total_value")
                )
            }
        }
    }
}

@Composable
private fun BreakdownValueRow(
    label: String,
    value: String,
    valueTag: String,
    dotColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(valueTag)
        )
    }
}

@Composable
private fun CodTransparencyCard(
    breakdown: EarningsBreakdown,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = StatusWarning.copy(alpha = 0.11f),
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
        modifier = modifier.testTag("rider_earnings_cod_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(imageVector = Icons.Filled.Payments, contentDescription = null, tint = StatusWarning, modifier = Modifier.size(20.dp))
                    Text(
                        text = strings.codCollectedTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatCentimesMad(breakdown.reportedCodCashCollectedCentimes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StatusWarning,
                    modifier = Modifier.testTag("earnings_cod_collected_value")
                )
            }
            if (breakdown.expectedCodCentimes > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.codExpectedLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatCentimesMad(breakdown.expectedCodCentimes),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("earnings_cod_expected_value")
                    )
                }
            }
            if (breakdown.codUnreportedCount > 0) {
                Text(
                    text = "${strings.codUnreportedCountPrefix} ${breakdown.codUnreportedCount}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = StatusWarning,
                    modifier = Modifier.testTag("earnings_cod_unreported_count")
                )
            }
            Text(
                text = strings.codExplanationText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("earnings_cod_explanation")
            )
        }
    }
}

@Composable
private fun EarningsLedgerHeaderRow(
    count: Int,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(top = 4.dp).testTag("rider_earnings_ledger_header"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(imageVector = Icons.Filled.History, contentDescription = null, tint = ZelligeArchGold, modifier = Modifier.size(20.dp))
                Text(
                    text = strings.deliveryLedgerTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.3f))
            ) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = ZelligeArchGold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp).testTag("rider_earnings_ledger_count")
                )
            }
        }
        Text(
            text = strings.deliveryLedgerPeriodNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("rider_earnings_ledger_note")
        )
    }
}

@Composable
private fun EarningsEmptyLedgerCard(strings: RiderStrings, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.18f)),
        modifier = modifier.testTag("rider_earnings_empty_ledger")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(imageVector = Icons.Filled.AccountBalanceWallet, contentDescription = null, tint = ZelligeArchGold, modifier = Modifier.size(24.dp))
            Text(text = strings.emptyHistoryTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text(text = strings.emptyHistorySubtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun EarningsLedgerItemCard(
    delivery: CompletedDelivery,
    strings: RiderStrings,
    formatTimestamp: (Long) -> String,
    modifier: Modifier = Modifier
) {
    val perDeliveryEarningsCentimes = delivery.baseDeliveryFeeCentimes + delivery.tipCentimes

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("ledger_item_${delivery.deliveryId}")
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "#${delivery.orderNumber}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ZelligeArchGold)
                Text(text = formatTimestamp(delivery.completedAtMillis), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Text(
                text = "${delivery.pickupLocation.label} → ${delivery.dropoffLocation.label}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${strings.baseFeeLabel}: ${formatCentimesMad(delivery.baseDeliveryFeeCentimes)}  •  ${strings.todayTipsLabel}: ${formatCentimesMad(delivery.tipCentimes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatCentimesMad(perDeliveryEarningsCentimes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ZelligeTerracottaStart,
                    modifier = Modifier.testTag("ledger_earnings_${delivery.deliveryId}")
                )
            }

            if (delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                val reportedCash = delivery.reportedCashCollectedCentimes
                val codValueText = if (reportedCash != null && delivery.codCollectionStatus != CodCollectionStatus.UNKNOWN_UNREPORTED) {
                    formatCentimesMad(reportedCash)
                } else {
                    "${strings.codUnreportedLabel} (${strings.codExpectedLabel}: ${formatCentimesMad(delivery.expectedCodCentimes)})"
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusWarning.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.collectedCodLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = codValueText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = StatusWarning,
                            modifier = Modifier.testTag("ledger_cod_${delivery.deliveryId}")
                        )
                    }
                }
            }
        }
    }
}
