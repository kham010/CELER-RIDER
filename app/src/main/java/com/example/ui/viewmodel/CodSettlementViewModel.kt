package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.auth.RiderAuthServiceProvider
import com.example.data.cod.SupabaseCodSettlementGateway
import com.example.domain.cod.CodLedgerEntry
import com.example.domain.cod.CodResult
import com.example.domain.cod.CodSettlementGateway
import com.example.domain.cod.CodSummary
import com.example.domain.cod.formatEpochMillisToIsoUtc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class CodErrorKind {
    NETWORK,
    UNAUTHORIZED,
    UNKNOWN
}

data class CodSettlementUiState(
    val isVisible: Boolean = false,
    val summary: CodSummary? = null,
    val lastUpdatedAtMillis: Long? = null,
    val isSummaryLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val summaryError: CodErrorKind? = null,
    val isOfflineShowingCached: Boolean = false,
    val isBlockedBannerDismissed: Boolean = false,
    val isHistoryOpen: Boolean = false,
    val ledgerItems: List<CodLedgerEntry> = emptyList(),
    val isLedgerLoading: Boolean = false,
    val isLedgerLoadingMore: Boolean = false,
    val ledgerError: CodErrorKind? = null,
    val hasMoreLedger: Boolean = false,
    val nextBeforeIsoUtc: String? = null
) {
    val showHomeBlockedBanner: Boolean
        get() = isVisible && summary?.isDispatchBlocked == true && !isBlockedBannerDismissed
}

/**
 * In-memory read-only state holder for the rider's server-side COD balance and paged ledger.
 *
 * Security & privacy:
 * - Never persists summaries or ledger entries in Room or DataStore.
 * - Never fetches or displays anything in demo mode or when not signed in as an ACTIVE rider.
 * - Never logs amounts, ids, references, or tokens.
 */
