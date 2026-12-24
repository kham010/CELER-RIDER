package com.example.domain.cod

import com.example.ui.components.parseMadToCentimes
import kotlin.math.abs

enum class CodDepositClaimMethod {
    BANK_TRANSFER,
    AGENT_COLLECTION
}

enum class CodDepositClaimStatus {
    PENDING_REVIEW,
    APPROVED,
    REJECTED
}

enum class CodDepositError {
    UNAUTHENTICATED,
    RIDER_NOT_ALLOWED,
    INVALID_METHOD,
    INVALID_AMOUNT,
    INVALID_REFERENCE,
    INVALID_RECEIPT,
    RECEIPT_NOT_UPLOADED,
    TOO_MANY_PENDING,
    EXCEEDS_BALANCE,
    DUPLICATE_REFERENCE,
    NETWORK,
    UNKNOWN;

    val isRetryableSubmitError: Boolean
        get() = this == NETWORK || this == UNKNOWN

    val requiresNewReceiptUpload: Boolean
        get() = this == INVALID_RECEIPT || this == RECEIPT_NOT_UPLOADED
}

sealed interface CodDepositResult<out T> {
    data class Success<T>(val data: T) : CodDepositResult<T>
    data class Failure(val error: CodDepositError) : CodDepositResult<Nothing>
}

data class CodDepositInstructionField(
    val key: String,
    val value: String,
    val copyable: Boolean
)

data class CodDepositInstructions(
    val fields: List<CodDepositInstructionField>,
    val instructionsText: String?
)

data class CodDepositClaim(
    val id: String,
    val amountCentimes: Long,
    val method: CodDepositClaimMethod,
    val reference: String,
    val status: CodDepositClaimStatus,
    val approvedAmountCentimes: Long?,
    val rejectionReason: String?,
    val createdAtMillis: Long,
    val reviewedAtMillis: Long?
)

data class CodClaimSubmitResponse(
    val claimId: String,
    val status: CodDepositClaimStatus
)

interface CodDepositGateway {
    suspend fun getInstructions(): CodDepositResult<CodDepositInstructions?>
    suspend fun uploadReceipt(
        bytes: ByteArray,
        path: String,
        mimeType: String = "image/jpeg"
    ): CodDepositResult<Unit>
    suspend fun submitClaim(
        amountCentimes: Long,
        method: CodDepositClaimMethod,
        reference: String,
        receiptPath: String
    ): CodDepositResult<CodClaimSubmitResponse>
    suspend fun listClaims(limit: Int = DEFAULT_CLAIMS_LIMIT): CodDepositResult<List<CodDepositClaim>>

    companion object {
        const val STORAGE_BUCKET: String = "cod-receipts"
        const val DEFAULT_CLAIMS_LIMIT: Int = 20
        const val MAX_PENDING_CLAIMS: Int = 3
        const val MIN_REFERENCE_LENGTH: Int = 3
        const val MAX_REFERENCE_LENGTH: Int = 100
    }
}

sealed interface DepositAmountValidation {
    data class Valid(val amountCentimes: Long) : DepositAmountValidation
    data object InvalidFormatOrZero : DepositAmountValidation
    data object ExceedsBalance : DepositAmountValidation
}

/**
 * Computes the maximum deposit claim amount in pure Long centimes: `balance - sum(PENDING_REVIEW)`.
 */
fun computeMaxDepositCentimes(
    balanceCentimes: Long,
    claims: List<CodDepositClaim>
): Long {
    var pendingTotal = 0L
    for (claim in claims) {
        if (claim.status == CodDepositClaimStatus.PENDING_REVIEW && claim.amountCentimes > 0L) {
            pendingTotal = if (pendingTotal > Long.MAX_VALUE - claim.amountCentimes) {
                Long.MAX_VALUE
            } else {
                pendingTotal + claim.amountCentimes
            }
        }
    }
    return (balanceCentimes - pendingTotal).coerceAtLeast(0L)
}

/**
 * Formats integer centimes into plain decimal MAD (e.g. `12550L -> "125.50"`) without Double/Float.
 */
fun formatCentimesAsPlainMad(centimes: Long): String {
    val safe = centimes.coerceAtLeast(0L)
    val absValue = if (safe == Long.MIN_VALUE) Long.MAX_VALUE else abs(safe)
    val whole = absValue / 100L
    val fraction = absValue % 100L
    return "$whole.${fraction.toString().padStart(2, '0')}"
}

/**
 * Reuses the existing BigDecimal MAD parser [parseMadToCentimes] (zero Double/Float).
 */
fun validateDepositAmount(
    rawInput: String,
    maxAllowedCentimes: Long
): DepositAmountValidation {
    val parsed = parseMadToCentimes(rawInput) ?: return DepositAmountValidation.InvalidFormatOrZero
    if (parsed <= 0L) return DepositAmountValidation.InvalidFormatOrZero
    if (parsed > maxAllowedCentimes) return DepositAmountValidation.ExceedsBalance
    return DepositAmountValidation.Valid(parsed)
}

/**
 * Returns the trimmed reference when its length is within `3..100`, or null otherwise.
 */
fun validateDepositReference(rawInput: String): String? {
    val trimmed = rawInput.trim()
    return if (trimmed.length in CodDepositGateway.MIN_REFERENCE_LENGTH..CodDepositGateway.MAX_REFERENCE_LENGTH) {
        trimmed
    } else {
        null
    }
}
