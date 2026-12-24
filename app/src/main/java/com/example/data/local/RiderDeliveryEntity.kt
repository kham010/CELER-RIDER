package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint

@Entity(
    tableName = "rider_deliveries",
    indices = [
        Index(value = ["stage"]),
        Index(value = ["completedAtMillis"]),
        Index(value = ["acceptedAtMillis"])
    ]
)
data class RiderDeliveryEntity(
    @PrimaryKey val deliveryId: String,
    val orderNumber: String,
    val stage: DeliveryStage,
    @Embedded(prefix = "pickup_") val pickupLocation: LocationPoint,
    @Embedded(prefix = "dropoff_") val dropoffLocation: LocationPoint,
    val paymentType: DeliveryPaymentType,
    val expectedCodCentimes: Long,
    val reportedCashCollectedCentimes: Long?,
    val codCollectionStatus: CodCollectionStatus,
    val baseDeliveryFeeCentimes: Long,
    val tipCentimes: Long,
    val distanceKm: Double,
    val itemCount: Int,
    val itemSummary: String,
    val deliveryNotes: String? = null,
    val acceptedAtMillis: Long,
    val arrivedAtPickupAtMillis: Long? = null,
    val pickedUpAtMillis: Long? = null,
    val arrivedAtDropoffAtMillis: Long? = null,
    val completedAtMillis: Long? = null,
    val cancelledAtMillis: Long? = null
)

fun RiderDeliveryEntity.toActiveDelivery(): ActiveDelivery? {
    if (stage.isTerminal) return null
    return ActiveDelivery(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        stage = stage,
        pickupLocation = pickupLocation,
        dropoffLocation = dropoffLocation,
        paymentType = paymentType,
        expectedCodCentimes = expectedCodCentimes,
        baseDeliveryFeeCentimes = baseDeliveryFeeCentimes,
        tipCentimes = tipCentimes,
        itemCount = itemCount,
        itemSummary = itemSummary,
        deliveryNotes = deliveryNotes,
        acceptedAtMillis = acceptedAtMillis,
        arrivedAtPickupAtMillis = arrivedAtPickupAtMillis,
        pickedUpAtMillis = pickedUpAtMillis,
        arrivedAtDropoffAtMillis = arrivedAtDropoffAtMillis,
        completedAtMillis = completedAtMillis,
        cancelledAtMillis = cancelledAtMillis,
        reportedCashCollectedCentimes = reportedCashCollectedCentimes,
        codCollectionStatus = codCollectionStatus
    )
}

fun RiderDeliveryEntity.toCompletedDelivery(): CompletedDelivery? {
    val finishedAt = completedAtMillis ?: return null
    if (stage != DeliveryStage.DELIVERED) return null
    val resolvedReportedCod = if (paymentType == DeliveryPaymentType.PREPAID) {
        0L
    } else {
        reportedCashCollectedCentimes
    }
    val resolvedStatus = if (paymentType == DeliveryPaymentType.PREPAID) {
        CodCollectionStatus.NOT_APPLICABLE
    } else {
        codCollectionStatus
    }
    return CompletedDelivery(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        pickupLocation = pickupLocation,
        dropoffLocation = dropoffLocation,
        paymentType = paymentType,
        expectedCodCentimes = expectedCodCentimes,
        reportedCashCollectedCentimes = resolvedReportedCod,
        codCollectionStatus = resolvedStatus,
        baseDeliveryFeeCentimes = baseDeliveryFeeCentimes,
        tipCentimes = tipCentimes,
        distanceKm = distanceKm,
        itemCount = itemCount,
        itemSummary = itemSummary,
        acceptedAtMillis = acceptedAtMillis,
        completedAtMillis = finishedAt
    )
}

fun ActiveDelivery.toEntity(
    distanceKm: Double,
    reportedCashCollectedCentimes: Long? = null,
    codCollectionStatus: CodCollectionStatus = when {
        paymentType == DeliveryPaymentType.PREPAID -> CodCollectionStatus.NOT_APPLICABLE
        reportedCashCollectedCentimes != null -> CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED
        else -> CodCollectionStatus.UNKNOWN_UNREPORTED
    }
): RiderDeliveryEntity = RiderDeliveryEntity(
    deliveryId = deliveryId,
    orderNumber = orderNumber,
    stage = stage,
    pickupLocation = pickupLocation,
    dropoffLocation = dropoffLocation,
    paymentType = paymentType,
    expectedCodCentimes = if (paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) expectedCodCentimes else 0L,
    reportedCashCollectedCentimes = if (paymentType == DeliveryPaymentType.PREPAID) 0L else reportedCashCollectedCentimes,
    codCollectionStatus = codCollectionStatus,
    baseDeliveryFeeCentimes = baseDeliveryFeeCentimes,
    tipCentimes = tipCentimes,
    distanceKm = distanceKm,
    itemCount = itemCount,
    itemSummary = itemSummary,
    deliveryNotes = deliveryNotes,
    acceptedAtMillis = acceptedAtMillis,
    arrivedAtPickupAtMillis = arrivedAtPickupAtMillis,
    pickedUpAtMillis = pickedUpAtMillis,
    arrivedAtDropoffAtMillis = arrivedAtDropoffAtMillis,
    completedAtMillis = completedAtMillis,
    cancelledAtMillis = cancelledAtMillis
)
