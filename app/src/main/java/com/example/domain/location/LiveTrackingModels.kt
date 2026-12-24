package com.example.domain.location

import kotlinx.coroutines.flow.Flow

/**
 * Pure Kotlin representation of a GPS location fix (no Android framework types).
 */
data class TrackingLocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float? = null,
    val bearingDegrees: Float? = null,
    val speedMps: Float? = null,
    val recordedAtMillis: Long,
    val isMock: Boolean = false
)

enum class TrackingPriority {
    BALANCED_POWER,
    HIGH_ACCURACY
}

data class TrackingRequestProfile(
    val priority: TrackingPriority,
    val intervalMillis: Long,
    val minUpdateDistanceMeters: Float
)

sealed interface TrackingUploadResult {
    data object Success : TrackingUploadResult
    data object Unauthenticated : TrackingUploadResult
    data object NotActive : TrackingUploadResult
    data object InvalidCoordinates : TrackingUploadResult
    data object StaleOrFutureTimestamp : TrackingUploadResult
    data object NetworkError : TrackingUploadResult
    data class UnknownError(val safeCode: String? = null) : TrackingUploadResult
}

sealed interface LiveTrackingUiStatus {
    data object Inactive : LiveTrackingUiStatus
    data object WaitingForSignal : LiveTrackingUiStatus
    data class Active(val lastUploadedAtMillis: Long) : LiveTrackingUiStatus
    data object PermissionMissing : LiveTrackingUiStatus
    data class MockLocationDetected(val mockCount: Int) : LiveTrackingUiStatus
    data class PausedNoConnection(val lastUploadedAtMillis: Long?) : LiveTrackingUiStatus
    data object StoppedNotActive : LiveTrackingUiStatus
}

data class LocationTrackingUiState(
    val status: LiveTrackingUiStatus = LiveTrackingUiStatus.Inactive,
    val isTrackingActive: Boolean = false,
    val isServiceRunning: Boolean = false,
    val activeProfile: TrackingRequestProfile? = null,
    val lastUploadedAtMillis: Long? = null,
    val mockDetectedCount: Int = 0,
    val notificationHidden: Boolean = false,
    val lastUploadError: TrackingUploadResult? = null
)

interface LocationSource {
    fun locationUpdates(profile: TrackingRequestProfile): Flow<TrackingLocationFix>
}

interface RiderLocationUploader {
    suspend fun reportLocation(fix: TrackingLocationFix): TrackingUploadResult
    suspend fun clearMyLocation(): TrackingUploadResult
}
