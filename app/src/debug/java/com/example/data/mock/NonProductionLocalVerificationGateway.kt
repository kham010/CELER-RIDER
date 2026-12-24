package com.example.data.mock

import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.VerificationGatewayOutcome

/**
 * NON-PRODUCTION LOCAL MOCK FOR DEBUG UI & AUTOMATED TESTING ONLY.
 *
 * Placed strictly under `src/debug/` so release builds cannot compile,
 * instantiate, or ship this class.
 */
class NonProductionLocalVerificationGateway(
    private val clock: () -> Long = { System.currentTimeMillis() },
    var isOnline: Boolean = true,
    var simulateNetworkFailure: Boolean = false,
    var simulatePendingOnServer: Boolean = false,
    var maxOtpAttempts: Int = 3
) : DeliveryVerificationGateway {

    private val expectedQrTokensByOrder = mutableMapOf<String, String>()
    private val expectedOtpsByOrder = mutableMapOf<String, String>()
    private val expiredTokens = mutableSetOf<String>()
    private val usedTokens = mutableSetOf<String>()
    private val expiredOtpOrders = mutableSetOf<String>()
    private val otpAttemptsByOrder = mutableMapOf<String, Int>()
    private val pendingConfirmations = mutableMapOf<String, VerificationGatewayOutcome>()

    var qrVerifyCallCount: Int = 0
        private set
    var otpVerifyCallCount: Int = 0
        private set
    var statusCheckCallCount: Int = 0
        private set
    var exceptionalCallCount: Int = 0
        private set
    var lastObservedIdempotencyKey: String? = null
        private set

    fun registerValidQrToken(orderNumber: String, token: String) {
        expectedQrTokensByOrder[normalizeOrder(orderNumber)] = token
    }

    fun markQrTokenExpired(token: String) {
        expiredTokens += token
    }

    fun markQrTokenUsed(token: String) {
        usedTokens += token
    }

    fun registerValidOtp(orderNumber: String, otp: String) {
        expectedOtpsByOrder[normalizeOrder(orderNumber)] = otp
    }

    fun markOtpExpired(orderNumber: String) {
        expiredOtpOrders += normalizeOrder(orderNumber)
    }

    fun resolvePendingConfirmation(idempotencyKey: String, outcome: VerificationGatewayOutcome) {
        pendingConfirmations[idempotencyKey] = outcome
    }

    override suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome {
        qrVerifyCallCount++
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline || simulateNetworkFailure) {
            return VerificationGatewayOutcome.NetworkError(isOffline = !isOnline, retryable = true)
        }
        if (simulatePendingOnServer) {
            return VerificationGatewayOutcome.PendingOnServer("Awaiting confirmation")
        }

        val orderKey = normalizeOrder(request.orderNumber)
        if (request.parsedToken in expiredTokens) {
            return VerificationGatewayOutcome.TokenExpired
        }
        if (request.parsedToken in usedTokens) {
            return VerificationGatewayOutcome.TokenAlreadyUsed
        }
        val expected = expectedQrTokensByOrder[orderKey]
        if (expected != null && expected != request.parsedToken) {
            val belongsToAnotherOrder = expectedQrTokensByOrder.entries
                .any { it.key != orderKey && it.value == request.parsedToken }
            return if (belongsToAnotherOrder) {
                VerificationGatewayOutcome.WrongOrder
            } else {
                VerificationGatewayOutcome.InvalidOrMalformedToken
            }
        }
        if (expected == null) {
            return VerificationGatewayOutcome.InvalidOrMalformedToken
        }

        usedTokens += request.parsedToken
        return VerificationGatewayOutcome.Verified(
            serverConfirmationId = "mock_srv_${request.deliveryId}",
            confirmedAtMillis = clock()
        )
    }

    override suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome {
        otpVerifyCallCount++
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline || simulateNetworkFailure) {
            return VerificationGatewayOutcome.NetworkError(isOffline = !isOnline, retryable = true)
        }
        if (simulatePendingOnServer) {
            return VerificationGatewayOutcome.PendingOnServer("Awaiting confirmation")
        }

        val orderKey = normalizeOrder(request.orderNumber)
        if (orderKey in expiredOtpOrders) {
            return VerificationGatewayOutcome.OtpExpired
        }
        val currentAttempts = otpAttemptsByOrder[orderKey] ?: 0
        if (currentAttempts >= maxOtpAttempts) {
            return VerificationGatewayOutcome.OtpAttemptsExceeded
        }

        val expected = expectedOtpsByOrder[orderKey]
        if (expected == null || expected != request.otpCode) {
            val nextAttempts = currentAttempts + 1
            otpAttemptsByOrder[orderKey] = nextAttempts
            val remaining = (maxOtpAttempts - nextAttempts).coerceAtLeast(0)
            return if (remaining == 0) {
                VerificationGatewayOutcome.OtpAttemptsExceeded
            } else {
                VerificationGatewayOutcome.InvalidOtp(remainingAttempts = remaining)
            }
        }

        return VerificationGatewayOutcome.Verified(
            serverConfirmationId = "mock_otp_${request.deliveryId}",
            confirmedAtMillis = clock()
        )
    }

    override suspend fun checkVerificationStatus(
        request: PendingVerificationCheckRequest
    ): VerificationGatewayOutcome {
        statusCheckCallCount++
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline || simulateNetworkFailure) {
            return VerificationGatewayOutcome.NetworkError(isOffline = !isOnline, retryable = true)
        }
        return pendingConfirmations[request.idempotencyKey]
            ?: VerificationGatewayOutcome.PendingOnServer("Still pending")
    }

    override suspend fun reportExceptionalDelivery(
        request: ExceptionalDeliveryRequest
    ): VerificationGatewayOutcome {
        exceptionalCallCount++
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline || simulateNetworkFailure) {
            return VerificationGatewayOutcome.NetworkError(isOffline = !isOnline, retryable = true)
        }
        return VerificationGatewayOutcome.ExceptionalEscalationRecorded(
            supportCaseId = "mock_case_${request.deliveryId}",
            recordedAtMillis = clock()
        )
    }

    private fun normalizeOrder(raw: String): String = raw.trim().removePrefix("#").uppercase()
}
