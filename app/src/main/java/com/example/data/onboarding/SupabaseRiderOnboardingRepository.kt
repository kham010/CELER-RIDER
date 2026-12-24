package com.example.data.onboarding

import android.util.Log
import com.example.data.auth.RiderAuthServiceProvider
import com.example.domain.onboarding.OnboardingError
import com.example.domain.onboarding.RiderDocumentType
import com.example.domain.onboarding.RiderOnboardingRepository
import com.example.domain.onboarding.RiderOnboardingResult
import com.example.domain.onboarding.VehicleType
import com.example.util.DocumentImageProcessor
import com.example.util.PhoneValidator
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
private data class RiderProfileUpdateDto(
    @SerialName("full_name") val fullName: String,
    @SerialName("phone") val phone: String,
    @SerialName("city") val city: String,
    @SerialName("vehicle_type") val vehicleType: String
)

@Serializable
private data class RiderDocumentTypeDto(
    @SerialName("doc_type") val docType: String
)

@Serializable
private data class RiderDocumentInsertDto(
    @SerialName("rider_id") val riderId: String,
    @SerialName("doc_type") val docType: String,
    @SerialName("storage_path") val storagePath: String
)

/**
 * Supabase implementation of [RiderOnboardingRepository].
 *
 * Security & privacy invariants:
 * - Uses the shared authenticated [SupabaseClient] so every Postgrest/Storage/RPC call carries
 *   the signed-in rider's JWT.
 * - Never logs file paths, user IDs, phone numbers, document bytes, or auth tokens.
 * - Replaces documents via delete(Storage) -> upload(Storage) -> delete(DB) -> insert(DB)
 *   because direct updates are prohibited on both Storage and public.rider_documents.
 */
