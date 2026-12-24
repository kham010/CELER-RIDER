package com.example.data.dispatch

import androidx.room.withTransaction
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryDao
import com.example.data.local.RiderDeliveryEntity
import com.example.data.local.toActiveDelivery
import com.example.data.local.toCompletedDelivery
import com.example.data.local.toEntity
import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.RiderAvailability
import com.example.domain.dispatch.DispatchError
import com.example.domain.dispatch.DispatchGateway
import com.example.domain.dispatch.DispatchRealtimeSource
import com.example.domain.dispatch.DispatchResult
import com.example.domain.dispatch.DispatchUserNotice
import com.example.domain.dispatch.ServerActiveDeliverySnapshot
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.MAX_COD_OVERAGE_CENTIMES
import com.example.domain.repository.ReportCodCashResult
import com.example.domain.repository.RiderDispatchRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Production dispatch repository backed by Supabase RPCs + Realtime with Room as local cache.
 *
 * - Never generates client-side `del_UUID` IDs (always uses the authoritative server UUID).
 * - Calls server RPCs FIRST before mutating Room for accept and stage changes.
 * - Never allows `DELIVERED` transitions through dispatch (verification flow remains mandatory).
 * - Reconciles active delivery against the server on sign-in, app start, and foreground resume.
 * - Never logs coordinates, addresses, phone numbers, IDs, or tokens.
 */
