package com.example.data.model

enum class RiderAvailability {
    OFFLINE,
    ONLINE_IDLE,
    ON_DELIVERY
}

enum class DeliveryStage {
    EN_ROUTE_TO_PICKUP,
    ARRIVED_AT_PICKUP,
    EN_ROUTE_TO_DROPOFF,
    ARRIVED_AT_DROPOFF,
    DELIVERED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == DELIVERED || this == CANCELLED
}

enum class DeliveryPaymentType {
    CASH_ON_DELIVERY,
    PREPAID
}

enum class CodCollectionStatus {
    NOT_APPLICABLE,
    UNKNOWN_UNREPORTED,
    REPORTED_BY_RIDER_UNVERIFIED,
    LEGACY_MIGRATED_UNVERIFIED
}

data class LocationPoint(
    val label: String,
    val address: String,
    val latitude: Double,
    val longitude: Double,
    val contactName: String,
    val contactPhone: String? = null
)

data class DeliveryOffer(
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
)

data class ActiveDelivery(
    val deliveryId: String,
    val orderNumber: String,
    val stage: DeliveryStage,
    val pickupLocation: LocationPoint,
    val dropoffLocation: LocationPoint,
    val paymentType: DeliveryPaymentType,
    val expectedCodCentimes: Long,
    val baseDeliveryFeeCentimes: Long,
    val tipCentimes: Long,
    val itemCount: Int,
    val itemSummary: String,
    val deliveryNotes: String? = null,
    val acceptedAtMillis: Long,
    val arrivedAtPickupAtMillis: Long? = null,
    val pickedUpAtMillis: Long? = null,
    val arrivedAtDropoffAtMillis: Long? = null,
    val completedAtMillis: Long? = null,
    val cancelledAtMillis: Long? = null,
    val reportedCashCollectedCentimes: Long? = null,
    val codCollectionStatus: CodCollectionStatus = CodCollectionStatus.NOT_APPLICABLE
)

data class CompletedDelivery(
    val deliveryId: String,
    val orderNumber: String,
    val pickupLocation: LocationPoint,
    val dropoffLocation: LocationPoint,
    val paymentType: DeliveryPaymentType,
    val expectedCodCentimes: Long,
    val reportedCashCollectedCentimes: Long?,
    val codCollectionStatus: CodCollectionStatus,
    val baseDeliveryFeeCentimes: Long,
    val tipCentimes: Long,
    val distanceKm: Double,
    val itemCount: Int,
    val itemSummary: String,
    val acceptedAtMillis: Long,
    val completedAtMillis: Long
)

data class EarningsBreakdown(
    val deliveryCount: Int = 0,
    val baseFeesCentimes: Long = 0L,
    val tipsCentimes: Long = 0L,
    val totalEarningsCentimes: Long = 0L,
    val expectedCodCentimes: Long = 0L,
    val reportedCodCashCollectedCentimes: Long = 0L,
    val codUnreportedCount: Int = 0
)

data class EarningsSummary(
    val today: EarningsBreakdown = EarningsBreakdown(),
    val thisWeek: EarningsBreakdown = EarningsBreakdown(),
    val allTime: EarningsBreakdown = EarningsBreakdown()
)
