package com.example.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.onboarding.RiderOnboardingServiceProvider
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderProfile
import com.example.domain.onboarding.MoroccanCities
import com.example.domain.onboarding.OnboardingError
import com.example.domain.onboarding.RiderDocumentType
import com.example.domain.onboarding.RiderOnboardingRepository
import com.example.domain.onboarding.RiderOnboardingResult
import com.example.domain.onboarding.VehicleType
import com.example.util.DocumentImageProcessor
import com.example.util.PhoneValidator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DocumentUploadState {
    data object NotUploaded : DocumentUploadState
    data object Uploading : DocumentUploadState
    data object Uploaded : DocumentUploadState
    data class Failed(val error: OnboardingError) : DocumentUploadState
}

enum class DocumentPickSource {
    CAMERA,
    GALLERY
}

data class PendingDocumentAction(
    val documentType: RiderDocumentType,
    val source: DocumentPickSource
)

data class ProfileSetupUiState(
    val fullName: String = "",
    val phone: String = "",
    val selectedCityKey: String = "",
    val customCity: String = "",
    val vehicleType: VehicleType = VehicleType.MOTORCYCLE,
    val isRejected: Boolean = false,
    val rejectionReason: String? = null,
    val uploadedDocuments: Set<RiderDocumentType> = emptySet(),
    val documentStatuses: Map<RiderDocumentType, DocumentUploadState> = emptyMap(),
    val privacyConsentAccepted: Boolean = false,
    val showPrivacyConsentDialog: Boolean = false,
    val pendingDocumentAction: PendingDocumentAction? = null,
    val approvedDocumentAction: PendingDocumentAction? = null,
    val isLoadingDocs: Boolean = false,
    val isSubmitting: Boolean = false,
    val submitError: OnboardingError? = null,
    val missingDocumentsFromServer: List<RiderDocumentType> = emptyList(),
    val profileValidationTriggered: Boolean = false
) {
    val effectiveCity: String
        get() = if (selectedCityKey == MoroccanCities.OTHER_KEY) customCity.trim() else selectedCityKey.trim()

    val requiredDocuments: List<RiderDocumentType>
        get() = RiderDocumentType.requiredFor(vehicleType)

    val isFullNameValid: Boolean
        get() = fullName.trim().length in 2..100

    val isPhoneValid: Boolean
        get() = PhoneValidator.isValidPhoneNumber(phone)

    val isCityValid: Boolean
        get() = effectiveCity.length >= 2

    val isProfileValid: Boolean
        get() = isFullNameValid && isPhoneValid && isCityValid

    val uploadedRequiredCount: Int
        get() = requiredDocuments.count { it in uploadedDocuments }

    val allRequiredDocumentsUploaded: Boolean
        get() = requiredDocuments.all { it in uploadedDocuments }

    val isAnyDocumentUploading: Boolean
        get() = documentStatuses.values.any { it is DocumentUploadState.Uploading }

    val isSubmitEnabled: Boolean
        get() = isProfileValid &&
            allRequiredDocumentsUploaded &&
            !isSubmitting &&
            !isAnyDocumentUploading

    fun statusFor(type: RiderDocumentType): DocumentUploadState =
        documentStatuses[type] ?: if (type in uploadedDocuments) {
            DocumentUploadState.Uploaded
        } else {
            DocumentUploadState.NotUploaded
        }
}

sealed interface OnboardingNavEvent {
    data object SubmittedForReview : OnboardingNavEvent
    data object EmailNotConfirmed : OnboardingNavEvent
}

/**
 * Coordinates rider profile completion, privacy-consent gating, image preparation,
 * document replacement uploads, and submission for admin review.
 */
