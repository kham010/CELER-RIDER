package com.example.data.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

/**
 * Authenticated transport for CELER Rider HTTP v1.
 *
 * The host application supplies the current Supabase access token. This transport never
 * stores credentials, follows redirects, or logs location, proof codes, request bodies,
 * response bodies, or authentication headers.
 */
fun interface RiderAccessTokenProvider {
    suspend fun accessToken(): String?
}

sealed interface RiderApiResult<out T> {
    data class Success<T>(val value: T, val statusCode: Int) : RiderApiResult<T>
    data class Failure(
        val statusCode: Int? = null,
        val message: String,
        val retryable: Boolean = false
    ) : RiderApiResult<Nothing>
}

data class RiderLocationUpdate(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double? = null,
    val headingDegrees: Double? = null,
    val speedMetersPerSecond: Double? = null,
    val recordedAtIso: String? = null
)

data class RiderDeliveryVerification(
    val method: Method,
    val code: String,
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val cashCollectedCentimes: Long? = null
) {
    enum class Method { QR, OTP }
}

data class RiderDeliveryException(
    val reason: Reason,
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val note: String? = null,
    val cashCollectedCentimes: Long? = null
) {
    enum class Reason {
        CUSTOMER_UNREACHABLE,
        QR_AND_OTP_UNAVAILABLE,
        CAMERA_OR_DEVICE_ISSUE,
        CUSTOMER_REFUSED_OR_DISPUTE,
        OTHER
    }
}

/**
 * Thin HTTP layer. RiderHttpDispatchGateway maps the dispatch endpoints while preserving
 * server envelopes, verified transitions and integer MAD-centime values.
 */
