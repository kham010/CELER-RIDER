package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.cod.CodCapLevel
import com.example.domain.cod.CodDepositMethod
import com.example.domain.cod.CodLedgerEntry
import com.example.domain.cod.CodLedgerEntryType
import com.example.domain.cod.codCapProgressPercent
import com.example.domain.cod.evaluateCodCapLevel
import com.example.i18n.CodSettlementStrings
import com.example.ui.theme.LocalCodSettlementStrings
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.LocalCodDepositStrings
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.viewmodel.CodErrorKind
import com.example.ui.viewmodel.CodSettlementUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.distinctUntilChanged

@Composable
fun CodCashBalanceCard(
    state: CodSettlementUiState,
    onRefresh: () -> Unit,
    onOpenHistory: () -> Unit,
    currentTimeMillis: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier,
    onOpenDeposit: (() -> Unit)? = null,
    onOpenMyDeposits: (() -> Unit)? = null
) {
    if (!state.isVisible) return
    val strings = LocalCodSettlementStrings.current
    val depositStrings = LocalCodDepositStrings.current
    val summary = state.summary
    val capLevel = summary?.let { evaluateCodCapLevel(it) } ?: CodCapLevel.NONE

    val borderColor = when (capLevel) {
        CodCapLevel.BLOCKED -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
        CodCapLevel.WARNING -> StatusWarning.copy(alpha = 0.55f)
        else -> ZelligeArchGold.copy(alpha = 0.28f)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.testTag("cod_cash_balance_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(ZelligeTerracottaStart.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountBalance,
                            contentDescription = null,
                            tint = ZelligeArchGold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = strings.cardTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (summary != null) {
                            Text(
                                text = strings.serverBalanceLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = ZelligeArchGold,
                                modifier = Modifier.testTag("cod_server_balance_label")
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag("cod_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = strings.refreshLabel,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (state.isOfflineShowingCached && state.lastUpdatedAtMillis != null) {
                val hhMm = formatClockHourMinute(state.lastUpdatedAtMillis)
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusWarning.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cod_offline_cached_note")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudOff,
                            contentDescription = null,
                            tint = StatusWarning,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = String.format(Locale.US, strings.lastUpdatedOfflineFormat, hhMm),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            when {
                state.isSummaryLoading && summary == null -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            color = ZelligeTerracottaStart,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = strings.loadingLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                summary == null && state.summaryError != null -> {
                    CodErrorRetryBlock(
                        message = codErrorMessage(state.summaryError, strings),
                        retryLabel = strings.retryLabel,
                        onRetry = onRefresh,
                        tag = "cod_summary_error"
                    )
                }
                summary != null -> {
                    Text(
                        text = formatCentimesMad(summary.balanceCentimes),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = when (capLevel) {
                            CodCapLevel.BLOCKED -> MaterialTheme.colorScheme.error
                            CodCapLevel.WARNING -> StatusWarning
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.testTag("cod_balance_value")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.unsettledCountLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = summary.unsettledCount.toString(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("cod_unsettled_count")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.lastDepositLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val depositText = if (
                            summary.lastDepositCentimes != null &&
                            summary.lastDepositAtMillis != null
                        ) {
                            val rel = formatRelativeAge(
                                timestampMillis = summary.lastDepositAtMillis,
                                referenceMillis = currentTimeMillis,
                                strings = strings
                            )
                            "${formatCentimesMad(kotlin.math.abs(summary.lastDepositCentimes))} · $rel"
                        } else {
                            strings.noDepositYet
                        }
                        Text(
                            text = depositText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.End,
                            modifier = Modifier.testTag("cod_last_deposit_value")
                        )
                    }

                    val capCentimes = summary.capCentimes
                    if (capCentimes != null && capCentimes > 0L) {
                        val progressPercent = codCapProgressPercent(
                            balanceCentimes = summary.balanceCentimes,
                            capCentimes = capCentimes
                        )
                        val barColor = when (capLevel) {
                            CodCapLevel.BLOCKED -> MaterialTheme.colorScheme.error
                            CodCapLevel.WARNING -> StatusWarning
                            else -> ZelligeTerracottaStart
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cod_cap_section")
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        strings.capUsageFormat,
                                        formatCentimesMad(summary.balanceCentimes),
                                        formatCentimesMad(capCentimes)
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "$progressPercent%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = barColor,
                                    modifier = Modifier.testTag("cod_cap_percent")
                                )
                            }
                            CodCapProgressBar(
                                percent = progressPercent,
                                barColor = barColor,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("cod_cap_progress_bar")
                            )
                        }
                    }

                    if (summary.isDispatchBlocked) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cod_limit_blocked_message")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = strings.cashLimitReached,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    if (summary.discrepancyOpenCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = StatusInfo.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, StatusInfo.copy(alpha = 0.3f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("cod_discrepancy_info")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Info,
                                    contentDescription = null,
                                    tint = StatusInfo,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        strings.discrepancyReviewFormat,
                                        summary.discrepancyOpenCount
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            if (summary != null && summary.balanceCentimes > 0L && onOpenDeposit != null) {
                androidx.compose.material3.Button(
                    onClick = onOpenDeposit,
                    colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("cod_deposit_cash_button")
                ) {
                    Text(
                        text = depositStrings.depositCashButton,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onOpenHistory,
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ZelligeArchGold),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cod_history_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.historyButton,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
                if (onOpenMyDeposits != null) {
                    OutlinedButton(
                        onClick = onOpenMyDeposits,
                        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ZelligeArchGold),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("cod_my_deposits_button")
                    ) {
                        Text(
                            text = depositStrings.myDepositsButton,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CodCapProgressBar(
    percent: Int,
    barColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = percent.coerceIn(0, 100)
    BoxWithConstraints(
        modifier = modifier
            .height(8.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val fillWidth = maxWidth * clamped / 100
        Box(
            modifier = Modifier
                .width(fillWidth)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(barColor)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodLedgerBottomSheet(
    state: CodSettlementUiState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("cod_ledger_sheet")
    ) {
        CodLedgerSheetContent(
            state = state,
            onRetry = onRetry,
            onLoadMore = onLoadMore
        )
    }
}

data class CodCashCardActions(
    val onRefresh: () -> Unit,
    val onOpenHistory: () -> Unit,
    val onCloseHistory: () -> Unit,
    val onRetryHistory: () -> Unit,
    val onLoadMoreHistory: () -> Unit,
    val onOpenDeposit: (() -> Unit)? = null,
    val onOpenMyDeposits: (() -> Unit)? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodEarningsWrapper(
    state: CodSettlementUiState,
    actions: CodCashCardActions?,
    content: @Composable () -> Unit
) {
    if (state.isVisible && actions != null) {
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = actions.onRefresh
        ) {
            content()
        }
        if (state.isHistoryOpen) {
            CodLedgerBottomSheet(state, actions.onCloseHistory, actions.onRetryHistory, actions.onLoadMoreHistory)
        }
    } else {
        content()
    }
}

@Composable
fun CodLedgerSheetContent(
    state: CodSettlementUiState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalCodSettlementStrings.current
    val listState = rememberLazyListState()

    LaunchedEffect(listState, state.ledgerItems.size, state.hasMoreLedger, state.isLedgerLoadingMore) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= (layoutInfo.totalItemsCount - 3).coerceAtLeast(0)
        }
            .distinctUntilChanged()
            .collect { nearEnd ->
                if (nearEnd && state.hasMoreLedger && !state.isLedgerLoadingMore && !state.isLedgerLoading) {
                    onLoadMore()
                }
            }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
            .testTag("cod_ledger_content"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.historyTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(
                onClick = onRetry,
                modifier = Modifier.testTag("cod_ledger_refresh_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = strings.refreshLabel,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.16f))

        when {
            state.isLedgerLoading && state.ledgerItems.isEmpty() -> {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 36.dp)
                        .testTag("cod_ledger_loading")
                ) {
                    CircularProgressIndicator(color = ZelligeTerracottaStart)
                }
            }
            state.ledgerError != null && state.ledgerItems.isEmpty() -> {
                CodErrorRetryBlock(
                    message = strings.historyErrorMessage,
                    retryLabel = strings.retryLabel,
                    onRetry = onRetry,
                    tag = "cod_ledger_error"
                )
            }
            state.ledgerItems.isEmpty() -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp, horizontal = 16.dp)
                        .testTag("cod_ledger_empty")
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = strings.historyEmptyTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = strings.historyEmptySubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .testTag("cod_ledger_list")
                ) {
                    items(state.ledgerItems, key = { it.id }) { entry ->
                        CodLedgerRow(entry = entry, strings = strings)
                    }
                    if (state.isLedgerLoadingMore) {
                        item {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = ZelligeTerracottaStart,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    } else if (state.ledgerError != null) {
                        item {
                            CodErrorRetryBlock(
                                message = strings.historyErrorMessage,
                                retryLabel = strings.retryLabel,
                                onRetry = onLoadMore,
                                tag = "cod_ledger_page_error"
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodLedgerRow(
    entry: CodLedgerEntry,
    strings: CodSettlementStrings
) {
    val icon: ImageVector
    val tint: Color
    val title: String
    val subtitle: String?
    val amountText: String
    val amountColor: Color

    when (entry.type) {
        CodLedgerEntryType.COLLECTION -> {
            icon = Icons.Filled.ReceiptLong
            tint = ZelligeArchGold
            title = entry.orderNumber?.takeIf { it.isNotBlank() } ?: strings.typeCollection
            subtitle = strings.typeCollection
            val sign = if (entry.amountCentimes > 0L) "+" else ""
            amountText = "$sign${formatCentimesMad(entry.amountCentimes)}"
            amountColor = MaterialTheme.colorScheme.onSurface
        }
        CodLedgerEntryType.DEPOSIT -> {
            icon = Icons.Filled.Payments
            tint = StatusSuccess
            title = depositMethodLabel(entry.method, strings)
            subtitle = strings.depositMadeLabel
            val absDeposit = if (entry.amountCentimes == Long.MIN_VALUE) {
                Long.MAX_VALUE
            } else {
                kotlin.math.abs(entry.amountCentimes)
            }
            amountText = "-${formatCentimesMad(absDeposit)}"
            amountColor = StatusSuccess
        }
        CodLedgerEntryType.ADJUSTMENT -> {
            icon = Icons.Filled.Tune
            tint = StatusInfo
            title = entry.note?.takeIf { it.isNotBlank() } ?: strings.typeAdjustment
            subtitle = strings.typeAdjustment
            val sign = if (entry.amountCentimes > 0L) "+" else ""
            amountText = "$sign${formatCentimesMad(entry.amountCentimes)}"
            amountColor = if (entry.amountCentimes < 0L) StatusSuccess else MaterialTheme.colorScheme.onSurface
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cod_ledger_row_${entry.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.14f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = listOfNotNull(
                    subtitle,
                    formatLedgerDate(entry.createdAtMillis)
                ).joinToString(" · ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = amountText,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = amountColor
            )
        }
    }
}

@Composable
private fun CodErrorRetryBlock(
    message: String,
    retryLabel: String,
    onRetry: () -> Unit,
    tag: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.1f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRetry,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("${tag}_retry")
            ) {
                Text(
                    text = retryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

private fun depositMethodLabel(
    method: CodDepositMethod?,
    strings: CodSettlementStrings
): String = when (method) {
    CodDepositMethod.HUB_CASH -> strings.methodHubCash
    CodDepositMethod.BANK_TRANSFER -> strings.methodBankTransfer
    CodDepositMethod.AGENT_COLLECTION -> strings.methodAgentCollection
    null -> strings.typeDeposit
}

private fun codErrorMessage(
    kind: CodErrorKind,
    strings: CodSettlementStrings
): String = when (kind) {
    CodErrorKind.NETWORK -> strings.errorNetwork
    CodErrorKind.UNAUTHORIZED -> strings.errorUnauthorized
    CodErrorKind.UNKNOWN -> strings.errorUnknown
}

private fun formatClockHourMinute(millis: Long): String =
    SimpleDateFormat("HH:mm", Locale.US).format(Date(millis))

private fun formatLedgerDate(millis: Long): String =
    SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(millis))

private fun formatRelativeAge(
    timestampMillis: Long,
    referenceMillis: Long,
    strings: CodSettlementStrings
): String {
    val diffMinutes = ((referenceMillis - timestampMillis).coerceAtLeast(0L)) / 60_000L
    return when {
        diffMinutes < 1L -> strings.justNow
        diffMinutes < 60L -> String.format(Locale.US, strings.minutesAgoFormat, diffMinutes)
        diffMinutes < 1_440L -> String.format(Locale.US, strings.hoursAgoFormat, diffMinutes / 60L)
        else -> String.format(Locale.US, strings.daysAgoFormat, diffMinutes / 1_440L)
    }
}
