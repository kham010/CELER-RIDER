package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.i18n.RiderStrings
import com.example.ui.components.DeliveryProgressStepper
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.components.formatCentimesMad
import com.example.ui.components.openExternalMaps
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.viewmodel.RiderActionError
import com.example.ui.viewmodel.RiderUiState
import com.example.util.PhoneActionHelper
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val LifecycleStages = listOf(
    DeliveryStage.EN_ROUTE_TO_PICKUP,
    DeliveryStage.ARRIVED_AT_PICKUP,
    DeliveryStage.EN_ROUTE_TO_DROPOFF,
    DeliveryStage.ARRIVED_AT_DROPOFF,
    DeliveryStage.DELIVERED
)

fun defaultRiderTimestampFormat(timestampMillis: Long): String {
    return DateFormat.getDateTimeInstance(
        DateFormat.SHORT,
        DateFormat.SHORT,
        Locale.getDefault()
    ).format(Date(timestampMillis))
}

@Composable
fun RiderDeliveriesScreen(
    uiState: RiderUiState,
    onAdvanceDeliveryStage: () -> Unit,
    onNavigateToHome: () -> Unit,
    onDismissError: () -> Unit,
    onVerifyDelivery: () -> Unit = {},
    onRetryPendingVerification: () -> Unit = {},
    onRetryExceptionalSync: () -> Unit = {},
    onOpenMaps: ((LocationPoint) -> Unit)? = null,
    onCallContact: ((String) -> Unit)? = null,
    formatTimestamp: (Long) -> String = ::defaultRiderTimestampFormat,
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current
    val context = LocalContext.current
    val handleOpenMaps: (LocationPoint) -> Unit = onOpenMaps ?: { point ->
        openExternalMaps(context, point.latitude, point.longitude, point.label, isOnline = uiState.isOnline)
    }
    val handleCallContact: (String) -> Unit = onCallContact ?: { phone ->
        PhoneActionHelper.openPhoneDialer(context, phone)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("rider_deliveries_screen"),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (uiState.isLoading) {
            item {
                DeliveriesLoadingCard(
                    loadingLabel = strings.loadingLabel,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
            return@LazyColumn
        }

        val actionError = uiState.actionError
        if (actionError != null) {
            item {
                DeliveriesErrorBanner(
                    error = actionError,
                    strings = strings,
                    onDismiss = onDismissError,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        }

        item {
            DeliveriesWorkspaceHeaderCard(
                availability = if (uiState.activeDelivery != null) {
                    RiderAvailability.ON_DELIVERY
                } else {
                    uiState.availability
                },
                strings = strings,
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        val activeDelivery = uiState.activeDelivery
        item {
            if (activeDelivery != null) {
                ActiveDeliveryWorkspaceCard(
                    delivery = activeDelivery,
                    activeVerification = uiState.activeVerification,
                    activeExceptionalOutbox = uiState.activeExceptionalOutbox,
                    isOnline = uiState.isOnline,
                    isActionInProgress = uiState.isActionInProgress || uiState.isVerifyingDelivery,
                    strings = strings,
                    formatTimestamp = formatTimestamp,
                    onAdvanceDeliveryStage = onAdvanceDeliveryStage,
                    onVerifyDelivery = onVerifyDelivery,
                    onRetryPendingVerification = onRetryPendingVerification,
                    onRetryExceptionalSync = onRetryExceptionalSync,
                    onOpenMaps = handleOpenMaps,
                    onCallContact = handleCallContact,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            } else {
                EmptyActiveDeliveryCard(
                    strings = strings,
                    onNavigateToHome = onNavigateToHome,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        }

        item {
            DeliveryHistoryHeaderRow(
                count = uiState.deliveryHistory.size,
                strings = strings,
                modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
            )
        }

        if (uiState.deliveryHistory.isEmpty()) {
            item {
                EmptyHistoryCard(
                    strings = strings,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        } else {
            items(uiState.deliveryHistory, key = { it.deliveryId }) { completed ->
                CompletedDeliveryHistoryCard(
                    delivery = completed,
                    strings = strings,
                    formatTimestamp = formatTimestamp,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        }
    }
}

@Composable
private fun DeliveriesLoadingCard(loadingLabel: String, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("rider_deliveries_loading")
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
private fun DeliveriesErrorBanner(
    error: RiderActionError,
    strings: RiderStrings,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = modifier.testTag("rider_deliveries_error_banner")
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
                modifier = Modifier.heightIn(min = 48.dp).testTag("rider_deliveries_dismiss_error_btn")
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
private fun DeliveriesWorkspaceHeaderCard(
    availability: RiderAvailability,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    val statusColor = when (availability) {
        RiderAvailability.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
        RiderAvailability.ONLINE_IDLE -> StatusSuccess
        RiderAvailability.ON_DELIVERY -> ZelligeTerracottaStart
    }
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
        modifier = modifier.testTag("rider_deliveries_header")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.deliveriesWorkspaceTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = statusColor.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(statusColor))
                    Text(
                        text = strings.availabilityLabel(availability),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        modifier = Modifier.testTag("deliveries_availability_badge")
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveDeliveryWorkspaceCard(
    delivery: ActiveDelivery,
    activeVerification: DeliveryVerificationRecord?,
    activeExceptionalOutbox: ExceptionalDeliveryOutboxRecord?,
    isOnline: Boolean,
    isActionInProgress: Boolean,
    strings: RiderStrings,
    formatTimestamp: (Long) -> String,
    onAdvanceDeliveryStage: () -> Unit,
    onVerifyDelivery: () -> Unit,
    onRetryPendingVerification: () -> Unit,
    onRetryExceptionalSync: () -> Unit,
    onOpenMaps: (LocationPoint) -> Unit,
    onCallContact: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val stepLabels = LifecycleStages.map { strings.deliveryStageLabel(it) }
    val currentStepIndex = LifecycleStages.indexOf(delivery.stage).coerceAtLeast(0)

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, ZelligeTerracottaStart.copy(alpha = 0.55f)),
        modifier = modifier.testTag("rider_deliveries_active_card")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ZelligeTerracottaStart.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, ZelligeTerracottaStart.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeliveryDining,
                            contentDescription = null,
                            tint = ZelligeTerracottaStart,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = strings.activeDeliveryLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ZelligeTerracottaStart
                        )
                    }
                }
                Text(
                    text = "#${delivery.orderNumber}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = ZelligeArchGold
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = strings.deliveryStageLabel(delivery.stage),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("deliveries_active_stage_label")
                )
                Text(
                    text = "${strings.acceptedAtLabel}: ${formatTimestamp(delivery.acceptedAtMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val latestMilestone = latestMilestoneText(delivery, strings, formatTimestamp)
                if (latestMilestone != null) {
                    Text(
                        text = latestMilestone,
                        style = MaterialTheme.typography.bodySmall,
                        color = ZelligeArchGold
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = strings.deliveryProgressTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    DeliveryProgressStepper(
                        stepLabels = stepLabels,
                        currentStepIndex = currentStepIndex,
                        isCompleted = delivery.stage == DeliveryStage.DELIVERED
                    )
                    LifecycleStages.forEachIndexed { idx, stage ->
                        val reached = idx <= currentStepIndex
                        val current = idx == currentStepIndex
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.testTag("deliveries_stage_step_${stage.name}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = when {
                                    current -> ZelligeTerracottaStart
                                    reached -> ZelligeGold
                                    else -> MaterialTheme.colorScheme.outline
                                },
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${idx + 1}. ${strings.deliveryStageLabel(stage)}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                                color = if (reached) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.16f))

            DeliveriesLocationBlock(
                title = strings.pickupLabel,
                point = delivery.pickupLocation,
                icon = Icons.Filled.Storefront,
                iconTint = ZelligeArchGold,
                strings = strings,
                sectionTag = "deliveries_pickup_section",
                mapsButtonTag = "deliveries_pickup_maps_btn",
                callButtonTag = "deliveries_pickup_call_btn",
                onOpenMaps = { onOpenMaps(delivery.pickupLocation) },
                onCallContact = onCallContact
            )

            DeliveriesLocationBlock(
                title = strings.dropoffLabel,
                point = delivery.dropoffLocation,
                icon = Icons.Filled.Place,
                iconTint = ZelligeTerracottaStart,
                strings = strings,
                sectionTag = "deliveries_dropoff_section",
                mapsButtonTag = "deliveries_dropoff_maps_btn",
                callButtonTag = "deliveries_dropoff_call_btn",
                onOpenMaps = { onOpenMaps(delivery.dropoffLocation) },
                onCallContact = onCallContact
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().testTag("deliveries_items_section")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = strings.itemsAndNotesTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${strings.itemsCountLabel} (${delivery.itemCount}): ${delivery.itemSummary}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!delivery.deliveryNotes.isNullOrBlank()) {
                        Text(
                            text = "${strings.notesLabel}: ${delivery.deliveryNotes}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            DeliveriesPaymentSection(delivery = delivery, strings = strings)

            if (activeVerification?.isServerConflictPendingResolution == true) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StatusError.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("deliveries_verification_conflict_badge")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ReportProblem,
                                contentDescription = null,
                                tint = StatusError,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.serverOutcomeConflictBadge,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = strings.serverOutcomeConflictBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else if (activeVerification?.isPendingServerAck == true) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StatusWarning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("deliveries_verification_pending_badge")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Schedule,
                                contentDescription = null,
                                tint = StatusWarning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.verificationPendingBadge,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = strings.verificationPendingHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onRetryPendingVerification,
                            enabled = !isActionInProgress,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("deliveries_retry_verification_btn")
                        ) {
                            Text(
                                text = strings.retryVerificationStatusAction,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (activeExceptionalOutbox != null || activeVerification?.isExceptional == true) {
                val isOutboxPending = activeExceptionalOutbox?.isPendingSync == true
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StatusError.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("deliveries_verification_exceptional_badge")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ReportProblem,
                                contentDescription = null,
                                tint = StatusError,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = if (isOutboxPending) {
                                        strings.exceptionalOutboxPendingBadge
                                    } else {
                                        strings.verificationExceptionalBadge
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (isOutboxPending) {
                                        strings.exceptionalOutboxPendingMessage(
                                            isOnline = isOnline,
                                            lastFailureReason = activeExceptionalOutbox.lastFailureReason
                                        )
                                    } else {
                                        strings.verificationExceptionalHint
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = strings.exceptionalActiveLockNotice,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StatusError,
                                    modifier = Modifier.testTag("deliveries_exceptional_active_lock_notice")
                                )
                            }
                        }
                        if (isOutboxPending) {
                            OutlinedButton(
                                onClick = onRetryExceptionalSync,
                                enabled = !isActionInProgress,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, StatusError.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("deliveries_retry_exceptional_sync_btn")
                            ) {
                                Text(
                                    text = strings.exceptionalOutboxRetryAction,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (delivery.stage == DeliveryStage.ARRIVED_AT_DROPOFF) {
                val verifyLabel = if (
                    activeVerification?.isPendingServerAck == true ||
                    activeVerification?.isExceptional == true ||
                    activeVerification?.isServerConflictPendingResolution == true ||
                    activeExceptionalOutbox != null
                ) {
                    strings.resumeVerificationAction
                } else {
                    strings.stageActionVerifyDelivery
                }
                ZelligeGradientButton(
                    onClick = onVerifyDelivery,
                    enabled = !isActionInProgress,
                    modifier = Modifier.fillMaxWidth().testTag("deliveries_verify_delivery_btn")
                ) {
                    if (isActionInProgress) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp).testTag("deliveries_action_progress")
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Filled.QrCodeScanner,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(
                        text = verifyLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            } else {
                val nextStageLabel = strings.nextStageActionLabel(delivery.stage)
                if (nextStageLabel != null) {
                    ZelligeGradientButton(
                        onClick = onAdvanceDeliveryStage,
                        enabled = !isActionInProgress,
                        modifier = Modifier.fillMaxWidth().testTag("deliveries_advance_stage_btn")
                    ) {
                        if (isActionInProgress) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp).testTag("deliveries_action_progress")
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = nextStageLabel,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveriesLocationBlock(
    title: String,
    point: LocationPoint,
    icon: ImageVector,
    iconTint: Color,
    strings: RiderStrings,
    sectionTag: String,
    mapsButtonTag: String,
    callButtonTag: String,
    onOpenMaps: () -> Unit,
    onCallContact: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.16f)),
        modifier = Modifier.fillMaxWidth().testTag(sectionTag)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = iconTint.copy(alpha = 0.14f),
                    modifier = Modifier.size(32.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(text = title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(text = point.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text(text = point.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (point.contactName.isNotBlank()) {
                        Text(text = point.contactName, style = MaterialTheme.typography.labelSmall, color = ZelligeArchGold)
                    }
                    if (!point.contactPhone.isNullOrBlank()) {
                        Text(text = point.contactPhone, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenMaps,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(mapsButtonTag)
                ) {
                    Icon(imageVector = Icons.Filled.Directions, contentDescription = null, tint = ZelligeArchGold, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = strings.openMapsAction, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (!point.contactPhone.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = { onCallContact(point.contactPhone) },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag(callButtonTag)
                    ) {
                        Icon(imageVector = Icons.Filled.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = strings.callContactAction, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveriesPaymentSection(delivery: ActiveDelivery, strings: RiderStrings) {
    val totalEarningsCentimes = delivery.baseDeliveryFeeCentimes + delivery.tipCentimes
    val paymentLabel = when (delivery.paymentType) {
        DeliveryPaymentType.CASH_ON_DELIVERY -> strings.paymentCodLabel
        DeliveryPaymentType.PREPAID -> strings.paymentPrepaidLabel
    }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("deliveries_payment_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = strings.paymentInfoTitle,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ZelligeTerracottaStart.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, ZelligeTerracottaStart.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = strings.riderEarningsLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = formatCentimesMad(totalEarningsCentimes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ZelligeTerracottaStart,
                        modifier = Modifier.testTag("deliveries_active_earnings")
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = "${strings.baseFeeLabel}: ${formatCentimesMad(delivery.baseDeliveryFeeCentimes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${strings.todayTipsLabel}: ${formatCentimesMad(delivery.tipCentimes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                StatusWarning.copy(alpha = 0.12f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            border = if (delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f))
            } else null,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Payments,
                        contentDescription = null,
                        tint = if (delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) StatusWarning else ZelligeArchGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(text = paymentLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
                if (delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.codCashToCollectLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatCentimesMad(delivery.expectedCodCentimes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StatusWarning,
                            modifier = Modifier.testTag("deliveries_active_cod_amount")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyActiveDeliveryCard(
    strings: RiderStrings,
    onNavigateToHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("rider_deliveries_empty_active")
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(48.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(imageVector = Icons.Filled.DeliveryDining, contentDescription = null, tint = ZelligeArchGold, modifier = Modifier.size(24.dp))
                }
            }
            Text(
                text = strings.noActiveDeliveryTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = strings.noActiveDeliverySubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            OutlinedButton(
                onClick = onNavigateToHome,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = ZelligeArchGold),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("deliveries_back_to_home_btn")
            ) {
                Icon(imageVector = Icons.Filled.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = strings.backToHomeAction, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun DeliveryHistoryHeaderRow(
    count: Int,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.padding(top = 4.dp).testTag("rider_deliveries_history_header"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(imageVector = Icons.Filled.History, contentDescription = null, tint = ZelligeArchGold, modifier = Modifier.size(20.dp))
            Text(
                text = strings.completedDeliveriesTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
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
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp).testTag("rider_deliveries_history_count")
            )
        }
    }
}

@Composable
private fun EmptyHistoryCard(strings: RiderStrings, modifier: Modifier = Modifier) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.18f)),
        modifier = modifier.testTag("rider_deliveries_empty_history")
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
private fun CompletedDeliveryHistoryCard(
    delivery: CompletedDelivery,
    strings: RiderStrings,
    formatTimestamp: (Long) -> String,
    modifier: Modifier = Modifier
) {
    val totalEarningsCentimes = delivery.baseDeliveryFeeCentimes + delivery.tipCentimes
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("history_item_${delivery.deliveryId}")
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

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = if (delivery.distanceKm > 0.0) "${String.format(Locale.US, "%.1f", delivery.distanceKm)} ${strings.kmUnit}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${strings.riderEarningsLabel}: ${formatCentimesMad(totalEarningsCentimes)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ZelligeTerracottaStart,
                    modifier = Modifier.testTag("history_earnings_${delivery.deliveryId}")
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "${strings.baseFeeLabel}: ${formatCentimesMad(delivery.baseDeliveryFeeCentimes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${strings.todayTipsLabel}: ${formatCentimesMad(delivery.tipCentimes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            modifier = Modifier.testTag("history_cod_${delivery.deliveryId}")
                        )
                    }
                }
            }
        }
    }
}

private fun latestMilestoneText(
    delivery: ActiveDelivery,
    strings: RiderStrings,
    formatTimestamp: (Long) -> String
): String? = when {
    delivery.completedAtMillis != null -> "${strings.completedAtLabel}: ${formatTimestamp(delivery.completedAtMillis)}"
    delivery.arrivedAtDropoffAtMillis != null -> "${strings.arrivedAtDropoffAtLabel}: ${formatTimestamp(delivery.arrivedAtDropoffAtMillis)}"
    delivery.pickedUpAtMillis != null -> "${strings.pickedUpAtLabel}: ${formatTimestamp(delivery.pickedUpAtMillis)}"
    delivery.arrivedAtPickupAtMillis != null -> "${strings.arrivedAtPickupAtLabel}: ${formatTimestamp(delivery.arrivedAtPickupAtMillis)}"
    else -> null
}
