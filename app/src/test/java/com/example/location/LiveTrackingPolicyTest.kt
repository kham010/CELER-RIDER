package com.example.location

import com.example.data.location.SupabaseRiderLocationUploader
import com.example.data.model.RiderAvailability
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.location.FixFilterResult
import com.example.domain.location.LiveTrackingPolicy
import com.example.domain.location.TrackingLocationFix
import com.example.domain.location.TrackingPriority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTrackingPolicyTest {

    private val baseTime = 1_750_000_000_000L

    @Test
    fun shouldTrack_exhaustiveCombinationMatrix() {
        val statuses = RiderAvailability.entries
        val accounts = listOf<RiderAccountStatus?>(null) + RiderAccountStatus.entries
        val booleans = listOf(false, true)

        for (riderStatus in statuses) {
            for (account in accounts) {
                for (hasPerm in booleans) {
                    for (demo in booleans) {
                        for (hasActive in booleans) {
                            val expected = (account == RiderAccountStatus.ACTIVE) &&
                                hasPerm &&
                                !demo &&
                                (riderStatus == RiderAvailability.ONLINE_IDLE ||
                                    riderStatus == RiderAvailability.ON_DELIVERY ||
                                    hasActive)
                            val actual = LiveTrackingPolicy.shouldTrack(
                                riderStatus = riderStatus,
                                accountStatus = account,
                                hasPermission = hasPerm,
                                demoMode = demo,
                                hasActiveDelivery = hasActive
                            )
                            assertEquals(
                                "Mismatch for rider=$riderStatus account=$account perm=$hasPerm demo=$demo active=$hasActive",
                                expected,
                                actual
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun requestProfile_returnsIdleAndActiveProfiles() {
        val idle = LiveTrackingPolicy.requestProfile(hasActiveDelivery = false)
        assertEquals(TrackingPriority.BALANCED_POWER, idle.priority)
        assertEquals(15_000L, idle.intervalMillis)
        assertEquals(30f, idle.minUpdateDistanceMeters)

        val active = LiveTrackingPolicy.requestProfile(hasActiveDelivery = true)
        assertEquals(TrackingPriority.HIGH_ACCURACY, active.priority)
        assertEquals(8_000L, active.intervalMillis)
        assertEquals(20f, active.minUpdateDistanceMeters)
    }

    @Test
    fun accept_filtersMockAccuracyCoordinatesAndStaleness() {
        val valid = TrackingLocationFix(
            latitude = 33.589886,
            longitude = -7.603869,
            accuracyMeters = 50f,
            recordedAtMillis = baseTime - 60_000L,
            isMock = false
        )
        assertTrue(LiveTrackingPolicy.accept(valid, baseTime) is FixFilterResult.Accepted)

        assertEquals(
            FixFilterResult.DiscardedMock,
            LiveTrackingPolicy.accept(valid.copy(isMock = true), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedLowOrMissingAccuracy,
            LiveTrackingPolicy.accept(valid.copy(accuracyMeters = null), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedLowOrMissingAccuracy,
            LiveTrackingPolicy.accept(valid.copy(accuracyMeters = 50.1f), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedLowOrMissingAccuracy,
            LiveTrackingPolicy.accept(valid.copy(accuracyMeters = -1f), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedLowOrMissingAccuracy,
            LiveTrackingPolicy.accept(valid.copy(accuracyMeters = Float.NaN), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedStale,
            LiveTrackingPolicy.accept(valid.copy(recordedAtMillis = baseTime - 60_001L), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedInvalidCoordinates,
            LiveTrackingPolicy.accept(valid.copy(latitude = 95.0), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedInvalidCoordinates,
            LiveTrackingPolicy.accept(valid.copy(longitude = -181.0), baseTime)
        )
        assertEquals(
            FixFilterResult.DiscardedInvalidCoordinates,
            LiveTrackingPolicy.accept(valid.copy(latitude = Double.NaN), baseTime)
        )
    }

    @Test
    fun uploadGate_enforcesMinIntervalDistanceAndHeartbeat() {
        val start = TrackingLocationFix(
            latitude = 33.589886,
            longitude = -7.603869,
            accuracyMeters = 10f,
            recordedAtMillis = baseTime
        )
        // First fix is always uploaded
        assertTrue(LiveTrackingPolicy.uploadGate(start, null, null, baseTime))

        // Farther away (~100m), but < 8s since last upload -> blocked
        val farPoint = start.copy(latitude = 33.5908, recordedAtMillis = baseTime + 7_999L)
        assertFalse(LiveTrackingPolicy.uploadGate(farPoint, start, baseTime, baseTime + 7_999L))

        // ~5m away, 10s elapsed -> blocked (neither >= 15m nor >= 60s)
        val nearbyPoint = start.copy(latitude = 33.58993, recordedAtMillis = baseTime + 10_000L)
        assertTrue(
            LiveTrackingPolicy.haversineDistanceMeters(
                start.latitude, start.longitude, nearbyPoint.latitude, nearbyPoint.longitude
            ) < 15.0
        )
        assertFalse(LiveTrackingPolicy.uploadGate(nearbyPoint, start, baseTime, baseTime + 10_000L))

        // ~20m away, 8s elapsed -> allowed
        val movedPoint = start.copy(latitude = 33.59008, recordedAtMillis = baseTime + 8_000L)
        assertTrue(
            LiveTrackingPolicy.haversineDistanceMeters(
                start.latitude, start.longitude, movedPoint.latitude, movedPoint.longitude
            ) >= 15.0
        )
        assertTrue(LiveTrackingPolicy.uploadGate(movedPoint, start, baseTime, baseTime + 8_000L))

        // Same spot, 60s elapsed -> allowed heartbeat
        assertTrue(LiveTrackingPolicy.uploadGate(start, start, baseTime, baseTime + 60_000L))
    }

    @Test
    fun computeBackoffMillis_capsAt60Seconds() {
        assertEquals(0L, LiveTrackingPolicy.computeBackoffMillis(0))
        assertEquals(5_000L, LiveTrackingPolicy.computeBackoffMillis(1))
        assertEquals(10_000L, LiveTrackingPolicy.computeBackoffMillis(2))
        assertEquals(20_000L, LiveTrackingPolicy.computeBackoffMillis(3))
        assertEquals(40_000L, LiveTrackingPolicy.computeBackoffMillis(4))
        assertEquals(60_000L, LiveTrackingPolicy.computeBackoffMillis(5))
        assertEquals(60_000L, LiveTrackingPolicy.computeBackoffMillis(20))
    }

    @Test
    fun formatIso8601Utc_formatsDeterministically() {
        assertEquals("1970-01-01T00:00:00.000Z", SupabaseRiderLocationUploader.formatIso8601Utc(0L))
        assertEquals("2025-06-15T15:06:40.000Z", SupabaseRiderLocationUploader.formatIso8601Utc(1_750_000_000_000L))
    }
}
