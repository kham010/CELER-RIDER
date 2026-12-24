package com.example.auth

import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderAuthRepository
import com.example.domain.auth.RiderAuthResult
import com.example.domain.auth.RiderProfile
import com.example.domain.auth.RiderSessionState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class FakeRiderAuthRepository(
    initialSession: RiderSessionState = RiderSessionState.Unauthenticated,
    var profileResult: RiderAuthResult<RiderProfile?> = RiderAuthResult.Success(null),
    var signInResult: RiderAuthResult<Unit> = RiderAuthResult.Success(Unit),
    var signUpResult: RiderAuthResult<Unit> = RiderAuthResult.Success(Unit),
    var resendResult: RiderAuthResult<Unit> = RiderAuthResult.Success(Unit),
    var signOutResult: RiderAuthResult<Unit> = RiderAuthResult.Success(Unit)
) : RiderAuthRepository {

    val sessionFlow = MutableStateFlow(initialSession)
    var signInCalls = 0
        private set
    var lastSignInEmail: String? = null
        private set
    var lastSignUpEmail: String? = null
        private set
    var lastSignUpPhone: String? = null
        private set
    var resendCalls = 0
        private set
    var signOutCalls = 0
        private set
    var fetchProfileCalls = 0
        private set

    override fun currentSession(): Flow<RiderSessionState> = sessionFlow

    override suspend fun signUp(
        email: String,
        password: String,
        phone: String
    ): RiderAuthResult<Unit> {
        lastSignUpEmail = email
        lastSignUpPhone = phone
        return signUpResult
    }

    override suspend fun signIn(email: String, password: String): RiderAuthResult<Unit> {
        signInCalls++
        lastSignInEmail = email
        if (signInResult is RiderAuthResult.Success) {
            sessionFlow.value = RiderSessionState.Authenticated(userId = "rider-1", email = email)
        }
        return signInResult
    }

    override suspend fun signOut(): RiderAuthResult<Unit> {
        signOutCalls++
        sessionFlow.value = RiderSessionState.Unauthenticated
        return signOutResult
    }

    override suspend fun fetchRiderProfile(): RiderAuthResult<RiderProfile?> {
        fetchProfileCalls++
        return profileResult
    }

    override suspend fun resendConfirmationEmail(email: String): RiderAuthResult<Unit> {
        resendCalls++
        return resendResult
    }

    companion object {
        fun activeRider(
            id: String = "rider-1",
            email: String = "rider@awideg.ma"
        ): FakeRiderAuthRepository = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Authenticated(userId = id, email = email),
            profileResult = RiderAuthResult.Success(
                RiderProfile(
                    id = id,
                    fullName = "Karim Test",
                    phone = "+212612345678",
                    city = "Casablanca",
                    vehicleType = "motorcycle",
                    accountStatus = RiderAccountStatus.ACTIVE,
                    rejectionReason = null
                )
            )
        )
    }
}
