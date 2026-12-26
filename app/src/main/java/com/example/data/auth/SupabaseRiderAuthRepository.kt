package com.example.data.auth

import android.util.Log
import com.example.data.config.SupabaseConfig
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderAuthRepository
import com.example.domain.auth.RiderAuthResult
import com.example.domain.auth.RiderProfile
import com.example.domain.auth.RiderSessionState
import com.example.util.PhoneValidator
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
private data class RiderProfileDto(
    @SerialName("id") val id: String,
    @SerialName("full_name") val fullName: String? = null,
    @SerialName("phone") val phone: String? = null,
    @SerialName("city") val city: String? = null,
    @SerialName("vehicle_type") val vehicleType: String? = null,
    @SerialName("account_status") val accountStatus: String? = null,
    @SerialName("rejection_reason") val rejectionReason: String? = null
)

/**
 * Supabase implementation of [RiderAuthRepository].
 * Uses Supabase Auth's default Android session storage and never logs tokens, passwords, or PII.
 */
class SupabaseRiderAuthRepository(
    clientProvider: () -> SupabaseClient = ::createDefaultClient
) : RiderAuthRepository {

    private val client: SupabaseClient by lazy(clientProvider)

    internal val supabaseClient: SupabaseClient
        get() = client

    /** Returns only the current authenticated access token; refresh lifecycle remains owned by Supabase Auth. */
    internal fun currentAccessTokenOrNull(): String? =
        client.auth.currentSessionOrNull()?.accessToken

    override fun currentSession(): Flow<RiderSessionState> =
        client.auth.sessionStatus.map { status ->
            when (status) {
                is SessionStatus.Initializing -> RiderSessionState.Loading
                is SessionStatus.Authenticated -> {
                    val user = status.session.user
                    if (user != null) {
                        RiderSessionState.Authenticated(userId = user.id, email = user.email)
                    } else {
                        RiderSessionState.Unauthenticated
                    }
                }
                is SessionStatus.NotAuthenticated -> RiderSessionState.Unauthenticated
                is SessionStatus.RefreshFailure -> {
                    val cachedUser = client.auth.currentSessionOrNull()?.user
                    if (cachedUser != null) {
                        RiderSessionState.Authenticated(userId = cachedUser.id, email = cachedUser.email)
                    } else {
                        RiderSessionState.Unauthenticated
                    }
                }
            }
        }

    override suspend fun signUp(
        email: String,
        password: String,
        phone: String
    ): RiderAuthResult<Unit> {
        val normalizedPhone = PhoneValidator.normalizePhoneNumber(phone)
            ?: return RiderAuthResult.InvalidPhone
        val trimmedEmail = email.trim()
        return runAuthCall("signUp") {
            client.auth.signUpWith(Email) {
                this.email = trimmedEmail
                this.password = password
                data = buildJsonObject {
                    put("app_role", RIDER_APP_ROLE)
                    put("phone", normalizedPhone)
                }
            }
        }
    }

    override suspend fun signIn(email: String, password: String): RiderAuthResult<Unit> {
        val trimmedEmail = email.trim()
        return runAuthCall("signIn") {
            client.auth.signInWith(Email) {
                this.email = trimmedEmail
                this.password = password
            }
        }
    }

    override suspend fun signOut(): RiderAuthResult<Unit> = runAuthCall("signOut") {
        client.auth.signOut()
    }

    override suspend fun fetchRiderProfile(): RiderAuthResult<RiderProfile?> {
        val userId = client.auth.currentUserOrNull()?.id
            ?: client.auth.currentSessionOrNull()?.user?.id
            ?: return RiderAuthResult.InvalidCredentials

        return try {
            val dto = client.from(RIDERS_TABLE)
                .select {
                    filter { eq("id", userId) }
                }
                .decodeSingleOrNull<RiderProfileDto>()
            if (dto == null) {
                RiderAuthResult.Success(null)
            } else {
                val parsedStatus = RiderAccountStatus.fromRemote(dto.accountStatus)
                if (parsedStatus == null) {
                    Log.w(TAG, "fetchRiderProfile returned unrecognized account_status")
                    RiderAuthResult.Unknown("unknown_account_status")
                } else {
                    RiderAuthResult.Success(
                        RiderProfile(
                            id = dto.id,
                            fullName = dto.fullName,
                            phone = dto.phone,
                            city = dto.city,
                            vehicleType = dto.vehicleType,
                            accountStatus = parsedStatus,
                            rejectionReason = dto.rejectionReason
                        )
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            mapThrowable("fetchRiderProfile", t)
        }
    }

    override suspend fun resendConfirmationEmail(email: String): RiderAuthResult<Unit> {
        val trimmedEmail = email.trim()
        return runAuthCall("resendConfirmationEmail") {
            client.auth.resendEmail(OtpType.Email.SIGNUP, trimmedEmail)
        }
    }

    private suspend fun runAuthCall(
        operation: String,
        block: suspend () -> Unit
    ): RiderAuthResult<Unit> {
        return try {
            block()
            RiderAuthResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            mapThrowable(operation, t)
        }
    }

    private fun mapThrowable(operation: String, throwable: Throwable): RiderAuthResult<Nothing> {
        return when (throwable) {
            is HttpRequestException, is IOException -> {
                Log.w(TAG, "$operation failed: network error (${throwable::class.java.simpleName})")
                RiderAuthResult.NetworkError
            }
            is AuthRestException -> {
                val normalized = "${throwable.errorCode?.value.orEmpty()} ${throwable.errorDescription.orEmpty()}".lowercase()
                val mapped = classifyAuthErrorText(normalized)
                Log.w(TAG, "$operation failed: ${mapped::class.java.simpleName}")
                mapped
            }
            is RestException -> {
                val normalized = throwable.error.lowercase()
                val mapped = classifyAuthErrorText(normalized)
                Log.w(TAG, "$operation failed: rest error (${mapped::class.java.simpleName})")
                mapped
            }
            else -> {
                val normalized = throwable.message.orEmpty().lowercase()
                val mapped = classifyAuthErrorText(normalized)
                Log.w(TAG, "$operation failed: ${throwable::class.java.simpleName}")
                mapped
            }
        }
    }

    internal fun classifyAuthErrorText(normalized: String): RiderAuthResult<Nothing> = when {
        "email_not_confirmed" in normalized || "email not confirmed" in normalized ->
            RiderAuthResult.EmailNotConfirmed
        "invalid_credentials" in normalized ||
            "invalid login credentials" in normalized ||
            "invalid_grant" in normalized ->
            RiderAuthResult.InvalidCredentials
        "user_already_exists" in normalized ||
            "email_exists" in normalized ||
            "already registered" in normalized ||
            "already been registered" in normalized ->
            RiderAuthResult.EmailAlreadyRegistered
        "invalid_phone" in normalized || "invalid phone" in normalized ->
            RiderAuthResult.InvalidPhone
        "weak_password" in normalized ||
            "password should be at least" in normalized ||
            "password is too weak" in normalized ->
            RiderAuthResult.WeakPassword
        "unable to resolve host" in normalized ||
            "failed to connect" in normalized ||
            "timeout" in normalized ||
            "network" in normalized ->
            RiderAuthResult.NetworkError
        else -> RiderAuthResult.Unknown()
    }

    companion object {
        private const val TAG = "SupabaseRiderAuth"
        private const val RIDERS_TABLE = "riders"
        private const val RIDER_APP_ROLE = "rider"

        private fun createDefaultClient(): SupabaseClient = createSupabaseClient(
            supabaseUrl = SupabaseConfig.SUPABASE_URL,
            supabaseKey = SupabaseConfig.SUPABASE_KEY
        ) {
            install(Auth)
            install(Postgrest)
            install(Storage)
            install(Realtime)
        }
    }
}
