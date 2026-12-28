package com.example.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.demo.DemoCredentials
import com.example.data.demo.DemoModeController
import com.example.data.dispatch.DispatchSubscriptionConditions
import com.example.data.dispatch.SupabaseRiderDispatchRepository
import com.example.data.local.PreferencesManager
import com.example.data.location.AndroidRiderLocationProvider
import com.example.data.model.ActiveDelivery
import com.example.data.model.CompletedDelivery
import com.example.data.model.DeliveryOffer
import com.example.data.model.DeliveryStage
import com.example.data.model.EarningsSummary
import com.example.data.model.RiderAvailability
import com.example.data.network.ConnectivityObserver
import com.example.data.repository.RiderServiceProvider
import com.example.data.sync.ExceptionalOutboxSyncScheduler
import com.example.domain.DeliveryLifecycleEngine
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.dispatch.DispatchUserNotice
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderLocationProvider
import com.example.domain.location.RiderLocationState
import com.example.domain.repository.AvailabilityChangeResult
import com.example.domain.repository.DeliveryStageActionResult
import com.example.domain.repository.DeliveryVerificationActionResult
import com.example.domain.repository.DeliveryVerificationRepository
import com.example.domain.repository.DispatchActionResult
import com.example.domain.repository.ReportCodCashResult
import com.example.domain.repository.RiderDispatchRepository
import com.example.domain.repository.RiderEarningsRepository
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.VerificationFailureReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RiderActionError {
    AVAILABILITY_REJECTED_ACTIVE_DELIVERY,
    OFFER_NOT_FOUND,
    OFFER_EXPIRED,
    ACTIVE_DELIVERY_ALREADY_EXISTS,
    RIDER_OFFLINE,
    NO_ACTIVE_DELIVERY,
    INVALID_STAGE_TRANSITION,
    VERIFICATION_REQUIRED,
    GENERAL_ACTION_FAILURE
}

sealed interface VerificationUiFeedback {
    data class VerifiedSuccess(
        val orderNumber: String,
        val serverConfirmationId: String?
    ) : VerificationUiFeedback

    data class PendingServerConfirmation(
        val isOffline: Boolean,
        val record: DeliveryVerificationRecord
    ) : VerificationUiFeedback

    data class VerificationRejected(
        val reason: VerificationFailureReason,
        val remainingOtpAttempts: Int? = null
    ) : VerificationUiFeedback

    data object DuplicateScanIgnored : VerificationUiFeedback

    data object InvalidOtpInputFormat : VerificationUiFeedback

    data class ExceptionalDeliveryEscalated(
        val outboxRecord: ExceptionalDeliveryOutboxRecord,
        val preservedVerification: DeliveryVerificationRecord? = null
    ) : VerificationUiFeedback

    data class PendingAttemptConflict(
        val pendingRecord: DeliveryVerificationRecord
    ) : VerificationUiFeedback

    data class ServerOutcomeConflict(
        val verificationRecord: DeliveryVerificationRecord,
        val outboxRecord: ExceptionalDeliveryOutboxRecord
    ) : VerificationUiFeedback
}

data class RiderUiState(
    val isLoading: Boolean = true,
    val availability: RiderAvailability = RiderAvailability.OFFLINE,
    val pendingOffer: DeliveryOffer? = null,
    val activeDelivery: ActiveDelivery? = null,
    val activeVerification: DeliveryVerificationRecord? = null,
    val activeExceptionalOutbox: ExceptionalDeliveryOutboxRecord? = null,
    val pendingExceptionalOutboxCount: Int = 0,
    val deliveryHistory: List<CompletedDelivery> = emptyList(),
    val earningsSummary: EarningsSummary = EarningsSummary(),
    val isOnline: Boolean = true,
    val locationPermissionStatus: LocationPermissionStatus = LocationPermissionStatus(
        hasFineLocation = false,
        hasCoarseLocation = false
    ),
    val locationState: RiderLocationState = RiderLocationState.PermissionMissing,
    val isActionInProgress: Boolean = false,
    val isVerifyingDelivery: Boolean = false,
    val verificationFeedback: VerificationUiFeedback? = null,
    val actionError: RiderActionError? = null,
    val demoModeEnabled: Boolean = false,
    val demoActiveCredentials: DemoCredentials? = null,
    val codCashError: ReportCodCashResult? = null,
    val dispatchNotice: DispatchUserNotice? = null,
    val serverClockOffsetMillis: Long = 0L
)

