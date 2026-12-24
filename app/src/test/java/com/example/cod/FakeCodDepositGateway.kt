package com.example.cod

import com.example.domain.cod.CodClaimSubmitResponse
import com.example.domain.cod.CodDepositClaim
import com.example.domain.cod.CodDepositClaimMethod
import com.example.domain.cod.CodDepositClaimStatus
import com.example.domain.cod.CodDepositGateway
import com.example.domain.cod.CodDepositInstructions
import com.example.domain.cod.CodDepositResult

class FakeCodDepositGateway(
    var instructionsResult: CodDepositResult<CodDepositInstructions?> = CodDepositResult.Success(null),
    var uploadHandler: suspend (bytes: ByteArray, path: String, mimeType: String) -> CodDepositResult<Unit> =
        { _, _, _ -> CodDepositResult.Success(Unit) },
    var submitHandler: suspend (
        amountCentimes: Long,
        method: CodDepositClaimMethod,
        reference: String,
        receiptPath: String
    ) -> CodDepositResult<CodClaimSubmitResponse> = { _, _, _, _ ->
        CodDepositResult.Success(CodClaimSubmitResponse("claim-1", CodDepositClaimStatus.PENDING_REVIEW))
    },
    var listClaimsResult: CodDepositResult<List<CodDepositClaim>> = CodDepositResult.Success(emptyList())
) : CodDepositGateway {

    val uploadedPaths = mutableListOf<String>()
    val submittedPaths = mutableListOf<String>()
    var listClaimsCalls = 0
    var instructionsCalls = 0

    override suspend fun getInstructions(): CodDepositResult<CodDepositInstructions?> {
        instructionsCalls++
        return instructionsResult
    }

    override suspend fun uploadReceipt(
        bytes: ByteArray,
        path: String,
        mimeType: String
    ): CodDepositResult<Unit> {
        uploadedPaths.add(path)
        return uploadHandler(bytes, path, mimeType)
    }

    override suspend fun submitClaim(
        amountCentimes: Long,
        method: CodDepositClaimMethod,
        reference: String,
        receiptPath: String
    ): CodDepositResult<CodClaimSubmitResponse> {
        submittedPaths.add(receiptPath)
        return submitHandler(amountCentimes, method, reference, receiptPath)
    }

    override suspend fun listClaims(limit: Int): CodDepositResult<List<CodDepositClaim>> {
        listClaimsCalls++
        return listClaimsResult
    }
}
