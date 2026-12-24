package com.example.domain

import com.example.data.model.DeliveryOffer

enum class OfferValidityStatus {
    VALID,
    EXPIRED,
    INVALID
}

data class OfferEvaluationResult(
    val status: OfferValidityStatus,
    val remainingMillis: Long
) {
    val isValid: Boolean
        get() = status == OfferValidityStatus.VALID

    val isExpired: Boolean
        get() = status == OfferValidityStatus.EXPIRED

    val isInvalid: Boolean
        get() = status == OfferValidityStatus.INVALID
}

object OfferExpirationEvaluator {

    fun evaluate(offer: DeliveryOffer, nowMillis: Long): OfferEvaluationResult =
        evaluate(
            createdAtMillis = offer.createdAtMillis,
            expiresAtMillis = offer.expiresAtMillis,
            nowMillis = nowMillis
        )

    fun evaluate(
        createdAtMillis: Long,
        expiresAtMillis: Long,
        nowMillis: Long
    ): OfferEvaluationResult {
        if (nowMillis < 0L ||
            createdAtMillis < 0L ||
            expiresAtMillis <= 0L ||
            expiresAtMillis <= createdAtMillis ||
            nowMillis < createdAtMillis
        ) {
            return OfferEvaluationResult(
                status = OfferValidityStatus.INVALID,
                remainingMillis = 0L
            )
        }

        return if (nowMillis >= expiresAtMillis) {
            OfferEvaluationResult(
                status = OfferValidityStatus.EXPIRED,
                remainingMillis = 0L
            )
        } else {
            OfferEvaluationResult(
                status = OfferValidityStatus.VALID,
                remainingMillis = expiresAtMillis - nowMillis
            )
        }
    }

    fun isExpired(expiresAtMillis: Long, nowMillis: Long): Boolean =
        expiresAtMillis <= 0L || nowMillis < 0L || nowMillis >= expiresAtMillis
}
