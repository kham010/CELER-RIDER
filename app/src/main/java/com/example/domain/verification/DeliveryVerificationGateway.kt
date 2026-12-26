package com.example.domain.verification

/**
 * Backend verification gateway contract for Customer QR and fallback OTP delivery confirmation.
 *
 * Security & offline rules:
 * - Rider app never treats local parsing or local mocks as authoritative delivery proof.
 * - Callers must supply a stable [idempotencyKey] per attempt so network retries are safe.
 * - Implementations must NEVER log raw OTP codes or raw QR tokens.
 */
data class QrVerificationRequest(
    val deliveryId: String,
    val orderNumber: String,
    val parsedToken: String,
    val idempotencyKey: String,
    val requestedAtMillis: Long,
    val cashCollectedCentimes: Long? = null
)

data class OtpVerificationRequest(
    val deliveryId: String,
    val orderNumber: String,
    val otpCode: String,
    val idempotencyKey: String,
    val requestedAtMillis: Long,
    val cashCollectedCentimes: Long? = null
)

data class PendingVerificationCheckRequest(
    val deliveryId: String,
    val orderNumber: String,
    val idempotencyKey: String,
    val method: DeliveryVerificationMethod
)

data class ExceptionalDeliveryRequest(
    val deliveryId: String,
    val orderNumber: String,
    val reason: ExceptionalDeliveryReason,
    val note: String?,
    val idempotencyKey: String,
    val reportedAtMillis: Long,
    val cashCollectedCentimes: Long? = null
)

sealed interface ExceptionalResolutionOutcome {
    data class Resolved(val deliveryStage: String, val serverNowMillis: Long) : ExceptionalResolutionOutcome
    data object Pending : ExceptionalResolutionOutcome
}

sealed interface VerificationGatewayOutcome {
    data class Verified(
        val serverConfirmationId: String,
        val confirmedAtMillis: Long
    ) : VerificationGatewayOutcome

    data object InvalidOrMalformedToken : VerificationGatewayOutcome
    data object WrongOrder : VerificationGatewayOutcome
    data object TokenExpired : VerificationGatewayOutcome
    data object TokenAlreadyUsed : VerificationGatewayOutcome
    data class InvalidOtp(val remainingAttempts: Int? = null) : VerificationGatewayOutcome
    data object OtpExpired : VerificationGatewayOutcome
    data object OtpAttemptsExceeded : VerificationGatewayOutcome
    data object AttemptNotReceived : VerificationGatewayOutcome
    data class PendingOnServer(val message: String? = null) : VerificationGatewayOutcome
    data class NetworkError(
        val isOffline: Boolean,
        val retryable: Boolean = true
    ) : VerificationGatewayOutcome

    data class ExceptionalEscalationRecorded(
        val supportCaseId: String,
        val recordedAtMillis: Long
    ) : VerificationGatewayOutcome
}

interface DeliveryVerificationGateway {
    suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome
    suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome
    suspend fun checkVerificationStatus(
        request: PendingVerificationCheckRequest
    ): VerificationGatewayOutcome

    suspend fun reportExceptionalDelivery(
        request: ExceptionalDeliveryRequest
    ): VerificationGatewayOutcome

    suspend fun getExceptionalResolution(deliveryId: String): ExceptionalResolutionOutcome =
        ExceptionalResolutionOutcome.Pending
}

/**
 * Default non-backend placeholder used in Rider until the live verification API is wired.
 * Always reports [VerificationGatewayOutcome.NetworkError] so the Rider app never silently
 * bypasses server acknowledgement or falsely marks an order as DELIVERED.
 */
class UnwiredBackendVerificationGateway(
    private val isOnlineProvider: () -> Boolean
) : DeliveryVerificationGateway {
    override suspend fun verifyQr(request: QrVerificationRequest): VerificationGatewayOutcome =
        VerificationGatewayOutcome.NetworkError(
            isOffline = !isOnlineProvider(),
            retryable = true
        )

    override suspend fun verifyOtp(request: OtpVerificationRequest): VerificationGatewayOutcome =
        VerificationGatewayOutcome.NetworkError(
            isOffline = !isOnlineProvider(),
            retryable = true
        )

    override suspend fun checkVerificationStatus(
        request: PendingVerificationCheckRequest
    ): VerificationGatewayOutcome = VerificationGatewayOutcome.NetworkError(
        isOffline = !isOnlineProvider(),
        retryable = true
    )

    override suspend fun getExceptionalResolution(deliveryId: String): ExceptionalResolutionOutcome =
        ExceptionalResolutionOutcome.Pending

    override suspend fun reportExceptionalDelivery(
        request: ExceptionalDeliveryRequest
    ): VerificationGatewayOutcome = VerificationGatewayOutcome.NetworkError(
        isOffline = !isOnlineProvider(),
        retryable = true
    )
}