class CodSettlementViewModel(
    private val gateway: CodSettlementGateway,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val ledgerPageSize: Int = CodSettlementGateway.DEFAULT_LEDGER_LIMIT
) : ViewModel() {

    private val _uiState = MutableStateFlow(CodSettlementUiState())
    val uiState: StateFlow<CodSettlementUiState> = _uiState.asStateFlow()

    private var isActiveRider: Boolean = false
    private var isDemoMode: Boolean = false
    private var isNetworkOnline: Boolean = true
    private var lastWasBlocked: Boolean = false

    fun updateSession(
        activeRider: Boolean,
        demoMode: Boolean,
        networkOnline: Boolean
    ) {
        val visible = activeRider && !demoMode
        val transitionedVisible = visible && !_uiState.value.isVisible
        val becameOnline = !isNetworkOnline && networkOnline

        isActiveRider = activeRider
        isDemoMode = demoMode
        isNetworkOnline = networkOnline

        if (!visible) {
            lastWasBlocked = false
            _uiState.value = CodSettlementUiState(isVisible = false)
            return
        }

        _uiState.update { current ->
            current.copy(
                isVisible = true,
                isOfflineShowingCached = !networkOnline && current.summary != null
            )
        }

        if (transitionedVisible || (becameOnline && _uiState.value.isOfflineShowingCached)) {
            refreshSummary(isPullToRefresh = false)
        }
    }

    fun refreshSummary(isPullToRefresh: Boolean = false) {
        if (!isActiveRider || isDemoMode) return
        val current = _uiState.value
        if (current.isSummaryLoading || current.isRefreshing) return

        if (!isNetworkOnline) {
            _uiState.update {
                it.copy(
                    isSummaryLoading = false,
                    isRefreshing = false,
                    isOfflineShowingCached = it.summary != null,
                    summaryError = if (it.summary == null) CodErrorKind.NETWORK else null
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isSummaryLoading = it.summary == null && !isPullToRefresh,
                isRefreshing = isPullToRefresh,
                summaryError = if (it.summary == null) null else it.summaryError
            )
        }

        viewModelScope.launch {
            try {
                when (val result = gateway.getSummary()) {
                    is CodResult.Success -> {
                        val summary = result.data
                        val shouldResetDismiss = summary.isDispatchBlocked && !lastWasBlocked
                        lastWasBlocked = summary.isDispatchBlocked
                        _uiState.update { state ->
                            state.copy(
                                summary = summary,
                                lastUpdatedAtMillis = clock(),
                                isSummaryLoading = false,
                                isRefreshing = false,
                                summaryError = null,
                                isOfflineShowingCached = false,
                                isBlockedBannerDismissed = when {
                                    !summary.isDispatchBlocked -> false
                                    shouldResetDismiss -> false
                                    else -> state.isBlockedBannerDismissed
                                }
                            )
                        }
                    }
                    CodResult.Network -> {
                        _uiState.update { state ->
                            state.copy(
                                isSummaryLoading = false,
                                isRefreshing = false,
                                isOfflineShowingCached = state.summary != null,
                                summaryError = if (state.summary == null) CodErrorKind.NETWORK else null
                            )
                        }
                    }
                    CodResult.Unauthorized -> {
                        _uiState.update { state ->
                            state.copy(
                                isSummaryLoading = false,
                                isRefreshing = false,
                                summaryError = CodErrorKind.UNAUTHORIZED
                            )
                        }
                    }
                    CodResult.Unknown -> {
                        _uiState.update { state ->
                            state.copy(
                                isSummaryLoading = false,
                                isRefreshing = false,
                                summaryError = if (state.summary == null) CodErrorKind.UNKNOWN else null
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update { state ->
                    state.copy(
                        isSummaryLoading = false,
                        isRefreshing = false,
                        summaryError = if (state.summary == null) CodErrorKind.UNKNOWN else null
                    )
                }
            }
        }
    }

    fun dismissBlockedBanner() {
        _uiState.update { it.copy(isBlockedBannerDismissed = true) }
    }

    fun openHistory() {
        if (!isActiveRider || isDemoMode) return
        _uiState.update { it.copy(isHistoryOpen = true) }
        if (_uiState.value.ledgerItems.isEmpty() || _uiState.value.ledgerError != null) {
            refreshLedger()
        }
    }

    fun closeHistory() {
        _uiState.update { it.copy(isHistoryOpen = false) }
    }

    fun refreshLedger() {
        if (!isActiveRider || isDemoMode) return
        if (_uiState.value.isLedgerLoading) return
        if (!isNetworkOnline) {
            _uiState.update {
                it.copy(
                    isLedgerLoading = false,
                    isLedgerLoadingMore = false,
                    ledgerError = CodErrorKind.NETWORK
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isLedgerLoading = true,
                isLedgerLoadingMore = false,
                ledgerError = null
            )
        }

        viewModelScope.launch {
            try {
                when (val result = gateway.getLedger(limit = ledgerPageSize, beforeIsoUtc = null)) {
                    is CodResult.Success -> {
                        val page = result.data
                        val lastCursor = page.lastOrNull()?.let { formatEpochMillisToIsoUtc(it.createdAtMillis) }
                        _uiState.update {
                            it.copy(
                                ledgerItems = page,
                                isLedgerLoading = false,
                                ledgerError = null,
                                hasMoreLedger = page.size >= ledgerPageSize,
                                nextBeforeIsoUtc = lastCursor
                            )
                        }
                    }
                    CodResult.Network -> _uiState.update {
                        it.copy(isLedgerLoading = false, ledgerError = CodErrorKind.NETWORK)
                    }
                    CodResult.Unauthorized -> _uiState.update {
                        it.copy(isLedgerLoading = false, ledgerError = CodErrorKind.UNAUTHORIZED)
                    }
                    CodResult.Unknown -> _uiState.update {
                        it.copy(isLedgerLoading = false, ledgerError = CodErrorKind.UNKNOWN)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(isLedgerLoading = false, ledgerError = CodErrorKind.UNKNOWN)
                }
            }
        }
    }

    fun loadMoreLedger() {
        if (!isActiveRider || isDemoMode) return
        val current = _uiState.value
        val cursor = current.nextBeforeIsoUtc ?: return
        if (!current.hasMoreLedger || current.isLedgerLoading || current.isLedgerLoadingMore) return
        if (!isNetworkOnline) {
            _uiState.update { it.copy(ledgerError = CodErrorKind.NETWORK) }
            return
        }

        _uiState.update { it.copy(isLedgerLoadingMore = true, ledgerError = null) }

        viewModelScope.launch {
            try {
                when (val result = gateway.getLedger(limit = ledgerPageSize, beforeIsoUtc = cursor)) {
                    is CodResult.Success -> {
                        val page = result.data
                        val existingIds = _uiState.value.ledgerItems.asSequence().map { it.id }.toHashSet()
                        val uniqueNew = page.filter { it.id !in existingIds }
                        val combined = _uiState.value.ledgerItems + uniqueNew
                        val nextCursor = page.lastOrNull()?.let { formatEpochMillisToIsoUtc(it.createdAtMillis) }
                            ?: cursor
                        _uiState.update {
                            it.copy(
                                ledgerItems = combined,
                                isLedgerLoadingMore = false,
                                ledgerError = null,
                                hasMoreLedger = page.size >= ledgerPageSize && uniqueNew.isNotEmpty(),
                                nextBeforeIsoUtc = nextCursor
                            )
                        }
                    }
                    CodResult.Network -> _uiState.update {
                        it.copy(isLedgerLoadingMore = false, ledgerError = CodErrorKind.NETWORK)
                    }
                    CodResult.Unauthorized -> _uiState.update {
                        it.copy(isLedgerLoadingMore = false, ledgerError = CodErrorKind.UNAUTHORIZED)
                    }
                    CodResult.Unknown -> _uiState.update {
                        it.copy(isLedgerLoadingMore = false, ledgerError = CodErrorKind.UNKNOWN)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(isLedgerLoadingMore = false, ledgerError = CodErrorKind.UNKNOWN)
                }
            }
        }
    }

    companion object {
        fun factory(clock: () -> Long = { System.currentTimeMillis() }): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(CodSettlementViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    val gateway = SupabaseCodSettlementGateway(
                        clientProvider = { RiderAuthServiceProvider.getSharedSupabaseClientOrNull() }
                    )
                    return CodSettlementViewModel(
                        gateway = gateway,
                        clock = clock
                    ) as T
                }
            }
    }
}
