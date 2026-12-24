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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.DeliveryDining
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.EarningsBreakdown
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.OfferExpirationEvaluator
import com.example.domain.location.LocationTrackingUiState
import com.example.domain.location.RiderLocationState
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.i18n.RiderStrings
import com.example.ui.components.DeliveryProgressStepper
import com.example.ui.components.LiveTrackingStatusContent
import com.example.ui.components.LocationPermissionAccessState
import com.example.ui.components.LocationPermissionActionButton
import com.example.ui.components.LocationPermissionRationaleDialog
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.components.formatCentimesMad
import com.example.ui.components.rememberLocationPermissionController
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.components.CodBlockedWarningBanner
import com.example.ui.viewmodel.RiderActionError
import com.example.ui.viewmodel.RiderUiState
import java.util.Locale

@Composable
fun RiderHomeScreen(
    uiState: RiderUiState,
    riderName: String,
    onNavigateToProfile: () -> Unit,
    onGoOnline: () -> Unit,
    onGoOffline: () -> Unit,
    onAcceptOffer: (String) -> Unit,
    onDeclineOffer: (String) -> Unit,
    onExpireOffer: (String) -> Unit,
    onAdvanceDeliveryStage: () -> Unit,
    onDismissError: () -> Unit,
    onVerifyDelivery: () -> Unit = {},
    onRetryPendingVerification: () -> Unit = {},
    onRetryExceptionalSync: () -> Unit = {},
    onRefreshLocation: (() -> Unit)? = null,
    liveTrackingState: LocationTrackingUiState = LocationTrackingUiState(),
    currentTimeProvider: () -> Long = { System.currentTimeMillis() },
    modifier: Modifier = Modifier,
    showCodBlockedBanner: Boolean = false,
    onDismissCodBlockedBanner: () -> Unit = {}
) {
    val strings = LocalRiderStrings.current
    val locationPermission = rememberLocationPermissionController(onRefreshLocation)
    var showLocationRationaleDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("rider_home_screen"),
        contentPadding = PaddingValues(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (uiState.isLoading) {
            item {
                RiderHomeLoadingCard(
                    loadingLabel = strings.loadingLabel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                )
            }
            return@LazyColumn
        }

        val actionError = uiState.actionError
        if (actionError != null) {
            item {
                RiderErrorBanner(
                    error = actionError,
                    strings = strings,
                    onDismiss = onDismissError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                )
            }
        }

        if (showCodBlockedBanner) {
            item {
                CodBlockedWarningBanner(
                    onDismiss = onDismissCodBlockedBanner,
                    modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                )
            }
        }

        item {
            RiderHomeHeaderCard(
                riderName = riderName,
                isOnline = uiState.isOnline,
                strings = strings,
                onNavigateToProfile = onNavigateToProfile,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            )
        }

        item {
            RiderAvailabilityCard(
                availability = uiState.availability,
                hasActiveDelivery = uiState.activeDelivery != null,
                isActionInProgress = uiState.isActionInProgress,
                strings = strings,
                onGoOnline = {
                    if (onRefreshLocation != null &&
                        uiState.locationState is RiderLocationState.PermissionMissing
                    ) {
                        showLocationRationaleDialog = true
                    }
                    onGoOnline()
                },
                onGoOffline = onGoOffline,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            )
        }

        val activeDelivery = uiState.activeDelivery
        val pendingOffer = uiState.pendingOffer
        item {
            when {
                activeDelivery != null -> {
                    ActiveDeliveryCard(
                        delivery = activeDelivery,
                        activeVerification = uiState.activeVerification,
                        activeExceptionalOutbox = uiState.activeExceptionalOutbox,
                        isOnline = uiState.isOnline,
                        isActionInProgress = uiState.isActionInProgress || uiState.isVerifyingDelivery,
                        strings = strings,
                        onAdvanceDeliveryStage = onAdvanceDeliveryStage,
                        onVerifyDelivery = onVerifyDelivery,
                        onRetryPendingVerification = onRetryPendingVerification,
                        onRetryExceptionalSync = onRetryExceptionalSync,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }

                pendingOffer != null -> {
                    PendingOfferCard(
                        offer = pendingOffer,
                        isActionInProgress = uiState.isActionInProgress,
                        nowMillis = currentTimeProvider(),
                        strings = strings,
                        onAcceptOffer = { onAcceptOffer(pendingOffer.offerId) },
                        onDeclineOffer = { onDeclineOffer(pendingOffer.offerId) },
                        onExpireOffer = { onExpireOffer(pendingOffer.offerId) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }

                else -> {
                    IdleWaitingCard(
                        availability = uiState.availability,
                        strings = strings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
            }
        }

        item {
            TodayPerformanceCard(
                today = uiState.earningsSummary.today,
                strings = strings,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            )
        }

        item {
            RiderLocationStatusCard(
                locationState = uiState.locationState,
                liveTrackingState = liveTrackingState,
                permissionAccessState = locationPermission.accessState,
                onRequestLocationPermission = locationPermission.requestPermission,
                onOpenLocationSettings = locationPermission.openSettings,
                strings = strings,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            )
        }
    }

    if (showLocationRationaleDialog) {
        LocationPermissionRationaleDialog(
            accessState = locationPermission.accessState,
            strings = strings,
            onAllowClick = {
                showLocationRationaleDialog = false
                if (locationPermission.accessState == LocationPermissionAccessState.PERMANENTLY_DENIED) {
                    locationPermission.openSettings()
                } else {
                    locationPermission.requestPermission()
                }
            },
            onLaterClick = { showLocationRationaleDialog = false }
        )
    }
}

@Composable
private fun RiderHomeLoadingCard(
    loadingLabel: String,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("rider_home_loading")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                color = ZelligeTerracottaStart,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = loadingLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RiderErrorBanner(
    error: RiderActionError,
    strings: RiderStrings,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = modifier.testTag("rider_home_error_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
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
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("rider_home_dismiss_error_btn")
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
private fun RiderHomeHeaderCard(
    riderName: String,
    isOnline: Boolean,
    strings: RiderStrings,
    onNavigateToProfile: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
        modifier = modifier.testTag("rider_home_header")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = ZelligeTerracottaStart.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.3f))
                ) {
                    Text(
                        text = strings.riderRoleBadge,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ZelligeArchGold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                val greeting = if (riderName.isNotBlank()) {
                    "${strings.homeGreetingPrefix}, $riderName"
                } else {
                    strings.homeGreetingPrefix
                }
                Text(
                    text = greeting,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val statusColor = if (isOnline) StatusSuccess else StatusWarning
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .semantics(mergeDescendants = true) {}
                        .testTag("rider_home_connectivity_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = if (isOnline) strings.connectedLabel else strings.offlineNetworkLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(
                onClick = onNavigateToProfile,
                modifier = Modifier.testTag("rider_home_profile_btn")
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.35f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = strings.openProfileContentDescription,
                        tint = ZelligeArchGold,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun RiderAvailabilityCard(
    availability: RiderAvailability,
    hasActiveDelivery: Boolean,
    isActionInProgress: Boolean,
    strings: RiderStrings,
    onGoOnline: () -> Unit,
    onGoOffline: () -> Unit,
    modifier: Modifier = Modifier
) {
    val effectiveAvailability = if (hasActiveDelivery) {
        RiderAvailability.ON_DELIVERY
    } else {
        availability
    }
    val statusColor = when (effectiveAvailability) {
        RiderAvailability.OFFLINE -> MaterialTheme.colorScheme.onSurfaceVariant
        RiderAvailability.ONLINE_IDLE -> StatusSuccess
        RiderAvailability.ON_DELIVERY -> ZelligeTerracottaStart
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
        modifier = modifier.testTag("rider_home_availability_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = strings.availabilitySectionTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = strings.availabilityLabel(effectiveAvailability),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("rider_availability_status_text")
                        )
                    }
                }

                if (isActionInProgress) {
                    CircularProgressIndicator(
                        color = ZelligeTerracottaStart,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier
                            .size(20.dp)
                            .testTag("rider_availability_progress")
                    )
                }
            }

            when (effectiveAvailability) {
                RiderAvailability.OFFLINE -> {
                    ZelligeGradientButton(
                        onClick = onGoOnline,
                        enabled = !isActionInProgress,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rider_go_online_btn")
                    ) {
                        Text(
                            text = strings.goOnlineAction,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                RiderAvailability.ONLINE_IDLE -> {
                    OutlinedButton(
                        onClick = onGoOffline,
                        enabled = !isActionInProgress,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("rider_go_offline_btn")
                    ) {
                        Text(
                            text = strings.goOfflineAction,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                RiderAvailability.ON_DELIVERY -> Unit
            }
        }
    }
}

@Composable
private fun ActiveDeliveryCard(
    delivery: ActiveDelivery,
    activeVerification: DeliveryVerificationRecord?,
    activeExceptionalOutbox: ExceptionalDeliveryOutboxRecord?,
    isOnline: Boolean,
    isActionInProgress: Boolean,
    strings: RiderStrings,
    onAdvanceDeliveryStage: () -> Unit,
    onVerifyDelivery: () -> Unit,
    onRetryPendingVerification: () -> Unit,
    onRetryExceptionalSync: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeStages = listOf(
        DeliveryStage.EN_ROUTE_TO_PICKUP,
        DeliveryStage.ARRIVED_AT_PICKUP,
        DeliveryStage.EN_ROUTE_TO_DROPOFF,
        DeliveryStage.ARRIVED_AT_DROPOFF,
        DeliveryStage.DELIVERED
    )
    val stepLabels = activeStages.map { strings.deliveryStageLabel(it) }
    val currentStepIndex = activeStages.indexOf(delivery.stage).coerceAtLeast(0)

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, ZelligeTerracottaStart.copy(alpha = 0.55f)),
        modifier = modifier.testTag("rider_active_delivery_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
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

            Text(
                text = strings.deliveryStageLabel(delivery.stage),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("rider_active_stage_label")
            )

            DeliveryProgressStepper(
                stepLabels = stepLabels,
                currentStepIndex = currentStepIndex,
                isCompleted = delivery.stage == DeliveryStage.DELIVERED
            )

            HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.16f))

            LocationPointRow(
                title = strings.pickupLabel,
                point = delivery.pickupLocation,
                icon = Icons.Filled.Storefront,
                iconTint = ZelligeArchGold
            )

            LocationPointRow(
                title = strings.dropoffLabel,
                point = delivery.dropoffLocation,
                icon = Icons.Filled.Place,
                iconTint = ZelligeTerracottaStart
            )

            ItemsAndNotesBlock(
                itemCount = delivery.itemCount,
                itemSummary = delivery.itemSummary,
                notes = delivery.deliveryNotes,
                strings = strings
            )

            PaymentAndCompensationBox(
                paymentType = delivery.paymentType,
                baseFeeCentimes = delivery.baseDeliveryFeeCentimes,
                tipCentimes = delivery.tipCentimes,
                expectedCodCentimes = delivery.expectedCodCentimes,
                earningsHeaderLabel = strings.estimatedEarningsLabel,
                codTestTag = "rider_active_cod_amount",
                earningsTestTag = "rider_active_earnings_amount",
                strings = strings
            )

            if (activeVerification?.isServerConflictPendingResolution == true) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = StatusError.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rider_verification_conflict_badge")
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
                        .testTag("rider_verification_pending_badge")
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
                                .testTag("rider_retry_verification_btn")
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
                        .semantics(mergeDescendants = true) {}
                        .testTag("rider_verification_exceptional_badge")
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
                                    modifier = Modifier.testTag("rider_exceptional_active_lock_notice")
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
                                    .testTag("rider_retry_exceptional_sync_btn")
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rider_verify_delivery_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.QrCodeScanner,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("rider_advance_stage_btn")
                    ) {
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
private fun PendingOfferCard(
    offer: DeliveryOffer,
    isActionInProgress: Boolean,
    nowMillis: Long,
    strings: RiderStrings,
    onAcceptOffer: () -> Unit,
    onDeclineOffer: () -> Unit,
    onExpireOffer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val evaluation = OfferExpirationEvaluator.evaluate(offer, nowMillis)
    val isValidOffer = evaluation.isValid

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (isValidOffer) ZelligeGold.copy(alpha = 0.5f)
            else StatusWarning.copy(alpha = 0.55f)
        ),
        modifier = modifier.testTag("rider_pending_offer_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val badgeColor = if (isValidOffer) ZelligeArchGold else StatusWarning
                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeColor.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
                    modifier = if (!isValidOffer) {
                        Modifier.testTag("rider_offer_expired_badge")
                    } else Modifier
                ) {
                    Text(
                        text = if (isValidOffer) strings.pendingOfferLabel else strings.offerExpiredStatus,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }

                Text(
                    text = "#${offer.orderNumber}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OfferMetricPill(
                    label = strings.pickupEtaLabel,
                    value = "${offer.pickupEtaMinutes} ${strings.minutesUnit}",
                    modifier = Modifier.weight(1f)
                )
                OfferMetricPill(
                    label = strings.tripDurationLabel,
                    value = "${offer.estimatedTripMinutes} ${strings.minutesUnit}",
                    modifier = Modifier.weight(1f)
                )
                OfferMetricPill(
                    label = strings.distanceLabel,
                    value = "${String.format(Locale.US, "%.1f", offer.distanceKm)} ${strings.kmUnit}",
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.16f))

            LocationPointRow(
                title = strings.pickupLabel,
                point = offer.pickupLocation,
                icon = Icons.Filled.Storefront,
                iconTint = ZelligeArchGold
            )

            LocationPointRow(
                title = strings.dropoffLabel,
                point = offer.dropoffLocation,
                icon = Icons.Filled.Place,
                iconTint = ZelligeTerracottaStart
            )

            ItemsAndNotesBlock(
                itemCount = offer.itemCount,
                itemSummary = offer.itemSummary,
                notes = offer.deliveryNotes,
                strings = strings
            )

            PaymentAndCompensationBox(
                paymentType = offer.paymentType,
                baseFeeCentimes = offer.baseDeliveryFeeCentimes,
                tipCentimes = offer.estimatedTipCentimes,
                expectedCodCentimes = offer.expectedCodCentimes,
                earningsHeaderLabel = strings.estimatedEarningsLabel,
                codTestTag = "rider_offer_cod_amount",
                earningsTestTag = "rider_offer_estimated_earnings",
                strings = strings
            )

            if (!isValidOffer) {
                OutlinedButton(
                    onClick = onExpireOffer,
                    enabled = !isActionInProgress,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("rider_expire_offer_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = strings.refreshOfferAction,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDeclineOffer,
                    enabled = !isActionInProgress,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("rider_decline_offer_btn")
                ) {
                    Text(
                        text = strings.declineOfferAction,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                ZelligeGradientButton(
                    onClick = onAcceptOffer,
                    enabled = !isActionInProgress && isValidOffer,
                    height = 48.dp,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rider_accept_offer_btn")
                ) {
                    Text(
                        text = strings.acceptOfferAction,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun IdleWaitingCard(
    availability: RiderAvailability,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    val hint = when (availability) {
        RiderAvailability.ONLINE_IDLE -> strings.waitingForOffersHint
        RiderAvailability.OFFLINE,
        RiderAvailability.ON_DELIVERY -> strings.goOnlineToReceiveOffersHint
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("rider_idle_waiting_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = ZelligeArchGold,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Text(
                text = strings.noOfferAvailable,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TodayPerformanceCard(
    today: EarningsBreakdown,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
        modifier = modifier.testTag("rider_home_earnings_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AccountBalanceWallet,
                    contentDescription = null,
                    tint = ZelligeArchGold,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = strings.todayPerformanceTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = strings.todayDeliveriesLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${today.deliveryCount}",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("rider_today_delivery_count")
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = strings.todayTotalEarningsLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = formatCentimesMad(today.totalEarningsCentimes),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = ZelligeTerracottaStart,
                            modifier = Modifier.testTag("rider_today_total_earnings")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${strings.todayBaseFeesLabel}: ${formatCentimesMad(today.baseFeesCentimes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${strings.todayTipsLabel}: ${formatCentimesMad(today.tipsCentimes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (today.deliveryCount == 0) {
                Text(
                    text = strings.todayEmptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("rider_today_empty_hint")
                )
            }
        }
    }
}

@Composable
private fun RiderLocationStatusCard(
    locationState: RiderLocationState,
    liveTrackingState: LocationTrackingUiState,
    permissionAccessState: LocationPermissionAccessState,
    onRequestLocationPermission: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    val statusColor = when (locationState) {
        is RiderLocationState.Available -> StatusSuccess
        RiderLocationState.PermissionMissing,
        RiderLocationState.Unavailable -> StatusWarning
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.18f)),
        modifier = modifier.testTag("rider_home_location_status")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.LocationOn,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(20.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = strings.locationSectionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = strings.locationStatusMessage(locationState),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (locationState is RiderLocationState.Available) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "%.4f, %.4f",
                                locationState.coordinates.latitude,
                                locationState.coordinates.longitude
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            LiveTrackingStatusContent(trackingState = liveTrackingState)
            if (locationState is RiderLocationState.PermissionMissing) {
                LocationPermissionActionButton(
                    accessState = permissionAccessState,
                    strings = strings,
                    onRequestPermission = onRequestLocationPermission,
                    onOpenSettings = onOpenLocationSettings
                )
            }
        }
    }
}

@Composable
private fun OfferMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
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
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LocationPointRow(
    title: String,
    point: LocationPoint,
    icon: ImageVector,
    iconTint: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            shape = CircleShape,
            color = iconTint.copy(alpha = 0.14f),
            modifier = Modifier.size(32.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = point.label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = point.address,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (point.contactName.isNotBlank()) {
                Text(
                    text = point.contactName,
                    style = MaterialTheme.typography.labelSmall,
                    color = ZelligeArchGold
                )
            }
        }
    }
}

@Composable
private fun ItemsAndNotesBlock(
    itemCount: Int,
    itemSummary: String,
    notes: String?,
    strings: RiderStrings
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "${strings.itemsCountLabel} ($itemCount): $itemSummary",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!notes.isNullOrBlank()) {
                Text(
                    text = "${strings.notesLabel}: $notes",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PaymentAndCompensationBox(
    paymentType: DeliveryPaymentType,
    baseFeeCentimes: Long,
    tipCentimes: Long,
    expectedCodCentimes: Long,
    earningsHeaderLabel: String,
    codTestTag: String,
    earningsTestTag: String,
    strings: RiderStrings
) {
    val totalRiderEarningsCentimes = baseFeeCentimes + tipCentimes
    val paymentLabel = when (paymentType) {
        DeliveryPaymentType.CASH_ON_DELIVERY -> strings.paymentCodLabel
        DeliveryPaymentType.PREPAID -> strings.paymentPrepaidLabel
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = ZelligeTerracottaStart.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, ZelligeTerracottaStart.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = earningsHeaderLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = formatCentimesMad(totalRiderEarningsCentimes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ZelligeTerracottaStart,
                        modifier = Modifier.testTag(earningsTestTag)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${strings.baseFeeLabel}: ${formatCentimesMad(baseFeeCentimes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${strings.estimatedTipLabel}: ${formatCentimesMad(tipCentimes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                StatusWarning.copy(alpha = 0.12f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            border = if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f))
            } else null,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Payments,
                        contentDescription = null,
                        tint = if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                            StatusWarning
                        } else {
                            ZelligeArchGold
                        },
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = paymentLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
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
                            text = formatCentimesMad(expectedCodCentimes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = StatusWarning,
                            modifier = Modifier.testTag(codTestTag)
                        )
                    }
                }
            }
        }
    }
}
