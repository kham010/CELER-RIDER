package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.domain.verification.DeliveryOtpValidator
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.OtpInputValidation
import com.example.domain.verification.VerificationFailureReason
import com.example.i18n.RiderStrings
import com.example.ui.components.CameraQrPreview
import com.example.ui.components.CodCashInputCard
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.components.formatCentimesMad
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeGold
import com.example.ui.components.DemoCredentialsCollapsibleCard
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.ui.viewmodel.RiderUiState
import com.example.ui.viewmodel.VerificationUiFeedback

enum class VerificationScreenMode {
    QR_SCANNER,
    OTP_ENTRY,
    EXCEPTIONAL_DELIVERY
}

@Composable
fun DeliveryVerificationScreen(
    uiState: RiderUiState,
    onBack: () -> Unit,
    onSubmitQrPayload: (String) -> Unit,
    onSubmitOtp: (String) -> Unit,
    onRetryPendingVerification: () -> Unit,
    onReportExceptionalDelivery: (ExceptionalDeliveryReason, String?) -> Unit,
    onClearFeedback: () -> Unit,
    onRetryExceptionalOutbox: () -> Unit = {},
    onCancelOfflinePendingVerification: () -> Unit = {},
    onReportCodCashCollected: ((Long) -> Unit)? = null,
    initialMode: VerificationScreenMode = VerificationScreenMode.QR_SCANNER,
    cameraPermissionOverride: Boolean? = null,
    cameraPermissionDeniedOverride: Boolean? = null,
    cameraPreviewContent: (@Composable (isScanningActive: Boolean, isTorchEnabled: Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current
    val context = LocalContext.current

    BackHandler(onBack = onBack)

    var selectedMode by rememberSaveable { mutableStateOf(initialMode) }
    var otpInput by rememberSaveable { mutableStateOf("") }
    var selectedExceptionalReason by rememberSaveable {
        mutableStateOf(
            if (!uiState.isOnline) {
                ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE
            } else {
                ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE
            }
        )
    }
    var exceptionalNote by rememberSaveable { mutableStateOf("") }
    var isTorchEnabled by rememberSaveable { mutableStateOf(false) }
    var isCameraUnavailable by rememberSaveable { mutableStateOf(false) }
    var hasRequestedPermission by rememberSaveable {
        mutableStateOf(cameraPermissionDeniedOverride ?: false)
    }
    var hasCameraPermission by rememberSaveable {
        mutableStateOf(
            cameraPermissionOverride ?: (
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                )
        )
    }

    val effectiveCameraPermission = cameraPermissionOverride ?: hasCameraPermission
    val effectivePermissionDenied = cameraPermissionDeniedOverride
        ?: (hasRequestedPermission && !effectiveCameraPermission)

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasRequestedPermission = true
        hasCameraPermission = granted
    }

    val activeDelivery = uiState.activeDelivery
    val activeVerification = uiState.activeVerification
    val feedback = uiState.verificationFeedback

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("delivery_verification_screen")
    ) {
        VerificationTopHeader(
            orderNumber = activeDelivery?.orderNumber ?: (feedback as? VerificationUiFeedback.VerifiedSuccess)?.orderNumber,
            strings = strings,
            onBack = onBack
        )

        HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.16f))

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("verification_scroll_list"),
            contentPadding = PaddingValues(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.isVerifyingDelivery) {
                item {
                    VerificationProgressCard(
                        strings = strings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
            }

            val activeOutbox = uiState.activeExceptionalOutbox

            if (feedback is VerificationUiFeedback.VerifiedSuccess) {
                item {
                    VerificationSuccessCard(
                        orderNumber = feedback.orderNumber,
                        strings = strings,
                        onDone = {
                            onClearFeedback()
                            onBack()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
                return@LazyColumn
            }

            if (feedback is VerificationUiFeedback.ServerOutcomeConflict ||
                activeVerification?.isServerConflictPendingResolution == true
            ) {
                val conflictOutbox = (feedback as? VerificationUiFeedback.ServerOutcomeConflict)?.outboxRecord
                    ?: activeOutbox
                item {
                    ServerOutcomeConflictCard(
                        outboxRecord = conflictOutbox,
                        isOnline = uiState.isOnline,
                        isActionInProgress = uiState.isVerifyingDelivery,
                        strings = strings,
                        onRetryOutbox = onRetryExceptionalOutbox,
                        onDone = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
                return@LazyColumn
            }

            val isExceptionalRecorded = feedback is VerificationUiFeedback.ExceptionalDeliveryEscalated ||
                activeOutbox != null ||
                activeVerification?.isExceptional == true
            val hasPendingVerification = feedback is VerificationUiFeedback.PendingServerConfirmation ||
                activeVerification?.isPendingServerAck == true

            if (isExceptionalRecorded && !hasPendingVerification) {
                val outbox = (feedback as? VerificationUiFeedback.ExceptionalDeliveryEscalated)?.outboxRecord
                    ?: activeOutbox
                item {
                    ExceptionalConfirmedCard(
                        record = activeVerification,
                        outboxRecord = outbox,
                        isOnline = uiState.isOnline,
                        isActionInProgress = uiState.isVerifyingDelivery,
                        strings = strings,
                        onRetryOutbox = onRetryExceptionalOutbox,
                        onDone = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
                return@LazyColumn
            }

            if (activeDelivery == null) {
                item {
                    NoActiveVerificationDeliveryCard(
                        strings = strings,
                        onBack = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
                return@LazyColumn
            }

            item {
                VerificationDeliverySummaryBanner(
                    delivery = activeDelivery,
                    strings = strings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                )
            }

            val canCancelOfflinePending = activeVerification?.isPendingServerAck == true &&
                activeVerification.failureReason == VerificationFailureReason.NETWORK_UNAVAILABLE &&
                !isExceptionalRecorded

            if (hasPendingVerification) {
                val pendingRecord = (feedback as? VerificationUiFeedback.PendingServerConfirmation)?.record
                    ?: activeVerification
                val isOffline = (feedback as? VerificationUiFeedback.PendingServerConfirmation)?.isOffline
                    ?: (!uiState.isOnline || pendingRecord?.failureReason == VerificationFailureReason.NETWORK_UNAVAILABLE)
                val switchTargetMode = if (pendingRecord?.method == DeliveryVerificationMethod.OTP) {
                    VerificationScreenMode.QR_SCANNER
                } else {
                    VerificationScreenMode.OTP_ENTRY
                }
                item {
                    PendingVerificationCard(
                        isOffline = isOffline,
                        isActionInProgress = uiState.isVerifyingDelivery,
                        showSwitchActions = !isExceptionalRecorded,
                        canSwitchOfflineMethod = canCancelOfflinePending,
                        switchActionLabel = if (switchTargetMode == VerificationScreenMode.QR_SCANNER) {
                            strings.scanQrTabLabel
                        } else {
                            strings.enterOtpTabLabel
                        },
                        strings = strings,
                        onRetryStatus = onRetryPendingVerification,
                        onRecordOfflineException = {
                            val methodLabel = pendingRecord?.method?.name ?: selectedMode.name
                            onReportExceptionalDelivery(
                                ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
                                "Offline verification failure ($methodLabel)"
                            )
                        },
                        onSwitchMethod = {
                            onCancelOfflinePendingVerification()
                            onClearFeedback()
                            selectedMode = switchTargetMode
                        },
                        onSwitchToExceptional = {
                            onClearFeedback()
                            selectedMode = VerificationScreenMode.EXCEPTIONAL_DELIVERY
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
            }

            if (isExceptionalRecorded) {
                val outbox = (feedback as? VerificationUiFeedback.ExceptionalDeliveryEscalated)?.outboxRecord
                    ?: activeOutbox
                item {
                    ExceptionalConfirmedCard(
                        record = activeVerification,
                        outboxRecord = outbox,
                        isOnline = uiState.isOnline,
                        isActionInProgress = uiState.isVerifyingDelivery,
                        strings = strings,
                        onRetryOutbox = onRetryExceptionalOutbox,
                        onDone = onBack,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
                return@LazyColumn
            }

            if (feedback is VerificationUiFeedback.VerificationRejected) {
                item {
                    VerificationRejectedCard(
                        reason = feedback.reason,
                        remainingOtpAttempts = feedback.remainingOtpAttempts,
                        orderNumber = activeDelivery.orderNumber,
                        strings = strings,
                        onRetryScan = {
                            onClearFeedback()
                            selectedMode = VerificationScreenMode.QR_SCANNER
                        },
                        onSwitchToOtp = {
                            onClearFeedback()
                            selectedMode = VerificationScreenMode.OTP_ENTRY
                        },
                        onSwitchToExceptional = {
                            onClearFeedback()
                            selectedMode = VerificationScreenMode.EXCEPTIONAL_DELIVERY
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
            }

            if (feedback is VerificationUiFeedback.PendingAttemptConflict) {
                item {
                    PendingAttemptConflictCard(
                        isActionInProgress = uiState.isVerifyingDelivery,
                        strings = strings,
                        onRetryPending = onRetryPendingVerification,
                        onSwitchToExceptional = {
                            onClearFeedback()
                            selectedMode = VerificationScreenMode.EXCEPTIONAL_DELIVERY
                        },
                        onDismiss = onClearFeedback,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
            }

            if (feedback is VerificationUiFeedback.DuplicateScanIgnored) {
                item {
                    DuplicateScanBanner(
                        strings = strings,
                        onDismiss = onClearFeedback,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
            }

            val isCodGateLocked = onReportCodCashCollected != null &&
                activeDelivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY &&
                activeDelivery.reportedCashCollectedCentimes == null
            if (onReportCodCashCollected != null &&
                activeDelivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY
            ) {
                item {
                    CodCashInputCard(
                        delivery = activeDelivery,
                        isVerificationCompleted = activeVerification?.isVerified == true,
                        codCashError = uiState.codCashError,
                        strings = strings,
                        onReportCodCashCollected = onReportCodCashCollected,
                        modifier = Modifier.fillMaxWidth().widthIn(max = 600.dp)
                    )
                }
            }

            item {
                val allowQrOtpSwitching = !hasPendingVerification || canCancelOfflinePending
                VerificationModeSelector(
                    selectedMode = selectedMode,
                    allowQrOtpSwitching = allowQrOtpSwitching,
                    codGateLocked = isCodGateLocked,
                    strings = strings,
                    onSelectMode = { mode ->
                        if (mode != VerificationScreenMode.EXCEPTIONAL_DELIVERY &&
                            hasPendingVerification &&
                            canCancelOfflinePending
                        ) {
                            onCancelOfflinePendingVerification()
                        }
                        onClearFeedback()
                        selectedMode = mode
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 600.dp)
                )
            }

            val demoCredentials = uiState.demoActiveCredentials
            if (uiState.demoModeEnabled && demoCredentials != null) {
                item {
                    DemoCredentialsCollapsibleCard(
                        credentials = demoCredentials,
                        actionsEnabled = !isCodGateLocked,
                        onFillOtp = { otp ->
                            otpInput = otp
                            onClearFeedback()
                            selectedMode = VerificationScreenMode.OTP_ENTRY
                        },
                        onSubmitDemoQr = { payload ->
                            onClearFeedback()
                            onSubmitQrPayload(payload)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                    )
                }
            }

            when (selectedMode) {
                VerificationScreenMode.QR_SCANNER -> {
                    item {
                        val isScanningActive = !isCodGateLocked && !uiState.isVerifyingDelivery &&
                            feedback !is VerificationUiFeedback.VerificationRejected &&
                            feedback !is VerificationUiFeedback.PendingServerConfirmation &&
                            feedback !is VerificationUiFeedback.PendingAttemptConflict
                        QrVerificationSection(
                            codGateLocked = isCodGateLocked,
                            hasCameraPermission = effectiveCameraPermission,
                            permissionDenied = effectivePermissionDenied,
                            isCameraUnavailable = isCameraUnavailable,
                            isScanningActive = isScanningActive,
                            isTorchEnabled = isTorchEnabled,
                            strings = strings,
                            onRequestPermission = {
                                permissionLauncher.launch(Manifest.permission.CAMERA)
                            },
                            onOpenAppSettings = {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null)
                                ).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            onToggleTorch = { isTorchEnabled = !isTorchEnabled },
                            onSwitchToOtp = {
                                onClearFeedback()
                                selectedMode = VerificationScreenMode.OTP_ENTRY
                            },
                            onQrDecoded = onSubmitQrPayload,
                            onCameraUnavailable = { isCameraUnavailable = true },
                            cameraPreviewContent = cameraPreviewContent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 600.dp)
                        )
                    }
                }

                VerificationScreenMode.OTP_ENTRY -> {
                    item {
                        val remainingAttempts =
                            (feedback as? VerificationUiFeedback.VerificationRejected)?.remainingOtpAttempts
                                ?: activeVerification?.remainingOtpAttempts
                        val showFormatError = feedback is VerificationUiFeedback.InvalidOtpInputFormat
                        val isLockedOut =
                            (feedback as? VerificationUiFeedback.VerificationRejected)?.reason ==
                                VerificationFailureReason.OTP_ATTEMPTS_EXCEEDED ||
                                activeVerification?.failureReason ==
                                VerificationFailureReason.OTP_ATTEMPTS_EXCEEDED
                        OtpVerificationSection(
                            codGateLocked = isCodGateLocked,
                            otpInput = otpInput,
                            onOtpChange = { updated ->
                                otpInput = updated.filter { it.isLetterOrDigit() }.take(8)
                                if (feedback is VerificationUiFeedback.InvalidOtpInputFormat) {
                                    onClearFeedback()
                                }
                            },
                            isVerifying = uiState.isVerifyingDelivery,
                            isLockedOut = isLockedOut,
                            showFormatError = showFormatError,
                            remainingAttempts = remainingAttempts,
                            strings = strings,
                            onSubmitOtp = { onSubmitOtp(otpInput) },
                            onSwitchToQr = {
                                onClearFeedback()
                                selectedMode = VerificationScreenMode.QR_SCANNER
                            },
                            onSwitchToExceptional = {
                                onClearFeedback()
                                selectedMode = VerificationScreenMode.EXCEPTIONAL_DELIVERY
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 600.dp)
                        )
                    }
                }

                VerificationScreenMode.EXCEPTIONAL_DELIVERY -> {
                    item {
                        ExceptionalDeliverySection(
                            codGateLocked = isCodGateLocked,
                            selectedReason = selectedExceptionalReason,
                            note = exceptionalNote,
                            isSubmitting = uiState.isVerifyingDelivery,
                            strings = strings,
                            onSelectReason = { selectedExceptionalReason = it },
                            onNoteChange = { exceptionalNote = it.take(300) },
                            onSubmitExceptional = {
                                onReportExceptionalDelivery(
                                    selectedExceptionalReason,
                                    exceptionalNote
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 600.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerificationTopHeader(
    orderNumber: String?,
    strings: RiderStrings,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("verification_back_btn")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = strings.backActionLabel,
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = strings.verificationScreenTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!orderNumber.isNullOrBlank()) {
                Text(
                    text = "#$orderNumber",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = ZelligeArchGold
                )
            }
        }
    }
}

@Composable
private fun VerificationDeliverySummaryBanner(
    delivery: ActiveDelivery,
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
        modifier = modifier.testTag("verification_delivery_summary")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = delivery.dropoffLocation.label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "#${delivery.orderNumber}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = ZelligeArchGold
                )
            }
            Text(
                text = delivery.dropoffLocation.address,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusWarning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = strings.codCashToCollectLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = formatCentimesMad(delivery.expectedCodCentimes),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = StatusWarning
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerificationModeSelector(
    selectedMode: VerificationScreenMode,
    allowQrOtpSwitching: Boolean = true,
    codGateLocked: Boolean = false,
    strings: RiderStrings,
    onSelectMode: (VerificationScreenMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val tabs = listOf(
        Triple(VerificationScreenMode.QR_SCANNER, strings.scanQrTabLabel, "verification_tab_qr"),
        Triple(VerificationScreenMode.OTP_ENTRY, strings.enterOtpTabLabel, "verification_tab_otp"),
        Triple(
            VerificationScreenMode.EXCEPTIONAL_DELIVERY,
            strings.exceptionalTabLabel,
            "verification_tab_exceptional"
        )
    )
    Row(
        modifier = modifier.testTag("verification_mode_selector"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        tabs.forEach { (mode, label, tag) ->
            val selected = selectedMode == mode
            val enabled = !codGateLocked && (allowQrOtpSwitching ||
                mode == VerificationScreenMode.EXCEPTIONAL_DELIVERY ||
                selected)
            Surface(
                shape = RoundedCornerShape(50),
                color = when {
                    selected -> ZelligeTerracottaStart
                    !enabled -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    else -> MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = when {
                        selected -> ZelligeTerracottaStart
                        !enabled -> ZelligeArchGold.copy(alpha = 0.14f)
                        else -> ZelligeArchGold.copy(alpha = 0.3f)
                    }
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(enabled = enabled) { onSelectMode(mode) }
                    .testTag(tag)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            selected -> Color.White
                            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.onSurface
                        },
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
private fun QrVerificationSection(
    codGateLocked: Boolean = false,
    hasCameraPermission: Boolean,
    permissionDenied: Boolean,
    isCameraUnavailable: Boolean,
    isScanningActive: Boolean,
    isTorchEnabled: Boolean,
    strings: RiderStrings,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onToggleTorch: () -> Unit,
    onSwitchToOtp: () -> Unit,
    onQrDecoded: (String) -> Unit,
    onCameraUnavailable: () -> Unit,
    cameraPreviewContent: (@Composable (Boolean, Boolean) -> Unit)?,
    modifier: Modifier = Modifier
) {
    when {
        !hasCameraPermission && permissionDenied -> {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f)),
                modifier = modifier.testTag("verification_camera_denied_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = StatusWarning.copy(alpha = 0.14f),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = null,
                                tint = StatusWarning,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Text(
                        text = strings.cameraPermissionDeniedTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = strings.cameraPermissionDeniedSubtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    ZelligeGradientButton(
                        onClick = onSwitchToOtp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verification_denied_use_otp_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Password,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.useOtpFallbackAction,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("verification_open_settings_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = strings.openAppSettingsAction)
                    }
                }
            }
        }

        !hasCameraPermission -> {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.35f)),
                modifier = modifier.testTag("verification_camera_rationale_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ZelligeTerracottaStart.copy(alpha = 0.14f),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.QrCodeScanner,
                                contentDescription = null,
                                tint = ZelligeTerracottaStart,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Text(
                        text = strings.cameraPermissionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = strings.cameraPermissionRationale,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    ZelligeGradientButton(
                        onClick = onRequestPermission,
                        enabled = !codGateLocked,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verification_grant_camera_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = strings.grantCameraPermissionAction,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    OutlinedButton(
                        onClick = onSwitchToOtp,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("verification_switch_to_otp_btn")
                    ) {
                        Text(text = strings.useOtpFallbackAction)
                    }
                }
            }
        }

        else -> {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.35f)),
                modifier = modifier.testTag("verification_qr_scanner_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = strings.qrScannerPromptTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = strings.qrScannerPromptSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (isCameraUnavailable) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = StatusWarning.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("verification_camera_unavailable")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = strings.cameraUnavailableHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center
                                )
                                ZelligeGradientButton(
                                    onClick = onSwitchToOtp,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = strings.useOtpFallbackAction,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.Black)
                                .testTag("verification_camera_viewport")
                        ) {
                            if (cameraPreviewContent != null) {
                                cameraPreviewContent(isScanningActive, isTorchEnabled)
                            } else {
                                CameraQrPreview(
                                    isScanningActive = isScanningActive,
                                    isTorchEnabled = isTorchEnabled,
                                    onQrDecoded = onQrDecoded,
                                    onCameraUnavailable = onCameraUnavailable,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onToggleTorch,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("verification_torch_btn")
                        ) {
                            Icon(
                                imageVector = if (isTorchEnabled) {
                                    Icons.Filled.FlashlightOff
                                } else {
                                    Icons.Filled.FlashlightOn
                                },
                                contentDescription = strings.toggleFlashlightAction,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.toggleFlashlightAction,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onSwitchToOtp,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, ZelligeTerracottaStart.copy(alpha = 0.55f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("verification_qr_to_otp_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Password,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.useOtpFallbackAction,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OtpVerificationSection(
    codGateLocked: Boolean = false,
    otpInput: String,
    onOtpChange: (String) -> Unit,
    isVerifying: Boolean,
    isLockedOut: Boolean,
    showFormatError: Boolean,
    remainingAttempts: Int?,
    strings: RiderStrings,
    onSubmitOtp: () -> Unit,
    onSwitchToQr: () -> Unit,
    onSwitchToExceptional: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isValidFormat = DeliveryOtpValidator.validate(otpInput) is OtpInputValidation.Valid

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.3f)),
        modifier = modifier.testTag("verification_otp_view")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = strings.otpTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = strings.otpSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = otpInput,
                onValueChange = onOtpChange,
                enabled = !isVerifying && !isLockedOut,
                singleLine = true,
                label = { Text(strings.otpFieldLabel) },
                placeholder = { Text(strings.otpFieldPlaceholder) },
                isError = showFormatError,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.Characters,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (isValidFormat && !isVerifying && !isLockedOut) {
                            onSubmitOtp()
                        }
                    }
                ),
                supportingText = {
                    when {
                        showFormatError -> Text(
                            text = strings.otpFormatError,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("verification_otp_format_error")
                        )
                        remainingAttempts != null -> Text(
                            text = "${strings.otpRemainingAttemptsPrefix} $remainingAttempts",
                            color = if (remainingAttempts <= 1) StatusError else StatusWarning,
                            modifier = Modifier.testTag("verification_otp_remaining_attempts")
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verification_otp_input")
            )

            ZelligeGradientButton(
                onClick = onSubmitOtp,
                enabled = !codGateLocked && !isVerifying && !isLockedOut && isValidFormat,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verification_otp_submit_btn")
            ) {
                Text(
                    text = strings.otpSubmitAction,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onSwitchToQr,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("verification_otp_to_qr_btn")
                ) {
                    Text(
                        text = strings.scanQrTabLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onSwitchToExceptional,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("verification_otp_to_exceptional_btn")
                ) {
                    Text(
                        text = strings.exceptionalTabLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ExceptionalDeliverySection(
    codGateLocked: Boolean = false,
    selectedReason: ExceptionalDeliveryReason,
    note: String,
    isSubmitting: Boolean,
    strings: RiderStrings,
    onSelectReason: (ExceptionalDeliveryReason) -> Unit,
    onNoteChange: (String) -> Unit,
    onSubmitExceptional: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.55f)),
        modifier = modifier.testTag("verification_exceptional_view")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.ReportProblem,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = strings.exceptionalTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = strings.exceptionalSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = StatusWarning.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = strings.exceptionalNoManualBypassNote,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = StatusWarning,
                    modifier = Modifier.padding(10.dp)
                )
            }

            Text(
                text = strings.exceptionalReasonLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExceptionalDeliveryReason.entries.forEach { reason ->
                    val selected = reason == selectedReason
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            ZelligeTerracottaStart.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        border = if (selected) {
                            BorderStroke(1.dp, ZelligeTerracottaStart.copy(alpha = 0.55f))
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onSelectReason(reason) }
                            .testTag("verification_exceptional_reason_${reason.name}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected,
                                onClick = { onSelectReason(reason) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = ZelligeTerracottaStart
                                )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.exceptionalReasonLabel(reason),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = onNoteChange,
                enabled = !isSubmitting,
                label = { Text(strings.exceptionalNoteLabel) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verification_exceptional_note_input")
            )

            OutlinedButton(
                onClick = onSubmitExceptional,
                enabled = !codGateLocked && !isSubmitting,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.5.dp, StatusWarning),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("verification_exceptional_submit_btn")
            ) {
                Text(
                    text = strings.exceptionalSubmitAction,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun VerificationProgressCard(
    strings: RiderStrings,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeGold.copy(alpha = 0.45f)),
        modifier = modifier.testTag("verification_progress_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                color = ZelligeTerracottaStart,
                strokeWidth = 3.dp,
                modifier = Modifier.size(24.dp)
            )
            Text(
                text = strings.verifyingWithServerLabel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun VerificationSuccessCard(
    orderNumber: String,
    strings: RiderStrings,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, StatusSuccess.copy(alpha = 0.7f)),
        modifier = modifier.testTag("verification_success_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = StatusSuccess.copy(alpha = 0.16f),
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = StatusSuccess,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Text(
                text = strings.verificationSuccessTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = "${strings.verificationSuccessSubtitlePrefix}$orderNumber${strings.verificationSuccessSubtitleSuffix}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            ZelligeGradientButton(
                onClick = onDone,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verification_done_btn")
            ) {
                Text(
                    text = strings.doneActionLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun PendingVerificationCard(
    isOffline: Boolean,
    isActionInProgress: Boolean,
    showSwitchActions: Boolean = true,
    canSwitchOfflineMethod: Boolean = false,
    switchActionLabel: String = "",
    strings: RiderStrings,
    onRetryStatus: () -> Unit,
    onRecordOfflineException: () -> Unit,
    onSwitchMethod: () -> Unit,
    onSwitchToExceptional: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, StatusWarning.copy(alpha = 0.65f)),
        modifier = modifier.testTag("verification_pending_card")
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
                    imageVector = if (isOffline) Icons.Filled.WifiOff else Icons.Filled.HourglassTop,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = strings.verificationPendingTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = StatusWarning
                )
            }
            Text(
                text = if (isOffline) strings.verificationPendingOfflineBody else strings.verificationPendingServerBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            ZelligeGradientButton(
                onClick = onRetryStatus,
                enabled = !isActionInProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verification_retry_pending_btn")
            ) {
                Text(
                    text = strings.retryVerificationStatusAction,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            if (isOffline && showSwitchActions) {
                OutlinedButton(
                    onClick = onRecordOfflineException,
                    enabled = !isActionInProgress,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.5.dp, StatusWarning.copy(alpha = 0.7f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("verification_record_offline_exception_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.ReportProblem,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = strings.recordOfflineExceptionAction,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (showSwitchActions) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (canSwitchOfflineMethod) {
                        OutlinedButton(
                            onClick = onSwitchMethod,
                            enabled = !isActionInProgress,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("verification_pending_switch_method_btn")
                        ) {
                            Text(
                                text = switchActionLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onSwitchToExceptional,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.5f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("verification_pending_exceptional_btn")
                    ) {
                        Text(
                            text = strings.exceptionalTabLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerificationRejectedCard(
    reason: VerificationFailureReason,
    remainingOtpAttempts: Int?,
    orderNumber: String,
    strings: RiderStrings,
    onRetryScan: () -> Unit,
    onSwitchToOtp: () -> Unit,
    onSwitchToExceptional: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
        modifier = modifier.testTag("verification_rejected_card")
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
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = strings.verificationFailureMessage(reason, orderNumber),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
            if (remainingOtpAttempts != null && reason == VerificationFailureReason.INVALID_OTP) {
                Text(
                    text = "${strings.otpRemainingAttemptsPrefix} $remainingOtpAttempts",
                    style = MaterialTheme.typography.labelMedium,
                    color = StatusWarning
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRetryScan,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("verification_scan_again_btn")
                ) {
                    Text(
                        text = strings.scanAnotherCodeAction,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = if (reason == VerificationFailureReason.OTP_ATTEMPTS_EXCEEDED) {
                        onSwitchToExceptional
                    } else {
                        onSwitchToOtp
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ZelligeTerracottaStart.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("verification_try_other_btn")
                ) {
                    Text(
                        text = if (reason == VerificationFailureReason.OTP_ATTEMPTS_EXCEEDED) {
                            strings.exceptionalTabLabel
                        } else {
                            strings.tryAnotherMethodAction
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun DuplicateScanBanner(
    strings: RiderStrings,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = StatusWarning.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.45f)),
        modifier = modifier.testTag("verification_duplicate_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.verificationErrorDuplicateScan,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = strings.dismissLabel)
            }
        }
    }
}

@Composable
private fun PendingAttemptConflictCard(
    isActionInProgress: Boolean,
    strings: RiderStrings,
    onRetryPending: () -> Unit,
    onSwitchToExceptional: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, StatusWarning.copy(alpha = 0.7f)),
        modifier = modifier.testTag("verification_pending_conflict_card")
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
                    imageVector = Icons.Filled.HourglassTop,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = strings.verificationErrorPendingConflict,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
            ZelligeGradientButton(
                onClick = onRetryPending,
                enabled = !isActionInProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verification_conflict_retry_btn")
            ) {
                Text(
                    text = strings.retryVerificationStatusAction,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSwitchToExceptional,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("verification_conflict_exceptional_btn")
                ) {
                    Text(
                        text = strings.exceptionalTabLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                ) {
                    Text(text = strings.dismissLabel)
                }
            }
        }
    }
}

@Composable
private fun ExceptionalConfirmedCard(
    record: DeliveryVerificationRecord?,
    outboxRecord: ExceptionalDeliveryOutboxRecord?,
    isOnline: Boolean,
    isActionInProgress: Boolean,
    strings: RiderStrings,
    onRetryOutbox: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPendingSync = outboxRecord?.isPendingSync == true
    val reason = outboxRecord?.reason ?: record?.exceptionalReason
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, StatusWarning.copy(alpha = 0.7f)),
        modifier = modifier.testTag("verification_exceptional_confirmed_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = StatusWarning.copy(alpha = 0.16f),
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isPendingSync && !isOnline) Icons.Filled.WifiOff else Icons.Filled.ReportProblem,
                        contentDescription = null,
                        tint = StatusWarning,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Text(
                text = strings.exceptionalConfirmedTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            reason?.let {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = StatusWarning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = strings.exceptionalReasonLabel(it),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = StatusWarning,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
            if (outboxRecord != null) {
                val outboxColor = if (isPendingSync) StatusWarning else ZelligeArchGold
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = outboxColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, outboxColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verification_exceptional_outbox_status")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isPendingSync) strings.exceptionalOutboxPendingBadge else strings.exceptionalOutboxSyncedBadge,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = outboxColor,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = if (isPendingSync) {
                                strings.exceptionalOutboxPendingMessage(
                                    isOnline = isOnline,
                                    lastFailureReason = outboxRecord.lastFailureReason
                                )
                            } else {
                                strings.exceptionalOutboxSyncedHint
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            Text(
                text = strings.exceptionalConfirmedBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = StatusWarning.copy(alpha = 0.1f),
                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("verification_exceptional_active_lock_notice")
            ) {
                Text(
                    text = strings.exceptionalActiveLockNotice,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = StatusWarning,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(10.dp)
                )
            }
            if (isPendingSync) {
                ZelligeGradientButton(
                    onClick = onRetryOutbox,
                    enabled = !isActionInProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verification_retry_exceptional_btn")
                ) {
                    Text(
                        text = strings.exceptionalOutboxRetryAction,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            OutlinedButton(
                onClick = onDone,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("verification_exceptional_done_btn")
            ) {
                Text(text = strings.doneActionLabel)
            }
        }
    }
}

@Composable
private fun ServerOutcomeConflictCard(
    outboxRecord: ExceptionalDeliveryOutboxRecord?,
    isOnline: Boolean,
    isActionInProgress: Boolean,
    strings: RiderStrings,
    onRetryOutbox: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isPendingSync = outboxRecord?.isPendingSync == true
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, StatusError.copy(alpha = 0.65f)),
        modifier = modifier.testTag("verification_server_conflict_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = StatusError.copy(alpha = 0.14f),
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.ReportProblem,
                        contentDescription = null,
                        tint = StatusError,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Text(
                text = strings.serverOutcomeConflictTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = strings.serverOutcomeConflictBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (outboxRecord != null) {
                val outboxColor = if (isPendingSync) StatusWarning else ZelligeArchGold
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = outboxColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, outboxColor.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isPendingSync) strings.exceptionalOutboxPendingBadge else strings.exceptionalOutboxSyncedBadge,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = outboxColor,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = if (isPendingSync) {
                                strings.exceptionalOutboxPendingMessage(
                                    isOnline = isOnline,
                                    lastFailureReason = outboxRecord.lastFailureReason
                                )
                            } else {
                                strings.exceptionalOutboxSyncedHint
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            if (isPendingSync) {
                ZelligeGradientButton(
                    onClick = onRetryOutbox,
                    enabled = !isActionInProgress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("verification_retry_exceptional_btn")
                ) {
                    Text(
                        text = strings.exceptionalOutboxRetryAction,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
            OutlinedButton(
                onClick = onDone,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("verification_conflict_done_btn")
            ) {
                Text(text = strings.doneActionLabel)
            }
        }
    }
}

@Composable
private fun NoActiveVerificationDeliveryCard(
    strings: RiderStrings,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f)),
        modifier = modifier.testTag("verification_no_active_delivery")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = strings.noActiveDeliveryTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(text = strings.backActionLabel)
            }
        }
    }
}
