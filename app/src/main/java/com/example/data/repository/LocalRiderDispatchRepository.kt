package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.DeliveryVerificationDao
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryDao
import com.example.data.local.toActiveDelivery
import com.example.data.local.toCompletedDelivery
import com.example.data.local.toEntity
import com.example.data.mock.LocalOfferAcceptResult
import com.example.data.mock.LocalOfferDataSource
import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.RiderAvailability
import com.example.domain.DeliveryLifecycleEngine
import com.example.domain.TransitionResult
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.MAX_COD_OVERAGE_CENTIMES
import com.example.domain.repository.ReportCodCashResult
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.verification.DeliveryVerificationStatus
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class LocalRiderDispatchRepository(
    private val database: RiderDatabase,
    private val deliveryDao: RiderDeliveryDao = database.riderDeliveryDao(),
    private val verificationDao: DeliveryVerificationDao = database.deliveryVerificationDao(),
    private val outboxDao: com.example.data.local.ExceptionalDeliveryOutboxDao = database.exceptionalDeliveryOutboxDao(),
    private val preferencesManager: PreferencesManager,
    private val offerDataSource: LocalOfferDataSource,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val deliveryIdGenerator: () -> String = { "del_${UUID.randomUUID()}" }
) : RiderDispatchRepository {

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
        offerDataSource.pendingOffer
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

        val effectiveAvailability = if (active != null) {
            RiderAvailability.ON_DELIVERY
        } else {
            persistedAvailability
        }
        return AvailabilityChangeResult.Updated(effectiveAvailability)
    }

    override suspend fun acceptOffer(offerId: String): DispatchActionResult {
        if (deliveryDao.getActiveDelivery() != null) {
            return DispatchActionResult.ActiveDeliveryAlreadyExists
        }
        if (preferencesManager.getRiderAvailability() == RiderAvailability.OFFLINE) {
            return DispatchActionResult.RiderOffline
        }

        val offer = when (val validation = offerDataSource.validateOfferForAcceptance(offerId)) {
            is LocalOfferAcceptResult.Accepted -> validation.offer
            LocalOfferAcceptResult.NotFound -> return DispatchActionResult.OfferNotFound
            LocalOfferAcceptResult.Expired,
            LocalOfferAcceptResult.Invalid -> return DispatchActionResult.OfferExpired
        }

        val txResult = database.withTransaction {
            if (deliveryDao.countActiveDeliveries() > 0) {
                return@withTransaction DispatchActionResult.ActiveDeliveryAlreadyExists
            }
            // Local-only placeholder ID until Backend dispatch issues authoritative deliveryId (RISK-02).
            val generatedDeliveryId = deliveryIdGenerator().trim()
            check(generatedDeliveryId.isNotEmpty()) { "deliveryIdGenerator must produce a non-blank ID" }
            val activeDelivery = DeliveryLifecycleEngine.acceptOffer(
                offer = offer,
                deliveryId = generatedDeliveryId,
                acceptedAtMillis = clock()
            )
            deliveryDao.insertDelivery(
                activeDelivery.toEntity(distanceKm = offer.distanceKm)
            )
            DispatchActionResult.Accepted(activeDelivery)
        }

        if (txResult is DispatchActionResult.Accepted) {
            offerDataSource.consumeOfferIfCurrent(offer.offerId)
        }
        return txResult
    }

    override suspend fun declineOffer(offerId: String) {
        offerDataSource.declineOffer(offerId)
    }

    override suspend fun expireOffer(offerId: String) {
        offerDataSource.expireOffer(offerId)
    }

    override suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult {
        return database.withTransaction {
            val currentEntity = deliveryDao.getActiveDelivery()
                ?: return@withTransaction DeliveryStageActionResult.NoActiveDelivery
            val currentActive = currentEntity.toActiveDelivery()
                ?: return@withTransaction DeliveryStageActionResult.NoActiveDelivery

            when (val transition = DeliveryLifecycleEngine.transition(currentActive, targetStage, clock())) {
                is TransitionResult.InvalidTransition -> DeliveryStageActionResult.InvalidTransition(
                    fromStage = transition.fromStage,
                    targetStage = transition.targetStage
                )
                is TransitionResult.Success -> {
                    val updatedDelivery = transition.delivery
                    if (updatedDelivery.stage == DeliveryStage.DELIVERED) {
                        val verification = verificationDao.getByDeliveryId(currentActive.deliveryId)
                        val exceptionalOutbox = outboxDao.getByDeliveryId(currentActive.deliveryId)
                        val isServerVerified = verification != null &&
                            verification.status == DeliveryVerificationStatus.VERIFIED &&
                            !verification.serverConfirmationId.isNullOrBlank() &&
                            exceptionalOutbox == null
                        if (!isServerVerified) {
                            return@withTransaction DeliveryStageActionResult.VerificationRequired
                        }

                        val completed = DeliveryLifecycleEngine.toCompletedDelivery(
                            delivery = updatedDelivery,
                            distanceKm = currentEntity.distanceKm,
                            reportedCashCollectedCentimes = currentEntity.reportedCashCollectedCentimes,
                            codCollectionStatus = currentEntity.codCollectionStatus
                        ) ?: return@withTransaction DeliveryStageActionResult.InvalidTransition(
                            fromStage = currentActive.stage,
                            targetStage = targetStage
                        )
                        deliveryDao.updateDelivery(
                            updatedDelivery.toEntity(
                                distanceKm = currentEntity.distanceKm,
                                reportedCashCollectedCentimes = completed.reportedCashCollectedCentimes,
                                codCollectionStatus = completed.codCollectionStatus
                            )
                        )
                        DeliveryStageActionResult.Completed(completed)
                    } else {
                        deliveryDao.updateDelivery(
                            updatedDelivery.toEntity(
                                distanceKm = currentEntity.distanceKm,
                                reportedCashCollectedCentimes = currentEntity.reportedCashCollectedCentimes,
                                codCollectionStatus = currentEntity.codCollectionStatus
                            )
                        )
                        DeliveryStageActionResult.Updated(updatedDelivery)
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
}
