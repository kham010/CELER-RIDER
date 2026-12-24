package com.example.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderCoordinates
import com.example.domain.location.RiderLocationProvider
import com.example.domain.location.RiderLocationState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Platform [RiderLocationProvider] backed by Android's [LocationManager] and existing
 * coarse/fine permissions. Never requests permissions automatically, does not track
 * continuously in the background, and never uploads coordinates.
 */
class AndroidRiderLocationProvider(context: Context) : RiderLocationProvider {

    private val appContext = context.applicationContext

    private val _permissionStatus = MutableStateFlow(readPermissionStatus())
    override val permissionStatus: StateFlow<LocationPermissionStatus> =
        _permissionStatus.asStateFlow()

    private val _locationState = MutableStateFlow(evaluateLocationState(_permissionStatus.value))
    override val locationState: StateFlow<RiderLocationState> =
        _locationState.asStateFlow()

    override fun checkPermissionStatus(): LocationPermissionStatus {
        val status = readPermissionStatus()
        _permissionStatus.value = status
        if (!status.isAnyGranted) {
            _locationState.value = RiderLocationState.PermissionMissing
        }
        return status
    }

    override fun refreshLocation(): RiderLocationState {
        val status = readPermissionStatus()
        _permissionStatus.value = status
        val state = evaluateLocationState(status)
        _locationState.value = state
        return state
    }

    private fun readPermissionStatus(): LocationPermissionStatus {
        val fineGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return LocationPermissionStatus(
            hasFineLocation = fineGranted,
            hasCoarseLocation = coarseGranted
        )
    }

    @SuppressLint("MissingPermission")
    private fun evaluateLocationState(status: LocationPermissionStatus): RiderLocationState {
        if (!status.isAnyGranted) {
            return RiderLocationState.PermissionMissing
        }

        val locationManager =
            appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return RiderLocationState.Unavailable

        val locationEnabled = try {
            LocationManagerCompat.isLocationEnabled(locationManager)
        } catch (_: RuntimeException) {
            false
        }
        if (!locationEnabled) {
            return RiderLocationState.Unavailable
        }

        val candidateProviders = buildList {
            if (status.hasFineLocation) {
                add(LocationManager.GPS_PROVIDER)
            }
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.PASSIVE_PROVIDER)
        }

        val availableProviders = try {
            locationManager.allProviders.toSet()
        } catch (_: RuntimeException) {
            emptySet()
        }

        var permissionDeniedBySystem = false
        val candidates = candidateProviders.mapNotNull { provider ->
            if (availableProviders.isNotEmpty() && provider !in availableProviders) {
                return@mapNotNull null
            }
            try {
                if (locationManager.isProviderEnabled(provider)) {
                    locationManager.getLastKnownLocation(provider)
                } else {
                    null
                }
            } catch (_: SecurityException) {
                permissionDeniedBySystem = true
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }

        if (permissionDeniedBySystem && candidates.isEmpty()) {
            return RiderLocationState.PermissionMissing
        }

        val best: Location = candidates
            .sortedWith(
                compareByDescending<Location> { it.time }
                    .thenBy { if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE }
            )
            .firstOrNull()
            ?: return RiderLocationState.Unavailable

        return RiderLocationState.Available(
            coordinates = RiderCoordinates(
                latitude = best.latitude,
                longitude = best.longitude,
                accuracyMeters = if (best.hasAccuracy()) best.accuracy else null,
                capturedAtMillis = best.time.takeIf { it > 0L }
            ),
            permissionStatus = status
        )
    }
}
