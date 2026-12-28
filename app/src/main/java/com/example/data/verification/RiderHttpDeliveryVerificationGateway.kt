package com.example.data.verification

import com.example.data.network.RiderApiClient
import com.example.data.network.RiderApiResult
import com.example.data.network.RiderDeliveryException
import com.example.data.network.RiderDeliveryVerification
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalResolutionOutcome
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.VerificationGatewayOutcome
import org.json.JSONObject

/**
 * Server-authoritative QR/OTP and exception gateway.
 * It never persists or logs proof codes; unresolved outcomes remain pending locally.
 */
class RiderHttpDeliveryVerificationGateway(
    private val api: RiderApiClient,
    private val isOnlineProvider: () -> Boolean,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : DeliveryVerificationGateway {

    override suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome =
        when (val result = api.verifyDelivery(
            request.deliveryId,
            RiderDeliveryVerification(
                method = RiderDeliveryVerification.Method.QR,
                code = request.parsedToken,
                idempotencyKey = request.idempotencyKey,
                cashCollectedCentimes = request.cashCollectedCentimes
            )
        )) {
            is RiderApiResult.Failure -> result.toNetworkOutcome()
            is RiderApiResult.Success -> result.value.toVerificationOutcome(DeliveryVerificationMethod.QR)
        }

    override suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome =
        when (val result = api.verifyDelivery(
            request.deliveryId,
            RiderDeliveryVerification(
                method = RiderDeliveryVerification.Method.OTP,
                code = request.otpCode,
                idempotencyKey = request.idempotencyKey,
                cashCollectedCentimes = request.cashCollectedCentimes
            )
        )) {
            is RiderApiResult.Failure -> result.toNetworkOutcome()
            is RiderApiResult.Success -> result.value.toVerificationOutcome(DeliveryVerificationMethod.OTP)
        }

    override suspend fun checkVerificationStatus(
        request: PendingVerificationCheckRequest
    ): VerificationGatewayOutcome =
        when (val result = api.getVerificationAttempt(request.deliveryId, request.idempotencyKey)) {
            is RiderApiResult.Failure -> result.toNetworkOutcome()
            is RiderApiResult.Success -> result.value.toVerificationOutcome(request.method)
        }

    override suspend fun getExceptionalResolution(deliveryId: String): ExceptionalResolutionOutcome =
        when (val result = api.getDeliveryResolution(deliveryId)) {
            is RiderApiResult.Failure -> ExceptionalResolutionOutcome.Pending
            is RiderApiResult.Success -> {
                val caseStatus = result.value.optString("caseStatus")
                val stage = result.value.optString("deliveryStage")
                val serverNow = result.value.optLong("serverNowMillis", 0L)
                when (caseStatus) {
                    "RESOLVED_DELIVERED" -> if (stage == "DELIVERED" && serverNow > 0L) {
                        ExceptionalResolutionOutcome.Resolved(stage, serverNow)
                    } else ExceptionalResolutionOutcome.Pending
                    "RESOLVED_CANCELLED" -> if (stage == "CANCELLED" && serverNow > 0L) {
                        ExceptionalResolutionOutcome.Resolved(stage, serverNow)
                    } else ExceptionalResolutionOutcome.Pending
                    else -> ExceptionalResolutionOutcome.Pending
                }
            }
        }

    override suspend fun reportExceptionalDelivery(
        request: ExceptionalDeliveryRequest
    ): VerificationGatewayOutcome {
        val apiReason = when (request.reason) {
            ExceptionalDeliveryReason.CUSTOMER_UNREACHABLE -> RiderDeliveryException.Reason.CUSTOMER_UNREACHABLE
            ExceptionalDeliveryReason.QR_AND_OTP_UNAVAILABLE -> RiderDeliveryException.Reason.QR_AND_OTP_UNAVAILABLE
            ExceptionalDeliveryReason.CAMERA_OR_DEVICE_ISSUE -> RiderDeliveryException.Reason.CAMERA_OR_DEVICE_ISSUE
            ExceptionalDeliveryReason.CUSTOMER_REFUSED_OR_DISPUTE -> RiderDeliveryException.Reason.CUSTOMER_REFUSED_OR_DISPUTE
            ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE -> RiderDeliveryException.Reason.OTHER
            ExceptionalDeliveryReason.OTHER -> RiderDeliveryException.Reason.OTHER
        }
        val note = if (request.reason == ExceptionalDeliveryReason.CONNECTIVITY_UNAVAILABLE) {
            listOfNotNull("Connectivity unavailable", request.note).joinToString(": ")
        } else request.note

        return when (val result = api.reportDeliveryException(
            request.deliveryId,
            RiderDeliveryException(
                reason = apiReason,
                idempotencyKey = request.idempotencyKey,
                note = note,
                cashCollectedCentimes = request.cashCollectedCentimes
            )
        )) {
            is RiderApiResult.Failure -> result.toNetworkOutcome()
            is RiderApiResult.Success -> {
                val status = result.value.optString("status")
                val caseId = result.value.optString("supportCaseId").takeIf { it.isNotBlank() && it != "null" }
                if (status == "RECEIVED" && caseId != null) {
                    VerificationGatewayOutcome.ExceptionalEscalationRecorded(caseId, request.reportedAtMillis)
                } else {
                    VerificationGatewayOutcome.PendingOnServer(
                        result.value.optString("reason").takeIf { it.isNotBlank() }
                            ?: "The exception requires server resolution."
                    )
                }
            }
        }
    }

    private fun JSONObject.toVerificationOutcome(
        method: DeliveryVerificationMethod
    ): VerificationGatewayOutcome {
        val status = optString("status")
        if (status == "VERIFIED") {
            val confirmationId = optString("serverConfirmationId")
                .takeIf { it.isNotBlank() && it != "null" }
                ?: return VerificationGatewayOutcome.PendingOnServer("Missing server confirmation.")
            val confirmedAt = optLong("deliveredAtMillis", optLong("serverNowMillis", clock()))
            return VerificationGatewayOutcome.Verified(confirmationId, confirmedAt)
        }
        if (status == "NOT_RECEIVED") return VerificationGatewayOutcome.AttemptNotReceived
        if (status != "REJECTED") {
            return VerificationGatewayOutcome.PendingOnServer(status.takeIf { it.isNotBlank() })
        }

        val reason = optString("reason")
        val remaining = if (has("remainingAttempts") && !isNull("remainingAttempts")) {
            optInt("remainingAttempts").coerceAtLeast(0)
        } else null
        return when (reason) {
            "INVALID_CODE" -> if (method == DeliveryVerificationMethod.OTP) {
                VerificationGatewayOutcome.InvalidOtp(remaining)
            } else VerificationGatewayOutcome.InvalidOrMalformedToken
            "EXPIRED_CODE" -> if (method == DeliveryVerificationMethod.OTP) {
                VerificationGatewayOutcome.OtpExpired
            } else VerificationGatewayOutcome.TokenExpired
            "ALREADY_USED" -> VerificationGatewayOutcome.TokenAlreadyUsed
            "ATTEMPTS_EXCEEDED" -> if (method == DeliveryVerificationMethod.OTP) {
                VerificationGatewayOutcome.OtpAttemptsExceeded
            } else VerificationGatewayOutcome.InvalidOrMalformedToken
            "WRONG_ORDER" -> VerificationGatewayOutcome.WrongOrder
            else -> VerificationGatewayOutcome.PendingOnServer(reason.ifBlank { "Verification was rejected." })
        }
    }

    private fun RiderApiResult.Failure.toNetworkOutcome(): VerificationGatewayOutcome =
        VerificationGatewayOutcome.NetworkError(
            isOffline = !isOnlineProvider(),
            retryable = retryable || statusCode == null || statusCode >= 500
        )
}
