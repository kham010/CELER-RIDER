package com.example.domain.dispatch

import com.example.data.model.ActiveDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryStage
import kotlinx.coroutines.flow.Flow

enum class DispatchError {
    UNAUTHENTICATED,
    RIDER_NOT_ACTIVE,
    OFFER_NOT_FOUND,
    OFFER_NOT_PENDING,
    OFFER_EXPIRED,
    ALREADY_HAS_ACTIVE_DELIVERY,
    ORDER_UNAVAILABLE,
    DELIVERY_NOT_FOUND,
    INVALID_TRANSITION,
    NETWORK,
    UNKNOWN
}

sealed interface DispatchResult<out T> {
    data class Success<T>(val data: T) : DispatchResult<T>
    data class Failure(val error: DispatchError) : DispatchResult<Nothing>
}

data class ServerOfferSnapshot(
    val offer: DeliveryOffer,
    val serverNowMillis: Long
)

data class ServerActiveDeliverySnapshot(
    val delivery: ActiveDelivery,
    val orderId: String?,
    val distanceKm: Double,
    val serverNowMillis: Long
)

enum class DispatchUserNotice {
    OFFER_EXPIRED,
    OFFER_NOT_PENDING,
    ORDER_UNAVAILABLE,
    OFFER_NOT_FOUND,
    RIDER_NOT_ACTIVE,
    UNAUTHENTICATED,
    ALREADY_HAS_ACTIVE_DELIVERY,
    DELIVERY_NOT_FOUND,
    INVALID_TRANSITION,
    STAGE_UPDATE_RETRY,
    DELIVERY_NO_LONGER_ACTIVE,
    NETWORK_ERROR,
    GENERIC_ERROR
}

interface DispatchGateway {
    suspend fun getCurrentOffer(): DispatchResult<ServerOfferSnapshot?>
    suspend fun acceptOffer(offerId: String): DispatchResult<ServerActiveDeliverySnapshot>
    suspend fun declineOffer(offerId: String): DispatchResult<Unit>
    suspend fun advanceDeliveryStage(
        deliveryId: String,
        targetStage: DeliveryStage
    ): DispatchResult<ServerActiveDeliverySnapshot>
    suspend fun getActiveDelivery(): DispatchResult<ServerActiveDeliverySnapshot?>
}

interface DispatchRealtimeSource {
    /**
     * Emits [Unit] whenever any change occurs in the rider's `delivery_offers` rows.
     * Callers must ignore row payloads and re-fetch authoritative state via `get_current_offer()`.
     */
    fun observeOfferChanges(riderId: String): Flow<Unit>
}
