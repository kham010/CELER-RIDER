package com.example.data.demo

import com.example.data.local.DeliveryVerificationDao
import com.example.data.local.ExceptionalDeliveryOutboxDao
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryDao
import com.example.data.mock.LocalOfferDataSource
import com.example.data.mock.LocalSimulationOffers
import com.example.data.mock.NonProductionLocalVerificationGateway
import com.example.data.model.ActiveDelivery
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryStage
import com.example.data.model.RiderAvailability
import com.example.data.repository.LocalRiderDispatchRepository
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.ReportCodCashResult
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.UnwiredBackendVerificationGateway
import com.example.domain.verification.VerificationGatewayOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach

/**
 * Debug-only variant implementation wiring [LocalSimulationOffers] and
 * [NonProductionLocalVerificationGateway]. Excluded completely from release builds.
 */
internal object DemoModeVariantBridge {

    fun createSimulationOffers(
        nowMillis: Long,
        offerTtlMs: Long
    ): List<DeliveryOffer> {
        val expiresAt = nowMillis + offerTtlMs
        return LocalSimulationOffers.defaultSimulationSequence(
            createdAtMillis = nowMillis,
            expirationTimestampsMillis = listOf(expiresAt, expiresAt)
        )
    }

    fun createSwitchableGateway(
        isOnlineProvider: () -> Boolean,
        isDemoEnabledProvider: suspend () -> Boolean,
        clock: () -> Long
    ): DeliveryVerificationGateway = SwitchableDemoVerificationGateway(
        isOnlineProvider = isOnlineProvider,
        isDemoEnabledProvider = isDemoEnabledProvider,
        clock = clock
    )

    fun createDemoAwareDispatchRepository(
        database: RiderDatabase,
        deliveryDao: RiderDeliveryDao,
        verificationDao: DeliveryVerificationDao,
        outboxDao: ExceptionalDeliveryOutboxDao,
        preferencesManager: PreferencesManager,
        demoModeFlow: Flow<Boolean>,
        baseOfferDataSource: LocalOfferDataSource,
        clock: () -> Long,
        productionRepositoryOverride: RiderDispatchRepository?
    ): RiderDispatchRepository = DemoAwareRiderDispatchRepository(
        database = database,
        deliveryDao = deliveryDao,
        verificationDao = verificationDao,
        outboxDao = outboxDao,
        preferencesManager = preferencesManager,
        demoModeFlow = demoModeFlow,
        baseOfferDataSource = baseOfferDataSource,
        clock = clock,
        productionRepositoryOverride = productionRepositoryOverride
    )
}

private class SwitchableDemoVerificationGateway(
    private val isOnlineProvider: () -> Boolean,
    private val isDemoEnabledProvider: suspend () -> Boolean,
    private val clock: () -> Long
) : DeliveryVerificationGateway {

    private val unwiredGateway = UnwiredBackendVerificationGateway(isOnlineProvider)
    private val demoGateway = NonProductionLocalVerificationGateway(clock = clock)
    private val registerLock = Any()

    private suspend fun activeGateway(
        deliveryId: String,
        orderNumber: String
    ): DeliveryVerificationGateway {
        if (!isDemoEnabledProvider()) return unwiredGateway
        val creds = DemoModeController.credentialsForDelivery(deliveryId, orderNumber)
        synchronized(registerLock) {
            demoGateway.isOnline = isOnlineProvider()
            demoGateway.registerValidQrToken(creds.orderNumber, creds.qrToken)
            demoGateway.registerValidOtp(creds.orderNumber, creds.otpCode)
        }
        return demoGateway
    }

    override suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome =
        activeGateway(request.deliveryId, request.orderNumber).verifyQr(request)

    override suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome =
        activeGateway(request.deliveryId, request.orderNumber).verifyOtp(request)

    override suspend fun checkVerificationStatus(
        request: PendingVerificationCheckRequest
    ): VerificationGatewayOutcome =
        activeGateway(request.deliveryId, request.orderNumber).checkVerificationStatus(request)

    override suspend fun reportExceptionalDelivery(
        request: ExceptionalDeliveryRequest
    ): VerificationGatewayOutcome =
        activeGateway(request.deliveryId, request.orderNumber).reportExceptionalDelivery(request)
}

