package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.demo.DemoModeController
import com.example.data.local.ExceptionalDeliveryOutboxEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryEntity
import com.example.data.mock.LocalOfferDataSource
import com.example.data.mock.SharedNotificationFixtures
import com.example.data.model.ActiveDelivery
import com.example.data.model.AppNotification
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.NotificationType
import com.example.data.model.RiderAvailability
import com.example.data.repository.AwidegRepository
import com.example.data.repository.RiderServiceProvider
import com.example.data.sync.ExceptionalOutboxSyncWorker
import com.example.domain.DeliveryLifecycleEngine
import com.example.domain.TransitionRejectionReason
import com.example.domain.TransitionResult
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.ReportCodCashResult
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.VerificationGatewayOutcome
import java.io.File
import java.io.IOException
import kotlin.reflect.KVisibility
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Local01HardeningTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        RiderDatabase.resetForTesting()
        RiderServiceProvider.resetConnectivityObserverForTesting()
        ExceptionalOutboxSyncWorker.setTestGatewayFactory(null)
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
        File(app.filesDir, "datastore").deleteRecursively()
        val config = Configuration.Builder()
            .setMinimumLoggingLevel(Log.DEBUG)
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(app, config)
    }

    @After
    fun tearDown() {
        ExceptionalOutboxSyncWorker.setTestGatewayFactory(null)
        RiderServiceProvider.resetConnectivityObserverForTesting()
        RiderDatabase.resetForTesting()
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
        File(app.filesDir, "datastore").deleteRecursively()
    }

    @Test
    fun `TASK-A worker rethrows CancellationException and keeps pending outbox intact`() = runBlocking {
        val db = RiderDatabase.getInstance(app)
        seedActiveDropoffAndOutbox(db, deliveryId = "del_cancel_1", orderNumber = "AW-101")
        setNetworkOnline(true)

        ExceptionalOutboxSyncWorker.setTestGatewayFactory {
            object : DeliveryVerificationGateway {
                override suspend fun verifyQr(request: QrVerificationRequest) =
                    VerificationGatewayOutcome.NetworkError(isOffline = false)

                override suspend fun verifyOtp(request: OtpVerificationRequest) =
                    VerificationGatewayOutcome.NetworkError(isOffline = false)

                override suspend fun checkVerificationStatus(request: PendingVerificationCheckRequest) =
                    VerificationGatewayOutcome.PendingOnServer()

                override suspend fun reportExceptionalDelivery(
                    request: ExceptionalDeliveryRequest
                ): VerificationGatewayOutcome {
                    throw CancellationException("simulated coroutine cancellation")
                }
            }
        }

        val worker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
        try {
            worker.doWork()
            fail("Expected CancellationException to propagate instead of being swallowed")
        } catch (_: CancellationException) {
            // Expected structured concurrency behavior.
        }

        val persistedOutbox = db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_cancel_1")
        assertNotNull(persistedOutbox)
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, persistedOutbox!!.syncStatus)
        assertEquals(
            DeliveryStage.ARRIVED_AT_DROPOFF,
            db.riderDeliveryDao().getDeliveryById("del_cancel_1")?.stage
        )
    }

    @Test
    fun `TASK-A worker retries on IOException failure and succeeds once backend confirms without completing delivery`() =
        runBlocking {
            val db = RiderDatabase.getInstance(app)
            seedActiveDropoffAndOutbox(db, deliveryId = "del_io_1", orderNumber = "AW-102")
            setNetworkOnline(true)

            var callCount = 0
            ExceptionalOutboxSyncWorker.setTestGatewayFactory {
                object : DeliveryVerificationGateway {
                    override suspend fun verifyQr(request: QrVerificationRequest) =
                        VerificationGatewayOutcome.NetworkError(isOffline = false)

                    override suspend fun verifyOtp(request: OtpVerificationRequest) =
                        VerificationGatewayOutcome.NetworkError(isOffline = false)

                    override suspend fun checkVerificationStatus(request: PendingVerificationCheckRequest) =
                        VerificationGatewayOutcome.PendingOnServer()

                    override suspend fun reportExceptionalDelivery(
                        request: ExceptionalDeliveryRequest
                    ): VerificationGatewayOutcome {
                        callCount += 1
                        if (callCount == 1) {
                            throw IOException("transient connection drop")
                        }
                        return VerificationGatewayOutcome.ExceptionalEscalationRecorded(
                            supportCaseId = "case_srv_io_1",
                            recordedAtMillis = 99_000L
                        )
                    }
                }
            }

            val firstWorker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
            assertEquals(ListenableWorker.Result.retry(), firstWorker.doWork())
            assertEquals(
                ExceptionalOutboxSyncStatus.PENDING_SYNC,
                db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_io_1")?.syncStatus
            )
            assertEquals(
                DeliveryStage.ARRIVED_AT_DROPOFF,
                db.riderDeliveryDao().getDeliveryById("del_io_1")?.stage
            )

            val secondWorker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
            assertEquals(ListenableWorker.Result.success(), secondWorker.doWork())
            assertEquals(2, callCount)
            assertEquals(
                ExceptionalOutboxSyncStatus.SYNCED,
                db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_io_1")?.syncStatus
            )
            assertEquals(
                DeliveryStage.ARRIVED_AT_DROPOFF,
                db.riderDeliveryDao().getDeliveryById("del_io_1")?.stage
            )

            // Re-running after SYNCED must not duplicate backend calls.
            val thirdWorker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
            assertEquals(ListenableWorker.Result.success(), thirdWorker.doWork())
            assertEquals(2, callCount)
        }

    @Test
    fun `TASK-B applyServerCancellation is internal and local transitions cannot cancel`() {
        val method = DeliveryLifecycleEngine::class.members
            .firstOrNull { it.name == "applyServerCancellation" }
        assertNotNull(method)
        assertEquals(KVisibility.INTERNAL, method!!.visibility)

        val base = sampleActiveDelivery(stage = DeliveryStage.EN_ROUTE_TO_PICKUP)
        for (stage in DeliveryStage.entries.filterNot { it.isTerminal }) {
            val active = base.copy(stage = stage)
            val attempt = DeliveryLifecycleEngine.transition(active, DeliveryStage.CANCELLED, 5_000L)
            assertTrue(attempt is TransitionResult.InvalidTransition)
            assertEquals(
                TransitionRejectionReason.INVALID_STAGE_PROGRESSION,
                (attempt as TransitionResult.InvalidTransition).reason
            )

            val advanced = DeliveryLifecycleEngine.advance(active, 5_000L)
            if (advanced is TransitionResult.Success) {
                assertFalse(advanced.delivery.stage == DeliveryStage.CANCELLED)
            }
        }
    }

    @Test
    fun `TASK-C production startup never seeds demo notifications and disabling demo clears demo fixtures only`() =
        runBlocking {
            val prefs = PreferencesManager(app)
            val repo = AwidegRepository(app)

            // Production initialization with seedFixtures = false must never insert fabricated assignments.
            repo.seedInitialDataIfNeeded(seedFixtures = false)
            assertTrue(repo.notifications.first().isEmpty())

            // Turning Demo Mode ON seeds demo fixtures flagged as demo-seeded.
            prefs.setDemoModeEnabled(true)
            repo.seedInitialDataIfNeeded(seedFixtures = true, markAsDemoSeeded = true)
            assertEquals(
                SharedNotificationFixtures.initialNotifications.size,
                repo.notifications.first().size
            )

            // Add a non-fixture notification that must survive Demo Mode turn-off.
            val realNotification = AppNotification(
                id = "real_notif_99",
                title = "System update",
                body = "Real account notification",
                type = NotificationType.SYSTEM,
                createdAtMillis = 500_000L
            )
            repo.pushNotification(realNotification)

            // Even before clearDemoFixturesIfSeeded() runs, flipping demoModeEnabled OFF hides demo fixtures.
            prefs.setDemoModeEnabled(false)
            val filtered = repo.notifications.first()
            assertEquals(listOf("real_notif_99"), filtered.map { it.id })

            // Explicit cleanup removes demo fixtures permanently without touching real notifications.
            repo.clearDemoFixturesIfSeeded()
            val afterClear = repo.storedNotifications.first()
            assertEquals(listOf("real_notif_99"), afterClear.map { it.id })
        }

    @Test
    fun `TASK-C default verification wiring without demo switch rejects demo credentials`() = runBlocking {
        val db = RiderDatabase.getInstance(app)
        seedActiveDropoffOnly(db, deliveryId = "del_prod_verify", orderNumber = "SIM-101")
        val repo = RiderServiceProvider.createVerificationRepository(
            context = app,
            isOnlineProvider = { true },
            enableDemoModeSwitch = false
        )
        val creds = DemoModeController.credentialsForDelivery("del_prod_verify", "SIM-101")

        val qrResult = repo.submitQrVerification("del_prod_verify", creds.qrPayloadUri)
        assertFalse(qrResult is com.example.domain.repository.DeliveryVerificationActionResult.Verified)
        assertEquals(
            DeliveryStage.ARRIVED_AT_DROPOFF,
            db.riderDeliveryDao().getDeliveryById("del_prod_verify")?.stage
        )
    }

    @Test
    fun `TASK-C demo dispatch repository isolates stage advances and COD reports from production override`() =
        runBlocking {
            val db = RiderDatabase.getInstance(app)
            val prefs = PreferencesManager(app)
            val demoModeFlow = MutableStateFlow(true)
            var prodAdvanceCalls = 0
            var prodCodCalls = 0

            val fakeProdRepo = object : RiderDispatchRepository {
                override fun observeAvailability(): Flow<RiderAvailability> =
                    prefs.riderAvailabilityFlow

                override fun observePendingOffer(): Flow<DeliveryOffer?> = flowOf(null)
                override fun observeActiveDelivery(): Flow<ActiveDelivery?> = flowOf(null)
                override fun observeDeliveryHistory(): Flow<List<CompletedDelivery>> =
                    flowOf(emptyList())

                override suspend fun setOnline(online: Boolean): AvailabilityChangeResult {
                    val value = if (online) RiderAvailability.ONLINE_IDLE else RiderAvailability.OFFLINE
                    prefs.setRiderAvailability(value)
                    return AvailabilityChangeResult.Updated(value)
                }

                override suspend fun acceptOffer(offerId: String): DispatchActionResult =
                    DispatchActionResult.OfferNotFound

                override suspend fun declineOffer(offerId: String) = Unit
                override suspend fun expireOffer(offerId: String) = Unit

                override suspend fun advanceDeliveryStage(
                    targetStage: DeliveryStage
                ): DeliveryStageActionResult {
                    prodAdvanceCalls += 1
                    return DeliveryStageActionResult.NoActiveDelivery
                }

                override suspend fun reportCodCashCollected(
                    deliveryId: String,
                    amountCentimes: Long
                ): ReportCodCashResult {
                    prodCodCalls += 1
                    return ReportCodCashResult.DeliveryNotActive
                }
            }

            val repo = DemoModeController.createDemoAwareDispatchRepository(
                database = db,
                deliveryDao = db.riderDeliveryDao(),
                verificationDao = db.deliveryVerificationDao(),
                outboxDao = db.exceptionalDeliveryOutboxDao(),
                preferencesManager = prefs,
                demoModeFlow = demoModeFlow,
                baseOfferDataSource = LocalOfferDataSource(emptyList()),
                clock = { 10_000L },
                productionRepositoryOverride = fakeProdRepo
            )

            prefs.setRiderAvailability(RiderAvailability.ONLINE_IDLE)
            val offer = repo.observePendingOffer().first()
            assertNotNull(offer)
            val accepted = repo.acceptOffer(offer!!.offerId)
            assertTrue(accepted is DispatchActionResult.Accepted)
            val acceptedDelivery = (accepted as DispatchActionResult.Accepted).delivery

            // Advance & report COD while Demo Mode is ON: production override must NOT be invoked.
            assertTrue(repo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP) is DeliveryStageActionResult.Updated)
            assertTrue(repo.advanceDeliveryStage(DeliveryStage.EN_ROUTE_TO_DROPOFF) is DeliveryStageActionResult.Updated)
            assertTrue(repo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_DROPOFF) is DeliveryStageActionResult.Updated)
            assertTrue(
                repo.reportCodCashCollected(acceptedDelivery.deliveryId, offer.expectedCodCentimes)
                    is ReportCodCashResult.Success
            )
            assertEquals(0, prodAdvanceCalls)
            assertEquals(0, prodCodCalls)

            // Flip Demo Mode OFF: calls must now delegate to production override.
            demoModeFlow.value = false
            repo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_DROPOFF)
            repo.reportCodCashCollected(acceptedDelivery.deliveryId, 100L)
            assertEquals(1, prodAdvanceCalls)
            assertEquals(1, prodCodCalls)
        }

    private fun setNetworkOnline(online: Boolean) {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val network: Network = cm.activeNetwork ?: ShadowNetwork.newInstance(88)
        val caps: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
        if (online) {
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        shadowCm.setNetworkCapabilities(network, caps)
    }

    private suspend fun seedActiveDropoffAndOutbox(
        db: RiderDatabase,
        deliveryId: String,
        orderNumber: String
    ) {
        seedActiveDropoffOnly(db, deliveryId, orderNumber)
        db.exceptionalDeliveryOutboxDao().upsert(
            ExceptionalDeliveryOutboxEntity(
                deliveryId = deliveryId,
                orderNumber = orderNumber,
                idempotencyKey = "idem_$deliveryId",
                reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
                sanitizedNote = "No signal",
                syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
                attemptCount = 1,
                supportCaseId = null,
                lastFailureReason = null,
                createdAtMillis = 5_000L,
                lastAttemptAtMillis = 5_000L,
                syncedAtMillis = null
            )
        )
    }

    private suspend fun seedActiveDropoffOnly(
        db: RiderDatabase,
        deliveryId: String,
        orderNumber: String
    ) {
        db.riderDeliveryDao().insertDelivery(
            RiderDeliveryEntity(
                deliveryId = deliveryId,
                orderNumber = orderNumber,
                stage = DeliveryStage.ARRIVED_AT_DROPOFF,
                pickupLocation = samplePoint("Pickup"),
                dropoffLocation = samplePoint("Dropoff"),
                paymentType = DeliveryPaymentType.PREPAID,
                expectedCodCentimes = 0L,
                reportedCashCollectedCentimes = 0L,
                codCollectionStatus = CodCollectionStatus.NOT_APPLICABLE,
                baseDeliveryFeeCentimes = 1500L,
                tipCentimes = 200L,
                itemCount = 1,
                itemSummary = "1x Test Item",
                distanceKm = 1.5,
                acceptedAtMillis = 1_000L,
                arrivedAtPickupAtMillis = 2_000L,
                pickedUpAtMillis = 3_000L,
                arrivedAtDropoffAtMillis = 4_000L,
                completedAtMillis = null,
                cancelledAtMillis = null
            )
        )
    }

    private fun sampleActiveDelivery(stage: DeliveryStage) = ActiveDelivery(
        deliveryId = "del_sample_1",
        orderNumber = "AW-001",
        stage = stage,
        pickupLocation = samplePoint("Pickup"),
        dropoffLocation = samplePoint("Dropoff"),
        paymentType = DeliveryPaymentType.PREPAID,
        expectedCodCentimes = 0L,
        baseDeliveryFeeCentimes = 1500L,
        tipCentimes = 0L,
        itemCount = 1,
        itemSummary = "1x Test",
        deliveryNotes = null,
        acceptedAtMillis = 1_000L
    )

    private fun samplePoint(label: String) = LocationPoint(
        label = label,
        address = "Casablanca",
        latitude = 33.59,
        longitude = -7.63,
        contactName = label,
        contactPhone = null
    )
}
