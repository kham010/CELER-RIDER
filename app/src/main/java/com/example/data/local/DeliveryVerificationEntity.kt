package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.DeliveryVerificationStatus
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.VerificationFailureReason

@Entity(
    tableName = "delivery_verifications",
    indices = [
        Index(value = ["status"]),
        Index(value = ["updatedAtMillis"])
    ]
)
data class DeliveryVerificationEntity(
    @PrimaryKey val deliveryId: String,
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
)

fun DeliveryVerificationEntity.toDomain(): DeliveryVerificationRecord =
    DeliveryVerificationRecord(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        method = method,
        status = status,
        idempotencyKey = idempotencyKey,
        payloadFingerprint = payloadFingerprint,
        failureReason = failureReason,
        remainingOtpAttempts = remainingOtpAttempts,
        attemptCount = attemptCount,
        exceptionalReason = exceptionalReason,
        exceptionalNote = exceptionalNote,
        serverConfirmationId = serverConfirmationId,
        supportCaseId = supportCaseId,
        requestedAtMillis = requestedAtMillis,
        updatedAtMillis = updatedAtMillis,
        confirmedAtMillis = confirmedAtMillis
    )

fun DeliveryVerificationRecord.toEntity(): DeliveryVerificationEntity =
    DeliveryVerificationEntity(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        method = method,
        status = status,
        idempotencyKey = idempotencyKey,
        payloadFingerprint = payloadFingerprint,
        failureReason = failureReason,
        remainingOtpAttempts = remainingOtpAttempts,
        attemptCount = attemptCount,
        exceptionalReason = exceptionalReason,
        exceptionalNote = exceptionalNote,
        serverConfirmationId = serverConfirmationId,
        supportCaseId = supportCaseId,
        requestedAtMillis = requestedAtMillis,
        updatedAtMillis = updatedAtMillis,
        confirmedAtMillis = confirmedAtMillis
    )
