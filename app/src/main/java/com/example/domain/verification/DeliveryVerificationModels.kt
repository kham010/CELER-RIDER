package com.example.domain.verification

import com.example.data.model.ActiveDelivery
import java.security.MessageDigest

enum class DeliveryVerificationMethod {
    QR,
    OTP,
    EXCEPTIONAL
}

enum class DeliveryVerificationStatus {
    NOT_STARTED,
    PENDING_SERVER_ACK,
    REJECTED,
    VERIFIED,
    EXCEPTIONAL_DELIVERY,
    SERVER_CONFLICT_PENDING_RESOLUTION
}

enum class VerificationFailureReason {
    MALFORMED_QR,
    UNSUPPORTED_QR,
    WRONG_ORDER,
    EXPIRED_CODE,
    ALREADY_USED,
    INVALID_OTP,
    OTP_EXPIRED,
    OTP_ATTEMPTS_EXCEEDED,
    NETWORK_UNAVAILABLE,
    SERVER_ERROR,
    DUPLICATE_SUBMISSION
}

enum class ExceptionalDeliveryReason {
    CUSTOMER_UNREACHABLE,
    QR_AND_OTP_UNAVAILABLE,
    CAMERA_OR_DEVICE_ISSUE,
    CONNECTIVITY_UNAVAILABLE,
    CUSTOMER_REFUSED_OR_DISPUTE,
    OTHER
}

data class DeliveryVerificationRecord(
    val deliveryId: String,
    val orderNumber: String,
    val method: DeliveryVerificationMethod,
    val status: DeliveryVerificationStatus,
    val idempotencyKey: String,
    val payloadFingerprint: String? = null,
    val failureReason: VerificationFailureReason? = null,
    val remainingOtpAttempts: Int? = null,
    val attemptCount: Int = 0,
    val exceptionalReason: ExceptionalDeliveryReason? = null,
    val exceptionalNote: String? = null,
    val serverConfirmationId: String? = null,
    val supportCaseId: String? = null,
    val requestedAtMillis: Long,
    val updatedAtMillis: Long,
    val confirmedAtMillis: Long? = null
) {
    val isPendingServerAck: Boolean
        get() = status == DeliveryVerificationStatus.PENDING_SERVER_ACK

    val isExceptional: Boolean
        get() = status == DeliveryVerificationStatus.EXCEPTIONAL_DELIVERY

    val isVerified: Boolean
        get() = status == DeliveryVerificationStatus.VERIFIED

    val isServerConflictPendingResolution: Boolean
        get() = status == DeliveryVerificationStatus.SERVER_CONFLICT_PENDING_RESOLUTION
}

/**
 * Local synchronization lifecycle for a persisted offline/exceptional delivery event.
 *
 * - [PENDING_SYNC]: Event saved durably on device and awaiting backend ingestion.
 * - [SYNCED]: Backend acknowledged ingestion of the exception event ONLY. Under DEC-12,
 *   synchronization never completes the delivery, never transitions the order to DELIVERED,
 *   and never releases the Rider's active-delivery reservation.
 */
enum class ExceptionalOutboxSyncStatus {
    PENDING_SYNC,
    SYNCED
}

data class ExceptionalDeliveryOutboxRecord(
    val deliveryId: String,
    val orderNumber: String,
    val idempotencyKey: String,
    val reason: ExceptionalDeliveryReason,
    val sanitizedNote: String? = null,
    val syncStatus: ExceptionalOutboxSyncStatus,
    val attemptCount: Int = 1,
    val supportCaseId: String? = null,
    val lastFailureReason: VerificationFailureReason? = null,
    val createdAtMillis: Long,
    val lastAttemptAtMillis: Long,
    val syncedAtMillis: Long? = null
) {
    /** Stable unique local event identifier used for idempotent backend ingestion. */
    val eventId: String
        get() = idempotencyKey

    val isPendingSync: Boolean
        get() = syncStatus == ExceptionalOutboxSyncStatus.PENDING_SYNC

    /**
     * An exceptional outbox entry always awaits authoritative backend resolution, even after
     * its sync status reaches [ExceptionalOutboxSyncStatus.SYNCED].
     */
    val isAwaitingBackendResolution: Boolean
        get() = true
}

data class ParsedDeliveryQrPayload(
    val version: Int,
    val orderNumber: String,
    val token: String,
    val deliveryId: String? = null,
    val expiresAtMillis: Long? = null
)

sealed interface QrParseResult {
    data class Valid(val payload: ParsedDeliveryQrPayload) : QrParseResult
    data class MalformedOrUnsupported(val reason: VerificationFailureReason) : QrParseResult
    data class WrongOrder(
        val scannedOrderNumber: String,
        val expectedOrderNumber: String
    ) : QrParseResult
}

sealed interface OtpInputValidation {
    data class Valid(val normalizedCode: String) : OtpInputValidation
    data object InvalidFormat : OtpInputValidation
}

