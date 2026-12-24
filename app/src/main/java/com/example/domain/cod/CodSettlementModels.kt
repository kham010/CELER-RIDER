package com.example.domain.cod

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class CodLedgerEntryType {
    COLLECTION,
    DEPOSIT,
    ADJUSTMENT
}

enum class CodDepositMethod {
    HUB_CASH,
    BANK_TRANSFER,
    AGENT_COLLECTION
}

enum class CodCapLevel {
    NONE,
    NORMAL,
    WARNING,
    BLOCKED
}

data class CodSummary(
    val balanceCentimes: Long,
    val unsettledCount: Int,
    val discrepancyOpenCount: Int,
    val lastDepositCentimes: Long?,
    val lastDepositAtMillis: Long?,
    val capCentimes: Long?,
    val isDispatchBlocked: Boolean,
    val serverNowMillis: Long
)

data class CodLedgerEntry(
    val id: String,
    val type: CodLedgerEntryType,
    val amountCentimes: Long,
    val note: String?,
    val method: CodDepositMethod?,
    val reference: String?,
    val orderNumber: String?,
    val createdAtMillis: Long
)

sealed interface CodResult<out T> {
    data class Success<T>(val data: T) : CodResult<T>
    data object Network : CodResult<Nothing>
    data object Unauthorized : CodResult<Nothing>
    data object Unknown : CodResult<Nothing>
}

interface CodSettlementGateway {
    suspend fun getSummary(): CodResult<CodSummary>
    suspend fun getLedger(
        limit: Int = DEFAULT_LEDGER_LIMIT,
        beforeIsoUtc: String? = null
    ): CodResult<List<CodLedgerEntry>>

    companion object {
        const val DEFAULT_LEDGER_LIMIT: Int = 30
        const val MAX_LEDGER_LIMIT: Int = 100
    }
}

/**
 * Pure integer cap evaluator (zero Double/Float).
 * Uses `cap - cap / 5L == ceil(0.8 * cap)` for exact overflow-safe 80% threshold comparison.
 */
fun evaluateCodCapLevel(summary: CodSummary): CodCapLevel {
    if (summary.isDispatchBlocked) return CodCapLevel.BLOCKED
    val cap = summary.capCentimes ?: return CodCapLevel.NONE
    if (cap <= 0L) return CodCapLevel.NONE
    val balance = summary.balanceCentimes
    if (balance <= 0L) return CodCapLevel.NORMAL
    if (balance >= cap) return CodCapLevel.WARNING
    val eightyPercentThreshold = cap - (cap / 5L)
    return if (balance >= eightyPercentThreshold) CodCapLevel.WARNING else CodCapLevel.NORMAL
}

/**
 * Pure integer progress percentage in `0..100` (zero Double/Float) without overflow.
 */
fun codCapProgressPercent(balanceCentimes: Long, capCentimes: Long?): Int {
    if (capCentimes == null || capCentimes <= 0L || balanceCentimes <= 0L) return 0
    if (balanceCentimes >= capCentimes) return 100
    // Overflow-safe integer ratio: scale down if balanceCentimes > Long.MAX_VALUE / 100L.
    return if (balanceCentimes <= Long.MAX_VALUE / 100L) {
        ((balanceCentimes * 100L) / capCentimes).toInt().coerceIn(0, 100)
    } else {
        val scaledCap = (capCentimes / 100L).coerceAtLeast(1L)
        (balanceCentimes / scaledCap).toInt().coerceIn(0, 100)
    }
}

fun formatEpochMillisToIsoUtc(millis: Long): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return formatter.format(Date(millis))
}
