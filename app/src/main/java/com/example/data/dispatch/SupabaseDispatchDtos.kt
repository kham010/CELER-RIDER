package com.example.data.dispatch

import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.domain.dispatch.DispatchError
import com.example.domain.dispatch.ServerActiveDeliverySnapshot
import com.example.domain.dispatch.ServerOfferSnapshot
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val DispatchJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    coerceInputValues = true
}

@Serializable
data class DispatchLocationPointDto(
    val label: String = "",
    val address: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val contactName: String? = null,
    val contactPhone: String? = null
)

@Serializable
data class DeliveryOfferDto(
    val offerId: String,
    val orderNumber: String,
    val pickup: DispatchLocationPointDto,
    val dropoff: DispatchLocationPointDto,
    val pickupEtaMinutes: Int = 0,
    val estimatedTripMinutes: Int = 0,
    val distanceKm: Double = 0.0,
    val paymentType: String,
    val expectedCodCentimes: Long = 0L,
    val baseDeliveryFeeCentimes: Long = 0L,
    val estimatedTipCentimes: Long = 0L,
    val itemCount: Int = 0,
    val itemSummary: String = "",
    val deliveryNotes: String? = null,
    val expiresAtMillis: Long,
    val serverNowMillis: Long
)

@Serializable
data class ActiveDeliveryDto(
    val deliveryId: String,
    val orderId: String? = null,
    val orderNumber: String,
    val stage: String,
    val pickup: DispatchLocationPointDto,
    val dropoff: DispatchLocationPointDto,
    val paymentType: String,
    val expectedCodCentimes: Long = 0L,
    val baseDeliveryFeeCentimes: Long = 0L,
    val tipCentimes: Long = 0L,
    val distanceKm: Double = 0.0,
    val itemCount: Int = 0,
    val itemSummary: String = "",
    val deliveryNotes: String? = null,
    val acceptedAtMillis: Long,
    val arrivedAtPickupAtMillis: Long? = null,
    val pickedUpAtMillis: Long? = null,
    val arrivedAtDropoffAtMillis: Long? = null,
    val serverNowMillis: Long
)

fun DispatchLocationPointDto.toDomain(): LocationPoint = LocationPoint(
    label = label,
    address = address,
    latitude = latitude,
    longitude = longitude,
    contactName = contactName.orEmpty(),
    contactPhone = contactPhone
)

fun parseDispatchPaymentType(raw: String): DeliveryPaymentType = when (raw.trim().uppercase()) {
    "CASH_ON_DELIVERY" -> DeliveryPaymentType.CASH_ON_DELIVERY
    "PREPAID" -> DeliveryPaymentType.PREPAID
    else -> throw IllegalArgumentException("Unsupported paymentType")
}

fun parseDispatchDeliveryStage(raw: String): DeliveryStage = when (raw.trim().uppercase()) {
    "EN_ROUTE_TO_PICKUP" -> DeliveryStage.EN_ROUTE_TO_PICKUP
    "ARRIVED_AT_PICKUP" -> DeliveryStage.ARRIVED_AT_PICKUP
    "EN_ROUTE_TO_DROPOFF" -> DeliveryStage.EN_ROUTE_TO_DROPOFF
    "ARRIVED_AT_DROPOFF" -> DeliveryStage.ARRIVED_AT_DROPOFF
    "DELIVERED" -> DeliveryStage.DELIVERED
    "CANCELLED" -> DeliveryStage.CANCELLED
    else -> throw IllegalArgumentException("Unsupported delivery stage")
}

fun DeliveryOfferDto.toServerOfferSnapshot(): ServerOfferSnapshot {
    val parsedPayment = parseDispatchPaymentType(paymentType)
    val codCentimes = if (parsedPayment == DeliveryPaymentType.CASH_ON_DELIVERY) {
        expectedCodCentimes.coerceAtLeast(0L)
    } else {
        0L
    }
    val createdAtMillis = if (expiresAtMillis > serverNowMillis) {
        serverNowMillis
    } else {
        expiresAtMillis - 1L
    }
    return ServerOfferSnapshot(
        offer = DeliveryOffer(
            offerId = offerId,
            orderNumber = orderNumber,
            pickupLocation = pickup.toDomain(),
            dropoffLocation = dropoff.toDomain(),
            pickupEtaMinutes = pickupEtaMinutes.coerceAtLeast(0),
            estimatedTripMinutes = estimatedTripMinutes.coerceAtLeast(0),
            distanceKm = distanceKm.coerceAtLeast(0.0),
            baseDeliveryFeeCentimes = baseDeliveryFeeCentimes.coerceAtLeast(0L),
            estimatedTipCentimes = estimatedTipCentimes.coerceAtLeast(0L),
            paymentType = parsedPayment,
            expectedCodCentimes = codCentimes,
            itemCount = itemCount.coerceAtLeast(0),
            itemSummary = itemSummary,
            createdAtMillis = createdAtMillis,
            expiresAtMillis = expiresAtMillis,
            deliveryNotes = deliveryNotes
        ),
        serverNowMillis = serverNowMillis
    )
}

