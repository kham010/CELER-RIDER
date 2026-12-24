package com.example.onboarding

import com.example.domain.onboarding.RiderDocumentType
import com.example.domain.onboarding.RiderOnboardingRepository
import com.example.domain.onboarding.RiderOnboardingResult
import com.example.domain.onboarding.VehicleType

class FakeRiderOnboardingRepository(
    initialUploadedDocs: Set<RiderDocumentType> = emptySet(),
    var updateProfileResult: RiderOnboardingResult<Unit> = RiderOnboardingResult.Success(Unit),
    var listDocumentsResult: RiderOnboardingResult<Set<RiderDocumentType>>? = null,
    var uploadDocumentResult: RiderOnboardingResult<Unit> = RiderOnboardingResult.Success(Unit),
    var submitResult: RiderOnboardingResult<Unit> = RiderOnboardingResult.Success(Unit)
) : RiderOnboardingRepository {

    val uploadedDocs: MutableSet<RiderDocumentType> = initialUploadedDocs.toMutableSet()
    val uploadedPayloads: MutableList<Pair<RiderDocumentType, String>> = mutableListOf()
    var updateProfileCalls: Int = 0
    var listDocsCalls: Int = 0
    var uploadCalls: Int = 0
    var submitCalls: Int = 0

    override suspend fun updateProfile(
        fullName: String,
        phone: String,
        city: String,
        vehicleType: VehicleType
    ): RiderOnboardingResult<Unit> {
        updateProfileCalls++
        return updateProfileResult
    }

    override suspend fun listUploadedDocuments(): RiderOnboardingResult<Set<RiderDocumentType>> {
        listDocsCalls++
        return listDocumentsResult ?: RiderOnboardingResult.Success(uploadedDocs.toSet())
    }

    override suspend fun uploadDocument(
        type: RiderDocumentType,
        bytes: ByteArray,
        mimeType: String
    ): RiderOnboardingResult<Unit> {
        uploadCalls++
        val result = uploadDocumentResult
        if (result is RiderOnboardingResult.Success) {
            uploadedDocs.add(type)
            uploadedPayloads.add(type to mimeType)
        }
        return result
    }

    override suspend fun submitForReview(): RiderOnboardingResult<Unit> {
        submitCalls++
        return submitResult
    }
}
