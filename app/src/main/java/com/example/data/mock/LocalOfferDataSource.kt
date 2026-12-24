package com.example.data.mock

import com.example.data.model.DeliveryOffer
import com.example.domain.OfferEvaluationResult
import com.example.domain.OfferExpirationEvaluator
import com.example.domain.OfferValidityStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface LocalOfferAcceptResult {
    data class Accepted(val offer: DeliveryOffer) : LocalOfferAcceptResult
    data object NotFound : LocalOfferAcceptResult
    data object Expired : LocalOfferAcceptResult
    data object Invalid : LocalOfferAcceptResult
}

/**
 * Controlled, sequential local offer source for offline simulation and testing.
 *
 * Uses [OfferExpirationEvaluator] and an injectable [clock] without timers, background
 * services, real dispatch algorithms, or hard-coded offer duration policies.
 */
class LocalOfferDataSource(
    offers: List<DeliveryOffer> = emptyList(),
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val offerSequence: List<DeliveryOffer> = offers.toList()
    private var currentIndex: Int = findNextNonInvalidIndex(0)

    private val _pendingOffer = MutableStateFlow(currentOfferLocked())
    val pendingOffer: Flow<DeliveryOffer?> = _pendingOffer.asStateFlow()

    fun currentOffer(): DeliveryOffer? = synchronized(lock) {
        currentOfferLocked()
    }

    fun evaluateCurrentOffer(): OfferEvaluationResult? = synchronized(lock) {
        val current = currentOfferLocked() ?: return null
        OfferExpirationEvaluator.evaluate(current, clock())
    }

    fun validateOfferForAcceptance(offerId: String): LocalOfferAcceptResult = synchronized(lock) {
        val current = currentOfferLocked()
        if (current == null || current.offerId != offerId) {
            return LocalOfferAcceptResult.NotFound
        }

        val evaluation = OfferExpirationEvaluator.evaluate(current, clock())
        when (evaluation.status) {
            OfferValidityStatus.VALID -> LocalOfferAcceptResult.Accepted(current)
            OfferValidityStatus.EXPIRED -> {
                advanceLocked()
                LocalOfferAcceptResult.Expired
            }
            OfferValidityStatus.INVALID -> {
                advanceLocked()
                LocalOfferAcceptResult.Invalid
            }
        }
    }

    fun acceptOffer(offerId: String): LocalOfferAcceptResult = synchronized(lock) {
        val validation = validateOfferForAcceptance(offerId)
        if (validation is LocalOfferAcceptResult.Accepted) {
            advanceLocked()
        }
        validation
    }

    fun consumeOfferIfCurrent(offerId: String): Boolean = synchronized(lock) {
        val current = currentOfferLocked() ?: return false
        if (current.offerId != offerId) return false
        advanceLocked()
        true
    }

    fun declineOffer(offerId: String): Boolean = synchronized(lock) {
        val current = currentOfferLocked() ?: return false
        if (current.offerId != offerId) return false
        advanceLocked()
        true
    }

    fun expireOffer(offerId: String): Boolean = synchronized(lock) {
        val current = currentOfferLocked() ?: return false
        if (current.offerId != offerId) return false
        val evaluation = OfferExpirationEvaluator.evaluate(current, clock())
        if (evaluation.isExpired || evaluation.isInvalid) {
            advanceLocked()
            true
        } else {
            false
        }
    }

    private fun currentOfferLocked(): DeliveryOffer? =
        if (currentIndex in offerSequence.indices) offerSequence[currentIndex] else null

    private fun advanceLocked() {
        currentIndex = findNextNonInvalidIndex(currentIndex + 1)
        _pendingOffer.value = currentOfferLocked()
    }

    private fun findNextNonInvalidIndex(startIndex: Int): Int {
        var idx = startIndex.coerceAtLeast(0)
        val now = clock()
        while (idx < offerSequence.size) {
            val evaluation = OfferExpirationEvaluator.evaluate(offerSequence[idx], now)
            if (!evaluation.isInvalid) {
                return idx
            }
            idx++
        }
        return offerSequence.size
    }
}