fun ActiveDeliveryDto.toServerActiveDeliverySnapshot(): ServerActiveDeliverySnapshot {
    val parsedPayment = parseDispatchPaymentType(paymentType)
    val parsedStage = parseDispatchDeliveryStage(stage)
    val codCentimes = if (parsedPayment == DeliveryPaymentType.CASH_ON_DELIVERY) {
        expectedCodCentimes.coerceAtLeast(0L)
    } else {
        0L
    }
    val initialCodStatus = if (parsedPayment == DeliveryPaymentType.PREPAID) {
        CodCollectionStatus.NOT_APPLICABLE
    } else {
        CodCollectionStatus.UNKNOWN_UNREPORTED
    }
    return ServerActiveDeliverySnapshot(
        delivery = ActiveDelivery(
            deliveryId = deliveryId,
            orderNumber = orderNumber,
            stage = parsedStage,
            pickupLocation = pickup.toDomain(),
            dropoffLocation = dropoff.toDomain(),
            paymentType = parsedPayment,
            expectedCodCentimes = codCentimes,
            baseDeliveryFeeCentimes = baseDeliveryFeeCentimes.coerceAtLeast(0L),
            tipCentimes = tipCentimes.coerceAtLeast(0L),
            itemCount = itemCount.coerceAtLeast(0),
            itemSummary = itemSummary,
            deliveryNotes = deliveryNotes,
            acceptedAtMillis = acceptedAtMillis,
            arrivedAtPickupAtMillis = arrivedAtPickupAtMillis,
            pickedUpAtMillis = pickedUpAtMillis,
            arrivedAtDropoffAtMillis = arrivedAtDropoffAtMillis,
            completedAtMillis = null,
            cancelledAtMillis = null,
            reportedCashCollectedCentimes = if (parsedPayment == DeliveryPaymentType.PREPAID) 0L else null,
            codCollectionStatus = initialCodStatus
        ),
        orderId = orderId,
        distanceKm = distanceKm.coerceAtLeast(0.0),
        serverNowMillis = serverNowMillis
    )
}

internal fun parseNullableOfferSnapshot(rawJson: String): ServerOfferSnapshot? {
    val trimmed = rawJson.trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
    return DispatchJson.decodeFromString(DeliveryOfferDto.serializer(), trimmed)
        .toServerOfferSnapshot()
}

internal fun parseNullableActiveDeliverySnapshot(rawJson: String): ServerActiveDeliverySnapshot? {
    val trimmed = rawJson.trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
    return DispatchJson.decodeFromString(ActiveDeliveryDto.serializer(), trimmed)
        .toServerActiveDeliverySnapshot()
}

internal fun parseActiveDeliverySnapshot(rawJson: String): ServerActiveDeliverySnapshot {
    val trimmed = rawJson.trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) {
        throw IllegalArgumentException("Expected active delivery payload")
    }
    return DispatchJson.decodeFromString(ActiveDeliveryDto.serializer(), trimmed)
        .toServerActiveDeliverySnapshot()
}

fun mapDispatchErrorText(message: String?): DispatchError {
    val normalized = message.orEmpty().lowercase()
    return when {
        "already_has_active_delivery" in normalized -> DispatchError.ALREADY_HAS_ACTIVE_DELIVERY
        "rider_not_active" in normalized || "active_rider_required" in normalized -> DispatchError.RIDER_NOT_ACTIVE
        "unauthenticated" in normalized || "authentication is required" in normalized || "authentication_required" in normalized -> DispatchError.UNAUTHENTICATED
        "offer_not_pending" in normalized -> DispatchError.OFFER_NOT_PENDING
        "offer_not_found" in normalized -> DispatchError.OFFER_NOT_FOUND
        "offer_expired" in normalized -> DispatchError.OFFER_EXPIRED
        "order_unavailable" in normalized -> DispatchError.ORDER_UNAVAILABLE
        "delivery_not_found" in normalized -> DispatchError.DELIVERY_NOT_FOUND
        "invalid_transition" in normalized -> DispatchError.INVALID_TRANSITION
        isDispatchNetworkMessage(normalized) -> DispatchError.NETWORK
        else -> DispatchError.UNKNOWN
    }
}

fun mapDispatchThrowable(error: Throwable): DispatchError {
    if (error is IOException) return DispatchError.NETWORK
    val mappedFromMessage = mapDispatchErrorText(error.message)
    if (mappedFromMessage != DispatchError.UNKNOWN) return mappedFromMessage
    return if (error.cause != null && error.cause !== error) {
        mapDispatchThrowable(error.cause!!)
    } else {
        DispatchError.UNKNOWN
    }
}

private fun isDispatchNetworkMessage(normalized: String): Boolean =
    "unable to resolve host" in normalized ||
        "failed to connect" in normalized ||
        "connection reset" in normalized ||
        "connection refused" in normalized ||
        "socket timeout" in normalized ||
        "timeout" in normalized ||
        "network" in normalized ||
        "no address associated" in normalized ||
        "unknownhost" in normalized
