package com.example.data.repository

import android.content.Context
import com.example.BuildConfig
import androidx.annotation.VisibleForTesting
import com.example.data.auth.RiderAuthServiceProvider
import com.example.data.auth.SupabaseRiderAccessTokenProvider
import com.example.data.auth.SupabaseRiderAuthRepository
import com.example.data.demo.DemoModeController
import com.example.data.dispatch.SupabaseDispatchGateway
import com.example.data.dispatch.SupabaseDispatchRealtimeSource
import com.example.data.dispatch.SupabaseRiderDispatchRepository
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.mock.LocalOfferDataSource
import com.example.data.network.AndroidConnectivityObserver
import com.example.data.network.RiderApiClient
import com.example.data.network.ConnectivityObserver
import com.example.data.sync.ExceptionalOutboxSyncScheduler
import com.example.data.sync.WorkManagerExceptionalOutboxSyncScheduler
import com.example.data.verification.RiderHttpDeliveryVerificationGateway
import com.example.domain.repository.DeliveryVerificationRepository
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.repository.RiderEarningsRepository
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.UnwiredBackendVerificationGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * Dependency wiring helper that initializes the shared [ConnectivityObserver] and local Rider
 * dispatch, earnings, and delivery verification repositories using [RiderDatabase] and
 * [PreferencesManager].
 */
object RiderServiceProvider {

    @Volatile
    private var sharedConnectivityDelegate: AndroidConnectivityObserver? = null

    @Volatile
    private var sharedConnectivityHandle: ConnectivityObserver? = null

    private val connectivityLock = Any()

    /**
     * Returns a process-wide shared [ConnectivityObserver] handle whose [release] is a no-op so
     * clearing one ViewModel does not unregister network callbacks for other active observers.
     */
    fun getConnectivityObserver(context: Context): ConnectivityObserver {
        sharedConnectivityHandle?.let { return it }
        return synchronized(connectivityLock) {
            sharedConnectivityHandle ?: run {
                val delegate = AndroidConnectivityObserver(context.applicationContext)
                val handle = SharedConnectivityObserverHandle(delegate)
                sharedConnectivityDelegate = delegate
                sharedConnectivityHandle = handle
                handle
            }
        }
    }

    @VisibleForTesting
    fun resetConnectivityObserverForTesting() {
        synchronized(connectivityLock) {
            sharedConnectivityDelegate?.release()
            sharedConnectivityDelegate = null
            sharedConnectivityHandle = null
        }
    }

    private class SharedConnectivityObserverHandle(
        private val delegate: ConnectivityObserver
    ) : ConnectivityObserver {
        override val isOnline: StateFlow<Boolean>
            get() = delegate.isOnline

        override fun refresh(): Boolean = delegate.refresh()

        override fun release() {
            // Intentionally no-op: lifecycle is shared across ViewModels and background workers.
        }
    }

    fun createSupabaseDispatchRepository(
        context: Context,
        isOnlineProvider: () -> Boolean,
        scope: CoroutineScope,
        clock: () -> Long = { System.currentTimeMillis() }
    ): SupabaseRiderDispatchRepository {
        val appContext = context.applicationContext
        val database = RiderDatabase.getInstance(appContext)
        val preferencesManager = PreferencesManager(appContext)
        val clientProvider = { RiderAuthServiceProvider.getSharedSupabaseClientOrNull() }
        return SupabaseRiderDispatchRepository(
            database = database,
            deliveryDao = database.riderDeliveryDao(),
            preferencesManager = preferencesManager,
            gateway = SupabaseDispatchGateway(clientProvider),
            realtimeSource = SupabaseDispatchRealtimeSource(clientProvider),
            scope = scope,
            isOnlineProvider = isOnlineProvider,
            clock = clock
        )
    }

