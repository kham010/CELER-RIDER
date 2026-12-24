package com.example.data.cod

import com.example.domain.cod.CodDepositMethod
import com.example.domain.cod.CodLedgerEntry
import com.example.domain.cod.CodLedgerEntryType
import com.example.domain.cod.CodResult
import com.example.domain.cod.CodSettlementGateway
import com.example.domain.cod.CodSummary
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.postgrest
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal val CodJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = false
    coerceInputValues = true
}

@Serializable
data class CodSummaryDto(
    val balanceCentimes: Long = 0L,
    val unsettledCount: Int = 0,
    val discrepancyOpenCount: Int = 0,
    val lastDepositCentimes: Long? = null,
    val lastDepositAtMillis: Long? = null,
    val capCentimes: Long? = null,
    val isDispatchBlocked: Boolean = false,
    val serverNowMillis: Long = 0L
)

@Serializable
data class CodLedgerEntryDto(
    val id: String,
    val type: String,
    val amountCentimes: Long,
    val note: String? = null,
    val method: String? = null,
    val reference: String? = null,
    val orderNumber: String? = null,
    val createdAtMillis: Long
)

fun CodSummaryDto.toDomain(): CodSummary = CodSummary(
    balanceCentimes = balanceCentimes,
    unsettledCount = unsettledCount.coerceAtLeast(0),
    discrepancyOpenCount = discrepancyOpenCount.coerceAtLeast(0),
    lastDepositCentimes = lastDepositCentimes,
    lastDepositAtMillis = lastDepositAtMillis,
    capCentimes = capCentimes,
    isDispatchBlocked = isDispatchBlocked,
    serverNowMillis = serverNowMillis
)

fun CodLedgerEntryDto.toDomain(): CodLedgerEntry {
    val entryType = when (type.trim().uppercase()) {
        "COLLECTION" -> CodLedgerEntryType.COLLECTION
        "DEPOSIT" -> CodLedgerEntryType.DEPOSIT
        "ADJUSTMENT" -> CodLedgerEntryType.ADJUSTMENT
        else -> throw IllegalArgumentException("Unsupported COD ledger type")
    }
    val depositMethod = method?.trim()?.uppercase()?.let { raw ->
        when (raw) {
            "HUB_CASH" -> CodDepositMethod.HUB_CASH
            "BANK_TRANSFER" -> CodDepositMethod.BANK_TRANSFER
            "AGENT_COLLECTION" -> CodDepositMethod.AGENT_COLLECTION
            else -> null
        }
    }
    return CodLedgerEntry(
        id = id,
        type = entryType,
        amountCentimes = amountCentimes,
        note = note,
        method = depositMethod,
        reference = reference,
        orderNumber = orderNumber,
        createdAtMillis = createdAtMillis
    )
}

fun parseCodSummaryJson(rawJson: String): CodSummary {
    val trimmed = rawJson.trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) {
        throw IllegalArgumentException("Empty COD summary response")
    }
    return CodJson.decodeFromString(CodSummaryDto.serializer(), trimmed).toDomain()
}

fun parseCodLedgerJson(rawJson: String): List<CodLedgerEntry> {
    val trimmed = rawJson.trim()
    if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return emptyList()
    return CodJson.decodeFromString(ListSerializer(CodLedgerEntryDto.serializer()), trimmed)
        .map { it.toDomain() }
}

/**
 * Supabase Postgrest RPC implementation of [CodSettlementGateway].
 *
 * Security & privacy: never logs amounts, ids, references, or tokens.
 */
class SupabaseCodSettlementGateway(
    private val clientProvider: () -> SupabaseClient?
) : CodSettlementGateway {

    override suspend fun getSummary(): CodResult<CodSummary> {
        val client = clientProvider() ?: return CodResult.Unauthorized
        return runCodRpc {
            val result = client.postgrest.rpc(RPC_GET_MY_COD_SUMMARY)
            parseCodSummaryJson(result.data)
        }
    }

    override suspend fun getLedger(
        limit: Int,
        beforeIsoUtc: String?
    ): CodResult<List<CodLedgerEntry>> {
        val client = clientProvider() ?: return CodResult.Unauthorized
        val clampedLimit = limit.coerceIn(1, CodSettlementGateway.MAX_LEDGER_LIMIT)
        return runCodRpc {
            val params = buildJsonObject {
                put("p_limit", clampedLimit)
                if (!beforeIsoUtc.isNullOrBlank()) {
                    put("p_before", beforeIsoUtc)
                }
            }
            val result = client.postgrest.rpc(RPC_GET_MY_COD_LEDGER, params)
            parseCodLedgerJson(result.data)
        }
    }

    private inline fun <T> runCodRpc(block: () -> T): CodResult<T> = try {
        CodResult.Success(block())
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: HttpRequestException) {
        CodResult.Network
    } catch (rest: RestException) {
        mapRestError(rest)
    } catch (t: Throwable) {
        mapThrowableError(t)
    }

    private fun mapRestError(rest: RestException): CodResult<Nothing> {
        val statusCode = rest.statusCode
        val msg = (rest.error + " " + rest.description + " " + rest.message).lowercase()
        return when {
            statusCode == 401 || statusCode == 403 ||
                "unauthenticated" in msg || "unauthorized" in msg ||
                "jwt" in msg || "not_active" in msg -> CodResult.Unauthorized
            isNetworkText(msg) -> CodResult.Network
            else -> CodResult.Unknown
        }
    }

    private fun mapThrowableError(error: Throwable): CodResult<Nothing> {
        if (error is IOException) return CodResult.Network
        val msg = error.message.orEmpty().lowercase()
        return when {
            "unauthenticated" in msg || "unauthorized" in msg || "jwt" in msg || "not_active" in msg ->
                CodResult.Unauthorized
            isNetworkText(msg) -> CodResult.Network
            error.cause != null && error.cause !== error -> mapThrowableError(error.cause!!)
            else -> CodResult.Unknown
        }
    }

    companion object {
        const val RPC_GET_MY_COD_SUMMARY = "get_my_cod_summary"
        const val RPC_GET_MY_COD_LEDGER = "get_my_cod_ledger"
    }
}

private fun isNetworkText(normalized: String): Boolean =
    "unable to resolve host" in normalized ||
        "failed to connect" in normalized ||
        "connection reset" in normalized ||
        "connection refused" in normalized ||
        "socket timeout" in normalized ||
        "timeout" in normalized ||
        "network" in normalized ||
        "unknownhost" in normalized