class RiderApiClient(
    baseUrl: String,
    private val tokenProvider: RiderAccessTokenProvider,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 15_000
) {
    private val baseUrl = baseUrl.trim().trimEnd('/')

    init {
        require(this.baseUrl.startsWith("https://", ignoreCase = true)) {
            "CELER API base URL must use HTTPS."
        }
        require(this.baseUrl.length <= 512 && this.baseUrl.none { it.isWhitespace() }) {
            "CELER API base URL is invalid."
        }
    }

    suspend fun listOffers(limit: Int = 20): RiderApiResult<JSONObject> {
        if (limit !in 1..50) return invalid("Offer page size is invalid.")
        return request("GET", "/v1/rider/offers?limit=$limit")
    }

    suspend fun acceptOffer(offerId: String): RiderApiResult<JSONObject> {
        if (!isUuid(offerId)) return invalid("A server-issued offer UUID is required.")
        return request("POST", "/v1/rider/offers/$offerId/accept", JSONObject())
    }

    suspend fun declineOffer(offerId: String): RiderApiResult<JSONObject> {
        if (!isUuid(offerId)) return invalid("A server-issued offer UUID is required.")
        return request("POST", "/v1/rider/offers/$offerId/decline", JSONObject())
    }

    suspend fun getActiveDelivery(): RiderApiResult<JSONObject> =
        request("GET", "/v1/rider/delivery")

    /** Only arrival confirmations are accepted here; completion must use verifyDelivery. */
    suspend fun confirmArrival(
        deliveryId: String,
        stage: ArrivalStage
    ): RiderApiResult<JSONObject> {
        if (!isUuid(deliveryId)) return invalid("A server-issued delivery UUID is required.")
        val body = JSONObject().put("stage", stage.name)
        return request("POST", "/v1/rider/delivery/$deliveryId/stage", body)
    }

    suspend fun verifyDelivery(
        deliveryId: String,
        input: RiderDeliveryVerification
    ): RiderApiResult<JSONObject> {
        if (!isUuid(deliveryId)) return invalid("A server-issued delivery UUID is required.")
        if (input.code.isBlank() || input.code.length > 512) return invalid("Verification code is invalid.")
        if (input.method == RiderDeliveryVerification.Method.OTP && !Regex("^\\d{6}$").matches(input.code)) {
            return invalid("OTP must contain exactly six digits.")
        }
        if (!isUuid(input.idempotencyKey)) return invalid("Idempotency key must be a UUID.")
        if (input.cashCollectedCentimes != null && input.cashCollectedCentimes !in 0L..9_000_000_000_000_000L) {
            return invalid("Cash collected amount is invalid.")
        }
        val body = JSONObject()
            .put("method", input.method.name)
            .put("code", input.code)
            .put("idempotency_key", input.idempotencyKey)
        input.cashCollectedCentimes?.let { body.put("cash_collected_centimes", it) }
        return request("POST", "/v1/rider/delivery/$deliveryId/verify", body)
    }

    suspend fun reportDeliveryException(
        deliveryId: String,
        input: RiderDeliveryException
    ): RiderApiResult<JSONObject> {
        if (!isUuid(deliveryId)) return invalid("A server-issued delivery UUID is required.")
        if (!isUuid(input.idempotencyKey)) return invalid("Idempotency key must be a UUID.")
        if (input.note != null && input.note.length > 500) return invalid("Exception note is too long.")
        if (input.cashCollectedCentimes != null && input.cashCollectedCentimes !in 0L..9_000_000_000_000_000L) {
            return invalid("Cash collected amount is invalid.")
        }
        val body = JSONObject()
            .put("idempotency_key", input.idempotencyKey)
            .put("reason", input.reason.name)
        input.note?.trim()?.takeIf { it.isNotEmpty() }?.let { body.put("note", it) }
        input.cashCollectedCentimes?.let { body.put("cash_collected_centimes", it) }
        return request("POST", "/v1/rider/delivery/$deliveryId/exception", body)
    }

    suspend fun getVerificationAttempt(
        deliveryId: String,
        idempotencyKey: String
    ): RiderApiResult<JSONObject> {
        if (!isUuid(deliveryId) || !isUuid(idempotencyKey)) {
            return invalid("Delivery and idempotency UUIDs are required.")
        }
        return request(
            "GET",
            "/v1/rider/delivery/$deliveryId/verification?idempotency_key=$idempotencyKey"
        )
    }

    suspend fun getDeliveryResolution(deliveryId: String): RiderApiResult<JSONObject> {
        if (!isUuid(deliveryId)) return invalid("A server-issued delivery UUID is required.")
        return request("GET", "/v1/rider/delivery/$deliveryId/resolution")
    }

    suspend fun updateLocation(input: RiderLocationUpdate): RiderApiResult<JSONObject> {
        if (!validCoordinates(input.latitude, input.longitude)) return invalid("Location coordinates are invalid.")
        if (input.accuracyMeters != null && (!input.accuracyMeters.isFinite() || input.accuracyMeters !in 0.0..1000.0)) {
            return invalid("Location accuracy is out of range.")
        }
        if (input.headingDegrees != null && (!input.headingDegrees.isFinite() || input.headingDegrees !in 0.0..359.999)) {
            return invalid("Location heading is out of range.")
        }
        if (input.speedMetersPerSecond != null && (!input.speedMetersPerSecond.isFinite() || input.speedMetersPerSecond !in 0.0..100.0)) {
            return invalid("Location speed is out of range.")
        }
        if (input.recordedAtIso != null && !ISO_INSTANT_PATTERN.matches(input.recordedAtIso)) {
            return invalid("Location timestamp must be an ISO-8601 instant.")
        }
        val body = JSONObject()
            .put("latitude", input.latitude)
            .put("longitude", input.longitude)
        input.accuracyMeters?.let { body.put("accuracy_m", it) }
        input.headingDegrees?.let { body.put("heading_deg", it) }
        input.speedMetersPerSecond?.let { body.put("speed_mps", it) }
        input.recordedAtIso?.let { body.put("recorded_at", it) }
        return request("POST", "/v1/rider/location", body)
    }

    private suspend fun request(
        method: String,
        path: String,
        body: JSONObject? = null
    ): RiderApiResult<JSONObject> = withContext(Dispatchers.IO) {
        val token = try {
            tokenProvider.accessToken()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 8192 }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return@withContext RiderApiResult.Failure(
            statusCode = 401,
            message = "A valid signed-in rider session is required."
        )

        var connection: HttpsURLConnection? = null
        try {
            connection = (URL("$baseUrl$path").openConnection() as? HttpsURLConnection)
                ?: return@withContext RiderApiResult.Failure(message = "Secure connection unavailable.")
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs.coerceIn(1_000, 30_000)
            connection.readTimeout = readTimeoutMs.coerceIn(1_000, 30_000)
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Cache-Control", "no-store")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.use { readBounded(it, MAX_RESPONSE_BYTES) }.orEmpty()
            val json = if (raw.isBlank() || raw.trim() == "null") JSONObject() else runCatching { JSONObject(raw) }.getOrNull()
            if (status in 200..299) {
                if (json == null) RiderApiResult.Failure(status, "The server returned an invalid response.")
                else RiderApiResult.Success(json, status)
            } else {
                val message = json?.optJSONObject("error")?.optString("message")
                    ?.takeIf { !it.isNullOrBlank() }
                    ?: "CELER API request failed ($status)."
                RiderApiResult.Failure(status, message, status == 408 || status == 429 || status >= 500)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            RiderApiResult.Failure(
                message = "Unable to reach CELER. Check the connection and try again.",
                retryable = true
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun invalid(message: String) = RiderApiResult.Failure(message = message)

    private fun isUuid(value: String): Boolean = UUID_PATTERN.matches(value)

    private fun validCoordinates(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0

    private fun readBounded(input: InputStream, maxBytes: Int): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) continue
            if (count > maxBytes - total) throw IllegalStateException("API response exceeds size limit.")
            output.write(buffer, 0, count)
            total += count
        }
        return output.toString(Charsets.UTF_8.name())
    }

    enum class ArrivalStage { ARRIVED_AT_PICKUP, ARRIVED_AT_DROPOFF }

    companion object {
        private const val MAX_RESPONSE_BYTES = 1_048_576
        private val UUID_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")
        private val ISO_INSTANT_PATTERN = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{1,9})?(?:Z|[+-]\d{2}:\d{2})$""")
    }
}