class ProfileSetupViewModel(
    initialProfile: RiderProfile,
    private val repository: RiderOnboardingRepository = RiderOnboardingServiceProvider.getRepository(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val imageProcessor: (ByteArray) -> DocumentImageProcessor.ImageProcessResult = {
        DocumentImageProcessor.processImageBytes(it)
    },
    private val autoLoadDocuments: Boolean = true
) : ViewModel() {

    private val initialCityPair = MoroccanCities.matchInitialCity(initialProfile.city)

    private val _uiState = MutableStateFlow(
        ProfileSetupUiState(
            fullName = initialProfile.fullName.orEmpty(),
            phone = initialProfile.phone.orEmpty(),
            selectedCityKey = initialCityPair.first,
            customCity = initialCityPair.second,
            vehicleType = VehicleType.fromRemote(initialProfile.vehicleType) ?: VehicleType.MOTORCYCLE,
            isRejected = initialProfile.accountStatus == RiderAccountStatus.REJECTED,
            rejectionReason = initialProfile.rejectionReason
        )
    )
    val uiState: StateFlow<ProfileSetupUiState> = _uiState.asStateFlow()

    private val _navEvent = MutableStateFlow<OnboardingNavEvent?>(null)
    val navEvent: StateFlow<OnboardingNavEvent?> = _navEvent.asStateFlow()

    // In-memory only cache of the last failed processed document bytes for one-tap retry.
    private val failedPayloadsInMemory = mutableMapOf<RiderDocumentType, Pair<ByteArray, String>>()

    init {
        if (autoLoadDocuments) {
            loadUploadedDocuments()
        }
    }

    fun consumeNavEvent() {
        _navEvent.value = null
    }

    fun onFullNameChange(value: String) {
        _uiState.update { it.copy(fullName = value, submitError = null) }
    }

    fun onPhoneChange(value: String) {
        _uiState.update { it.copy(phone = value, submitError = null) }
    }

    fun onCitySelected(cityKey: String) {
        _uiState.update {
            it.copy(
                selectedCityKey = cityKey,
                customCity = if (cityKey == MoroccanCities.OTHER_KEY) it.customCity else "",
                submitError = null
            )
        }
    }

    fun onCustomCityChange(value: String) {
        _uiState.update { it.copy(customCity = value, submitError = null) }
    }

    /**
     * Never deletes previously uploaded documents; simply updates the required set shown.
     */
    fun onVehicleTypeSelected(vehicleType: VehicleType) {
        _uiState.update {
            it.copy(
                vehicleType = vehicleType,
                submitError = null,
                missingDocumentsFromServer = emptyList()
            )
        }
    }

    fun setPrivacyConsentAccepted(accepted: Boolean) {
        _uiState.update { it.copy(privacyConsentAccepted = accepted) }
    }

    fun requestDocumentPick(docType: RiderDocumentType, source: DocumentPickSource) {
        val action = PendingDocumentAction(docType, source)
        if (_uiState.value.privacyConsentAccepted) {
            _uiState.update { it.copy(approvedDocumentAction = action) }
        } else {
            _uiState.update {
                it.copy(
                    showPrivacyConsentDialog = true,
                    pendingDocumentAction = action
                )
            }
        }
    }

    fun consumeApprovedDocumentAction() {
        _uiState.update { it.copy(approvedDocumentAction = null) }
    }

    fun confirmPrivacyConsentDialog() {
        _uiState.update {
            it.copy(
                privacyConsentAccepted = true,
                showPrivacyConsentDialog = false,
                approvedDocumentAction = it.pendingDocumentAction,
                pendingDocumentAction = null
            )
        }
    }

    fun dismissPrivacyConsentDialog() {
        _uiState.update {
            it.copy(
                showPrivacyConsentDialog = false,
                pendingDocumentAction = null
            )
        }
    }

    fun reportDocumentFailure(docType: RiderDocumentType, error: OnboardingError) {
        _uiState.update {
            it.copy(
                documentStatuses = it.documentStatuses + (docType to DocumentUploadState.Failed(error))
            )
        }
    }

    fun loadUploadedDocuments() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDocs = true) }
            when (val result = repository.listUploadedDocuments()) {
                is RiderOnboardingResult.Success -> {
                    val docs = result.data
                    _uiState.update { current ->
                        val nextStatuses = current.documentStatuses.toMutableMap()
                        docs.forEach { doc ->
                            if (nextStatuses[doc] !is DocumentUploadState.Uploading) {
                                nextStatuses[doc] = DocumentUploadState.Uploaded
                            }
                        }
                        current.copy(
                            isLoadingDocs = false,
                            uploadedDocuments = current.uploadedDocuments + docs,
                            documentStatuses = nextStatuses
                        )
                    }
                }
                is RiderOnboardingResult.Error,
                is RiderOnboardingResult.MissingDocuments -> {
                    _uiState.update { it.copy(isLoadingDocs = false) }
                }
            }
        }
    }

    /**
     * Processes raw image bytes (EXIF rotation, 1600px cap, JPEG quality 80 stripping EXIF/GPS,
     * 5 MB check) and uploads via [RiderOnboardingRepository.uploadDocument].
     * Always runs [onCleanup] in `finally` to delete temporary files immediately.
     */
    fun processAndUploadDocument(
        docType: RiderDocumentType,
        rawBytes: ByteArray,
        onCleanup: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    documentStatuses = it.documentStatuses + (docType to DocumentUploadState.Uploading),
                    submitError = null,
                    missingDocumentsFromServer = it.missingDocumentsFromServer - docType
                )
            }
            try {
                val processed = withContext(ioDispatcher) { imageProcessor(rawBytes) }
                when (processed) {
                    is DocumentImageProcessor.ImageProcessResult.FileTooLarge -> {
                        failedPayloadsInMemory.remove(docType)
                        reportDocumentFailure(docType, OnboardingError.FILE_TOO_LARGE)
                    }
                    is DocumentImageProcessor.ImageProcessResult.InvalidImage -> {
                        failedPayloadsInMemory.remove(docType)
                        reportDocumentFailure(docType, OnboardingError.IMAGE_PROCESSING_FAILED)
                    }
                    is DocumentImageProcessor.ImageProcessResult.Success -> {
                        performUpload(docType, processed.bytes, processed.mimeType)
                    }
                }
            } finally {
                onCleanup()
            }
        }
    }

    fun retryDocumentUpload(docType: RiderDocumentType) {
        val cached = failedPayloadsInMemory[docType] ?: return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    documentStatuses = it.documentStatuses + (docType to DocumentUploadState.Uploading),
                    submitError = null
                )
            }
            performUpload(docType, cached.first, cached.second)
        }
    }

    fun canRetryInPlace(docType: RiderDocumentType): Boolean =
        failedPayloadsInMemory.containsKey(docType)

    private suspend fun performUpload(
        docType: RiderDocumentType,
        bytes: ByteArray,
        mimeType: String
    ) {
        when (val uploadResult = repository.uploadDocument(docType, bytes, mimeType)) {
            is RiderOnboardingResult.Success -> {
                failedPayloadsInMemory.remove(docType)
                _uiState.update {
                    it.copy(
                        uploadedDocuments = it.uploadedDocuments + docType,
                        documentStatuses = it.documentStatuses + (docType to DocumentUploadState.Uploaded),
                        missingDocumentsFromServer = it.missingDocumentsFromServer - docType
                    )
                }
            }
            is RiderOnboardingResult.Error -> {
                failedPayloadsInMemory[docType] = bytes to mimeType
                _uiState.update {
                    it.copy(
                        documentStatuses = it.documentStatuses + (
                            docType to DocumentUploadState.Failed(uploadResult.error)
                            )
                    )
                }
            }
            is RiderOnboardingResult.MissingDocuments -> {
                failedPayloadsInMemory[docType] = bytes to mimeType
                reportDocumentFailure(docType, OnboardingError.UNKNOWN)
            }
        }
    }

    fun submitForReview() {
        val current = _uiState.value
        if (!current.isProfileValid || !current.allRequiredDocumentsUploaded || current.isSubmitting) {
            _uiState.update { it.copy(profileValidationTriggered = true) }
            return
        }
        val normalizedPhone = PhoneValidator.normalizePhoneNumber(current.phone) ?: run {
            _uiState.update { it.copy(profileValidationTriggered = true, submitError = OnboardingError.INVALID_PHONE) }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    submitError = null,
                    missingDocumentsFromServer = emptyList()
                )
            }

            val updateResult = repository.updateProfile(
                fullName = current.fullName.trim(),
                phone = normalizedPhone,
                city = current.effectiveCity,
                vehicleType = current.vehicleType
            )
            if (updateResult is RiderOnboardingResult.Error) {
                _uiState.update {
                    it.copy(isSubmitting = false, submitError = updateResult.error)
                }
                return@launch
            }

            when (val submitResult = repository.submitForReview()) {
                is RiderOnboardingResult.Success -> {
                    failedPayloadsInMemory.clear()
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            submitError = null,
                            missingDocumentsFromServer = emptyList()
                        )
                    }
                    _navEvent.value = OnboardingNavEvent.SubmittedForReview
                }
                is RiderOnboardingResult.MissingDocuments -> {
                    _uiState.update {
                        it.copy(
                            isSubmitting = false,
                            submitError = OnboardingError.MISSING_DOCUMENTS,
                            missingDocumentsFromServer = submitResult.documents
                        )
                    }
                }
                is RiderOnboardingResult.Error -> {
                    _uiState.update {
                        it.copy(isSubmitting = false, submitError = submitResult.error)
                    }
                    if (submitResult.error == OnboardingError.EMAIL_NOT_CONFIRMED) {
                        _navEvent.value = OnboardingNavEvent.EmailNotConfirmed
                    }
                }
            }
        }
    }

    override fun onCleared() {
        failedPayloadsInMemory.clear()
        super.onCleared()
    }

    companion object {
        fun factory(
            initialProfile: RiderProfile,
            repository: RiderOnboardingRepository = RiderOnboardingServiceProvider.getRepository()
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ProfileSetupViewModel(
                    initialProfile = initialProfile,
                    repository = repository
                ) as T
            }
        }
    }
}
