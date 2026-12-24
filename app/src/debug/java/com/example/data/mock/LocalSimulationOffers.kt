package com.example.data.mock

import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.LocationPoint

/**
 * Local simulation configuration supplying deterministic test/demo offer fixtures.
 *
 * Placed strictly under `src/debug/` so release builds cannot compile,
 * instantiate, or ship simulation offer fixtures.
 */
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
    val deliveryNotes: String? = null,
    val createdAtMillis: Long,
    val expiresAtMillis: Long
) {
    fun toDeliveryOffer(): DeliveryOffer = DeliveryOffer(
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
        specs.map { it.toDeliveryOffer() }

    /**
     * Builds a local simulation offer sequence with explicitly supplied expiration timestamps
     * for each item in [expirationTimestampsMillis].
     */
    fun defaultSimulationSequence(
        createdAtMillis: Long,
        expirationTimestampsMillis: List<Long>
    ): List<DeliveryOffer> {
        val templates = listOf(
            LocalSimulationOfferSpec(
                offerId = "sim_local_offer_1",
                orderNumber = "SIM-101",
                pickupLocation = LocationPoint(
                    label = "[Local Sim] Dar Zellige Kitchen",
                    address = "18 Boulevard d'Anfa, Casablanca",
                    latitude = 33.5912,
                    longitude = -7.6324,
                    contactName = "Sim Pickup Contact",
                    contactPhone = null
                ),
                dropoffLocation = LocationPoint(
                    label = "[Local Sim] Drop-off Maarif",
                    address = "42 Rue Normandie, Maarif, Casablanca",
                    latitude = 33.5825,
                    longitude = -7.6368,
                    contactName = "Sim Drop-off Contact",
                    contactPhone = null
                ),
                pickupEtaMinutes = 5,
                estimatedTripMinutes = 11,
                distanceKm = 2.1,
                baseDeliveryFeeCentimes = 1600L,
                estimatedTipCentimes = 400L,
                paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                expectedCodCentimes = 13500L,
                itemCount = 2,
                itemSummary = "2x Local Simulation Items",
                deliveryNotes = "Local simulation offer — not from live dispatch",
                createdAtMillis = createdAtMillis,
                expiresAtMillis = expirationTimestampsMillis.getOrElse(0) { createdAtMillis }
            ),
            LocalSimulationOfferSpec(
                offerId = "sim_local_offer_2",
                orderNumber = "SIM-102",
                pickupLocation = LocationPoint(
                    label = "[Local Sim] Medina Roastery",
                    address = "9 Avenue Hassan II, Casablanca",
                    latitude = 33.5945,
                    longitude = -7.6192,
                    contactName = "Sim Pickup Contact",
                    contactPhone = null
                ),
                dropoffLocation = LocationPoint(
                    label = "[Local Sim] Drop-off Gauthier",
                    address = "15 Rue Moussa Ibnou Noussair, Casablanca",
                    latitude = 33.5891,
                    longitude = -7.6285,
                    contactName = "Sim Drop-off Contact",
                    contactPhone = null
                ),
                pickupEtaMinutes = 4,
                estimatedTripMinutes = 9,
                distanceKm = 1.6,
                baseDeliveryFeeCentimes = 1400L,
                estimatedTipCentimes = 0L,
                paymentType = DeliveryPaymentType.PREPAID,
                expectedCodCentimes = 0L,
                itemCount = 1,
                itemSummary = "1x Local Simulation Parcel",
                deliveryNotes = "Local simulation offer — not from live dispatch",
                createdAtMillis = createdAtMillis,
                expiresAtMillis = expirationTimestampsMillis.getOrElse(1) { createdAtMillis }
            )
        )
        return fromSpecs(templates.take(expirationTimestampsMillis.size))
    }
}
