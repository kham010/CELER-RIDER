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
import androidx.compose.ui.unit.LayoutDirection
import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.EarningsBreakdown
import com.example.data.model.EarningsSummary
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderCoordinates
import com.example.domain.location.RiderLocationState
import com.example.i18n.AppLanguage
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.RiderActionError
import com.example.ui.viewmodel.RiderUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RiderHomeScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val pickup = LocationPoint(
        label = "Dar Tajine",
        address = "14 Bd d'Anfa, Casablanca",
        latitude = 33.591,
        longitude = -7.624,
        contactName = "Karim"
    )

    private val dropoff = LocationPoint(
        label = "Residence Palmier",
        address = "88 Rue Sebou, Casablanca",
        latitude = 33.578,
        longitude = -7.638,
        contactName = "Nadia"
    )

    private fun sampleOffer(
        id: String = "off_42",
        createdAt: Long = 1_000L,
        expiresAt: Long = 61_000L
    ) = DeliveryOffer(
        offerId = id,
        orderNumber = "AW-420",
        pickupLocation = pickup,
        dropoffLocation = dropoff,
        pickupEtaMinutes = 6,
        estimatedTripMinutes = 14,
        distanceKm = 3.4,
        baseDeliveryFeeCentimes = 1500L,
        estimatedTipCentimes = 500L,
        paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes = 14500L,
        itemCount = 3,
        itemSummary = "2x Tajine, 1x The",
        createdAtMillis = createdAt,
        expiresAtMillis = expiresAt,
        deliveryNotes = "Sonner a l'entree B"
    )

    private fun sampleActiveDelivery(stage: DeliveryStage = DeliveryStage.EN_ROUTE_TO_PICKUP) =
        ActiveDelivery(
            deliveryId = "del_77",
            orderNumber = "AW-770",
            stage = stage,
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 18000L,
            baseDeliveryFeeCentimes = 1800L,
            tipCentimes = 700L,
            itemCount = 2,
            itemSummary = "2x Couscous",
            deliveryNotes = "Appeler a l'arrivee",
            acceptedAtMillis = 2_000L
        )

    @Test
    fun loadingState_rendersLoadingIndicatorInsideRootScreen() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                RiderHomeScreen(
                    uiState = RiderUiState(isLoading = true),
                    riderName = "Youssef",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_home_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_home_loading").assertIsDisplayed()
    }

    @Test
    fun offlineState_rendersGoOnlineButtonAndTodayEmptyOverview() {
        var goOnlineClicks = 0
        var profileClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        isOnline = false,
                        earningsSummary = EarningsSummary()
                    ),
                    riderName = "Youssef",
                    onNavigateToProfile = { profileClicks++ },
                    onGoOnline = { goOnlineClicks++ },
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_home_header").assertIsDisplayed()
        composeRule.onNodeWithText("Bonjour, Youssef").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_availability_status_text")
            .assertTextContains("Hors ligne")
        composeRule.onNodeWithTag("rider_go_online_btn")
            .assertIsEnabled()
            .performClick()
        assertEquals(1, goOnlineClicks)

        composeRule.onNodeWithTag("rider_home_profile_btn").performClick()
        assertEquals(1, profileClicks)

        composeRule.onNodeWithTag("rider_home_screen")
            .performScrollToNode(hasTestTag("rider_home_earnings_card"))
        composeRule.onNodeWithTag("rider_today_delivery_count").assertTextContains("0")
        composeRule.onNodeWithTag("rider_today_total_earnings").assertTextContains("0.00 MAD")
        composeRule.onNodeWithTag("rider_today_empty_hint").assertIsDisplayed()
    }

    @Test
    fun onlineIdleWithoutOffer_showsWaitingHintAndGoOfflineButton() {
        var goOfflineClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ONLINE_IDLE,
                        pendingOffer = null,
                        activeDelivery = null
                    ),
                    riderName = "Amine",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = { goOfflineClicks++ },
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_idle_waiting_card").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_go_offline_btn")
            .assertIsEnabled()
            .performClick()
        assertEquals(1, goOfflineClicks)
    }

    @Test
    fun pendingOffer_separatesRiderEarningsFromCodAndTriggersAcceptDecline() {
        var acceptedId: String? = null
        var declinedId: String? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ONLINE_IDLE,
                        pendingOffer = sampleOffer(id = "off_99")
                    ),
                    riderName = "Amine",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = { acceptedId = it },
                    onDeclineOffer = { declinedId = it },
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    currentTimeProvider = { 10_000L }
                )
            }
        }

        composeRule.onNodeWithTag("rider_offer_estimated_earnings")
            .performScrollTo()
            .assertTextContains("20.00 MAD")
        composeRule.onNodeWithTag("rider_offer_cod_amount")
            .performScrollTo()
            .assertTextContains("145.00 MAD")

        composeRule.onNodeWithTag("rider_accept_offer_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals("off_99", acceptedId)

        composeRule.onNodeWithTag("rider_decline_offer_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals("off_99", declinedId)
    }

    @Test
    fun expiredPendingOffer_disablesAcceptAndTriggersExpireAction() {
        var expiredId: String? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ONLINE_IDLE,
                        pendingOffer = sampleOffer(
                            id = "off_exp",
                            createdAt = 1_000L,
                            expiresAt = 20_000L
                        )
                    ),
                    riderName = "Amine",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = { expiredId = it },
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    currentTimeProvider = { 25_000L }
                )
            }
        }

        composeRule.onNodeWithTag("rider_offer_expired_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_accept_offer_btn")
            .performScrollTo()
            .assertIsNotEnabled()
        composeRule.onNodeWithTag("rider_expire_offer_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals("off_exp", expiredId)
    }

    @Test
    fun activeDelivery_takesPriorityOverPendingOffer_hidesGoOfflineAndAdvancesStage() {
        var advanceClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleActiveDelivery(DeliveryStage.EN_ROUTE_TO_PICKUP),
                        pendingOffer = sampleOffer(id = "off_hidden"),
                        earningsSummary = EarningsSummary(
                            today = EarningsBreakdown(
                                deliveryCount = 2,
                                baseFeesCentimes = 3200L,
                                tipsCentimes = 800L,
                                totalEarningsCentimes = 4000L,
                                expectedCodCentimes = 18000L,
                                reportedCodCashCollectedCentimes = 18000L
                            )
                        )
                    ),
                    riderName = "Salma",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = { advanceClicks++ },
                    onDismissError = {},
                    currentTimeProvider = { 10_000L }
                )
            }
        }

        composeRule.onNodeWithTag("rider_active_delivery_card").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("rider_pending_offer_card").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("rider_go_offline_btn").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("rider_go_online_btn").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("rider_advance_stage_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, advanceClicks)

        composeRule.onNodeWithTag("rider_home_screen")
            .performScrollToNode(hasTestTag("rider_home_earnings_card"))
        composeRule.onNodeWithTag("rider_today_delivery_count")
            .performScrollTo()
            .assertTextContains("2")
        composeRule.onNodeWithTag("rider_today_total_earnings")
            .performScrollTo()
            .assertTextContains("40.00 MAD")
    }

    @Test
    fun errorBanner_andLocationStates_andActionInProgressDisableButtons() {
        var dismissed = false

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        isActionInProgress = true,
                        actionError = RiderActionError.OFFER_EXPIRED,
                        locationState = RiderLocationState.Available(
                            coordinates = RiderCoordinates(33.5912, -7.6245),
                            permissionStatus = LocationPermissionStatus(true, true)
                        )
                    ),
                    riderName = "Youssef",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("rider_home_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_availability_progress").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_go_online_btn").assertIsNotEnabled()
        composeRule.onNodeWithTag("rider_home_dismiss_error_btn").performClick()
        assertTrue(dismissed)

        composeRule.onNodeWithTag("rider_home_screen")
            .performScrollToNode(hasTestTag("rider_home_location_status"))
        composeRule.onNodeWithText("33.5912, -7.6245").assertIsDisplayed()
    }

    @Test
    fun arabicLanguage_rendersTranslatedCopyAndRtlLayoutDirection() {
        var observedDirection: LayoutDirection? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                observedDirection = LocalLayoutDirection.current
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        locationState = RiderLocationState.PermissionMissing
                    ),
                    riderName = "يوسف",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {}
                )
            }
        }

        assertEquals(LayoutDirection.Rtl, observedDirection)
        composeRule.onNodeWithText("مرحباً, يوسف").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_availability_status_text").assertTextContains("غير متصل")
        composeRule.onNodeWithTag("rider_home_screen")
            .performScrollToNode(hasTestTag("rider_home_location_status"))
        composeRule.onNodeWithTag("rider_home_location_status").assertIsDisplayed()
    }

    @Test
    fun arrivedAtDropoff_displaysVerifyDeliveryAndPendingVerificationState() {
        var verifyClicks = 0
        var retryClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleActiveDelivery(DeliveryStage.ARRIVED_AT_DROPOFF),
                        activeVerification = com.example.domain.verification.DeliveryVerificationRecord(
                            deliveryId = "del_77",
                            orderNumber = "AW-770",
                            method = com.example.domain.verification.DeliveryVerificationMethod.QR,
                            status = com.example.domain.verification.DeliveryVerificationStatus.PENDING_SERVER_ACK,
                            idempotencyKey = "idem_home_1",
                            requestedAtMillis = 5_000L,
                            updatedAtMillis = 5_000L
                        )
                    ),
                    riderName = "Youssef",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    onVerifyDelivery = { verifyClicks++ },
                    onRetryPendingVerification = { retryClicks++ }
                )
            }
        }

        assertEquals(0, composeRule.onAllNodesWithTag("rider_advance_stage_btn").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("rider_verification_pending_badge")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("rider_retry_verification_btn")
            .performScrollTo()
            .performClick()
        assertEquals(1, retryClicks)

        composeRule.onNodeWithTag("rider_verify_delivery_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, verifyClicks)
    }

    @Test
    fun blankRiderName_rendersCleanGreeting_andPendingExceptionalOutboxOffersRetry() {
        var retrySyncClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleActiveDelivery(DeliveryStage.ARRIVED_AT_DROPOFF),
                        activeVerification = com.example.domain.verification.DeliveryVerificationRecord(
                            deliveryId = "del_77",
                            orderNumber = "AW-770",
                            method = com.example.domain.verification.DeliveryVerificationMethod.EXCEPTIONAL,
                            status = com.example.domain.verification.DeliveryVerificationStatus.EXCEPTIONAL_DELIVERY,
                            idempotencyKey = "idem_exc_home",
                            exceptionalReason = com.example.domain.verification.ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
                            requestedAtMillis = 5_000L,
                            updatedAtMillis = 5_000L
                        ),
                        activeExceptionalOutbox = com.example.domain.verification.ExceptionalDeliveryOutboxRecord(
                            deliveryId = "del_77",
                            orderNumber = "AW-770",
                            idempotencyKey = "idem_exc_home",
                            reason = com.example.domain.verification.ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
                            syncStatus = com.example.domain.verification.ExceptionalOutboxSyncStatus.PENDING_SYNC,
                            createdAtMillis = 5_000L,
                            lastAttemptAtMillis = 5_000L
                        )
                    ),
                    riderName = "",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    onRetryExceptionalSync = { retrySyncClicks++ }
                )
            }
        }

        composeRule.onNodeWithText("Hello").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_home_connectivity_chip")
            .assertTextContains("Device online · No backend")
        composeRule.onNodeWithTag("rider_verification_exceptional_badge")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("rider_retry_exceptional_sync_btn")
            .performScrollTo()
            .performClick()
        assertEquals(1, retrySyncClicks)
    }

    @Test
    fun coexistingPendingVerificationAndOnlineServerErrorOutbox_bothRenderWithOnlineHint() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        isOnline = true,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleActiveDelivery(DeliveryStage.ARRIVED_AT_DROPOFF),
                        activeVerification = com.example.domain.verification.DeliveryVerificationRecord(
                            deliveryId = "del_77",
                            orderNumber = "AW-770",
                            method = com.example.domain.verification.DeliveryVerificationMethod.QR,
                            status = com.example.domain.verification.DeliveryVerificationStatus.PENDING_SERVER_ACK,
                            idempotencyKey = "idem_qr_co",
                            requestedAtMillis = 5_000L,
                            updatedAtMillis = 5_000L
                        ),
                        activeExceptionalOutbox = com.example.domain.verification.ExceptionalDeliveryOutboxRecord(
                            deliveryId = "del_77",
                            orderNumber = "AW-770",
                            idempotencyKey = "idem_exc_co",
                            reason = com.example.domain.verification.ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
                            syncStatus = com.example.domain.verification.ExceptionalOutboxSyncStatus.PENDING_SYNC,
                            lastFailureReason = com.example.domain.verification.VerificationFailureReason.SERVER_ERROR,
                            createdAtMillis = 5_500L,
                            lastAttemptAtMillis = 5_500L
                        )
                    ),
                    riderName = "Youssef",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_verification_pending_badge")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("rider_verification_exceptional_badge")
            .performScrollTo()
            .assertIsDisplayed()
            .assertTextContains("Sync with support could not be confirmed", substring = true)
    }
}
