package com.example.data.dispatch

import com.example.data.model.DeliveryOffer
import com.example.data.model.RiderAvailability
import com.example.domain.OfferExpirationEvaluator
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.dispatch.DispatchError
import com.example.domain.dispatch.DispatchGateway
import com.example.domain.dispatch.DispatchRealtimeSource
import com.example.domain.dispatch.DispatchResult
import com.example.domain.dispatch.DispatchUserNotice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class DispatchSubscriptionConditions(
    val riderId: String? = null,
    val availability: RiderAvailability = RiderAvailability.OFFLINE,
    val accountStatus: RiderAccountStatus? = null,
    val demoMode: Boolean = false,
    val isAppInForeground: Boolean = false,
    val isNetworkOnline: Boolean = true
) {
    val shouldListen: Boolean
        get() = !riderId.isNullOrBlank() &&
            availability == RiderAvailability.ONLINE_IDLE &&
            accountStatus == RiderAccountStatus.ACTIVE &&
            !demoMode &&
            isAppInForeground &&
            isNetworkOnline
}

/**
 * Coordinates live dispatch offer fetching via:
 * (a) immediate `get_current_offer()` when entering `ONLINE_IDLE`,
 * (b) Realtime `postgres_changes` listener on `delivery_offers` (payload ignored -> always refetch),
 * (c) periodic foreground polling fallback every [pollIntervalMillis] (10s default),
 * (d) immediate unsubscribe/cancel when offline, signed out, non-ACTIVE, on delivery, demo, or backgrounded.
 *
 * Also tracks server clock offset so [OfferExpirationEvaluator] evaluates countdowns against
 * server-adjusted time regardless of device clock skew.
 */
class SupabaseOfferSource(
    private val gateway: DispatchGateway,
    private val realtimeSource: DispatchRealtimeSource,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MS,
    private val onErrorNotice: (DispatchUserNotice) -> Unit = {}
) {
    private val stateLock = Any()
    private val refreshMutex = Mutex()

    private val _pendingOffer = MutableStateFlow<DeliveryOffer?>(null)
    val pendingOffer: StateFlow<DeliveryOffer?> = _pendingOffer.asStateFlow()

    private val _serverClockOffsetMillis = MutableStateFlow(0L)
    val serverClockOffsetMillis: StateFlow<Long> = _serverClockOffsetMillis.asStateFlow()

    private var activeRiderId: String? = null
    private var subscriptionJob: Job? = null

    fun serverNowMillis(): Long = clock() + _serverClockOffsetMillis.value

    fun updateServerClockOffset(serverNowMillis: Long) {
        _serverClockOffsetMillis.value = serverNowMillis - clock()
    }

    fun updateConditions(conditions: DispatchSubscriptionConditions) {
        val shouldStart = conditions.shouldListen
        val targetRiderId = conditions.riderId

        synchronized(stateLock) {
            if (!shouldStart) {
                stopLocked(clearOffer = shouldClearOfferOnInactive(conditions))
                return
            }
            if (subscriptionJob?.isActive == true && activeRiderId == targetRiderId) {
                return
            }
            stopLocked(clearOffer = activeRiderId != targetRiderId)
            activeRiderId = targetRiderId
            val riderId = requireNotNull(targetRiderId)
            subscriptionJob = scope.launch {
                // (a) Immediate fetch on entering ONLINE_IDLE / foreground.
                refreshNow()

                // (b) Realtime postgres_changes trigger (ignore payload -> re-call get_current_offer()).
                val realtimeJob = launch {
                    realtimeSource.observeOfferChanges(riderId).collect {
                        refreshNow()
                    }
                }

                // (c) Foreground safety-net polling loop.
                val pollJob = launch {
                    while (isActive) {
                        delay(pollIntervalMillis)
                        refreshNow()
                    }
                }

                try {
                    realtimeJob.join()
                    pollJob.join()
                } finally {
                    realtimeJob.cancel()
                    pollJob.cancel()
                }
            }
        }
    }

    fun stop(clearOffer: Boolean = true) {
        synchronized(stateLock) {
            stopLocked(clearOffer = clearOffer)
        }
    }

    fun clearOffer() {
        _pendingOffer.value = null
    }

    fun clearOfferIfMatches(offerId: String) {
        if (_pendingOffer.value?.offerId == offerId) {
            _pendingOffer.value = null
        }
    }

    suspend fun refreshNow() {
        refreshMutex.withLock {
            when (val result = gateway.getCurrentOffer()) {
                is DispatchResult.Success -> {
                    val snapshot = result.data
                    if (snapshot == null) {
                        _pendingOffer.value = null
                        return@withLock
                    }
                    updateServerClockOffset(snapshot.serverNowMillis)
                    val evaluation = OfferExpirationEvaluator.evaluate(
                        offer = snapshot.offer,
                        nowMillis = snapshot.serverNowMillis
                    )
                    _pendingOffer.value = if (evaluation.isValid) {
                        snapshot.offer
                    } else {
                        null
                    }
                }
                is DispatchResult.Failure -> {
                    when (result.error) {
                        DispatchError.UNAUTHENTICATED -> {
                            _pendingOffer.value = null
                            onErrorNotice(DispatchUserNotice.UNAUTHENTICATED)
                        }
                        DispatchError.RIDER_NOT_ACTIVE -> {
                            _pendingOffer.value = null
                            onErrorNotice(DispatchUserNotice.RIDER_NOT_ACTIVE)
                        }
                        DispatchError.NETWORK -> Unit
                        else -> Unit
                    }
                }
            }
        }
    }

    fun triggerRefreshAsync() {
        scope.launch {
            try {
                refreshNow()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Handled gracefully by next poll / realtime event.
            }
        }
    }

    private fun stopLocked(clearOffer: Boolean) {
        subscriptionJob?.cancel()
        subscriptionJob = null
        activeRiderId = null
        if (clearOffer) {
            _pendingOffer.value = null
        }
    }

    private fun shouldClearOfferOnInactive(conditions: DispatchSubscriptionConditions): Boolean =
        conditions.riderId.isNullOrBlank() ||
            conditions.availability != RiderAvailability.ONLINE_IDLE ||
            conditions.accountStatus != RiderAccountStatus.ACTIVE ||
            conditions.demoMode

    companion object {
        const val DEFAULT_POLL_INTERVAL_MS: Long = 10_000L
    }
}
