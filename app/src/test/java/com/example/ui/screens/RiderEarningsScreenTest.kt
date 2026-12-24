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
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.EarningsSummary
import com.example.data.model.LocationPoint
import com.example.domain.EarningsCalculator
import com.example.i18n.AppLanguage
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.RiderActionError
import com.example.ui.viewmodel.RiderUiState
import java.util.Calendar
import java.util.TimeZone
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
class RiderEarningsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val pickup = LocationPoint(
        label = "Riad Snack",
        address = "10 Rue Hassan II",
        latitude = 33.59,
        longitude = -7.62,
        contactName = "Said"
    )

    private val dropoff = LocationPoint(
        label = "Bureau Maarif",
        address = "77 Bd Bir Anzarane",
        latitude = 33.58,
        longitude = -7.63,
        contactName = "Meryem"
    )

    private fun utcMillis(year: Int, monthZeroBased: Int, day: Int, hour: Int): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(year, monthZeroBased, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun sampleDeliveries(): Pair<Long, List<CompletedDelivery>> {
        // Wednesday 2026-12-16 14:00 UTC
        val referenceMillis = utcMillis(2026, Calendar.DECEMBER, 16, 14)
        val todayCod = CompletedDelivery(
            deliveryId = "d_today",
            orderNumber = "AW-101",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 15000L,
            reportedCashCollectedCentimes = 15000L,
            codCollectionStatus = CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED,
            baseDeliveryFeeCentimes = 1600L,
            tipCentimes = 400L,
            distanceKm = 3.1,
            itemCount = 2,
            itemSummary = "2x Tanjia",
            acceptedAtMillis = referenceMillis - 1_800_000L,
            completedAtMillis = referenceMillis - 600_000L
        )
        // Monday 2026-12-14 11:00 UTC (same week, not today)
        val weekPrepaid = CompletedDelivery(
            deliveryId = "d_week",
            orderNumber = "AW-102",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            reportedCashCollectedCentimes = 0L,
            codCollectionStatus = CodCollectionStatus.NOT_APPLICABLE,
            baseDeliveryFeeCentimes = 2200L,
            tipCentimes = 800L,
            distanceKm = 4.5,
            itemCount = 3,
            itemSummary = "3x Harira",
            acceptedAtMillis = utcMillis(2026, Calendar.DECEMBER, 14, 10),
            completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 14, 11)
        )
        // Previous week Friday 2026-12-11 18:00 UTC (all-time only; unreported COD)
        val olderCod = CompletedDelivery(
            deliveryId = "d_old",
            orderNumber = "AW-103",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 20000L,
            reportedCashCollectedCentimes = null,
            codCollectionStatus = CodCollectionStatus.UNKNOWN_UNREPORTED,
            baseDeliveryFeeCentimes = 2500L,
            tipCentimes = 500L,
            distanceKm = 5.0,
            itemCount = 4,
            itemSummary = "4x Brochettes",
            acceptedAtMillis = utcMillis(2026, Calendar.DECEMBER, 11, 17),
            completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 11, 18)
        )
        return referenceMillis to listOf(todayCod, weekPrepaid, olderCod)
    }

    @Test
    fun loadingAndErrorStates_renderAndAllowDismissAndBlockRepeatedRefresh() {
        var dismissed = false
        var refreshClicks = 0
        val stateFlow = MutableStateFlow(RiderUiState(isLoading = true))

        composeRule.setContent {
            val uiState by stateFlow.collectAsState()
            AwidegTheme(language = AppLanguage.FR) {
                RiderEarningsScreen(
                    uiState = uiState,
                    onRefreshEarnings = { refreshClicks++ },
                    onDismissError = { dismissed = true }
                )
            }
        }
        composeRule.onNodeWithTag("rider_earnings_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_earnings_loading").assertIsDisplayed()

        stateFlow.value = RiderUiState(
            isLoading = false,
            isActionInProgress = true,
            actionError = RiderActionError.GENERAL_ACTION_FAILURE
        )
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rider_earnings_error_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_earnings_dismiss_error_btn").performClick()
        assertTrue(dismissed)

        composeRule.onNodeWithTag("rider_earnings_refresh_progress").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_earnings_refresh_btn")
            .assertIsNotEnabled()
            .performClick()
        assertEquals(0, refreshClicks)
    }

    @Test
    fun initialEmptyState_displaysZeroTotalsEmptyPeriodHintAndEmptyLedger() {
        var refreshClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                RiderEarningsScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        earningsSummary = EarningsSummary(),
                        deliveryHistory = emptyList()
                    ),
                    onRefreshEarnings = { refreshClicks++ },
                    onDismissError = {}
                )
            }
        }

        composeRule.onNodeWithTag("earnings_total_value").assertTextContains("0.00 MAD")
        composeRule.onNodeWithTag("earnings_delivery_count").assertTextContains("0", substring = true)
        composeRule.onNodeWithTag("earnings_period_empty_hint").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("earnings_composition_bar").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("rider_earnings_refresh_btn")
            .assertIsEnabled()
            .performClick()
        assertEquals(1, refreshClicks)

        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_empty_ledger"))
        composeRule.onNodeWithTag("rider_earnings_empty_ledger").assertIsDisplayed()
    }

    @Test
    fun periodSelector_switchesBetweenTodayThisWeekAndAllTimeWithCodSeparated() {
        val (refMillis, history) = sampleDeliveries()
        val summary = EarningsCalculator.calculateSummary(
            deliveries = history,
            referenceTimeMillis = refMillis,
            timeZone = TimeZone.getTimeZone("UTC")
        )

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderEarningsScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        earningsSummary = summary,
                        deliveryHistory = history
                    ),
                    onRefreshEarnings = {},
                    onDismissError = {},
                    formatTimestamp = { "TS:$it" }
                )
            }
        }

        // Default: TODAY -> 1 delivery, 16 + 4 = 20.00 MAD earnings, 150.00 MAD COD separate
        composeRule.onNodeWithTag("earnings_total_value").assertTextContains("20.00 MAD")
        composeRule.onNodeWithTag("earnings_delivery_count").assertTextContains("1", substring = true)
        composeRule.onNodeWithTag("earnings_composition_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_breakdown_card"))
        composeRule.onNodeWithTag("earnings_base_fees_value").performScrollTo().assertTextContains("16.00 MAD")
        composeRule.onNodeWithTag("earnings_tips_value").performScrollTo().assertTextContains("4.00 MAD")
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_cod_card"))
        composeRule.onNodeWithTag("earnings_cod_collected_value").performScrollTo().assertTextContains("150.00 MAD")
        composeRule.onNodeWithTag("earnings_cod_explanation").performScrollTo().assertIsDisplayed()

        // Switch to THIS_WEEK -> 2 deliveries, (16+22)=38.00 base, (4+8)=12.00 tips, 50.00 MAD total, 150.00 MAD COD
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_period_selector"))
        composeRule.onNodeWithTag("period_chip_this_week").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_summary_card"))
        composeRule.onNodeWithTag("earnings_total_value").performScrollTo().assertTextContains("50.00 MAD")
        composeRule.onNodeWithTag("earnings_delivery_count").assertTextContains("2", substring = true)
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_breakdown_card"))
        composeRule.onNodeWithTag("earnings_base_fees_value").performScrollTo().assertTextContains("38.00 MAD")
        composeRule.onNodeWithTag("earnings_tips_value").performScrollTo().assertTextContains("12.00 MAD")
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_cod_card"))
        composeRule.onNodeWithTag("earnings_cod_collected_value").performScrollTo().assertTextContains("150.00 MAD")

        // Switch to ALL_TIME -> 3 deliveries, (38+25)=63.00 base, (12+5)=17.00 tips, 80.00 MAD total, 150.00 reported / 350.00 expected COD, 1 unreported
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_period_selector"))
        composeRule.onNodeWithTag("period_chip_all_time").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_summary_card"))
        composeRule.onNodeWithTag("earnings_total_value").performScrollTo().assertTextContains("80.00 MAD")
        composeRule.onNodeWithTag("earnings_delivery_count").assertTextContains("3", substring = true)
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_breakdown_card"))
        composeRule.onNodeWithTag("earnings_base_fees_value").performScrollTo().assertTextContains("63.00 MAD")
        composeRule.onNodeWithTag("earnings_tips_value").performScrollTo().assertTextContains("17.00 MAD")
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_cod_card"))
        composeRule.onNodeWithTag("earnings_cod_collected_value").performScrollTo().assertTextContains("150.00 MAD")
        composeRule.onNodeWithTag("earnings_cod_expected_value").performScrollTo().assertTextContains("350.00 MAD")
        composeRule.onNodeWithTag("earnings_cod_unreported_count").performScrollTo().assertTextContains("1", substring = true)

        // Ledger displays all completed deliveries with COD shown only for COD orders
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_ledger_header"))
        composeRule.onNodeWithTag("rider_earnings_ledger_count").performScrollTo().assertTextContains("3")
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("ledger_item_d_today"))
        composeRule.onNodeWithTag("ledger_earnings_d_today").performScrollTo().assertTextContains("20.00 MAD")
        composeRule.onNodeWithTag("ledger_cod_d_today").performScrollTo().assertTextContains("150.00 MAD")

        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("ledger_item_d_week"))
        composeRule.onNodeWithTag("ledger_earnings_d_week").performScrollTo().assertTextContains("30.00 MAD")
        assertEquals(0, composeRule.onAllNodesWithTag("ledger_cod_d_week").fetchSemanticsNodes().size)
    }

    @Test
    fun earningsAndDeliveriesScreens_displayConsistentPerDeliveryFigures() {
        val (refMillis, history) = sampleDeliveries()
        val summary = EarningsCalculator.calculateSummary(
            deliveries = history,
            referenceTimeMillis = refMillis,
            timeZone = TimeZone.getTimeZone("UTC")
        )
        val state = RiderUiState(
            isLoading = false,
            earningsSummary = summary,
            deliveryHistory = history
        )

        val showEarnings = MutableStateFlow(false)

        composeRule.setContent {
            val isEarnings by showEarnings.collectAsState()
            AwidegTheme(language = AppLanguage.FR) {
                if (!isEarnings) {
                    RiderDeliveriesScreen(
                        uiState = state,
                        onAdvanceDeliveryStage = {},
                        onNavigateToHome = {},
                        onDismissError = {},
                        formatTimestamp = { "TS:$it" }
                    )
                } else {
                    RiderEarningsScreen(
                        uiState = state,
                        onRefreshEarnings = {},
                        onDismissError = {},
                        formatTimestamp = { "TS:$it" }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("rider_deliveries_screen")
            .performScrollToNode(hasTestTag("history_item_d_today"))
        composeRule.onNodeWithTag("history_earnings_d_today")
            .performScrollTo()
            .assertTextContains("20.00 MAD", substring = true)
        composeRule.onNodeWithTag("history_cod_d_today")
            .performScrollTo()
            .assertTextContains("150.00 MAD")

        showEarnings.value = true
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("ledger_item_d_today"))
        composeRule.onNodeWithTag("ledger_earnings_d_today")
            .performScrollTo()
            .assertTextContains("20.00 MAD")
        composeRule.onNodeWithTag("ledger_cod_d_today")
            .performScrollTo()
            .assertTextContains("150.00 MAD")
    }

    @Test
    fun arabicLanguage_rendersTranslatedCopyAndRtlLayoutDirection() {
        var observedDirection: LayoutDirection? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                observedDirection = LocalLayoutDirection.current
                RiderEarningsScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        earningsSummary = EarningsSummary(),
                        deliveryHistory = emptyList()
                    ),
                    onRefreshEarnings = {},
                    onDismissError = {}
                )
            }
        }

        assertEquals(LayoutDirection.Rtl, observedDirection)
        composeRule.onNodeWithText("الأرباح").assertIsDisplayed()
        composeRule.onNodeWithTag("period_chip_today").assertTextContains("اليوم")
        composeRule.onNodeWithTag("period_chip_this_week").assertTextContains("هذا الأسبوع")
        composeRule.onNodeWithTag("rider_earnings_screen")
            .performScrollToNode(hasTestTag("rider_earnings_cod_card"))
        composeRule.onNodeWithText("النقد المحصل (COD)").assertIsDisplayed()
    }
}