private data class RiderDispatchSnapshot(
    val availability: RiderAvailability,
    val pendingOffer: DeliveryOffer?,
    val activeDelivery: ActiveDelivery?,
    val activeVerification: DeliveryVerificationRecord?,
    val activeExceptionalOutbox: ExceptionalDeliveryOutboxRecord?,
    val pendingExceptionalOutboxCount: Int,
    val deliveryHistory: List<CompletedDelivery>
)

private data class RiderActionUiState(
    val isActionInProgress: Boolean = false,
    val isVerifyingDelivery: Boolean = false,
    val verificationFeedback: VerificationUiFeedback? = null,
    val actionError: RiderActionError? = null,
    val codCashError: ReportCodCashResult? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class RiderViewModel(
    private val dispatchRepository: RiderDispatchRepository,
    private val earningsRepository: RiderEarningsRepository,
    private val connectivityObserver: ConnectivityObserver,
    private val locationProvider: RiderLocationProvider,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val verificationRepository: DeliveryVerificationRepository? = null,
    private val outboxSyncScheduler: ExceptionalOutboxSyncScheduler? = null,
    private val demoModeEnabledFlow: Flow<Boolean> = flowOf(false),
    private val supabaseDispatchRepository: SupabaseRiderDispatchRepository? = null,
    private val dispatchScopeToCancel: CoroutineScope? = null,
    private val allowDemoMode: Boolean = false
) : ViewModel() {

    private val actionState = MutableStateFlow(RiderActionUiState())
    private val manualEarningsOverride = MutableStateFlow<EarningsSummary?>(null)

    private val activeVerificationFlow = dispatchRepository.observeActiveDelivery()
        .flatMapLatest { active ->
            if (active != null && verificationRepository != null) {
                verificationRepository.observeVerificationForDelivery(active.deliveryId)
            } else {
                flowOf(null)
            }
        }

    private val activeExceptionalOutboxFlow = dispatchRepository.observeActiveDelivery()
        .flatMapLatest { active ->
            if (active != null && verificationRepository != null) {
                verificationRepository.observeExceptionalOutboxForDelivery(active.deliveryId)
            } else {
                flowOf(null)
            }
        }

    private val pendingExceptionalOutboxFlow =
        verificationRepository?.observePendingExceptionalOutbox() ?: flowOf(emptyList())

    private val verificationAndOutboxFlow = combine(
        activeVerificationFlow,
        activeExceptionalOutboxFlow,
        pendingExceptionalOutboxFlow
    ) { activeVerification, activeOutbox, pendingOutbox ->
        Triple(activeVerification, activeOutbox, pendingOutbox.size)
    }

    private val dispatchSnapshotFlow = combine(
        dispatchRepository.observeAvailability(),
        dispatchRepository.observePendingOffer(),
        dispatchRepository.observeActiveDelivery(),
        verificationAndOutboxFlow,
        dispatchRepository.observeDeliveryHistory()
    ) { availability, pendingOffer, activeDelivery, verificationAndOutbox, deliveryHistory ->
        RiderDispatchSnapshot(
            availability = availability,
            pendingOffer = pendingOffer,
            activeDelivery = activeDelivery,
            activeVerification = verificationAndOutbox.first,
            activeExceptionalOutbox = verificationAndOutbox.second,
            pendingExceptionalOutboxCount = verificationAndOutbox.third,
            deliveryHistory = deliveryHistory
        )
    }

    private val liveEarningsFlow = earningsRepository.observeEarningsSummary()
        .onEach {
            manualEarningsOverride.value = null
        }

    private val resolvedEarningsFlow = combine(
        liveEarningsFlow,
        manualEarningsOverride
    ) { liveSummary, manualOverride ->
        manualOverride ?: liveSummary
    }

    private val locationSnapshotFlow = combine(
        locationProvider.permissionStatus,
        locationProvider.locationState
    ) { permissionStatus, locationState ->
        permissionStatus to locationState
    }

    private val platformAndEarningsFlow = combine(
        resolvedEarningsFlow,
        connectivityObserver.isOnline,
        locationSnapshotFlow,
        actionState
    ) { earnings, isOnline, locationSnapshot, actionUi ->
        PlatformAndEarningsSnapshot(
            earningsSummary = earnings,
            isOnline = isOnline,
            permissionStatus = locationSnapshot.first,
            locationState = locationSnapshot.second,
            isActionInProgress = actionUi.isActionInProgress,
            isVerifyingDelivery = actionUi.isVerifyingDelivery,
            verificationFeedback = actionUi.verificationFeedback,
            actionError = actionUi.actionError,
            codCashError = actionUi.codCashError
        )
    }

    private val supabaseDispatchMetaFlow = combine(
        supabaseDispatchRepository?.dispatchNotice ?: flowOf(null),
        supabaseDispatchRepository?.serverClockOffsetMillis ?: flowOf(0L)
    ) { notice, clockOffset ->
        notice to clockOffset
    }

    val uiState: StateFlow<RiderUiState> = combine(
        dispatchSnapshotFlow,
        platformAndEarningsFlow,
        demoModeEnabledFlow,
        supabaseDispatchMetaFlow
    ) { dispatch, platform, demoEnabled, supabaseMeta ->
        val effectiveDemoEnabled = allowDemoMode && demoEnabled
        val demoCreds = if (effectiveDemoEnabled) {
            dispatch.activeDelivery?.let { active ->
                DemoModeController.credentialsForDelivery(
                    deliveryId = active.deliveryId,
                    orderNumber = active.orderNumber
                )
            }
        } else {
            null
        }
        RiderUiState(
            isLoading = false,
            availability = dispatch.availability,
            pendingOffer = dispatch.pendingOffer,
            activeDelivery = dispatch.activeDelivery,
            activeVerification = dispatch.activeVerification,
            activeExceptionalOutbox = dispatch.activeExceptionalOutbox,
            pendingExceptionalOutboxCount = dispatch.pendingExceptionalOutboxCount,
            deliveryHistory = dispatch.deliveryHistory,
            earningsSummary = platform.earningsSummary,
            isOnline = platform.isOnline,
            locationPermissionStatus = platform.permissionStatus,
            locationState = platform.locationState,
            isActionInProgress = platform.isActionInProgress,
            isVerifyingDelivery = platform.isVerifyingDelivery,
            verificationFeedback = platform.verificationFeedback,
            actionError = platform.actionError,
            demoModeEnabled = effectiveDemoEnabled,
            demoActiveCredentials = demoCreds,
            codCashError = platform.codCashError,
            dispatchNotice = if (effectiveDemoEnabled) null else supabaseMeta.first,
            serverClockOffsetMillis = if (effectiveDemoEnabled) 0L else supabaseMeta.second
        )
    }.catch {
        emit(
            RiderUiState(
                isLoading = false,
                isOnline = connectivityObserver.isOnline.value,
                locationPermissionStatus = locationProvider.permissionStatus.value,
                locationState = locationProvider.locationState.value,
                actionError = RiderActionError.GENERAL_ACTION_FAILURE
            )
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = RiderUiState(
            isLoading = true,
            isOnline = connectivityObserver.isOnline.value,
            locationPermissionStatus = locationProvider.permissionStatus.value,
            locationState = locationProvider.locationState.value
        )
    )

    init {
        if (verificationRepository != null) {
            if (outboxSyncScheduler != null) {
                viewModelScope.launch {
                    verificationRepository.observePendingExceptionalOutbox().collect { pending ->
                        if (pending.isNotEmpty()) {
                            outboxSyncScheduler.schedulePendingSync()
                        }
                    }
                }
            }
            viewModelScope.launch {
                var hasTriggeredInitialOnlineSync = false
                var wasOnline = false
                connectivityObserver.isOnline.collect { online ->
                    val shouldRetry = if (!hasTriggeredInitialOnlineSync) {
                        hasTriggeredInitialOnlineSync = true
                        online
                    } else {
                        !wasOnline && online
                    }
                    wasOnline = online
                    if (shouldRetry) {
                        runCatching { verificationRepository.retryPendingExceptionalReports() }
                        val activeDeliveryId = uiState.value.activeDelivery?.deliveryId
                        if (activeDeliveryId != null) {
                            runCatching {
                                verificationRepository.reconcileExceptionalResolution(activeDeliveryId)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Re-checks a locally recorded exceptional delivery when the app returns to foreground.
     * The repository applies only terminal states confirmed by the authenticated server.
     */
    fun refreshExceptionalResolution() {
        val repository = verificationRepository ?: return
        val deliveryId = uiState.value.activeDelivery?.deliveryId ?: return
        viewModelScope.launch {
            try {
                repository.reconcileExceptionalResolution(deliveryId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the delivery active; a later foreground/connectivity refresh can retry.
            }
        }
    }

    fun goOnline() {
        setOnline(true)
    }

    fun goOffline() {
        setOnline(false)
    }

    fun setOnline(online: Boolean) {
        runAction {
            when (val result = dispatchRepository.setOnline(online)) {
                is AvailabilityChangeResult.Updated -> {
                    clearActionError()
                    if (result.availability == RiderAvailability.ONLINE_IDLE &&
                        locationProvider.checkPermissionStatus().isAnyGranted
                    ) {
                        locationProvider.refreshLocation()
                    }
                }
                AvailabilityChangeResult.ActiveDeliveryInProgress -> setActionError(
                    RiderActionError.AVAILABILITY_REJECTED_ACTIVE_DELIVERY
                )
            }
        }
    }

    fun acceptOffer(offerId: String) {
        runAction {
            when (dispatchRepository.acceptOffer(offerId)) {
                is DispatchActionResult.Accepted -> {
                    clearActionError()
                    clearVerificationFeedback()
                }
                DispatchActionResult.OfferNotFound -> {
                    if (!hasActiveSupabaseNotice()) {
                        setActionError(RiderActionError.OFFER_NOT_FOUND)
                    }
                }
                DispatchActionResult.OfferExpired -> {
                    if (!hasActiveSupabaseNotice()) {
                        setActionError(RiderActionError.OFFER_EXPIRED)
                    }
                }
                DispatchActionResult.ActiveDeliveryAlreadyExists -> {
                    if (!hasActiveSupabaseNotice()) {
                        setActionError(RiderActionError.ACTIVE_DELIVERY_ALREADY_EXISTS)
                    }
                }
                DispatchActionResult.RiderOffline -> {
                    if (!hasActiveSupabaseNotice()) {
                        setActionError(RiderActionError.RIDER_OFFLINE)
                    }
                }
            }
        }
    }

    fun declineOffer(offerId: String) {
        runAction {
            dispatchRepository.declineOffer(offerId)
            clearActionError()
        }
    }

    fun expireOffer(offerId: String) {
        runAction {
            dispatchRepository.expireOffer(offerId)
        }
    }

    fun advanceToNextStage() {
        val currentDelivery = uiState.value.activeDelivery
        if (currentDelivery == null) {
            setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
            return
        }
        if (currentDelivery.stage == DeliveryStage.ARRIVED_AT_DROPOFF) {
            // Security guardrail: never allow manual completion bypass without QR/OTP verification.
            setActionError(RiderActionError.VERIFICATION_REQUIRED)
            return
        }
        val nextStage = DeliveryLifecycleEngine.nextStage(currentDelivery.stage)
        if (nextStage == null) {
            setActionError(RiderActionError.INVALID_STAGE_TRANSITION)
            return
        }
        advanceDeliveryStage(nextStage)
    }

    fun advanceDeliveryStage(targetStage: DeliveryStage) {
        if (targetStage == DeliveryStage.DELIVERED) {
            // Security guardrail: DELIVERED requires server verification acknowledgement.
            setActionError(RiderActionError.VERIFICATION_REQUIRED)
            return
        }
        runAction {
            when (dispatchRepository.advanceDeliveryStage(targetStage)) {
                is DeliveryStageActionResult.Updated,
                is DeliveryStageActionResult.Completed -> clearActionError()
                DeliveryStageActionResult.NoActiveDelivery ->
                    setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
                is DeliveryStageActionResult.InvalidTransition -> {
                    if (!hasActiveSupabaseNotice()) {
                        setActionError(RiderActionError.INVALID_STAGE_TRANSITION)
                    }
                }
                is DeliveryStageActionResult.VerificationRequired ->
                    setActionError(RiderActionError.VERIFICATION_REQUIRED)
            }
        }
    }

    fun submitQrVerification(rawQrPayload: String) {
        val delivery = uiState.value.activeDelivery ?: run {
            setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
            return
        }
        val repo = verificationRepository ?: run {
            setActionError(RiderActionError.GENERAL_ACTION_FAILURE)
            return
        }
        runVerificationAction {
            val result = repo.submitQrVerification(delivery.deliveryId, rawQrPayload)
            handleVerificationResult(delivery.orderNumber, result)
        }
    }

    fun submitOtpVerification(otpCode: String) {
        val delivery = uiState.value.activeDelivery ?: run {
            setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
            return
        }
        val repo = verificationRepository ?: run {
            setActionError(RiderActionError.GENERAL_ACTION_FAILURE)
            return
        }
        runVerificationAction {
            val result = repo.submitOtpVerification(delivery.deliveryId, otpCode)
            handleVerificationResult(delivery.orderNumber, result)
        }
    }

    fun retryPendingVerification() {
        val delivery = uiState.value.activeDelivery ?: run {
            setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
            return
        }
        val repo = verificationRepository ?: run {
            setActionError(RiderActionError.GENERAL_ACTION_FAILURE)
            return
        }
        runVerificationAction {
            val result = repo.retryPendingVerification(delivery.deliveryId)
            handleVerificationResult(delivery.orderNumber, result)
        }
    }

    fun cancelOfflinePendingVerification() {
        val delivery = uiState.value.activeDelivery ?: run {
            setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
            return
        }
        val repo = verificationRepository ?: run {
            setActionError(RiderActionError.GENERAL_ACTION_FAILURE)
            return
        }
        runVerificationAction {
            val conflictOrResult = repo.cancelOfflinePendingAttempt(delivery.deliveryId)
            if (conflictOrResult == null) {
                actionState.update { it.copy(actionError = null, verificationFeedback = null) }
            } else {
                handleVerificationResult(delivery.orderNumber, conflictOrResult)
            }
        }
    }

    fun reportExceptionalDelivery(reason: ExceptionalDeliveryReason, note: String?) {
        val delivery = uiState.value.activeDelivery ?: run {
            setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
            return
        }
        val repo = verificationRepository ?: run {
            setActionError(RiderActionError.GENERAL_ACTION_FAILURE)
            return
        }
        runVerificationAction {
            val result = repo.reportExceptionalDelivery(delivery.deliveryId, reason, note)
            handleVerificationResult(delivery.orderNumber, result)
        }
    }

    fun retryPendingExceptionalOutbox() {
        val repo = verificationRepository ?: run {
            setActionError(RiderActionError.GENERAL_ACTION_FAILURE)
            return
        }
        val delivery = uiState.value.activeDelivery
        runVerificationAction {
            if (delivery != null) {
                val result = repo.retryExceptionalOutboxForDelivery(delivery.deliveryId)
                if (result != null) {
                    handleVerificationResult(delivery.orderNumber, result)
                } else {
                    repo.retryPendingExceptionalReports()
                }
            } else {
                repo.retryPendingExceptionalReports()
            }
        }
    }

    fun reportCodCashCollected(amountCentimes: Long) {
        val delivery = uiState.value.activeDelivery ?: run {
            actionState.update { it.copy(codCashError = ReportCodCashResult.DeliveryNotActive) }
            return
        }
        runAction {
            when (val result = dispatchRepository.reportCodCashCollected(delivery.deliveryId, amountCentimes)) {
                is ReportCodCashResult.Success -> actionState.update { it.copy(codCashError = null) }
                else -> actionState.update { it.copy(codCashError = result) }
            }
        }
    }

    fun clearVerificationFeedback() {
        actionState.update { it.copy(verificationFeedback = null, codCashError = null) }
    }

    fun clearDispatchNotice() {
        supabaseDispatchRepository?.clearDispatchNotice()
    }

    fun updateDispatchSubscription(
        riderId: String?,
        accountStatus: RiderAccountStatus?,
        demoMode: Boolean,
        isAppInForeground: Boolean,
        isNetworkOnline: Boolean
    ) {
        supabaseDispatchRepository?.updateSubscriptionConditions(
            DispatchSubscriptionConditions(
                riderId = riderId,
                availability = uiState.value.availability,
                accountStatus = accountStatus,
                demoMode = demoMode,
                isAppInForeground = isAppInForeground,
                isNetworkOnline = isNetworkOnline
            )
        )
    }

    fun reconcileActiveDelivery(
        accountStatus: RiderAccountStatus?,
        demoMode: Boolean
    ) {
        val repo = supabaseDispatchRepository ?: return
        if (demoMode || accountStatus != RiderAccountStatus.ACTIVE) return
        viewModelScope.launch {
            try {
                repo.reconcileActiveDelivery()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Reconciliation is retried on next foreground resume.
            }
        }
    }

    fun stopDispatchRealtime() {
        supabaseDispatchRepository?.stopRealtime()
    }

    private fun hasActiveSupabaseNotice(): Boolean =
        !uiState.value.demoModeEnabled && supabaseDispatchRepository?.dispatchNotice?.value != null

    private fun handleVerificationResult(
        orderNumber: String,
        result: DeliveryVerificationActionResult
    ) {
        when (result) {
            is DeliveryVerificationActionResult.Verified -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.VerifiedSuccess(
                            orderNumber = orderNumber,
                            serverConfirmationId = result.record.serverConfirmationId
                        )
                    )
                }
            }
            is DeliveryVerificationActionResult.PendingConfirmation -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.PendingServerConfirmation(
                            isOffline = result.isOffline,
                            record = result.record
                        )
                    )
                }
            }
            is DeliveryVerificationActionResult.PendingAttemptConflict -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.PendingAttemptConflict(
                            pendingRecord = result.pendingRecord
                        )
                    )
                }
            }
            is DeliveryVerificationActionResult.Rejected -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.VerificationRejected(
                            reason = result.reason,
                            remainingOtpAttempts = result.remainingOtpAttempts
                        )
                    )
                }
            }
            is DeliveryVerificationActionResult.DuplicateIgnored -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.DuplicateScanIgnored
                    )
                }
            }
            is DeliveryVerificationActionResult.ExceptionalRecorded -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.ExceptionalDeliveryEscalated(
                            outboxRecord = result.outboxRecord,
                            preservedVerification = result.preservedVerification
                        )
                    )
                }
            }
            is DeliveryVerificationActionResult.ServerOutcomeConflict -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.ServerOutcomeConflict(
                            verificationRecord = result.verificationRecord,
                            outboxRecord = result.outboxRecord
                        )
                    )
                }
            }
            DeliveryVerificationActionResult.InvalidInputFormat -> {
                actionState.update {
                    it.copy(
                        actionError = null,
                        verificationFeedback = VerificationUiFeedback.InvalidOtpInputFormat
                    )
                }
            }
            DeliveryVerificationActionResult.NoActiveDelivery ->
                setActionError(RiderActionError.NO_ACTIVE_DELIVERY)
            DeliveryVerificationActionResult.InvalidDeliveryStage ->
                setActionError(RiderActionError.INVALID_STAGE_TRANSITION)
        }
    }

    fun refreshEarnings(referenceTimeMillis: Long = clock()) {
        runAction {
            val refreshed = earningsRepository.getEarningsSummary(referenceTimeMillis)
            manualEarningsOverride.value = refreshed
            clearActionError()
        }
    }

    fun refreshLocation(): RiderLocationState {
        locationProvider.checkPermissionStatus()
        return locationProvider.refreshLocation()
    }

    fun refreshConnectivity(): Boolean = connectivityObserver.refresh()

    fun clearActionError() {
        actionState.update { it.copy(actionError = null) }
    }

    private fun setActionError(error: RiderActionError) {
        actionState.update { it.copy(actionError = error) }
    }

    private fun tryAcquireActionSlot(verifying: Boolean = false): Boolean {
        while (true) {
            val current = actionState.value
            if (current.isActionInProgress || current.isVerifyingDelivery) return false
            val next = current.copy(
                isActionInProgress = true,
                isVerifyingDelivery = verifying
            )
            if (actionState.compareAndSet(current, next)) return true
        }
    }

    private fun runAction(block: suspend () -> Unit) {
        if (!tryAcquireActionSlot(verifying = false)) return
        val job = viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                actionState.update {
                    it.copy(actionError = RiderActionError.GENERAL_ACTION_FAILURE)
                }
            } finally {
                actionState.update { it.copy(isActionInProgress = false) }
            }
        }
        job.invokeOnCompletion {
            actionState.update { it.copy(isActionInProgress = false) }
        }
    }

    private fun runVerificationAction(block: suspend () -> Unit) {
        if (!tryAcquireActionSlot(verifying = true)) return
        val job = viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                actionState.update {
                    it.copy(actionError = RiderActionError.GENERAL_ACTION_FAILURE)
                }
            } finally {
                actionState.update {
                    it.copy(isActionInProgress = false, isVerifyingDelivery = false)
                }
            }
        }
        job.invokeOnCompletion {
            actionState.update {
                it.copy(isActionInProgress = false, isVerifyingDelivery = false)
            }
        }
    }

    override fun onCleared() {
        supabaseDispatchRepository?.stopRealtime()
        dispatchScopeToCancel?.cancel()
        connectivityObserver.release()
        super.onCleared()
    }

    private data class PlatformAndEarningsSnapshot(
        val earningsSummary: EarningsSummary,
        val isOnline: Boolean,
        val permissionStatus: LocationPermissionStatus,
        val locationState: RiderLocationState,
        val isActionInProgress: Boolean,
        val isVerifyingDelivery: Boolean,
        val verificationFeedback: VerificationUiFeedback?,
        val actionError: RiderActionError?,
        val codCashError: ReportCodCashResult? = null
    )

    companion object {
        fun factory(
            context: Context,
            clock: () -> Long = { System.currentTimeMillis() }
        ): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(RiderViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    val connectivity = RiderServiceProvider.getConnectivityObserver(appContext)
                    val outboxSyncScheduler = RiderServiceProvider.createOutboxSyncScheduler(appContext)
                    val preferencesManager = PreferencesManager(appContext)
                    val dispatchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                    val supabaseDispatchRepo = RiderServiceProvider.createSupabaseDispatchRepository(
                        context = appContext,
                        isOnlineProvider = { connectivity.refresh() },
                        scope = dispatchScope,
                        clock = clock
                    )
                    return RiderViewModel(
                        dispatchRepository = RiderServiceProvider.createDispatchRepository(
                            context = appContext,
                            clock = clock,
                            enableDemoModeSwitch = false,
                            productionRepositoryOverride = supabaseDispatchRepo,
                            allowDemoMode = false
                        ),
                        earningsRepository = RiderServiceProvider.createEarningsRepository(
                            context = appContext,
                            clock = clock
                        ),
                        connectivityObserver = connectivity,
                        locationProvider = AndroidRiderLocationProvider(appContext),
                        clock = clock,
                        verificationRepository = RiderServiceProvider.createVerificationRepository(
                            context = appContext,
                            isOnlineProvider = { connectivity.refresh() },
                            clock = clock,
                            onOutboxPendingSync = outboxSyncScheduler::schedulePendingSync,
                            enableDemoModeSwitch = false,
                            allowDemoMode = false
                        ),
                        outboxSyncScheduler = outboxSyncScheduler,
                        demoModeEnabledFlow = preferencesManager.demoModeEnabledFlow,
                        supabaseDispatchRepository = supabaseDispatchRepo,
                        dispatchScopeToCancel = dispatchScope,
                        allowDemoMode = false
                    ) as T
                }
            }
        }
    }
}
