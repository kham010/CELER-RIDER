package com.example

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.local.ExceptionalDeliveryOutboxEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryEntity
import com.example.data.mock.LocalOfferDataSource
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.data.network.AndroidConnectivityObserver
import com.example.data.network.NetworkErrorReason
import com.example.data.network.NetworkFetchResult
import com.example.data.network.SafeHttpBitmapFetcher
import com.example.data.repository.LocalRiderDispatchRepository
import com.example.data.repository.RiderServiceProvider
import com.example.data.sync.ExceptionalOutboxSyncWorker
import com.example.data.sync.WorkManagerExceptionalOutboxSyncScheduler
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.VerificationGatewayOutcome
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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
class RiskRemediationSecurityAndSyncTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        RiderDatabase.resetForTesting()
        RiderServiceProvider.resetConnectivityObserverForTesting()
        ExceptionalOutboxSyncWorker.setTestGatewayFactory(null)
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
    }

    @Test
    fun `RISK-04 manifest disables backup and cleartext traffic and fetcher enforces https`() {
        val appInfo = app.packageManager.getApplicationInfo(app.packageName, 0)
        assertEquals(0, appInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
        assertEquals(0, appInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)

        val httpResult = SafeHttpBitmapFetcher.fetchBitmap("http://example.com/tile.png", isOnline = true)
        assertTrue(httpResult is NetworkFetchResult.Failure)
        val httpFailure = httpResult as NetworkFetchResult.Failure
        assertEquals(NetworkErrorReason.IO_ERROR, httpFailure.reason)
        assertFalse(httpFailure.retryable)
        assertEquals("HTTPS URL required", httpFailure.message)

        val malformedResult = SafeHttpBitmapFetcher.fetchBitmap("https://[invalid-host", isOnline = true)
        assertTrue(malformedResult is NetworkFetchResult.Failure)
        assertEquals(NetworkErrorReason.IO_ERROR, (malformedResult as NetworkFetchResult.Failure).reason)
    }

    @Test
    fun `RISK-05 shared connectivity observer deduplicates instance, ignores release, and requires validated capability`() {
        val first = RiderServiceProvider.getConnectivityObserver(app)
        val second = RiderServiceProvider.getConnectivityObserver(app)
        assertSame(first, second)

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val network: Network = cm.activeNetwork ?: ShadowNetwork.newInstance(99)

        // INTERNET without VALIDATED must NOT report online.
        val unvalidatedCaps: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(unvalidatedCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowCm.setNetworkCapabilities(network, unvalidatedCaps)

        val standalone = AndroidConnectivityObserver(app)
        try {
            assertFalse(standalone.hasInternetAccess(unvalidatedCaps))
            assertFalse(first.refresh())

            // Releasing shared handle must remain a no-op for active consumers.
            first.release()

            val validatedCaps: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
            shadowOf(validatedCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(validatedCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowCm.setNetworkCapabilities(network, validatedCaps)

            assertTrue(standalone.hasInternetAccess(validatedCaps))
            assertTrue(second.refresh())

            // Captive portal must report offline even if validated + internet are present.
            val portalCaps: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
            shadowOf(portalCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(portalCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowOf(portalCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
            assertFalse(standalone.hasInternetAccess(portalCaps))
        } finally {
            standalone.release()
        }
    }

    @Test
    fun `RISK-06 scheduler enqueues unique connected work and suppresses duplicates`() {
        val scheduler = WorkManagerExceptionalOutboxSyncScheduler(app)
        scheduler.schedulePendingSync()
        scheduler.schedulePendingSync()

        val workInfos = WorkManager.getInstance(app)
            .getWorkInfosForUniqueWork(WorkManagerExceptionalOutboxSyncScheduler.UNIQUE_WORK_NAME)
            .get()
        assertEquals(1, workInfos.size)
        val info = workInfos.single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertTrue(info.tags.contains(WorkManagerExceptionalOutboxSyncScheduler.WORK_TAG))
    }

    @Test
    fun `RISK-06 worker retries offline and unwired backend, succeeds only when synced without completing delivery`() = runBlocking {
        val db = RiderDatabase.getInstance(app)
        seedPendingDeliveryAndOutbox(db, deliveryId = "del_wm_1", orderNumber = "AW-960")

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = shadowOf(cm)
        val network: Network = cm.activeNetwork ?: ShadowNetwork.newInstance(77)

        // 1) Offline -> Result.retry(), row remains PENDING_SYNC, delivery remains ARRIVED_AT_DROPOFF.
        val offlineCaps: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
        shadowCm.setNetworkCapabilities(network, offlineCaps)
        val offlineWorker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
        assertEquals(ListenableWorker.Result.retry(), offlineWorker.doWork())
        assertEquals(
            ExceptionalOutboxSyncStatus.PENDING_SYNC,
            db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_wm_1")?.syncStatus
        )
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_wm_1")?.stage)

        // 2) Online with default UnwiredBackendVerificationGateway -> Result.retry(), never fabricates SYNCED.
        val onlineCaps: NetworkCapabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(onlineCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(onlineCaps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowCm.setNetworkCapabilities(network, onlineCaps)

        val unwiredWorker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
        assertEquals(ListenableWorker.Result.retry(), unwiredWorker.doWork())
        val afterUnwired = db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_wm_1")
        assertNotNull(afterUnwired)
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, afterUnwired!!.syncStatus)
        assertEquals(null, afterUnwired.supportCaseId)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_wm_1")?.stage)

        // 3) Online with Backend confirming ExceptionalEscalationRecorded -> Result.success(), delivery stays active.
        val observedKeys = mutableListOf<String>()
        ExceptionalOutboxSyncWorker.setTestGatewayFactory {
            object : DeliveryVerificationGateway {
                override suspend fun verifyQr(request: QrVerificationRequest) =
                    VerificationGatewayOutcome.NetworkError(isOffline = false)

                override suspend fun verifyOtp(request: OtpVerificationRequest) =
                    VerificationGatewayOutcome.NetworkError(isOffline = false)

                override suspend fun checkVerificationStatus(request: PendingVerificationCheckRequest) =
                    VerificationGatewayOutcome.PendingOnServer()

                override suspend fun reportExceptionalDelivery(request: ExceptionalDeliveryRequest): VerificationGatewayOutcome {
                    observedKeys += request.idempotencyKey
                    return VerificationGatewayOutcome.ExceptionalEscalationRecorded(
                        supportCaseId = "case_srv_wm_1",
                        recordedAtMillis = 55_000L
                    )
                }
            }
        }
        val syncedWorker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
        assertEquals(ListenableWorker.Result.success(), syncedWorker.doWork())
        assertEquals(listOf("idem_wm_exc_1"), observedKeys)
        val afterSync = db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_wm_1")
        assertEquals(ExceptionalOutboxSyncStatus.SYNCED, afterSync?.syncStatus)
        assertEquals("case_srv_wm_1", afterSync?.supportCaseId)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_wm_1")?.stage)

        // 4) Subsequent run with no pending entries is a safe no-op Result.success().
        val noopWorker = TestListenableWorkerBuilder<ExceptionalOutboxSyncWorker>(app).build()
        assertEquals(ListenableWorker.Result.success(), noopWorker.doWork())
        assertEquals(1, observedKeys.size)
    }

    @Test(expected = IllegalStateException::class)
    fun `RISK-02 dispatch repository rejects blank generated deliveryId`() = runBlocking<Unit> {
        val db = RiderDatabase.getInstance(app)
        val prefs = PreferencesManager(app)
        prefs.setRiderAvailability(RiderAvailability.ONLINE_IDLE)
        val offer = DeliveryOffer(
            offerId = "off_r02_1",
            orderNumber = "AW-902",
            pickupLocation = LocationPoint(
                label = "Riad Kitchen",
                address = "Maarif, Casablanca",
                latitude = 33.5899,
                longitude = -7.6324,
                contactName = "Riad Kitchen",
                contactPhone = "+212522000111"
            ),
            dropoffLocation = LocationPoint(
                label = "Amina El",
                address = "Anfa, Casablanca",
                latitude = 33.5912,
                longitude = -7.6512,
                contactName = "Amina El",
                contactPhone = "+212661000222"
            ),
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            baseDeliveryFeeCentimes = 1800L,
            estimatedTipCentimes = 200L,
            distanceKm = 2.4,
            pickupEtaMinutes = 5,
            estimatedTripMinutes = 15,
            itemCount = 2,
            itemSummary = "2x Couscous",
            createdAtMillis = 1_000L,
            expiresAtMillis = 60_000L
        )
        val offerSource = LocalOfferDataSource(
            offers = listOf(offer),
            clock = { 10_000L }
        )
        val repo = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = prefs,
            offerDataSource = offerSource,
            clock = { 10_000L },
            deliveryIdGenerator = { "   " }
        )
        repo.acceptOffer(offer.offerId)
    }

    private suspend fun seedPendingDeliveryAndOutbox(
        db: RiderDatabase,
        deliveryId: String,
        orderNumber: String
    ) {
        db.riderDeliveryDao().insertDelivery(
            RiderDeliveryEntity(
                deliveryId = deliveryId,
                orderNumber = orderNumber,
                stage = DeliveryStage.ARRIVED_AT_DROPOFF,
                pickupLocation = LocationPoint(
                    label = "Riad Kitchen",
                    address = "Maarif, Casablanca",
                    latitude = 33.5899,
                    longitude = -7.6324,
                    contactName = "Riad Kitchen",
                    contactPhone = "+212522000111"
                ),
                dropoffLocation = LocationPoint(
                    label = "Amina El",
                    address = "Anfa, Casablanca",
                    latitude = 33.5912,
                    longitude = -7.6512,
                    contactName = "Amina El",
                    contactPhone = "+212661000222"
                ),
                paymentType = DeliveryPaymentType.PREPAID,
                expectedCodCentimes = 0L,
                reportedCashCollectedCentimes = 0L,
                codCollectionStatus = CodCollectionStatus.NOT_APPLICABLE,
                baseDeliveryFeeCentimes = 1800L,
                tipCentimes = 200L,
                itemCount = 2,
                itemSummary = "2x Couscous",
                distanceKm = 2.4,
                acceptedAtMillis = 1_000L,
                arrivedAtPickupAtMillis = 2_000L,
                pickedUpAtMillis = 3_000L,
                arrivedAtDropoffAtMillis = 4_000L,
                completedAtMillis = null,
                cancelledAtMillis = null
            )
        )
        db.exceptionalDeliveryOutboxDao().upsert(
            ExceptionalDeliveryOutboxEntity(
                deliveryId = deliveryId,
                orderNumber = orderNumber,
                idempotencyKey = "idem_wm_exc_1",
                reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
                sanitizedNote = "No signal at dropoff",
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
}