class SupabaseRiderOnboardingRepository(
    private val clientProvider: () -> SupabaseClient? = {
        RiderAuthServiceProvider.getSharedSupabaseClientOrNull()
    }
) : RiderOnboardingRepository {

    override suspend fun updateProfile(
        fullName: String,
        phone: String,
        city: String,
        vehicleType: VehicleType
    ): RiderOnboardingResult<Unit> {
        val trimmedName = fullName.trim()
        if (trimmedName.length !in MIN_NAME_LENGTH..MAX_NAME_LENGTH) {
            return RiderOnboardingResult.Error(OnboardingError.INVALID_FULL_NAME)
        }
        val normalizedPhone = PhoneValidator.normalizePhoneNumber(phone)
            ?: return RiderOnboardingResult.Error(OnboardingError.INVALID_PHONE)
        val trimmedCity = city.trim()
        if (trimmedCity.length < MIN_CITY_LENGTH) {
            return RiderOnboardingResult.Error(OnboardingError.INVALID_CITY)
        }

        val client = clientProvider()
            ?: return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)
        val userId = currentUserId(client)
            ?: return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)

        return try {
            client.from(RIDERS_TABLE).update(
                RiderProfileUpdateDto(
                    fullName = trimmedName,
                    phone = normalizedPhone,
                    city = trimmedCity,
                    vehicleType = vehicleType.remoteValue
                )
            ) {
                filter { eq("id", userId) }
            }
            RiderOnboardingResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "updateProfile failed: ${t::class.java.simpleName}")
            RiderOnboardingResult.Error(classifyCommonError(t))
        }
    }

    override suspend fun listUploadedDocuments(): RiderOnboardingResult<Set<RiderDocumentType>> {
        val client = clientProvider()
            ?: return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)
        val userId = currentUserId(client)
            ?: return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)

        return try {
            val rows = client.from(RIDER_DOCUMENTS_TABLE)
                .select(Columns.list("doc_type")) {
                    filter { eq("rider_id", userId) }
                }
                .decodeList<RiderDocumentTypeDto>()
            val types = rows.mapNotNull { RiderDocumentType.fromRemote(it.docType) }.toSet()
            RiderOnboardingResult.Success(types)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "listUploadedDocuments failed: ${t::class.java.simpleName}")
            RiderOnboardingResult.Error(classifyCommonError(t))
        }
    }

    override suspend fun uploadDocument(
        type: RiderDocumentType,
        bytes: ByteArray,
        mimeType: String
    ): RiderOnboardingResult<Unit> {
        val normalizedMime = mimeType.trim().lowercase()
        if (normalizedMime !in DocumentImageProcessor.ALLOWED_UPLOAD_MIME_TYPES) {
            return RiderOnboardingResult.Error(OnboardingError.UNSUPPORTED_FILE_TYPE)
        }
        if (!DocumentImageProcessor.isWithinSizeLimit(bytes.size)) {
            return RiderOnboardingResult.Error(OnboardingError.FILE_TOO_LARGE)
        }

        val client = clientProvider()
            ?: return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)
        val userId = currentUserId(client)
            ?: return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)

        // Deterministic path scoped strictly to "{userId}/{DOC_TYPE}.jpg"
        val storagePath = "$userId/${type.remoteValue}.jpg"
        val bucket = client.storage.from(STORAGE_BUCKET)

        // Step 1: Delete previous object in Storage if present (ignore "not found").
        try {
            bucket.delete(storagePath)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (!isStorageNotFound(t)) {
                Log.w(TAG, "uploadDocument storage delete failed: ${t::class.java.simpleName}")
                val err = if (isNetworkError(t)) OnboardingError.NETWORK_ERROR else OnboardingError.STORAGE_DELETE_FAILED
                return RiderOnboardingResult.Error(err)
            }
        }

        // Step 2: Upload new object (upsert = false because Storage update is disallowed).
        try {
            bucket.upload(path = storagePath, data = bytes) {
                upsert = false
                contentType = ContentType.parse(normalizedMime)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "uploadDocument storage upload failed: ${t::class.java.simpleName}")
            val err = if (isNetworkError(t)) OnboardingError.NETWORK_ERROR else OnboardingError.STORAGE_UPLOAD_FAILED
            return RiderOnboardingResult.Error(err)
        }

        // Step 3: Delete previous metadata row in public.rider_documents if present.
        try {
            client.from(RIDER_DOCUMENTS_TABLE).delete {
                filter {
                    eq("rider_id", userId)
                    eq("doc_type", type.remoteValue)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "uploadDocument db delete failed: ${t::class.java.simpleName}")
            val err = if (isNetworkError(t)) OnboardingError.NETWORK_ERROR else OnboardingError.DB_DELETE_FAILED
            return RiderOnboardingResult.Error(err)
        }

        // Step 4: Insert new metadata row (rider_id, doc_type, storage_path).
        try {
            client.from(RIDER_DOCUMENTS_TABLE).insert(
                RiderDocumentInsertDto(
                    riderId = userId,
                    docType = type.remoteValue,
                    storagePath = storagePath
                )
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "uploadDocument db insert failed: ${t::class.java.simpleName}")
            // Best-effort cleanup of the freshly uploaded file to avoid orphans.
            runCatching { bucket.delete(storagePath) }
            val err = if (isNetworkError(t)) OnboardingError.NETWORK_ERROR else OnboardingError.DB_INSERT_FAILED
            return RiderOnboardingResult.Error(err)
        }

        return RiderOnboardingResult.Success(Unit)
    }

    override suspend fun submitForReview(): RiderOnboardingResult<Unit> {
        val client = clientProvider()
            ?: return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)
        if (currentUserId(client) == null) {
            return RiderOnboardingResult.Error(OnboardingError.NOT_AUTHENTICATED)
        }

        return try {
            client.postgrest.rpc(SUBMIT_RPC_NAME)
            RiderOnboardingResult.Success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Log.w(TAG, "submitForReview failed: ${t::class.java.simpleName}")
            if (isNetworkError(t)) {
                RiderOnboardingResult.Error(OnboardingError.NETWORK_ERROR)
            } else {
                parseSubmitErrorText(extractSafeErrorText(t))
            }
        }
    }

    private fun currentUserId(client: SupabaseClient): String? =
        client.auth.currentUserOrNull()?.id ?: client.auth.currentSessionOrNull()?.user?.id

    private fun extractSafeErrorText(throwable: Throwable): String = when (throwable) {
        is RestException -> listOfNotNull(throwable.error, throwable.description, throwable.message)
            .joinToString(" ")
        else -> throwable.message.orEmpty()
    }

    private fun classifyCommonError(throwable: Throwable): OnboardingError =
        if (isNetworkError(throwable)) OnboardingError.NETWORK_ERROR else OnboardingError.UNKNOWN

    private fun isNetworkError(throwable: Throwable): Boolean {
        if (throwable is HttpRequestException || throwable is IOException) return true
        val msg = throwable.message.orEmpty().lowercase()
        return "unable to resolve host" in msg ||
            "failed to connect" in msg ||
            "timeout" in msg ||
            "network" in msg
    }

    internal fun isStorageNotFound(throwable: Throwable): Boolean {
        if (throwable is RestException && throwable.statusCode == 404) return true
        val text = extractSafeErrorText(throwable).lowercase()
        return "not found" in text ||
            "not_found" in text ||
            "nosuchkey" in text ||
            "object not found" in text
    }

    companion object {
        private const val TAG = "SupabaseOnboarding"
        private const val RIDERS_TABLE = "riders"
        private const val RIDER_DOCUMENTS_TABLE = "rider_documents"
        private const val STORAGE_BUCKET = "rider-documents"
        private const val SUBMIT_RPC_NAME = "submit_rider_profile"
        private const val MIN_NAME_LENGTH = 2
        private const val MAX_NAME_LENGTH = 100
        private const val MIN_CITY_LENGTH = 2

        /**
         * Parses `submit_rider_profile()` RPC error text into typed results.
         * Handles: not_a_rider, invalid_status, email_not_confirmed, profile_incomplete,
         * and missing_documents: <comma-separated list>.
         */
        internal fun parseSubmitErrorText(raw: String): RiderOnboardingResult<Nothing> {
            val normalized = raw.lowercase()
            return when {
                "missing_documents" in normalized -> {
                    val afterColon = normalized.substringAfter("missing_documents:", missingDelimiterValue = "")
                        .substringBefore('\n')
                        .substringBefore('"')
                    val docs = afterColon
                        .split(',', ' ', ';', '[', ']')
                        .mapNotNull { token -> RiderDocumentType.fromRemote(token.trim()) }
                        .distinct()
                    if (docs.isNotEmpty()) {
                        RiderOnboardingResult.MissingDocuments(docs)
                    } else {
                        RiderOnboardingResult.Error(OnboardingError.MISSING_DOCUMENTS)
                    }
                }
                "email_not_confirmed" in normalized ->
                    RiderOnboardingResult.Error(OnboardingError.EMAIL_NOT_CONFIRMED)
                "profile_incomplete" in normalized ->
                    RiderOnboardingResult.Error(OnboardingError.PROFILE_INCOMPLETE)
                "invalid_status" in normalized ->
                    RiderOnboardingResult.Error(OnboardingError.INVALID_STATUS)
                "not_a_rider" in normalized ->
                    RiderOnboardingResult.Error(OnboardingError.NOT_A_RIDER)
                else -> RiderOnboardingResult.Error(OnboardingError.UNKNOWN)
            }
        }
    }
}
