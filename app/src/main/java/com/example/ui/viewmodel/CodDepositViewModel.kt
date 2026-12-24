package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.auth.RiderAuthServiceProvider
import com.example.data.cod.SupabaseCodDepositGateway
import com.example.domain.cod.CodDepositClaim
import com.example.domain.cod.CodDepositClaimMethod
import com.example.domain.cod.CodDepositError
import com.example.domain.cod.CodDepositGateway
import com.example.domain.cod.CodDepositInstructions
import com.example.domain.cod.CodDepositResult
import com.example.domain.cod.DepositAmountValidation
import com.example.domain.cod.computeMaxDepositCentimes
import com.example.domain.cod.formatCentimesAsPlainMad
import com.example.domain.cod.validateDepositAmount
import com.example.domain.cod.validateDepositReference
import com.example.util.DocumentImageProcessor
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class DepositLocalError {
    INVALID_AMOUNT,
    EXCEEDS_BALANCE,
    INVALID_REFERENCE,
    MISSING_RECEIPT,
    INVALID_IMAGE,
    FILE_TOO_LARGE,
    CAMERA_UNAVAILABLE,
    OFFLINE
}

data class CodDepositUiState(
    val balanceCentimes: Long = 0L,
    val maxAllowedCentimes: Long = 0L,
    val instructions: CodDepositInstructions? = null,
    val instructionsLoaded: Boolean = false,
    val isInstructionsLoading: Boolean = false,
    val amountInput: String = "",
    val selectedMethod: CodDepositClaimMethod = CodDepositClaimMethod.BANK_TRANSFER,
    val referenceInput: String = "",
    val receiptBytes: ByteArray? = null,
    val receiptMimeType: String = DocumentImageProcessor.OUTPUT_MIME_TYPE,
    val uploadedReceiptPath: String? = null,
    val isProcessingImage: Boolean = false,
    val isSubmitting: Boolean = false,
    val submitSuccess: Boolean = false,
    val localError: DepositLocalError? = null,
    val serverError: CodDepositError? = null,
    val canRetrySubmitSamePath: Boolean = false,
    val claims: List<CodDepositClaim> = emptyList(),
    val isClaimsLoading: Boolean = false,
    val isClaimsRefreshing: Boolean = false,
    val claimsError: CodDepositError? = null,
    val isNetworkOnline: Boolean = true
)

/**
 * ViewModel preserving deposit claim form state across rotation and managing My Deposits history.
 *
 * Security & privacy:
 * - Never logs receipt paths, references, amounts, or bytes.
 * - Never overwrites or deletes objects in `cod-receipts`: generates a new claim UUID per upload
 *   attempt, and retries `submitClaim` with the SAME path only when upload already succeeded and
 *   submit failed with a retryable error.
 */
