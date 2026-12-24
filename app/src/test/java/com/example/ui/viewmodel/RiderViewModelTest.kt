package com.example.ui.viewmodel

import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.EarningsBreakdown
import com.example.data.model.EarningsSummary
import com.example.data.model.LocationPoint
import com.example.data.model.RiderAvailability
import com.example.data.network.ConnectivityObserver
import com.example.domain.DeliveryLifecycleEngine
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderCoordinates
import com.example.domain.location.RiderLocationProvider
import com.example.domain.location.RiderLocationState
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DeliveryVerificationActionResult
import com.example.domain.repository.DeliveryVerificationRepository
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.repository.RiderEarningsRepository
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.DeliveryVerificationStatus
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.VerificationFailureReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RiderViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private val pickup = LocationPoint(
        label = "Cafe",
        address = "1 Rue Mohammed V",
        latitude = 33.59,
        longitude = -7.62,
        contactName = "Hassan"
    )

    private val dropoff = LocationPoint(
        label = "Client",
        address = "24 Rue Zerktouni",
        latitude = 33.58,
        longitude = -7.63,
        contactName = "Salma"
    )

    private fun sampleOffer(id: String = "off_1") = DeliveryOffer(
        offerId = id,
        orderNumber = "AW-301",
        pickupLocation = pickup,
        dropoffLocation = dropoff,
        pickupEtaMinutes = 5,
        estimatedTripMinutes = 10,
        distanceKm = 2.0,
        baseDeliveryFeeCentimes = 1600L,
        estimatedTipCentimes = 400L,
        paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes = 12000L,
        itemCount = 2,
        itemSummary = "2x Tajine",
        createdAtMillis = 1_000L,
        expiresAtMillis = 31_000L
    )

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.collectUiState(vm: RiderViewModel) =
        backgroundScope.launch(testDispatcher) { vm.uiState.collect {} }

    @Test
    fun initialState_andRepositoryFlowUpdates_reflectedInUiState() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val earningsRepo = FakeRiderEarningsRepository()
        val connectivity = FakeConnectivityObserver(initialOnline = false)
        val locationProvider = FakeRiderLocationProvider(
            initialPermission = LocationPermissionStatus(hasFineLocation = false, hasCoarseLocation = false),
            initialState = RiderLocationState.PermissionMissing
        )

        val vm = RiderViewModel(dispatchRepo, earningsRepo, connectivity, locationProvider)

        // Before subscription, initialValue reflects loading=true and platform snapshot
        assertTrue(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.isOnline)
        assertEquals(RiderLocationState.PermissionMissing, vm.uiState.value.locationState)

        collectUiState(vm)

        // After subscription, loading flips false and defaults reflect repository flows
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(RiderAvailability.OFFLINE, vm.uiState.value.availability)
        assertNull(vm.uiState.value.pendingOffer)
        assertNull(vm.uiState.value.activeDelivery)
        assertTrue(vm.uiState.value.deliveryHistory.isEmpty())

        // Emit updates from repositories and platform observers
        val offer = sampleOffer()
        dispatchRepo.availability.value = RiderAvailability.ONLINE_IDLE
        dispatchRepo.pendingOffer.value = offer
        connectivity.setOnline(true)
        val availableLocation = RiderLocationState.Available(
            coordinates = RiderCoordinates(33.591, -7.621, accuracyMeters = 12f, capturedAtMillis = 5_000L),
            permissionStatus = LocationPermissionStatus(hasFineLocation = true, hasCoarseLocation = true)
        )
        locationProvider.emit(availableLocation.permissionStatus, availableLocation)

        val summary = EarningsSummary(
            today = EarningsBreakdown(1, 1600L, 400L, 2000L, 12000L, 0L, 1),
            thisWeek = EarningsBreakdown(1, 1600L, 400L, 2000L, 12000L, 0L, 1),
            allTime = EarningsBreakdown(1, 1600L, 400L, 2000L, 12000L, 0L, 1)
        )
        earningsRepo.summaryFlow.value = summary

        assertEquals(RiderAvailability.ONLINE_IDLE, vm.uiState.value.availability)
        assertEquals(offer, vm.uiState.value.pendingOffer)
        assertTrue(vm.uiState.value.isOnline)
        assertEquals(availableLocation, vm.uiState.value.locationState)
        assertEquals(summary, vm.uiState.value.earningsSummary)
    }

    @Test
    fun availabilityChanges_handleSuccessAndActiveDeliveryRejection() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val vm = RiderViewModel(
            dispatchRepo,
            FakeRiderEarningsRepository(),
            FakeConnectivityObserver(),
            FakeRiderLocationProvider()
        )
        collectUiState(vm)

        vm.goOnline()
        assertEquals(RiderAvailability.ONLINE_IDLE, vm.uiState.value.availability)
        assertNull(vm.uiState.value.actionError)

        dispatchRepo.nextAvailabilityResult = AvailabilityChangeResult.ActiveDeliveryInProgress
        vm.goOffline()
        assertEquals(RiderAvailability.ONLINE_IDLE, vm.uiState.value.availability)
        assertEquals(
            RiderActionError.AVAILABILITY_REJECTED_ACTIVE_DELIVERY,
            vm.uiState.value.actionError
        )

        vm.clearActionError()
        assertNull(vm.uiState.value.actionError)
    }

    @Test
    fun offerActions_reflectAcceptedExpiredDeclinedAndOfflineErrors() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val vm = RiderViewModel(
            dispatchRepo,
            FakeRiderEarningsRepository(),
            FakeConnectivityObserver(),
            FakeRiderLocationProvider()
        )
        collectUiState(vm)

        val offer = sampleOffer("off_1")
        dispatchRepo.pendingOffer.value = offer

        // Offline error preserved
        dispatchRepo.nextAcceptResult = DispatchActionResult.RiderOffline
        vm.acceptOffer("off_1")
        assertEquals(RiderActionError.RIDER_OFFLINE, vm.uiState.value.actionError)
        assertNull(vm.uiState.value.activeDelivery)

        // Expired error preserved
        dispatchRepo.nextAcceptResult = DispatchActionResult.OfferExpired
        vm.acceptOffer("off_1")
        assertEquals(RiderActionError.OFFER_EXPIRED, vm.uiState.value.actionError)

        // Accepted clears error and updates active delivery
        val acceptedDelivery = DeliveryLifecycleEngine.acceptOffer(offer, "del_1", 2_000L)
        dispatchRepo.nextAcceptResult = DispatchActionResult.Accepted(acceptedDelivery)
        dispatchRepo.onAcceptSideEffect = {
            dispatchRepo.activeDelivery.value = acceptedDelivery
            dispatchRepo.pendingOffer.value = null
            dispatchRepo.availability.value = RiderAvailability.ON_DELIVERY
        }
        vm.acceptOffer("off_1")
        assertNull(vm.uiState.value.actionError)
        assertEquals(acceptedDelivery, vm.uiState.value.activeDelivery)
        assertEquals(RiderAvailability.ON_DELIVERY, vm.uiState.value.availability)

        // Decline & expire delegate cleanly
        vm.declineOffer("off_2")
        assertEquals("off_2", dispatchRepo.lastDeclinedOfferId)
        vm.expireOffer("off_3")
        assertEquals("off_3", dispatchRepo.lastExpiredOfferId)
    }

    @Test
    fun deliveryStageAdvancement_handlesValidProgressionAndInvalidTransitions() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val vm = RiderViewModel(
            dispatchRepo,
            FakeRiderEarningsRepository(),
            FakeConnectivityObserver(),
            FakeRiderLocationProvider()
        )
        collectUiState(vm)

        // No active delivery -> error
        vm.advanceToNextStage()
        assertEquals(RiderActionError.NO_ACTIVE_DELIVERY, vm.uiState.value.actionError)

        // Set active delivery at EN_ROUTE_TO_PICKUP
        val active = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del_1", 1_000L)
        dispatchRepo.activeDelivery.value = active

        // Invalid jump directly to DELIVERED -> rejected with VERIFICATION_REQUIRED without corrupting state
        vm.advanceDeliveryStage(DeliveryStage.DELIVERED)
        assertEquals(RiderActionError.VERIFICATION_REQUIRED, vm.uiState.value.actionError)
        assertEquals(DeliveryStage.EN_ROUTE_TO_PICKUP, vm.uiState.value.activeDelivery?.stage)

        // Valid advanceToNextStage moves EN_ROUTE_TO_PICKUP -> ARRIVED_AT_PICKUP and clears error
        val arrived = active.copy(stage = DeliveryStage.ARRIVED_AT_PICKUP, arrivedAtPickupAtMillis = 2_000L)
        dispatchRepo.nextStageResult = DeliveryStageActionResult.Updated(arrived)
        dispatchRepo.onAdvanceSideEffect = { dispatchRepo.activeDelivery.value = arrived }
        vm.advanceToNextStage()
        assertNull(vm.uiState.value.actionError)
        assertEquals(DeliveryStage.ARRIVED_AT_PICKUP, vm.uiState.value.activeDelivery?.stage)
        assertEquals(DeliveryStage.ARRIVED_AT_PICKUP, dispatchRepo.lastRequestedTargetStage)
    }

    @Test
    fun advanceToNextStage_atArrivedAtDropoff_blocksManualBypassWithVerificationRequired() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val arrivedAtDropoff = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del_verify_gate", 1_000L)
            .copy(stage = DeliveryStage.ARRIVED_AT_DROPOFF, arrivedAtDropoffAtMillis = 4_000L)
        dispatchRepo.availability.value = RiderAvailability.ON_DELIVERY
        dispatchRepo.activeDelivery.value = arrivedAtDropoff

        val vm = RiderViewModel(
            dispatchRepo,
            FakeRiderEarningsRepository(),
            FakeConnectivityObserver(),
            FakeRiderLocationProvider()
        )
        collectUiState(vm)

        vm.advanceToNextStage()
        assertEquals(RiderActionError.VERIFICATION_REQUIRED, vm.uiState.value.actionError)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, vm.uiState.value.activeDelivery?.stage)
        assertNull(dispatchRepo.lastRequestedTargetStage)

        vm.clearActionError()
        vm.advanceDeliveryStage(DeliveryStage.DELIVERED)
        assertEquals(RiderActionError.VERIFICATION_REQUIRED, vm.uiState.value.actionError)
        assertNull(dispatchRepo.lastRequestedTargetStage)
    }

    @Test
    fun refreshEarnings_historyAndLocation_handleSuccessAndExceptions() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val earningsRepo = FakeRiderEarningsRepository()
        val connectivity = FakeConnectivityObserver()
        val locationProvider = FakeRiderLocationProvider()
        var now = 9_000L

        val vm = RiderViewModel(
            dispatchRepo,
            earningsRepo,
            connectivity,
            locationProvider,
            clock = { now }
        )
        collectUiState(vm)

        val completed = CompletedDelivery(
            deliveryId = "del_1",
            orderNumber = "AW-301",
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 12000L,
            reportedCashCollectedCentimes = null,
            codCollectionStatus = CodCollectionStatus.UNKNOWN_UNREPORTED,
            baseDeliveryFeeCentimes = 1600L,
            tipCentimes = 400L,
            distanceKm = 2.0,
            itemCount = 2,
            itemSummary = "2x Tajine",
            acceptedAtMillis = 1_000L,
            completedAtMillis = 8_000L
        )
        dispatchRepo.history.value = listOf(completed)
        assertEquals(listOf(completed), vm.uiState.value.deliveryHistory)

        val refreshedSummary = EarningsSummary(
            today = EarningsBreakdown(1, 1600L, 400L, 2000L, 12000L, 0L, 1),
            thisWeek = EarningsBreakdown(1, 1600L, 400L, 2000L, 12000L, 0L, 1),
            allTime = EarningsBreakdown(1, 1600L, 400L, 2000L, 12000L, 0L, 1)
        )
        earningsRepo.manualSummary = refreshedSummary
        vm.refreshEarnings()
        assertEquals(9_000L, earningsRepo.lastReferenceTimeMillis)
        assertEquals(refreshedSummary, vm.uiState.value.earningsSummary)

        // Exception during action maps to GENERAL_ACTION_FAILURE
        earningsRepo.shouldThrowOnGet = true
        vm.refreshEarnings(10_000L)
        assertEquals(RiderActionError.GENERAL_ACTION_FAILURE, vm.uiState.value.actionError)

        // Location refresh updates locationState
        val newLoc = RiderLocationState.Unavailable
        locationProvider.nextRefreshState = newLoc
        val refreshedLoc = vm.refreshLocation()
        assertEquals(newLoc, refreshedLoc)
        assertEquals(newLoc, vm.uiState.value.locationState)
    }

    @Test
    fun runAction_ignoresDuplicateCallWhilePreviousActionIsInProgress() = runTest(testDispatcher) {
        val deferredDispatch = object : RiderDispatchRepository {
            val availability = MutableStateFlow(RiderAvailability.ON_DELIVERY)
            val active = MutableStateFlow<ActiveDelivery?>(
                DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del_race", 1_000L)
                    .copy(stage = DeliveryStage.EN_ROUTE_TO_PICKUP)
            )
            var advanceCalls = 0
            val gate = kotlinx.coroutines.CompletableDeferred<Unit>()

            override fun observeAvailability(): Flow<RiderAvailability> = availability
            override fun observePendingOffer(): Flow<DeliveryOffer?> = MutableStateFlow(null)
            override fun observeActiveDelivery(): Flow<ActiveDelivery?> = active
            override fun observeDeliveryHistory(): Flow<List<CompletedDelivery>> = MutableStateFlow(emptyList())
            override suspend fun setOnline(online: Boolean) = AvailabilityChangeResult.ActiveDeliveryInProgress
            override suspend fun acceptOffer(offerId: String) = DispatchActionResult.ActiveDeliveryAlreadyExists
            override suspend fun declineOffer(offerId: String) {}
            override suspend fun expireOffer(offerId: String) {}

            override suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult {
                advanceCalls++
                gate.await()
                active.value = null
                availability.value = RiderAvailability.ONLINE_IDLE
                return DeliveryStageActionResult.NoActiveDelivery
            }
        }

        val vm = RiderViewModel(
            deferredDispatch,
            FakeRiderEarningsRepository(),
            FakeConnectivityObserver(),
            FakeRiderLocationProvider()
        )
        collectUiState(vm)

        // First call acquires the action slot and suspends on gate
        vm.advanceToNextStage()
        assertTrue(vm.uiState.value.isActionInProgress)
        assertEquals(1, deferredDispatch.advanceCalls)

        // Second rapid call while action is in progress must be ignored cleanly
        vm.advanceToNextStage()
        assertEquals(1, deferredDispatch.advanceCalls)

        deferredDispatch.gate.complete(Unit)
        assertFalse(vm.uiState.value.isActionInProgress)
    }

    @Test
    fun pendingAttemptConflict_and_exceptionalOutboxSyncOnReconnect_exposeExpectedUiState() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val arrived = DeliveryLifecycleEngine.acceptOffer(sampleOffer(), "del_conflict_1", 1_000L)
            .copy(stage = DeliveryStage.ARRIVED_AT_DROPOFF, arrivedAtDropoffAtMillis = 3_000L)
        dispatchRepo.availability.value = RiderAvailability.ON_DELIVERY
        dispatchRepo.activeDelivery.value = arrived

        val verificationRepo = FakeDeliveryVerificationRepository()
        val connectivity = FakeConnectivityObserver(initialOnline = false)
        val pendingRecord = DeliveryVerificationRecord(
            deliveryId = "del_conflict_1",
            orderNumber = "AW-301",
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = "idem_qr_1",
            requestedAtMillis = 4_000L,
            updatedAtMillis = 4_000L
        )
        val pendingOutbox = ExceptionalDeliveryOutboxRecord(
            deliveryId = "del_conflict_1",
            orderNumber = "AW-301",
            idempotencyKey = "idem_exc_1",
            reason = ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE,
            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
            attemptCount = 1,
            createdAtMillis = 5_000L,
            lastAttemptAtMillis = 5_000L
        )
        verificationRepo.verificationFlow.value = pendingRecord
        verificationRepo.activeOutboxFlow.value = pendingOutbox
        verificationRepo.pendingOutboxListFlow.value = listOf(pendingOutbox)
        verificationRepo.nextOtpResult = DeliveryVerificationActionResult.PendingAttemptConflict(pendingRecord)

        val vm = RiderViewModel(
            dispatchRepository = dispatchRepo,
            earningsRepository = FakeRiderEarningsRepository(),
            connectivityObserver = connectivity,
            locationProvider = FakeRiderLocationProvider(),
            verificationRepository = verificationRepo
        )
        collectUiState(vm)

        assertEquals(1, vm.uiState.value.pendingExceptionalOutboxCount)
        assertEquals(pendingOutbox, vm.uiState.value.activeExceptionalOutbox)

        vm.submitOtpVerification("482910")
        assertEquals(
            VerificationUiFeedback.PendingAttemptConflict(pendingRecord),
            vm.uiState.value.verificationFeedback
        )

        // Transitioning connectivity false -> true triggers outbox sync automatically
        connectivity.setOnline(true)
        assertEquals(1, verificationRepo.retryAllPendingOutboxCalls)

        // Manual retry triggers delivery-scoped retry when active delivery exists
        vm.retryPendingExceptionalOutbox()
        assertEquals("del_conflict_1", verificationRepo.lastRetriedOutboxDeliveryId)

        // ServerOutcomeConflict maps to VerificationUiFeedback.ServerOutcomeConflict
        val conflictedVerification = pendingRecord.copy(
            status = DeliveryVerificationStatus.SERVER_CONFLICT_PENDING_RESOLUTION,
            serverConfirmationId = "srv_conf_1"
        )
        verificationRepo.nextRetryResult = DeliveryVerificationActionResult.ServerOutcomeConflict(
            verificationRecord = conflictedVerification,
            outboxRecord = pendingOutbox
        )
        vm.retryPendingVerification()
        assertEquals(
            VerificationUiFeedback.ServerOutcomeConflict(conflictedVerification, pendingOutbox),
            vm.uiState.value.verificationFeedback
        )
    }

    @Test
    fun startupWhenAlreadyOnline_triggersPendingExceptionalOutboxSyncOnce() = runTest(testDispatcher) {
        val verificationRepo = FakeDeliveryVerificationRepository()
        val connectivity = FakeConnectivityObserver(initialOnline = true)

        val vm = RiderViewModel(
            dispatchRepository = FakeRiderDispatchRepository(),
            earningsRepository = FakeRiderEarningsRepository(),
            connectivityObserver = connectivity,
            locationProvider = FakeRiderLocationProvider(),
            verificationRepository = verificationRepo
        )
        collectUiState(vm)

        assertEquals(1, verificationRepo.retryAllPendingOutboxCalls)

        // Emitting offline then online triggers again on false -> true
        connectivity.setOnline(false)
        assertEquals(1, verificationRepo.retryAllPendingOutboxCalls)
        connectivity.setOnline(true)
        assertEquals(2, verificationRepo.retryAllPendingOutboxCalls)
    }

    @Test
    fun offlineConnectivityException_preservesActiveDeliveryAcrossSyncAndBlocksNewOffersAndDelivered() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val verificationRepo = FakeDeliveryVerificationRepository()
        val connectivity = FakeConnectivityObserver(initialOnline = false)

        val arrived = DeliveryLifecycleEngine.acceptOffer(sampleOffer("off_active"), "del_dec12_1", 1_000L)
            .copy(stage = DeliveryStage.ARRIVED_AT_DROPOFF, arrivedAtDropoffAtMillis = 3_000L)
        dispatchRepo.availability.value = RiderAvailability.ON_DELIVERY
        dispatchRepo.activeDelivery.value = arrived
        dispatchRepo.nextAcceptResult = DispatchActionResult.ActiveDeliveryAlreadyExists

        val offlineOutbox = ExceptionalDeliveryOutboxRecord(
            deliveryId = "del_dec12_1",
            orderNumber = "AW-301",
            idempotencyKey = "evt_offline_1",
            reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            sanitizedNote = "Offline verification failure (OTP)",
            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
            attemptCount = 1,
            createdAtMillis = 5_000L,
            lastAttemptAtMillis = 5_000L
        )
        verificationRepo.nextExceptionalResult = DeliveryVerificationActionResult.ExceptionalRecorded(
            outboxRecord = offlineOutbox,
            preservedVerification = null
        )
        verificationRepo.activeOutboxFlow.value = offlineOutbox
        verificationRepo.pendingOutboxListFlow.value = listOf(offlineOutbox)

        val vm = RiderViewModel(
            dispatchRepository = dispatchRepo,
            earningsRepository = FakeRiderEarningsRepository(),
            connectivityObserver = connectivity,
            locationProvider = FakeRiderLocationProvider(),
            verificationRepository = verificationRepo
        )
        collectUiState(vm)

        vm.reportExceptionalDelivery(
            reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            note = "Offline verification failure (OTP)"
        )
        val feedback = vm.uiState.value.verificationFeedback
        assertTrue(feedback is VerificationUiFeedback.ExceptionalDeliveryEscalated)
        assertEquals(arrived, vm.uiState.value.activeDelivery)
        assertEquals(RiderAvailability.ON_DELIVERY, vm.uiState.value.availability)

        // Attempt to accept a second delivery while unresolved -> blocked
        vm.acceptOffer("off_second")
        assertEquals(RiderActionError.ACTIVE_DELIVERY_ALREADY_EXISTS, vm.uiState.value.actionError)

        // Attempt to complete delivery manually -> blocked with VERIFICATION_REQUIRED
        vm.advanceDeliveryStage(DeliveryStage.DELIVERED)
        assertEquals(RiderActionError.VERIFICATION_REQUIRED, vm.uiState.value.actionError)

        // Reconnect updates outbox to SYNCED; active delivery MUST still stay reserved and non-DELIVERED
        val syncedOutbox = offlineOutbox.copy(
            syncStatus = ExceptionalOutboxSyncStatus.SYNCED,
            attemptCount = 2,
            supportCaseId = "srv_case_dec12",
            syncedAtMillis = 9_000L
        )
        verificationRepo.activeOutboxFlow.value = syncedOutbox
        verificationRepo.pendingOutboxListFlow.value = emptyList()
        connectivity.setOnline(true)

        assertEquals(1, verificationRepo.retryAllPendingOutboxCalls)
        assertEquals(arrived, vm.uiState.value.activeDelivery)
        assertEquals(RiderAvailability.ON_DELIVERY, vm.uiState.value.availability)
        assertTrue(vm.uiState.value.deliveryHistory.isEmpty())
        assertTrue(vm.uiState.value.activeExceptionalOutbox?.isAwaitingBackendResolution == true)
    }

    @Test
    fun `RISK-01 and RISK-06 cancelOfflinePendingVerification clears pending feedback and pending outbox schedules background sync`() = runTest(testDispatcher) {
        val dispatchRepo = FakeRiderDispatchRepository()
        val earningsRepo = FakeRiderEarningsRepository()
        val verificationRepo = FakeDeliveryVerificationRepository()
        val connectivity = FakeConnectivityObserver(initialOnline = false)
        val locationProvider = FakeRiderLocationProvider()
        var scheduledCount = 0

        val arrived = DeliveryLifecycleEngine.acceptOffer(sampleOffer("off_vm_r01"), "del_vm_r01", 1_000L)
            .copy(stage = DeliveryStage.ARRIVED_AT_DROPOFF, arrivedAtDropoffAtMillis = 3_000L)
        val pendingRecord = DeliveryVerificationRecord(
            deliveryId = arrived.deliveryId,
            orderNumber = arrived.orderNumber,
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = "idem_vm_off",
            failureReason = VerificationFailureReason.NETWORK_UNAVAILABLE,
            attemptCount = 1,
            requestedAtMillis = 1_000L,
            updatedAtMillis = 1_000L
        )
        val pendingOutbox = ExceptionalDeliveryOutboxRecord(
            deliveryId = arrived.deliveryId,
            orderNumber = arrived.orderNumber,
            idempotencyKey = "idem_out_vm",
            reason = ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE,
            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
            attemptCount = 1,
            createdAtMillis = 1_000L,
            lastAttemptAtMillis = 1_000L
        )
        dispatchRepo.availability.value = RiderAvailability.ON_DELIVERY
        dispatchRepo.activeDelivery.value = arrived
        verificationRepo.verificationFlow.value = pendingRecord
        verificationRepo.pendingOutboxListFlow.value = listOf(pendingOutbox)
        verificationRepo.nextCancelOfflineResult = null

        val vm = RiderViewModel(
            dispatchRepository = dispatchRepo,
            earningsRepository = earningsRepo,
            connectivityObserver = connectivity,
            locationProvider = locationProvider,
            verificationRepository = verificationRepo,
            outboxSyncScheduler = { scheduledCount++ }
        )
        collectUiState(vm)

        assertTrue(scheduledCount >= 1)
        vm.cancelOfflinePendingVerification()
        assertEquals(1, verificationRepo.cancelOfflineCalls)
        assertNull(vm.uiState.value.verificationFeedback)
    }

    private class FakeDeliveryVerificationRepository : DeliveryVerificationRepository {
        val verificationFlow = MutableStateFlow<DeliveryVerificationRecord?>(null)
        val activeOutboxFlow = MutableStateFlow<ExceptionalDeliveryOutboxRecord?>(null)
        val pendingOutboxListFlow = MutableStateFlow<List<ExceptionalDeliveryOutboxRecord>>(emptyList())

        var nextQrResult: DeliveryVerificationActionResult = DeliveryVerificationActionResult.InvalidInputFormat
        var nextOtpResult: DeliveryVerificationActionResult = DeliveryVerificationActionResult.InvalidInputFormat
        var nextRetryResult: DeliveryVerificationActionResult = DeliveryVerificationActionResult.InvalidInputFormat
        var nextExceptionalResult: DeliveryVerificationActionResult = DeliveryVerificationActionResult.InvalidInputFormat
        var nextOutboxRetryResult: DeliveryVerificationActionResult? = null
        var nextCancelOfflineResult: DeliveryVerificationActionResult? = null
        var cancelOfflineCalls = 0
        var retryAllPendingOutboxCalls = 0
        var lastRetriedOutboxDeliveryId: String? = null

        override fun observeVerificationForDelivery(deliveryId: String): Flow<DeliveryVerificationRecord?> = verificationFlow
        override fun observePendingExceptionalOutbox(): Flow<List<ExceptionalDeliveryOutboxRecord>> = pendingOutboxListFlow
        override fun observeExceptionalOutboxForDelivery(deliveryId: String): Flow<ExceptionalDeliveryOutboxRecord?> = activeOutboxFlow
        override suspend fun getVerificationForDelivery(deliveryId: String): DeliveryVerificationRecord? = verificationFlow.value
        override suspend fun submitQrVerification(deliveryId: String, rawQrPayload: String) = nextQrResult
        override suspend fun submitOtpVerification(deliveryId: String, otpCode: String) = nextOtpResult
        override suspend fun retryPendingVerification(deliveryId: String) = nextRetryResult
        override suspend fun cancelOfflinePendingAttempt(deliveryId: String): DeliveryVerificationActionResult? {
            cancelOfflineCalls++
            return nextCancelOfflineResult
        }
        override suspend fun reportExceptionalDelivery(deliveryId: String, reason: ExceptionalDeliveryReason, note: String?) = nextExceptionalResult

        override suspend fun retryPendingExceptionalReports(): List<DeliveryVerificationActionResult> {
            retryAllPendingOutboxCalls++
            return emptyList()
        }

        override suspend fun retryExceptionalOutboxForDelivery(deliveryId: String): DeliveryVerificationActionResult? {
            lastRetriedOutboxDeliveryId = deliveryId
            return nextOutboxRetryResult
        }
    }

    private class FakeRiderDispatchRepository : RiderDispatchRepository {
        val availability = MutableStateFlow(RiderAvailability.OFFLINE)
        val pendingOffer = MutableStateFlow<DeliveryOffer?>(null)
        val activeDelivery = MutableStateFlow<ActiveDelivery?>(null)
        val history = MutableStateFlow<List<CompletedDelivery>>(emptyList())

        var nextAvailabilityResult: AvailabilityChangeResult? = null
        var nextAcceptResult: DispatchActionResult = DispatchActionResult.OfferNotFound
        var nextStageResult: DeliveryStageActionResult = DeliveryStageActionResult.NoActiveDelivery
        var onAcceptSideEffect: (() -> Unit)? = null
        var onAdvanceSideEffect: (() -> Unit)? = null

        var lastDeclinedOfferId: String? = null
        var lastExpiredOfferId: String? = null
        var lastRequestedTargetStage: DeliveryStage? = null

        override fun observeAvailability(): Flow<RiderAvailability> = availability
        override fun observePendingOffer(): Flow<DeliveryOffer?> = pendingOffer
        override fun observeActiveDelivery(): Flow<ActiveDelivery?> = activeDelivery
        override fun observeDeliveryHistory(): Flow<List<CompletedDelivery>> = history

        override suspend fun setOnline(online: Boolean): AvailabilityChangeResult {
            nextAvailabilityResult?.let { return it }
            val next = if (online) RiderAvailability.ONLINE_IDLE else RiderAvailability.OFFLINE
            availability.value = next
            return AvailabilityChangeResult.Updated(next)
        }

        override suspend fun acceptOffer(offerId: String): DispatchActionResult {
            if (nextAcceptResult is DispatchActionResult.Accepted) {
                onAcceptSideEffect?.invoke()
            }
            return nextAcceptResult
        }

        override suspend fun declineOffer(offerId: String) {
            lastDeclinedOfferId = offerId
        }

        override suspend fun expireOffer(offerId: String) {
            lastExpiredOfferId = offerId
        }

        override suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult {
            lastRequestedTargetStage = targetStage
            if (nextStageResult is DeliveryStageActionResult.Updated ||
                nextStageResult is DeliveryStageActionResult.Completed
            ) {
                onAdvanceSideEffect?.invoke()
            }
            return nextStageResult
        }
    }

    private class FakeRiderEarningsRepository : RiderEarningsRepository {
        val completedFlow = MutableStateFlow<List<CompletedDelivery>>(emptyList())
        val summaryFlow = MutableStateFlow(EarningsSummary())
        var manualSummary: EarningsSummary = EarningsSummary()
        var lastReferenceTimeMillis: Long? = null
        var shouldThrowOnGet = false

        override fun observeCompletedDeliveries(): Flow<List<CompletedDelivery>> = completedFlow
        override fun observeEarningsSummary(): Flow<EarningsSummary> = summaryFlow
        override suspend fun getEarningsSummary(referenceTimeMillis: Long): EarningsSummary {
            lastReferenceTimeMillis = referenceTimeMillis
            if (shouldThrowOnGet) throw IllegalStateException("Test failure")
            return manualSummary
        }
    }

    private class FakeConnectivityObserver(initialOnline: Boolean = true) : ConnectivityObserver {
        private val _isOnline = MutableStateFlow(initialOnline)
        override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
        var released = false

        fun setOnline(online: Boolean) {
            _isOnline.value = online
        }

        override fun refresh(): Boolean = _isOnline.value

        override fun release() {
            released = true
        }
    }

    private class FakeRiderLocationProvider(
        initialPermission: LocationPermissionStatus = LocationPermissionStatus(false, false),
        initialState: RiderLocationState = RiderLocationState.PermissionMissing
    ) : RiderLocationProvider {
        private val _permissionStatus = MutableStateFlow(initialPermission)
        override val permissionStatus: StateFlow<LocationPermissionStatus> = _permissionStatus.asStateFlow()

        private val _locationState = MutableStateFlow(initialState)
        override val locationState: StateFlow<RiderLocationState> = _locationState.asStateFlow()

        var nextRefreshState: RiderLocationState = initialState

        fun emit(permission: LocationPermissionStatus, state: RiderLocationState) {
            _permissionStatus.value = permission
            _locationState.value = state
            nextRefreshState = state
        }

        override fun checkPermissionStatus(): LocationPermissionStatus = _permissionStatus.value

        override fun refreshLocation(): RiderLocationState {
            _locationState.value = nextRefreshState
            return nextRefreshState
        }
    }
}
