package com.example.domain.verification

import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryQrPayloadParserAndOtpTest {

    private val point = LocationPoint(
        label = "Test Point",
        address = "1 Rue Atlas",
        latitude = 33.59,
        longitude = -7.62,
        contactName = "Amina"
    )

    private fun activeDelivery(
        deliveryId: String = "del_100",
        orderNumber: String = "AW-450"
    ) = ActiveDelivery(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        stage = DeliveryStage.ARRIVED_AT_DROPOFF,
        pickupLocation = point,
        dropoffLocation = point,
        paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes = 12000L,
        baseDeliveryFeeCentimes = 1600L,
        tipCentimes = 400L,
        itemCount = 2,
        itemSummary = "2x Tajine",
        acceptedAtMillis = 1_000L,
        arrivedAtPickupAtMillis = 2_000L,
        pickedUpAtMillis = 3_000L,
        arrivedAtDropoffAtMillis = 4_000L
    )

    @Test
    fun parseAndBind_acceptsValidUriAndJsonPayloadsBoundToActiveOrder() {
        val delivery = activeDelivery()
        val token = "k9XmP2qR7vL4nW8zB3cF6yT"

        val uriResult = DeliveryQrPayloadParser.parseAndBind(
            rawPayload = "awideg://delivery-verify?v=1&order=%23AW-450&delivery=del_100&token=$token&exp=999999999",
            activeDelivery = delivery
        )
        assertTrue(uriResult is QrParseResult.Valid)
        val uriPayload = (uriResult as QrParseResult.Valid).payload
        assertEquals(1, uriPayload.version)
        assertEquals("#AW-450", uriPayload.orderNumber)
        assertEquals("del_100", uriPayload.deliveryId)
        assertEquals(token, uriPayload.token)
        assertEquals(999999999L, uriPayload.expiresAtMillis)

        val jsonResult = DeliveryQrPayloadParser.parseAndBind(
            rawPayload = """{"v":1,"type":"awideg_delivery_proof","orderNumber":"AW-450","deliveryId":"del_100","token":"$token"}""",
            activeDelivery = delivery
        )
        assertTrue(jsonResult is QrParseResult.Valid)
        assertEquals(token, (jsonResult as QrParseResult.Valid).payload.token)
    }

    @Test
    fun parseAndBind_rejectsPlainOrderIdShortPredictableAndUnsupportedPayloads() {
        val delivery = activeDelivery()

        // Plain order ID must NEVER be trusted as proof of delivery
        val plainOrder = DeliveryQrPayloadParser.parseAndBind("AW-450", delivery)
        assertTrue(plainOrder is QrParseResult.MalformedOrUnsupported)

        // Unsupported external URL
        val externalUrl = DeliveryQrPayloadParser.parseAndBind(
            "https://example.com/delivery-verify?v=1&order=AW-450&token=k9XmP2qR7vL4nW8zB3cF6yT",
            delivery
        )
        assertEquals(
            QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR),
            externalUrl
        )

        // Unsupported version
        val unsupportedVersion = DeliveryQrPayloadParser.parseAndBind(
            "awideg://delivery-verify?v=2&order=AW-450&token=k9XmP2qR7vL4nW8zB3cF6yT",
            delivery
        )
        assertEquals(
            QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR),
            unsupportedVersion
        )

        // Short token
        val shortToken = DeliveryQrPayloadParser.parseAndBind(
            "awideg://delivery-verify?v=1&order=AW-450&token=short123",
            delivery
        )
        assertTrue(shortToken is QrParseResult.MalformedOrUnsupported)

        // Sequential / predictable token
        val sequentialToken = DeliveryQrPayloadParser.parseAndBind(
            "awideg://delivery-verify?v=1&order=AW-450&token=abcdefghijklmnopqrstuv",
            delivery
        )
        assertTrue(sequentialToken is QrParseResult.MalformedOrUnsupported)

        // Token echoing order number or low entropy
        val repeatedToken = DeliveryQrPayloadParser.parseAndBind(
            "awideg://delivery-verify?v=1&order=AW-450&token=aaaaaaaaaaaaaaaaaaaaaa",
            delivery
        )
        assertTrue(repeatedToken is QrParseResult.MalformedOrUnsupported)

        // Malformed JSON
        val brokenJson = DeliveryQrPayloadParser.parseAndBind(
            """{"v":1,"type":"awideg_delivery_proof","orderNumber":"AW-450","token":""",
            delivery
        )
        assertTrue(brokenJson is QrParseResult.MalformedOrUnsupported)
    }

    @Test
    fun parseAndBind_rejectsWrongOrderOrWrongDeliveryId() {
        val delivery = activeDelivery(deliveryId = "del_100", orderNumber = "AW-450")
        val token = "k9XmP2qR7vL4nW8zB3cF6yT"

        val wrongOrder = DeliveryQrPayloadParser.parseAndBind(
            "awideg://delivery-verify?v=1&order=AW-999&delivery=del_100&token=$token",
            delivery
        )
        assertTrue(wrongOrder is QrParseResult.WrongOrder)
        assertEquals("AW-999", (wrongOrder as QrParseResult.WrongOrder).scannedOrderNumber)

        val wrongDeliveryId = DeliveryQrPayloadParser.parseAndBind(
            """{"v":1,"type":"awideg_delivery_proof","orderNumber":"AW-450","deliveryId":"del_other","token":"$token"}""",
            delivery
        )
        assertTrue(wrongDeliveryId is QrParseResult.WrongOrder)
    }

    @Test
    fun otpValidator_andSha256Fingerprint_behaveCorrectlyWithoutExposingSecrets() {
        assertEquals(OtpInputValidation.Valid("482910"), DeliveryOtpValidator.validate(" 482-910 "))
        assertEquals(OtpInputValidation.Valid("AB12CD"), DeliveryOtpValidator.validate("AB12 CD"))
        assertEquals(OtpInputValidation.InvalidFormat, DeliveryOtpValidator.validate("12"))
        assertEquals(OtpInputValidation.InvalidFormat, DeliveryOtpValidator.validate("123456789"))
        assertEquals(OtpInputValidation.InvalidFormat, DeliveryOtpValidator.validate("12#45!"))

        val rawToken = "k9XmP2qR7vL4nW8zB3cF6yT"
        val digest = VerificationFingerprint.sha256Hex(rawToken)
        assertEquals(64, digest.length)
        assertFalse(digest.contains(rawToken))
    }
}
