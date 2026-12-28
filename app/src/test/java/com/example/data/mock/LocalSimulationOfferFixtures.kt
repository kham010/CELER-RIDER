package com.example.data.mock

import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.LocationPoint

/** Test-only offer builder. Never compiled into the application APK. */
data class LocalSimulationOfferSpec(
    val offerId: String,
    val orderNumber: String,
    val pickupLocation: LocationPoint,
    val dropoffLocation: LocationPoint,
    val pickupEtaMinutes: Int,
    val estimatedTripMinutes: Int,
    val distanceKm: Double,
    val baseDeliveryFeeCentimes: Long,
    val estimatedTipCentimes: Long,
    val paymentType: DeliveryPaymentType,
    val expectedCodCentimes: Long,
    val itemCount: Int,
    val itemSummary: String,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val deliveryNotes: String? = null
) {
    fun toDeliveryOffer() = DeliveryOffer(
        offerId = offerId,
        orderNumber = orderNumber,
        pickupLocation = pickupLocation,
        dropoffLocation = dropoffLocation,
        pickupEtaMinutes = pickupEtaMinutes,
        estimatedTripMinutes = estimatedTripMinutes,
        distanceKm = distanceKm,
        baseDeliveryFeeCentimes = baseDeliveryFeeCentimes,
        estimatedTipCentimes = estimatedTipCentimes,
        paymentType = paymentType,
        expectedCodCentimes = expectedCodCentimes,
        itemCount = itemCount,
        itemSummary = itemSummary,
        createdAtMillis = createdAtMillis,
        expiresAtMillis = expiresAtMillis,
        deliveryNotes = deliveryNotes
    )
}

object LocalSimulationOffers {
    fun fromSpecs(specs: List<LocalSimulationOfferSpec>): List<DeliveryOffer> =
        specs.map(LocalSimulationOfferSpec::toDeliveryOffer)

    fun defaultSimulationSequence(
        createdAtMillis: Long,
        expirationTimestampsMillis: List<Long>
    ): List<DeliveryOffer> = expirationTimestampsMillis.mapIndexed { index, expiresAt ->
        DeliveryOffer(
            offerId = "test_offer_${index + 1}",
            orderNumber = "TEST-${index + 1}",
            pickupLocation = LocationPoint("Pickup", "Test pickup", 33.59, -7.62, "Merchant"),
            dropoffLocation = LocationPoint("Dropoff", "Test dropoff", 33.58, -7.63, "Customer"),
            pickupEtaMinutes = 5,
            estimatedTripMinutes = 12,
            distanceKm = 2.0,
            baseDeliveryFeeCentimes = 1500L,
            estimatedTipCentimes = 0L,
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            itemCount = 1,
            itemSummary = "Test order",
            createdAtMillis = createdAtMillis,
            expiresAtMillis = expiresAt
        )
    }
}
