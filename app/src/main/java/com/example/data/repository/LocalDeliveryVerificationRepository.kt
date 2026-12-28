package com.example.data.repository

import androidx.room.withTransaction
import com.example.data.local.DeliveryVerificationDao
import com.example.data.local.ExceptionalDeliveryOutboxDao
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryDao
import com.example.data.local.toActiveDelivery
import com.example.data.local.toCompletedDelivery
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.model.DeliveryStage
import com.example.domain.DeliveryLifecycleEngine
import com.example.domain.TransitionResult
import com.example.domain.repository.DeliveryVerificationActionResult
import com.example.domain.repository.DeliveryVerificationRepository
import com.example.domain.verification.DeliveryOtpValidator
import com.example.domain.verification.DeliveryQrPayloadParser
import com.example.domain.verification.DeliveryVerificationGateway
import com.example.domain.verification.DeliveryVerificationMethod
import com.example.domain.verification.DeliveryVerificationRecord
import com.example.domain.verification.DeliveryVerificationStatus
import com.example.domain.verification.ExceptionalDeliveryOutboxRecord
import com.example.domain.verification.ExceptionalDeliveryReason
import com.example.domain.verification.ExceptionalDeliveryRequest
import com.example.domain.verification.ExceptionalResolutionOutcome
import com.example.domain.verification.ExceptionalOutboxSyncStatus
import com.example.domain.verification.OtpInputValidation
import com.example.domain.verification.OtpVerificationRequest
import com.example.domain.verification.PendingVerificationCheckRequest
import com.example.domain.verification.QrParseResult
import com.example.domain.verification.QrVerificationRequest
import com.example.domain.verification.VerificationFailureReason
import com.example.domain.verification.VerificationFingerprint
import com.example.domain.verification.VerificationGatewayOutcome
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LocalDeliveryVerificationRepository(
    private val database: RiderDatabase,
    private val deliveryDao: RiderDeliveryDao = database.riderDeliveryDao(),
    private val verificationDao: DeliveryVerificationDao = database.deliveryVerificationDao(),
    private val outboxDao: ExceptionalDeliveryOutboxDao = database.exceptionalDeliveryOutboxDao(),
    private val gateway: DeliveryVerificationGateway,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idempotencyKeyGenerator: () -> String = { "ver_${UUID.randomUUID()}" },
    private val onOutboxPendingSync: (() -> Unit)? = null
) : DeliveryVerificationRepository {

    private val deliveryMutexes = ConcurrentHashMap<String, Mutex>()

    private suspend inline fun <T> withDeliveryLock(
        deliveryId: String,
        crossinline block: suspend () -> T
    ): T {
        val mutex = deliveryMutexes.computeIfAbsent(deliveryId) { Mutex() }
        return mutex.withLock { block() }
    }

    override fun observeVerificationForDelivery(deliveryId: String): Flow<DeliveryVerificationRecord?> =
        verificationDao.observeByDeliveryId(deliveryId).map { it?.toDomain() }

    override fun observePendingExceptionalOutbox(): Flow<List<ExceptionalDeliveryOutboxRecord>> =
        outboxDao.observePendingOutbox().map { rows -> rows.map { it.toDomain() } }

    override fun observeExceptionalOutboxForDelivery(deliveryId: String): Flow<ExceptionalDeliveryOutboxRecord?> =
        outboxDao.observeByDeliveryId(deliveryId).map { it?.toDomain() }

    override suspend fun getVerificationForDelivery(deliveryId: String): DeliveryVerificationRecord? =
        verificationDao.getByDeliveryId(deliveryId)?.toDomain()

    override suspend fun submitQrVerification(
        deliveryId: String,
        rawQrPayload: String
    ): DeliveryVerificationActionResult = withDeliveryLock(deliveryId) {
        val deliveryEntity = deliveryDao.getDeliveryById(deliveryId)
            ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
        val activeDelivery = deliveryEntity.toActiveDelivery()
            ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
        if (activeDelivery.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
            return@withDeliveryLock DeliveryVerificationActionResult.InvalidDeliveryStage
        }

        val existing = verificationDao.getByDeliveryId(deliveryId)?.toDomain()
        val existingOutbox = outboxDao.getByDeliveryId(deliveryId)?.toDomain()
        if (existing != null && existing.isServerConflictPendingResolution) {
            return@withDeliveryLock if (existingOutbox != null) {
                DeliveryVerificationActionResult.ServerOutcomeConflict(existing, existingOutbox)
            } else {
                DeliveryVerificationActionResult.PendingAttemptConflict(existing)
            }
        }
        if (existing != null && (existing.isVerified || existing.isExceptional)) {
            return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(existing)
        }

        // Never overwrite an unresolved PENDING_SERVER_ACK attempt with a new QR or OTP attempt.
        if (existing != null && existing.isPendingServerAck) {
            if (existing.method == DeliveryVerificationMethod.QR) {
                val quickParse = DeliveryQrPayloadParser.parseAndBind(rawQrPayload, activeDelivery)
                if (quickParse is QrParseResult.Valid) {
                    val fingerprint = VerificationFingerprint.sha256Hex(quickParse.payload.token)
                    if (existing.payloadFingerprint == fingerprint) {
                        return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(existing)
                    }
                }
            }
            return@withDeliveryLock DeliveryVerificationActionResult.PendingAttemptConflict(existing)
        }

        if (existingOutbox != null) {
            return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(
                buildOutboxDisplayRecord(existingOutbox)
            )
        }

        val now = clock()
        val parsed = when (val parseResult = DeliveryQrPayloadParser.parseAndBind(rawQrPayload, activeDelivery)) {
            is QrParseResult.Valid -> parseResult.payload
            is QrParseResult.MalformedOrUnsupported -> {
                val rejected = persistRejectedRecord(
                    existing = existing,
                    deliveryId = deliveryId,
                    orderNumber = activeDelivery.orderNumber,
                    method = DeliveryVerificationMethod.QR,
                    reason = parseResult.reason,
                    now = now
                )
                return@withDeliveryLock DeliveryVerificationActionResult.Rejected(rejected, parseResult.reason)
            }
            is QrParseResult.WrongOrder -> {
                val rejected = persistRejectedRecord(
                    existing = existing,
                    deliveryId = deliveryId,
                    orderNumber = activeDelivery.orderNumber,
                    method = DeliveryVerificationMethod.QR,
                    reason = VerificationFailureReason.WRONG_ORDER,
                    now = now
                )
                return@withDeliveryLock DeliveryVerificationActionResult.Rejected(
                    rejected,
                    VerificationFailureReason.WRONG_ORDER
                )
            }
        }

        val fingerprint = VerificationFingerprint.sha256Hex(parsed.token)
        val idempotencyKey = idempotencyKeyGenerator()
        val pendingRecord = DeliveryVerificationRecord(
            deliveryId = deliveryId,
            orderNumber = activeDelivery.orderNumber,
            method = DeliveryVerificationMethod.QR,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = idempotencyKey,
            payloadFingerprint = fingerprint,
            failureReason = null,
            remainingOtpAttempts = existing?.remainingOtpAttempts,
            attemptCount = (existing?.attemptCount ?: 0) + 1,
            requestedAtMillis = now,
            updatedAtMillis = now
        )
        verificationDao.upsert(pendingRecord.toEntity())

        val outcome = safeGatewayCall {
            gateway.verifyQr(
                QrVerificationRequest(
                    deliveryId = deliveryId,
                    orderNumber = activeDelivery.orderNumber,
                    parsedToken = parsed.token,
                    idempotencyKey = idempotencyKey,
                    requestedAtMillis = now,
                    cashCollectedCentimes = activeDelivery.reportedCashCollectedCentimes
                )
            )
        }
        return@withDeliveryLock applyGatewayOutcome(
            deliveryId = deliveryId,
            pendingRecord = pendingRecord,
            outcome = outcome
        )
    }

    override suspend fun submitOtpVerification(
        deliveryId: String,
        otpCode: String
    ): DeliveryVerificationActionResult = withDeliveryLock(deliveryId) {
        val deliveryEntity = deliveryDao.getDeliveryById(deliveryId)
            ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
        val activeDelivery = deliveryEntity.toActiveDelivery()
            ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
        if (activeDelivery.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
            return@withDeliveryLock DeliveryVerificationActionResult.InvalidDeliveryStage
        }

        val existing = verificationDao.getByDeliveryId(deliveryId)?.toDomain()
        val existingOutbox = outboxDao.getByDeliveryId(deliveryId)?.toDomain()
        if (existing != null && existing.isServerConflictPendingResolution) {
            return@withDeliveryLock if (existingOutbox != null) {
                DeliveryVerificationActionResult.ServerOutcomeConflict(existing, existingOutbox)
            } else {
                DeliveryVerificationActionResult.PendingAttemptConflict(existing)
            }
        }
        if (existing != null && (existing.isVerified || existing.isExceptional)) {
            return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(existing)
        }

        // Switching methods or submitting another OTP while an attempt is pending must NOT overwrite it.
        if (existing != null && existing.isPendingServerAck) {
            return@withDeliveryLock DeliveryVerificationActionResult.PendingAttemptConflict(existing)
        }

        if (existingOutbox != null) {
            return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(
                buildOutboxDisplayRecord(existingOutbox)
            )
        }

        val normalizedCode = when (val validation = DeliveryOtpValidator.validate(otpCode)) {
            is OtpInputValidation.Valid -> validation.normalizedCode
            OtpInputValidation.InvalidFormat -> return@withDeliveryLock DeliveryVerificationActionResult.InvalidInputFormat
        }

        val now = clock()
        val idempotencyKey = idempotencyKeyGenerator()
        // Never persist raw OTP or reversible OTP digest on disk.
        val pendingRecord = DeliveryVerificationRecord(
            deliveryId = deliveryId,
            orderNumber = activeDelivery.orderNumber,
            method = DeliveryVerificationMethod.OTP,
            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
            idempotencyKey = idempotencyKey,
            payloadFingerprint = null,
            failureReason = null,
            remainingOtpAttempts = existing?.remainingOtpAttempts,
            attemptCount = (existing?.attemptCount ?: 0) + 1,
            requestedAtMillis = now,
            updatedAtMillis = now
        )
        verificationDao.upsert(pendingRecord.toEntity())

        val outcome = safeGatewayCall {
            gateway.verifyOtp(
                OtpVerificationRequest(
                    deliveryId = deliveryId,
                    orderNumber = activeDelivery.orderNumber,
                    otpCode = normalizedCode,
                    idempotencyKey = idempotencyKey,
                    requestedAtMillis = now,
                    cashCollectedCentimes = activeDelivery.reportedCashCollectedCentimes
                )
            )
        }
        return@withDeliveryLock applyGatewayOutcome(
            deliveryId = deliveryId,
            pendingRecord = pendingRecord,
            outcome = outcome
        )
    }

    override suspend fun retryPendingVerification(deliveryId: String): DeliveryVerificationActionResult =
        withDeliveryLock(deliveryId) {
            val deliveryEntity = deliveryDao.getDeliveryById(deliveryId)
                ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
            val activeDelivery = deliveryEntity.toActiveDelivery()
                ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
            if (activeDelivery.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
                return@withDeliveryLock DeliveryVerificationActionResult.InvalidDeliveryStage
            }

            val existing = verificationDao.getByDeliveryId(deliveryId)?.toDomain()
                ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
            if (existing.isServerConflictPendingResolution) {
                val existingOutbox = outboxDao.getByDeliveryId(deliveryId)?.toDomain()
                return@withDeliveryLock if (existingOutbox != null) {
                    DeliveryVerificationActionResult.ServerOutcomeConflict(existing, existingOutbox)
                } else {
                    DeliveryVerificationActionResult.PendingAttemptConflict(existing)
                }
            }
            if (existing.isVerified || existing.isExceptional) {
                return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(existing)
            }
            if (!existing.isPendingServerAck) {
                return@withDeliveryLock DeliveryVerificationActionResult.InvalidInputFormat
            }

            val outcome = safeGatewayCall {
                gateway.checkVerificationStatus(
                    PendingVerificationCheckRequest(
                        deliveryId = deliveryId,
                        orderNumber = activeDelivery.orderNumber,
                        idempotencyKey = existing.idempotencyKey,
                        method = existing.method
                    )
                )
            }
            return@withDeliveryLock applyGatewayOutcome(
                deliveryId = deliveryId,
                pendingRecord = existing,
                outcome = outcome
            )
        }

    override suspend fun cancelOfflinePendingAttempt(deliveryId: String): DeliveryVerificationActionResult? =
        withDeliveryLock(deliveryId) {
            val deliveryEntity = deliveryDao.getDeliveryById(deliveryId)
                ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
            val activeDelivery = deliveryEntity.toActiveDelivery()
                ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
            if (activeDelivery.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
                return@withDeliveryLock DeliveryVerificationActionResult.InvalidDeliveryStage
            }

            val existing = verificationDao.getByDeliveryId(deliveryId)?.toDomain()
                ?: return@withDeliveryLock null
            val existingOutbox = outboxDao.getByDeliveryId(deliveryId)?.toDomain()

            if (existing.isServerConflictPendingResolution) {
                return@withDeliveryLock if (existingOutbox != null) {
                    DeliveryVerificationActionResult.ServerOutcomeConflict(existing, existingOutbox)
                } else {
                    DeliveryVerificationActionResult.PendingAttemptConflict(existing)
                }
            }
            if (existing.isVerified || existing.isExceptional) {
                return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(existing)
            }
            if (existingOutbox != null) {
                return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(
                    buildOutboxDisplayRecord(existingOutbox)
                )
            }
            if (!existing.isPendingServerAck) {
                return@withDeliveryLock null
            }
            // Only guaranteed-offline attempts that never reached the server may be cancelled locally.
            // Server-ambiguous (SERVER_ERROR / PendingOnServer) attempts must preserve their idempotencyKey.
            if (existing.failureReason != VerificationFailureReason.NETWORK_UNAVAILABLE) {
                return@withDeliveryLock DeliveryVerificationActionResult.PendingAttemptConflict(existing)
            }

            val cancelledRecord = existing.copy(
                status = DeliveryVerificationStatus.REJECTED,
                failureReason = VerificationFailureReason.NETWORK_UNAVAILABLE,
                updatedAtMillis = clock()
            )
            verificationDao.upsert(cancelledRecord.toEntity())
            null
        }

    override suspend fun reportExceptionalDelivery(
        deliveryId: String,
        reason: ExceptionalDeliveryReason,
        note: String?
    ): DeliveryVerificationActionResult = withDeliveryLock(deliveryId) {
        val deliveryEntity = deliveryDao.getDeliveryById(deliveryId)
            ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
        val activeDelivery = deliveryEntity.toActiveDelivery()
            ?: return@withDeliveryLock DeliveryVerificationActionResult.NoActiveDelivery
        if (activeDelivery.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
            return@withDeliveryLock DeliveryVerificationActionResult.InvalidDeliveryStage
        }

        val existingVerification = verificationDao.getByDeliveryId(deliveryId)?.toDomain()
        if (existingVerification != null && existingVerification.isVerified) {
            return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(existingVerification)
        }
        if (existingVerification != null && existingVerification.isServerConflictPendingResolution) {
            val conflictOutbox = outboxDao.getByDeliveryId(deliveryId)?.toDomain()
            return@withDeliveryLock if (conflictOutbox != null) {
                DeliveryVerificationActionResult.ServerOutcomeConflict(existingVerification, conflictOutbox)
            } else {
                DeliveryVerificationActionResult.PendingAttemptConflict(existingVerification)
            }
        }

        // Suppress duplicate event creation once an outbox record already exists (PENDING_SYNC or SYNCED).
        // Retries must flow through retryPendingExceptionalReports / retryExceptionalOutboxForDelivery.
        val existingOutbox = outboxDao.getByDeliveryId(deliveryId)?.toDomain()
        if (existingOutbox != null) {
            val duplicateDisplay = existingVerification ?: buildOutboxDisplayRecord(existingOutbox)
            return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(duplicateDisplay)
        }

        val sanitizedNote = note?.trim()?.take(300)?.takeIf { it.isNotEmpty() }
        val now = clock()
        // Exceptional escalation owns its own independent idempotencyKey; never overwrite or reuse QR/OTP key.
        val idempotencyKey = idempotencyKeyGenerator()

        // Persist durable PENDING_SYNC outbox entry BEFORE hitting gateway so crashes/offline failures
        // never lose the escalation or regenerate its key. Preserve delivery_verifications untouched
        // so any unresolved QR/OTP PENDING_SERVER_ACK attempt retains its original idempotencyKey.
        val initialOutbox = ExceptionalDeliveryOutboxRecord(
            deliveryId = deliveryId,
            orderNumber = activeDelivery.orderNumber,
            idempotencyKey = idempotencyKey,
            reason = reason,
            sanitizedNote = sanitizedNote,
            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
            attemptCount = 0,
            supportCaseId = null,
            lastFailureReason = null,
            createdAtMillis = now,
            lastAttemptAtMillis = now,
            syncedAtMillis = null
        )
        outboxDao.upsert(initialOutbox.toEntity())
        onOutboxPendingSync?.invoke()

        return@withDeliveryLock dispatchExceptionalOutboxEntryLocked(initialOutbox)
    }

    override suspend fun retryPendingExceptionalReports(): List<DeliveryVerificationActionResult> {
        val pendingEntries = outboxDao.getPendingOutbox().map { it.toDomain() }
        if (pendingEntries.isEmpty()) return emptyList()
        val results = mutableListOf<DeliveryVerificationActionResult>()
        for (entry in pendingEntries) {
            val result = withDeliveryLock(entry.deliveryId) {
                val latestEntry = outboxDao.getByDeliveryId(entry.deliveryId)?.toDomain()
                    ?: return@withDeliveryLock null
                if (latestEntry.syncStatus == ExceptionalOutboxSyncStatus.SYNCED) {
                    return@withDeliveryLock null
                }
                dispatchExceptionalOutboxEntryLocked(latestEntry)
            }
            if (result != null) {
                results += result
            }
        }
        return results
    }

    override suspend fun retryExceptionalOutboxForDelivery(
        deliveryId: String
    ): DeliveryVerificationActionResult? = withDeliveryLock(deliveryId) {
        val entry = outboxDao.getByDeliveryId(deliveryId)?.toDomain() ?: return@withDeliveryLock null
        val existingVerification = verificationDao.getByDeliveryId(deliveryId)?.toDomain()
        if (entry.syncStatus == ExceptionalOutboxSyncStatus.SYNCED) {
            return@withDeliveryLock DeliveryVerificationActionResult.DuplicateIgnored(
                existingVerification ?: buildOutboxDisplayRecord(entry)
            )
        }
        return@withDeliveryLock dispatchExceptionalOutboxEntryLocked(entry)
    }

    override suspend fun reconcileExceptionalResolution(deliveryId: String): Boolean =
        withDeliveryLock(deliveryId) {
            // Never ask the resolution endpoint for ordinary deliveries.
            if (outboxDao.getByDeliveryId(deliveryId) == null) return@withDeliveryLock false
            val current = deliveryDao.getDeliveryById(deliveryId)
                ?: return@withDeliveryLock false
            if (current.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
                return@withDeliveryLock false
            }
            val outcome = try {
                gateway.getExceptionalResolution(deliveryId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ExceptionalResolutionOutcome.Pending
            }
            val resolved = outcome as? ExceptionalResolutionOutcome.Resolved
                ?: return@withDeliveryLock false
            val terminalStage = when (resolved.deliveryStage) {
                "DELIVERED" -> DeliveryStage.DELIVERED
                "CANCELLED" -> DeliveryStage.CANCELLED
                else -> return@withDeliveryLock false
            }
            if (resolved.serverNowMillis <= 0L) return@withDeliveryLock false
            database.withTransaction {
                val latest = deliveryDao.getDeliveryById(deliveryId)
                    ?: return@withTransaction false
                if (latest.stage != DeliveryStage.ARRIVED_AT_DROPOFF) {
                    return@withTransaction latest.stage == terminalStage
                }
                deliveryDao.applyServerExceptionalResolution(
                    deliveryId = deliveryId,
                    stage = terminalStage,
                    serverNowMillis = resolved.serverNowMillis
                ) == 1
            }
        }

    private suspend fun dispatchExceptionalOutboxEntryLocked(
        entry: ExceptionalDeliveryOutboxRecord
    ): DeliveryVerificationActionResult {
        val deliveryEntity = deliveryDao.getDeliveryById(entry.deliveryId)
            ?: return DeliveryVerificationActionResult.NoActiveDelivery
        val existingVerification = verificationDao.getByDeliveryId(entry.deliveryId)?.toDomain()
        if (deliveryEntity.stage.isTerminal) {
            return existingVerification?.let { DeliveryVerificationActionResult.DuplicateIgnored(it) }
                ?: DeliveryVerificationActionResult.InvalidDeliveryStage
        }

        val nextAttemptCount = entry.attemptCount + 1
        val outcome = safeGatewayCall {
            gateway.reportExceptionalDelivery(
                ExceptionalDeliveryRequest(
                    deliveryId = entry.deliveryId,
                    orderNumber = entry.orderNumber,
                    reason = entry.reason,
                    note = entry.sanitizedNote,
                    idempotencyKey = entry.idempotencyKey,
                    reportedAtMillis = entry.createdAtMillis,
                    cashCollectedCentimes = deliveryEntity.toActiveDelivery()?.reportedCashCollectedCentimes
                )
            )
        }

        val resolvedTimestamp = clock()
        return database.withTransaction {
            val latestDelivery = deliveryDao.getDeliveryById(entry.deliveryId)
            if (latestDelivery == null || latestDelivery.stage.isTerminal) {
                return@withTransaction DeliveryVerificationActionResult.InvalidDeliveryStage
            }
            val currentVerification = verificationDao.getByDeliveryId(entry.deliveryId)?.toDomain()

            when (outcome) {
                is VerificationGatewayOutcome.ExceptionalEscalationRecorded -> {
                    val trimmedCaseId = outcome.supportCaseId.trim()
                    if (trimmedCaseId.isEmpty()) {
                        val unresolvedOutbox = entry.copy(
                            syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
                            attemptCount = nextAttemptCount,
                            supportCaseId = null,
                            lastFailureReason = VerificationFailureReason.SERVER_ERROR,
                            lastAttemptAtMillis = resolvedTimestamp,
                            syncedAtMillis = null
                        )
                        outboxDao.upsert(unresolvedOutbox.toEntity())
                        onOutboxPendingSync?.invoke()
                        DeliveryVerificationActionResult.ExceptionalRecorded(
                            outboxRecord = unresolvedOutbox,
                            preservedVerification = currentVerification
                        )
                    } else {
                        val syncedOutbox = entry.copy(
                            syncStatus = ExceptionalOutboxSyncStatus.SYNCED,
                            attemptCount = nextAttemptCount,
                            supportCaseId = trimmedCaseId,
                            lastFailureReason = null,
                            lastAttemptAtMillis = resolvedTimestamp,
                            syncedAtMillis = outcome.recordedAtMillis
                        )
                        outboxDao.upsert(syncedOutbox.toEntity())
                        DeliveryVerificationActionResult.ExceptionalRecorded(
                            outboxRecord = syncedOutbox,
                            preservedVerification = currentVerification
                        )
                    }
                }

                is VerificationGatewayOutcome.NetworkError -> {
                    val failureReason = if (outcome.isOffline) {
                        VerificationFailureReason.NETWORK_UNAVAILABLE
                    } else {
                        VerificationFailureReason.SERVER_ERROR
                    }
                    val pendingOutbox = entry.copy(
                        syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
                        attemptCount = nextAttemptCount,
                        supportCaseId = null,
                        lastFailureReason = failureReason,
                        lastAttemptAtMillis = resolvedTimestamp,
                        syncedAtMillis = null
                    )
                    outboxDao.upsert(pendingOutbox.toEntity())
                    onOutboxPendingSync?.invoke()
                    DeliveryVerificationActionResult.ExceptionalRecorded(
                        outboxRecord = pendingOutbox,
                        preservedVerification = currentVerification
                    )
                }

                else -> {
                    val pendingOutbox = entry.copy(
                        syncStatus = ExceptionalOutboxSyncStatus.PENDING_SYNC,
                        attemptCount = nextAttemptCount,
                        supportCaseId = null,
                        lastFailureReason = VerificationFailureReason.SERVER_ERROR,
                        lastAttemptAtMillis = resolvedTimestamp,
                        syncedAtMillis = null
                    )
                    outboxDao.upsert(pendingOutbox.toEntity())
                    onOutboxPendingSync?.invoke()
                    DeliveryVerificationActionResult.ExceptionalRecorded(
                        outboxRecord = pendingOutbox,
                        preservedVerification = currentVerification
                    )
                }
            }
        }
    }

    private suspend fun persistRejectedRecord(
        existing: DeliveryVerificationRecord?,
        deliveryId: String,
        orderNumber: String,
        method: DeliveryVerificationMethod,
        reason: VerificationFailureReason,
        now: Long,
        remainingOtpAttempts: Int? = existing?.remainingOtpAttempts
    ): DeliveryVerificationRecord {
        val rejected = DeliveryVerificationRecord(
            deliveryId = deliveryId,
            orderNumber = orderNumber,
            method = method,
            status = DeliveryVerificationStatus.REJECTED,
            idempotencyKey = idempotencyKeyGenerator(),
            payloadFingerprint = null,
            failureReason = reason,
            remainingOtpAttempts = remainingOtpAttempts,
            attemptCount = (existing?.attemptCount ?: 0) + 1,
            requestedAtMillis = existing?.requestedAtMillis ?: now,
            updatedAtMillis = now
        )
        verificationDao.upsert(rejected.toEntity())
        return rejected
    }

    private suspend fun applyGatewayOutcome(
        deliveryId: String,
        pendingRecord: DeliveryVerificationRecord,
        outcome: VerificationGatewayOutcome
    ): DeliveryVerificationActionResult {
        val now = clock()
        return database.withTransaction {
            val currentEntity = deliveryDao.getDeliveryById(deliveryId)
                ?: return@withTransaction DeliveryVerificationActionResult.NoActiveDelivery
            val existingOutbox = outboxDao.getByDeliveryId(deliveryId)?.toDomain()

            when (outcome) {
                is VerificationGatewayOutcome.Verified -> {
                    val trimmedConfirmationId = outcome.serverConfirmationId.trim()
                    if (trimmedConfirmationId.isEmpty()) {
                        val unresolved = pendingRecord.copy(
                            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
                            failureReason = VerificationFailureReason.SERVER_ERROR,
                            updatedAtMillis = now
                        )
                        verificationDao.upsert(unresolved.toEntity())
                        return@withTransaction DeliveryVerificationActionResult.PendingConfirmation(
                            record = unresolved,
                            isOffline = false
                        )
                    }

                    // If an exceptional escalation also exists, do NOT locally choose a winner or mark DELIVERED.
                    if (existingOutbox != null) {
                        val conflictRecord = pendingRecord.copy(
                            status = DeliveryVerificationStatus.SERVER_CONFLICT_PENDING_RESOLUTION,
                            failureReason = null,
                            serverConfirmationId = trimmedConfirmationId,
                            updatedAtMillis = now,
                            confirmedAtMillis = outcome.confirmedAtMillis
                        )
                        verificationDao.upsert(conflictRecord.toEntity())
                        return@withTransaction DeliveryVerificationActionResult.ServerOutcomeConflict(
                            verificationRecord = conflictRecord,
                            outboxRecord = existingOutbox
                        )
                    }

                    val active = currentEntity.toActiveDelivery()
                    if (active == null) {
                        val completed = currentEntity.toCompletedDelivery()
                            ?: return@withTransaction DeliveryVerificationActionResult.NoActiveDelivery
                        val verifiedRecord = verificationDao.getByDeliveryId(deliveryId)?.toDomain()
                            ?.takeIf { it.isVerified && !it.serverConfirmationId.isNullOrBlank() }
                            ?: pendingRecord.copy(
                                status = DeliveryVerificationStatus.VERIFIED,
                                serverConfirmationId = trimmedConfirmationId,
                                updatedAtMillis = now,
                                confirmedAtMillis = outcome.confirmedAtMillis
                            )
                        return@withTransaction DeliveryVerificationActionResult.Verified(completed, verifiedRecord)
                    }

                    val transition = DeliveryLifecycleEngine.transition(
                        delivery = active,
                        targetStage = DeliveryStage.DELIVERED,
                        timestampMillis = outcome.confirmedAtMillis
                    )
                    if (transition !is TransitionResult.Success) {
                        return@withTransaction DeliveryVerificationActionResult.InvalidDeliveryStage
                    }
                    val delivered = transition.delivery
                    val completed = DeliveryLifecycleEngine.toCompletedDelivery(
                        delivery = delivered,
                        distanceKm = currentEntity.distanceKm,
                        reportedCashCollectedCentimes = currentEntity.reportedCashCollectedCentimes,
                        codCollectionStatus = currentEntity.codCollectionStatus
                    ) ?: return@withTransaction DeliveryVerificationActionResult.InvalidDeliveryStage

                    deliveryDao.updateDelivery(
                        delivered.toEntity(
                            distanceKm = currentEntity.distanceKm,
                            reportedCashCollectedCentimes = completed.reportedCashCollectedCentimes,
                            codCollectionStatus = completed.codCollectionStatus
                        )
                    )
                    val verifiedRecord = pendingRecord.copy(
                        status = DeliveryVerificationStatus.VERIFIED,
                        failureReason = null,
                        serverConfirmationId = trimmedConfirmationId,
                        updatedAtMillis = now,
                        confirmedAtMillis = outcome.confirmedAtMillis
                    )
                    verificationDao.upsert(verifiedRecord.toEntity())
                    DeliveryVerificationActionResult.Verified(completed, verifiedRecord)
                }

                VerificationGatewayOutcome.InvalidOrMalformedToken -> {
                    val reason = VerificationFailureReason.UNSUPPORTED_QR
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = reason,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(rejected, reason)
                }

                VerificationGatewayOutcome.WrongOrder -> {
                    val reason = VerificationFailureReason.WRONG_ORDER
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = reason,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(rejected, reason)
                }

                VerificationGatewayOutcome.TokenExpired -> {
                    val reason = VerificationFailureReason.EXPIRED_CODE
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = reason,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(rejected, reason)
                }

                VerificationGatewayOutcome.TokenAlreadyUsed -> {
                    val reason = VerificationFailureReason.ALREADY_USED
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = reason,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(rejected, reason)
                }

                is VerificationGatewayOutcome.InvalidOtp -> {
                    val reason = VerificationFailureReason.INVALID_OTP
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = reason,
                        remainingOtpAttempts = outcome.remainingAttempts,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(
                        record = rejected,
                        reason = reason,
                        remainingOtpAttempts = outcome.remainingAttempts
                    )
                }

                VerificationGatewayOutcome.OtpExpired -> {
                    val reason = VerificationFailureReason.OTP_EXPIRED
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = reason,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(rejected, reason)
                }

                VerificationGatewayOutcome.OtpAttemptsExceeded -> {
                    val reason = VerificationFailureReason.OTP_ATTEMPTS_EXCEEDED
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = reason,
                        remainingOtpAttempts = 0,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(
                        record = rejected,
                        reason = reason,
                        remainingOtpAttempts = 0
                    )
                }

                VerificationGatewayOutcome.AttemptNotReceived -> {
                    // The status endpoint authoritatively confirmed that this idempotency key
                    // never reached the server, so the rider may safely present a fresh proof.
                    val rejected = pendingRecord.copy(
                        status = DeliveryVerificationStatus.REJECTED,
                        failureReason = VerificationFailureReason.NETWORK_UNAVAILABLE,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(rejected.toEntity())
                    DeliveryVerificationActionResult.Rejected(
                        rejected,
                        VerificationFailureReason.NETWORK_UNAVAILABLE
                    )
                }

                is VerificationGatewayOutcome.PendingOnServer -> {
                    val stillPending = pendingRecord.copy(
                        status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
                        failureReason = null,
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(stillPending.toEntity())
                    DeliveryVerificationActionResult.PendingConfirmation(stillPending, isOffline = false)
                }

                is VerificationGatewayOutcome.NetworkError -> {
                    val stillPending = pendingRecord.copy(
                        status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
                        failureReason = if (outcome.isOffline) {
                            VerificationFailureReason.NETWORK_UNAVAILABLE
                        } else {
                            VerificationFailureReason.SERVER_ERROR
                        },
                        updatedAtMillis = now
                    )
                    verificationDao.upsert(stillPending.toEntity())
                    DeliveryVerificationActionResult.PendingConfirmation(
                        record = stillPending,
                        isOffline = outcome.isOffline
                    )
                }

                is VerificationGatewayOutcome.ExceptionalEscalationRecorded -> {
                    val trimmedCaseId = outcome.supportCaseId.trim()
                    if (trimmedCaseId.isEmpty()) {
                        val stillPending = pendingRecord.copy(
                            status = DeliveryVerificationStatus.PENDING_SERVER_ACK,
                            failureReason = VerificationFailureReason.SERVER_ERROR,
                            updatedAtMillis = now
                        )
                        verificationDao.upsert(stillPending.toEntity())
                        return@withTransaction DeliveryVerificationActionResult.PendingConfirmation(
                            record = stillPending,
                            isOffline = false
                        )
                    }
                    val outboxRecord = existingOutbox?.copy(
                        syncStatus = ExceptionalOutboxSyncStatus.SYNCED,
                        supportCaseId = trimmedCaseId,
                        lastFailureReason = null,
                        lastAttemptAtMillis = now,
                        syncedAtMillis = outcome.recordedAtMillis
                    ) ?: ExceptionalDeliveryOutboxRecord(
                        deliveryId = deliveryId,
                        orderNumber = currentEntity.orderNumber,
                        idempotencyKey = idempotencyKeyGenerator(),
                        reason = ExceptionalDeliveryReason.OTHER,
                        syncStatus = ExceptionalOutboxSyncStatus.SYNCED,
                        attemptCount = 1,
                        supportCaseId = trimmedCaseId,
                        createdAtMillis = now,
                        lastAttemptAtMillis = now,
                        syncedAtMillis = outcome.recordedAtMillis
                    )
                    outboxDao.upsert(outboxRecord.toEntity())
                    DeliveryVerificationActionResult.ExceptionalRecorded(
                        outboxRecord = outboxRecord,
                        preservedVerification = pendingRecord
                    )
                }
            }
        }
    }

    private suspend inline fun safeGatewayCall(
        crossinline call: suspend () -> VerificationGatewayOutcome
    ): VerificationGatewayOutcome = try {
        call()
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Exception) {
        VerificationGatewayOutcome.NetworkError(isOffline = false, retryable = true)
    }

    private fun buildOutboxDisplayRecord(outbox: ExceptionalDeliveryOutboxRecord): DeliveryVerificationRecord =
        DeliveryVerificationRecord(
            deliveryId = outbox.deliveryId,
            orderNumber = outbox.orderNumber,
            method = DeliveryVerificationMethod.EXCEPTIONAL,
            status = DeliveryVerificationStatus.EXCEPTIONAL_DELIVERY,
            idempotencyKey = outbox.idempotencyKey,
            failureReason = outbox.lastFailureReason,
            attemptCount = outbox.attemptCount,
            exceptionalReason = outbox.reason,
            exceptionalNote = outbox.sanitizedNote,
            supportCaseId = outbox.supportCaseId,
            requestedAtMillis = outbox.createdAtMillis,
            updatedAtMillis = outbox.lastAttemptAtMillis
        )
}
