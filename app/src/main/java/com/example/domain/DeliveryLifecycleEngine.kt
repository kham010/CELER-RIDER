package com.example.domain

import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage

enum class TransitionRejectionReason {
    TERMINAL_STATE,
    SAME_STAGE,
    INVALID_STAGE_PROGRESSION,
    INVALID_TIMESTAMP
}

sealed interface TransitionResult {
    data class Success(val delivery: ActiveDelivery) : TransitionResult
    data class InvalidTransition(
        val fromStage: DeliveryStage,
        val targetStage: DeliveryStage,
        val reason: TransitionRejectionReason
    ) : TransitionResult
}

object DeliveryLifecycleEngine {

    fun isTerminal(stage: DeliveryStage): Boolean = stage.isTerminal

    fun nextStage(currentStage: DeliveryStage): DeliveryStage? = when (currentStage) {
        DeliveryStage.EN_ROUTE_TO_PICKUP -> DeliveryStage.ARRIVED_AT_PICKUP
        DeliveryStage.ARRIVED_AT_PICKUP -> DeliveryStage.EN_ROUTE_TO_DROPOFF
        DeliveryStage.EN_ROUTE_TO_DROPOFF -> DeliveryStage.ARRIVED_AT_DROPOFF
        DeliveryStage.ARRIVED_AT_DROPOFF -> DeliveryStage.DELIVERED
        DeliveryStage.DELIVERED,
        DeliveryStage.CANCELLED -> null
    }

    fun canTransition(from: DeliveryStage, to: DeliveryStage): Boolean =
        nextStage(from) == to

    fun acceptOffer(
        offer: DeliveryOffer,
        deliveryId: String,
        acceptedAtMillis: Long
    ): ActiveDelivery = ActiveDelivery(
        deliveryId = deliveryId,
        orderNumber = offer.orderNumber,
        stage = DeliveryStage.EN_ROUTE_TO_PICKUP,
        pickupLocation = offer.pickupLocation,
        dropoffLocation = offer.dropoffLocation,
        paymentType = offer.paymentType,
        expectedCodCentimes = if (offer.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY) {
            offer.expectedCodCentimes
        } else {
            0L
        },
        baseDeliveryFeeCentimes = offer.baseDeliveryFeeCentimes,
        tipCentimes = offer.estimatedTipCentimes,
        itemCount = offer.itemCount,
        itemSummary = offer.itemSummary,
        deliveryNotes = offer.deliveryNotes,
        acceptedAtMillis = acceptedAtMillis
    )

    fun transition(
        delivery: ActiveDelivery,
        targetStage: DeliveryStage,
        timestampMillis: Long
    ): TransitionResult {
        if (delivery.stage.isTerminal) {
            return TransitionResult.InvalidTransition(
                fromStage = delivery.stage,
                targetStage = targetStage,
                reason = TransitionRejectionReason.TERMINAL_STATE
            )
        }
        if (delivery.stage == targetStage) {
            return TransitionResult.InvalidTransition(
                fromStage = delivery.stage,
                targetStage = targetStage,
                reason = TransitionRejectionReason.SAME_STAGE
            )
        }
        if (!canTransition(delivery.stage, targetStage)) {
            return TransitionResult.InvalidTransition(
                fromStage = delivery.stage,
                targetStage = targetStage,
                reason = TransitionRejectionReason.INVALID_STAGE_PROGRESSION
            )
        }
        if (timestampMillis < 0L) {
            return TransitionResult.InvalidTransition(
                fromStage = delivery.stage,
                targetStage = targetStage,
                reason = TransitionRejectionReason.INVALID_TIMESTAMP
            )
        }

        val updated = when (targetStage) {
            DeliveryStage.ARRIVED_AT_PICKUP -> delivery.copy(
                stage = targetStage,
                arrivedAtPickupAtMillis = timestampMillis
            )
            DeliveryStage.EN_ROUTE_TO_DROPOFF -> delivery.copy(
                stage = targetStage,
                pickedUpAtMillis = timestampMillis
            )
            DeliveryStage.ARRIVED_AT_DROPOFF -> delivery.copy(
                stage = targetStage,
                arrivedAtDropoffAtMillis = timestampMillis
            )
            DeliveryStage.DELIVERED -> delivery.copy(
                stage = targetStage,
                completedAtMillis = timestampMillis
            )
            DeliveryStage.EN_ROUTE_TO_PICKUP,
            DeliveryStage.CANCELLED -> delivery
        }

        return TransitionResult.Success(updated)
    }

