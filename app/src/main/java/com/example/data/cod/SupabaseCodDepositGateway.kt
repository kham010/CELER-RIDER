package com.example.data.cod

import com.example.domain.cod.CodClaimSubmitResponse
import com.example.domain.cod.CodDepositClaim
import com.example.domain.cod.CodDepositClaimMethod
import com.example.domain.cod.CodDepositClaimStatus
import com.example.domain.cod.CodDepositError
import com.example.domain.cod.CodDepositGateway
import com.example.domain.cod.CodDepositInstructionField
import com.example.domain.cod.CodDepositInstructions
import com.example.domain.cod.CodDepositResult
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal val CodDepositJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    coerceInputValues = true
}

@Serializable
data class CodClaimSubmitResponseDto(
    val claimId: String,
    val status: String
)

@Serializable
data class CodDepositClaimDto(
    val id: String,
    val amountCentimes: Long,
    val method: String,
    val reference: String = "",
    val status: String,
    val approvedAmountCentimes: Long? = null,
    val rejectionReason: String? = null,
    val createdAtMillis: Long,
    val reviewedAtMillis: Long? = null
)

private val KNOWN_INSTRUCTION_ORDER = listOf(
    "bankName",
    "accountHolder",
    "accountNumber",
    "rib",
    "iban",
    "agency",
    "reference",
    "phone"
)

private val COPYABLE_INSTRUCTION_KEYS = setOf(
    "accountnumber",
    "rib",
    "iban",
    "reference",
    "phone"
)

/**
 * Parses `get_cod_deposit_instructions()` as a free-form JSON object without crashing on
 * null, non-object shapes, or non-string fields.
 */
