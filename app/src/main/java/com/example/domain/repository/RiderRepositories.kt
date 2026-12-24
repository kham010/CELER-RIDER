package com.example.domain.repository

import com.example.data.model.ActiveDelivery
import com.example.data.model.AppNotification
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryStage
import com.example.data.model.EarningsSummary
import com.example.data.model.RiderAvailability
import kotlinx.coroutines.flow.Flow

sealed interface AvailabilityChangeResult {
    data class Updated(val availability: RiderAvailability) : AvailabilityChangeResult
    data object ActiveDeliveryInProgress : AvailabilityChangeResult
}

sealed interface DispatchActionResult {
    data class Accepted(val delivery: ActiveDelivery) : DispatchActionResult
    data object OfferNotFound : DispatchActionResult
    data object OfferExpired : DispatchActionResult
    data object ActiveDeliveryAlreadyExists : DispatchActionResult
    data object RiderOffline : DispatchActionResult
}

sealed interface DeliveryStageActionResult {
    data class Updated(val delivery: ActiveDelivery) : DeliveryStageActionResult
    data class Completed(val completedDelivery: CompletedDelivery) : DeliveryStageActionResult
    data object NoActiveDelivery : DeliveryStageActionResult
    data object VerificationRequired : DeliveryStageActionResult
    data class InvalidTransition(
        val fromStage: DeliveryStage,
        val targetStage: DeliveryStage
    ) : DeliveryStageActionResult
}

const val MAX_COD_OVERAGE_CENTIMES: Long = 100_000L

sealed interface ReportCodCashResult {
    data class Success(val amountCentimes: Long) : ReportCodCashResult
    data object DeliveryNotActive : ReportCodCashResult
    data object NotCashOnDelivery : ReportCodCashResult
    data class InvalidStage(val currentStage: DeliveryStage) : ReportCodCashResult
    data object InvalidAmount : ReportCodCashResult
}

interface RiderDispatchRepository {
    fun observeAvailability(): Flow<RiderAvailability>
    fun observePendingOffer(): Flow<DeliveryOffer?>
    fun observeActiveDelivery(): Flow<ActiveDelivery?>
    fun observeDeliveryHistory(): Flow<List<CompletedDelivery>>

    suspend fun setOnline(online: Boolean): AvailabilityChangeResult
    suspend fun acceptOffer(offerId: String): DispatchActionResult
    suspend fun declineOffer(offerId: String)
    suspend fun expireOffer(offerId: String)
    suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult

    suspend fun reportCodCashCollected(
        deliveryId: String,
        amountCentimes: Long
    ): ReportCodCashResult = ReportCodCashResult.DeliveryNotActive
}

interface RiderEarningsRepository {
    fun observeCompletedDeliveries(): Flow<List<CompletedDelivery>>
    fun observeEarningsSummary(): Flow<EarningsSummary>
    suspend fun getEarningsSummary(referenceTimeMillis: Long): EarningsSummary
}

interface RiderNotificationsRepository {
    val notifications: Flow<List<AppNotification>>
    suspend fun markNotificationRead(notificationId: String)
    suspend fun markAllNotificationsRead()
    suspend fun pushNotification(notification: AppNotification)
    suspend fun deleteNotification(notificationId: String)
    suspend fun clearNotifications()
}