    /**
     * Applies an authoritative backend-originated cancellation or reassignment closure.
     *
     * Under DEC-09 and DEC-12, local Rider UI and offline actions must never invoke this to
     * unilaterally release an active delivery reservation; normal [transition] calls to
     * [DeliveryStage.CANCELLED] remain rejected.
     */
    internal fun applyServerCancellation(
        delivery: ActiveDelivery,
        cancelledAtMillis: Long
    ): TransitionResult {
        if (delivery.stage.isTerminal) {
            return TransitionResult.InvalidTransition(
                fromStage = delivery.stage,
                targetStage = DeliveryStage.CANCELLED,
                reason = TransitionRejectionReason.TERMINAL_STATE
            )
        }
        if (cancelledAtMillis < 0L) {
            return TransitionResult.InvalidTransition(
                fromStage = delivery.stage,
                targetStage = DeliveryStage.CANCELLED,
                reason = TransitionRejectionReason.INVALID_TIMESTAMP
            )
        }
        return TransitionResult.Success(
            delivery.copy(
                stage = DeliveryStage.CANCELLED,
                cancelledAtMillis = cancelledAtMillis
            )
        )
    }

    fun advance(
        delivery: ActiveDelivery,
        timestampMillis: Long
    ): TransitionResult {
        val next = nextStage(delivery.stage)
            ?: return TransitionResult.InvalidTransition(
                fromStage = delivery.stage,
                targetStage = delivery.stage,
                reason = TransitionRejectionReason.TERMINAL_STATE
            )
        return transition(delivery, next, timestampMillis)
    }

    fun toCompletedDelivery(
        delivery: ActiveDelivery,
        distanceKm: Double,
        reportedCashCollectedCentimes: Long? = null,
        codCollectionStatus: CodCollectionStatus? = null
    ): CompletedDelivery? {
        val completedAt = delivery.completedAtMillis ?: return null
        if (delivery.stage != DeliveryStage.DELIVERED) return null

        val isCod = delivery.paymentType == DeliveryPaymentType.CASH_ON_DELIVERY
        val resolvedExpectedCod = if (isCod) delivery.expectedCodCentimes else 0L
        val resolvedReportedCod = if (isCod) reportedCashCollectedCentimes else 0L
        val resolvedStatus = if (!isCod) {
            CodCollectionStatus.NOT_APPLICABLE
        } else {
            codCollectionStatus ?: if (reportedCashCollectedCentimes != null) {
                CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED
            } else {
                CodCollectionStatus.UNKNOWN_UNREPORTED
            }
        }

        return CompletedDelivery(
            deliveryId = delivery.deliveryId,
            orderNumber = delivery.orderNumber,
            pickupLocation = delivery.pickupLocation,
            dropoffLocation = delivery.dropoffLocation,
            paymentType = delivery.paymentType,
            expectedCodCentimes = resolvedExpectedCod,
            reportedCashCollectedCentimes = resolvedReportedCod,
            codCollectionStatus = resolvedStatus,
            baseDeliveryFeeCentimes = delivery.baseDeliveryFeeCentimes,
            tipCentimes = delivery.tipCentimes,
            distanceKm = distanceKm,
            itemCount = delivery.itemCount,
            itemSummary = delivery.itemSummary,
            acceptedAtMillis = delivery.acceptedAtMillis,
            completedAtMillis = completedAt
        )
    }
}
