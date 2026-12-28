package com.example.data.repository

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryEntity
import com.example.data.mock.NonProductionLocalVerificationGateway
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.repository.DeliveryVerificationActionResult
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationStatus
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalResolutionOutcome
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.UnwiredBackendVerificationGateway
import com.example.domain.verification.VerificationFailureReason
import com.example.domain.verification.VerificationGatewayOutcome
import java.io.File
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class DeliveryVerificationRepositoryTest {

    private val pickup = LocationPoint("Cafe Atlas", "10 Bd Anfa", 33.59, -7.62, "Omar")
    private val dropoff = LocationPoint("Client Residence", "22 Rue Sebou", 33.58, -7.63, "Salma")

    private fun seedDropoffDelivery(
        db: RiderDatabase,
        deliveryId: String = "del_ver_1",
        orderNumber: String = "AW-700"
    ) = runBlocking {
        db.riderDeliveryDao().insertDelivery(
            RiderDeliveryEntity(
                deliveryId = deliveryId,
                orderNumber = orderNumber,
                stage = DeliveryStage.ARRIVED_AT_DROPOFF,
                pickupLocation = pickup,
                dropoffLocation = dropoff,
                paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                expectedCodCentimes = 15000L,
                reportedCashCollectedCentimes = null,
                codCollectionStatus = CodCollectionStatus.UNKNOWN_UNREPORTED,
                baseDeliveryFeeCentimes = 1800L,
                tipCentimes = 400L,
                distanceKm = 3.1,
                itemCount = 2,
                itemSummary = "2x Couscous",
                acceptedAtMillis = 1_000L,
                arrivedAtPickupAtMillis = 2_000L,
                pickedUpAtMillis = 3_000L,
                arrivedAtDropoffAtMillis = 4_000L
            )
        )
    }

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setRiderAvailability(RiderAvailability.ON_DELIVERY)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @Test
    fun `valid QR verification atomically marks delivery DELIVERED and credits earnings and COD`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 10_000L

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = true).apply {
            registerValidQrToken("AW-700", "k9XmP2qR7vL4nW8zB3cF6yT")
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_qr_1" }
        )
        val earningsRepo = LocalRiderEarningsRepository(
            deliveryDao = db.riderDeliveryDao(),
            clock = { now },
            timeZone = TimeZone.getTimeZone("UTC")
        )

        // Before verification, earnings and COD must remain 0L
        val beforeEarnings = earningsRepo.getEarningsSummary(now)
        assertEquals(0, beforeEarnings.today.deliveryCount)
        assertEquals(0L, beforeEarnings.today.totalEarningsCentimes)
        assertEquals(0L, beforeEarnings.today.expectedCodCentimes)
        assertEquals(0L, beforeEarnings.today.reportedCodCashCollectedCentimes)

        val qr = "awideg://delivery-verify?v=1&order=AW-700&delivery=del_ver_1&token=k9XmP2qR7vL4nW8zB3cF6yT"
        val result = repo.submitQrVerification("del_ver_1", qr)
        assertTrue(result is DeliveryVerificationActionResult.Verified)
        val verified = result as DeliveryVerificationActionResult.Verified
        assertEquals(DeliveryVerificationStatus.VERIFIED, verified.record.status)
        assertEquals("mock_srv_del_ver_1", verified.record.serverConfirmationId)
        assertEquals(15000L, verified.completedDelivery.expectedCodCentimes)
        assertNull(verified.completedDelivery.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.UNKNOWN_UNREPORTED, verified.completedDelivery.codCollectionStatus)

        // Active delivery cleared, completed delivery + earnings credited without inventing COD cash collection
        assertNull(db.riderDeliveryDao().observeActiveDelivery().first())
        val afterEarnings = earningsRepo.getEarningsSummary(now)
        assertEquals(1, afterEarnings.today.deliveryCount)
        assertEquals(2200L, afterEarnings.today.totalEarningsCentimes)
        assertEquals(15000L, afterEarnings.today.expectedCodCentimes)
        assertEquals(0L, afterEarnings.today.reportedCodCashCollectedCentimes)
        assertEquals(1, afterEarnings.today.codUnreportedCount)
    }

    @Test
    fun `invalid wrong-order expired and already-used QR codes are rejected without marking DELIVERED`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 10_000L

        val expiredToken = "expiredToken9XpL4nW8zB3cF6yT"
        val usedToken = "alreadyUsed9XpL4nW8zB3cF6yT"
        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = true).apply {
            markQrTokenExpired(expiredToken)
            markQrTokenUsed(usedToken)
        }
        val repo = LocalDeliveryVerificationRepository(database = db, gateway = gateway, clock = { now })

        val malformed = repo.submitQrVerification("del_ver_1", "AW-700")
        assertTrue(malformed is DeliveryVerificationActionResult.Rejected)
        assertEquals(VerificationFailureReason.UNSUPPORTED_QR, (malformed as DeliveryVerificationActionResult.Rejected).reason)
        assertEquals(0, gateway.qrVerifyCallCount) // rejected locally before network call

        val wrongOrder = repo.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-999&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertEquals(VerificationFailureReason.WRONG_ORDER, (wrongOrder as DeliveryVerificationActionResult.Rejected).reason)

        val expired = repo.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-700&token=$expiredToken"
        )
        assertEquals(VerificationFailureReason.EXPIRED_CODE, (expired as DeliveryVerificationActionResult.Rejected).reason)

        val used = repo.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-700&token=$usedToken"
        )
        assertEquals(VerificationFailureReason.ALREADY_USED, (used as DeliveryVerificationActionResult.Rejected).reason)

        // Delivery must remain ARRIVED_AT_DROPOFF and history empty
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
        assertTrue(db.riderDeliveryDao().observeCompletedDeliveries().first().isEmpty())
    }

    @Test
    fun `duplicate scan while pending server ack is suppressed without duplicate gateway call`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)

        val gateway = NonProductionLocalVerificationGateway(isOnline = true, simulatePendingOnServer = true).apply {
            registerValidQrToken("AW-700", "k9XmP2qR7vL4nW8zB3cF6yT")
        }
        val repo = LocalDeliveryVerificationRepository(database = db, gateway = gateway)
        val qr = "awideg://delivery-verify?v=1&order=AW-700&token=k9XmP2qR7vL4nW8zB3cF6yT"

        val first = repo.submitQrVerification("del_ver_1", qr)
        assertTrue(first is DeliveryVerificationActionResult.PendingConfirmation)
        assertEquals(1, gateway.qrVerifyCallCount)

        val duplicate = repo.submitQrVerification("del_ver_1", qr)
        assertTrue(duplicate is DeliveryVerificationActionResult.DuplicateIgnored)
        assertEquals(1, gateway.qrVerifyCallCount)
    }

    @Test
    fun `network failure preserves PENDING_SERVER_ACK across app restart with no false DELIVERED or earnings and reuses idempotencyKey`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 20_000L

        val offlineGateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false).apply {
            registerValidQrToken("AW-700", "k9XmP2qR7vL4nW8zB3cF6yT")
        }
        val repoBeforeRestart = LocalDeliveryVerificationRepository(
            database = db,
            gateway = offlineGateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_stable_77" }
        )

        val pendingResult = repoBeforeRestart.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-700&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(pendingResult is DeliveryVerificationActionResult.PendingConfirmation)
        assertTrue((pendingResult as DeliveryVerificationActionResult.PendingConfirmation).isOffline)

        // Simulate full app restart
        RiderDatabase.resetForTesting()
        val reopenedDb = RiderDatabase.getInstance(app)
        val reopenedDelivery = reopenedDb.riderDeliveryDao().getDeliveryById("del_ver_1")
        val reopenedVerification = reopenedDb.deliveryVerificationDao().getByDeliveryId("del_ver_1")
        assertNotNull(reopenedDelivery)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, reopenedDelivery!!.stage)
        assertNotNull(reopenedVerification)
        assertEquals(DeliveryVerificationStatus.PENDING_SERVER_ACK, reopenedVerification!!.status)
        assertEquals("idem_stable_77", reopenedVerification.idempotencyKey)

        // Earnings and COD still 0L after restart while pending
        val earningsRepo = LocalRiderEarningsRepository(
            deliveryDao = reopenedDb.riderDeliveryDao(),
            clock = { now },
            timeZone = TimeZone.getTimeZone("UTC")
        )
        assertEquals(0L, earningsRepo.getEarningsSummary(now).today.totalEarningsCentimes)
        assertEquals(0L, earningsRepo.getEarningsSummary(now).today.reportedCodCashCollectedCentimes)

        // Reconnect and retry using the SAME idempotencyKey
        now += 5_000L
        val onlineGateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = true).apply {
            resolvePendingConfirmation(
                "idem_stable_77",
                VerificationGatewayOutcome.Verified("srv_ack_77", now)
            )
        }
        val repoAfterRestart = LocalDeliveryVerificationRepository(
            database = reopenedDb,
            gateway = onlineGateway,
            clock = { now }
        )

        val retryResult = repoAfterRestart.retryPendingVerification("del_ver_1")
        assertTrue(retryResult is DeliveryVerificationActionResult.Verified)
        assertEquals("idem_stable_77", onlineGateway.lastObservedIdempotencyKey)
        assertEquals(DeliveryStage.DELIVERED, reopenedDb.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
        assertEquals(2200L, earningsRepo.getEarningsSummary(now).today.totalEarningsCentimes)
        assertEquals(15000L, earningsRepo.getEarningsSummary(now).today.expectedCodCentimes)
        assertEquals(0L, earningsRepo.getEarningsSummary(now).today.reportedCodCashCollectedCentimes)
    }

    @Test
    fun `otp verification handles wrong codes attempt limits expiration success and never persists raw OTP`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 30_000L

        val gateway = NonProductionLocalVerificationGateway(
            clock = { now },
            isOnline = true,
            maxOtpAttempts = 2
        ).apply {
            registerValidOtp("AW-700", "482910")
        }
        val repo = LocalDeliveryVerificationRepository(database = db, gateway = gateway, clock = { now })

        // Invalid input format rejected before hitting gateway
        assertEquals(
            DeliveryVerificationActionResult.InvalidInputFormat,
            repo.submitOtpVerification("del_ver_1", "12")
        )
        assertEquals(0, gateway.otpVerifyCallCount)

        // Wrong OTP #1 -> 1 remaining attempt, raw OTP never stored in DB
        val attempt1 = repo.submitOtpVerification("del_ver_1", "999999")
        assertTrue(attempt1 is DeliveryVerificationActionResult.Rejected)
        val rejected1 = attempt1 as DeliveryVerificationActionResult.Rejected
        assertEquals(VerificationFailureReason.INVALID_OTP, rejected1.reason)
        assertEquals(1, rejected1.remainingOtpAttempts)

        val entityAfterAttempt = db.deliveryVerificationDao().getByDeliveryId("del_ver_1")
        assertNotNull(entityAfterAttempt)
        assertNull(entityAfterAttempt!!.payloadFingerprint)
        assertFalse(entityAfterAttempt.toString().contains("999999"))
        assertFalse(entityAfterAttempt.toString().contains("482910"))

        // Wrong OTP #2 -> attempts exceeded
        val attempt2 = repo.submitOtpVerification("del_ver_1", "888888")
        assertTrue(attempt2 is DeliveryVerificationActionResult.Rejected)
        assertEquals(
            VerificationFailureReason.OTP_ATTEMPTS_EXCEEDED,
            (attempt2 as DeliveryVerificationActionResult.Rejected).reason
        )

        // Separate delivery testing OTP expiration then valid OTP
        seedDropoffDelivery(db, deliveryId = "del_ver_2", orderNumber = "AW-701")
        val otpGateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = true).apply {
            registerValidOtp("AW-701", "654321")
            markOtpExpired("AW-701")
        }
        val repo2 = LocalDeliveryVerificationRepository(database = db, gateway = otpGateway, clock = { now })
        val expiredOtp = repo2.submitOtpVerification("del_ver_2", "654321")
        assertEquals(
            VerificationFailureReason.OTP_EXPIRED,
            (expiredOtp as DeliveryVerificationActionResult.Rejected).reason
        )

        seedDropoffDelivery(db, deliveryId = "del_ver_3", orderNumber = "AW-702")
        otpGateway.registerValidOtp("AW-702", "739201")
        val validOtp = repo2.submitOtpVerification("del_ver_3", "739201")
        assertTrue(validOtp is DeliveryVerificationActionResult.Verified)
        assertEquals(DeliveryStage.DELIVERED, db.riderDeliveryDao().getDeliveryById("del_ver_3")?.stage)
    }

    @Test
    fun `unwired backend gateway fails closed into PENDING_SERVER_ACK and never marks DELIVERED`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)

        val repo = RiderServiceProvider.createVerificationRepository(
            context = app,
            isOnlineProvider = { true },
            gateway = UnwiredBackendVerificationGateway(isOnlineProvider = { true })
        )

        val result = repo.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-700&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(result is DeliveryVerificationActionResult.PendingConfirmation)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
        assertEquals(
            DeliveryVerificationStatus.PENDING_SERVER_ACK,
            db.deliveryVerificationDao().getByDeliveryId("del_ver_1")?.status
        )
    }

    @Test
    fun `exceptional delivery escalation preserves non-DELIVERED stage and zero earnings`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        val gateway = NonProductionLocalVerificationGateway(isOnline = true)
        val repo = LocalDeliveryVerificationRepository(database = db, gateway = gateway)

        val result = repo.reportExceptionalDelivery(
            deliveryId = "del_ver_1",
            reason = ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
            note = "Phone off for 15 minutes"
        )
        assertTrue(result is DeliveryVerificationActionResult.ExceptionalRecorded)
        val outboxRecord = (result as DeliveryVerificationActionResult.ExceptionalRecorded).outboxRecord
        assertEquals(ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE, outboxRecord.reason)
        assertEquals("mock_case_del_ver_1", outboxRecord.supportCaseId)
        assertEquals(1, outboxRecord.attemptCount)

        // Delivery MUST NOT be marked DELIVERED or credited to earnings
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
        assertTrue(db.riderDeliveryDao().observeCompletedDeliveries().first().isEmpty())
        val outbox = db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_ver_1")
        assertNotNull(outbox)
        assertEquals(ExceptionalOutboxSyncStatus.SYNCED, outbox!!.syncStatus)
        assertEquals("mock_case_del_ver_1", outbox.supportCaseId)
    }

    @Test
    fun `pending QR attempt is not overwritten by OTP or another QR and preserves original idempotencyKey`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 40_000L
        var keySeq = 1

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false).apply {
            registerValidQrToken("AW-700", "k9XmP2qR7vL4nW8zB3cF6yT")
            registerValidOtp("AW-700", "482910")
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_qr_orig_${keySeq++}" }
        )

        val qr1 = "awideg://delivery-verify?v=1&order=AW-700&token=k9XmP2qR7vL4nW8zB3cF6yT"
        val first = repo.submitQrVerification("del_ver_1", qr1)
        assertTrue(first is DeliveryVerificationActionResult.PendingConfirmation)
        val originalRecord = (first as DeliveryVerificationActionResult.PendingConfirmation).record
        assertEquals("idem_qr_orig_1", originalRecord.idempotencyKey)

        // Switching to OTP must fail closed with PendingAttemptConflict without calling OTP gateway or overwriting key
        now += 2_000L
        val otpConflict = repo.submitOtpVerification("del_ver_1", "482910")
        assertTrue(otpConflict is DeliveryVerificationActionResult.PendingAttemptConflict)
        assertEquals(0, gateway.otpVerifyCallCount)
        assertEquals(originalRecord, (otpConflict as DeliveryVerificationActionResult.PendingAttemptConflict).pendingRecord)

        // Submitting a different QR token must also return PendingAttemptConflict without calling QR gateway again
        val differentQr = "awideg://delivery-verify?v=1&order=AW-700&token=z8WpQ3mK9vL2nR7xC4dF5yH"
        val qrConflict = repo.submitQrVerification("del_ver_1", differentQr)
        assertTrue(qrConflict is DeliveryVerificationActionResult.PendingAttemptConflict)
        assertEquals(1, gateway.qrVerifyCallCount)

        // DB record still holds original QR method, fingerprint, and idempotencyKey
        val stored = db.deliveryVerificationDao().getByDeliveryId("del_ver_1")
        assertNotNull(stored)
        assertEquals(DeliveryVerificationMethod.QR, stored!!.method)
        assertEquals("idem_qr_orig_1", stored.idempotencyKey)
        assertEquals(originalRecord.payloadFingerprint, stored.payloadFingerprint)

        // Retrying reconciles using the preserved idempotencyKey
        gateway.isOnline = true
        gateway.resolvePendingConfirmation(
            "idem_qr_orig_1",
            VerificationGatewayOutcome.Verified("srv_reconciled_qr", now + 1_000L)
        )
        val retry = repo.retryPendingVerification("del_ver_1")
        assertTrue(retry is DeliveryVerificationActionResult.Verified)
        assertEquals("idem_qr_orig_1", gateway.lastObservedIdempotencyKey)
    }

    @Test
    fun `pending OTP attempt is not overwritten by QR or another OTP and reconciles cleanly`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 50_000L
        var keySeq = 1

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false).apply {
            registerValidOtp("AW-700", "482910")
            registerValidQrToken("AW-700", "k9XmP2qR7vL4nW8zB3cF6yT")
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_otp_orig_${keySeq++}" }
        )

        val first = repo.submitOtpVerification("del_ver_1", "482910")
        assertTrue(first is DeliveryVerificationActionResult.PendingConfirmation)
        val originalRecord = (first as DeliveryVerificationActionResult.PendingConfirmation).record
        assertEquals("idem_otp_orig_1", originalRecord.idempotencyKey)

        val qrConflict = repo.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-700&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(qrConflict is DeliveryVerificationActionResult.PendingAttemptConflict)
        assertEquals(0, gateway.qrVerifyCallCount)

        val secondOtpConflict = repo.submitOtpVerification("del_ver_1", "999999")
        assertTrue(secondOtpConflict is DeliveryVerificationActionResult.PendingAttemptConflict)
        assertEquals(1, gateway.otpVerifyCallCount)

        val stored = db.deliveryVerificationDao().getByDeliveryId("del_ver_1")
        assertEquals(DeliveryVerificationMethod.OTP, stored?.method)
        assertEquals("idem_otp_orig_1", stored?.idempotencyKey)

        gateway.isOnline = true
        gateway.resolvePendingConfirmation(
            "idem_otp_orig_1",
            VerificationGatewayOutcome.OtpExpired
        )
        val retry = repo.retryPendingVerification("del_ver_1")
        assertTrue(retry is DeliveryVerificationActionResult.Rejected)
        assertEquals(VerificationFailureReason.OTP_EXPIRED, (retry as DeliveryVerificationActionResult.Rejected).reason)
    }

    @Test
    fun `offline exceptional report persists outbox across restart retries with same idempotencyKey and suppresses duplicates`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 60_000L
        var keySeq = 1

        val offlineGateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false)
        val repoOffline = LocalDeliveryVerificationRepository(
            database = db,
            gateway = offlineGateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_exc_${keySeq++}" }
        )

        val offlineResult = repoOffline.reportExceptionalDelivery(
            deliveryId = "del_ver_1",
            reason = ExceptionalDeliveryReason.QR_AND_OTP_UNAVAILABLE,
            note = "Customer battery dead"
        )
        assertTrue(offlineResult is DeliveryVerificationActionResult.ExceptionalRecorded)
        val offlineOutbox = (offlineResult as DeliveryVerificationActionResult.ExceptionalRecorded).outboxRecord
        assertNull(offlineOutbox.supportCaseId)
        assertEquals(VerificationFailureReason.NETWORK_UNAVAILABLE, offlineOutbox.lastFailureReason)
        assertEquals("idem_exc_1", offlineOutbox.idempotencyKey)
        assertEquals(1, offlineOutbox.attemptCount)

        // Simulate restart while offline -> outbox remains PENDING_SYNC
        RiderDatabase.resetForTesting()
        val reopenedDb = RiderDatabase.getInstance(app)
        val pendingOutbox = reopenedDb.exceptionalDeliveryOutboxDao().getPendingOutbox()
        assertEquals(1, pendingOutbox.size)
        assertEquals("idem_exc_1", pendingOutbox.single().idempotencyKey)
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, pendingOutbox.single().syncStatus)
        assertEquals(1, pendingOutbox.single().attemptCount)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, reopenedDb.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)

        // Reconnect and sync pending outbox
        now += 15_000L
        val onlineGateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = true)
        val repoOnline = LocalDeliveryVerificationRepository(
            database = reopenedDb,
            gateway = onlineGateway,
            clock = { now }
        )

        val syncResults = repoOnline.retryPendingExceptionalReports()
        assertEquals(1, syncResults.size)
        val synced = syncResults.single() as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals("mock_case_del_ver_1", synced.outboxRecord.supportCaseId)
        assertEquals(2, synced.outboxRecord.attemptCount)
        assertEquals("idem_exc_1", onlineGateway.lastObservedIdempotencyKey)

        assertTrue(reopenedDb.exceptionalDeliveryOutboxDao().getPendingOutbox().isEmpty())
        val syncedOutbox = reopenedDb.exceptionalDeliveryOutboxDao().getByDeliveryId("del_ver_1")
        assertNotNull(syncedOutbox)
        assertEquals(ExceptionalOutboxSyncStatus.SYNCED, syncedOutbox!!.syncStatus)
        assertEquals("mock_case_del_ver_1", syncedOutbox.supportCaseId)
        assertEquals(2, syncedOutbox.attemptCount)

        // Subsequent submission suppresses duplicate escalation once SYNCED
        val duplicateSubmit = repoOnline.reportExceptionalDelivery(
            deliveryId = "del_ver_1",
            reason = ExceptionalDeliveryReason.OTHER,
            note = "Retry click"
        )
        assertTrue(duplicateSubmit is DeliveryVerificationActionResult.DuplicateIgnored)

        // Delivery MUST remain non-DELIVERED with 0 completed records
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, reopenedDb.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
        assertTrue(reopenedDb.riderDeliveryDao().observeCompletedDeliveries().first().isEmpty())
    }

    @Test
    fun `exceptional escalation preserves PENDING_SERVER_ACK QR verification and idempotencyKey across restart`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 70_000L
        val keys = ArrayDeque(listOf("idem_qr_preserved", "idem_exc_independent"))

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false).apply {
            registerValidQrToken("AW-700", "k9XmP2qR7vL4nW8zB3cF6yT")
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { keys.removeFirst() }
        )

        val qrResult = repo.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-700&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(qrResult is DeliveryVerificationActionResult.PendingConfirmation)
        val qrPending = (qrResult as DeliveryVerificationActionResult.PendingConfirmation).record
        assertEquals("idem_qr_preserved", qrPending.idempotencyKey)
        assertNotNull(qrPending.payloadFingerprint)

        // Escalate while QR attempt is PENDING_SERVER_ACK
        now += 3_000L
        val escResult = repo.reportExceptionalDelivery(
            deliveryId = "del_ver_1",
            reason = ExceptionalDeliveryReason.CAMERA_OR_DEVICE_ISSUE,
            note = "Escalated after timeout"
        )
        assertTrue(escResult is DeliveryVerificationActionResult.ExceptionalRecorded)
        val recorded = escResult as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals("idem_exc_independent", recorded.outboxRecord.idempotencyKey)
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, recorded.outboxRecord.syncStatus)
        assertEquals(qrPending, recorded.preservedVerification)

        // Simulate full process/DB restart and verify BOTH records coexist untouched
        RiderDatabase.resetForTesting()
        val reopenedDb = RiderDatabase.getInstance(app)
        val persistedVerification = reopenedDb.deliveryVerificationDao().getByDeliveryId("del_ver_1")
        val persistedOutbox = reopenedDb.exceptionalDeliveryOutboxDao().getByDeliveryId("del_ver_1")

        assertNotNull(persistedVerification)
        assertEquals(DeliveryVerificationMethod.QR, persistedVerification!!.method)
        assertEquals(DeliveryVerificationStatus.PENDING_SERVER_ACK, persistedVerification.status)
        assertEquals("idem_qr_preserved", persistedVerification.idempotencyKey)
        assertEquals(qrPending.payloadFingerprint, persistedVerification.payloadFingerprint)

        assertNotNull(persistedOutbox)
        assertEquals("idem_exc_independent", persistedOutbox!!.idempotencyKey)
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, persistedOutbox.syncStatus)
    }

    @Test
    fun `conflicting server Verified outcome while exceptional outbox exists stays unresolved and blocks DELIVERED`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 80_000L
        val keys = ArrayDeque(listOf("idem_qr_conflict", "idem_exc_conflict"))

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false).apply {
            registerValidQrToken("AW-700", "k9XmP2qR7vL4nW8zB3cF6yT")
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { keys.removeFirst() }
        )
        val dispatchRepo = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = PreferencesManager(app),
            offerDataSource = com.example.data.mock.LocalOfferDataSource(),
            clock = { now }
        )

        repo.submitQrVerification(
            "del_ver_1",
            "awideg://delivery-verify?v=1&order=AW-700&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        repo.reportExceptionalDelivery(
            deliveryId = "del_ver_1",
            reason = ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
            note = "Escalated offline"
        )

        // Later backend confirms original QR verification while exceptional report is pending in outbox
        now += 10_000L
        gateway.isOnline = true
        gateway.resolvePendingConfirmation(
            "idem_qr_conflict",
            VerificationGatewayOutcome.Verified("srv_conflict_ack_1", now)
        )

        val retryResult = repo.retryPendingVerification("del_ver_1")
        assertTrue(retryResult is DeliveryVerificationActionResult.ServerOutcomeConflict)
        val conflict = retryResult as DeliveryVerificationActionResult.ServerOutcomeConflict
        assertEquals(
            DeliveryVerificationStatus.SERVER_CONFLICT_PENDING_RESOLUTION,
            conflict.verificationRecord.status
        )
        assertEquals("srv_conflict_ack_1", conflict.verificationRecord.serverConfirmationId)
        assertEquals("idem_qr_conflict", conflict.verificationRecord.idempotencyKey)
        assertEquals("idem_exc_conflict", conflict.outboxRecord.idempotencyKey)

        // Delivery MUST NOT be marked DELIVERED and earnings MUST remain 0
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
        assertTrue(db.riderDeliveryDao().observeCompletedDeliveries().first().isEmpty())
        assertTrue(
            dispatchRepo.advanceDeliveryStage(DeliveryStage.DELIVERED) is
                com.example.domain.repository.DeliveryStageActionResult.VerificationRequired
        )

        // Repeated retry/submit remains in conflict state without marking DELIVERED
        val secondCheck = repo.retryPendingVerification("del_ver_1")
        assertTrue(secondCheck is DeliveryVerificationActionResult.ServerOutcomeConflict)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
    }

    @Test
    fun `blank serverConfirmationId and blank supportCaseId are rejected and kept unresolved`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db, deliveryId = "del_blank_1", orderNumber = "AW-710")
        seedDropoffDelivery(db, deliveryId = "del_blank_2", orderNumber = "AW-711")
        val now = 90_000L

        val blankGateway = object : DeliveryVerificationGateway {
            override suspend fun verifyQr(request: QrVerificationRequest) =
                VerificationGatewayOutcome.Verified(serverConfirmationId = "   ", confirmedAtMillis = now)

            override suspend fun verifyOtp(request: OtpVerificationRequest) =
                VerificationGatewayOutcome.Verified(serverConfirmationId = "", confirmedAtMillis = now)

            override suspend fun checkVerificationStatus(request: PendingVerificationCheckRequest) =
                VerificationGatewayOutcome.Verified(serverConfirmationId = " ", confirmedAtMillis = now)

            override suspend fun reportExceptionalDelivery(request: ExceptionalDeliveryRequest) =
                VerificationGatewayOutcome.ExceptionalEscalationRecorded(
                    supportCaseId = "   ",
                    recordedAtMillis = now
                )
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = blankGateway,
            clock = { now }
        )

        val qrResult = repo.submitQrVerification(
            "del_blank_1",
            "awideg://delivery-verify?v=1&order=AW-710&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(qrResult is DeliveryVerificationActionResult.PendingConfirmation)
        val pending = (qrResult as DeliveryVerificationActionResult.PendingConfirmation).record
        assertEquals(DeliveryVerificationStatus.PENDING_SERVER_ACK, pending.status)
        assertEquals(VerificationFailureReason.SERVER_ERROR, pending.failureReason)
        assertNull(pending.serverConfirmationId)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_blank_1")?.stage)

        val escResult = repo.reportExceptionalDelivery(
            deliveryId = "del_blank_2",
            reason = ExceptionalDeliveryReason.OTHER,
            note = "Blank case test"
        )
        assertTrue(escResult is DeliveryVerificationActionResult.ExceptionalRecorded)
        val outbox = (escResult as DeliveryVerificationActionResult.ExceptionalRecorded).outboxRecord
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, outbox.syncStatus)
        assertEquals(VerificationFailureReason.SERVER_ERROR, outbox.lastFailureReason)
        assertNull(outbox.supportCaseId)
        assertEquals(1, outbox.attemptCount)
    }

    @Test
    fun `outbox attemptCount increments once per actual dispatch and preserves idempotencyKey`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        var now = 100_000L

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false)
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_retry_count" }
        )

        val attempt1 = repo.reportExceptionalDelivery(
            deliveryId = "del_ver_1",
            reason = ExceptionalDeliveryReason.CUSTOMER_REFUSED_OR_DISPUTE,
            note = "Attempt 1 offline"
        ) as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals(1, attempt1.outboxRecord.attemptCount)
        assertEquals(VerificationFailureReason.NETWORK_UNAVAILABLE, attempt1.outboxRecord.lastFailureReason)

        // Dispatch #2 still fails (e.g. still failing) -> increments to 2
        now += 5_000L
        val attempt2 = repo.retryPendingExceptionalReports().single()
            as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals(2, attempt2.outboxRecord.attemptCount)
        assertEquals("idem_retry_count", attempt2.outboxRecord.idempotencyKey)

        // Dispatch #3 succeeds -> increments to 3 and transitions to SYNCED
        now += 5_000L
        gateway.isOnline = true
        val attempt3 = repo.retryExceptionalOutboxForDelivery("del_ver_1")
            as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals(3, attempt3.outboxRecord.attemptCount)
        assertEquals(ExceptionalOutboxSyncStatus.SYNCED, attempt3.outboxRecord.syncStatus)
        assertEquals("idem_retry_count", gateway.lastObservedIdempotencyKey)

        // No-op retry once SYNCED must NOT increment attemptCount or call gateway again
        val callsBefore = gateway.exceptionalCallCount
        val noop = repo.retryExceptionalOutboxForDelivery("del_ver_1")
        assertTrue(noop is DeliveryVerificationActionResult.DuplicateIgnored)
        assertEquals(callsBefore, gateway.exceptionalCallCount)
        assertEquals(3, db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_ver_1")?.attemptCount)
    }

    @Test
    fun `per-delivery mutex serializes concurrent retries on same delivery without blocking unrelated deliveries`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db, deliveryId = "del_lock_1", orderNumber = "AW-801")
        seedDropoffDelivery(db, deliveryId = "del_lock_2", orderNumber = "AW-802")

        val del1Entered = CompletableDeferred<Unit>()
        val del1Release = CompletableDeferred<Unit>()
        val del1CallCount = AtomicInteger(0)
        val del2CallCount = AtomicInteger(0)
        var online = false

        val concurrentGateway = object : DeliveryVerificationGateway {
            override suspend fun verifyQr(request: QrVerificationRequest) =
                VerificationGatewayOutcome.NetworkError(isOffline = !online)

            override suspend fun verifyOtp(request: OtpVerificationRequest) =
                VerificationGatewayOutcome.NetworkError(isOffline = !online)

            override suspend fun checkVerificationStatus(request: PendingVerificationCheckRequest) =
                VerificationGatewayOutcome.NetworkError(isOffline = !online)

            override suspend fun reportExceptionalDelivery(request: ExceptionalDeliveryRequest): VerificationGatewayOutcome {
                if (!online) {
                    return VerificationGatewayOutcome.NetworkError(isOffline = true)
                }
                if (request.deliveryId == "del_lock_1") {
                    del1CallCount.incrementAndGet()
                    del1Entered.complete(Unit)
                    del1Release.await()
                    return VerificationGatewayOutcome.ExceptionalEscalationRecorded("case_lock_1", 5_000L)
                }
                del2CallCount.incrementAndGet()
                return VerificationGatewayOutcome.ExceptionalEscalationRecorded("case_lock_2", 5_000L)
            }
        }

        val repo = LocalDeliveryVerificationRepository(database = db, gateway = concurrentGateway)
        // Seed both as PENDING_SYNC while offline
        repo.reportExceptionalDelivery("del_lock_1", ExceptionalDeliveryReason.OTHER, null)
        repo.reportExceptionalDelivery("del_lock_2", ExceptionalDeliveryReason.OTHER, null)
        online = true

        // Start manual retry for del_lock_1 which suspends inside gateway while holding del_lock_1 mutex
        val job1 = async { repo.retryExceptionalOutboxForDelivery("del_lock_1") }
        del1Entered.await()

        // Unrelated delivery del_lock_2 must complete immediately even though del_lock_1 is blocked!
        val del2Result = repo.retryExceptionalOutboxForDelivery("del_lock_2")
            as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals(ExceptionalOutboxSyncStatus.SYNCED, del2Result.outboxRecord.syncStatus)
        assertEquals(1, del2CallCount.get())

        // Start competing auto-retry for del_lock_1 while job1 holds the lock
        val job2 = async { repo.retryPendingExceptionalReports() }
        del1Release.complete(Unit)

        val res1 = job1.await() as DeliveryVerificationActionResult.ExceptionalRecorded
        val res2List = job2.await()
        assertEquals(ExceptionalOutboxSyncStatus.SYNCED, res1.outboxRecord.syncStatus)
        assertTrue(res2List.isEmpty()) // job2 saw SYNCED inside lock and skipped duplicate gateway dispatch
        assertEquals(1, del1CallCount.get())
    }

    @Test
    fun `DEC-12 offline connectivity exception prevents duplicates, preserves QR or OTP context without raw secrets, and blocks new offers and DELIVERED even after SYNCED`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db, deliveryId = "del_dec12", orderNumber = "AW-912")
        var now = 110_000L
        val keys = ArrayDeque(listOf("idem_otp_dec12", "evt_exc_dec12", "unused_extra_key"))

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false).apply {
            registerValidOtp("AW-912", "482910")
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { keys.removeFirst() }
        )
        val secondOffer = com.example.data.model.DeliveryOffer(
            offerId = "off_second_dec12",
            orderNumber = "AW-999",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            pickupEtaMinutes = 5,
            estimatedTripMinutes = 10,
            distanceKm = 2.0,
            baseDeliveryFeeCentimes = 1500L,
            estimatedTipCentimes = 300L,
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            itemCount = 1,
            itemSummary = "1x Pizza",
            createdAtMillis = 100_000L,
            expiresAtMillis = 300_000L
        )
        val offerSource = com.example.data.mock.LocalOfferDataSource(
            offers = listOf(secondOffer),
            clock = { now }
        )
        val dispatchRepo = LocalRiderDispatchRepository(
            database = db,
            preferencesManager = PreferencesManager(app),
            offerDataSource = offerSource,
            clock = { now }
        )
        val earningsRepo = LocalRiderEarningsRepository(
            deliveryDao = db.riderDeliveryDao(),
            clock = { now },
            timeZone = TimeZone.getTimeZone("UTC")
        )

        // 1. Offline OTP attempt fails closed into PENDING_SERVER_ACK
        val otpPending = repo.submitOtpVerification("del_dec12", "482910")
        assertTrue(otpPending is DeliveryVerificationActionResult.PendingConfirmation)
        assertTrue((otpPending as DeliveryVerificationActionResult.PendingConfirmation).isOffline)

        // 2. Record offline exception due to CONNECTIVITY_UNAVAILABLE
        now += 2_000L
        val recorded = repo.reportExceptionalDelivery(
            deliveryId = "del_dec12",
            reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            note = "Offline verification failure (OTP)"
        )
        assertTrue(recorded is DeliveryVerificationActionResult.ExceptionalRecorded)
        val outbox = (recorded as DeliveryVerificationActionResult.ExceptionalRecorded).outboxRecord
        assertEquals("evt_exc_dec12", outbox.eventId)
        assertEquals(ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE, outbox.reason)
        assertEquals("Offline verification failure (OTP)", outbox.sanitizedNote)
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, outbox.syncStatus)
        assertEquals(112_000L, outbox.createdAtMillis)
        assertEquals(1, outbox.attemptCount)
        assertEquals(1, gateway.exceptionalCallCount)
        // Confirm raw OTP never leaked into outbox row or verification row
        val outboxEntity = db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_dec12")!!
        val verEntity = db.deliveryVerificationDao().getByDeliveryId("del_dec12")!!
        assertFalse(outboxEntity.toString().contains("482910"))
        assertFalse(verEntity.toString().contains("482910"))

        // 3. Repeated reportExceptionalDelivery while STILL PENDING_SYNC must NOT duplicate, overwrite, or hit gateway
        now += 1_000L
        val duplicatePending = repo.reportExceptionalDelivery(
            deliveryId = "del_dec12",
            reason = ExceptionalDeliveryReason.OTHER,
            note = "Second tap while pending sync"
        )
        assertTrue(duplicatePending is DeliveryVerificationActionResult.DuplicateIgnored)
        assertEquals(1, gateway.exceptionalCallCount)
        val unchangedOutbox = db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_dec12")!!
        assertEquals("evt_exc_dec12", unchangedOutbox.idempotencyKey)
        assertEquals(ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE, unchangedOutbox.reason)
        assertEquals("Offline verification failure (OTP)", unchangedOutbox.sanitizedNote)
        assertEquals(1, unchangedOutbox.attemptCount)

        // 4. DEC-09 + DEC-12 protection while PENDING_SYNC: delivery stays active, blocks new offers & DELIVERED
        assertEquals(RiderAvailability.ON_DELIVERY, dispatchRepo.observeAvailability().first())
        assertNull(dispatchRepo.observePendingOffer().first())
        assertEquals(
            com.example.domain.repository.DispatchActionResult.ActiveDeliveryAlreadyExists,
            dispatchRepo.acceptOffer(secondOffer.offerId)
        )
        assertEquals(
            com.example.domain.repository.AvailabilityChangeResult.ActiveDeliveryInProgress,
            dispatchRepo.setOnline(false)
        )
        assertEquals(
            com.example.domain.repository.DeliveryStageActionResult.VerificationRequired,
            dispatchRepo.advanceDeliveryStage(DeliveryStage.DELIVERED)
        )
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_dec12")?.stage)

        // 5. Reconnect and sync outbox: SYNCED acknowledges ingestion ONLY and MUST NOT complete or release delivery
        now += 10_000L
        gateway.isOnline = true
        val syncResults = repo.retryPendingExceptionalReports()
        assertEquals(1, syncResults.size)
        val syncedOutbox = (syncResults.single() as DeliveryVerificationActionResult.ExceptionalRecorded).outboxRecord
        assertEquals(ExceptionalOutboxSyncStatus.SYNCED, syncedOutbox.syncStatus)
        assertEquals("evt_exc_dec12", syncedOutbox.eventId)
        assertTrue(syncedOutbox.isAwaitingBackendResolution)
        assertEquals(2, gateway.exceptionalCallCount)

        // After SYNCED: delivery is STILL active at ARRIVED_AT_DROPOFF, 0 earnings, new offers STILL blocked, DELIVERED STILL blocked!
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_dec12")?.stage)
        assertEquals(RiderAvailability.ON_DELIVERY, dispatchRepo.observeAvailability().first())
        assertEquals(
            com.example.domain.repository.DispatchActionResult.ActiveDeliveryAlreadyExists,
            dispatchRepo.acceptOffer(secondOffer.offerId)
        )
        assertEquals(
            com.example.domain.repository.DeliveryStageActionResult.VerificationRequired,
            dispatchRepo.advanceDeliveryStage(DeliveryStage.DELIVERED)
        )
        assertEquals(0L, earningsRepo.getEarningsSummary(now).allTime.totalEarningsCentimes)
        assertTrue(db.riderDeliveryDao().observeCompletedDeliveries().first().isEmpty())
    }

    @Test
    fun `DEC-12 unwired backend gateway and unexpected gateway exceptions keep outbox safely PENDING_SYNC without DELIVERED`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db, deliveryId = "del_unwired_dec12", orderNumber = "AW-913")
        seedDropoffDelivery(db, deliveryId = "del_throw_dec12", orderNumber = "AW-914")
        var now = 120_000L

        val unwiredRepo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = UnwiredBackendVerificationGateway(isOnlineProvider = { true }),
            clock = { now },
            idempotencyKeyGenerator = { "evt_unwired_1" }
        )
        val unwiredResult = unwiredRepo.reportExceptionalDelivery(
            deliveryId = "del_unwired_dec12",
            reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            note = "Backend endpoint unwired"
        ) as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, unwiredResult.outboxRecord.syncStatus)
        assertEquals(VerificationFailureReason.SERVER_ERROR, unwiredResult.outboxRecord.lastFailureReason)
        assertNull(unwiredResult.outboxRecord.supportCaseId)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_unwired_dec12")?.stage)

        // Gateway throwing unexpected runtime IO exception must NOT crash or lose outbox event
        val throwingGateway = object : DeliveryVerificationGateway {
            override suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome =
                throw IllegalStateException("Simulated socket reset")

            override suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome =
                throw IllegalStateException("Simulated socket reset")

            override suspend fun checkVerificationStatus(request: PendingVerificationCheckRequest): VerificationGatewayOutcome =
                throw IllegalStateException("Simulated socket reset")

            override suspend fun reportExceptionalDelivery(request: ExceptionalDeliveryRequest): VerificationGatewayOutcome =
                throw IllegalStateException("Simulated socket reset")
        }
        val throwRepo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = throwingGateway,
            clock = { now },
            idempotencyKeyGenerator = { "evt_throw_1" }
        )
        val throwResult = throwRepo.reportExceptionalDelivery(
            deliveryId = "del_throw_dec12",
            reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            note = "Transport exception test"
        ) as DeliveryVerificationActionResult.ExceptionalRecorded
        assertEquals(ExceptionalOutboxSyncStatus.PENDING_SYNC, throwResult.outboxRecord.syncStatus)
        assertEquals(VerificationFailureReason.SERVER_ERROR, throwResult.outboxRecord.lastFailureReason)
        assertEquals(1, throwResult.outboxRecord.attemptCount)

        // Direct exceptional event also prevents bypassing with a new QR/OTP submission
        val bypassQr = throwRepo.submitQrVerification(
            "del_throw_dec12",
            "awideg://delivery-verify?v=1&order=AW-914&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(bypassQr is DeliveryVerificationActionResult.DuplicateIgnored)
    }

    @Test
    fun `RISK-01 offline pending attempt can be safely cancelled preserving attempt counts while switching to OTP`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db, deliveryId = "del_r01_off", orderNumber = "AW-921")
        var now = 80_000L
        var keySeq = 1
        var syncTriggers = 0

        val gateway = NonProductionLocalVerificationGateway(clock = { now }, isOnline = false).apply {
            registerValidQrToken("AW-921", "k9XmP2qR7vL4nW8zB3cF6yT")
            registerValidOtp("AW-921", "482910")
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = gateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_r01_off_${keySeq++}" },
            onOutboxPendingSync = { syncTriggers++ }
        )

        val first = repo.submitQrVerification(
            "del_r01_off",
            "awideg://delivery-verify?v=1&order=AW-921&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(first is DeliveryVerificationActionResult.PendingConfirmation)
        val pending = (first as DeliveryVerificationActionResult.PendingConfirmation).record
        assertEquals(VerificationFailureReason.NETWORK_UNAVAILABLE, pending.failureReason)
        assertEquals(1, pending.attemptCount)

        // Safe explicit cancellation returns null (no conflict) and preserves attempt count.
        val cancelResult = repo.cancelOfflinePendingAttempt("del_r01_off")
        assertNull(cancelResult)
        val storedAfterCancel = db.deliveryVerificationDao().getByDeliveryId("del_r01_off")
        assertNotNull(storedAfterCancel)
        assertEquals(DeliveryVerificationStatus.REJECTED, storedAfterCancel!!.status)
        assertEquals(VerificationFailureReason.NETWORK_UNAVAILABLE, storedAfterCancel.failureReason)
        assertEquals(1, storedAfterCancel.attemptCount)

        // Now OTP can be submitted online and transitions cleanly using a fresh key.
        gateway.isOnline = true
        val otpResult = repo.submitOtpVerification("del_r01_off", "482910")
        assertTrue(otpResult is DeliveryVerificationActionResult.Verified)
        assertEquals(2, (otpResult as DeliveryVerificationActionResult.Verified).record.attemptCount)
        assertEquals(0, syncTriggers)
    }

    @Test
    fun `RISK-01 server-ambiguous pending attempt blocks cancellation and preserves idempotencyKey`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db, deliveryId = "del_r01_srv", orderNumber = "AW-922")
        val now = 90_000L
        var keySeq = 1

        val serverErrorGateway = object : DeliveryVerificationGateway {
            override suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome =
                VerificationGatewayOutcome.NetworkError(isOffline = false, retryable = true)

            override suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome =
                VerificationGatewayOutcome.NetworkError(isOffline = false, retryable = true)

            override suspend fun checkVerificationStatus(request: PendingVerificationCheckRequest): VerificationGatewayOutcome =
                VerificationGatewayOutcome.PendingOnServer()

            override suspend fun reportExceptionalDelivery(request: ExceptionalDeliveryRequest): VerificationGatewayOutcome =
                VerificationGatewayOutcome.NetworkError(isOffline = false, retryable = true)
        }
        val repo = LocalDeliveryVerificationRepository(
            database = db,
            gateway = serverErrorGateway,
            clock = { now },
            idempotencyKeyGenerator = { "idem_r01_srv_${keySeq++}" }
        )

        val first = repo.submitQrVerification(
            "del_r01_srv",
            "awideg://delivery-verify?v=1&order=AW-922&token=k9XmP2qR7vL4nW8zB3cF6yT"
        )
        assertTrue(first is DeliveryVerificationActionResult.PendingConfirmation)
        val pending = (first as DeliveryVerificationActionResult.PendingConfirmation).record
        assertEquals(VerificationFailureReason.SERVER_ERROR, pending.failureReason)
        assertEquals("idem_r01_srv_1", pending.idempotencyKey)

        // Explicit cancellation MUST fail closed for server-ambiguous attempts.
        val cancelResult = repo.cancelOfflinePendingAttempt("del_r01_srv")
        assertTrue(cancelResult is DeliveryVerificationActionResult.PendingAttemptConflict)
        val stored = db.deliveryVerificationDao().getByDeliveryId("del_r01_srv")
        assertEquals(DeliveryVerificationStatus.PENDING_SERVER_ACK, stored?.status)
        assertEquals("idem_r01_srv_1", stored?.idempotencyKey)
    }
    @Test
    fun `exceptional outbox becomes DELIVERED only after authoritative server resolution`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        val baseGateway = NonProductionLocalVerificationGateway(isOnline = true)
        val gateway = object : DeliveryVerificationGateway by baseGateway {
            override suspend fun getExceptionalResolution(deliveryId: String) =
                ExceptionalResolutionOutcome.Resolved("DELIVERED", 55_000L)
        }
        val repo = LocalDeliveryVerificationRepository(database = db, gateway = gateway)

        val reported = repo.reportExceptionalDelivery(
            "del_ver_1",
            ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
            "Customer did not answer"
        )
        assertTrue(reported is DeliveryVerificationActionResult.ExceptionalRecorded)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)

        assertTrue(repo.reconcileExceptionalResolution("del_ver_1"))
        val resolved = db.riderDeliveryDao().getDeliveryById("del_ver_1")
        assertEquals(DeliveryStage.DELIVERED, resolved?.stage)
        assertEquals(55_000L, resolved?.completedAtMillis)
        assertNotNull(db.exceptionalDeliveryOutboxDao().getByDeliveryId("del_ver_1"))
    }

    @Test
    fun `exceptional outbox remains active when server has not resolved the case`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        seedDropoffDelivery(db)
        val baseGateway = NonProductionLocalVerificationGateway(isOnline = true)
        val gateway = object : DeliveryVerificationGateway by baseGateway {
            override suspend fun getExceptionalResolution(deliveryId: String) =
                ExceptionalResolutionOutcome.Pending
        }
        val repo = LocalDeliveryVerificationRepository(database = db, gateway = gateway)
        repo.reportExceptionalDelivery(
            "del_ver_1",
            ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
            null
        )

        assertFalse(repo.reconcileExceptionalResolution("del_ver_1"))
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, db.riderDeliveryDao().getDeliveryById("del_ver_1")?.stage)
        assertTrue(db.riderDeliveryDao().observeCompletedDeliveries().first().isEmpty())
    }

}
