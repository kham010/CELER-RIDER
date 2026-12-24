package com.example.ui.screens

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.DeliveryLifecycleEngine
import com.example.domain.TransitionResult
import com.example.i18n.AppLanguage
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.RiderActionError
import com.example.ui.viewmodel.RiderUiState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RiderDeliveriesScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val pickup = LocationPoint(
        label = "Patisserie Atlas",
        address = "12 Rue Liberté, Casablanca",
        latitude = 33.592,
        longitude = -7.619,
        contactName = "Omar",
        contactPhone = "+212612345678"
    )

    private val dropoff = LocationPoint(
        label = "Immeuble Ziraoui",
        address = "45 Bd Ziraoui, Casablanca",
        latitude = 33.584,
        longitude = -7.634,
        contactName = "Laila",
        contactPhone = "+212698765432"
    )

    private fun sampleActiveDelivery(stage: DeliveryStage = DeliveryStage.EN_ROUTE_TO_PICKUP) =
        ActiveDelivery(
            deliveryId = "del_101",
            orderNumber = "AW-901",
            stage = stage,
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 16000L,
            baseDeliveryFeeCentimes = 1700L,
            tipCentimes = 500L,
            itemCount = 3,
            itemSummary = "2x Pastilla, 1x Jus",
            deliveryNotes = "Interphone 12",
            acceptedAtMillis = 1_000L,
            arrivedAtPickupAtMillis = if (stage.ordinal >= DeliveryStage.ARRIVED_AT_PICKUP.ordinal) 2_000L else null,
            pickedUpAtMillis = if (stage.ordinal >= DeliveryStage.EN_ROUTE_TO_DROPOFF.ordinal) 3_000L else null,
            arrivedAtDropoffAtMillis = if (stage.ordinal >= DeliveryStage.ARRIVED_AT_DROPOFF.ordinal) 4_000L else null
        )

    private fun sampleCompletedDelivery(
        id: String = "del_done_1",
        paymentType: DeliveryPaymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        reportedCashCollectedCentimes: Long? = if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) 13500L else 0L,
        codCollectionStatus: CodCollectionStatus = if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
            CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED
        } else {
            CodCollectionStatus.NOT_APPLICABLE
        }
    ) = CompletedDelivery(
        deliveryId = id,
        orderNumber = "AW-550",
        pickupLocation = pickup,
        dropoffLocation = dropoff,
        paymentType = paymentType,
        expectedCodCentimes = if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) 13500L else 0L,
        reportedCashCollectedCentimes = reportedCashCollectedCentimes,
        codCollectionStatus = codCollectionStatus,
        baseDeliveryFeeCentimes = 1400L,
        tipCentimes = 600L,
        distanceKm = 4.2,
        itemCount = 2,
        itemSummary = "2x Tacos",
        acceptedAtMillis = 1_000L,
        completedAtMillis = 9_000L
    )

    @Test
    fun loadingState_rendersLoadingIndicatorInsideDeliveriesRoot() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                RiderDeliveriesScreen(
                    uiState = RiderUiState(isLoading = true),
                    onAdvanceDeliveryStage = {},
                    onNavigateToHome = {},
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_deliveries_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_deliveries_loading").assertIsDisplayed()
    }

    @Test
    fun emptyActiveAndEmptyHistory_showsBackToHomeAndEmptyHistoryMessage() {
        var backToHomeClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderDeliveriesScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        activeDelivery = null,
                        deliveryHistory = emptyList()
                    ),
                    onAdvanceDeliveryStage = {},
                    onNavigateToHome = { backToHomeClicks++ },
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_deliveries_empty_active").assertIsDisplayed()
        composeRule.onNodeWithTag("deliveries_back_to_home_btn")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, backToHomeClicks)

        composeRule.onNodeWithTag("rider_deliveries_screen")
            .performScrollToNode(hasTestTag("rider_deliveries_empty_history"))
        composeRule.onNodeWithTag("rider_deliveries_empty_history").assertIsDisplayed()
    }

    @Test
    fun activeDelivery_displaysAllFiveLifecycleStepsPickupDropoffCodSeparationAndOptionalHelpers() {
        var mapsOpenedPoint: LocationPoint? = null
        var calledPhone: String? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderDeliveriesScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleActiveDelivery(DeliveryStage.ARRIVED_AT_PICKUP)
                    ),
                    onAdvanceDeliveryStage = {},
                    onNavigateToHome = {},
                    onDismissError = {},
                    onOpenMaps = { mapsOpenedPoint = it },
                    onCallContact = { calledPhone = it },
                    formatTimestamp = { "TS:$it" }
                )
            }
        }

        composeRule.onNodeWithTag("rider_deliveries_active_card").assertIsDisplayed()
        composeRule.onNodeWithText("#AW-901").assertIsDisplayed()
        composeRule.onNodeWithTag("deliveries_active_stage_label")
            .assertTextContains("Arrived at pickup")
        composeRule.onNodeWithText("Accepted: TS:1000").assertIsDisplayed()

        // All 5 lifecycle stages visible in progress list
        listOf(
            DeliveryStage.EN_ROUTE_TO_PICKUP,
            DeliveryStage.ARRIVED_AT_PICKUP,
            DeliveryStage.EN_ROUTE_TO_DROPOFF,
            DeliveryStage.ARRIVED_AT_DROPOFF,
            DeliveryStage.DELIVERED
        ).forEach { stage ->
            composeRule.onNodeWithTag("deliveries_stage_step_${stage.name}")
                .performScrollTo()
                .assertIsDisplayed()
        }

        // Optional maps & call helpers work without blocking lifecycle
        composeRule.onNodeWithTag("deliveries_pickup_maps_btn")
            .performScrollTo()
            .performClick()
        assertEquals(pickup, mapsOpenedPoint)

        composeRule.onNodeWithTag("deliveries_dropoff_call_btn")
            .performScrollTo()
            .performClick()
        assertEquals(dropoff.contactPhone, calledPhone)

        // Rider earnings (17 + 5 = 22.00 MAD) clearly separated from COD (160.00 MAD)
        composeRule.onNodeWithTag("deliveries_active_earnings")
            .performScrollTo()
            .assertTextContains("22.00 MAD")
        composeRule.onNodeWithTag("deliveries_active_cod_amount")
            .performScrollTo()
            .assertTextContains("160.00 MAD")

        // Never expose Go Offline on Deliveries screen
        assertEquals(0, composeRule.onAllNodesWithTag("rider_go_offline_btn").fetchSemanticsNodes().size)
    }

    @Test
    fun stageProgression_advancesStepByStepUntilDeliveredRemovesActiveAndAddsToHistory() {
        val stateFlow = MutableStateFlow(
            RiderUiState(
                isLoading = false,
                availability = RiderAvailability.ON_DELIVERY,
                activeDelivery = sampleActiveDelivery(DeliveryStage.EN_ROUTE_TO_PICKUP),
                deliveryHistory = emptyList()
            )
        )
        var stepTime = 5_000L

        var verifyClicks = 0

        composeRule.setContent {
            val uiState by stateFlow.collectAsState()
            AwidegTheme(language = AppLanguage.EN) {
                RiderDeliveriesScreen(
                    uiState = uiState,
                    onAdvanceDeliveryStage = {
                        val current = uiState.activeDelivery ?: return@RiderDeliveriesScreen
                        stepTime += 1_000L
                        when (val result = DeliveryLifecycleEngine.advance(current, stepTime)) {
                            is TransitionResult.Success -> {
                                val updated = result.delivery
                                if (updated.stage != DeliveryStage.DELIVERED) {
                                    stateFlow.value = uiState.copy(activeDelivery = updated)
                                }
                            }
                            is TransitionResult.InvalidTransition -> Unit
                        }
                    },
                    onNavigateToHome = {},
                    onDismissError = {},
                    onVerifyDelivery = {
                        verifyClicks++
                        val current = uiState.activeDelivery ?: return@RiderDeliveriesScreen
                        stepTime += 1_000L
                        val verified = DeliveryLifecycleEngine.advance(current, stepTime)
                        if (verified is TransitionResult.Success) {
                            val completed = DeliveryLifecycleEngine.toCompletedDelivery(
                                verified.delivery,
                                distanceKm = 3.5
                            )!!
                            stateFlow.value = uiState.copy(
                                availability = RiderAvailability.ONLINE_IDLE,
                                activeDelivery = null,
                                deliveryHistory = listOf(completed) + uiState.deliveryHistory
                            )
                        }
                    },
                    formatTimestamp = { "TS:$it" }
                )
            }
        }

        // 1. EN_ROUTE_TO_PICKUP -> ARRIVED_AT_PICKUP
        composeRule.onNodeWithTag("deliveries_advance_stage_btn")
            .performScrollTo()
            .assertTextContains("Arrived at pickup")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deliveries_active_stage_label")
            .performScrollTo()
            .assertTextContains("Arrived at pickup")

        // 2. ARRIVED_AT_PICKUP -> EN_ROUTE_TO_DROPOFF
        composeRule.onNodeWithTag("deliveries_advance_stage_btn")
            .performScrollTo()
            .assertTextContains("Confirm pickup")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deliveries_active_stage_label")
            .performScrollTo()
            .assertTextContains("En route to drop-off")

        // 3. EN_ROUTE_TO_DROPOFF -> ARRIVED_AT_DROPOFF
        composeRule.onNodeWithTag("deliveries_advance_stage_btn")
            .performScrollTo()
            .assertTextContains("Arrived at drop-off")
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("deliveries_active_stage_label")
            .performScrollTo()
            .assertTextContains("Arrived at drop-off")

        // 4. At ARRIVED_AT_DROPOFF: manual completion bypass is absent; Verify delivery button opens verification flow
        assertEquals(0, composeRule.onAllNodesWithTag("deliveries_advance_stage_btn").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("deliveries_verify_delivery_btn")
            .performScrollTo()
            .assertTextContains("Verify delivery")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, verifyClicks)

        assertEquals(0, composeRule.onAllNodesWithTag("rider_deliveries_active_card").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("rider_deliveries_empty_active").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_deliveries_screen")
            .performScrollToNode(hasTestTag("rider_deliveries_header"))
        composeRule.onNodeWithTag("deliveries_availability_badge")
            .assertTextContains("Online", substring = true)

        composeRule.onNodeWithTag("rider_deliveries_screen")
            .performScrollToNode(hasTestTag("history_item_del_101"))
        composeRule.onNodeWithTag("history_item_del_101").assertIsDisplayed()
        composeRule.onNodeWithTag("history_earnings_del_101")
            .performScrollTo()
            .assertTextContains("22.00 MAD", substring = true)
        composeRule.onNodeWithTag("history_cod_del_101")
            .performScrollTo()
            .assertTextContains("Unreported", substring = true)
            .assertTextContains("160.00 MAD", substring = true)
    }

    @Test
    fun actionInProgress_andInvalidTransitionErrorBanner_preventRepeatedTapsAndAllowDismiss() {
        var advanceAttempts = 0
        var dismissed = false

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                RiderDeliveriesScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleActiveDelivery(DeliveryStage.EN_ROUTE_TO_PICKUP),
                        isActionInProgress = true,
                        actionError = RiderActionError.INVALID_STAGE_TRANSITION
                    ),
                    onAdvanceDeliveryStage = { advanceAttempts++ },
                    onNavigateToHome = {},
                    onDismissError = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("rider_deliveries_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_deliveries_dismiss_error_btn").performClick()
        assertTrue(dismissed)

        composeRule.onNodeWithTag("deliveries_advance_stage_btn")
            .performScrollTo()
            .assertIsNotEnabled()
            .performClick()
        composeRule.onNodeWithTag("deliveries_action_progress").assertIsDisplayed()
        assertEquals(0, advanceAttempts)
    }

    @Test
    fun historyList_separatesCodFromRiderEarningsAcrossPrepaidAndCodDeliveries() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                RiderDeliveriesScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ONLINE_IDLE,
                        deliveryHistory = listOf(
                            sampleCompletedDelivery("h_cod", DeliveryPaymentType.CASH_ON_DELIVERY),
                            sampleCompletedDelivery("h_pre", DeliveryPaymentType.PREPAID)
                        )
                    ),
                    onAdvanceDeliveryStage = {},
                    onNavigateToHome = {},
                    onDismissError = {},
                    formatTimestamp = { "TS:$it" }
                )
            }
        }

        composeRule.onNodeWithTag("rider_deliveries_history_count").assertTextContains("2")
        composeRule.onNodeWithTag("rider_deliveries_screen")
            .performScrollToNode(hasTestTag("history_item_h_cod"))
        composeRule.onNodeWithTag("history_earnings_h_cod")
            .performScrollTo()
            .assertTextContains("20.00 MAD", substring = true)
        composeRule.onNodeWithTag("history_cod_h_cod")
            .performScrollTo()
            .assertTextContains("135.00 MAD")

        composeRule.onNodeWithTag("rider_deliveries_screen")
            .performScrollToNode(hasTestTag("history_item_h_pre"))
        composeRule.onNodeWithTag("history_earnings_h_pre")
            .performScrollTo()
            .assertTextContains("20.00 MAD", substring = true)
        assertEquals(0, composeRule.onAllNodesWithTag("history_cod_h_pre").fetchSemanticsNodes().size)
    }

    @Test
    fun arabicLanguage_rendersTranslatedCopyAndRtlLayoutDirection() {
        var observedDirection: LayoutDirection? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                observedDirection = LocalLayoutDirection.current
                RiderDeliveriesScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        activeDelivery = null,
                        deliveryHistory = emptyList()
                    ),
                    onAdvanceDeliveryStage = {},
                    onNavigateToHome = {},
                    onDismissError = {}
                )
            }
        }

        assertEquals(LayoutDirection.Rtl, observedDirection)
        composeRule.onNodeWithText("إدارة التوصيلات").assertIsDisplayed()
        composeRule.onNodeWithText("لا توجد توصيلة نشطة").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_deliveries_screen")
            .performScrollToNode(hasTestTag("rider_deliveries_empty_history"))
        composeRule.onNodeWithText("لا توجد توصيلات مكتملة").assertIsDisplayed()
    }

    @Test
    fun exceptionalOutbox_syncedState_displaysActiveLockNoticeAndBlocksManualDelivered() {
        val syncedOutbox = com.example.domain.verification.ExceptionalDeliveryOutboxRecord(
            deliveryId = "del_101",
            orderNumber = "AW-901",
            idempotencyKey = "evt_deliv_1",
            reason = com.example.domain.verification.ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            syncStatus = com.example.domain.verification.ExceptionalOutboxSyncStatus.SYNCED,
            attemptCount = 2,
            supportCaseId = "case_901",
            createdAtMillis = 5_000L,
            lastAttemptAtMillis = 9_000L,
            syncedAtMillis = 9_000L
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderDeliveriesScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        isOnline = true,
                        availability = RiderAvailability.ON_DELIVERY,
                        activeDelivery = sampleActiveDelivery(DeliveryStage.ARRIVED_AT_DROPOFF),
                        activeExceptionalOutbox = syncedOutbox
                    ),
                    onAdvanceDeliveryStage = {},
                    onNavigateToHome = {},
                    onDismissError = {},
                    formatTimestamp = { "TS:$it" }
                )
            }
        }

        composeRule.onNodeWithTag("deliveries_verification_exceptional_badge")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("deliveries_exceptional_active_lock_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Verification was not completed", substring = true)
            .assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("deliveries_advance_stage_btn").fetchSemanticsNodes().size)
    }
}
