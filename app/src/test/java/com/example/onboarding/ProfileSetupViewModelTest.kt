package com.example.onboarding

import com.example.data.onboarding.SupabaseRiderOnboardingRepository
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderProfile
import com.example.domain.onboarding.OnboardingError
import com.example.domain.onboarding.RiderDocumentType
import com.example.domain.onboarding.RiderOnboardingResult
import com.example.domain.onboarding.VehicleType
import com.example.ui.onboarding.DocumentUploadState
import com.example.ui.onboarding.OnboardingNavEvent
import com.example.ui.onboarding.ProfileSetupViewModel
import com.example.util.DocumentImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileSetupViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleProfile(
        status: RiderAccountStatus = RiderAccountStatus.PROFILE_INCOMPLETE,
        fullName: String? = "Amine Benali",
        phone: String? = "+212612345678",
        city: String? = "Rabat",
        vehicleType: String? = "MOTORCYCLE",
        rejectionReason: String? = null
    ) = RiderProfile(
        id = "rider-1",
        fullName = fullName,
        phone = phone,
        city = city,
        vehicleType = vehicleType,
        accountStatus = status,
        rejectionReason = rejectionReason
    )

    private fun fakeSuccessProcessor(bytes: ByteArray): DocumentImageProcessor.ImageProcessResult =
        DocumentImageProcessor.ImageProcessResult.Success(
            bytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x01),
            mimeType = "image/jpeg",
            width = 800,
            height = 600
        )

    @Test
    fun `required documents depend on vehicle type and changing vehicle keeps uploaded docs`() = runTest(testDispatcher) {
        val repo = FakeRiderOnboardingRepository(
            initialUploadedDocs = setOf(
                RiderDocumentType.NATIONAL_ID_FRONT,
                RiderDocumentType.DRIVING_LICENSE
            )
        )
        val vm = ProfileSetupViewModel(
            initialProfile = sampleProfile(vehicleType = "MOTORCYCLE"),
            repository = repo,
            ioDispatcher = testDispatcher,
            imageProcessor = ::fakeSuccessProcessor
        )
        runCurrent()

        assertEquals(5, vm.uiState.value.requiredDocuments.size)
        vm.onVehicleTypeSelected(VehicleType.BICYCLE)
        assertEquals(3, vm.uiState.value.requiredDocuments.size)
        assertTrue(RiderDocumentType.DRIVING_LICENSE in vm.uiState.value.uploadedDocuments)

        // Switching back to CAR still shows 5 required docs with previously uploaded license intact
        vm.onVehicleTypeSelected(VehicleType.CAR)
        assertEquals(5, vm.uiState.value.requiredDocuments.size)
        assertTrue(RiderDocumentType.DRIVING_LICENSE in vm.uiState.value.uploadedDocuments)
    }

    @Test
    fun `submit button stays disabled until profile and all required documents are complete`() = runTest(testDispatcher) {
        val repo = FakeRiderOnboardingRepository(
            initialUploadedDocs = setOf(
                RiderDocumentType.NATIONAL_ID_FRONT,
                RiderDocumentType.NATIONAL_ID_BACK
            )
        )
        val vm = ProfileSetupViewModel(
            initialProfile = sampleProfile(fullName = "", vehicleType = "BICYCLE"),
            repository = repo,
            ioDispatcher = testDispatcher,
            imageProcessor = ::fakeSuccessProcessor
        )
        runCurrent()

        assertFalse(vm.uiState.value.isSubmitEnabled)
        vm.onFullNameChange("Amine Benali")
        assertFalse(vm.uiState.value.isSubmitEnabled) // Missing SELFIE

        vm.processAndUploadDocument(RiderDocumentType.SELFIE, byteArrayOf(1, 2, 3))
        runCurrent()
        assertTrue(vm.uiState.value.isSubmitEnabled)
    }

    @Test
    fun `upload failure marks Failed, runs cleanup, and retry succeeds without re-picking`() = runTest(testDispatcher) {
        val repo = FakeRiderOnboardingRepository(
            uploadDocumentResult = RiderOnboardingResult.Error(OnboardingError.STORAGE_UPLOAD_FAILED)
        )
        var cleanedUp = false
        val vm = ProfileSetupViewModel(
            initialProfile = sampleProfile(vehicleType = "BICYCLE"),
            repository = repo,
            ioDispatcher = testDispatcher,
            imageProcessor = ::fakeSuccessProcessor
        )
        runCurrent()

        vm.processAndUploadDocument(
            docType = RiderDocumentType.SELFIE,
            rawBytes = byteArrayOf(10, 20, 30),
            onCleanup = { cleanedUp = true }
        )
        runCurrent()

        assertTrue(cleanedUp)
        assertEquals(
            DocumentUploadState.Failed(OnboardingError.STORAGE_UPLOAD_FAILED),
            vm.uiState.value.statusFor(RiderDocumentType.SELFIE)
        )
        assertTrue(vm.canRetryInPlace(RiderDocumentType.SELFIE))

        // Retry after transient failure succeeds
        repo.uploadDocumentResult = RiderOnboardingResult.Success(Unit)
        vm.retryDocumentUpload(RiderDocumentType.SELFIE)
        runCurrent()

        assertEquals(DocumentUploadState.Uploaded, vm.uiState.value.statusFor(RiderDocumentType.SELFIE))
        assertTrue(RiderDocumentType.SELFIE in vm.uiState.value.uploadedDocuments)
        assertFalse(vm.canRetryInPlace(RiderDocumentType.SELFIE))
        assertEquals(2, repo.uploadCalls)
    }

    @Test
    fun `parseSubmitErrorText maps all server RPC error codes`() {
        val missing = SupabaseRiderOnboardingRepository.parseSubmitErrorText(
            "missing_documents: NATIONAL_ID_FRONT, SELFIE"
        )
        assertEquals(
            RiderOnboardingResult.MissingDocuments(
                listOf(RiderDocumentType.NATIONAL_ID_FRONT, RiderDocumentType.SELFIE)
            ),
            missing
        )
        assertEquals(
            RiderOnboardingResult.Error(OnboardingError.EMAIL_NOT_CONFIRMED),
            SupabaseRiderOnboardingRepository.parseSubmitErrorText("email_not_confirmed")
        )
        assertEquals(
            RiderOnboardingResult.Error(OnboardingError.PROFILE_INCOMPLETE),
            SupabaseRiderOnboardingRepository.parseSubmitErrorText("profile_incomplete")
        )
        assertEquals(
            RiderOnboardingResult.Error(OnboardingError.INVALID_STATUS),
            SupabaseRiderOnboardingRepository.parseSubmitErrorText("invalid_status")
        )
        assertEquals(
            RiderOnboardingResult.Error(OnboardingError.NOT_A_RIDER),
            SupabaseRiderOnboardingRepository.parseSubmitErrorText("not_a_rider")
        )
    }

    @Test
    fun `submitForReview maps missing_documents, email_not_confirmed, profile_incomplete, and success`() = runTest(testDispatcher) {
        val allBicycleDocs = RiderDocumentType.BICYCLE_REQUIRED.toSet()
        val repo = FakeRiderOnboardingRepository(initialUploadedDocs = allBicycleDocs)
        val vm = ProfileSetupViewModel(
            initialProfile = sampleProfile(vehicleType = "BICYCLE"),
            repository = repo,
            ioDispatcher = testDispatcher,
            imageProcessor = ::fakeSuccessProcessor
        )
        runCurrent()

        // missing_documents
        repo.submitResult = RiderOnboardingResult.MissingDocuments(listOf(RiderDocumentType.SELFIE))
        vm.submitForReview()
        runCurrent()
        assertEquals(OnboardingError.MISSING_DOCUMENTS, vm.uiState.value.submitError)
        assertEquals(listOf(RiderDocumentType.SELFIE), vm.uiState.value.missingDocumentsFromServer)

        // profile_incomplete
        repo.submitResult = RiderOnboardingResult.Error(OnboardingError.PROFILE_INCOMPLETE)
        vm.submitForReview()
        runCurrent()
        assertEquals(OnboardingError.PROFILE_INCOMPLETE, vm.uiState.value.submitError)

        // email_not_confirmed triggers navigation event back to email confirmation
        repo.submitResult = RiderOnboardingResult.Error(OnboardingError.EMAIL_NOT_CONFIRMED)
        vm.submitForReview()
        runCurrent()
        assertEquals(OnboardingError.EMAIL_NOT_CONFIRMED, vm.uiState.value.submitError)
        assertEquals(OnboardingNavEvent.EmailNotConfirmed, vm.navEvent.value)
        vm.consumeNavEvent()

        // success triggers SubmittedForReview (refreshing status to PENDING_REVIEW)
        repo.submitResult = RiderOnboardingResult.Success(Unit)
        vm.submitForReview()
        runCurrent()
        assertEquals(OnboardingNavEvent.SubmittedForReview, vm.navEvent.value)
        assertEquals(4, repo.updateProfileCalls)
        assertEquals(4, repo.submitCalls)
    }
}
