package com.example.data.demo

import com.example.BuildConfig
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
import com.example.domain.verification.VerificationFingerprint
import kotlinx.coroutines.flow.Flow

/**
 * Deterministic verification credentials generated strictly for debug-build local Demo Mode testing.
 * Never used when Demo Mode is disabled or in release builds.
 */
data class DemoCredentials(
    val deliveryId: String,
    val orderNumber: String,
    val qrToken: String,
    val qrPayloadUri: String,
    val otpCode: String
)

/**
 * Coordination layer for opt-in local Demo Mode (default OFF, debug-only).
 *
 * Physical isolation (OD-10):
 * - All mock verification gateways and simulation offer fixtures live strictly in `src/debug/`.
 * - In `src/release/`, [DemoModeVariantBridge] compiles with zero mock references and always
 *   returns empty offers, [UnwiredBackendVerificationGateway], and the production repository.
 * - Runtime `allowDemoMode` (defaulting to `BuildConfig.DEBUG`) provides defense in depth.
 */
object DemoModeController {

    const val DEMO_OFFER_TTL_MS: Long = 3L * 60_000L

    fun createOffersForOnlineIdle(
        nowMillis: Long,
        demoEnabled: Boolean,
        allowDemoMode: Boolean = BuildConfig.DEBUG
    ): List<DeliveryOffer> {
        if (!allowDemoMode || !demoEnabled) return emptyList()
        return DemoModeVariantBridge.createSimulationOffers(
            nowMillis = nowMillis,
            offerTtlMs = DEMO_OFFER_TTL_MS
        )
    }

    fun credentialsForDelivery(
        deliveryId: String,
        orderNumber: String
    ): DemoCredentials {
        val cleanOrder = orderNumber.trim().removePrefix("#").ifEmpty { "SIM-101" }
        val cleanDelivery = deliveryId.trim().ifEmpty { "demo_delivery" }
        val digestHex = VerificationFingerprint.sha256Hex("awideg-demo:$cleanDelivery:$cleanOrder")
        val qrToken = "dm_${digestHex.take(24)}9x"
        val numericSeed = digestHex.take(6).toLong(16)
        val otpValue = (numericSeed % 900_000L) + 100_000L
        val otpCode = otpValue.toString().padStart(6, '0')
        val qrPayloadUri = "awideg://delivery-verify?v=1&order=$cleanOrder&token=$qrToken"
        return DemoCredentials(
            deliveryId = cleanDelivery,
            orderNumber = cleanOrder,
            qrToken = qrToken,
            qrPayloadUri = qrPayloadUri,
            otpCode = otpCode
        )
    }

    fun createSwitchableGateway(
        isOnlineProvider: () -> Boolean,
        isDemoEnabledProvider: suspend () -> Boolean,
        clock: () -> Long = { System.currentTimeMillis() },
        allowDemoMode: Boolean = BuildConfig.DEBUG
    ): DeliveryVerificationGateway {
        if (!allowDemoMode) {
            return UnwiredBackendVerificationGateway(isOnlineProvider)
        }
        return DemoModeVariantBridge.createSwitchableGateway(
            isOnlineProvider = isOnlineProvider,
            isDemoEnabledProvider = isDemoEnabledProvider,
            clock = clock
        )
    }

    fun createDemoAwareDispatchRepository(
        database: RiderDatabase,
        deliveryDao: RiderDeliveryDao,
        verificationDao: DeliveryVerificationDao,
        outboxDao: ExceptionalDeliveryOutboxDao,
        preferencesManager: PreferencesManager,
        demoModeFlow: Flow<Boolean>,
        baseOfferDataSource: LocalOfferDataSource,
        clock: () -> Long = { System.currentTimeMillis() },
        productionRepositoryOverride: RiderDispatchRepository? = null,
        allowDemoMode: Boolean = BuildConfig.DEBUG
    ): RiderDispatchRepository {
        if (!allowDemoMode) {
            return productionRepositoryOverride ?: LocalRiderDispatchRepository(
                database = database,
                deliveryDao = deliveryDao,
                verificationDao = verificationDao,
                outboxDao = outboxDao,
                preferencesManager = preferencesManager,
                offerDataSource = baseOfferDataSource,
                clock = clock
            )
        }
        return DemoModeVariantBridge.createDemoAwareDispatchRepository(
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
}
