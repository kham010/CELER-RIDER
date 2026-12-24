package com.example.dispatch

import com.example.data.dispatch.mapDispatchErrorText
import com.example.data.dispatch.mapDispatchThrowable
import com.example.data.dispatch.parseActiveDeliverySnapshot
import com.example.data.dispatch.parseNullableActiveDeliverySnapshot
import com.example.data.dispatch.parseNullableOfferSnapshot
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.domain.dispatch.DispatchError
import com.example.i18n.AppLanguage
import com.example.i18n.dispatchStringsFor
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseDispatchDtoAndErrorTest {

    @Test
    fun `parses valid COD offer JSON keeping money in Long centimes and handling null contacts`() {
        val raw = """
            {
              "offerId": "11111111-1111-1111-1111-111111111111",
              "orderNumber": "AWD-9001",
              "pickup": {
                "label": "Bakery Atlas",
                "address": "12 Rue Mohammed V",
                "latitude": 33.5731,
                "longitude": -7.5898,
                "contactName": "Atlas Desk",
                "contactPhone": null
              },
              "dropoff": {
                "label": "Maarif",
                "address": "Near Blvd Bir Anzarane",
                "latitude": 33.5812,
                "longitude": -7.6321,
                "contactName": null,
                "contactPhone": null
              },
              "pickupEtaMinutes": 6,
              "estimatedTripMinutes": 14,
              "distanceKm": 3.4,
              "paymentType": "CASH_ON_DELIVERY",
              "expectedCodCentimes": 14550,
              "baseDeliveryFeeCentimes": 1800,
              "estimatedTipCentimes": 500,
              "itemCount": 2,
              "itemSummary": "2x Box",
              "deliveryNotes": "Ring twice",
              "expiresAtMillis": 1700000180000,
              "serverNowMillis": 1700000000000,
              "unknownExtraField": "ignored"
            }
        """.trimIndent()

        val snapshot = parseNullableOfferSnapshot(raw)
        assertNotNull(snapshot)
        snapshot!!

        assertEquals("11111111-1111-1111-1111-111111111111", snapshot.offer.offerId)
        assertEquals("AWD-9001", snapshot.offer.orderNumber)
        assertEquals(DeliveryPaymentType.CASH_ON_DELIVERY, snapshot.offer.paymentType)
        assertEquals(14550L, snapshot.offer.expectedCodCentimes)
        assertEquals(1800L, snapshot.offer.baseDeliveryFeeCentimes)
        assertEquals(500L, snapshot.offer.estimatedTipCentimes)
        assertEquals("", snapshot.offer.dropoffLocation.contactName)
        assertNull(snapshot.offer.dropoffLocation.contactPhone)
        assertEquals(1700000000000L, snapshot.serverNowMillis)
        assertEquals(1700000000000L, snapshot.offer.createdAtMillis)
        assertEquals(1700000180000L, snapshot.offer.expiresAtMillis)
    }

    @Test
    fun `parses null offer and null active delivery safely`() {
        assertNull(parseNullableOfferSnapshot("null"))
        assertNull(parseNullableOfferSnapshot("   "))
        assertNull(parseNullableActiveDeliverySnapshot("null"))
        assertNull(parseNullableActiveDeliverySnapshot(""))
    }

    @Test
    fun `parses prepaid active delivery JSON with nullable stage timestamps and zeroes COD`() {
        val raw = """
            {
              "deliveryId": "22222222-2222-2222-2222-222222222222",
              "orderId": "33333333-3333-3333-3333-333333333333",
              "orderNumber": "AWD-9002",
              "stage": "EN_ROUTE_TO_PICKUP",
              "pickup": {
                "label": "Store",
                "address": "Addr 1",
                "latitude": 33.5,
                "longitude": -7.5,
                "contactName": "Merchant",
                "contactPhone": "+212600000001"
              },
              "dropoff": {
                "label": "Client",
                "address": "Addr 2",
                "latitude": 33.6,
                "longitude": -7.6,
                "contactName": "Salma",
                "contactPhone": "+212600000002"
              },
              "paymentType": "PREPAID",
              "expectedCodCentimes": 9999,
              "baseDeliveryFeeCentimes": 2200,
              "tipCentimes": 300,
              "distanceKm": 4.2,
              "itemCount": 1,
              "itemSummary": "1x Parcel",
              "deliveryNotes": null,
              "acceptedAtMillis": 1700000010000,
              "arrivedAtPickupAtMillis": null,
              "pickedUpAtMillis": null,
              "arrivedAtDropoffAtMillis": null,
              "serverNowMillis": 1700000020000
            }
        """.trimIndent()

        val snapshot = parseActiveDeliverySnapshot(raw)
        assertEquals("22222222-2222-2222-2222-222222222222", snapshot.delivery.deliveryId)
        assertEquals("33333333-3333-3333-3333-333333333333", snapshot.orderId)
        assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, snapshot.delivery.stage)
        assertEquals(DeliveryPaymentType.PREPAID, snapshot.delivery.paymentType)
        assertEquals(0L, snapshot.delivery.expectedCodCentimes)
        assertEquals(0L, snapshot.delivery.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.NOT_APPLICABLE, snapshot.delivery.codCollectionStatus)
        assertEquals(2200L, snapshot.delivery.baseDeliveryFeeCentimes)
        assertEquals(300L, snapshot.delivery.tipCentimes)
        assertEquals(4.2, snapshot.distanceKm, 0.0001)
        assertNull(snapshot.delivery.arrivedAtPickupAtMillis)
        assertNull(snapshot.delivery.pickedUpAtMillis)
        assertNull(snapshot.delivery.arrivedAtDropoffAtMillis)
    }

    @Test
    fun `maps every documented server error string and unknown or network errors`() {
        assertEquals(DispatchError.UNAUTHENTICATED, mapDispatchErrorText("unauthenticated"))
        assertEquals(DispatchError.RIDER_NOT_ACTIVE, mapDispatchErrorText("ERROR: rider_not_active"))
        assertEquals(DispatchError.OFFER_NOT_FOUND, mapDispatchErrorText("offer_not_found"))
        assertEquals(DispatchError.OFFER_NOT_PENDING, mapDispatchErrorText("offer_not_pending"))
        assertEquals(DispatchError.OFFER_EXPIRED, mapDispatchErrorText("offer_expired"))
        assertEquals(
            DispatchError.ALREADY_HAS_ACTIVE_DELIVERY,
            mapDispatchErrorText("already_has_active_delivery")
        )
        assertEquals(DispatchError.ORDER_UNAVAILABLE, mapDispatchErrorText("order_unavailable"))
        assertEquals(DispatchError.DELIVERY_NOT_FOUND, mapDispatchErrorText("delivery_not_found"))
        assertEquals(DispatchError.INVALID_TRANSITION, mapDispatchErrorText("invalid_transition"))
        assertEquals(DispatchError.NETWORK, mapDispatchErrorText("Unable to resolve host"))
        assertEquals(DispatchError.UNKNOWN, mapDispatchErrorText("something_completely_new"))
        assertEquals(DispatchError.NETWORK, mapDispatchThrowable(IOException("reset")))
    }

    @Test
    fun `dispatch strings are non-blank in EN AR and FR`() {
        AppLanguage.entries.forEach { lang ->
            val s = dispatchStringsFor(lang)
            val all = listOf(
                s.offerExpired,
                s.offerNotPending,
                s.orderUnavailable,
                s.offerNotFound,
                s.riderNotActive,
                s.unauthenticated,
                s.alreadyHasActiveDelivery,
                s.deliveryNotFound,
                s.invalidTransition,
                s.stageUpdateRetry,
                s.deliveryNoLongerActive,
                s.networkError,
                s.genericError
            )
            all.forEach { text ->
                assertTrue("Blank dispatch string for $lang", text.isNotBlank())
            }
        }
        assertEquals(
            "This delivery is no longer active",
            dispatchStringsFor(AppLanguage.EN).deliveryNoLongerActive
        )
    }
}