    fun createDispatchRepository(
        context: Context,
        offerDataSource: LocalOfferDataSource = LocalOfferDataSource(),
        clock: () -> Long = { System.currentTimeMillis() },
        enableDemoModeSwitch: Boolean = false,
        productionRepositoryOverride: RiderDispatchRepository? = null,
        allowDemoMode: Boolean = false
    ): RiderDispatchRepository {
        val appContext = context.applicationContext
        val database = RiderDatabase.getInstance(appContext)
        val preferencesManager = PreferencesManager(appContext, allowDemoMode = allowDemoMode)
        if (enableDemoModeSwitch && allowDemoMode) {
            return DemoModeController.createDemoAwareDispatchRepository(
                database = database,
                deliveryDao = database.riderDeliveryDao(),
                verificationDao = database.deliveryVerificationDao(),
                outboxDao = database.exceptionalDeliveryOutboxDao(),
                preferencesManager = preferencesManager,
                demoModeFlow = preferencesManager.demoModeEnabledFlow,
                baseOfferDataSource = offerDataSource,
                clock = clock,
                productionRepositoryOverride = productionRepositoryOverride,
                allowDemoMode = allowDemoMode
            )
        }
        return productionRepositoryOverride ?: LocalRiderDispatchRepository(
            database = database,
            deliveryDao = database.riderDeliveryDao(),
            verificationDao = database.deliveryVerificationDao(),
            preferencesManager = preferencesManager,
            offerDataSource = offerDataSource,
            clock = clock
        )
    }

    fun createEarningsRepository(
        context: Context,
        clock: () -> Long = { System.currentTimeMillis() }
    ): RiderEarningsRepository {
        val database = RiderDatabase.getInstance(context.applicationContext)
        return LocalRiderEarningsRepository(
            deliveryDao = database.riderDeliveryDao(),
            clock = clock
        )
    }

    fun createOutboxSyncScheduler(context: Context): ExceptionalOutboxSyncScheduler =
        WorkManagerExceptionalOutboxSyncScheduler(context.applicationContext)

    fun createVerificationRepository(
        context: Context,
        isOnlineProvider: () -> Boolean,
        gateway: DeliveryVerificationGateway? = null,
        clock: () -> Long = { System.currentTimeMillis() },
        onOutboxPendingSync: (() -> Unit)? = null,
        enableDemoModeSwitch: Boolean = false,
        allowDemoMode: Boolean = false
    ): DeliveryVerificationRepository {
        val appContext = context.applicationContext
        val database = RiderDatabase.getInstance(appContext)
        val configuredHttpGateway = BuildConfig.CELER_API_BASE_URL.trim()
            .takeIf { it.isNotBlank() && it.startsWith("https://", ignoreCase = true) && it.length <= 512 && it.none { char -> char.isWhitespace() } }
            ?.let { baseUrl ->
                (RiderAuthServiceProvider.getRepository() as? SupabaseRiderAuthRepository)?.let { authRepository ->
                    RiderHttpDeliveryVerificationGateway(
                        api = RiderApiClient(
                            baseUrl = baseUrl,
                            tokenProvider = SupabaseRiderAccessTokenProvider(authRepository)
                        ),
                        isOnlineProvider = isOnlineProvider,
                        clock = clock
                    )
                }
            }
        val resolvedGateway = gateway ?: if (enableDemoModeSwitch && allowDemoMode) {
            val preferencesManager = PreferencesManager(appContext, allowDemoMode = allowDemoMode)
            DemoModeController.createSwitchableGateway(
                isOnlineProvider = isOnlineProvider,
                isDemoEnabledProvider = { preferencesManager.isDemoModeEnabled() },
                clock = clock,
                allowDemoMode = allowDemoMode
            )
        } else {
            configuredHttpGateway ?: UnwiredBackendVerificationGateway(isOnlineProvider)
        }
        val pendingSyncCallback = onOutboxPendingSync ?: run {
            val scheduler = createOutboxSyncScheduler(appContext)
            scheduler::schedulePendingSync
        }
        return LocalDeliveryVerificationRepository(
            database = database,
            deliveryDao = database.riderDeliveryDao(),
            verificationDao = database.deliveryVerificationDao(),
            outboxDao = database.exceptionalDeliveryOutboxDao(),
            gateway = resolvedGateway,
            clock = clock,
            onOutboxPendingSync = pendingSyncCallback
        )
    }
}
