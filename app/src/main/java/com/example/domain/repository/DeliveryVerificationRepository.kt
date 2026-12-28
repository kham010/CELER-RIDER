package com.example.domain.repository

import com.example.data.model.CompletedDelivery
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.VerificationFailureReason
import kotlinx.coroutines.flow.Flow

sealed interface DeliveryVerificationActionResult {
    data class Verified(
        val completedDelivery: CompletedDelivery,
        val record: DeliveryVerificationRecord
    ) : DeliveryVerificationActionResult

    data class PendingConfirmation(
        val record: DeliveryVerificationRecord,
        val isOffline: Boolean
    ) : DeliveryVerificationActionResult

    data class PendingAttemptConflict(
        val pendingRecord: DeliveryVerificationRecord
    ) : DeliveryVerificationActionResult

    data class Rejected(
        val record: DeliveryVerificationRecord,
        val reason: VerificationFailureReason,
        val remainingOtpAttempts: Int? = null
    ) : DeliveryVerificationActionResult

    data class DuplicateIgnored(
        val existingRecord: DeliveryVerificationRecord
    ) : DeliveryVerificationActionResult

    data class ExceptionalRecorded(
        val outboxRecord: ExceptionalDeliveryOutboxRecord,
        val preservedVerification: DeliveryVerificationRecord? = null
    ) : DeliveryVerificationActionResult

    data class ServerOutcomeConflict(
        val verificationRecord: DeliveryVerificationRecord,
        val outboxRecord: ExceptionalDeliveryOutboxRecord
    ) : DeliveryVerificationActionResult

    data object NoActiveDelivery : DeliveryVerificationActionResult
    data object InvalidDeliveryStage : DeliveryVerificationActionResult
    data object InvalidInputFormat : DeliveryVerificationActionResult
}

interface DeliveryVerificationRepository {
    fun observeVerificationForDelivery(deliveryId: String): Flow<DeliveryVerificationRecord?>

    fun observePendingExceptionalOutbox(): Flow<List<ExceptionalDeliveryOutboxRecord>>

    fun observeExceptionalOutboxForDelivery(deliveryId: String): Flow<ExceptionalDeliveryOutboxRecord?>

    suspend fun getVerificationForDelivery(deliveryId: String): DeliveryVerificationRecord?

    suspend fun submitQrVerification(
        deliveryId: String,
        rawQrPayload: String
    ): DeliveryVerificationActionResult

    suspend fun submitOtpVerification(
        deliveryId: String,
        otpCode: String
    ): DeliveryVerificationActionResult

    suspend fun retryPendingVerification(deliveryId: String): DeliveryVerificationActionResult

    /**
     * Safely cancels a locally failed, guaranteed-offline (`NETWORK_UNAVAILABLE`) pending
     * verification attempt so the Rider can retry or switch between QR and OTP without
     * losing attempt/lockout counters or overwriting an in-flight server-ambiguous request.
     */
    suspend fun cancelOfflinePendingAttempt(deliveryId: String): DeliveryVerificationActionResult?

    suspend fun reportExceptionalDelivery(
        deliveryId: String,
        reason: ExceptionalDeliveryReason,
        note: String?
    ): DeliveryVerificationActionResult

    suspend fun retryPendingExceptionalReports(): List<DeliveryVerificationActionResult>

    suspend fun retryExceptionalOutboxForDelivery(deliveryId: String): DeliveryVerificationActionResult?

    /** Applies only a terminal outcome explicitly confirmed by the server. */
    suspend fun reconcileExceptionalResolution(deliveryId: String): Boolean = false
}
