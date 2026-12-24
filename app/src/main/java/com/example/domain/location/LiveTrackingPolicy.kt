package com.example.domain.location

import com.example.data.model.RiderAvailability
import com.example.domain.auth.RiderAccountStatus
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

sealed interface FixFilterResult {
    data class Accepted(val fix: TrackingLocationFix) : FixFilterResult
    data object DiscardedMock : FixFilterResult
    data object DiscardedLowOrMissingAccuracy : FixFilterResult
    data object DiscardedInvalidCoordinates : FixFilterResult
    data object DiscardedStale : FixFilterResult
}

/**
 * Pure policy engine for live rider GPS tracking. Contains zero Android framework types
 * so every rule can be deterministically unit-tested on the JVM.
 */
object LiveTrackingPolicy {

    const val IDLE_INTERVAL_MILLIS: Long = 15_000L
    const val IDLE_MIN_DISTANCE_METERS: Float = 30f

    const val ACTIVE_INTERVAL_MILLIS: Long = 8_000L
    const val ACTIVE_MIN_DISTANCE_METERS: Float = 20f

    const val MAX_ACCURACY_METERS: Float = 50f
    const val MAX_FIX_AGE_MILLIS: Long = 60_000L

    const val UPLOAD_MIN_INTERVAL_MILLIS: Long = 8_000L
    const val UPLOAD_MIN_DISTANCE_METERS: Double = 15.0
    const val UPLOAD_FORCE_INTERVAL_MILLIS: Long = 60_000L

    const val BACKOFF_INITIAL_MILLIS: Long = 5_000L
    const val BACKOFF_MAX_MILLIS: Long = 60_000L

    private const val EARTH_RADIUS_METERS: Double = 6_371_000.0

    /**
     * Tracking is allowed ONLY when the signed-in rider is ACTIVE, foreground location
     * permission is granted, demo mode is OFF, and the rider is ONLINE_IDLE or has an active delivery.
     */
    fun shouldTrack(
        riderStatus: RiderAvailability,
        accountStatus: RiderAccountStatus?,
        hasPermission: Boolean,
        demoMode: Boolean,
        hasActiveDelivery: Boolean = false
    ): Boolean {
        if (demoMode) return false
        if (!hasPermission) return false
        if (accountStatus != RiderAccountStatus.ACTIVE) return false
        return riderStatus == RiderAvailability.ONLINE_IDLE ||
            riderStatus == RiderAvailability.ON_DELIVERY ||
            hasActiveDelivery
    }

    /**
     * Selects battery-aware location update profile based on delivery state.
     */
    fun requestProfile(hasActiveDelivery: Boolean): TrackingRequestProfile = if (hasActiveDelivery) {
        TrackingRequestProfile(
            priority = TrackingPriority.HIGH_ACCURACY,
            intervalMillis = ACTIVE_INTERVAL_MILLIS,
            minUpdateDistanceMeters = ACTIVE_MIN_DISTANCE_METERS
        )
    } else {
        TrackingRequestProfile(
            priority = TrackingPriority.BALANCED_POWER,
            intervalMillis = IDLE_INTERVAL_MILLIS,
            minUpdateDistanceMeters = IDLE_MIN_DISTANCE_METERS
        )
    }

    /**
     * Filters out mock fixes, missing/poor accuracy fixes (> 50m), invalid coordinates,
     * and timestamps older than 60s.
     */
    fun accept(
        location: TrackingLocationFix,
        nowMillis: Long
    ): FixFilterResult {
        if (location.isMock) {
            return FixFilterResult.DiscardedMock
        }
        if (
            !location.latitude.isFinite() ||
            !location.longitude.isFinite() ||
            location.latitude !in -90.0..90.0 ||
            location.longitude !in -180.0..180.0
        ) {
            return FixFilterResult.DiscardedInvalidCoordinates
        }
        val accuracy = location.accuracyMeters
        if (accuracy == null || !accuracy.isFinite() || accuracy < 0f || accuracy > MAX_ACCURACY_METERS) {
            return FixFilterResult.DiscardedLowOrMissingAccuracy
        }
        val ageMillis = nowMillis - location.recordedAtMillis
        if (ageMillis > MAX_FIX_AGE_MILLIS) {
            return FixFilterResult.DiscardedStale
        }
        return FixFilterResult.Accepted(location)
    }

    /**
     * Upload rate-limiter: allows uploading at most once every 8s, and only when the rider
     * moved at least 15m or 60s passed since the last successful upload.
     */
    fun uploadGate(
        candidate: TrackingLocationFix,
        lastUploaded: TrackingLocationFix?,
        lastUploadedAtMillis: Long?,
        nowMillis: Long
    ): Boolean {
        if (lastUploadedAtMillis != null && nowMillis - lastUploadedAtMillis < UPLOAD_MIN_INTERVAL_MILLIS) {
            return false
        }
        if (lastUploaded == null || lastUploadedAtMillis == null) {
            return true
        }
        if (nowMillis - lastUploadedAtMillis >= UPLOAD_FORCE_INTERVAL_MILLIS) {
            return true
        }
        val distanceMeters = haversineDistanceMeters(
            lat1 = lastUploaded.latitude,
            lng1 = lastUploaded.longitude,
            lat2 = candidate.latitude,
            lng2 = candidate.longitude
        )
        return distanceMeters >= UPLOAD_MIN_DISTANCE_METERS
    }

    /**
     * Computes capped exponential backoff delay after consecutive network failures.
     */
    fun computeBackoffMillis(consecutiveFailures: Int): Long {
        if (consecutiveFailures <= 0) return 0L
        val shift = (consecutiveFailures - 1).coerceAtMost(4)
        val delay = BACKOFF_INITIAL_MILLIS * (1L shl shift)
        return delay.coerceAtMost(BACKOFF_MAX_MILLIS)
    }

    /**
     * Great-circle distance in meters using the Haversine formula (pure math, no Android types).
     */
    fun haversineDistanceMeters(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)
        val a = sin(dLat / 2.0).pow(2) +
            cos(rLat1) * cos(rLat2) * sin(dLng / 2.0).pow(2)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_METERS * c
    }
}
