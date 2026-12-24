package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.VerificationFailureReason

@Entity(
    tableName = "exceptional_delivery_outbox",
    indices = [
        Index(value = ["idempotencyKey"], unique = true),
        Index(value = ["syncStatus"]),
        Index(value = ["lastAttemptAtMillis"])
    ]
)
data class ExceptionalDeliveryOutboxEntity(
    @PrimaryKey val deliveryId: String,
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
)

fun ExceptionalDeliveryOutboxEntity.toDomain(): ExceptionalDeliveryOutboxRecord =
    ExceptionalDeliveryOutboxRecord(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        idempotencyKey = idempotencyKey,
        reason = reason,
        sanitizedNote = sanitizedNote,
        syncStatus = syncStatus,
        attemptCount = attemptCount,
        supportCaseId = supportCaseId,
        lastFailureReason = lastFailureReason,
        createdAtMillis = createdAtMillis,
        lastAttemptAtMillis = lastAttemptAtMillis,
        syncedAtMillis = syncedAtMillis
    )

fun ExceptionalDeliveryOutboxRecord.toEntity(): ExceptionalDeliveryOutboxEntity =
    ExceptionalDeliveryOutboxEntity(
        deliveryId = deliveryId,
        orderNumber = orderNumber,
        idempotencyKey = idempotencyKey,
        reason = reason,
        sanitizedNote = sanitizedNote,
        syncStatus = syncStatus,
        attemptCount = attemptCount,
        supportCaseId = supportCaseId,
        lastFailureReason = lastFailureReason,
        createdAtMillis = createdAtMillis,
        lastAttemptAtMillis = lastAttemptAtMillis,
        syncedAtMillis = syncedAtMillis
    )
