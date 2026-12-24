package com.example.dispatch

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.dispatch.SupabaseRiderDispatchRepository
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.domain.dispatch.DispatchError
import com.example.domain.dispatch.DispatchGateway
import com.example.domain.dispatch.DispatchRealtimeSource
import com.example.domain.dispatch.DispatchResult
import com.example.domain.dispatch.DispatchUserNotice
import com.example.domain.dispatch.ServerActiveDeliverySnapshot
import com.example.domain.dispatch.ServerOfferSnapshot
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DispatchActionResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SupabaseDispatchFlowsTest {

    private lateinit var app: Application
    private lateinit var db: RiderDatabase
    private lateinit var prefs: PreferencesManager

    private class ScriptedGateway : DispatchGateway {
        var offerResult: DispatchResult<ServerOfferSnapshot?> = DispatchResult.Success(null)
        var acceptResult: DispatchResult<ServerActiveDeliverySnapshot> =
            DispatchResult.Failure(DispatchError.OFFER_NOT_FOUND)
        var declineResult: DispatchResult<Unit> = DispatchResult.Success(Unit)
        var advanceResult: DispatchResult<ServerActiveDeliverySnapshot> =
            DispatchResult.Failure(DispatchError.UNKNOWN)
        var activeDeliveryResult: DispatchResult<ServerActiveDeliverySnapshot?> =
            DispatchResult.Success(null)

        var getOfferCalls = 0
        var acceptCalls = 0
        var declineCalls = 0
        var advanceCalls = 0
        var getActiveCalls = 0
        var lastDeclinedOfferId: String? = null
        var lastAdvancedTarget: DeliveryStage? = null

        override suspend fun getCurrentOffer(): DispatchResult<ServerOfferSnapshot?> {
            getOfferCalls++
            return offerResult
        }

        override suspend fun acceptOffer(offerId: String): DispatchResult<ServerActiveDeliverySnapshot> {
            acceptCalls++
            return acceptResult
        }

        override suspend fun declineOffer(offerId: String): DispatchResult<Unit> {
            declineCalls++
            lastDeclinedOfferId = offerId
            return declineResult
        }

        override suspend fun advanceDeliveryStage(
            deliveryId: String,
            targetStage: DeliveryStage
        ): DispatchResult<ServerActiveDeliverySnapshot> {
            advanceCalls++
            lastAdvancedTarget = targetStage
            return advanceResult
        }

        override suspend fun getActiveDelivery(): DispatchResult<ServerActiveDeliverySnapshot?> {
            getActiveCalls++
            return activeDeliveryResult
        }
    }

    private val noopRealtime = object : DispatchRealtimeSource {
        override fun observeOfferChanges(riderId: String): Flow<Unit> = emptyFlow()
    }

    private fun serverDeliverySnapshot(
        deliveryId: String = "a0a0a0a0-b1b1-4c2c-8d3d-e4e4e4e4e4e4",
        stage: DeliveryStage = DeliveryStage.EN_ROUTE_TO_PICKUP,
        paymentType: DeliveryPaymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes: Long = 12000L,
        serverNowMillis: Long = 500_000L
    ): ServerActiveDeliverySnapshot = ServerActiveDeliverySnapshot(
        delivery = ActiveDelivery(
            deliveryId = deliveryId,
            orderNumber = "AWD-777",
            stage = stage,
            pickupLocation = LocationPoint("Store", "1 Ave", 33.5, -7.5, "Ali", "+212600000001"),
            dropoffLocation = LocationPoint("Home", "2 Ave", 33.6, -7.6, "Nora", "+212600000002"),
            paymentType = paymentType,
            expectedCodCentimes = expectedCodCentimes,
            baseDeliveryFeeCentimes = 2000L,
            tipCentimes = 300L,
            itemCount = 2,
            itemSummary = "2x Burgers",
            acceptedAtMillis = 490_000L,
            codCollectionStatus = if (paymentType == DeliveryPaymentType.PREPAID) {
                CodCollectionStatus.NOT_APPLICABLE
            } else {
                CodCollectionStatus.UNKNOWN_UNREPORTED
            }
        ),
        orderId = "order-uuid-1",
        distanceKm = 3.1,
        serverNowMillis = serverNowMillis
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, RiderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = PreferencesManager(app)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `acceptOffer stores server UUID deliveryId and never generates del_UUID`() =
        runTest(UnconfinedTestDispatcher()) {
            val gateway = ScriptedGateway().apply {
                acceptResult = DispatchResult.Success(serverDeliverySnapshot())
            }
            val repo = SupabaseRiderDispatchRepository(
                database = db,
                preferencesManager = prefs,
                gateway = gateway,
                realtimeSource = noopRealtime,
                scope = backgroundScope,
                isOnlineProvider = { true },
                clock = { 500_000L }
            )

            val result = repo.acceptOffer("offer-uuid-1")
            assertTrue(result is DispatchActionResult.Accepted)
            val saved = db.riderDeliveryDao().getActiveDelivery()
            assertNotNull(saved)
            assertEquals("a0a0a0a0-b1b1-4c2c-8d3d-e4e4e4e4e4e4", saved!!.deliveryId)
            assertFalse(saved.deliveryId.startsWith("del_"))
        }

    @Test
    fun `acceptOffer on expired, not_pending, or order_unavailable shows notice and refreshes offers`() =
        runTest(UnconfinedTestDispatcher()) {
            val cases = listOf(
                DispatchError.OFFER_EXPIRED to DispatchUserNotice.OFFER_EXPIRED,
                DispatchError.OFFER_NOT_PENDING to DispatchUserNotice.OFFER_NOT_PENDING,
                DispatchError.ORDER_UNAVAILABLE to DispatchUserNotice.ORDER_UNAVAILABLE
            )
            cases.forEach { (error, expectedNotice) ->
                val gateway = ScriptedGateway().apply {
                    acceptResult = DispatchResult.Failure(error)
                }
                val repo = SupabaseRiderDispatchRepository(
                    database = db,
                    preferencesManager = prefs,
                    gateway = gateway,
                    realtimeSource = noopRealtime,
                    scope = backgroundScope
                )
                repo.acceptOffer("offer-x")
                assertEquals(expectedNotice, repo.dispatchNotice.value)
                assertEquals(1, gateway.getOfferCalls)
                assertNull(db.riderDeliveryDao().getActiveDelivery())
            }
        }

    @Test
    fun `acceptOffer on already_has_active_delivery triggers reconciliation`() =
        runTest(UnconfinedTestDispatcher()) {
            val serverSnap = serverDeliverySnapshot(deliveryId = "existing-server-uuid")
            val gateway = ScriptedGateway().apply {
                acceptResult = DispatchResult.Failure(DispatchError.ALREADY_HAS_ACTIVE_DELIVERY)
                activeDeliveryResult = DispatchResult.Success(serverSnap)
            }
            val repo = SupabaseRiderDispatchRepository(
                database = db,
                preferencesManager = prefs,
                gateway = gateway,
                realtimeSource = noopRealtime,
                scope = backgroundScope
            )

            val result = repo.acceptOffer("offer-x")
            assertEquals(DispatchActionResult.ActiveDeliveryAlreadyExists, result)
            assertEquals(1, gateway.getActiveCalls)
            assertEquals("existing-server-uuid", db.riderDeliveryDao().getActiveDelivery()?.deliveryId)
        }

    @Test
    fun `declineOffer calls RPC and clears pending offer`() =
        runTest(UnconfinedTestDispatcher()) {
            val gateway = ScriptedGateway()
            val repo = SupabaseRiderDispatchRepository(
                database = db,
                preferencesManager = prefs,
                gateway = gateway,
                realtimeSource = noopRealtime,
                scope = backgroundScope
            )

            repo.declineOffer("offer-99")
            assertEquals(1, gateway.declineCalls)
            assertEquals("offer-99", gateway.lastDeclinedOfferId)
            assertNull(repo.offerSource.pendingOffer.value)
        }

    @Test
    fun `advanceDeliveryStage is server-first, keeps Room unchanged when offline or failed, and blocks DELIVERED`() =
        runTest(UnconfinedTestDispatcher()) {
            var isOnline = true
            val initial = serverDeliverySnapshot(stage = DeliveryStage.EN_ROUTE_TO_PICKUP)
            val gateway = ScriptedGateway().apply {
                acceptResult = DispatchResult.Success(initial)
                advanceResult = DispatchResult.Failure(DispatchError.NETWORK)
            }
            val repo = SupabaseRiderDispatchRepository(
                database = db,
                preferencesManager = prefs,
                gateway = gateway,
                realtimeSource = noopRealtime,
                scope = backgroundScope,
                isOnlineProvider = { isOnline },
                clock = { 500_000L }
            )
            repo.acceptOffer("offer-1")

            // DELIVERED is strictly blocked before any RPC.
            val deliveredResult = repo.advanceDeliveryStage(DeliveryStage.DELIVERED)
            assertEquals(DeliveryStageActionResult.VerificationRequired, deliveredResult)
            assertEquals(0, gateway.advanceCalls)

            // Offline -> Room untouched, retry notice shown.
            isOnline = false
            val offlineResult = repo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP)
            assertTrue(offlineResult is DeliveryStageActionResult.InvalidTransition)
            assertEquals(0, gateway.advanceCalls)
            assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, db.riderDeliveryDao().getActiveDelivery()?.stage)
            assertEquals(DispatchUserNotice.STAGE_UPDATE_RETRY, repo.dispatchNotice.value)

            // Online but RPC fails -> Room still unchanged.
            isOnline = true
            repo.clearDispatchNotice()
            repo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP)
            assertEquals(1, gateway.advanceCalls)
            assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, db.riderDeliveryDao().getActiveDelivery()?.stage)
            assertEquals(DispatchUserNotice.STAGE_UPDATE_RETRY, repo.dispatchNotice.value)

            // Server succeeds -> Room advances.
            gateway.advanceResult = DispatchResult.Success(
                serverDeliverySnapshot(stage = DeliveryStage.ARRIVED_AT_PICKUP)
            )
            val okResult = repo.advanceDeliveryStage(DeliveryStage.ARRIVED_AT_PICKUP)
            assertTrue(okResult is DeliveryStageActionResult.Updated)
            assertEquals(DeliveryStage.ARRIVED_AT_PICKUP, db.riderDeliveryDao().getActiveDelivery()?.stage)
        }

    @Test
    fun `reconcileActiveDelivery inserts missing, updates mismatched stage, and cancels when server returns null`() =
        runTest(UnconfinedTestDispatcher()) {
            val serverInitial = serverDeliverySnapshot(
                deliveryId = "srv-del-1",
                stage = DeliveryStage.EN_ROUTE_TO_PICKUP
            )
            val gateway = ScriptedGateway().apply {
                activeDeliveryResult = DispatchResult.Success(serverInitial)
            }
            val repo = SupabaseRiderDispatchRepository(
                database = db,
                preferencesManager = prefs,
                gateway = gateway,
                realtimeSource = noopRealtime,
                scope = backgroundScope,
                clock = { 600_000L }
            )

            // Missing locally -> insert from server.
            repo.reconcileActiveDelivery()
            assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, db.riderDeliveryDao().getActiveDelivery()?.stage)

            // Server stage differs -> trust server.
            gateway.activeDeliveryResult = DispatchResult.Success(
                serverDeliverySnapshot(
                    deliveryId = "srv-del-1",
                    stage = DeliveryStage.EN_ROUTE_TO_DROPOFF
                )
            )
            repo.reconcileActiveDelivery()
            assertEquals(DeliveryStage.EN_ROUTE_TO_DROPOFF, db.riderDeliveryDao().getActiveDelivery()?.stage)

            // Server returns null -> mark CANCELLED + show notice.
            gateway.activeDeliveryResult = DispatchResult.Success(null)
            repo.reconcileActiveDelivery()
            assertNull(db.riderDeliveryDao().getActiveDelivery())
            val row = db.riderDeliveryDao().getDeliveryById("srv-del-1")
            assertEquals(DeliveryStage.CANCELLED, row?.stage)
            assertEquals(600_000L, row?.cancelledAtMillis)
            assertEquals(DispatchUserNotice.DELIVERY_NO_LONGER_ACTIVE, repo.dispatchNotice.value)
        }
}
