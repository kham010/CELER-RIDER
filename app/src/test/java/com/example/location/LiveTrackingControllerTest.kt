package com.example.location

import com.example.data.model.RiderAvailability
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.location.LiveTrackingController
import com.example.domain.location.LiveTrackingUiStatus
import com.example.domain.location.LocationSource
import com.example.domain.location.RiderLocationUploader
import com.example.domain.location.TrackingLocationFix
import com.example.domain.location.TrackingPriority
import com.example.domain.location.TrackingRequestProfile
import com.example.domain.location.TrackingUploadResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeLocationSource : LocationSource {
    val flow = MutableSharedFlow<TrackingLocationFix>(extraBufferCapacity = 16)
    val requestedProfiles = mutableListOf<TrackingRequestProfile>()
    var activeCollectors = 0

    override fun locationUpdates(profile: TrackingRequestProfile): Flow<TrackingLocationFix> {
        requestedProfiles.add(profile)
        return kotlinx.coroutines.flow.flow {
            activeCollectors++
            try {
                flow.collect { emit(it) }
            } finally {
                activeCollectors--
            }
        }
    }
}

private class FakeLocationUploader : RiderLocationUploader {
    val uploadedFixes = mutableListOf<TrackingLocationFix>()
    var clearCalls = 0
    var nextReportResult: TrackingUploadResult = TrackingUploadResult.Success
    var nextClearResult: TrackingUploadResult = TrackingUploadResult.Success

    override suspend fun reportLocation(fix: TrackingLocationFix): TrackingUploadResult {
        uploadedFixes.add(fix)
        return nextReportResult
    }

    override suspend fun clearMyLocation(): TrackingUploadResult {
        clearCalls++
        return nextClearResult
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTrackingControllerTest {

    private var fakeNow = 1_750_000_000_000L

    private fun fix(
        lat: Double = 33.589886,
        lng: Double = -7.603869,
        accuracy: Float? = 12f,
        recordedAt: Long = fakeNow,
        isMock: Boolean = false
    ) = TrackingLocationFix(
        latitude = lat,
        longitude = lng,
        accuracyMeters = accuracy,
        bearingDegrees = 90f,
        speedMps = 4.5f,
        recordedAtMillis = recordedAt,
        isMock = isMock
    )

    @Test
    fun startsWhenOnlineActiveAndPermitted_switchesProfileOnDelivery() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeLocationSource()
        val uploader = FakeLocationUploader()
        var startCalls = 0
        var stopCalls = 0

        val testScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        try {
            val controller = LiveTrackingController(
                locationSource = source,
                uploader = uploader,
                scope = testScope,
                clock = { fakeNow },
                onRequestStartService = { startCalls++ },
                onRequestStopService = { stopCalls++ }
            )

        val shouldRun = controller.updateConditions(
            riderStatus = RiderAvailability.ONLINE_IDLE,
            accountStatus = RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = true,
            allowStartService = true
        )
        advanceUntilIdle()

        assertTrue(shouldRun)
        assertEquals(1, startCalls)
        assertEquals(TrackingPriority.BALANCED_POWER, source.requestedProfiles.last().priority)
        assertEquals(LiveTrackingUiStatus.WaitingForSignal, controller.state.value.status)

        // Emit valid fix -> uploaded and status becomes Active
        source.flow.emit(fix())
        advanceUntilIdle()
        assertEquals(1, uploader.uploadedFixes.size)
        assertEquals(LiveTrackingUiStatus.Active(fakeNow), controller.state.value.status)

        // Transition to active delivery -> switches to HIGH_ACCURACY profile
        controller.updateConditions(
            riderStatus = RiderAvailability.ON_DELIVERY,
            accountStatus = RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = true,
            isNetworkOnline = true
        )
        advanceUntilIdle()
            assertEquals(TrackingPriority.HIGH_ACCURACY, source.requestedProfiles.last().priority)
            assertEquals(8_000L, source.requestedProfiles.last().intervalMillis)
            assertEquals(0, stopCalls)
        } finally {
            testScope.cancel()
        }
    }

    @Test
    fun stopsOnOfflineSignOutPermissionLossAndNonActive() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeLocationSource()
        val uploader = FakeLocationUploader()
        var stopCalls = 0

        val controller = LiveTrackingController(
            locationSource = source,
            uploader = uploader,
            scope = backgroundScope,
            clock = { fakeNow },
            onRequestStopService = { stopCalls++ }
        )

        // Start tracking
        controller.updateConditions(
            RiderAvailability.ONLINE_IDLE,
            RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = true
        )
        advanceUntilIdle()
        assertTrue(controller.state.value.isTrackingActive)

        // Permission revoked -> stops immediately
        controller.updateConditions(
            RiderAvailability.ONLINE_IDLE,
            RiderAccountStatus.ACTIVE,
            hasPermission = false,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = true
        )
        advanceUntilIdle()
        assertFalse(controller.state.value.isTrackingActive)
        assertEquals(LiveTrackingUiStatus.PermissionMissing, controller.state.value.status)
        assertEquals(1, stopCalls)

        // Restart then non-ACTIVE -> stops
        controller.updateConditions(
            RiderAvailability.ONLINE_IDLE,
            RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = true
        )
        advanceUntilIdle()
        controller.updateConditions(
            RiderAvailability.ONLINE_IDLE,
            RiderAccountStatus.SUSPENDED,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = true
        )
        advanceUntilIdle()
        assertFalse(controller.state.value.isTrackingActive)
        assertEquals(2, stopCalls)

        // Go offline -> calls clearMyLocation best effort
        controller.onGoingOffline()
        advanceUntilIdle()
        assertEquals(1, uploader.clearCalls)
        assertEquals(3, stopCalls)

        // Sign out -> calls clearMyLocation best effort
        controller.onSignOut()
        advanceUntilIdle()
        assertEquals(2, uploader.clearCalls)
        assertEquals(4, stopCalls)
    }

