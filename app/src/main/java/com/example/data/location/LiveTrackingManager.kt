package com.example.data.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.example.data.model.RiderAvailability
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.location.LiveTrackingController
import com.example.domain.location.LocationTrackingUiState
import com.example.i18n.AppLanguage
import com.example.service.RiderLocationTrackingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow

/**
 * Process-scoped coordinator connecting [LiveTrackingController], the foreground
 * [RiderLocationTrackingService], and Compose UI without Room storage or queues.
 */
object LiveTrackingManager {

    private const val TAG = "LiveTrackingManager"
    private val lock = Any()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    private var defaultController: LiveTrackingController? = null

    @Volatile
    private var testingController: LiveTrackingController? = null

    @Volatile
    var currentLanguage: AppLanguage = AppLanguage.FR

    @Volatile
    private var goOfflineListener: (() -> Boolean)? = null

    @Volatile
    private var notActiveListener: (() -> Unit)? = null

    @Volatile
    private var activeContext: Context? = null

    fun getController(context: Context): LiveTrackingController {
        testingController?.let { return it }
        defaultController?.let { return it }
        val appContext = context.applicationContext
        activeContext = appContext
        return synchronized(lock) {
            testingController ?: defaultController ?: LiveTrackingController(
                locationSource = FusedLocationSource(appContext),
                uploader = SupabaseRiderLocationUploader(),
                scope = serviceScope,
                onRequestStartService = {
                    activeContext?.let { startForegroundServiceSafely(it) }
                },
                onRequestStopService = {
                    activeContext?.let { stopForegroundServiceSafely(it) }
                },
                onNotActiveDetected = {
                    notActiveListener?.invoke()
                }
            ).also {
                defaultController = it
            }
        }
    }

    fun observeState(context: Context): StateFlow<LocationTrackingUiState> =
        getController(context).state

    fun registerCallbacks(
        onGoOfflineFromNotification: (() -> Boolean)?,
        onNotActiveDetected: (() -> Unit)?
    ) {
        goOfflineListener = onGoOfflineFromNotification
        notActiveListener = onNotActiveDetected
    }

    fun hasForegroundLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun updateConditions(
        context: Context,
        riderStatus: RiderAvailability,
        accountStatus: RiderAccountStatus?,
        hasPermission: Boolean,
        demoMode: Boolean,
        hasActiveDelivery: Boolean,
        isNetworkOnline: Boolean,
        allowStartService: Boolean = false
    ): Boolean {
        val appContext = context.applicationContext
        activeContext = appContext
        val controller = getController(appContext)
        return controller.updateConditions(
            riderStatus = riderStatus,
            accountStatus = accountStatus,
            hasPermission = hasPermission,
            demoMode = demoMode,
            hasActiveDelivery = hasActiveDelivery,
            isNetworkOnline = isNetworkOnline,
            allowStartService = allowStartService && !demoMode
        )
    }

    fun onGoingOffline(context: Context) {
        val appContext = context.applicationContext
        activeContext = appContext
        getController(appContext).onGoingOffline()
    }

    fun onSignOut(context: Context) {
        val appContext = context.applicationContext
        activeContext = appContext
        getController(appContext).onSignOut()
    }

    internal fun handleGoOfflineFromNotification(context: Context): Boolean {
        val allowed = goOfflineListener?.invoke() ?: true
        if (allowed) {
            onGoingOffline(context)
        }
        return allowed
    }

    private fun startForegroundServiceSafely(context: Context) {
        if (!hasForegroundLocationPermission(context)) return
        val intent = Intent(context, RiderLocationTrackingService::class.java).apply {
            action = RiderLocationTrackingService.ACTION_START
        }
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to start location foreground service: ${t::class.java.simpleName}")
        }
    }

    private fun stopForegroundServiceSafely(context: Context) {
        val intent = Intent(context, RiderLocationTrackingService::class.java).apply {
            action = RiderLocationTrackingService.ACTION_STOP
        }
        runCatching { context.stopService(intent) }
    }

    @VisibleForTesting
    fun setControllerForTesting(controller: LiveTrackingController?) {
        testingController = controller
    }

    @VisibleForTesting
    fun resetForTesting() {
        testingController = null
        goOfflineListener = null
        notActiveListener = null
        activeContext = null
        currentLanguage = AppLanguage.FR
    }
}
