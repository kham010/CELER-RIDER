package com.example.data.mock

import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.VerificationGatewayOutcome
import java.util.concurrent.ConcurrentHashMap

/**
 * Deterministic in-memory gateway for repository unit tests only.
 *
 * This fixture is intentionally located under src/test: it is never packaged in the Rider app
 * and must not be used as a production verification or delivery authority.
 */
internal class NonProductionLocalVerificationGateway(
    private val clock: () -> Long = { System.currentTimeMillis() },
    @Volatile var isOnline: Boolean = true,
    private val simulatePendingOnServer: Boolean = false,
    private val maxOtpAttempts: Int = 5
) : DeliveryVerificationGateway {

    private val validQrTokens = ConcurrentHashMap<String, String>()
    private val expiredQrTokens = ConcurrentHashMap.newKeySet<String>()
    private val usedQrTokens = ConcurrentHashMap.newKeySet<String>()
    private val validOtps = ConcurrentHashMap<String, String>()
    private val expiredOtps = ConcurrentHashMap.newKeySet<String>()
    private val otpFailures = ConcurrentHashMap<String, Int>()
    private val resolvedAttempts = ConcurrentHashMap<String, VerificationGatewayOutcome>()

    @Volatile var qrVerifyCallCount: Int = 0
        private set
    @Volatile var otpVerifyCallCount: Int = 0
        private set
    @Volatile var exceptionalCallCount: Int = 0
        private set
    @Volatile var lastObservedIdempotencyKey: String? = null
        private set

    init {
        require(maxOtpAttempts > 0)
    }

    fun registerValidQrToken(orderNumber: String, token: String) {
        validQrTokens[orderNumber.normalized()] = token
    }

    fun markQrTokenExpired(token: String) {
        expiredQrTokens += token
    }

    fun markQrTokenUsed(token: String) {
        usedQrTokens += token
    }

    fun registerValidOtp(orderNumber: String, otp: String) {
        validOtps[orderNumber.normalized()] = otp
    }

    fun markOtpExpired(orderNumber: String) {
        expiredOtps += orderNumber.normalized()
    }

    fun resolvePendingConfirmation(
        idempotencyKey: String,
        outcome: VerificationGatewayOutcome
    ) {
        resolvedAttempts[idempotencyKey] = outcome
    }

    override suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome {
        qrVerifyCallCount += 1
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline) return VerificationGatewayOutcome.NetworkError(isOffline = true)
        if (expiredQrTokens.contains(request.parsedToken)) return VerificationGatewayOutcome.TokenExpired
        if (usedQrTokens.contains(request.parsedToken)) return VerificationGatewayOutcome.TokenAlreadyUsed
        val expected = validQrTokens[request.orderNumber.normalized()]
        if (expected == null || expected != request.parsedToken) {
            return VerificationGatewayOutcome.InvalidOrMalformedToken
        }
        if (simulatePendingOnServer) return VerificationGatewayOutcome.PendingOnServer()
        usedQrTokens += request.parsedToken
        return VerificationGatewayOutcome.Verified(
            serverConfirmationId = "mock_verified_${request.idempotencyKey}",
            confirmedAtMillis = clock()
        )
    }

    override suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome {
        otpVerifyCallCount += 1
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline) return VerificationGatewayOutcome.NetworkError(isOffline = true)
        val order = request.orderNumber.normalized()
        if (expiredOtps.contains(order)) return VerificationGatewayOutcome.OtpExpired
        val expected = validOtps[order]
        if (expected == null || expected != request.otpCode) {
            val failures = otpFailures.merge(order, 1, Int::plus) ?: 1
            val remaining = (maxOtpAttempts - failures).coerceAtLeast(0)
            return if (remaining == 0) VerificationGatewayOutcome.OtpAttemptsExceeded
            else VerificationGatewayOutcome.InvalidOtp(remaining)
        }
        return VerificationGatewayOutcome.Verified(
            serverConfirmationId = "mock_verified_${request.idempotencyKey}",
            confirmedAtMillis = clock()
        )
    }

    override suspend fun checkVerificationStatus(
        request: PendingVerificationCheckRequest
    ): VerificationGatewayOutcome {
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline) return VerificationGatewayOutcome.NetworkError(isOffline = true)
        return resolvedAttempts[request.idempotencyKey]
            ?: VerificationGatewayOutcome.PendingOnServer()
    }

    override suspend fun reportExceptionalDelivery(
        request: ExceptionalDeliveryRequest
    ): VerificationGatewayOutcome {
        exceptionalCallCount += 1
        lastObservedIdempotencyKey = request.idempotencyKey
        if (!isOnline) return VerificationGatewayOutcome.NetworkError(isOffline = true)
        return VerificationGatewayOutcome.ExceptionalEscalationRecorded(
            supportCaseId = "mock_case_${request.deliveryId}",
            recordedAtMillis = clock()
        )
    }

    private fun String.normalized(): String = trim().removePrefix("#").trim().uppercase()
}