    @Test
    fun demoMode_neverStartsUploadsOrClearsRemoteLocation() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeLocationSource()
        val uploader = FakeLocationUploader()
        var startCalls = 0

        val controller = LiveTrackingController(
            locationSource = source,
            uploader = uploader,
            scope = backgroundScope,
            clock = { fakeNow },
            onRequestStartService = { startCalls++ }
        )

        val running = controller.updateConditions(
            riderStatus = RiderAvailability.ONLINE_IDLE,
            accountStatus = RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = true,
            hasActiveDelivery = true,
            isNetworkOnline = true,
            allowStartService = true
        )
        advanceUntilIdle()

        assertFalse(running)
        assertEquals(0, startCalls)
        assertTrue(source.requestedProfiles.isEmpty())

        controller.onGoingOffline()
        controller.onSignOut()
        advanceUntilIdle()
        assertEquals(0, uploader.clearCalls)
        assertEquals(0, uploader.uploadedFixes.size)
    }

    @Test
    fun mockLocations_incrementCounterAndNeverUpload() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeLocationSource()
        val uploader = FakeLocationUploader()

        val controller = LiveTrackingController(
            locationSource = source,
            uploader = uploader,
            scope = backgroundScope,
            clock = { fakeNow }
        )

        controller.updateConditions(
            RiderAvailability.ONLINE_IDLE,
            RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = true
        )
        advanceUntilIdle()

        source.flow.emit(fix(isMock = true))
        source.flow.emit(fix(isMock = true))
        advanceUntilIdle()

        assertEquals(0, uploader.uploadedFixes.size)
        assertEquals(2, controller.state.value.mockDetectedCount)
        assertEquals(LiveTrackingUiStatus.MockLocationDetected(2), controller.state.value.status)
    }

    @Test
    fun errorMapping_notActiveStopsService_staleDrops_networkBackoffKeepsLatestOnly() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeLocationSource()
        val uploader = FakeLocationUploader()
        var stopCalls = 0
        var notActiveCalls = 0

        val controller = LiveTrackingController(
            locationSource = source,
            uploader = uploader,
            scope = backgroundScope,
            clock = { fakeNow },
            onRequestStopService = { stopCalls++ },
            onNotActiveDetected = { notActiveCalls++ }
        )

        controller.updateConditions(
            RiderAvailability.ONLINE_IDLE,
            RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = true
        )
        advanceUntilIdle()

        // 1) Network error -> keeps latest fix in memory & backs off 5s
        uploader.nextReportResult = TrackingUploadResult.NetworkError
        val firstFail = fix(lat = 33.5900)
        source.flow.emit(firstFail)
        advanceUntilIdle()
        assertEquals(1, uploader.uploadedFixes.size)
        assertNotNull(controller.getPendingRetryFixForTesting())
        assertTrue(controller.state.value.status is LiveTrackingUiStatus.PausedNoConnection)

        // Newer fix within 5s backoff replaces pending fix without uploading yet
        fakeNow += 3_000L
        val newerPending = fix(lat = 33.5910, recordedAt = fakeNow)
        source.flow.emit(newerPending)
        advanceUntilIdle()
        assertEquals(1, uploader.uploadedFixes.size)
        assertEquals(newerPending, controller.getPendingRetryFixForTesting())

        // After 8s min interval & backoff passed -> retries with latest fix and succeeds
        fakeNow += 6_000L
        uploader.nextReportResult = TrackingUploadResult.Success
        val retryFix = fix(lat = 33.5920, recordedAt = fakeNow)
        source.flow.emit(retryFix)
        advanceUntilIdle()
        assertEquals(2, uploader.uploadedFixes.size)
        assertEquals(retryFix, uploader.uploadedFixes.last())
        assertNull(controller.getPendingRetryFixForTesting())
        assertEquals(LiveTrackingUiStatus.Active(fakeNow), controller.state.value.status)

        // 2) Stale/future timestamp -> dropped cleanly (no pending retry)
        fakeNow += 65_000L
        uploader.nextReportResult = TrackingUploadResult.StaleOrFutureTimestamp
        source.flow.emit(fix(lat = 33.5930, recordedAt = fakeNow))
        advanceUntilIdle()
        assertNull(controller.getPendingRetryFixForTesting())
        assertEquals(TrackingUploadResult.StaleOrFutureTimestamp, controller.state.value.lastUploadError)

        // 3) not_active -> stops tracking & service and notifies callback
        fakeNow += 65_000L
        uploader.nextReportResult = TrackingUploadResult.NotActive
        source.flow.emit(fix(lat = 33.5940, recordedAt = fakeNow))
        advanceUntilIdle()
        assertFalse(controller.state.value.isTrackingActive)
        assertEquals(LiveTrackingUiStatus.StoppedNotActive, controller.state.value.status)
        assertEquals(1, notActiveCalls)
        assertEquals(1, stopCalls)
    }

    @Test
    fun offlineConnection_pausesUploadsAndKeepsOnlyLatestPoint() = runTest(UnconfinedTestDispatcher()) {
        val source = FakeLocationSource()
        val uploader = FakeLocationUploader()

        val controller = LiveTrackingController(
            locationSource = source,
            uploader = uploader,
            scope = backgroundScope,
            clock = { fakeNow }
        )

        controller.updateConditions(
            RiderAvailability.ONLINE_IDLE,
            RiderAccountStatus.ACTIVE,
            hasPermission = true,
            demoMode = false,
            hasActiveDelivery = false,
            isNetworkOnline = false
        )
        advanceUntilIdle()

        val p1 = fix(lat = 33.5890)
        val p2 = fix(lat = 33.5950)
        source.flow.emit(p1)
        source.flow.emit(p2)
        advanceUntilIdle()

        assertEquals(0, uploader.uploadedFixes.size)
        assertEquals(p2, controller.getPendingRetryFixForTesting())
        assertEquals(LiveTrackingUiStatus.PausedNoConnection(null), controller.state.value.status)
    }
}
