package com.example.demo

import com.example.data.demo.DemoModeController
import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryStage
import com.example.domain.OfferExpirationEvaluator
import com.example.domain.verification.DeliveryOtpValidator
import com.example.domain.verification.DeliveryQrPayloadParser
import com.example.domain.verification.OtpInputValidation
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.QrParseResult
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.VerificationGatewayOutcome
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoModeControllerTest {

    @Test
    fun demoModeOff_returnsEmptyOffers_andUsesUnwiredGateway() = runBlocking {
        val now = 1_000_000L
        val offers = DemoModeController.createOffersForOnlineIdle(
            nowMillis = now,
            demoEnabled = false
        )
        assertTrue(offers.isEmpty())

        val gateway = DemoModeController.createSwitchableGateway(
            isOnlineProvider = { true },
            isDemoEnabledProvider = { false },
            clock = { now }
        )
        val creds = DemoModeController.credentialsForDelivery("del_off_1", "SIM-101")

        val qrOutcome = gateway.verifyQr(
            QrVerificationRequest(
                deliveryId = creds.deliveryId,
                orderNumber = creds.orderNumber,
                parsedToken = creds.qrToken,
                idempotencyKey = "idem_qr_off_1",
                requestedAtMillis = now
            )
        )
        val otpOutcome = gateway.verifyOtp(
            OtpVerificationRequest(
                deliveryId = creds.deliveryId,
                orderNumber = creds.orderNumber,
                otpCode = creds.otpCode,
                idempotencyKey = "idem_otp_off_1",
                requestedAtMillis = now
            )
        )

        assertTrue(qrOutcome is VerificationGatewayOutcome.NetworkError)
        assertTrue(otpOutcome is VerificationGatewayOutcome.NetworkError)
    }

    @Test
    fun demoModeOn_returnsNonExpiredOffersWithThreeMinuteTtl() {
        val now = 2_000_000L
        val expectedTtlMs = 3L * 60_000L

        val offers = DemoModeController.createOffersForOnlineIdle(
            nowMillis = now,
            demoEnabled = true
        )

        assertEquals(2, offers.size)
        offers.forEach { offer ->
            assertEquals(now, offer.createdAtMillis)
            assertEquals(now + expectedTtlMs, offer.expiresAtMillis)
            val evaluation = OfferExpirationEvaluator.evaluate(offer, now)
            assertTrue(evaluation.isValid)
            assertEquals(expectedTtlMs, evaluation.remainingMillis)
        }
    }

    @Test
    fun demoModeOn_credentialsAreValid_andReuseOrderNumberWithFreshToken() = runBlocking {
        val now = 3_000_000L
        val offer = DemoModeController.createOffersForOnlineIdle(now, demoEnabled = true).first()
        val firstDelivery = ActiveDelivery(
            deliveryId = "del_demo_1",
            orderNumber = offer.orderNumber,
            stage = DeliveryStage.ARRIVED_AT_DROPOFF,
            pickupLocation = offer.pickupLocation,
            dropoffLocation = offer.dropoffLocation,
            paymentType = offer.paymentType,
            expectedCodCentimes = offer.expectedCodCentimes,
            baseDeliveryFeeCentimes = offer.baseDeliveryFeeCentimes,
            tipCentimes = offer.estimatedTipCentimes,
            itemCount = offer.itemCount,
            itemSummary = offer.itemSummary,
            deliveryNotes = offer.deliveryNotes,
            acceptedAtMillis = now - 60_000L
        )
        val firstCreds = DemoModeController.credentialsForDelivery(
            deliveryId = firstDelivery.deliveryId,
            orderNumber = firstDelivery.orderNumber
        )

        val qrParse = DeliveryQrPayloadParser.parseAndBind(firstCreds.qrPayloadUri, firstDelivery)
        assertTrue(qrParse is QrParseResult.Valid)
        val otpValidation = DeliveryOtpValidator.validate(firstCreds.otpCode)
        assertTrue(otpValidation is OtpInputValidation.Valid)

        val gateway = DemoModeController.createSwitchableGateway(
            isOnlineProvider = { true },
            isDemoEnabledProvider = { true },
            clock = { now }
        )

        val firstQrOutcome = gateway.verifyQr(
            QrVerificationRequest(
                deliveryId = firstCreds.deliveryId,
                orderNumber = firstCreds.orderNumber,
                parsedToken = firstCreds.qrToken,
                idempotencyKey = "idem_qr_1",
                requestedAtMillis = now
            )
        )
        assertTrue(firstQrOutcome is VerificationGatewayOutcome.Verified)

        val firstOtpOutcome = gateway.verifyOtp(
            OtpVerificationRequest(
                deliveryId = firstCreds.deliveryId,
                orderNumber = firstCreds.orderNumber,
                otpCode = firstCreds.otpCode,
                idempotencyKey = "idem_otp_1",
                requestedAtMillis = now
            )
        )
        assertTrue(firstOtpOutcome is VerificationGatewayOutcome.Verified)

        val secondCreds = DemoModeController.credentialsForDelivery(
            deliveryId = "del_demo_2",
            orderNumber = firstDelivery.orderNumber
        )
        assertNotEquals(firstCreds.qrToken, secondCreds.qrToken)

        val secondQrOutcome = gateway.verifyQr(
            QrVerificationRequest(
                deliveryId = secondCreds.deliveryId,
                orderNumber = secondCreds.orderNumber,
                parsedToken = secondCreds.qrToken,
                idempotencyKey = "idem_qr_2",
                requestedAtMillis = now + 1_000L
            )
        )
        assertTrue(secondQrOutcome is VerificationGatewayOutcome.Verified)
    }

    @Test
    fun disablingDemoMode_restoresUnwiredGatewayBehavior() = runBlocking {
        val now = 4_000_000L
        var demoEnabled = true
        val gateway = DemoModeController.createSwitchableGateway(
            isOnlineProvider = { true },
            isDemoEnabledProvider = { demoEnabled },
            clock = { now }
        )
        val creds = DemoModeController.credentialsForDelivery("del_toggle_1", "SIM-101")

        val whileEnabled = gateway.verifyOtp(
            OtpVerificationRequest(
                deliveryId = creds.deliveryId,
                orderNumber = creds.orderNumber,
                otpCode = creds.otpCode,
                idempotencyKey = "idem_toggle_on",
                requestedAtMillis = now
            )
        )
        assertTrue(whileEnabled is VerificationGatewayOutcome.Verified)

        demoEnabled = false
        val whileDisabled = gateway.verifyOtp(
            OtpVerificationRequest(
                deliveryId = creds.deliveryId,
                orderNumber = creds.orderNumber,
                otpCode = creds.otpCode,
                idempotencyKey = "idem_toggle_off",
                requestedAtMillis = now + 1_000L
            )
        )
        assertTrue(whileDisabled is VerificationGatewayOutcome.NetworkError)
    }
}
