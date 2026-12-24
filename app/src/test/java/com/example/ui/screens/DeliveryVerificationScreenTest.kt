package com.example.ui.screens

import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.LayoutDirection
import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.DeliveryVerificationStatus
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.VerificationFailureReason
import com.example.i18n.AppLanguage
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.RiderUiState
import com.example.ui.viewmodel.VerificationUiFeedback
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DeliveryVerificationScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val point = LocationPoint("Test Point", "12 Bd Zerktouni", 33.59, -7.62, "Salma")

    private fun sampleDropoffDelivery() = ActiveDelivery(
        deliveryId = "del_ui_1",
        orderNumber = "AW-880",
        stage = DeliveryStage.ARRIVED_AT_DROPOFF,
        pickupLocation = point,
        dropoffLocation = point,
        paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes = 14000L,
        baseDeliveryFeeCentimes = 1500L,
        tipCentimes = 500L,
        itemCount = 2,
        itemSummary = "2x Burger",
        acceptedAtMillis = 1_000L,
        arrivedAtPickupAtMillis = 2_000L,
        pickedUpAtMillis = 3_000L,
        arrivedAtDropoffAtMillis = 4_000L
    )

    @Test
    fun cameraPermissionDenied_displaysRationaleSettingsAndSwitchesToOtpFallback() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery()
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    cameraPermissionOverride = false,
                    cameraPermissionDeniedOverride = true
                )
            }
        }

        composeRule.onNodeWithTag("verification_camera_denied_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("verification_open_settings_btn")
            .performScrollTo()
            .assertIsDisplayed()

        composeRule.onNodeWithTag("verification_denied_use_otp_btn")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("verification_otp_view")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun otpEntry_validatesInputAndSubmitsCode_andDisplaysRemainingAttemptsOnFailure() {
        var submittedOtp: String? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        verificationFeedback = VerificationUiFeedback.VerificationRejected(
                            reason = VerificationFailureReason.INVALID_OTP,
                            remainingOtpAttempts = 2
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = { submittedOtp = it },
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    initialMode = VerificationScreenMode.OTP_ENTRY
                )
            }
        }

        composeRule.onNodeWithTag("verification_rejected_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_otp_view"))
        composeRule.onNodeWithTag("verification_otp_remaining_attempts", useUnmergedTree = true)
            .assertTextContains("2", substring = true)

        composeRule.onNodeWithTag("verification_otp_input")
            .performScrollTo()
            .performTextInput("482910")
        composeRule.onNodeWithTag("verification_otp_submit_btn")
            .performScrollTo()
            .performClick()
        assertEquals("482910", submittedOtp)
    }

    @Test
    fun pendingVerificationAndExceptionalEscalationStates_renderCorrectlyWithoutBypass() {
        var retryClicks = 0
        var escalatedReason: ExceptionalDeliveryReason? = null
        var escalatedNote: String? = null

        val pendingRecord = DeliveryVerificationRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = "idem_1",
            failureReason = VerificationFailureReason.NETWORK_UNAVAILABLE,
            requestedAtMillis = 5_000L,
            updatedAtMillis = 5_000L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        activeVerification = pendingRecord,
                        verificationFeedback = VerificationUiFeedback.PendingServerConfirmation(
                            isOffline = true,
                            record = pendingRecord
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = { retryClicks++ },
                    onReportExceptionalDelivery = { reason, note ->
                        escalatedReason = reason
                        escalatedNote = note
                    },
                    onClearFeedback = {},
                    cameraPermissionOverride = true,
                    cameraPreviewContent = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithTag("verification_pending_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("verification_retry_pending_btn")
            .performScrollTo()
            .performClick()
        assertEquals(1, retryClicks)

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_mode_selector"))
        composeRule.onNodeWithTag("verification_tab_exceptional")
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_exceptional_view"))
        composeRule.onNodeWithTag("verification_exceptional_reason_${ExceptionalDeliveryReason.QR_AND_OTP_UNAVAILABLE.name}")
            .performScrollTo()
            .performClick()
        composeRule.onNodeWithTag("verification_exceptional_note_input")
            .performScrollTo()
            .performTextInput("Phone battery dead")
        composeRule.onNodeWithTag("verification_exceptional_submit_btn")
            .performScrollTo()
            .performClick()

        assertEquals(ExceptionalDeliveryReason.QR_AND_OTP_UNAVAILABLE, escalatedReason)
        assertEquals("Phone battery dead", escalatedNote)
        // Confirm no manual "Mark as delivered" button exists on verification screen
        assertEquals(0, composeRule.onAllNodesWithTag("deliveries_advance_stage_btn").fetchSemanticsNodes().size)
    }

    @Test
    fun arabicLocalization_rendersTranslatedVerificationCopyAndRtlLayoutDirection() {
        var observedDir: LayoutDirection? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                observedDir = LocalLayoutDirection.current
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery()
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    cameraPermissionOverride = true,
                    cameraPreviewContent = { _, _ -> }
                )
            }
        }

        assertEquals(LayoutDirection.Rtl, observedDir)
        composeRule.onNodeWithText("التحقق من التسليم").assertIsDisplayed()
        composeRule.onNodeWithTag("verification_qr_scanner_card")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun pendingAttemptConflict_rendersConflictCardAndRetryAction() {
        var retryPendingClicks = 0

        val pendingRecord = DeliveryVerificationRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = "idem_conflict_1",
            requestedAtMillis = 5_000L,
            updatedAtMillis = 5_000L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        activeVerification = pendingRecord,
                        verificationFeedback = VerificationUiFeedback.PendingAttemptConflict(pendingRecord)
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = { retryPendingClicks++ },
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    cameraPermissionOverride = true,
                    cameraPreviewContent = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_pending_conflict_card"))
        composeRule.onNodeWithTag("verification_pending_conflict_card").assertIsDisplayed()
        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_conflict_retry_btn"))
        composeRule.onNodeWithTag("verification_conflict_retry_btn").performClick()
        assertEquals(1, retryPendingClicks)
    }

    @Test
    fun exceptionalOutboxPendingState_rendersRetryControls() {
        var retryOutboxClicks = 0

        val exceptionalRecord = DeliveryVerificationRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            method = DeliveryVerificationMethod.EXCEPTIONAL,
            status = DeliveryVerificationStatus.EXCEPTIONAL_DELIVERY,
            idempotencyKey = "idem_exc_ui",
            exceptionalReason = ExceptionalDeliveryReason.CAMERA_OR_DEVICE_ISSUE,
            requestedAtMillis = 5_000L,
            updatedAtMillis = 5_000L
        )
        val outboxRecord = ExceptionalDeliveryOutboxRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            idempotencyKey = "idem_exc_ui",
            reason = ExceptionalDeliveryReason.CAMERA_OR_DEVICE_ISSUE,
            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
            attemptCount = 1,
            createdAtMillis = 6_000L,
            lastAttemptAtMillis = 6_000L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        activeVerification = exceptionalRecord,
                        activeExceptionalOutbox = outboxRecord,
                        verificationFeedback = VerificationUiFeedback.ExceptionalDeliveryEscalated(outboxRecord)
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    onRetryExceptionalOutbox = { retryOutboxClicks++ }
                )
            }
        }

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_exceptional_confirmed_card"))
        composeRule.onNodeWithTag("verification_exceptional_confirmed_card").assertIsDisplayed()
        composeRule.onNodeWithTag("verification_exceptional_outbox_status")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("verification_retry_exceptional_btn")
            .performScrollTo()
            .performClick()
        assertEquals(1, retryOutboxClicks)
    }

    @Test
    fun coexistenceAndOnlineServerErrorOutbox_displaysBothCardsAndOnlineServerErrorHint() {
        val pendingRecord = DeliveryVerificationRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = "idem_qr_coexist",
            requestedAtMillis = 5_000L,
            updatedAtMillis = 5_000L
        )
        val outboxRecord = ExceptionalDeliveryOutboxRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            idempotencyKey = "idem_exc_coexist",
            reason = ExceptionalDeliveryReason.CAMERA_OR_DEVICE_ISSUE,
            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
            attemptCount = 1,
            lastFailureReason = VerificationFailureReason.SERVER_ERROR,
            createdAtMillis = 6_000L,
            lastAttemptAtMillis = 6_000L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        isOnline = true,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        activeVerification = pendingRecord,
                        activeExceptionalOutbox = outboxRecord
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    onRetryExceptionalOutbox = {}
                )
            }
        }

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_pending_card"))
        composeRule.onNodeWithTag("verification_pending_card").assertIsDisplayed()

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_exceptional_confirmed_card"))
        composeRule.onNodeWithTag("verification_exceptional_confirmed_card").assertIsDisplayed()
        composeRule.onNodeWithText("Sync with support could not be confirmed", substring = true)
            .assertIsDisplayed()
    }

    @Test
    fun serverOutcomeConflict_displaysConflictCardWithoutSuccessSettlement() {
        val conflictRecord = DeliveryVerificationRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.SERVER_CONFLICT_PENDING_RESOLUTION,
            idempotencyKey = "idem_qr_conf",
            serverConfirmationId = "srv_ack_99",
            requestedAtMillis = 5_000L,
            updatedAtMillis = 6_000L,
            confirmedAtMillis = 6_000L
        )
        val outboxRecord = ExceptionalDeliveryOutboxRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            idempotencyKey = "idem_exc_conf",
            reason = ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
            attemptCount = 1,
            createdAtMillis = 5_500L,
            lastAttemptAtMillis = 5_500L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        isOnline = true,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        activeVerification = conflictRecord,
                        activeExceptionalOutbox = outboxRecord,
                        verificationFeedback = VerificationUiFeedback.ServerOutcomeConflict(
                            conflictRecord,
                            outboxRecord
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    onRetryExceptionalOutbox = {}
                )
            }
        }

        composeRule.onNodeWithTag("verification_server_conflict_card").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("verification_success_card").fetchSemanticsNodes().size)
    }

    @Test
    fun offlinePendingVerification_offersOneTapConnectivityExceptionRecordingWithoutLeakingCredentials() {
        var recordedReason: ExceptionalDeliveryReason? = null
        var recordedNote: String? = null

        val pendingOtpRecord = DeliveryVerificationRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            method = DeliveryVerificationMethod.OTP,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = "idem_otp_offline_1",
            failureReason = VerificationFailureReason.NETWORK_UNAVAILABLE,
            requestedAtMillis = 5_000L,
            updatedAtMillis = 5_000L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        isOnline = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        activeVerification = pendingOtpRecord,
                        verificationFeedback = VerificationUiFeedback.PendingServerConfirmation(
                            isOffline = true,
                            record = pendingOtpRecord
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { reason, note ->
                        recordedReason = reason
                        recordedNote = note
                    },
                    onClearFeedback = {},
                    cameraPermissionOverride = true,
                    cameraPreviewContent = { _, _ -> }
                )
            }
        }

        composeRule.onNodeWithTag("verification_record_offline_exception_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        assertEquals(ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE, recordedReason)
        assertEquals("Offline verification failure (OTP)", recordedNote)
    }

    @Test
    fun syncedConnectivityException_displaysNonCompletionAndActiveLockNoticeWithoutSuccessCard() {
        val syncedOutbox = ExceptionalDeliveryOutboxRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            idempotencyKey = "idem_exc_synced_ui",
            reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            syncStatus = ExceptionalOutboxSyncStatus.SYNCED,
            attemptCount = 2,
            supportCaseId = "case_srv_900",
            createdAtMillis = 5_000L,
            lastAttemptAtMillis = 8_000L,
            syncedAtMillis = 8_000L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        isOnline = true,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleDropoffDelivery(),
                        activeExceptionalOutbox = syncedOutbox,
                        verificationFeedback = VerificationUiFeedback.ExceptionalDeliveryEscalated(syncedOutbox)
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {}
                )
            }
        }

        composeRule.onNodeWithTag("verification_exceptional_confirmed_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("verification_exceptional_active_lock_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("cannot accept another delivery", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("NOT marked delivered", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Pending backend resolution", substring = true)
            .assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("verification_success_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("verification_retry_exceptional_btn").fetchSemanticsNodes().size)
    }

    @Test
    fun `RISK-01 offline pending shows switch button while server-ambiguous pending locks method switching`() {
        var cancelCalls = 0
        val serverPending = DeliveryVerificationRecord(
            deliveryId = "del_ui_1",
            orderNumber = "AW-880",
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = "idem_srv_1",
            failureReason = VerificationFailureReason.SERVER_ERROR,
            requestedAtMillis = 5_000L,
            updatedAtMillis = 5_000L
        )
        val stateHolder = androidx.compose.runtime.mutableStateOf(
            RiderUiState(
                isLoading = false,
                availability = RiderAvailability.ON_DELIVERY,
                activeDelivery = sampleDropoffDelivery(),
                activeVerification = serverPending
            )
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = stateHolder.value,
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onCancelOfflinePendingVerification = { cancelCalls++ },
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    cameraPermissionOverride = true,
                    cameraPreviewContent = { _, _ -> }
                )
            }
        }

        // Server-ambiguous pending hides switch button and disables OTP tab while keeping Exceptional enabled.
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("verification_pending_switch_method_btn")
                .fetchSemanticsNodes().size
        )
        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_mode_selector"))
        composeRule.onNodeWithTag("verification_tab_otp").assertIsNotEnabled()
        composeRule.onNodeWithTag("verification_tab_exceptional").assertIsEnabled()

        // Guaranteed-offline pending enables OTP tab and shows explicit switch button.
        val offlinePending = serverPending.copy(
            idempotencyKey = "idem_off_1",
            failureReason = VerificationFailureReason.NETWORK_UNAVAILABLE
        )
        composeRule.runOnUiThread {
            stateHolder.value = stateHolder.value.copy(activeVerification = offlinePending)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("verification_tab_otp").assertIsEnabled()
        composeRule.onNodeWithTag("verification_pending_switch_method_btn")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertEquals(1, cancelCalls)
    }
}
