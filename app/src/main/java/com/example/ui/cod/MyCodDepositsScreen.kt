package com.example.ui.cod

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.cod.CodDepositClaim
import com.example.domain.cod.CodDepositClaimMethod
import com.example.domain.cod.CodDepositClaimStatus
import com.example.i18n.CodDepositStrings
import com.example.ui.components.formatCentimesMad
import com.example.ui.theme.LocalCodDepositStrings
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.viewmodel.CodDepositUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MyCodDepositsScreen(
    state: CodDepositUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSendNewDeposit: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    MyCodDepositsContent(
        state = state,
        onBack = onBack,
        onRefresh = onRefresh,
        onSendNewDeposit = onSendNewDeposit,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyCodDepositsContent(
    state: CodDepositUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSendNewDeposit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalCodDepositStrings.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .testTag("my_cod_deposits_screen")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("my_cod_deposits_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = strings.backLabel,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = strings.myDepositsTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier.testTag("my_cod_deposits_refresh_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = strings.refreshLabel,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = state.isClaimsRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            when {
                state.isClaimsLoading && state.claims.isEmpty() -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize().testTag("my_cod_deposits_loading")
                    ) {
                        CircularProgressIndicator(color = ZelligeTerracottaStart)
                    }
                }
                state.claimsError != null && state.claims.isEmpty() -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize().padding(20.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp).testTag("my_cod_deposits_error")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = strings.claimsErrorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = onRefresh,
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("my_cod_deposits_retry_btn")
                                ) {
                                    Text(strings.retryLabel, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                state.claims.isEmpty() -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp)
                            .testTag("my_cod_deposits_empty")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = strings.claimsEmptyTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = strings.claimsEmptySubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxSize().testTag("my_cod_deposits_list")
                    ) {
                        items(state.claims, key = { it.id }) { claim ->
                            CodDepositClaimCard(
                                claim = claim,
                                strings = strings,
                                onSendNewDeposit = onSendNewDeposit,
                                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodDepositClaimCard(
    claim: CodDepositClaim,
    strings: CodDepositStrings,
    onSendNewDeposit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val statusLabel: String
    val statusColor: Color
    when (claim.status) {
        CodDepositClaimStatus.PENDING_REVIEW -> {
            statusLabel = strings.statusPendingReview
            statusColor = StatusWarning
        }
        CodDepositClaimStatus.APPROVED -> {
            statusLabel = strings.statusApproved
            statusColor = StatusSuccess
        }
        CodDepositClaimStatus.REJECTED -> {
            statusLabel = strings.statusRejected
            statusColor = MaterialTheme.colorScheme.error
        }
    }

    val methodLabel = when (claim.method) {
        CodDepositClaimMethod.BANK_TRANSFER -> strings.methodBankTransfer
        CodDepositClaimMethod.AGENT_COLLECTION -> strings.methodAgentCollection
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (claim.status == CodDepositClaimStatus.REJECTED) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
            } else {
                ZelligeArchGold.copy(alpha = 0.22f)
            }
        ),
        modifier = modifier.testTag("cod_claim_card_${claim.id}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatCentimesMad(claim.amountCentimes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = statusColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = statusColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = "$methodLabel · ${formatClaimDate(claim.createdAtMillis)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (claim.reference.isNotBlank()) {
                Text(
                    text = "${strings.labelReference}: ${claim.reference}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (claim.status == CodDepositClaimStatus.APPROVED &&
                claim.approvedAmountCentimes != null &&
                claim.approvedAmountCentimes != claim.amountCentimes
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusSuccess.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth().testTag("cod_claim_diff_amount_${claim.id}")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "${strings.claimedAmountLabel}: ${formatCentimesMad(claim.amountCentimes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${strings.approvedAmountLabel}: ${formatCentimesMad(claim.approvedAmountCentimes)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = StatusSuccess
                        )
                        if (!claim.rejectionReason.isNullOrBlank()) {
                            Text(
                                text = "${strings.rejectionReasonLabel}: ${claim.rejectionReason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (claim.status == CodDepositClaimStatus.REJECTED) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().testTag("cod_claim_rejected_reason_${claim.id}")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        if (!claim.rejectionReason.isNullOrBlank()) {
                            Text(
                                text = "${strings.rejectionReasonLabel}: ${claim.rejectionReason}",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Button(
                            onClick = onSendNewDeposit,
                            colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("cod_claim_resend_btn_${claim.id}")
                        ) {
                            Text(
                                text = strings.sendNewDepositButton,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatClaimDate(millis: Long): String =
    SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.US).format(Date(millis))