class SupabaseRiderDispatchRepository(
    private val database: RiderDatabase,
    private val deliveryDao: RiderDeliveryDao = database.riderDeliveryDao(),
    private val preferencesManager: PreferencesManager,
    private val gateway: DispatchGateway,
    realtimeSource: DispatchRealtimeSource,
    scope: CoroutineScope,
    private val isOnlineProvider: () -> Boolean = { true },
    private val clock: () -> Long = { System.currentTimeMillis() },
    pollIntervalMillis: Long = SupabaseOfferSource.DEFAULT_POLL_INTERVAL_MS
) : RiderDispatchRepository {

    private val reconcileMutex = Mutex()

    private val _dispatchNotice = MutableStateFlow<DispatchUserNotice?>(null)
    val dispatchNotice: StateFlow<DispatchUserNotice?> = _dispatchNotice.asStateFlow()

    val offerSource = SupabaseOfferSource(
        gateway = gateway,
        realtimeSource = realtimeSource,
        scope = scope,
        clock = clock,
        pollIntervalMillis = pollIntervalMillis,
        onErrorNotice = { notice -> emitNotice(notice) }
    )

    val serverClockOffsetMillis: StateFlow<Long> = offerSource.serverClockOffsetMillis

    fun clearDispatchNotice() {
        _dispatchNotice.value = null
    }

    fun updateSubscriptionConditions(conditions: DispatchSubscriptionConditions) {
        offerSource.updateConditions(conditions)
    }

    fun stopRealtime() {
        offerSource.stop(clearOffer = true)
    }

    override fun observeAvailability(): Flow<RiderAvailability> = combine(
        preferencesManager.riderAvailabilityFlow,
        deliveryDao.observeActiveDelivery()
    ) { storedPreference, activeEntity ->
        when {
            activeEntity != null -> RiderAvailability.ON_DELIVERY
            storedPreference == RiderAvailability.OFFLINE -> RiderAvailability.OFFLINE
            else -> RiderAvailability.ONLINE_IDLE
        }
    }

    override fun observePendingOffer(): Flow<DeliveryOffer?> = combine(
        observeAvailability(),
        offerSource.pendingOffer
    ) { availability, offer ->
        if (availability == RiderAvailability.ONLINE_IDLE) offer else null
    }

    override fun observeActiveDelivery(): Flow<ActiveDelivery?> =
        deliveryDao.observeActiveDelivery().map { it?.toActiveDelivery() }

    override fun observeDeliveryHistory(): Flow<List<CompletedDelivery>> =
        deliveryDao.observeCompletedDeliveries().map { entities ->
            entities.mapNotNull { it.toCompletedDelivery() }
        }

    override suspend fun setOnline(online: Boolean): AvailabilityChangeResult {
        val active = deliveryDao.getActiveDelivery()
        if (active != null && !online) {
            return AvailabilityChangeResult.ActiveDeliveryInProgress
        }

        val persistedAvailability = if (online) {
            RiderAvailability.ONLINE_IDLE
        } else {
            RiderAvailability.OFFLINE
        }
        preferencesManager.setRiderAvailability(persistedAvailability)

        if (!online && active == null) {
            offerSource.stop(clearOffer = true)
        }

        val effectiveAvailability = if (active != null) {
            RiderAvailability.ON_DELIVERY
        } else {
            persistedAvailability
        }
        return AvailabilityChangeResult.Updated(effectiveAvailability)
    }

    override suspend fun acceptOffer(offerId: String): DispatchActionResult {
        if (!isOnlineProvider()) {
            emitNotice(DispatchUserNotice.NETWORK_ERROR)
            return DispatchActionResult.OfferNotFound
        }
        return when (val result = gateway.acceptOffer(offerId)) {
            is DispatchResult.Success -> {
                val snapshot = result.data
                offerSource.updateServerClockOffset(snapshot.serverNowMillis)
                val savedDelivery = upsertServerActiveDelivery(snapshot)
                offerSource.clearOffer()
                clearDispatchNotice()
                DispatchActionResult.Accepted(savedDelivery)
            }
            is DispatchResult.Failure -> when (result.error) {
                DispatchError.OFFER_EXPIRED -> {
                    emitNotice(DispatchUserNotice.OFFER_EXPIRED)
                    offerSource.refreshNow()
                    DispatchActionResult.OfferExpired
                }
                DispatchError.OFFER_NOT_PENDING -> {
                    emitNotice(DispatchUserNotice.OFFER_NOT_PENDING)
                    offerSource.refreshNow()
                    DispatchActionResult.OfferExpired
                }
                DispatchError.ORDER_UNAVAILABLE -> {
                    emitNotice(DispatchUserNotice.ORDER_UNAVAILABLE)
                    offerSource.refreshNow()
                    DispatchActionResult.OfferExpired
                }
                DispatchError.OFFER_NOT_FOUND -> {
                    emitNotice(DispatchUserNotice.OFFER_NOT_FOUND)
                    offerSource.refreshNow()
                    DispatchActionResult.OfferNotFound
                }
                DispatchError.ALREADY_HAS_ACTIVE_DELIVERY -> {
                    emitNotice(DispatchUserNotice.ALREADY_HAS_ACTIVE_DELIVERY)
                    reconcileActiveDelivery()
                    DispatchActionResult.ActiveDeliveryAlreadyExists
                }
                DispatchError.RIDER_NOT_ACTIVE -> {
                    emitNotice(DispatchUserNotice.RIDER_NOT_ACTIVE)
                    offerSource.stop(clearOffer = true)
                    DispatchActionResult.RiderOffline
                }
                DispatchError.UNAUTHENTICATED -> {
                    emitNotice(DispatchUserNotice.UNAUTHENTICATED)
                    offerSource.stop(clearOffer = true)
                    DispatchActionResult.RiderOffline
                }
                DispatchError.NETWORK -> {
                    emitNotice(DispatchUserNotice.NETWORK_ERROR)
                    DispatchActionResult.OfferNotFound
                }
                else -> {
                    emitNotice(DispatchUserNotice.GENERIC_ERROR)
                    DispatchActionResult.OfferNotFound
                }
            }
        }
    }

    override suspend fun declineOffer(offerId: String) {
        when (val result = gateway.declineOffer(offerId)) {
            is DispatchResult.Success -> clearDispatchNotice()
            is DispatchResult.Failure -> when (result.error) {
                DispatchError.OFFER_NOT_FOUND,
                DispatchError.OFFER_NOT_PENDING -> Unit
                DispatchError.RIDER_NOT_ACTIVE -> emitNotice(DispatchUserNotice.RIDER_NOT_ACTIVE)
                DispatchError.UNAUTHENTICATED -> emitNotice(DispatchUserNotice.UNAUTHENTICATED)
                DispatchError.NETWORK -> emitNotice(DispatchUserNotice.NETWORK_ERROR)
                else -> emitNotice(DispatchUserNotice.GENERIC_ERROR)
            }
        }
        offerSource.clearOfferIfMatches(offerId)
    }

    override suspend fun expireOffer(offerId: String) {
        offerSource.clearOfferIfMatches(offerId)
    }

    override suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult {
        if (targetStage == DeliveryStage.DELIVERED) {
            return DeliveryStageActionResult.VerificationRequired
        }
        val current = deliveryDao.getActiveDelivery()
            ?: return DeliveryStageActionResult.NoActiveDelivery
        if (targetStage == DeliveryStage.CANCELLED) {
            return DeliveryStageActionResult.InvalidTransition(current.stage, targetStage)
        }
        if (!isOnlineProvider()) {
            emitNotice(DispatchUserNotice.STAGE_UPDATE_RETRY)
            return DeliveryStageActionResult.InvalidTransition(current.stage, targetStage)
        }

        // Server-first: Room is updated ONLY after the server accepts the stage transition.
        return when (val result = gateway.advanceDeliveryStage(current.deliveryId, targetStage)) {
            is DispatchResult.Success -> {
                val snapshot = result.data
                offerSource.updateServerClockOffset(snapshot.serverNowMillis)
                val saved = upsertServerActiveDelivery(snapshot)
                clearDispatchNotice()
                DeliveryStageActionResult.Updated(saved)
            }
            is DispatchResult.Failure -> {
                when (result.error) {
                    DispatchError.DELIVERY_NOT_FOUND -> emitNotice(DispatchUserNotice.DELIVERY_NOT_FOUND)
                    DispatchError.INVALID_TRANSITION -> emitNotice(DispatchUserNotice.INVALID_TRANSITION)
                    DispatchError.RIDER_NOT_ACTIVE -> emitNotice(DispatchUserNotice.RIDER_NOT_ACTIVE)
                    DispatchError.UNAUTHENTICATED -> emitNotice(DispatchUserNotice.UNAUTHENTICATED)
                    DispatchError.NETWORK,
                    DispatchError.UNKNOWN -> emitNotice(DispatchUserNotice.STAGE_UPDATE_RETRY)
                    else -> emitNotice(DispatchUserNotice.STAGE_UPDATE_RETRY)
                }
                DeliveryStageActionResult.InvalidTransition(current.stage, targetStage)
            }
        }
    }

    /**
     * Reconciles Room's active delivery state with `get_active_delivery()`.
     *
     * - Server delivery missing locally -> insert it.
     * - Server returns null while Room has non-terminal delivery -> mark CANCELLED + show notice.
     * - Stage differs -> trust server.
     * - Network failures do not cancel local deliveries.
     */
    suspend fun reconcileActiveDelivery() {
        reconcileMutex.withLock {
            when (val result = gateway.getActiveDelivery()) {
                is DispatchResult.Success -> {
                    val serverSnapshot = result.data
                    if (serverSnapshot != null) {
                        offerSource.updateServerClockOffset(serverSnapshot.serverNowMillis)
                        upsertServerActiveDelivery(serverSnapshot)
                    } else {
                        val cancelledAny = database.withTransaction {
                            val localActive = deliveryDao.getActiveDelivery() ?: return@withTransaction false
                            deliveryDao.updateDelivery(
                                localActive.copy(
                                    stage = DeliveryStage.CANCELLED,
                                    cancelledAtMillis = clock()
                                )
                            )
                            true
                        }
                        if (cancelledAny) {
                            emitNotice(DispatchUserNotice.DELIVERY_NO_LONGER_ACTIVE)
                        }
                    }
                }
                is DispatchResult.Failure -> {
                    when (result.error) {
                        DispatchError.RIDER_NOT_ACTIVE -> {
                            offerSource.stop(clearOffer = true)
                            emitNotice(DispatchUserNotice.RIDER_NOT_ACTIVE)
                        }
                        DispatchError.UNAUTHENTICATED -> {
                            offerSource.stop(clearOffer = true)
                        }
                        else -> Unit
                    }
                }
            }
        }
    }

    override suspend fun reportCodCashCollected(
        deliveryId: String,
        amountCentimes: Long
    ): ReportCodCashResult {
        if (deliveryId.isBlank()) return ReportCodCashResult.DeliveryNotActive
        return runCatching {
            database.withTransaction {
                val entity = deliveryDao.getDeliveryById(deliveryId)
                    ?: return@withTransaction ReportCodCashResult.DeliveryNotActive
                if (entity.stage.isTerminal) {
                    return@withTransaction ReportCodCashResult.DeliveryNotActive
                }
                if (entity.paymentType != DeliveryPaymentType.CASH_ON_DELIVERY) {
                    return@withTransaction ReportCodCashResult.NotCashOnDelivery
                }
                if (entity.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
                    return@withTransaction ReportCodCashResult.InvalidStage(entity.stage)
                }
                val maxAllowed = if (entity.expectedCodCentimes > Long.MAX_VALUE - MAX_COD_OVERAGE_CENTIMES) {
                    Long.MAX_VALUE
                } else {
                    entity.expectedCodCentimes + MAX_COD_OVERAGE_CENTIMES
                }
                if (amountCentimes < 0L || amountCentimes > maxAllowed) {
                    return@withTransaction ReportCodCashResult.InvalidAmount
                }
                val updatedRows = deliveryDao.updateCodCashCollected(
                    deliveryId = deliveryId,
                    amountCentimes = amountCentimes,
                    status = CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED
                )
                if (updatedRows > 0) {
                    ReportCodCashResult.Success(amountCentimes)
                } else {
                    ReportCodCashResult.DeliveryNotActive
                }
            }
        }.getOrElse { ReportCodCashResult.DeliveryNotActive }
    }

    private suspend fun upsertServerActiveDelivery(
        snapshot: ServerActiveDeliverySnapshot
    ): ActiveDelivery = database.withTransaction {
        val serverDelivery = snapshot.delivery
        val existingSame = deliveryDao.getDeliveryById(serverDelivery.deliveryId)
        val localActive = deliveryDao.getActiveDelivery()

        // If Room holds a different stale active delivery, mark it cancelled before inserting server's row.
        if (localActive != null && localActive.deliveryId != serverDelivery.deliveryId) {
            deliveryDao.updateDelivery(
                localActive.copy(
                    stage = DeliveryStage.CANCELLED,
                    cancelledAtMillis = clock()
                )
            )
        }

        val entity: RiderDeliveryEntity = serverDelivery.toEntity(
            distanceKm = snapshot.distanceKm,
            reportedCashCollectedCentimes = if (serverDelivery.paymentType == DeliveryPaymentType.PREPAID) {
                0L
            } else {
                existingSame?.reportedCashCollectedCentimes
            },
            codCollectionStatus = when {
                serverDelivery.paymentType == DeliveryPaymentType.PREPAID ->
                    CodCollectionStatus.NOT_APPLICABLE
                existingSame?.reportedCashCollectedCentimes != null ->
                    existingSame.codCollectionStatus
                else -> CodCollectionStatus.UNKNOWN_UNREPORTED
            }
        )
        deliveryDao.upsertDelivery(entity)
        entity.toActiveDelivery() ?: serverDelivery
    }

    private fun emitNotice(notice: DispatchUserNotice) {
        _dispatchNotice.value = notice
    }
}