class CodDepositViewModel(
    private val gateway: CodDepositGateway,
    private val imageProcessor: (ByteArray) -> DocumentImageProcessor.ImageProcessResult =
        { DocumentImageProcessor.processImageBytes(it) },
    private val uuidGenerator: () -> String = { UUID.randomUUID().toString() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(CodDepositUiState())
    val uiState: StateFlow<CodDepositUiState> = _uiState.asStateFlow()

    private var hasUserEditedAmount: Boolean = false
    private var isSessionActive: Boolean = false

    fun updateSession(
        activeProdRider: Boolean,
        balanceCentimes: Long,
        networkOnline: Boolean
    ) {
        isSessionActive = activeProdRider
        if (!activeProdRider) {
            hasUserEditedAmount = false
            _uiState.value = CodDepositUiState(isNetworkOnline = networkOnline)
            return
        }
        val maxAllowed = computeMaxDepositCentimes(balanceCentimes, _uiState.value.claims)
        _uiState.update { state ->
            state.copy(
                balanceCentimes = balanceCentimes,
                maxAllowedCentimes = maxAllowed,
                amountInput = if (!hasUserEditedAmount && state.amountInput.isEmpty() && maxAllowed > 0L) {
                    formatCentimesAsPlainMad(maxAllowed)
                } else {
                    state.amountInput
                },
                isNetworkOnline = networkOnline
            )
        }
    }

    fun prepareDepositScreen(balanceCentimes: Long, networkOnline: Boolean) {
        _uiState.update { state ->
            val maxAllowed = computeMaxDepositCentimes(balanceCentimes, state.claims)
            state.copy(
                balanceCentimes = balanceCentimes,
                maxAllowedCentimes = maxAllowed,
                amountInput = if (!hasUserEditedAmount && maxAllowed > 0L) {
                    formatCentimesAsPlainMad(maxAllowed)
                } else if (!hasUserEditedAmount && maxAllowed == 0L) {
                    ""
                } else {
                    state.amountInput
                },
                submitSuccess = false,
                localError = null,
                serverError = null,
                canRetrySubmitSamePath = false,
                isNetworkOnline = networkOnline
            )
        }
        loadInstructions()
        refreshClaims(isPullToRefresh = false)
    }

    fun resetForNewDeposit() {
        hasUserEditedAmount = false
        _uiState.update { state ->
            val maxAllowed = computeMaxDepositCentimes(state.balanceCentimes, state.claims)
            state.copy(
                maxAllowedCentimes = maxAllowed,
                amountInput = if (maxAllowed > 0L) formatCentimesAsPlainMad(maxAllowed) else "",
                referenceInput = "",
                receiptBytes = null,
                uploadedReceiptPath = null,
                submitSuccess = false,
                localError = null,
                serverError = null,
                canRetrySubmitSamePath = false
            )
        }
    }

    fun updateAmountInput(raw: String) {
        hasUserEditedAmount = true
        _uiState.update {
            it.copy(
                amountInput = raw,
                localError = null,
                serverError = null
            )
        }
    }

    fun selectMethod(method: CodDepositClaimMethod) {
        _uiState.update {
            it.copy(selectedMethod = method, localError = null, serverError = null)
        }
    }

    fun updateReferenceInput(raw: String) {
        _uiState.update {
            it.copy(referenceInput = raw, localError = null, serverError = null)
        }
    }

    fun reportLocalError(error: DepositLocalError) {
        _uiState.update { it.copy(localError = error, serverError = null) }
    }

    fun processReceiptBytes(rawBytes: ByteArray, onFinished: () -> Unit = {}) {
        if (_uiState.value.isProcessingImage || _uiState.value.isSubmitting) {
            onFinished()
            return
        }
        _uiState.update {
            it.copy(
                isProcessingImage = true,
                localError = null,
                serverError = null
            )
        }
        viewModelScope.launch {
            try {
                val result = withContext(ioDispatcher) { imageProcessor(rawBytes) }
                when (result) {
                    is DocumentImageProcessor.ImageProcessResult.Success -> {
                        _uiState.update {
                            it.copy(
                                receiptBytes = result.bytes,
                                receiptMimeType = result.mimeType,
                                // New image => never reuse an old uploaded path.
                                uploadedReceiptPath = null,
                                canRetrySubmitSamePath = false,
                                isProcessingImage = false,
                                localError = null
                            )
                        }
                    }
                    DocumentImageProcessor.ImageProcessResult.FileTooLarge -> {
                        _uiState.update {
                            it.copy(
                                isProcessingImage = false,
                                localError = DepositLocalError.FILE_TOO_LARGE
                            )
                        }
                    }
                    DocumentImageProcessor.ImageProcessResult.InvalidImage -> {
                        _uiState.update {
                            it.copy(
                                isProcessingImage = false,
                                localError = DepositLocalError.INVALID_IMAGE
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isProcessingImage = false,
                        localError = DepositLocalError.INVALID_IMAGE
                    )
                }
            } finally {
                onFinished()
            }
        }
    }

    fun submitDeposit(
        riderId: String?,
        onClaimSubmitted: () -> Unit = {}
    ) {
        val current = _uiState.value
        if (current.isSubmitting || current.isProcessingImage) return
        if (!current.isNetworkOnline) {
            _uiState.update { it.copy(localError = DepositLocalError.OFFLINE, serverError = null) }
            return
        }
        if (riderId.isNullOrBlank()) {
            _uiState.update { it.copy(serverError = CodDepositError.UNAUTHENTICATED) }
            return
        }

        val amountCentimes = when (val validation = validateDepositAmount(current.amountInput, current.maxAllowedCentimes)) {
            is DepositAmountValidation.Valid -> validation.amountCentimes
            DepositAmountValidation.ExceedsBalance -> {
                _uiState.update { it.copy(localError = DepositLocalError.EXCEEDS_BALANCE, serverError = null) }
                return
            }
            DepositAmountValidation.InvalidFormatOrZero -> {
                _uiState.update { it.copy(localError = DepositLocalError.INVALID_AMOUNT, serverError = null) }
                return
            }
        }

        val trimmedReference = validateDepositReference(current.referenceInput)
        if (trimmedReference == null) {
            _uiState.update { it.copy(localError = DepositLocalError.INVALID_REFERENCE, serverError = null) }
            return
        }

        val receiptBytes = current.receiptBytes
        val existingPath = current.uploadedReceiptPath
        if (existingPath == null && receiptBytes == null) {
            _uiState.update { it.copy(localError = DepositLocalError.MISSING_RECEIPT, serverError = null) }
            return
        }

        _uiState.update {
            it.copy(
                isSubmitting = true,
                localError = null,
                serverError = null
            )
        }

        viewModelScope.launch {
            try {
                // Retry submit with SAME path if upload already succeeded earlier.
                val targetPath = if (existingPath != null) {
                    existingPath
                } else {
                    val newPath = "$riderId/${uuidGenerator()}.jpg"
                    when (val uploadResult = gateway.uploadReceipt(receiptBytes!!, newPath, current.receiptMimeType)) {
                        is CodDepositResult.Success -> {
                            _uiState.update { it.copy(uploadedReceiptPath = newPath) }
                            newPath
                        }
                        is CodDepositResult.Failure -> {
                            _uiState.update {
                                it.copy(
                                    isSubmitting = false,
                                    serverError = uploadResult.error,
                                    canRetrySubmitSamePath = false
                                )
                            }
                            return@launch
                        }
                    }
                }

                when (val submitResult = gateway.submitClaim(amountCentimes, current.selectedMethod, trimmedReference, targetPath)) {
                    is CodDepositResult.Success -> {
                        hasUserEditedAmount = false
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                submitSuccess = true,
                                receiptBytes = null,
                                uploadedReceiptPath = null,
                                referenceInput = "",
                                canRetrySubmitSamePath = false,
                                serverError = null,
                                localError = null
                            )
                        }
                        refreshClaims(isPullToRefresh = false)
                        onClaimSubmitted()
                    }
                    is CodDepositResult.Failure -> {
                        val err = submitResult.error
                        _uiState.update {
                            it.copy(
                                isSubmitting = false,
                                serverError = err,
                                uploadedReceiptPath = if (err.requiresNewReceiptUpload) null else targetPath,
                                canRetrySubmitSamePath = err.isRetryableSubmitError
                            )
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isSubmitting = false,
                        serverError = CodDepositError.UNKNOWN,
                        canRetrySubmitSamePath = it.uploadedReceiptPath != null
                    )
                }
            }
        }
    }

    fun loadInstructions() {
        if (!isSessionActive || _uiState.value.isInstructionsLoading) return
        if (!_uiState.value.isNetworkOnline) {
            _uiState.update { it.copy(instructionsLoaded = true, isInstructionsLoading = false) }
            return
        }
        _uiState.update { it.copy(isInstructionsLoading = true) }
        viewModelScope.launch {
            try {
                when (val result = gateway.getInstructions()) {
                    is CodDepositResult.Success -> _uiState.update {
                        it.copy(
                            instructions = result.data,
                            instructionsLoaded = true,
                            isInstructionsLoading = false
                        )
                    }
                    is CodDepositResult.Failure -> _uiState.update {
                        it.copy(instructionsLoaded = true, isInstructionsLoading = false)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(instructionsLoaded = true, isInstructionsLoading = false)
                }
            }
        }
    }

    fun refreshClaims(isPullToRefresh: Boolean = false) {
        if (!isSessionActive) return
        val current = _uiState.value
        if (current.isClaimsLoading || current.isClaimsRefreshing) return
        if (!current.isNetworkOnline) {
            _uiState.update {
                it.copy(
                    isClaimsLoading = false,
                    isClaimsRefreshing = false,
                    claimsError = if (it.claims.isEmpty()) CodDepositError.NETWORK else null
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                isClaimsLoading = it.claims.isEmpty() && !isPullToRefresh,
                isClaimsRefreshing = isPullToRefresh,
                claimsError = null
            )
        }
        viewModelScope.launch {
            try {
                when (val result = gateway.listClaims(CodDepositGateway.DEFAULT_CLAIMS_LIMIT)) {
                    is CodDepositResult.Success -> {
                        val claims = result.data
                        _uiState.update { state ->
                            val maxAllowed = computeMaxDepositCentimes(state.balanceCentimes, claims)
                            state.copy(
                                claims = claims,
                                maxAllowedCentimes = maxAllowed,
                                amountInput = if (!hasUserEditedAmount && maxAllowed > 0L && state.amountInput.isEmpty()) {
                                    formatCentimesAsPlainMad(maxAllowed)
                                } else if (!hasUserEditedAmount && maxAllowed >= 0L && state.balanceCentimes > 0L && !state.isSubmitting) {
                                    if (maxAllowed > 0L) formatCentimesAsPlainMad(maxAllowed) else ""
                                } else {
                                    state.amountInput
                                },
                                isClaimsLoading = false,
                                isClaimsRefreshing = false,
                                claimsError = null
                            )
                        }
                    }
                    is CodDepositResult.Failure -> _uiState.update {
                        it.copy(
                            isClaimsLoading = false,
                            isClaimsRefreshing = false,
                            claimsError = result.error
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isClaimsLoading = false,
                        isClaimsRefreshing = false,
                        claimsError = CodDepositError.UNKNOWN
                    )
                }
            }
        }
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(CodDepositViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                val gateway = SupabaseCodDepositGateway(
                    clientProvider = { RiderAuthServiceProvider.getSharedSupabaseClientOrNull() }
                )
                return CodDepositViewModel(gateway = gateway) as T
            }
        }
    }
}
