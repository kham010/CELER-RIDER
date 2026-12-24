package com.example.data.repository

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DeliveryVerificationEntity
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.mock.LocalOfferDataSource
import com.example.data.mock.LocalSimulationOfferSpec
import com.example.data.mock.LocalSimulationOffers
import com.example.data.mock.NonProductionLocalVerificationGateway
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DeliveryVerificationActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationStatus
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalRiderDispatchAndEarningsRepositoryTest {

    private val utc = TimeZone.getTimeZone("UTC")

    private val pickup = LocationPoint(
        label = "[Local Sim] Kitchen",
        address = "10 Rue de Fès, Casablanca",
        latitude = 33.5900,
        longitude = -7.6200,
        contactName = "Sim Kitchen"
    )

    private val dropoff = LocationPoint(
        label = "[Local Sim] Dropoff",
        address = "25 Boulevard Zerktouni, Casablanca",
        latitude = 33.5860,
        longitude = -7.6300,
        contactName = "Sim Customer"
    )

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(utc).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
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
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setRiderAvailability(RiderAvailability.OFFLINE)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @Test
    fun `initial availability defaults to OFFLINE and persists across repository recreation`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val prefs = PreferencesManager(app)
        val repo1 = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = prefs,
            offerDataSource = LocalOfferDataSource()
        )

        assertEquals(RiderAvailability.OFFLINE, repo1.observeAvailability().first())
        val initialUserPrefs = prefs.currentPreferences()

        val onlineResult = repo1.setOnline(true)
        assertEquals(AvailabilityChangeResult.Updated(RiderAvailability.ONLINE_IDLE), onlineResult)
        assertEquals(RiderAvailability.ONLINE_IDLE, repo1.observeAvailability().first())

        // Simulate app restart
        RiderDatabase.resetForTesting()
        val repo2 = LocalRiderDispatchRepository(
            database = RiderDatabase.getInstance(app),
            preferencesManager = PreferencesManager(app),
            offerDataSource = LocalOfferDataSource()
        )
        assertEquals(RiderAvailability.ONLINE_IDLE, repo2.observeAvailability().first())
        assertEquals(initialUserPrefs, PreferencesManager(app).currentPreferences())
    }

    @Test
    fun `full dispatch lifecycle persists across restart, blocks invalid transitions, and updates earnings with COD separated`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var now = utcMillis(2026, Calendar.DECEMBER, 16, 10, 0)
        var nextDeliverySeq = 1

        val specs = listOf(
            LocalSimulationOfferSpec(
                offerId = "sim_1",
                orderNumber = "SIM-001",
                pickupLocation = pickup,
                dropoffLocation = dropoff,
                pickupEtaMinutes = 5,
                estimatedTripMinutes = 12,
                distanceKm = 2.4,
                baseDeliveryFeeCentimes = 1800L,
                estimatedTipCentimes = 450L,
                paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                expectedCodCentimes = 16000L,
                itemCount = 2,
                itemSummary = "2x Sim Meal",
                deliveryNotes = "Local simulation",
                createdAtMillis = now,
                expiresAtMillis = now + 60_000L
            ),
            LocalSimulationOfferSpec(
                offerId = "sim_2",
                orderNumber = "SIM-002",
                pickupLocation = pickup,
                dropoffLocation = dropoff,
                pickupEtaMinutes = 4,
                estimatedTripMinutes = 9,
                distanceKm = 1.5,
                baseDeliveryFeeCentimes = 1400L,
                estimatedTipCentimes = 200L,
                paymentType = DeliveryPaymentType.PREPAID,
                expectedCodCentimes = 0L,
                itemCount = 1,
                itemSummary = "1x Sim Dessert",
                deliveryNotes = "Local simulation",
                createdAtMillis = now,
                expiresAtMillis = now + 120_000L
            )
        )

        val offers = LocalSimulationOffers.fromSpecs(specs)
        val offerSource = LocalOfferDataSource(offers = offers, clock = { now })
        val db = RiderDatabase.getInstance(app)
        val prefs = PreferencesManager(app)
        val dispatchRepo = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = prefs,
            offerDataSource = offerSource,
            clock = { now },
            deliveryIdGenerator = { "del_test_${nextDeliverySeq++}" }
        )

        // Cannot accept while OFFLINE, and pending offer is hidden while OFFLINE
        assertNull(dispatchRepo.observePendingOffer().first())
        assertEquals(DispatchActionResult.RiderOffline, dispatchRepo.acceptOffer("sim_1"))

        // Go online -> first offer appears
        dispatchRepo.setOnline(true)
        assertEquals("sim_1", dispatchRepo.observePendingOffer().first()?.offerId)

        // Accept first offer
        now += 10_000L
        val acceptResult = dispatchRepo.acceptOffer("sim_1")
        assertTrue(acceptResult is DispatchActionResult.Accepted)
        assertEquals(RiderAvailability.ON_DELIVERY, dispatchRepo.observeAvailability().first())
        assertNull(dispatchRepo.observePendingOffer().first())
        assertEquals(AvailabilityChangeResult.ActiveDeliveryInProgress, dispatchRepo.setOnline(false))

        // Invalid stage transition (skipping ARRIVED_AT_PICKUP) does not alter stored state
        val invalidSkip = dispatchRepo.advanceDeliveryStage(DeliveryStage.EN_ROUTE_TO_DROPOFF)
        assertTrue(invalidSkip is DeliveryStageActionResult.InvalidTransition)
        assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, dispatchRepo.observeActiveDelivery().first()?.stage)

        // Simulate DB reset & recreate mid-delivery
        RiderDatabase.resetForTesting()
        val db2 = RiderDatabase.getInstance(app)
        val dispatchRepo2 = LocalRiderDispatchRepository(
            database = db2,
            preferencesManager = PreferencesManager(app),
            offerDataSource = offerSource,
            clock = { now },
            deliveryIdGenerator = { "del_test_${nextDeliverySeq++}" }
        )
        val restoredActive = dispatchRepo2.observeActiveDelivery().first()
        assertNotNull(restoredActive)
        assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, restoredActive!!.stage)
        assertEquals(RiderAvailability.ON_DELIVERY, dispatchRepo2.observeAvailability().first())

        // Progress through all valid stages
        now += 60_000L
        assertTrue(dispatchRepo2.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP) is DeliveryStageActionResult.Updated)
        now += 60_000L
        assertTrue(dispatchRepo2.advanceDeliveryStage(DeliveryStage.EN_ROUTE_TO_DROPOFF) is DeliveryStageActionResult.Updated)
        now += 60_000L
        assertTrue(dispatchRepo2.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_DROPOFF) is DeliveryStageActionResult.Updated)
        now += 60_000L
        // Direct repository DELIVERED bypass without verified proof MUST be rejected
        val unverifiedBypass = dispatchRepo2.advanceDeliveryStage(DeliveryStage.DELIVERED)
        assertEquals(DeliveryStageActionResult.VerificationRequired, unverifiedBypass)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, dispatchRepo2.observeActiveDelivery().first()?.stage)
        assertTrue(dispatchRepo2.observeDeliveryHistory().first().isEmpty())

        // Complete delivery via verified QR proof
        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = true).apply {
            registerValidQrToken("SIM-001", "k9XmP2qR7vL4nW8zB3cF6yT")
        }
        val verificationRepo = LocalDeliveryVerificationRepository(
            database = db2,
            gateway = gateway,
            clock = { now }
        )
        val verified = verificationRepo.submitQrVerification(
            deliveryId = "del_test_1",
            rawQrPayload = "awideg://delivery-verify?v=1&order=SIM-001&delivery=del_test_1&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(verified is DeliveryVerificationActionResult.Verified)

        // Active delivery cleared, availability returns to ONLINE_IDLE, next offer surfaces
        assertNull(dispatchRepo2.observeActiveDelivery().first())
        assertEquals(RiderAvailability.ONLINE_IDLE, dispatchRepo2.observeAvailability().first())
        assertEquals("sim_2", dispatchRepo2.observePendingOffer().first()?.offerId)

        // History & earnings reflect persisted completed COD delivery without auto-inventing cash collection
        val history = dispatchRepo2.observeDeliveryHistory().first()
        assertEquals(1, history.size)
        assertEquals("SIM-001", history.single().orderNumber)
        assertEquals(16000L, history.single().expectedCodCentimes)
        assertNull(history.single().reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.UNKNOWN_UNREPORTED, history.single().codCollectionStatus)

        val earningsRepo = LocalRiderEarningsRepository(
            deliveryDao = db2.riderDeliveryDao(),
            clock = { now },
            timeZone = utc
        )
        val summary = earningsRepo.observeEarningsSummary().first()
        assertEquals(1, summary.today.deliveryCount)
        assertEquals(1800L, summary.today.baseFeesCentimes)
        assertEquals(450L, summary.today.tipsCentimes)
        assertEquals(2250L, summary.today.totalEarningsCentimes)
        assertEquals(16000L, summary.today.expectedCodCentimes)
        assertEquals(0L, summary.today.reportedCodCashCollectedCentimes)
        assertEquals(1, summary.today.codUnreportedCount)
        assertEquals(summary.today, summary.allTime)
    }

    @Test
    fun `direct repository DELIVERED transition rejects unverified PENDING_SERVER_ACK and blank serverConfirmationId records`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var now = utcMillis(2026, Calendar.DECEMBER, 16, 12, 0)
        val specs = listOf(
            LocalSimulationOfferSpec(
                offerId = "sim_guard_1",
                orderNumber = "SIM-901",
                pickupLocation = pickup,
                dropoffLocation = dropoff,
                pickupEtaMinutes = 4,
                estimatedTripMinutes = 8,
                distanceKm = 1.8,
                baseDeliveryFeeCentimes = 1500L,
                estimatedTipCentimes = 300L,
                paymentType = DeliveryPaymentType.PREPAID,
                expectedCodCentimes = 0L,
                itemCount = 1,
                itemSummary = "1x Guard Meal",
                createdAtMillis = now,
                expiresAtMillis = now + 60_000L
            )
        )
        val offerSource = LocalOfferDataSource(offers = LocalSimulationOffers.fromSpecs(specs), clock = { now })
        val db = RiderDatabase.getInstance(app)
        val dispatchRepo = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = PreferencesManager(app),
            offerDataSource = offerSource,
            clock = { now },
            deliveryIdGenerator = { "del_guard_1" }
        )

        dispatchRepo.setOnline(true)
        assertTrue(dispatchRepo.acceptOffer("sim_guard_1") is DispatchActionResult.Accepted)
        now += 10_000L
        assertTrue(dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP) is DeliveryStageActionResult.Updated)
        now += 10_000L
        assertTrue(dispatchRepo.advanceDeliveryStage(DeliveryStage.EN_ROUTE_TO_DROPOFF) is DeliveryStageActionResult.Updated)
        now += 10_000L
        assertTrue(dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_DROPOFF) is DeliveryStageActionResult.Updated)

        // Case 1: PENDING_SERVER_ACK must NOT allow DELIVERED
        db.deliveryVerificationDao().upsert(
            DeliveryVerificationEntity(
                deliveryId = "del_guard_1",
                orderNumber = "SIM-901",
                method = DeliveryVerificationMethod.QR,
                status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
                idempotencyKey = "idem_pending_only",
                serverConfirmationId = null,
                requestedAtMillis = now,
                updatedAtMillis = now
            )
        )
        assertEquals(DeliveryStageActionResult.VerificationRequired, dispatchRepo.advanceDeliveryStage(DeliveryStage.DELIVERED))

        // Case 2: VERIFIED status without non-blank serverConfirmationId must NOT allow DELIVERED
        db.deliveryVerificationDao().upsert(
            DeliveryVerificationEntity(
                deliveryId = "del_guard_1",
                orderNumber = "SIM-901",
                method = DeliveryVerificationMethod.QR,
                status = DeliveryVerificationStatus.VERIFIED,
                idempotencyKey = "idem_blank_srv",
                serverConfirmationId = "   ",
                requestedAtMillis = now,
                updatedAtMillis = now,
                confirmedAtMillis = now
            )
        )
        assertEquals(DeliveryStageActionResult.VerificationRequired, dispatchRepo.advanceDeliveryStage(DeliveryStage.DELIVERED))
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, dispatchRepo.observeActiveDelivery().first()?.stage)

        // Case 3: VERIFIED with valid serverConfirmationId succeeds atomically
        db.deliveryVerificationDao().upsert(
            DeliveryVerificationEntity(
                deliveryId = "del_guard_1",
                orderNumber = "SIM-901",
                method = DeliveryVerificationMethod.QR,
                status = DeliveryVerificationStatus.VERIFIED,
                idempotencyKey = "idem_valid_srv",
                serverConfirmationId = "srv_conf_901",
                requestedAtMillis = now,
                updatedAtMillis = now,
                confirmedAtMillis = now
            )
        )
        val completed = dispatchRepo.advanceDeliveryStage(DeliveryStage.DELIVERED)
        assertTrue(completed is DeliveryStageActionResult.Completed)
        assertNull(dispatchRepo.observeActiveDelivery().first())
    }
}
