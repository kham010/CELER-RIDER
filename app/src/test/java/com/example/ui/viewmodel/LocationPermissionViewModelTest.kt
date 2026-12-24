package com.example.ui.viewmodel

import com.example.data.model.ActiveDelivery
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryStage
import com.example.data.model.EarningsSummary
import com.example.data.model.RiderAvailability
import com.example.data.network.ConnectivityObserver
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderCoordinates
import com.example.domain.location.RiderLocationProvider
import com.example.domain.location.RiderLocationState
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.repository.RiderEarningsRepository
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
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocationPermissionViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.collectUiState(vm: RiderViewModel) {
        backgroundScope.launch(testDispatcher) {
            vm.uiState.collect {}
        }
    }

    @Test
    fun goOnlineWithoutPermission_doesNotCallRefreshLocation_andKeepsPermissionMissing() =
        runTest(testDispatcher) {
            val dispatchRepo = FakeDispatchRepository()
            val earningsRepo = FakeEarningsRepository()
            val connectivity = FakeConnectivity()
            val locationProvider = FakeRiderLocationProvider(
                initialPermission = LocationPermissionStatus(false, false),
                initialState = RiderLocationState.PermissionMissing
            )

            val vm = RiderViewModel(
                dispatchRepository = dispatchRepo,
                earningsRepository = earningsRepo,
                connectivityObserver = connectivity,
                locationProvider = locationProvider
            )
            collectUiState(vm)

            assertEquals(RiderLocationState.PermissionMissing, vm.uiState.value.locationState)

            vm.goOnline()

            assertEquals(RiderAvailability.ONLINE_IDLE, vm.uiState.value.availability)
            assertEquals(0, locationProvider.refreshCalls)
            assertEquals(RiderLocationState.PermissionMissing, vm.uiState.value.locationState)
        }

    @Test
    fun permissionGranted_transitionsFromPermissionMissingToAvailable_onRefreshAndOnlineIdle() =
        runTest(testDispatcher) {
            val dispatchRepo = FakeDispatchRepository()
            val earningsRepo = FakeEarningsRepository()
            val connectivity = FakeConnectivity()
            val locationProvider = FakeRiderLocationProvider(
                initialPermission = LocationPermissionStatus(false, false),
                initialState = RiderLocationState.PermissionMissing
            )

            val vm = RiderViewModel(
                dispatchRepository = dispatchRepo,
                earningsRepository = earningsRepo,
                connectivityObserver = connectivity,
                locationProvider = locationProvider
            )
            collectUiState(vm)

            assertEquals(RiderLocationState.PermissionMissing, vm.uiState.value.locationState)

            val grantedPermission = LocationPermissionStatus(
                hasFineLocation = true,
                hasCoarseLocation = true
            )
            val availableState = RiderLocationState.Available(
                coordinates = RiderCoordinates(33.5912, -7.6245, accuracyMeters = 10f),
                permissionStatus = grantedPermission
            )
            locationProvider.grantPermission(grantedPermission, nextState = availableState)

            // Transition triggered immediately after permission grant
            val refreshed = vm.refreshLocation()
            assertEquals(1, locationProvider.refreshCalls)
            assertEquals(availableState, refreshed)
            assertEquals(availableState, vm.uiState.value.locationState)

            // Transitioning to ONLINE_IDLE with granted permission refreshes once more
            vm.goOnline()
            assertEquals(RiderAvailability.ONLINE_IDLE, vm.uiState.value.availability)
            assertEquals(2, locationProvider.refreshCalls)
            assertEquals(availableState, vm.uiState.value.locationState)
        }

    private class FakeDispatchRepository : RiderDispatchRepository {
        val availability = MutableStateFlow(RiderAvailability.OFFLINE)
        private val pendingOffer = MutableStateFlow<DeliveryOffer?>(null)
        private val activeDelivery = MutableStateFlow<ActiveDelivery?>(null)
        private val history = MutableStateFlow<List<CompletedDelivery>>(emptyList())

        override fun observeAvailability(): Flow<RiderAvailability> = availability
        override fun observePendingOffer(): Flow<DeliveryOffer?> = pendingOffer
        override fun observeActiveDelivery(): Flow<ActiveDelivery?> = activeDelivery
        override fun observeDeliveryHistory(): Flow<List<CompletedDelivery>> = history

        override suspend fun setOnline(online: Boolean): AvailabilityChangeResult {
            val next = if (online) RiderAvailability.ONLINE_IDLE else RiderAvailability.OFFLINE
            availability.value = next
            return AvailabilityChangeResult.Updated(next)
        }

        override suspend fun acceptOffer(offerId: String): DispatchActionResult =
            DispatchActionResult.OfferNotFound

        override suspend fun declineOffer(offerId: String) = Unit
        override suspend fun expireOffer(offerId: String) = Unit

        override suspend fun advanceDeliveryStage(targetStage: DeliveryStage): DeliveryStageActionResult =
            DeliveryStageActionResult.NoActiveDelivery
    }

    private class FakeEarningsRepository : RiderEarningsRepository {
        private val deliveries = MutableStateFlow<List<CompletedDelivery>>(emptyList())
        private val summary = MutableStateFlow(EarningsSummary())
        override fun observeCompletedDeliveries(): Flow<List<CompletedDelivery>> = deliveries
        override fun observeEarningsSummary(): Flow<EarningsSummary> = summary
        override suspend fun getEarningsSummary(referenceTimeMillis: Long): EarningsSummary = summary.value
    }

    private class FakeConnectivity : ConnectivityObserver {
        private val _isOnline = MutableStateFlow(true)
        override val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
        override fun refresh(): Boolean = _isOnline.value
        override fun release() = Unit
    }

    private class FakeRiderLocationProvider(
        initialPermission: LocationPermissionStatus,
        initialState: RiderLocationState
    ) : RiderLocationProvider {
        private val _permissionStatus = MutableStateFlow(initialPermission)
        override val permissionStatus: StateFlow<LocationPermissionStatus> =
            _permissionStatus.asStateFlow()

        private val _locationState = MutableStateFlow(initialState)
        override val locationState: StateFlow<RiderLocationState> = _locationState.asStateFlow()

        var nextRefreshState: RiderLocationState = initialState
        var refreshCalls: Int = 0
            private set

        fun grantPermission(
            permission: LocationPermissionStatus,
            nextState: RiderLocationState
        ) {
            _permissionStatus.value = permission
            nextRefreshState = nextState
        }

        override fun checkPermissionStatus(): LocationPermissionStatus = _permissionStatus.value

        override fun refreshLocation(): RiderLocationState {
            refreshCalls += 1
            _locationState.value = nextRefreshState
            return nextRefreshState
        }
    }
}
