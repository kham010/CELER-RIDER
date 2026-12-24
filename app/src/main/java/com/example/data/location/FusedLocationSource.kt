package com.example.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Build
import android.os.Looper
import com.example.domain.location.LocationSource
import com.example.domain.location.TrackingLocationFix
import com.example.domain.location.TrackingPriority
import com.example.domain.location.TrackingRequestProfile
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * [LocationSource] backed by Google Play Services [FusedLocationProviderClient].
 * Uses event-driven callbacks only (no polling loops, no WakeLocks) and removes updates in [awaitClose].
 */
class FusedLocationSource(
    context: Context,
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context.applicationContext)
) : LocationSource {

    @SuppressLint("MissingPermission")
    override fun locationUpdates(profile: TrackingRequestProfile): Flow<TrackingLocationFix> = callbackFlow {
        val priority = when (profile.priority) {
            TrackingPriority.BALANCED_POWER -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
            TrackingPriority.HIGH_ACCURACY -> Priority.PRIORITY_HIGH_ACCURACY
        }
        val request = LocationRequest.Builder(priority, profile.intervalMillis)
            .setMinUpdateIntervalMillis(profile.intervalMillis)
            .setMinUpdateDistanceMeters(profile.minUpdateDistanceMeters)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                trySend(location.toTrackingFix())
            }
        }

        try {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (se: SecurityException) {
            close(se)
            return@callbackFlow
        } catch (t: Throwable) {
            close(t)
            return@callbackFlow
        }

        awaitClose {
            fusedClient.removeLocationUpdates(callback)
        }
    }

    private fun Location.toTrackingFix(): TrackingLocationFix {
        val mockDetected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            isMock
        } else {
            @Suppress("DEPRECATION")
            isFromMockProvider
        }
        return TrackingLocationFix(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = if (hasAccuracy()) accuracy else null,
            bearingDegrees = if (hasBearing()) bearing else null,
            speedMps = if (hasSpeed()) speed else null,
            recordedAtMillis = time.takeIf { it > 0L } ?: System.currentTimeMillis(),
            isMock = mockDetected
        )
    }
}
