package com.example.cod

import com.example.domain.cod.CodLedgerEntry
import com.example.domain.cod.CodResult
import com.example.domain.cod.CodSettlementGateway
import com.example.domain.cod.CodSummary

class FakeCodSettlementGateway(
    var summaryResult: CodResult<CodSummary> = CodResult.Unknown,
    var ledgerHandler: suspend (limit: Int, beforeIsoUtc: String?) -> CodResult<List<CodLedgerEntry>> =
        { _, _ -> CodResult.Success(emptyList()) }
) : CodSettlementGateway {

    var summaryCalls: Int = 0
    val ledgerCalls = mutableListOf<Pair<Int, String?>>()

    override suspend fun getSummary(): CodResult<CodSummary> {
        summaryCalls++
        return summaryResult
    }

    override suspend fun getLedger(
        limit: Int,
        beforeIsoUtc: String?
    ): CodResult<List<CodLedgerEntry>> {
        ledgerCalls.add(limit to beforeIsoUtc)
        return ledgerHandler(limit, beforeIsoUtc)
    }
}
