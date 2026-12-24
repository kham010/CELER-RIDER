package com.example.domain.location

import com.example.data.model.RiderAvailability
import com.example.domain.auth.RiderAccountStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates live GPS collection, policy filtering, single-point in-memory retry with backoff,
 * and upload state without Room persistence, queues, or sensitive logging.
 */
class LiveTrackingController(
    private val locationSource: LocationSource,
    private val uploader: RiderLocationUploader,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onRequestStartService: () -> Unit = {},
    private val onRequestStopService: () -> Unit = {},
    private val onNotActiveDetected: () -> Unit = {}
) {
    private val _state = MutableStateFlow(LocationTrackingUiState())
    val state: StateFlow<LocationTrackingUiState> = _state.asStateFlow()

    private var collectionJob: Job? = null
    private var currentProfile: TrackingRequestProfile? = null
    private var lastUploadedFix: TrackingLocationFix? = null
    private var lastUploadedAtMillis: Long? = null
    private var lastUploadAttemptAtMillis: Long? = null
    private var pendingRetryFix: TrackingLocationFix? = null
    private var consecutiveNetworkFailures: Int = 0
    private var nextAllowedRetryAtMillis: Long = 0L
    private var isNetworkOnline: Boolean = true
    private var wasStoppedForNotActive: Boolean = false
    private var lastShouldTrack: Boolean = false
    private var lastDemoMode: Boolean = false
    private var lastRiderStatus: RiderAvailability = RiderAvailability.OFFLINE

    /**
     * Re-evaluates tracking eligibility and switches profile or starts/stops collection as needed.
     * Set [allowStartService] to true strictly from foreground UI actions (e.g. going online).
     */
    fun updateConditions(
        riderStatus: RiderAvailability,
        accountStatus: RiderAccountStatus?,
        hasPermission: Boolean,
        demoMode: Boolean,
        hasActiveDelivery: Boolean,
        isNetworkOnline: Boolean,
        allowStartService: Boolean = false
    ): Boolean {
        val previouslyOnline = this.isNetworkOnline
        this.isNetworkOnline = isNetworkOnline
        lastDemoMode = demoMode
        lastRiderStatus = riderStatus

        val eligible = LiveTrackingPolicy.shouldTrack(
            riderStatus = riderStatus,
            accountStatus = accountStatus,
            hasPermission = hasPermission,
            demoMode = demoMode,
            hasActiveDelivery = hasActiveDelivery
        )

        if (accountStatus == RiderAccountStatus.ACTIVE && wasStoppedForNotActive && riderStatus == RiderAvailability.OFFLINE) {
            wasStoppedForNotActive = false
        }

        val shouldRun = eligible && !wasStoppedForNotActive
        if (!shouldRun) {
            val wasTracking = collectionJob != null || lastShouldTrack
            stopCollection(resetMockCount = !hasPermission || demoMode || riderStatus == RiderAvailability.OFFLINE)
            lastShouldTrack = false
            val nextStatus = when {
                wasStoppedForNotActive -> LiveTrackingUiStatus.StoppedNotActive
                !hasPermission -> LiveTrackingUiStatus.PermissionMissing
                else -> LiveTrackingUiStatus.Inactive
            }
            _state.update {
                it.copy(
                    status = nextStatus,
                    isTrackingActive = false,
                    activeProfile = null
                )
            }
            if (wasTracking) {
                onRequestStopService()
            }
            return false
        }

        lastShouldTrack = true
        val desiredProfile = LiveTrackingPolicy.requestProfile(hasActiveDelivery)
        if (!isNetworkOnline) {
            _state.update {
                it.copy(
                    status = LiveTrackingUiStatus.PausedNoConnection(lastUploadedAtMillis),
                    isTrackingActive = true,
                    activeProfile = desiredProfile
                )
            }
        } else if (!previouslyOnline && isNetworkOnline) {
            val current = _state.value.status
            if (current is LiveTrackingUiStatus.PausedNoConnection) {
                _state.update {
                    it.copy(
                        status = lastUploadedAtMillis?.let { ts -> LiveTrackingUiStatus.Active(ts) }
                            ?: LiveTrackingUiStatus.WaitingForSignal
                    )
                }
            }
        }

        if (allowStartService && !_state.value.isServiceRunning) {
            onRequestStartService()
        }

        if (collectionJob == null || currentProfile != desiredProfile) {
            startCollection(desiredProfile)
        }
        return true
    }

    /**
     * Explicit start entry point invoked by the foreground location service once started.
     */
    fun onServiceStarted() {
        _state.update { it.copy(isServiceRunning = true) }
    }

    /**
     * Stops collection and notifies observers when the foreground service is destroyed.
     */
    fun onServiceStopped() {
        stopCollection(resetMockCount = false)
        _state.update {
            it.copy(
                isServiceRunning = false,
                isTrackingActive = false,
                activeProfile = null,
                status = if (it.status is LiveTrackingUiStatus.StoppedNotActive ||
                    it.status is LiveTrackingUiStatus.PermissionMissing
                ) {
                    it.status
                } else {
                    LiveTrackingUiStatus.Inactive
                }
            )
        }
    }

    /**
     * Stops tracking and clears the stored position on the backend (best effort).
     * Never calls the backend when demo mode is enabled.
     */
    fun onGoingOffline() {
        val skipRemote = lastDemoMode
        wasStoppedForNotActive = false
        stopCollection(resetMockCount = true)
        lastShouldTrack = false
        clearInMemoryTrackingState()
        _state.update {
            it.copy(
                status = LiveTrackingUiStatus.Inactive,
                isTrackingActive = false,
                activeProfile = null,
                lastUploadedAtMillis = null,
                mockDetectedCount = 0,
                lastUploadError = null
            )
        }
        onRequestStopService()
        if (!skipRemote) {
            scope.launch {
                runCatching { uploader.clearMyLocation() }
            }
        }
    }

    /**
     * Stops tracking on sign-out and attempts best-effort deletion of the server location.
     * Never calls the backend when demo mode is enabled.
     */
    fun onSignOut() {
        val skipRemote = lastDemoMode
        wasStoppedForNotActive = false
        stopCollection(resetMockCount = true)
        lastShouldTrack = false
        clearInMemoryTrackingState()
        _state.update {
            it.copy(
                status = LiveTrackingUiStatus.Inactive,
                isTrackingActive = false,
                activeProfile = null,
                lastUploadedAtMillis = null,
                mockDetectedCount = 0,
                lastUploadError = null
            )
        }
        onRequestStopService()
        if (!skipRemote) {
            scope.launch {
                runCatching { uploader.clearMyLocation() }
            }
        }
    }

    fun setNotificationHidden(hidden: Boolean) {
        _state.update { it.copy(notificationHidden = hidden) }
    }

    internal fun clearPendingForTesting() {
        pendingRetryFix = null
    }

    internal fun getPendingRetryFixForTesting(): TrackingLocationFix? = pendingRetryFix

    private fun startCollection(profile: TrackingRequestProfile) {
        collectionJob?.cancel()
        currentProfile = profile
        _state.update {
            it.copy(
                isTrackingActive = true,
                activeProfile = profile,
                status = when {
                    !isNetworkOnline -> LiveTrackingUiStatus.PausedNoConnection(lastUploadedAtMillis)
                    it.mockDetectedCount > 0 && lastUploadedAtMillis == null ->
                        LiveTrackingUiStatus.MockLocationDetected(it.mockDetectedCount)
                    lastUploadedAtMillis != null -> LiveTrackingUiStatus.Active(lastUploadedAtMillis!!)
                    else -> LiveTrackingUiStatus.WaitingForSignal
                }
            )
        }
        collectionJob = scope.launch {
            try {
                locationSource.locationUpdates(profile).collect { fix ->
                    handleIncomingFix(fix)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Swallow unexpected source errors without logging coordinates or leaking tokens.
                _state.update {
                    if (it.isTrackingActive) {
                        it.copy(status = LiveTrackingUiStatus.WaitingForSignal)
                    } else {
                        it
                    }
                }
            }
        }
    }

    private suspend fun handleIncomingFix(fix: TrackingLocationFix) {
        if (lastDemoMode || !lastShouldTrack || wasStoppedForNotActive) return

        val now = clock()
        when (val result = LiveTrackingPolicy.accept(fix, now)) {
            FixFilterResult.DiscardedMock -> {
                val nextCount = _state.value.mockDetectedCount + 1
                _state.update {
                    it.copy(
                        mockDetectedCount = nextCount,
                        status = LiveTrackingUiStatus.MockLocationDetected(nextCount)
                    )
                }
                return
            }
            FixFilterResult.DiscardedLowOrMissingAccuracy,
            FixFilterResult.DiscardedInvalidCoordinates,
            FixFilterResult.DiscardedStale -> return
            is FixFilterResult.Accepted -> Unit
        }

        if (!isNetworkOnline) {
            // Keep ONLY the latest accepted point in memory; no queue or Room storage.
            pendingRetryFix = fix
            _state.update {
                it.copy(status = LiveTrackingUiStatus.PausedNoConnection(lastUploadedAtMillis))
            }
            return
        }

        val hasPendingRetry = pendingRetryFix != null
        if (hasPendingRetry) {
            // Replace older failed point with the latest accepted fix.
            pendingRetryFix = fix
            if (now < nextAllowedRetryAtMillis) {
                return
            }
            val lastAttempt = lastUploadAttemptAtMillis
            if (lastAttempt != null && now - lastAttempt < LiveTrackingPolicy.UPLOAD_MIN_INTERVAL_MILLIS) {
                return
            }
        } else {
            val gatePassed = LiveTrackingPolicy.uploadGate(
                candidate = fix,
                lastUploaded = lastUploadedFix,
                lastUploadedAtMillis = lastUploadedAtMillis,
                nowMillis = now
            )
            if (!gatePassed) {
                return
            }
        }

        lastUploadAttemptAtMillis = now
        val uploadResult = uploader.reportLocation(fix)
        handleUploadResult(fix = fix, result = uploadResult, nowMillis = now)
    }

    private fun handleUploadResult(
        fix: TrackingLocationFix,
        result: TrackingUploadResult,
        nowMillis: Long
    ) {
        when (result) {
            TrackingUploadResult.Success -> {
                pendingRetryFix = null
                consecutiveNetworkFailures = 0
                nextAllowedRetryAtMillis = 0L
                lastUploadedFix = fix
                lastUploadedAtMillis = nowMillis
                _state.update {
                    it.copy(
                        status = LiveTrackingUiStatus.Active(nowMillis),
                        lastUploadedAtMillis = nowMillis,
                        lastUploadError = null
                    )
                }
            }
            TrackingUploadResult.NotActive -> {
                pendingRetryFix = null
                consecutiveNetworkFailures = 0
                nextAllowedRetryAtMillis = 0L
                wasStoppedForNotActive = true
                lastShouldTrack = false
                stopCollection(resetMockCount = false)
                _state.update {
                    it.copy(
                        status = LiveTrackingUiStatus.StoppedNotActive,
                        isTrackingActive = false,
                        activeProfile = null,
                        lastUploadError = TrackingUploadResult.NotActive
                    )
                }
                onNotActiveDetected()
                onRequestStopService()
            }
            TrackingUploadResult.StaleOrFutureTimestamp -> {
                // Drop the rejected point immediately; wait for a fresh fix.
                pendingRetryFix = null
                _state.update {
                    it.copy(lastUploadError = TrackingUploadResult.StaleOrFutureTimestamp)
                }
            }
            TrackingUploadResult.InvalidCoordinates -> {
                pendingRetryFix = null
                _state.update {
                    it.copy(lastUploadError = TrackingUploadResult.InvalidCoordinates)
                }
            }
            TrackingUploadResult.Unauthenticated -> {
                pendingRetryFix = null
                lastShouldTrack = false
                stopCollection(resetMockCount = false)
                _state.update {
                    it.copy(
                        status = LiveTrackingUiStatus.Inactive,
                        isTrackingActive = false,
                        activeProfile = null,
                        lastUploadError = TrackingUploadResult.Unauthenticated
                    )
                }
                onRequestStopService()
            }
            TrackingUploadResult.NetworkError,
            is TrackingUploadResult.UnknownError -> {
                pendingRetryFix = fix
                consecutiveNetworkFailures += 1
                val delayMs = LiveTrackingPolicy.computeBackoffMillis(consecutiveNetworkFailures)
                nextAllowedRetryAtMillis = nowMillis + delayMs
                _state.update {
                    it.copy(
                        status = LiveTrackingUiStatus.PausedNoConnection(lastUploadedAtMillis),
                        lastUploadError = result
                    )
                }
            }
        }
    }

    private fun stopCollection(resetMockCount: Boolean) {
        collectionJob?.cancel()
        collectionJob = null
        currentProfile = null
        if (resetMockCount) {
            _state.update { it.copy(mockDetectedCount = 0) }
        }
    }

    private fun clearInMemoryTrackingState() {
        lastUploadedFix = null
        lastUploadedAtMillis = null
        lastUploadAttemptAtMillis = null
        pendingRetryFix = null
        consecutiveNetworkFailures = 0
        nextAllowedRetryAtMillis = 0L
    }
}
