package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.demo.DemoModeController
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryEntity
import com.example.data.mock.LocalOfferDataSource
import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.EarningsSummary
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.data.network.ConnectivityObserver
import com.example.data.repository.AwidegRepository
import com.example.data.repository.RiderServiceProvider
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderLocationProvider
import com.example.domain.location.RiderLocationState
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DeliveryVerificationActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.ReportCodCashResult
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.repository.RiderEarningsRepository
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.UnwiredBackendVerificationGateway
import com.example.domain.verification.VerificationGatewayOutcome
import com.example.ui.viewmodel.AwidegViewModel
import com.example.ui.viewmodel.RiderViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * OD-10 release-isolation verification tests proving that production configuration
 * (`allowDemoMode = false`) cannot activate Demo Mode, expose mock credentials,
 * emit simulation offers, seed demo fixtures, or fake successful verification.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Od10DemoIsolationTest {

    private lateinit var app: Application
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
        RiderDatabase.resetForTesting()
        RiderServiceProvider.resetConnectivityObserverForTesting()
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
        File(app.filesDir, "datastore").deleteRecursively()
    }

    @After
    fun tearDown() {
        RiderServiceProvider.resetConnectivityObserverForTesting()
        RiderDatabase.resetForTesting()
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
        File(app.filesDir, "datastore").deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun `production PreferencesManager always reports false and clears persisted demo flag`() =
        runBlocking {
            val debugPrefs = PreferencesManager(app, allowDemoMode = true)
            debugPrefs.setDemoModeEnabled(true)
            assertTrue(debugPrefs.isDemoModeEnabled())

            val prodPrefs = PreferencesManager(app, allowDemoMode = false)
            assertFalse(prodPrefs.isDemoModeEnabled())
            assertFalse(prodPrefs.preferencesFlow.first().demoModeEnabled)

            prodPrefs.setDemoModeEnabled(true)
            assertFalse(prodPrefs.isDemoModeEnabled())
            // Even reading back with allowDemoMode = true proves prod write cleared the key to false.
            assertFalse(debugPrefs.isDemoModeEnabled())
        }

    @Test
    fun `production DemoModeController blocks simulation offers and mock verification gateway`() =
        runBlocking {
            assertTrue(
                DemoModeController.createOffersForOnlineIdle(
                    nowMillis = 1_000_000L,
                    demoEnabled = true,
                    allowDemoMode = false
                ).isEmpty()
            )

            val gateway = DemoModeController.createSwitchableGateway(
                isOnlineProvider = { true },
                isDemoEnabledProvider = { true },
                allowDemoMode = false
            )
            assertTrue(gateway is UnwiredBackendVerificationGateway)

            val creds = DemoModeController.credentialsForDelivery("del_prod_1", "SIM-101")
            val qrOutcome = gateway.verifyQr(
                QrVerificationRequest(
                    deliveryId = "del_prod_1",
                    orderNumber = "SIM-101",
                    parsedToken = creds.qrToken,
                    idempotencyKey = "idem_qr_prod_1",
                    requestedAtMillis = 1_000_000L
                )
            )
            val otpOutcome = gateway.verifyOtp(
                OtpVerificationRequest(
                    deliveryId = "del_prod_1",
                    orderNumber = "SIM-101",
                    otpCode = creds.otpCode,
                    idempotencyKey = "idem_otp_prod_1",
                    requestedAtMillis = 1_000_000L
                )
            )
            assertFalse(qrOutcome is VerificationGatewayOutcome.Verified)
            assertFalse(otpOutcome is VerificationGatewayOutcome.Verified)
        }

    @Test
    fun `production RiderServiceProvider ignores enableDemoModeSwitch even when passed true`() =
        runBlocking {
            val db = RiderDatabase.getInstance(app)
            seedDropoffDelivery(db, deliveryId = "del_prod_srv", orderNumber = "SIM-101")
            val prodDispatchOverride = stubDispatchRepo()

            val resolvedDispatch = RiderServiceProvider.createDispatchRepository(
                context = app,
                offerDataSource = LocalOfferDataSource(),
                enableDemoModeSwitch = true,
                productionRepositoryOverride = prodDispatchOverride,
                allowDemoMode = false
            )
            assertSame(prodDispatchOverride, resolvedDispatch)

            val prefs = PreferencesManager(app, allowDemoMode = true)
            prefs.setDemoModeEnabled(true)

            val verificationRepo = RiderServiceProvider.createVerificationRepository(
                context = app,
                isOnlineProvider = { true },
                enableDemoModeSwitch = true,
                allowDemoMode = false
            )
            val creds = DemoModeController.credentialsForDelivery("del_prod_srv", "SIM-101")
            val result = verificationRepo.submitQrVerification("del_prod_srv", creds.qrPayloadUri)
            assertFalse(result is DeliveryVerificationActionResult.Verified)
            assertEquals(
                DeliveryStage.ARRIVED_AT_DROPOFF,
                db.riderDeliveryDao().getDeliveryById("del_prod_srv")?.stage
            )
        }

    @Test
    fun `production RiderViewModel suppresses demo credentials even when flow emits true`() =
        runTest(testDispatcher) {
            val active = sampleActiveDelivery("del_vm_prod", "SIM-202")
            val vm = RiderViewModel(
                dispatchRepository = stubDispatchRepo(activeDelivery = active),
                earningsRepository = stubEarningsRepo(),
                connectivityObserver = stubConnectivity(),
                locationProvider = stubLocationProvider(),
                demoModeEnabledFlow = flowOf(true),
                allowDemoMode = false
            )
            advanceUntilIdle()

            val state = vm.uiState.first { !it.isLoading }
            assertFalse(state.demoModeEnabled)
            assertNull(state.demoActiveCredentials)
        }

    @Test
    fun `production AwidegViewModel refuses to enable Demo Mode or seed demo notifications`() =
        runTest(testDispatcher) {
            val vm = AwidegViewModel(
                application = app,
                connectivityObserver = stubConnectivity(),
                allowDemoMode = false
            )
            advanceUntilIdle()

            vm.setDemoModeEnabled(true)
            advanceUntilIdle()

            val repo = AwidegRepository(app)
            assertFalse(PreferencesManager(app, allowDemoMode = true).isDemoModeEnabled())
            assertTrue(repo.storedNotifications.first().isEmpty())
        }

    private suspend fun seedDropoffDelivery(
        db: RiderDatabase,
        deliveryId: String,
        orderNumber: String
    ) {
        val sample = sampleActiveDelivery(deliveryId, orderNumber)
        db.riderDeliveryDao().insertDelivery(
            RiderDeliveryEntity(
                deliveryId = sample.deliveryId,
                orderNumber = sample.orderNumber,
                stage = sample.stage,
                paymentType = sample.paymentType,
                expectedCodCentimes = sample.expectedCodCentimes,
                reportedCashCollectedCentimes = null,
                codCollectionStatus = CodCollectionStatus.UNKNOWN_UNREPORTED,
                baseDeliveryFeeCentimes = sample.baseDeliveryFeeCentimes,
                tipCentimes = sample.tipCentimes,
                distanceKm = 2.0,
                itemCount = sample.itemCount,
                itemSummary = sample.itemSummary,
                deliveryNotes = sample.deliveryNotes,
                acceptedAtMillis = sample.acceptedAtMillis,
                arrivedAtPickupAtMillis = sample.arrivedAtPickupAtMillis,
                pickedUpAtMillis = sample.pickedUpAtMillis,
                arrivedAtDropoffAtMillis = sample.arrivedAtDropoffAtMillis,
                completedAtMillis = null,
                cancelledAtMillis = null,
                pickupLocation = sample.pickupLocation,
                dropoffLocation = sample.dropoffLocation
            )
        )
    }

    private fun sampleActiveDelivery(deliveryId: String, orderNumber: String) = ActiveDelivery(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        stage = DeliveryStage.ARRIVED_AT_DROPOFF,
        pickupLocation = LocationPoint(
            label = "Restaurant",
            address = "1 Rue Test",
            latitude = 33.5731,
            longitude = -7.5898,
            contactName = "Merchant",
            contactPhone = null
        ),
        dropoffLocation = LocationPoint(
            label = "Customer",
            address = "2 Rue Test",
            latitude = 33.5831,
            longitude = -7.5998,
            contactName = "Client",
            contactPhone = null
        ),
        paymentType = DeliveryPaymentType.PREPAID,
        expectedCodCentimes = 0L,
        baseDeliveryFeeCentimes = 1500L,
        tipCentimes = 0L,
        itemCount = 1,
        itemSummary = "Meal",
        deliveryNotes = null,
        acceptedAtMillis = 1_000L,
        arrivedAtPickupAtMillis = 2_000L,
        pickedUpAtMillis = 3_000L,
        arrivedAtDropoffAtMillis = 4_000L
    )

    private fun stubDispatchRepo(activeDelivery: ActiveDelivery? = null) =
        object : RiderDispatchRepository {
            override fun observeAvailability(): Flow<RiderAvailability> =
                flowOf(RiderAvailability.ONLINE_IDLE)
            override fun observePendingOffer(): Flow<DeliveryOffer?> = flowOf(null)
            override fun observeActiveDelivery(): Flow<ActiveDelivery?> = flowOf(activeDelivery)
            override fun observeDeliveryHistory(): Flow<List<CompletedDelivery>> = flowOf(emptyList())
            override suspend fun setOnline(online: Boolean): AvailabilityChangeResult =
                AvailabilityChangeResult.Updated(RiderAvailability.OFFLINE)
            override suspend fun acceptOffer(offerId: String): DispatchActionResult =
                DispatchActionResult.OfferNotFound
            override suspend fun declineOffer(offerId: String) = Unit
            override suspend fun expireOffer(offerId: String) = Unit
            override suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult =
                DeliveryStageActionResult.NoActiveDelivery
            override suspend fun reportCodCashCollected(
                deliveryId: String,
                amountCentimes: Long
            ): ReportCodCashResult = ReportCodCashResult.DeliveryNotActive
        }

    private fun stubEarningsRepo() = object : RiderEarningsRepository {
        override fun observeCompletedDeliveries(): Flow<List<CompletedDelivery>> = flowOf(emptyList())
        override fun observeEarningsSummary(): Flow<EarningsSummary> = flowOf(EarningsSummary())
        override suspend fun getEarningsSummary(referenceTimeMillis: Long): EarningsSummary =
            EarningsSummary()
    }

    private fun stubConnectivity() = object : ConnectivityObserver {
        private val online = MutableStateFlow(true)
        override val isOnline: StateFlow<Boolean> = online
        override fun refresh(): Boolean = true
        override fun release() = Unit
    }

    private fun stubLocationProvider() = object : RiderLocationProvider {
        override val permissionStatus: StateFlow<LocationPermissionStatus> =
            MutableStateFlow(LocationPermissionStatus(hasFineLocation = false, hasCoarseLocation = false))
        override val locationState: StateFlow<RiderLocationState> =
            MutableStateFlow(RiderLocationState.Unavailable)
        override fun checkPermissionStatus(): LocationPermissionStatus = permissionStatus.value
        override fun refreshLocation(): RiderLocationState = locationState.value
    }
}
