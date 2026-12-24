package com.example.dispatch

import com.example.data.dispatch.DispatchSubscriptionConditions
import com.example.data.dispatch.SupabaseOfferSource
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.domain.OfferExpirationEvaluator
import com.example.domain.OfferValidityStatus
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.dispatch.DispatchError
import com.example.domain.dispatch.DispatchGateway
import com.example.domain.dispatch.DispatchRealtimeSource
import com.example.domain.dispatch.DispatchResult
import com.example.domain.dispatch.ServerActiveDeliverySnapshot
import com.example.domain.dispatch.ServerOfferSnapshot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SupabaseOfferSourceTest {

    private class FakeOfferGateway(
        var nextOfferResult: DispatchResult<ServerOfferSnapshot?> = DispatchResult.Success(null)
    ) : DispatchGateway {
        var getCurrentOfferCalls: Int = 0

        override suspend fun getCurrentOffer(): DispatchResult<ServerOfferSnapshot?> {
            getCurrentOfferCalls++
            return nextOfferResult
        }

        override suspend fun acceptOffer(offerId: String): DispatchResult<ServerActiveDeliverySnapshot> =
            DispatchResult.Failure(DispatchError.UNKNOWN)

        override suspend fun declineOffer(offerId: String): DispatchResult<Unit> =
            DispatchResult.Success(Unit)

        override suspend fun advanceDeliveryStage(
            deliveryId: String,
            targetStage: DeliveryStage
        ): DispatchResult<ServerActiveDeliverySnapshot> =
            DispatchResult.Failure(DispatchError.UNKNOWN)

        override suspend fun getActiveDelivery(): DispatchResult<ServerActiveDeliverySnapshot?> =
            DispatchResult.Success(null)
    }

    private class FakeRealtimeSource : DispatchRealtimeSource {
        val events = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        var activeSubscriptions: Int = 0
        var totalSubscriptions: Int = 0
        var lastRiderId: String? = null

        override fun observeOfferChanges(riderId: String): Flow<Unit> {
            lastRiderId = riderId
            return events
                .onStart {
                    activeSubscriptions++
                    totalSubscriptions++
                }
                .onCompletion {
                    activeSubscriptions--
                }
        }
    }

    private fun sampleOffer(
        offerId: String = "offer-1",
        serverNowMillis: Long = 10_000L,
        ttlMillis: Long = 60_000L
    ): ServerOfferSnapshot = ServerOfferSnapshot(
        offer = DeliveryOffer(
            offerId = offerId,
            orderNumber = "AWD-100",
            pickupLocation = LocationPoint("P", "Addr P", 33.5, -7.5, "Store"),
            dropoffLocation = LocationPoint("D", "Addr D", 33.6, -7.6, ""),
            pickupEtaMinutes = 5,
            estimatedTripMinutes = 10,
            distanceKm = 2.5,
            baseDeliveryFeeCentimes = 1500L,
            estimatedTipCentimes = 200L,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 10000L,
            itemCount = 1,
            itemSummary = "1x Meal",
            createdAtMillis = serverNowMillis,
            expiresAtMillis = serverNowMillis + ttlMillis
        ),
        serverNowMillis = serverNowMillis
    )

    @Test
    fun `fetches immediately on ONLINE_IDLE, refetches on realtime event, and polls every 10s`() =
        runTest(UnconfinedTestDispatcher()) {
            val gateway = FakeOfferGateway(DispatchResult.Success(sampleOffer(serverNowMillis = 50_000L)))
            val realtime = FakeRealtimeSource()
            var deviceClock = 20_000L

            val source = SupabaseOfferSource(
                gateway = gateway,
                realtimeSource = realtime,
                scope = backgroundScope,
                clock = { deviceClock },
                pollIntervalMillis = 10_000L
            )

            source.updateConditions(
                DispatchSubscriptionConditions(
                    riderId = "rider-abc",
                    availability = RiderAvailability.ONLINE_IDLE,
                    accountStatus = RiderAccountStatus.ACTIVE,
                    demoMode = false,
                    isAppInForeground = true,
                    isNetworkOnline = true
                )
            )
            runCurrent()

            assertEquals(1, gateway.getCurrentOfferCalls)
            assertEquals(1, realtime.activeSubscriptions)
            assertEquals("rider-abc", realtime.lastRiderId)
            assertNotNull(source.pendingOffer.value)

            // Device clock is 30s BEHIND server -> offset = +30_000L
            assertEquals(30_000L, source.serverClockOffsetMillis.value)
            val evaluation = OfferExpirationEvaluator.evaluate(
                offer = source.pendingOffer.value!!,
                nowMillis = source.serverNowMillis()
            )
            assertEquals(OfferValidityStatus.VALID, evaluation.status)
            assertEquals(60_000L, evaluation.remainingMillis)

            // Realtime event triggers refetch (payload ignored).
            gateway.nextOfferResult = DispatchResult.Success(sampleOffer(offerId = "offer-2", serverNowMillis = 51_000L))
            realtime.events.emit(Unit)
            runCurrent()
            assertEquals(2, gateway.getCurrentOfferCalls)
            assertEquals("offer-2", source.pendingOffer.value?.offerId)

            // 10s polling fallback triggers another refetch.
            advanceTimeBy(10_000L)
            runCurrent()
            assertEquals(3, gateway.getCurrentOfferCalls)

            source.stop()
            runCurrent()
            assertEquals(0, realtime.activeSubscriptions)
            assertNull(source.pendingOffer.value)
        }

    @Test
    fun `unsubscribes immediately on offline, sign-out, non-ACTIVE, demo mode, or background`() =
        runTest(UnconfinedTestDispatcher()) {
            val gateway = FakeOfferGateway(DispatchResult.Success(sampleOffer()))
            val realtime = FakeRealtimeSource()
            val source = SupabaseOfferSource(
                gateway = gateway,
                realtimeSource = realtime,
                scope = backgroundScope,
                clock = { 10_000L }
            )

            val activeConditions = DispatchSubscriptionConditions(
                riderId = "rider-1",
                availability = RiderAvailability.ONLINE_IDLE,
                accountStatus = RiderAccountStatus.ACTIVE,
                demoMode = false,
                isAppInForeground = true,
                isNetworkOnline = true
            )

            val inactiveVariants = listOf(
                activeConditions.copy(availability = RiderAvailability.OFFLINE),
                activeConditions.copy(availability = RiderAvailability.ON_DELIVERY),
                activeConditions.copy(riderId = null),
                activeConditions.copy(accountStatus = RiderAccountStatus.SUSPENDED),
                activeConditions.copy(demoMode = true),
                activeConditions.copy(isAppInForeground = false),
                activeConditions.copy(isNetworkOnline = false)
            )

            inactiveVariants.forEach { inactive ->
                source.updateConditions(activeConditions)
                runCurrent()
                assertEquals(1, realtime.activeSubscriptions)

                source.updateConditions(inactive)
                runCurrent()
                assertEquals("Expected unsubscribe for $inactive", 0, realtime.activeSubscriptions)
            }
        }
}
