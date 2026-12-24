package com.example.domain.location

import kotlinx.coroutines.flow.StateFlow

data class RiderCoordinates(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float? = null,
    val capturedAtMillis: Long? = null
)

data class LocationPermissionStatus(
    val hasFineLocation: Boolean,
    val hasCoarseLocation: Boolean
) {
    val isAnyGranted: Boolean
        get() = hasFineLocation || hasCoarseLocation
}

sealed interface RiderLocationState {
    data object PermissionMissing : RiderLocationState
    data object Unavailable : RiderLocationState
    data class Available(
        val coordinates: RiderCoordinates,
        val permissionStatus: LocationPermissionStatus
    ) : RiderLocationState
}

interface RiderLocationProvider {
    val permissionStatus: StateFlow<LocationPermissionStatus>
    val locationState: StateFlow<RiderLocationState>

    fun checkPermissionStatus(): LocationPermissionStatus
    fun refreshLocation(): RiderLocationState
}