/**
 * Pure-Kotlin parser and structural validator for Customer-displayed Awideg delivery QR payloads.
 *
 * Security invariants:
 * - Never accepts a plain order ID or short predictable token.
 * - Requires explicit contract marker (`awideg://delivery-verify` URI or versioned
 *   `type = awideg_delivery_proof` JSON).
 * - Binds the parsed order (and optional deliveryId) to the active delivery.
 * - Expiration and single-use validity are always enforced authoritatively by the backend.
 */
object DeliveryQrPayloadParser {

    private const val SUPPORTED_VERSION = 1
    private const val MAX_PAYLOAD_LENGTH = 2048
    private const val MIN_TOKEN_LENGTH = 20
    private const val MAX_TOKEN_LENGTH = 256
    private const val MIN_DISTINCT_TOKEN_CHARS = 8
    private val TOKEN_REGEX = Regex("^[A-Za-z0-9_\\-=.+/:]+$")

    fun parseAndBind(
        rawPayload: String,
        activeDelivery: ActiveDelivery
    ): QrParseResult {
        val trimmed = rawPayload.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_PAYLOAD_LENGTH) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.MALFORMED_QR)
        }

        val parsed = when {
            trimmed.startsWith("awideg://", ignoreCase = true) -> parseUriPayload(trimmed)
            trimmed.startsWith("{") && trimmed.endsWith("}") -> parseJsonPayload(trimmed)
            else -> return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        } ?: return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.MALFORMED_QR)

        if (parsed is QrParseResult.MalformedOrUnsupported) {
            return parsed
        }
        val payload = (parsed as QrParseResult.Valid).payload

        val normalizedScannedOrder = normalizeOrderNumber(payload.orderNumber)
        val normalizedExpectedOrder = normalizeOrderNumber(activeDelivery.orderNumber)
        if (!normalizedScannedOrder.equals(normalizedExpectedOrder, ignoreCase = true)) {
            return QrParseResult.WrongOrder(
                scannedOrderNumber = payload.orderNumber,
                expectedOrderNumber = activeDelivery.orderNumber
            )
        }
        if (payload.deliveryId != null && payload.deliveryId != activeDelivery.deliveryId) {
            return QrParseResult.WrongOrder(
                scannedOrderNumber = payload.orderNumber,
                expectedOrderNumber = activeDelivery.orderNumber
            )
        }

        if (!isValidOpaqueToken(payload.token, normalizedExpectedOrder, activeDelivery.deliveryId)) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        }

        return QrParseResult.Valid(payload)
    }

    private fun parseUriPayload(uriString: String): QrParseResult? {
        val withoutScheme = uriString.substringAfter("://", "")
        val authorityAndPath = withoutScheme.substringBefore("?")
        if (!authorityAndPath.equals("delivery-verify", ignoreCase = true) &&
            !authorityAndPath.equals("delivery/verify", ignoreCase = true)
        ) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        }
        val query = uriString.substringAfter("?", "")
        if (query.isBlank()) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.MALFORMED_QR)
        }
        val params = mutableMapOf<String, String>()
        for (pair in query.split("&")) {
            if (pair.isBlank()) continue
            val idx = pair.indexOf('=')
            if (idx <= 0) return null
            val key = decodeQueryComponent(pair.substring(0, idx))
            val value = decodeQueryComponent(pair.substring(idx + 1))
            params[key] = value
        }

        val version = params["v"]?.toIntOrNull()
            ?: return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        if (version != SUPPORTED_VERSION) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        }

        val orderNumber = params["order"]?.trim().orEmpty()
        val token = params["token"]?.trim().orEmpty()
        val deliveryId = params["delivery"]?.trim()?.takeIf { it.isNotEmpty() }
        val exp = params["exp"]?.trim()?.toLongOrNull()

        if (orderNumber.isEmpty() || token.isEmpty()) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.MALFORMED_QR)
        }
        return QrParseResult.Valid(
            ParsedDeliveryQrPayload(
                version = version,
                orderNumber = orderNumber,
                token = token,
                deliveryId = deliveryId,
                expiresAtMillis = exp
            )
        )
    }

    private fun parseJsonPayload(json: String): QrParseResult? {
        val fields = parseFlatJsonObject(json) ?: return null
        val type = fields["type"]?.trim().orEmpty()
        if (type != "awideg_delivery_proof" && type != "delivery_proof") {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        }
        val version = fields["v"]?.toIntOrNull()
            ?: return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        if (version != SUPPORTED_VERSION) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.UNSUPPORTED_QR)
        }
        val orderNumber = (fields["orderNumber"] ?: fields["order"])?.trim().orEmpty()
        val token = fields["token"]?.trim().orEmpty()
        val deliveryId = fields["deliveryId"]?.trim()?.takeIf { it.isNotEmpty() }
        val exp = (fields["expiresAtMillis"] ?: fields["exp"])?.trim()?.toLongOrNull()

        if (orderNumber.isEmpty() || token.isEmpty()) {
            return QrParseResult.MalformedOrUnsupported(VerificationFailureReason.MALFORMED_QR)
        }
        return QrParseResult.Valid(
            ParsedDeliveryQrPayload(
                version = version,
                orderNumber = orderNumber,
                token = token,
                deliveryId = deliveryId,
                expiresAtMillis = exp
            )
        )
    }

    private fun isValidOpaqueToken(
        token: String,
        normalizedOrderNumber: String,
        deliveryId: String
    ): Boolean {
        if (token.length !in MIN_TOKEN_LENGTH..MAX_TOKEN_LENGTH) return false
        if (!TOKEN_REGEX.matches(token)) return false
        val normalizedToken = normalizeOrderNumber(token)
        if (normalizedToken.equals(normalizedOrderNumber, ignoreCase = true)) return false
        if (token.equals(deliveryId, ignoreCase = true)) return false
        if (token.toSet().size < MIN_DISTINCT_TOKEN_CHARS) return false
        if (isPredictableSequence(token)) return false
        return true
    }

    private fun isPredictableSequence(token: String): Boolean {
        var ascending = 0
        var descending = 0
        for (i in 1 until token.length) {
            val diff = token[i].code - token[i - 1].code
            if (diff == 1) ascending++
            if (diff == -1) descending++
        }
        return ascending >= token.length - 2 || descending >= token.length - 2
    }

    private fun normalizeOrderNumber(raw: String): String =
        raw.trim().removePrefix("#").trim()

    private fun decodeQueryComponent(component: String): String {
        val sb = StringBuilder(component.length)
        var i = 0
        while (i < component.length) {
            val ch = component[i]
            when {
                ch == '+' -> {
                    sb.append(' ')
                    i++
                }
                ch == '%' && i + 2 < component.length -> {
                    val hex = component.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        sb.append(hex.toChar())
                        i += 3
                    } else {
                        sb.append(ch)
                        i++
                    }
                }
                else -> {
                    sb.append(ch)
                    i++
                }
            }
        }
        return sb.toString()
    }

    /**
     * Parses a flat JSON object (`{"key":"value","v":1}`) without Android runtime dependencies
     * so domain parsing executes identically on JVM and device.
     */
    private fun parseFlatJsonObject(raw: String): Map<String, String>? {
        val body = raw.trim()
        if (body.length < 2 || !body.startsWith("{") || !body.endsWith("}")) return null
        val content = body.substring(1, body.length - 1).trim()
        if (content.isEmpty()) return emptyMap()

        val result = mutableMapOf<String, String>()
        var i = 0
        while (i < content.length) {
            while (i < content.length && content[i].isWhitespace()) i++
            if (i >= content.length || content[i] != '"') return null
            val keyEnd = findClosingQuote(content, i + 1) ?: return null
            val key = unescapeJsonString(content.substring(i + 1, keyEnd)) ?: return null
            i = keyEnd + 1

            while (i < content.length && content[i].isWhitespace()) i++
            if (i >= content.length || content[i] != ':') return null
            i++
            while (i < content.length && content[i].isWhitespace()) i++
            if (i >= content.length) return null

            val value: String
            if (content[i] == '"') {
                val valEnd = findClosingQuote(content, i + 1) ?: return null
                value = unescapeJsonString(content.substring(i + 1, valEnd)) ?: return null
                i = valEnd + 1
            } else {
                val start = i
                while (i < content.length && content[i] != ',' && !content[i].isWhitespace()) i++
                value = content.substring(start, i)
                if (value.isEmpty() || value.startsWith("{") || value.startsWith("[")) return null
            }

            result[key] = value
            while (i < content.length && content[i].isWhitespace()) i++
            if (i < content.length) {
                if (content[i] != ',') return null
                i++
            }
        }
        return result
    }

    private fun findClosingQuote(text: String, startIndex: Int): Int? {
        var i = startIndex
        while (i < text.length) {
            val c = text[i]
            if (c == '\\') {
                i += 2
            } else if (c == '"') {
                return i
            } else {
                i++
            }
        }
        return null
    }

    private fun unescapeJsonString(raw: String): String? {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\') {
                if (i + 1 >= raw.length) return null
                when (val next = raw[i + 1]) {
                    '"', '\\', '/' -> sb.append(next)
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    else -> return null
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}

object DeliveryOtpValidator {
    private val OTP_PATTERN = Regex("^[A-Za-z0-9]{4,8}$")

    fun validate(rawInput: String): OtpInputValidation {
        val normalized = rawInput.trim().replace(" ", "").replace("-", "")
        return if (OTP_PATTERN.matches(normalized)) {
            OtpInputValidation.Valid(normalized)
        } else {
            OtpInputValidation.InvalidFormat
        }
    }
}

object VerificationFingerprint {
    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