fun parseCodDepositInstructionsJson(rawJson: String): CodDepositInstructions? {
    val trimmed = rawJson.trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
    val element: JsonElement = runCatching { CodDepositJson.parseToJsonElement(trimmed) }
        .getOrNull() ?: return null
    val obj = element as? JsonObject ?: return null

    val instructionsText = (obj["instructions"] as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content
        ?.trim()
        ?.takeIf { it.isNotEmpty() }

    val stringEntries = LinkedHashMap<String, String>()
    for ((key, value) in obj) {
        if (key.equals("instructions", ignoreCase = true)) continue
        val prim = value as? JsonPrimitive ?: continue
        val text = if (prim.isString) prim.content.trim() else continue
        if (text.isNotEmpty()) {
            stringEntries[key] = text
        }
    }

    val orderedFields = mutableListOf<CodDepositInstructionField>()
    for (knownKey in KNOWN_INSTRUCTION_ORDER) {
        val matchedKey = stringEntries.keys.firstOrNull { it.equals(knownKey, ignoreCase = true) }
        if (matchedKey != null) {
            orderedFields.add(
                CodDepositInstructionField(
                    key = matchedKey,
                    value = stringEntries.remove(matchedKey)!!,
                    copyable = matchedKey.lowercase() in COPYABLE_INSTRUCTION_KEYS
                )
            )
        }
    }
    for ((extraKey, extraVal) in stringEntries) {
        orderedFields.add(
            CodDepositInstructionField(
                key = extraKey,
                value = extraVal,
                copyable = extraKey.lowercase() in COPYABLE_INSTRUCTION_KEYS
            )
        )
    }

    if (orderedFields.isEmpty() && instructionsText == null) return null
    return CodDepositInstructions(
        fields = orderedFields,
        instructionsText = instructionsText
    )
}

fun CodClaimSubmitResponseDto.toDomain(): CodClaimSubmitResponse = CodClaimSubmitResponse(
    claimId = claimId,
    status = parseClaimStatus(status)
)

fun CodDepositClaimDto.toDomain(): CodDepositClaim = CodDepositClaim(
    id = id,
    amountCentimes = amountCentimes,
    method = parseClaimMethod(method),
    reference = reference,
    status = parseClaimStatus(status),
    approvedAmountCentimes = approvedAmountCentimes,
    rejectionReason = rejectionReason?.takeIf { it.isNotBlank() },
    createdAtMillis = createdAtMillis,
    reviewedAtMillis = reviewedAtMillis
)

fun parseClaimMethod(raw: String): CodDepositClaimMethod = when (raw.trim().uppercase()) {
    "BANK_TRANSFER" -> CodDepositClaimMethod.BANK_TRANSFER
    "AGENT_COLLECTION" -> CodDepositClaimMethod.AGENT_COLLECTION
    else -> throw IllegalArgumentException("Unsupported claim method")
}

fun parseClaimStatus(raw: String): CodDepositClaimStatus = when (raw.trim().uppercase()) {
    "PENDING_REVIEW" -> CodDepositClaimStatus.PENDING_REVIEW
    "APPROVED" -> CodDepositClaimStatus.APPROVED
    "REJECTED" -> CodDepositClaimStatus.REJECTED
    else -> throw IllegalArgumentException("Unsupported claim status")
}

fun parseCodClaimsListJson(rawJson: String): List<CodDepositClaim> {
    val trimmed = rawJson.trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return emptyList()
    return CodDepositJson.decodeFromString(ListSerializer(CodDepositClaimDto.serializer()), trimmed)
        .map { it.toDomain() }
}

fun mapCodDepositErrorText(message: String?): CodDepositError {
    val normalized = message.orEmpty().lowercase()
    return when {
        "duplicate_reference" in normalized -> CodDepositError.DUPLICATE_REFERENCE
        "too_many_pending" in normalized -> CodDepositError.TOO_MANY_PENDING
        "exceeds_balance" in normalized -> CodDepositError.EXCEEDS_BALANCE
        "receipt_not_uploaded" in normalized -> CodDepositError.RECEIPT_NOT_UPLOADED
        "invalid_receipt" in normalized -> CodDepositError.INVALID_RECEIPT
        "invalid_reference" in normalized -> CodDepositError.INVALID_REFERENCE
        "invalid_amount" in normalized -> CodDepositError.INVALID_AMOUNT
        "invalid_method" in normalized -> CodDepositError.INVALID_METHOD
        "rider_not_allowed" in normalized -> CodDepositError.RIDER_NOT_ALLOWED
        "unauthenticated" in normalized || "unauthorized" in normalized -> CodDepositError.UNAUTHENTICATED
        isDepositNetworkText(normalized) -> CodDepositError.NETWORK
        else -> CodDepositError.UNKNOWN
    }
}

fun mapCodDepositThrowable(error: Throwable): CodDepositError {
    if (error is IOException) return CodDepositError.NETWORK
    val fromMessage = mapCodDepositErrorText(error.message)
    if (fromMessage != CodDepositError.UNKNOWN) return fromMessage
    return if (error.cause != null && error.cause !== error) {
        mapCodDepositThrowable(error.cause!!)
    } else {
        CodDepositError.UNKNOWN
    }
}

private fun isDepositNetworkText(normalized: String): Boolean =
    "unable to resolve host" in normalized ||
        "failed to connect" in normalized ||
        "connection reset" in normalized ||
        "connection refused" in normalized ||
        "socket timeout" in normalized ||
        "timeout" in normalized ||
        "network" in normalized ||
        "unknownhost" in normalized

/**
 * Supabase implementation of [CodDepositGateway].
 *
 * Privacy & security:
 * - Never logs receipt paths, references, amounts, or bytes.
 * - Uses `upsert = false` because `cod-receipts` forbids delete/overwrite.
 */
class SupabaseCodDepositGateway(
    private val clientProvider: () -> SupabaseClient?
) : CodDepositGateway {

    override suspend fun getInstructions(): CodDepositResult<CodDepositInstructions?> {
        val client = clientProvider() ?: return CodDepositResult.Failure(CodDepositError.UNAUTHENTICATED)
        return runDepositCall {
            val result = client.postgrest.rpc(RPC_GET_INSTRUCTIONS)
            parseCodDepositInstructionsJson(result.data)
        }
    }

    override suspend fun uploadReceipt(
        bytes: ByteArray,
        path: String,
        mimeType: String
    ): CodDepositResult<Unit> {
        val client = clientProvider() ?: return CodDepositResult.Failure(CodDepositError.UNAUTHENTICATED)
        return runDepositCall {
            val bucket = client.storage.from(CodDepositGateway.STORAGE_BUCKET)
            bucket.upload(path = path, data = bytes) {
                upsert = false
                contentType = ContentType.parse(mimeType)
            }
            Unit
        }
    }

    override suspend fun submitClaim(
        amountCentimes: Long,
        method: CodDepositClaimMethod,
        reference: String,
        receiptPath: String
    ): CodDepositResult<CodClaimSubmitResponse> {
        val client = clientProvider() ?: return CodDepositResult.Failure(CodDepositError.UNAUTHENTICATED)
        return runDepositCall {
            val params = buildJsonObject {
                put("p_amount_centimes", amountCentimes)
                put("p_method", method.name)
                put("p_reference", reference)
                put("p_receipt_path", receiptPath)
            }
            val result = client.postgrest.rpc(RPC_SUBMIT_CLAIM, params)
            CodDepositJson.decodeFromString(CodClaimSubmitResponseDto.serializer(), result.data.trim())
                .toDomain()
        }
    }

    override suspend fun listClaims(limit: Int): CodDepositResult<List<CodDepositClaim>> {
        val client = clientProvider() ?: return CodDepositResult.Failure(CodDepositError.UNAUTHENTICATED)
        val clampedLimit = limit.coerceIn(1, 100)
        return runDepositCall {
            val params = buildJsonObject {
                put("p_limit", clampedLimit)
            }
            val result = client.postgrest.rpc(RPC_GET_CLAIMS, params)
            parseCodClaimsListJson(result.data)
        }
    }

    private inline fun <T> runDepositCall(block: () -> T): CodDepositResult<T> = try {
        CodDepositResult.Success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: HttpRequestException) {
        CodDepositResult.Failure(CodDepositError.NETWORK)
    } catch (rest: RestException) {
        val text = rest.error + " " + rest.description + " " + rest.message
        val mapped = mapCodDepositErrorText(text)
        if (mapped != CodDepositError.UNKNOWN) {
            CodDepositResult.Failure(mapped)
        } else if (rest.statusCode == 401 || rest.statusCode == 403) {
            CodDepositResult.Failure(CodDepositError.UNAUTHENTICATED)
        } else {
            CodDepositResult.Failure(CodDepositError.UNKNOWN)
        }
    } catch (t: Throwable) {
        CodDepositResult.Failure(mapCodDepositThrowable(t))
    }

    companion object {
        const val RPC_GET_INSTRUCTIONS = "get_cod_deposit_instructions"
        const val RPC_SUBMIT_CLAIM = "submit_cod_deposit_claim"
        const val RPC_GET_CLAIMS = "get_my_cod_claims"
    }
}