@OptIn(ExperimentalCoroutinesApi::class)
private class DemoAwareRiderDispatchRepository(
    private val database: RiderDatabase,
    private val deliveryDao: RiderDeliveryDao,
    private val verificationDao: DeliveryVerificationDao,
    private val outboxDao: ExceptionalDeliveryOutboxDao,
    private val preferencesManager: PreferencesManager,
    private val demoModeFlow: Flow<Boolean>,
    baseOfferDataSource: LocalOfferDataSource,
    private val clock: () -> Long,
    productionRepositoryOverride: RiderDispatchRepository? = null
) : RiderDispatchRepository {

    private val lock = Any()
    private val prodRepository: RiderDispatchRepository = productionRepositoryOverride ?: LocalRiderDispatchRepository(
        database = database,
        deliveryDao = deliveryDao,
        verificationDao = verificationDao,
        outboxDao = outboxDao,
        preferencesManager = preferencesManager,
        offerDataSource = baseOfferDataSource,
        clock = clock
    )

    private val demoOfferSourceFlow = MutableStateFlow(LocalOfferDataSource(emptyList(), clock))
    private var lastDemoEnabled: Boolean = false
    private var lastAvailability: RiderAvailability? = null

    private fun refreshOfferSourceLocked(demoEnabled: Boolean, availability: RiderAvailability) {
        if (!demoEnabled) {
            if (lastDemoEnabled) {
                demoOfferSourceFlow.value = LocalOfferDataSource(emptyList(), clock)
            }
            lastDemoEnabled = false
            lastAvailability = availability
            return
        }
        val enteredOnlineIdle = availability == RiderAvailability.ONLINE_IDLE &&
            (!lastDemoEnabled || lastAvailability != RiderAvailability.ONLINE_IDLE)
        if (enteredOnlineIdle) {
            val freshOffers = DemoModeController.createOffersForOnlineIdle(
                nowMillis = clock(),
                demoEnabled = true
            )
            demoOfferSourceFlow.value = LocalOfferDataSource(freshOffers, clock)
        }
        lastDemoEnabled = true
        lastAvailability = availability
    }

    private fun forceRefreshDemoOffers() {
        synchronized(lock) {
            val freshOffers = DemoModeController.createOffersForOnlineIdle(
                nowMillis = clock(),
                demoEnabled = true
            )
            demoOfferSourceFlow.value = LocalOfferDataSource(freshOffers, clock)
            lastDemoEnabled = true
            lastAvailability = RiderAvailability.ONLINE_IDLE
        }
    }

    private fun currentDemoRepository(): RiderDispatchRepository {
        val currentOfferSource = synchronized(lock) { demoOfferSourceFlow.value }
        return LocalRiderDispatchRepository(
            database = database,
            deliveryDao = deliveryDao,
            verificationDao = verificationDao,
            outboxDao = outboxDao,
            preferencesManager = preferencesManager,
            offerDataSource = currentOfferSource,
            clock = clock
        )
    }

    override fun observeAvailability(): Flow<RiderAvailability> =
        prodRepository.observeAvailability()

    override fun observePendingOffer(): Flow<DeliveryOffer?> =
        combine(demoModeFlow, observeAvailability()) { demoEnabled, availability ->
            demoEnabled to availability
        }.onEach { (demoEnabled, availability) ->
            synchronized(lock) {
                refreshOfferSourceLocked(demoEnabled, availability)
            }
        }.flatMapLatest { (demoEnabled, availability) ->
            if (!demoEnabled) {
                prodRepository.observePendingOffer()
            } else if (availability != RiderAvailability.ONLINE_IDLE) {
                flowOf(null)
            } else {
                demoOfferSourceFlow.flatMapLatest { source -> source.pendingOffer }
            }
        }

    override fun observeActiveDelivery(): Flow<ActiveDelivery?> =
        prodRepository.observeActiveDelivery()

    override fun observeDeliveryHistory(): Flow<List<CompletedDelivery>> =
        prodRepository.observeDeliveryHistory()

    override suspend fun setOnline(online: Boolean): AvailabilityChangeResult {
        val result = prodRepository.setOnline(online)
        val demoEnabled = demoModeFlow.first()
        if (demoEnabled &&
            online &&
            result is AvailabilityChangeResult.Updated &&
            result.availability == RiderAvailability.ONLINE_IDLE
        ) {
            forceRefreshDemoOffers()
        }
        return result
    }

    override suspend fun acceptOffer(offerId: String): DispatchActionResult {
        val demoEnabled = demoModeFlow.first()
        return if (demoEnabled) {
            currentDemoRepository().acceptOffer(offerId)
        } else {
            prodRepository.acceptOffer(offerId)
        }
    }

    override suspend fun declineOffer(offerId: String) {
        if (demoModeFlow.first()) {
            currentDemoRepository().declineOffer(offerId)
        } else {
            prodRepository.declineOffer(offerId)
        }
    }

    override suspend fun expireOffer(offerId: String) {
        if (demoModeFlow.first()) {
            currentDemoRepository().expireOffer(offerId)
        } else {
            prodRepository.expireOffer(offerId)
        }
    }

    override suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult =
        if (demoModeFlow.first()) {
            currentDemoRepository().advanceDeliveryStage(targetStage)
        } else {
            prodRepository.advanceDeliveryStage(targetStage)
        }

    override suspend fun reportCodCashCollected(
        deliveryId: String,
        amountCentimes: Long
    ): ReportCodCashResult = if (demoModeFlow.first()) {
        currentDemoRepository().reportCodCashCollected(deliveryId, amountCentimes)
    } else {
        prodRepository.reportCodCashCollected(deliveryId, amountCentimes)
    }
}
