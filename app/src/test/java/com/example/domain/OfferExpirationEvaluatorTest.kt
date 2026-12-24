package com.example.domain

import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfferExpirationEvaluatorTest {

    private val point = LocationPoint(
        label = "Test Point",
        address = "Casablanca",
        latitude = 33.5731,
        longitude = -7.5898,
        contactName = "Karim"
    )

    private fun offerWithTimes(createdAtMillis: Long, expiresAtMillis: Long) = DeliveryOffer(
        offerId = "offer-1",
        orderNumber = "AW-1001",
        pickupLocation = point,
        dropoffLocation = point,
        pickupEtaMinutes = 5,
        estimatedTripMinutes = 12,
        distanceKm = 2.4,
        baseDeliveryFeeCentimes = 1500L,
        estimatedTipCentimes = 0L,
        paymentType = DeliveryPaymentType.PREPAID,
        expectedCodCentimes = 0L,
        itemCount = 1,
        itemSummary = "1x Couscous",
        createdAtMillis = createdAtMillis,
        expiresAtMillis = expiresAtMillis
    )

    @Test
    fun beforeExpiration_returnsValidWithRemainingMillis() {
        val offer = offerWithTimes(createdAtMillis = 10_000L, expiresAtMillis = 40_000L)

        val resultAtStart = OfferExpirationEvaluator.evaluate(offer, nowMillis = 10_000L)
        assertEquals(OfferValidityStatus.VALID, resultAtStart.status)
        assertTrue(resultAtStart.isValid)
        assertFalse(resultAtStart.isExpired)
        assertFalse(resultAtStart.isInvalid)
        assertEquals(30_000L, resultAtStart.remainingMillis)

        val resultJustBefore = OfferExpirationEvaluator.evaluate(offer, nowMillis = 39_999L)
        assertEquals(OfferValidityStatus.VALID, resultJustBefore.status)
        assertTrue(resultJustBefore.isValid)
        assertEquals(1L, resultJustBefore.remainingMillis)
        assertFalse(OfferExpirationEvaluator.isExpired(offer.expiresAtMillis, nowMillis = 39_999L))
    }

    @Test
    fun exactlyAtExpiration_returnsExpiredWithZeroRemaining() {
        val offer = offerWithTimes(createdAtMillis = 10_000L, expiresAtMillis = 40_000L)

        val result = OfferExpirationEvaluator.evaluate(offer, nowMillis = 40_000L)
        assertEquals(OfferValidityStatus.EXPIRED, result.status)
        assertFalse(result.isValid)
        assertTrue(result.isExpired)
        assertFalse(result.isInvalid)
        assertEquals(0L, result.remainingMillis)
        assertTrue(OfferExpirationEvaluator.isExpired(offer.expiresAtMillis, nowMillis = 40_000L))
    }

    @Test
    fun afterExpiration_returnsExpiredWithZeroRemaining() {
        val offer = offerWithTimes(createdAtMillis = 10_000L, expiresAtMillis = 40_000L)

        val result = OfferExpirationEvaluator.evaluate(offer, nowMillis = 55_000L)
        assertEquals(OfferValidityStatus.EXPIRED, result.status)
        assertTrue(result.isExpired)
        assertEquals(0L, result.remainingMillis)
        assertTrue(OfferExpirationEvaluator.isExpired(offer.expiresAtMillis, nowMillis = 55_000L))
    }

    @Test
    fun invalidTimestamps_returnInvalidStatus() {
        // expiresAtMillis == createdAtMillis
        val zeroDuration = offerWithTimes(createdAtMillis = 10_000L, expiresAtMillis = 10_000L)
        val zeroResult = OfferExpirationEvaluator.evaluate(zeroDuration, nowMillis = 10_000L)
        assertEquals(OfferValidityStatus.INVALID, zeroResult.status)
        assertTrue(zeroResult.isInvalid)
        assertEquals(0L, zeroResult.remainingMillis)

        // expiresAtMillis < createdAtMillis
        val inverted = offerWithTimes(createdAtMillis = 20_000L, expiresAtMillis = 10_000L)
        val invertedResult = OfferExpirationEvaluator.evaluate(inverted, nowMillis = 15_000L)
        assertEquals(OfferValidityStatus.INVALID, invertedResult.status)

        // Negative createdAtMillis
        val negativeCreated = offerWithTimes(createdAtMillis = -1L, expiresAtMillis = 30_000L)
        assertEquals(
            OfferValidityStatus.INVALID,
            OfferExpirationEvaluator.evaluate(negativeCreated, nowMillis = 10_000L).status
        )

        // Zero or negative expiresAtMillis
        val zeroExpires = offerWithTimes(createdAtMillis = 0L, expiresAtMillis = 0L)
        assertEquals(
            OfferValidityStatus.INVALID,
            OfferExpirationEvaluator.evaluate(zeroExpires, nowMillis = 0L).status
        )

        // Negative nowMillis
        val validOffer = offerWithTimes(createdAtMillis = 1_000L, expiresAtMillis = 31_000L)
        assertEquals(
            OfferValidityStatus.INVALID,
            OfferExpirationEvaluator.evaluate(validOffer, nowMillis = -5L).status
        )

        // Evaluation before offer creation timestamp
        assertEquals(
            OfferValidityStatus.INVALID,
            OfferExpirationEvaluator.evaluate(validOffer, nowMillis = 500L).status
        )

        // Direct isExpired checks on invalid values
        assertTrue(OfferExpirationEvaluator.isExpired(expiresAtMillis = 0L, nowMillis = 100L))
        assertTrue(OfferExpirationEvaluator.isExpired(expiresAtMillis = 30_000L, nowMillis = -1L))
    }
}
