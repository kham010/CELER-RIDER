package com.example.domain

import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryLifecycleEngineTest {

    private val pickupPoint = LocationPoint(
        label = "Cafe Marrakech",
        address = "14 Rue Liberté, Marrakech",
        latitude = 31.6295,
        longitude = -7.9811,
        contactName = "Hassan",
        contactPhone = "+212600000001"
    )

    private val dropoffPoint = LocationPoint(
        label = "Salma Bennani",
        address = "28 Avenue Mohammed V, Marrakech",
        latitude = 31.6340,
        longitude = -7.9920,
        contactName = "Salma Bennani",
        contactPhone = "+212600000002"
    )

    private fun sampleOffer(
        paymentType: DeliveryPaymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes: Long = 14550L
    ) = DeliveryOffer(
        offerId = "offer-101",
        orderNumber = "AW-4821",
        pickupLocation = pickupPoint,
        dropoffLocation = dropoffPoint,
        pickupEtaMinutes = 6,
        estimatedTripMinutes = 14,
        distanceKm = 3.2,
        baseDeliveryFeeCentimes = 1800L,
        estimatedTipCentimes = 500L,
        paymentType = paymentType,
        expectedCodCentimes = expectedCodCentimes,
        itemCount = 3,
        itemSummary = "2x Tajine, 1x Thé à la menthe",
        createdAtMillis = 1_000L,
        expiresAtMillis = 31_000L,
        deliveryNotes = "Ring bell twice"
    )

    @Test
    fun acceptOffer_createsActiveDeliveryInEnRouteToPickupStage() {
        val offer = sampleOffer()
        val active = DeliveryLifecycleEngine.acceptOffer(
            offer = offer,
            deliveryId = "del-101",
            acceptedAtMillis = 5_000L
        )

        assertEquals("del-101", active.deliveryId)
        assertEquals("AW-4821", active.orderNumber)
        assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, active.stage)
        assertEquals(pickupPoint, active.pickupLocation)
        assertEquals(dropoffPoint, active.dropoffLocation)
        assertEquals(DeliveryPaymentType.CASH_ON_DELIVERY, active.paymentType)
        assertEquals(14550L, active.expectedCodCentimes)
        assertEquals(1800L, active.baseDeliveryFeeCentimes)
        assertEquals(500L, active.tipCentimes)
        assertEquals(3, active.itemCount)
        assertEquals("2x Tajine, 1x Thé à la menthe", active.itemSummary)
        assertEquals("Ring bell twice", active.deliveryNotes)
        assertEquals(5_000L, active.acceptedAtMillis)
        assertNull(active.arrivedAtPickupAtMillis)
        assertNull(active.pickedUpAtMillis)
        assertNull(active.arrivedAtDropoffAtMillis)
        assertNull(active.completedAtMillis)
        assertNull(active.cancelledAtMillis)
    }

    @Test
    fun everyValidTransition_succeedsAndRecordsTimestampsSequentially() {
        val initial = DeliveryLifecycleEngine.acceptOffer(
            offer = sampleOffer(),
            deliveryId = "del-1",
            acceptedAtMillis = 10_000L
        )

        val arrivedPickupResult = DeliveryLifecycleEngine.transition(
            delivery = initial,
            targetStage = DeliveryStage.ARRIVED_AT_PICKUP,
            timestampMillis = 20_000L
        )
        assertTrue(arrivedPickupResult is TransitionResult.Success)
        val atPickup = (arrivedPickupResult as TransitionResult.Success).delivery
        assertEquals(DeliveryStage.ARRIVED_AT_PICKUP, atPickup.stage)
        assertEquals(10_000L, atPickup.acceptedAtMillis)
        assertEquals(20_000L, atPickup.arrivedAtPickupAtMillis)
        assertNull(atPickup.pickedUpAtMillis)

        val pickedUpResult = DeliveryLifecycleEngine.transition(
            delivery = atPickup,
            targetStage = DeliveryStage.EN_ROUTE_TO_DROPOFF,
            timestampMillis = 30_000L
        )
        assertTrue(pickedUpResult is TransitionResult.Success)
        val enRouteDropoff = (pickedUpResult as TransitionResult.Success).delivery
        assertEquals(DeliveryStage.EN_ROUTE_TO_DROPOFF, enRouteDropoff.stage)
        assertEquals(20_000L, enRouteDropoff.arrivedAtPickupAtMillis)
        assertEquals(30_000L, enRouteDropoff.pickedUpAtMillis)
        assertNull(enRouteDropoff.arrivedAtDropoffAtMillis)

        val arrivedDropoffResult = DeliveryLifecycleEngine.transition(
            delivery = enRouteDropoff,
            targetStage = DeliveryStage.ARRIVED_AT_DROPOFF,
            timestampMillis = 40_000L
        )
        assertTrue(arrivedDropoffResult is TransitionResult.Success)
        val atDropoff = (arrivedDropoffResult as TransitionResult.Success).delivery
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, atDropoff.stage)
        assertEquals(30_000L, atDropoff.pickedUpAtMillis)
        assertEquals(40_000L, atDropoff.arrivedAtDropoffAtMillis)
        assertNull(atDropoff.completedAtMillis)

        val deliveredResult = DeliveryLifecycleEngine.transition(
            delivery = atDropoff,
            targetStage = DeliveryStage.DELIVERED,
            timestampMillis = 50_000L
        )
        assertTrue(deliveredResult is TransitionResult.Success)
        val delivered = (deliveredResult as TransitionResult.Success).delivery
        assertEquals(DeliveryStage.DELIVERED, delivered.stage)
        assertEquals(10_000L, delivered.acceptedAtMillis)
        assertEquals(20_000L, delivered.arrivedAtPickupAtMillis)
        assertEquals(30_000L, delivered.pickedUpAtMillis)
        assertEquals(40_000L, delivered.arrivedAtDropoffAtMillis)
        assertEquals(50_000L, delivered.completedAtMillis)
    }

    @Test
    fun advance_progressesThroughAllActiveStagesThenStopsAtDelivered() {
        var current = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del-adv", 1_000L)

        val expectedStages = listOf(
            DeliveryStage.ARRIVED_AT_PICKUP to 2_000L,
            DeliveryStage.EN_ROUTE_TO_DROPOFF to 3_000L,
            DeliveryStage.ARRIVED_AT_DROPOFF to 4_000L,
            DeliveryStage.DELIVERED to 5_000L
        )

        for ((expectedStage, timestamp) in expectedStages) {
            val result = DeliveryLifecycleEngine.advance(current, timestamp)
            assertTrue(result is TransitionResult.Success)
            current = (result as TransitionResult.Success).delivery
            assertEquals(expectedStage, current.stage)
        }

        val afterTerminal = DeliveryLifecycleEngine.advance(current, 6_000L)
        assertTrue(afterTerminal is TransitionResult.InvalidTransition)
        val rejection = afterTerminal as TransitionResult.InvalidTransition
        assertEquals(DeliveryStage.DELIVERED, rejection.fromStage)
        assertEquals(TransitionRejectionReason.TERMINAL_STATE, rejection.reason)
    }

    @Test
    fun everyInvalidTransition_isRejectedForEveryStage() {
        val baseDelivery = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del-inv", 1_000L)

        for (fromStage in DeliveryStage.entries) {
            val deliveryAtStage = baseDelivery.copy(stage = fromStage)
            val expectedNext = DeliveryLifecycleEngine.nextStage(fromStage)

            for (targetStage in DeliveryStage.entries) {
                if (targetStage == expectedNext) {
                    assertTrue(DeliveryLifecycleEngine.canTransition(fromStage, targetStage))
                    continue
                }

                assertFalse(DeliveryLifecycleEngine.canTransition(fromStage, targetStage))
                val result = DeliveryLifecycleEngine.transition(
                    delivery = deliveryAtStage,
                    targetStage = targetStage,
                    timestampMillis = 9_000L
                )
                assertTrue(
                    "Expected rejection for $fromStage -> $targetStage",
                    result is TransitionResult.InvalidTransition
                )
                val rejection = result as TransitionResult.InvalidTransition
                assertEquals(fromStage, rejection.fromStage)
                assertEquals(targetStage, rejection.targetStage)

                val expectedReason = when {
                    fromStage.isTerminal -> TransitionRejectionReason.TERMINAL_STATE
                    fromStage == targetStage -> TransitionRejectionReason.SAME_STAGE
                    else -> TransitionRejectionReason.INVALID_STAGE_PROGRESSION
                }
                assertEquals(expectedReason, rejection.reason)
            }
        }
    }

    @Test
    fun terminalStates_deliveredAndCancelled_blockAllTransitions() {
        val delivered = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del-done", 1_000L)
            .copy(stage = DeliveryStage.DELIVERED, completedAtMillis = 5_000L)
        val cancelled = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del-cancel", 1_000L)
            .copy(stage = DeliveryStage.CANCELLED, cancelledAtMillis = 3_000L)

        for (terminalDelivery in listOf(delivered, cancelled)) {
            assertTrue(DeliveryLifecycleEngine.isTerminal(terminalDelivery.stage))
            assertNull(DeliveryLifecycleEngine.nextStage(terminalDelivery.stage))

            for (target in DeliveryStage.entries) {
                val result = DeliveryLifecycleEngine.transition(terminalDelivery, target, 10_000L)
                assertTrue(result is TransitionResult.InvalidTransition)
                assertEquals(
                    TransitionRejectionReason.TERMINAL_STATE,
                    (result as TransitionResult.InvalidTransition).reason
                )
            }
        }
    }

    @Test
    fun negativeTimestamp_isRejected() {
        val delivery = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del-neg", 1_000L)
        val result = DeliveryLifecycleEngine.transition(
            delivery = delivery,
            targetStage = DeliveryStage.ARRIVED_AT_PICKUP,
            timestampMillis = -1L
        )
        assertTrue(result is TransitionResult.InvalidTransition)
        assertEquals(
            TransitionRejectionReason.INVALID_TIMESTAMP,
            (result as TransitionResult.InvalidTransition).reason
        )
    }

    @Test
    fun toCompletedDelivery_mapsOnlyDeliveredRecordsAndSeparatesExpectedFromReportedCod() {
        val codIncomplete = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del-1", 1_000L)
        assertNull(DeliveryLifecycleEngine.toCompletedDelivery(codIncomplete, 3.2))

        val codDelivered = ActiveDelivery(
            deliveryId = "del-cod",
            orderNumber = "AW-100",
            stage = DeliveryStage.DELIVERED,
            pickupLocation = pickupPoint,
            dropoffLocation = dropoffPoint,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 14550L,
            baseDeliveryFeeCentimes = 1800L,
            tipCentimes = 500L,
            itemCount = 3,
            itemSummary = "2x Tajine, 1x Thé",
            acceptedAtMillis = 1_000L,
            completedAtMillis = 9_000L
        )
        val completedCodUnreported = DeliveryLifecycleEngine.toCompletedDelivery(codDelivered, 3.2)
        assertNotNull(completedCodUnreported)
        assertEquals(14550L, completedCodUnreported!!.expectedCodCentimes)
        assertNull(completedCodUnreported.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.UNKNOWN_UNREPORTED, completedCodUnreported.codCollectionStatus)
        assertEquals(1800L, completedCodUnreported.baseDeliveryFeeCentimes)
        assertEquals(500L, completedCodUnreported.tipCentimes)

        val completedCodReported = DeliveryLifecycleEngine.toCompletedDelivery(
            delivery = codDelivered,
            distanceKm = 3.2,
            reportedCashCollectedCentimes = 14550L,
            codCollectionStatus = CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED
        )!!
        assertEquals(14550L, completedCodReported.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED, completedCodReported.codCollectionStatus)

        val prepaidDelivered = codDelivered.copy(
            deliveryId = "del-prepaid",
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 9900L
        )
        val completedPrepaid = DeliveryLifecycleEngine.toCompletedDelivery(prepaidDelivered, 2.5)
        assertNotNull(completedPrepaid)
        assertEquals(0L, completedPrepaid!!.expectedCodCentimes)
        assertEquals(0L, completedPrepaid.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.NOT_APPLICABLE, completedPrepaid.codCollectionStatus)
    }

    @Test
    fun `RISK-07 applyServerCancellation transitions non-terminal deliveries without local override or earnings credit`() {
        val accepted = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del-srv-cancel", 1_000L)
        for (stage in DeliveryStage.entries.filter { !it.isTerminal }) {
            val activeAtStage = accepted.copy(stage = stage)
            // Local transition to CANCELLED must stay blocked.
            val localAttempt = DeliveryLifecycleEngine.transition(activeAtStage, DeliveryStage.CANCELLED, 5_000L)
            assertTrue(localAttempt is TransitionResult.InvalidTransition)

            // Authoritative server cancellation succeeds and never credits earnings/history.
            val serverResult = DeliveryLifecycleEngine.applyServerCancellation(activeAtStage, 6_000L)
            assertTrue(serverResult is TransitionResult.Success)
            val cancelled = (serverResult as TransitionResult.Success).delivery
            assertEquals(DeliveryStage.CANCELLED, cancelled.stage)
            assertEquals(6_000L, cancelled.cancelledAtMillis)
            assertNull(DeliveryLifecycleEngine.toCompletedDelivery(cancelled, 2.5))
        }

        // Terminal states reject server cancellation safely.
        val delivered = accepted.copy(stage = DeliveryStage.DELIVERED, completedAtMillis = 8_000L)
        val alreadyCancelled = accepted.copy(stage = DeliveryStage.CANCELLED, cancelledAtMillis = 7_000L)
        for (terminal in listOf(delivered, alreadyCancelled)) {
            val rejected = DeliveryLifecycleEngine.applyServerCancellation(terminal, 9_000L)
            assertTrue(rejected is TransitionResult.InvalidTransition)
            assertEquals(
                TransitionRejectionReason.TERMINAL_STATE,
                (rejected as TransitionResult.InvalidTransition).reason
            )
        }
    }
}
