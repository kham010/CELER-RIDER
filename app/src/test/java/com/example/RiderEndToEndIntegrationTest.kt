package com.example

import android.app.Application
import android.os.Looper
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
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryEntity
import com.example.data.mock.LocalOfferDataSource
import com.example.data.mock.LocalSimulationOfferSpec
import com.example.data.mock.LocalSimulationOffers
import com.example.data.mock.NonProductionLocalVerificationGateway
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.data.network.ConnectivityObserver
import com.example.data.repository.LocalDeliveryVerificationRepository
import com.example.data.repository.LocalRiderDispatchRepository
import com.example.data.repository.LocalRiderEarningsRepository
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderLocationProvider
import com.example.domain.location.RiderLocationState
import com.example.domain.verification.VerificationGatewayOutcome
import com.example.i18n.AppLanguage
import com.example.ui.screens.DeliveryVerificationScreen
import com.example.ui.screens.RiderDeliveriesScreen
import com.example.ui.screens.RiderEarningsScreen
import com.example.ui.screens.RiderHomeScreen
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.RiderActionError
import com.example.ui.viewmodel.RiderViewModel
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RiderEndToEndIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private enum class TabScreen {
        HOME,
        DELIVERIES,
        EARNINGS,
        VERIFICATION
    }

    private val utc = TimeZone.getTimeZone("UTC")

    private val pickup = LocationPoint(
        label = "[Local Sim] Dar Zellige Kitchen",
        address = "18 Boulevard d'Anfa, Casablanca",
        latitude = 33.5912,
        longitude = -7.6324,
        contactName = "Sim Pickup Contact"
    )

    private val dropoff = LocationPoint(
        label = "[Local Sim] Drop-off Maarif",
        address = "42 Rue Normandie, Maarif, Casablanca",
        latitude = 33.5825,
        longitude = -7.6368,
        contactName = "Sim Drop-off Contact"
    )

    private fun utcMillis(year: Int, monthZeroBased: Int, day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply {
            set(year, monthZeroBased, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setRiderAvailability(RiderAvailability.OFFLINE)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(60)
            shadowOf(Looper.getMainLooper()).idle()
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setRiderAvailability(RiderAvailability.OFFLINE)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            composeRule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(40, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun createWiredViewModel(
        app: Application,
        offers: List<DeliveryOffer>,
        clock: () -> Long,
        deliveryIdGenerator: () -> String = { "del_${clock()}" },
        connectivityObserver: TestConnectivityObserver = TestConnectivityObserver(false),
        verificationGateway: NonProductionLocalVerificationGateway = NonProductionLocalVerificationGateway(clock = clock)
    ): Pair<RiderViewModel, ViewModelStore> {
        val db = RiderDatabase.getInstance(app)
        val prefs = PreferencesManager(app)
        val offerSource = LocalOfferDataSource(offers = offers, clock = clock)
        val dispatchRepo = LocalRiderDispatchRepository(
            database = db,
            deliveryDao = db.riderDeliveryDao(),
            preferencesManager = prefs,
            offerDataSource = offerSource,
            clock = clock,
            deliveryIdGenerator = deliveryIdGenerator
        )
        val earningsRepo = LocalRiderEarningsRepository(
            deliveryDao = db.riderDeliveryDao(),
            clock = clock,
            timeZone = utc
        )
        val verificationRepo = LocalDeliveryVerificationRepository(
            database = db,
            deliveryDao = db.riderDeliveryDao(),
            verificationDao = db.deliveryVerificationDao(),
            gateway = verificationGateway,
            clock = clock
        )
        val store = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                return RiderViewModel(
                    dispatchRepository = dispatchRepo,
                    earningsRepository = earningsRepo,
                    connectivityObserver = connectivityObserver,
                    locationProvider = TestLocationProvider(),
                    clock = clock,
                    verificationRepository = verificationRepo
                ) as T
            }
        }
        val vm = ViewModelProvider(store, factory)[RiderViewModel::class.java]
        return vm to store
    }

    @Test
    fun endToEndJourney_offlineToOnlineDeclineExpiredAcceptCompleteAndEarningsConsistency() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // Wednesday 2026-12-16 12:00 UTC
        var now = utcMillis(2026, Calendar.DECEMBER, 16, 12, 0)
        var seq = 1

        // Seed two earlier deliveries from same week (Monday) and previous week (Friday)
        // to prove Today / This week / All time filtering AND ledger completeness.
        runBlocking {
            val dao = RiderDatabase.getInstance(app).riderDeliveryDao()
            dao.insertDelivery(
                RiderDeliveryEntity(
                    deliveryId = "del_week_prior",
                    orderNumber = "AW-090",
                    stage = DeliveryStage.DELIVERED,
                    pickupLocation = pickup,
                    dropoffLocation = dropoff,
                    paymentType = DeliveryPaymentType.PREPAID,
                    expectedCodCentimes = 0L,
                    reportedCashCollectedCentimes = 0L,
                    codCollectionStatus = CodCollectionStatus.NOT_APPLICABLE,
                    baseDeliveryFeeCentimes = 2000L,
                    tipCentimes = 500L,
                    distanceKm = 2.5,
                    itemCount = 2,
                    itemSummary = "2x Lunch",
                    acceptedAtMillis = utcMillis(2026, Calendar.DECEMBER, 14, 11, 0),
                    completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 14, 11, 30)
                )
            )
            dao.insertDelivery(
                RiderDeliveryEntity(
                    deliveryId = "del_old_prior",
                    orderNumber = "AW-080",
                    stage = DeliveryStage.DELIVERED,
                    pickupLocation = pickup,
                    dropoffLocation = dropoff,
                    paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                    expectedCodCentimes = 10000L,
                    reportedCashCollectedCentimes = 10000L,
                    codCollectionStatus = CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED,
                    baseDeliveryFeeCentimes = 1500L,
                    tipCentimes = 500L,
                    distanceKm = 3.0,
                    itemCount = 1,
                    itemSummary = "1x Dinner",
                    acceptedAtMillis = utcMillis(2026, Calendar.DECEMBER, 11, 19, 0),
                    completedAtMillis = utcMillis(2026, Calendar.DECEMBER, 11, 19, 30)
                )
            )
        }

        val offerDeclined = LocalSimulationOfferSpec(
            offerId = "off_decline",
            orderNumber = "SIM-100",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            pickupEtaMinutes = 4,
            estimatedTripMinutes = 10,
            distanceKm = 1.8,
            baseDeliveryFeeCentimes = 1200L,
            estimatedTipCentimes = 300L,
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            itemCount = 1,
            itemSummary = "1x Tea Box",
            createdAtMillis = now,
            expiresAtMillis = now + 300_000L
        ).toDeliveryOffer()

        val offerExpired = LocalSimulationOfferSpec(
            offerId = "off_expired",
            orderNumber = "SIM-101",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            pickupEtaMinutes = 5,
            estimatedTripMinutes = 12,
            distanceKm = 2.1,
            baseDeliveryFeeCentimes = 1400L,
            estimatedTipCentimes = 200L,
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            itemCount = 1,
            itemSummary = "1x Expired Order",
            createdAtMillis = now - 120_000L,
            expiresAtMillis = now - 5_000L
        ).toDeliveryOffer()

        val offerValidCod = LocalSimulationOfferSpec(
            offerId = "off_valid_cod",
            orderNumber = "SIM-102",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            pickupEtaMinutes = 5,
            estimatedTripMinutes = 11,
            distanceKm = 2.4,
            baseDeliveryFeeCentimes = 1600L,
            estimatedTipCentimes = 400L,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 13500L,
            itemCount = 2,
            itemSummary = "2x Tajine Royal",
            deliveryNotes = "Sonner à l'entrée B",
            createdAtMillis = now,
            expiresAtMillis = now + 600_000L
        ).toDeliveryOffer()

        val connectivity = TestConnectivityObserver(false)
        val mockGateway = NonProductionLocalVerificationGateway(clock = { now })
        val (vm, vmStore) = createWiredViewModel(
            app = app,
            offers = listOf(offerDeclined, offerExpired, offerValidCod),
            clock = { now },
            deliveryIdGenerator = { "del_e2e_${seq++}" },
            connectivityObserver = connectivity,
            verificationGateway = mockGateway
        )

        val currentTab = MutableStateFlow(TabScreen.HOME)
        val darkMode = MutableStateFlow(true)
        val language = MutableStateFlow(AppLanguage.EN)
        val showHost = MutableStateFlow(true)

        try {
            composeRule.setContent {
                val visible by showHost.collectAsState()
                if (visible) {
                    val uiState by vm.uiState.collectAsState()
                    val tab by currentTab.collectAsState()
                    val isDark by darkMode.collectAsState()
                    val lang by language.collectAsState()

                    AwidegTheme(darkTheme = isDark, language = lang) {
                        when (tab) {
                            TabScreen.HOME -> RiderHomeScreen(
                                uiState = uiState,
                                riderName = "Amina",
                                onNavigateToProfile = {},
                                onGoOnline = vm::goOnline,
                                onGoOffline = vm::goOffline,
                                onAcceptOffer = vm::acceptOffer,
                                onDeclineOffer = vm::declineOffer,
                                onExpireOffer = vm::expireOffer,
                                onAdvanceDeliveryStage = vm::advanceToNextStage,
                                onDismissError = vm::clearActionError,
                                onVerifyDelivery = { currentTab.value = TabScreen.VERIFICATION },
                                onRetryPendingVerification = vm::retryPendingVerification,
                                currentTimeProvider = { now }
                            )
                            TabScreen.DELIVERIES -> RiderDeliveriesScreen(
                                uiState = uiState,
                                onAdvanceDeliveryStage = vm::advanceToNextStage,
                                onNavigateToHome = { currentTab.value = TabScreen.HOME },
                                onDismissError = vm::clearActionError,
                                onVerifyDelivery = { currentTab.value = TabScreen.VERIFICATION },
                                onRetryPendingVerification = vm::retryPendingVerification,
                                formatTimestamp = { "TS:$it" }
                            )
                            TabScreen.EARNINGS -> RiderEarningsScreen(
                                uiState = uiState,
                                onRefreshEarnings = { vm.refreshEarnings(now) },
                                onDismissError = vm::clearActionError,
                                formatTimestamp = { "TS:$it" }
                            )
                            TabScreen.VERIFICATION -> DeliveryVerificationScreen(
                                uiState = uiState,
                                onBack = { currentTab.value = TabScreen.DELIVERIES },
                                onSubmitQrPayload = vm::submitQrVerification,
                                onSubmitOtp = vm::submitOtpVerification,
                                onRetryPendingVerification = vm::retryPendingVerification,
                                onReportExceptionalDelivery = vm::reportExceptionalDelivery,
                                onClearFeedback = vm::clearVerificationFeedback,
                                cameraPermissionOverride = true,
                                cameraPreviewContent = { _, _ -> }
                            )
                        }
                    }
                }
            }

            // Scenario A: Initial state -> OFFLINE, no pending offer shown, no active delivery, Today = 0.00 MAD
            waitUntil { !vm.uiState.value.isLoading }
            composeRule.onNodeWithTag("rider_availability_status_text").assertTextContains("Offline")
            assertEquals(0, composeRule.onAllNodesWithTag("rider_pending_offer_card").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("rider_idle_waiting_card").assertIsDisplayed()
            composeRule.onNodeWithTag("rider_home_screen").performScrollToNode(hasTestTag("rider_home_earnings_card"))
            composeRule.onNodeWithTag("rider_today_delivery_count").performScrollTo().assertTextContains("0")
            composeRule.onNodeWithTag("rider_today_total_earnings").performScrollTo().assertTextContains("0.00 MAD")

            // Switch to Deliveries & Earnings before going online -> empty active & Today = 0.00 MAD
            currentTab.value = TabScreen.DELIVERIES
            waitUntil { composeRule.onAllNodesWithTag("rider_deliveries_empty_active").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("rider_deliveries_history_count").assertTextContains("2")

            currentTab.value = TabScreen.EARNINGS
            waitUntil { composeRule.onAllNodesWithTag("rider_earnings_summary_card").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("earnings_total_value").assertTextContains("0.00 MAD")
            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_ledger_header"))
            composeRule.onNodeWithTag("rider_earnings_ledger_note").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("rider_earnings_ledger_count").performScrollTo().assertTextContains("2")

            // Scenario B: Return to Home and Go Online (works offline network & missing GPS)
            currentTab.value = TabScreen.HOME
            waitUntil { composeRule.onAllNodesWithTag("rider_go_online_btn").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("rider_go_online_btn").performScrollTo().performClick()
            waitUntil { vm.uiState.value.availability == RiderAvailability.ONLINE_IDLE && vm.uiState.value.pendingOffer?.offerId == "off_decline" }

            composeRule.onNodeWithTag("rider_availability_status_text").assertTextContains("Online", substring = true)
            composeRule.onNodeWithTag("rider_pending_offer_card").assertIsDisplayed()
            composeRule.onNodeWithText("#SIM-100").assertIsDisplayed()

            // Scenario C1: Decline offer 1 -> advances to expired offer 2
            composeRule.onNodeWithTag("rider_decline_offer_btn").performScrollTo().performClick()
            waitUntil { vm.uiState.value.pendingOffer?.offerId == "off_expired" }

            composeRule.onNodeWithTag("rider_home_screen").performScrollToNode(hasTestTag("rider_pending_offer_card"))
            composeRule.onNodeWithTag("rider_offer_expired_badge").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("rider_accept_offer_btn").performScrollTo().assertIsNotEnabled()

            // Direct accept on expired offer would be rejected cleanly; click Refresh to clear expired offer
            composeRule.onNodeWithTag("rider_expire_offer_btn").performScrollTo().performClick()
            waitUntil { vm.uiState.value.pendingOffer?.offerId == "off_valid_cod" }
            assertNull(vm.uiState.value.activeDelivery)

            // Scenario D: Accept valid COD offer -> active delivery on Home, Go Offline hidden, Earnings still 0.00 MAD
            composeRule.onNodeWithTag("rider_offer_estimated_earnings").performScrollTo().assertTextContains("20.00 MAD")
            composeRule.onNodeWithTag("rider_offer_cod_amount").performScrollTo().assertTextContains("135.00 MAD")
            composeRule.onNodeWithTag("rider_accept_offer_btn").performScrollTo().assertIsEnabled().performClick()
            waitUntil { vm.uiState.value.activeDelivery != null }

            composeRule.onNodeWithTag("rider_home_screen").performScrollToNode(hasTestTag("rider_home_availability_card"))
            composeRule.onNodeWithTag("rider_availability_status_text").assertTextContains("On delivery")
            composeRule.onNodeWithTag("rider_home_screen").performScrollToNode(hasTestTag("rider_active_delivery_card"))
            composeRule.onNodeWithTag("rider_active_delivery_card").assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithTag("rider_go_offline_btn").fetchSemanticsNodes().size)
            assertEquals(0, composeRule.onAllNodesWithTag("rider_pending_offer_card").fetchSemanticsNodes().size)

            // Verify Earnings remain 0.00 MAD today while delivery is active (accepted != earned)
            currentTab.value = TabScreen.EARNINGS
            waitUntil { composeRule.onAllNodesWithTag("earnings_total_value").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("earnings_total_value").assertTextContains("0.00 MAD")

            // Verify invalid transition jump from ViewModel is rejected without mutating DB stage
            vm.advanceDeliveryStage(DeliveryStage.DELIVERED)
            waitUntil { vm.uiState.value.actionError == RiderActionError.VERIFICATION_REQUIRED }
            assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, vm.uiState.value.activeDelivery?.stage)
            vm.clearActionError()
            waitUntil { vm.uiState.value.actionError == null }

            // Scenario E: Progress all 5 stages on Deliveries workspace until DELIVERED
            currentTab.value = TabScreen.DELIVERIES
            waitUntil { composeRule.onAllNodesWithTag("rider_deliveries_active_card").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("deliveries_active_earnings").performScrollTo().assertTextContains("20.00 MAD")
            composeRule.onNodeWithTag("deliveries_active_cod_amount").performScrollTo().assertTextContains("135.00 MAD")

            val expectedTransitions = listOf(
                "Arrived at pickup" to DeliveryStage.ARRIVED_AT_PICKUP,
                "Confirm pickup" to DeliveryStage.EN_ROUTE_TO_DROPOFF,
                "Arrived at drop-off" to DeliveryStage.ARRIVED_AT_DROPOFF
            )
            for ((buttonText, nextStage) in expectedTransitions) {
                now += 60_000L
                composeRule.onNodeWithTag("deliveries_advance_stage_btn")
                    .performScrollTo()
                    .assertTextContains(buttonText)
                    .performClick()
                waitUntil { vm.uiState.value.activeDelivery?.stage == nextStage }
            }

            // Final completion at ARRIVED_AT_DROPOFF: manual completion bypass is blocked, Verify delivery opens scanner
            now += 60_000L
            assertEquals(0, composeRule.onAllNodesWithTag("deliveries_advance_stage_btn").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("deliveries_verify_delivery_btn")
                .performScrollTo()
                .assertTextContains("Verify delivery")
                .performClick()
            waitUntil { composeRule.onAllNodesWithTag("delivery_verification_screen").fetchSemanticsNodes().isNotEmpty() }

            // Submit valid QR while offline -> stays PENDING_SERVER_ACK, NOT DELIVERED, 0 earnings
            val validToken = "e2e-valid-qr-proof-token-001"
            mockGateway.isOnline = false
            mockGateway.registerValidQrToken("SIM-102", validToken)
            val validQr = "awideg://delivery-verify?v=1&order=SIM-102&delivery=del_e2e_1&token=$validToken"
            vm.submitQrVerification(validQr)
            waitUntil { vm.uiState.value.activeVerification?.isPendingServerAck == true }
            val pendingIdempotencyKey = vm.uiState.value.activeVerification!!.idempotencyKey
            assertNotNull(vm.uiState.value.activeDelivery)
            assertEquals(2, vm.uiState.value.deliveryHistory.size)

            // Restore network, resolve pending confirmation on server, and retry -> transitions to DELIVERED
            connectivity.setOnline(true)
            mockGateway.isOnline = true
            mockGateway.resolvePendingConfirmation(
                pendingIdempotencyKey,
                VerificationGatewayOutcome.Verified(
                    serverConfirmationId = "mock_srv_del_e2e_1",
                    confirmedAtMillis = now
                )
            )
            composeRule.onNodeWithTag("verification_retry_pending_btn")
                .performScrollTo()
                .performClick()
            waitUntil {
                vm.uiState.value.activeDelivery == null &&
                    vm.uiState.value.availability == RiderAvailability.ONLINE_IDLE &&
                    vm.uiState.value.deliveryHistory.size == 3
            }
            composeRule.onNodeWithTag("verification_back_btn").performClick()
            waitUntil { composeRule.onAllNodesWithTag("rider_deliveries_empty_active").fetchSemanticsNodes().isNotEmpty() }

            composeRule.onNodeWithTag("rider_deliveries_screen").performScrollToNode(hasTestTag("rider_deliveries_empty_active"))
            composeRule.onNodeWithTag("rider_deliveries_empty_active").assertIsDisplayed()
            composeRule.onNodeWithTag("rider_deliveries_screen").performScrollToNode(hasTestTag("rider_deliveries_header"))
            composeRule.onNodeWithTag("deliveries_availability_badge").assertTextContains("Online", substring = true)
            composeRule.onNodeWithTag("rider_deliveries_screen").performScrollToNode(hasTestTag("history_item_del_e2e_1"))
            composeRule.onNodeWithTag("history_earnings_del_e2e_1").performScrollTo().assertTextContains("20.00 MAD", substring = true)
            composeRule.onNodeWithTag("history_cod_del_e2e_1").performScrollTo()
                .assertTextContains("Unreported", substring = true)
                .assertTextContains("135.00 MAD", substring = true)

            // Home reflects updated Today count = 1 and Today earnings = 20.00 MAD
            currentTab.value = TabScreen.HOME
            waitUntil { composeRule.onAllNodesWithTag("rider_home_earnings_card").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("rider_home_screen").performScrollToNode(hasTestTag("rider_home_earnings_card"))
            composeRule.onNodeWithTag("rider_today_delivery_count").performScrollTo().assertTextContains("1")
            composeRule.onNodeWithTag("rider_today_total_earnings").performScrollTo().assertTextContains("20.00 MAD")

            // Earnings reflects Today = 20.00 MAD, This Week = 45.00 MAD, All Time = 65.00 MAD, COD separated
            currentTab.value = TabScreen.EARNINGS
            waitUntil { composeRule.onAllNodesWithTag("rider_earnings_summary_card").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("earnings_total_value").assertTextContains("20.00 MAD")
            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_cod_card"))
            composeRule.onNodeWithTag("earnings_cod_collected_value").performScrollTo().assertTextContains("0.00 MAD")
            composeRule.onNodeWithTag("earnings_cod_expected_value").performScrollTo().assertTextContains("135.00 MAD")
            composeRule.onNodeWithTag("earnings_cod_unreported_count").performScrollTo().assertTextContains("1", substring = true)

            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_period_selector"))
            composeRule.onNodeWithTag("period_chip_this_week").performClick()
            waitUntil { true }
            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_summary_card"))
            composeRule.onNodeWithTag("earnings_total_value").performScrollTo().assertTextContains("45.00 MAD")

            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_period_selector"))
            composeRule.onNodeWithTag("period_chip_all_time").performClick()
            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_summary_card"))
            composeRule.onNodeWithTag("earnings_total_value").performScrollTo().assertTextContains("65.00 MAD")
            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_cod_card"))
            composeRule.onNodeWithTag("earnings_cod_collected_value").performScrollTo().assertTextContains("100.00 MAD")
            composeRule.onNodeWithTag("earnings_cod_expected_value").performScrollTo().assertTextContains("235.00 MAD")

            // Ledger always shows all 3 completed deliveries regardless of period
            composeRule.onNodeWithTag("rider_earnings_screen").performScrollToNode(hasTestTag("rider_earnings_ledger_header"))
            composeRule.onNodeWithTag("rider_earnings_ledger_count").performScrollTo().assertTextContains("3")

            // Switch to Light theme + French, then Light Arabic RTL to confirm rendering cleanly
            darkMode.value = false
            language.value = AppLanguage.FR
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Toutes les livraisons terminées").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("rider_earnings_ledger_note").performScrollTo().assertIsDisplayed()

            language.value = AppLanguage.AR
            composeRule.waitForIdle()
            composeRule.onNodeWithText("جميع التوصيلات المكتملة").performScrollTo().assertIsDisplayed()
            showHost.value = false
            composeRule.waitForIdle()
        } finally {
            vmStore.clear()
        }
    }

    @Test
    fun restartPersistence_restoresOnlineIdleMidDeliveryAndPostCompletionStates() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var now = utcMillis(2026, Calendar.DECEMBER, 16, 15, 0)
        val offer = LocalSimulationOffers.defaultSimulationSequence(
            createdAtMillis = now,
            expirationTimestampsMillis = listOf(now + 600_000L)
        ).single()

        data class HostConfig(
            val vm: RiderViewModel,
            val tab: TabScreen,
            val darkTheme: Boolean,
            val language: AppLanguage
        )

        val hostFlow = MutableStateFlow<HostConfig?>(null)
        var observedDir: LayoutDirection? = null

        composeRule.setContent {
            val host by hostFlow.collectAsState()
            val activeHost = host
            if (activeHost != null) {
                val state by activeHost.vm.uiState.collectAsState()
                AwidegTheme(darkTheme = activeHost.darkTheme, language = activeHost.language) {
                    observedDir = LocalLayoutDirection.current
                    when (activeHost.tab) {
                        TabScreen.HOME -> RiderHomeScreen(
                            uiState = state,
                            riderName = "Amina",
                            onNavigateToProfile = {},
                            onGoOnline = activeHost.vm::goOnline,
                            onGoOffline = activeHost.vm::goOffline,
                            onAcceptOffer = activeHost.vm::acceptOffer,
                            onDeclineOffer = activeHost.vm::declineOffer,
                            onExpireOffer = activeHost.vm::expireOffer,
                            onAdvanceDeliveryStage = activeHost.vm::advanceToNextStage,
                            onDismissError = activeHost.vm::clearActionError,
                            currentTimeProvider = { now }
                        )
                        TabScreen.DELIVERIES -> RiderDeliveriesScreen(
                            uiState = state,
                            onAdvanceDeliveryStage = activeHost.vm::advanceToNextStage,
                            onNavigateToHome = {},
                            onDismissError = activeHost.vm::clearActionError,
                            formatTimestamp = { "TS:$it" }
                        )
                        TabScreen.EARNINGS -> RiderEarningsScreen(
                            uiState = state,
                            onRefreshEarnings = { activeHost.vm.refreshEarnings(now) },
                            onDismissError = activeHost.vm::clearActionError,
                            formatTimestamp = { "TS:$it" }
                        )
                        TabScreen.VERIFICATION -> Unit
                    }
                }
            }
        }

        // 1. Go online and simulate restart BEFORE accepting an offer
        val (vm1, store1) = createWiredViewModel(app, offers = emptyList(), clock = { now })
        try {
            hostFlow.value = HostConfig(vm1, TabScreen.HOME, darkTheme = true, language = AppLanguage.FR)
            waitUntil { !vm1.uiState.value.isLoading }
            vm1.goOnline()
            waitUntil { vm1.uiState.value.availability == RiderAvailability.ONLINE_IDLE }
            hostFlow.value = null
            composeRule.waitForIdle()
        } finally {
            store1.clear()
        }

        // Recreate DB + ViewModel -> ONLINE_IDLE persists; accept offer and advance to ARRIVED_AT_PICKUP
        RiderDatabase.resetForTesting()
        val (vm2, store2) = createWiredViewModel(app, offers = listOf(offer), clock = { now }, deliveryIdGenerator = { "del_restart_1" })
        try {
            hostFlow.value = HostConfig(vm2, TabScreen.HOME, darkTheme = true, language = AppLanguage.FR)
            waitUntil {
                !vm2.uiState.value.isLoading &&
                    vm2.uiState.value.availability == RiderAvailability.ONLINE_IDLE &&
                    vm2.uiState.value.pendingOffer?.offerId == offer.offerId
            }

            vm2.acceptOffer(offer.offerId)
            waitUntil { vm2.uiState.value.activeDelivery?.deliveryId == "del_restart_1" }

            now += 30_000L
            vm2.advanceToNextStage()
            waitUntil { vm2.uiState.value.activeDelivery?.stage == DeliveryStage.ARRIVED_AT_PICKUP }
            hostFlow.value = null
            composeRule.waitForIdle()
        } finally {
            store2.clear()
        }

        // 2. Restart MID-DELIVERY -> active delivery & ON_DELIVERY restore without duplication, then complete via QR verification
        RiderDatabase.resetForTesting()
        val restartGateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = true)
        val (vm3, store3) = createWiredViewModel(
            app = app,
            offers = listOf(offer),
            clock = { now },
            connectivityObserver = TestConnectivityObserver(true),
            verificationGateway = restartGateway
        )
        try {
            hostFlow.value = HostConfig(vm3, TabScreen.DELIVERIES, darkTheme = false, language = AppLanguage.AR)
            waitUntil {
                !vm3.uiState.value.isLoading &&
                    vm3.uiState.value.activeDelivery?.stage == DeliveryStage.ARRIVED_AT_PICKUP
            }
            assertEquals(LayoutDirection.Rtl, observedDir)
            assertEquals(RiderAvailability.ON_DELIVERY, vm3.uiState.value.availability)
            assertNotNull(vm3.uiState.value.activeDelivery)

            now += 30_000L
            vm3.advanceToNextStage()
            waitUntil { vm3.uiState.value.activeDelivery?.stage == DeliveryStage.EN_ROUTE_TO_DROPOFF }
            now += 30_000L
            vm3.advanceToNextStage()
            waitUntil { vm3.uiState.value.activeDelivery?.stage == DeliveryStage.ARRIVED_AT_DROPOFF }
            now += 30_000L
            // Guardrail: manual advance at ARRIVED_AT_DROPOFF must fail with VERIFICATION_REQUIRED
            vm3.advanceToNextStage()
            waitUntil { vm3.uiState.value.actionError == RiderActionError.VERIFICATION_REQUIRED }
            assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, vm3.uiState.value.activeDelivery?.stage)

            // Server-verified QR completes the delivery
            val restartToken = "restart-valid-qr-proof-token-001"
            restartGateway.registerValidQrToken(offer.orderNumber, restartToken)
            val restartQr = "awideg://delivery-verify?v=1&order=${offer.orderNumber}&delivery=del_restart_1&token=$restartToken"
            vm3.submitQrVerification(restartQr)
            waitUntil {
                vm3.uiState.value.activeDelivery == null &&
                    vm3.uiState.value.availability == RiderAvailability.ONLINE_IDLE &&
                    vm3.uiState.value.deliveryHistory.size == 1
            }
            hostFlow.value = null
            composeRule.waitForIdle()
        } finally {
            store3.clear()
        }

        // 3. Restart AFTER completion -> completed delivery, earnings summary, and ONLINE_IDLE persist
        RiderDatabase.resetForTesting()
        val (vm4, store4) = createWiredViewModel(app, offers = emptyList(), clock = { now })
        try {
            hostFlow.value = HostConfig(vm4, TabScreen.EARNINGS, darkTheme = false, language = AppLanguage.FR)
            waitUntil {
                !vm4.uiState.value.isLoading &&
                    vm4.uiState.value.deliveryHistory.size == 1
            }
            assertNull(vm4.uiState.value.activeDelivery)
            assertEquals(RiderAvailability.ONLINE_IDLE, vm4.uiState.value.availability)
            assertEquals(1, vm4.uiState.value.earningsSummary.today.deliveryCount)
            assertEquals(2000L, vm4.uiState.value.earningsSummary.today.totalEarningsCentimes)
            assertEquals(13500L, vm4.uiState.value.earningsSummary.today.expectedCodCentimes)
            assertEquals(0L, vm4.uiState.value.earningsSummary.today.reportedCodCashCollectedCentimes)
            assertEquals(1, vm4.uiState.value.earningsSummary.today.codUnreportedCount)
            composeRule.onNodeWithTag("earnings_total_value").assertTextContains("20.00 MAD")
            hostFlow.value = null
            composeRule.waitForIdle()
        } finally {
            store4.clear()
        }
    }

    private class TestConnectivityObserver(initialOnline: Boolean) : ConnectivityObserver {
        private val _isOnline = MutableStateFlow(initialOnline)
        override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
        fun setOnline(online: Boolean) {
            _isOnline.value = online
        }
        override fun refresh(): Boolean = _isOnline.value
        override fun release() {}
    }

    private class TestLocationProvider : RiderLocationProvider {
        private val _permissionStatus = MutableStateFlow(LocationPermissionStatus(false, false))
        override val permissionStatus: StateFlow<LocationPermissionStatus> = _permissionStatus.asStateFlow()
        private val _locationState = MutableStateFlow<RiderLocationState>(RiderLocationState.PermissionMissing)
        override val locationState: StateFlow<RiderLocationState> = _locationState.asStateFlow()
        override fun checkPermissionStatus(): LocationPermissionStatus = _permissionStatus.value
        override fun refreshLocation(): RiderLocationState = _locationState.value
    }
}
