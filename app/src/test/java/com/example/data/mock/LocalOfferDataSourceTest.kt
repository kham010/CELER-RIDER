package com.example.data.mock

import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.LocationPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalOfferDataSourceTest {

    private val point = LocationPoint(
        label = "[Local Sim] Point",
        address = "Casablanca",
        latitude = 33.5731,
        longitude = -7.5898,
        contactName = "Sim Contact"
    )

    private fun makeOffer(
        id: String,
        createdAtMillis: Long,
        expiresAtMillis: Long
    ) = DeliveryOffer(
        offerId = id,
        orderNumber = "SIM-$id",
        pickupLocation = point,
        dropoffLocation = point,
        pickupEtaMinutes = 4,
        estimatedTripMinutes = 10,
        distanceKm = 2.0,
        baseDeliveryFeeCentimes = 1500L,
        estimatedTipCentimes = 200L,
        paymentType = DeliveryPaymentType.PREPAID,
        expectedCodCentimes = 0L,
        itemCount = 1,
        itemSummary = "1x Sim Item",
        createdAtMillis = createdAtMillis,
        expiresAtMillis = expiresAtMillis
    )

    @Test
    fun sequentialOffers_andDeclineAdvancesUntilExhausted() = runBlocking {
        var now = 5_000L
        val offer1 = makeOffer("o1", createdAtMillis = 1_000L, expiresAtMillis = 20_000L)
        val offer2 = makeOffer("o2", createdAtMillis = 1_000L, expiresAtMillis = 30_000L)
        val source = LocalOfferDataSource(listOf(offer1, offer2), clock = { now })

        assertEquals(offer1, source.pendingOffer.first())
        assertFalse(source.declineOffer("wrong-id"))
        assertEquals(offer1, source.pendingOffer.first())

        assertTrue(source.declineOffer("o1"))
        assertEquals(offer2, source.pendingOffer.first())

        assertTrue(source.declineOffer("o2"))
        assertNull(source.pendingOffer.first())
        assertFalse(source.declineOffer("o2"))
    }

    @Test
    fun expirationAdvancesAtExactBoundaryAndRejectsPrematureExpiration() = runBlocking {
        var now = 10_000L
        val offer1 = makeOffer("o1", createdAtMillis = 1_000L, expiresAtMillis = 15_000L)
        val offer2 = makeOffer("o2", createdAtMillis = 1_000L, expiresAtMillis = 40_000L)
        val source = LocalOfferDataSource(listOf(offer1, offer2), clock = { now })

        // Just before expiration: valid, expireOffer does not advance
        now = 14_999L
        assertFalse(source.expireOffer("o1"))
        assertEquals(offer1, source.pendingOffer.first())

        // Exact expiration boundary: now == expiresAtMillis -> expires and advances to offer2
        now = 15_000L
        assertTrue(source.expireOffer("o1"))
        assertEquals(offer2, source.pendingOffer.first())

        // Acceptance at or past expiration rejects and advances
        now = 40_000L
        val acceptExpired = source.acceptOffer("o2")
        assertTrue(acceptExpired is LocalOfferAcceptResult.Expired)
        assertNull(source.pendingOffer.first())
    }

    @Test
    fun invalidOffersAreRejectedAndSkipped() = runBlocking {
        var now = 5_000L
        val invalidZeroDuration = makeOffer("bad1", createdAtMillis = 1_000L, expiresAtMillis = 1_000L)
        val invalidInverted = makeOffer("bad2", createdAtMillis = 9_000L, expiresAtMillis = 5_000L)
        val validOffer = makeOffer("good1", createdAtMillis = 1_000L, expiresAtMillis = 25_000L)

        val source = LocalOfferDataSource(
            offers = listOf(invalidZeroDuration, invalidInverted, validOffer),
            clock = { now }
        )

        assertEquals(validOffer, source.pendingOffer.first())
        assertTrue(source.acceptOffer("bad1") is LocalOfferAcceptResult.NotFound)

        // Clock moves before validOffer creation -> invalidated at acceptance time
        now = 500L
        val invalidClockResult = source.acceptOffer("good1")
        assertTrue(invalidClockResult is LocalOfferAcceptResult.Invalid)
        assertNull(source.pendingOffer.first())
    }

    @Test
    fun acceptOffer_beforeExpirationReturnsAcceptedAndAdvancesSequence() = runBlocking {
        var now = 5_000L
        val offer1 = makeOffer("o1", createdAtMillis = 1_000L, expiresAtMillis = 20_000L)
        val offer2 = makeOffer("o2", createdAtMillis = 1_000L, expiresAtMillis = 30_000L)
        val source = LocalOfferDataSource(listOf(offer1, offer2), clock = { now })

        val result = source.acceptOffer("o1")
        assertTrue(result is LocalOfferAcceptResult.Accepted)
        assertEquals(offer1, (result as LocalOfferAcceptResult.Accepted).offer)
        assertEquals(offer2, source.pendingOffer.first())
    }
}
