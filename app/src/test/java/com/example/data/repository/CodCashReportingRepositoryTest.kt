package com.example.data.repository

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.demo.DemoModeController
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.mock.LocalOfferDataSource
import com.example.data.mock.NonProductionLocalVerificationGateway
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.repository.DeliveryVerificationActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.MAX_COD_OVERAGE_CENTIMES
import com.example.domain.repository.ReportCodCashResult
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CodCashReportingRepositoryTest {

    private val pickup = LocationPoint(
        label = "Kitchen",
        address = "10 Rue de Fes",
        latitude = 33.59,
        longitude = -7.62,
        contactName = "Chef"
    )
    private val dropoff = LocationPoint(
        label = "Customer",
        address = "25 Bd Zerktouni",
        latitude = 33.58,
        longitude = -7.63,
        contactName = "Nadia"
    )

    private fun sampleOffer(
        id: String = "off_cod_1",
        orderNumber: String = "AW-701",
        paymentType: DeliveryPaymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes: Long = 12050L,
        now: Long = 1_000_000L
    ) = DeliveryOffer(
        offerId = id,
        orderNumber = orderNumber,
        pickupLocation = pickup,
        dropoffLocation = dropoff,
        pickupEtaMinutes = 5,
        estimatedTripMinutes = 12,
        distanceKm = 2.4,
        baseDeliveryFeeCentimes = 1500L,
        estimatedTipCentimes = 300L,
        paymentType = paymentType,
        expectedCodCentimes = expectedCodCentimes,
        itemCount = 2,
        itemSummary = "2x Couscous",
        createdAtMillis = now,
        expiresAtMillis = now + 180_000L
    )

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
    fun reportCodCashCollected_validatesAllRulesAndPersistsSuccess() = runBlocking {
        val now = 1_000_000L
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val prefs = PreferencesManager(app)
        val codOffer = sampleOffer(expectedCodCentimes = 12050L, now = now)
        val dispatchRepo = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = prefs,
            offerDataSource = LocalOfferDataSource(listOf(codOffer), clock = { now }),
            clock = { now },
            deliveryIdGenerator = { "del_cod_test_1" }
        )

        // Missing delivery
        assertEquals(
            ReportCodCashResult.DeliveryNotActive,
            dispatchRepo.reportCodCashCollected("missing_id", 12050L)
        )

        dispatchRepo.setOnline(true)
        val accepted = dispatchRepo.acceptOffer(codOffer.offerId)
        assertTrue(accepted is DispatchActionResult.Accepted)

        // Wrong stage (EN_ROUTE_TO_PICKUP)
        assertEquals(
            ReportCodCashResult.InvalidStage(DeliveryStage.EN_ROUTE_TO_PICKUP),
            dispatchRepo.reportCodCashCollected("del_cod_test_1", 12050L)
        )

        dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP)
        dispatchRepo.advanceDeliveryStage(DeliveryStage.EN_ROUTE_TO_DROPOFF)
        dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_DROPOFF)

        // Negative amount
        assertEquals(
            ReportCodCashResult.InvalidAmount,
            dispatchRepo.reportCodCashCollected("del_cod_test_1", -1L)
        )

        // Exceeds expected + MAX_COD_OVERAGE_CENTIMES
        assertEquals(
            ReportCodCashResult.InvalidAmount,
            dispatchRepo.reportCodCashCollected(
                "del_cod_test_1",
                codOffer.expectedCodCentimes + MAX_COD_OVERAGE_CENTIMES + 1L
            )
        )

        // Exact boundary allowed
        val boundaryAmount = codOffer.expectedCodCentimes + MAX_COD_OVERAGE_CENTIMES
        assertEquals(
            ReportCodCashResult.Success(boundaryAmount),
            dispatchRepo.reportCodCashCollected("del_cod_test_1", boundaryAmount)
        )

        // Valid expected amount persists reported value and status
        assertEquals(
            ReportCodCashResult.Success(12050L),
            dispatchRepo.reportCodCashCollected("del_cod_test_1", 12050L)
        )
        val entity = db.riderDeliveryDao().getDeliveryById("del_cod_test_1")!!
        assertEquals(12050L, entity.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED, entity.codCollectionStatus)

        val active = dispatchRepo.observeActiveDelivery().first()!!
        assertEquals(12050L, active.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED, active.codCollectionStatus)
    }

    @Test
    fun reportCodCashCollected_rejectsPrepaidDelivery() = runBlocking {
        val now = 2_000_000L
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val prefs = PreferencesManager(app)
        val prepaidOffer = sampleOffer(
            id = "off_prepaid",
            orderNumber = "AW-702",
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            now = now
        )
        val dispatchRepo = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = prefs,
            offerDataSource = LocalOfferDataSource(listOf(prepaidOffer), clock = { now }),
            clock = { now },
            deliveryIdGenerator = { "del_prepaid_1" }
        )
        dispatchRepo.setOnline(true)
        dispatchRepo.acceptOffer(prepaidOffer.offerId)
        dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP)
        dispatchRepo.advanceDeliveryStage(DeliveryStage.EN_ROUTE_TO_DROPOFF)
        dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_DROPOFF)

        assertEquals(
            ReportCodCashResult.NotCashOnDelivery,
            dispatchRepo.reportCodCashCollected("del_prepaid_1", 0L)
        )
    }

    @Test
    fun integration_completedCodDeliveryWithReportedCash_appearsInEarningsSummaryAsCollected() =
        runBlocking {
            val now = 3_000_000L
            val app = ApplicationProvider.getApplicationContext<Application>()
            val db = RiderDatabase.getInstance(app)
            val prefs = PreferencesManager(app)
            val codOffer = sampleOffer(
                id = "off_int_cod",
                orderNumber = "SIM-101",
                expectedCodCentimes = 12050L,
                now = now
            )
            val deliveryId = "del_int_cod_1"
            val dispatchRepo = LocalRiderDispatchRepository(
                database = db,
                preferencesManager = prefs,
                offerDataSource = LocalOfferDataSource(listOf(codOffer), clock = { now }),
                clock = { now },
                deliveryIdGenerator = { deliveryId }
            )
            val gateway = NonProductionLocalVerificationGateway(clock = { now })
            val demoCreds = DemoModeController.credentialsForDelivery(deliveryId, codOffer.orderNumber)
            gateway.registerValidOtp(demoCreds.orderNumber, demoCreds.otpCode)
            val verificationRepo = LocalDeliveryVerificationRepository(
                database = db,
                gateway = gateway,
                clock = { now }
            )
            val earningsRepo = LocalRiderEarningsRepository(
                deliveryDao = db.riderDeliveryDao(),
                clock = { now }
            )

            dispatchRepo.setOnline(true)
            dispatchRepo.acceptOffer(codOffer.offerId)
            dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP)
            dispatchRepo.advanceDeliveryStage(DeliveryStage.EN_ROUTE_TO_DROPOFF)
            dispatchRepo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_DROPOFF)

            val reportResult = dispatchRepo.reportCodCashCollected(deliveryId, 11500L)
            assertEquals(ReportCodCashResult.Success(11500L), reportResult)

            val verifyResult = verificationRepo.submitOtpVerification(deliveryId, demoCreds.otpCode)
            assertTrue(verifyResult is DeliveryVerificationActionResult.Verified)

            val summary = earningsRepo.getEarningsSummary(now)
            assertEquals(1, summary.allTime.deliveryCount)
            assertEquals(12050L, summary.allTime.expectedCodCentimes)
            assertEquals(11500L, summary.allTime.reportedCodCashCollectedCentimes)
            assertEquals(0, summary.allTime.codUnreportedCount)
        }
}
