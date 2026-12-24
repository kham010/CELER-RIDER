package com.example.domain.auth

import kotlinx.coroutines.flow.Flow

enum class RiderAccountStatus {
    PROFILE_INCOMPLETE,
    PENDING_REVIEW,
    ACTIVE,
    REJECTED,
    SUSPENDED;

    companion object {
        fun fromRemote(raw: String?): RiderAccountStatus? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        }
    }
}

data class RiderProfile(
    val id: String,
    val fullName: String?,
    val phone: String?,
    val city: String?,
    val vehicleType: String?,
    val accountStatus: RiderAccountStatus,
    val rejectionReason: String?
)

sealed interface RiderSessionState {
    data object Loading : RiderSessionState
    data object Unauthenticated : RiderSessionState
    data class Authenticated(val userId: String, val email: String?) : RiderSessionState
}

sealed interface RiderAuthResult<out T> {
    data class Success<T>(val data: T) : RiderAuthResult<T>
    data object InvalidCredentials : RiderAuthResult<Nothing>
    data object EmailNotConfirmed : RiderAuthResult<Nothing>
    data object EmailAlreadyRegistered : RiderAuthResult<Nothing>
    data object InvalidPhone : RiderAuthResult<Nothing>
    data object WeakPassword : RiderAuthResult<Nothing>
    data object NetworkError : RiderAuthResult<Nothing>
    data class Unknown(val safeCode: String? = null) : RiderAuthResult<Nothing>
}

interface RiderAuthRepository {
    fun currentSession(): Flow<RiderSessionState>
    suspend fun signUp(email: String, password: String, phone: String): RiderAuthResult<Unit>
    suspend fun signIn(email: String, password: String): RiderAuthResult<Unit>
    suspend fun signOut(): RiderAuthResult<Unit>
    suspend fun fetchRiderProfile(): RiderAuthResult<RiderProfile?>
    suspend fun resendConfirmationEmail(email: String): RiderAuthResult<Unit>
}
