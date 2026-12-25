package com.example.data.demo

import com.example.data.local.DeliveryVerificationDao
import com.example.data.local.ExceptionalDeliveryOutboxDao
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryDao
import com.example.data.mock.LocalOfferDataSource
import com.example.data.model.DeliveryOffer
import com.example.data.repository.LocalRiderDispatchRepository
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.UnwiredBackendVerificationGateway
import kotlinx.coroutines.flow.Flow

/**
 * Release-only variant implementation guaranteeing that mock verification gateways
 * and simulation offers cannot exist, be instantiated, or run in production builds (OD-10).
 */
internal object DemoModeVariantBridge {

    fun createSimulationOffers(
        nowMillis: Long,
        offerTtlMs: Long
    ): List<DeliveryOffer> = emptyList()

    fun createSwitchableGateway(
        isOnlineProvider: () -> Boolean,
        isDemoEnabledProvider: suspend () -> Boolean,
        clock: () -> Long
    ): DeliveryVerificationGateway = UnwiredBackendVerificationGateway(isOnlineProvider)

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
    ): RiderDispatchRepository = productionRepositoryOverride ?: LocalRiderDispatchRepository(
        database = database,
        deliveryDao = deliveryDao,
        verificationDao = verificationDao,
        outboxDao = outboxDao,
        preferencesManager = preferencesManager,
        offerDataSource = baseOfferDataSource,
        clock = clock
    )
}
