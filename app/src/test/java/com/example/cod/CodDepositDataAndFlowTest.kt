package com.example.cod

import com.example.data.cod.mapCodDepositErrorText
import com.example.data.cod.parseCodClaimsListJson
import com.example.data.cod.parseCodDepositInstructionsJson
import com.example.domain.cod.CodClaimSubmitResponse
import com.example.domain.cod.CodDepositClaim
import com.example.domain.cod.CodDepositClaimMethod
import com.example.domain.cod.CodDepositClaimStatus
import com.example.domain.cod.CodDepositError
import com.example.domain.cod.CodDepositResult
import com.example.domain.cod.DepositAmountValidation
import com.example.domain.cod.computeMaxDepositCentimes
import com.example.domain.cod.formatCentimesAsPlainMad
import com.example.domain.cod.validateDepositAmount
import com.example.domain.cod.validateDepositReference
import com.example.i18n.AppLanguage
import com.example.i18n.codDepositStringsFor
import com.example.ui.viewmodel.CodDepositViewModel
import com.example.ui.viewmodel.DepositLocalError
import com.example.util.DocumentImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CodDepositDataAndFlowTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `validates MAD amount boundaries with BigDecimal and zero Double or Float`() {
        val max = 25050L // 250.50 MAD
        assertEquals(DepositAmountValidation.InvalidFormatOrZero, validateDepositAmount("", max))
        assertEquals(DepositAmountValidation.InvalidFormatOrZero, validateDepositAmount("0", max))
        assertEquals(DepositAmountValidation.InvalidFormatOrZero, validateDepositAmount("0.00", max))
        assertEquals(DepositAmountValidation.InvalidFormatOrZero, validateDepositAmount("-10", max))
        assertEquals(DepositAmountValidation.InvalidFormatOrZero, validateDepositAmount("12.345", max))
        assertEquals(DepositAmountValidation.Valid(1L), validateDepositAmount("0.01", max))
        assertEquals(DepositAmountValidation.Valid(12345L), validateDepositAmount("123,45", max))
        assertEquals(DepositAmountValidation.Valid(25050L), validateDepositAmount("250.50", max))
        assertEquals(DepositAmountValidation.ExceedsBalance, validateDepositAmount("250.51", max))

        assertEquals("0.00", formatCentimesAsPlainMad(0L))
        assertEquals("250.50", formatCentimesAsPlainMad(25050L))
        assertNull(validateDepositReference("ab"))
        assertEquals("REF-123", validateDepositReference("  REF-123  "))
        assertNull(validateDepositReference("a".repeat(101)))
    }

    @Test
    fun `computes max deposit amount as balance minus PENDING_REVIEW claims only`() {
        val claims = listOf(
            CodDepositClaim("1", 10_000L, CodDepositClaimMethod.BANK_TRANSFER, "R1", CodDepositClaimStatus.PENDING_REVIEW, null, null, 1L, null),
            CodDepositClaim("2", 5_000L, CodDepositClaimMethod.AGENT_COLLECTION, "R2", CodDepositClaimStatus.PENDING_REVIEW, null, null, 2L, null),
            CodDepositClaim("3", 8_000L, CodDepositClaimMethod.BANK_TRANSFER, "R3", CodDepositClaimStatus.APPROVED, 8_000L, null, 3L, 4L),
            CodDepositClaim("4", 9_000L, CodDepositClaimMethod.BANK_TRANSFER, "R4", CodDepositClaimStatus.REJECTED, null, "Bad photo", 5L, 6L)
        )
        assertEquals(15_000L, computeMaxDepositCentimes(30_000L, claims))
        assertEquals(0L, computeMaxDepositCentimes(10_000L, claims))
    }

    @Test
    fun `maps every documented server error string plus unknown and network`() {
        assertEquals(CodDepositError.UNAUTHENTICATED, mapCodDepositErrorText("unauthenticated"))
        assertEquals(CodDepositError.RIDER_NOT_ALLOWED, mapCodDepositErrorText("rider_not_allowed"))
        assertEquals(CodDepositError.INVALID_METHOD, mapCodDepositErrorText("invalid_method"))
        assertEquals(CodDepositError.INVALID_AMOUNT, mapCodDepositErrorText("invalid_amount"))
        assertEquals(CodDepositError.INVALID_REFERENCE, mapCodDepositErrorText("invalid_reference"))
        assertEquals(CodDepositError.INVALID_RECEIPT, mapCodDepositErrorText("invalid_receipt"))
        assertEquals(CodDepositError.RECEIPT_NOT_UPLOADED, mapCodDepositErrorText("receipt_not_uploaded"))
        assertEquals(CodDepositError.TOO_MANY_PENDING, mapCodDepositErrorText("too_many_pending"))
        assertEquals(CodDepositError.EXCEEDS_BALANCE, mapCodDepositErrorText("exceeds_balance"))
        assertEquals(CodDepositError.DUPLICATE_REFERENCE, mapCodDepositErrorText("duplicate_reference"))
        assertEquals(CodDepositError.NETWORK, mapCodDepositErrorText("Unable to resolve host"))
        assertEquals(CodDepositError.UNKNOWN, mapCodDepositErrorText("unexpected_db_error"))
    }

    @Test
    fun `parses free-form deposit instructions safely without crashing on unknown shapes`() {
        assertNull(parseCodDepositInstructionsJson("null"))
        assertNull(parseCodDepositInstructionsJson("[1,2,3]"))
        assertNull(parseCodDepositInstructionsJson("not json"))
        assertNull(parseCodDepositInstructionsJson("{}"))

        val parsed = parseCodDepositInstructionsJson(
            """
            {
              "bankName": "Attijariwafa Bank",
              "accountHolder": "Awideg SARL",
              "accountNumber": "007780000123456789012345",
              "instructions": "Put your rider phone in the transfer note.",
              "numericIgnored": 42,
              "nestedIgnored": {"a": 1},
              "customLabel": "Branch Casa Centre"
            }
            """.trimIndent()
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals("Put your rider phone in the transfer note.", parsed.instructionsText)
        assertEquals(listOf("bankName", "accountHolder", "accountNumber", "customLabel"), parsed.fields.map { it.key })
        assertTrue(parsed.fields.first { it.key == "accountNumber" }.copyable)
        assertFalse(parsed.fields.first { it.key == "bankName" }.copyable)
    }

    @Test
    fun `parses get_my_cod_claims JSON array cleanly`() {
        val raw = """
            [
              {
                "id": "c1",
                "amountCentimes": 15000,
                "method": "BANK_TRANSFER",
                "reference": "TX-991",
                "status": "APPROVED",
                "approvedAmountCentimes": 14000,
                "rejectionReason": "10 MAD fee",
                "createdAtMillis": 1700000100000,
                "reviewedAtMillis": 1700000200000
              },
              {
                "id": "c2",
                "amountCentimes": 5000,
                "method": "AGENT_COLLECTION",
                "reference": "AG-102",
                "status": "REJECTED",
                "approvedAmountCentimes": null,
                "rejectionReason": "Receipt unreadable",
                "createdAtMillis": 1700000000000,
                "reviewedAtMillis": 1700000050000
              }
            ]
        """.trimIndent()

        val claims = parseCodClaimsListJson(raw)
        assertEquals(2, claims.size)
        assertEquals(CodDepositClaimStatus.APPROVED, claims[0].status)
        assertEquals(14000L, claims[0].approvedAmountCentimes)
        assertEquals(CodDepositClaimStatus.REJECTED, claims[1].status)
        assertEquals("Receipt unreadable", claims[1].rejectionReason)
    }

    @Test
    fun `upload ok and retryable submit failure retries with SAME path and non-retryable keeps form`() =
        runTest(testDispatcher) {
            var uuidCounter = 0
            var submitAttempts = 0
            val gateway = FakeCodDepositGateway(
                submitHandler = { _, _, _, _ ->
                    submitAttempts++
                    when (submitAttempts) {
                        1 -> CodDepositResult.Failure(CodDepositError.NETWORK)
                        2 -> CodDepositResult.Failure(CodDepositError.DUPLICATE_REFERENCE)
                        else -> CodDepositResult.Success(
                            CodClaimSubmitResponse("claim-ok", CodDepositClaimStatus.PENDING_REVIEW)
                        )
                    }
                }
            )
            val vm = CodDepositViewModel(
                gateway = gateway,
                imageProcessor = { bytes ->
                    DocumentImageProcessor.ImageProcessResult.Success(bytes, "image/jpeg", 800, 600)
                },
                uuidGenerator = { "uuid-${++uuidCounter}" },
                ioDispatcher = testDispatcher
            )

            vm.updateSession(activeProdRider = true, balanceCentimes = 20_000L, networkOnline = true)
            vm.updateAmountInput("150.00")
            vm.updateReferenceInput("TX-12345")
            vm.processReceiptBytes(byteArrayOf(1, 2, 3))
            runCurrent()

            // Attempt 1: upload succeeds, submit fails with NETWORK (retryable).
            vm.submitDeposit("rider-uid")
            runCurrent()
            assertEquals(1, gateway.uploadedPaths.size)
            assertEquals(listOf("rider-uid/uuid-1.jpg"), gateway.uploadedPaths)
            assertEquals(CodDepositError.NETWORK, vm.uiState.value.serverError)
            assertTrue(vm.uiState.value.canRetrySubmitSamePath)

            // Attempt 2: skips upload, retries submit with SAME path; fails non-retryable (DUPLICATE_REFERENCE).
            vm.submitDeposit("rider-uid")
            runCurrent()
            assertEquals(1, gateway.uploadedPaths.size)
            assertEquals(listOf("rider-uid/uuid-1.jpg", "rider-uid/uuid-1.jpg"), gateway.submittedPaths)
            assertEquals(CodDepositError.DUPLICATE_REFERENCE, vm.uiState.value.serverError)
            assertFalse(vm.uiState.value.canRetrySubmitSamePath)
            // Keeps the entire form intact so rider can edit the reference!
            assertEquals("150.00", vm.uiState.value.amountInput)
            assertEquals("TX-12345", vm.uiState.value.referenceInput)
            assertNotNull(vm.uiState.value.receiptBytes)

            // Attempt 3: rider fixes reference and submits -> succeeds and clears receipt bytes.
            var notified = false
            vm.updateReferenceInput("TX-99999")
            vm.submitDeposit("rider-uid", onClaimSubmitted = { notified = true })
            runCurrent()
            assertTrue(vm.uiState.value.submitSuccess)
            assertTrue(notified)
            assertNull(vm.uiState.value.receiptBytes)
            assertNull(vm.uiState.value.uploadedReceiptPath)
        }

    @Test
    fun `failed upload generates a brand new claim uuid on next attempt (no overwrite)`() =
        runTest(testDispatcher) {
            var uuidCounter = 0
            var uploadAttempt = 0
            val gateway = FakeCodDepositGateway(
                uploadHandler = { _, _, _ ->
                    uploadAttempt++
                    if (uploadAttempt == 1) CodDepositResult.Failure(CodDepositError.NETWORK)
                    else CodDepositResult.Success(Unit)
                }
            )
            val vm = CodDepositViewModel(
                gateway = gateway,
                imageProcessor = { bytes ->
                    DocumentImageProcessor.ImageProcessResult.Success(bytes, "image/jpeg", 800, 600)
                },
                uuidGenerator = { "uuid-${++uuidCounter}" },
                ioDispatcher = testDispatcher
            )

            vm.updateSession(activeProdRider = true, balanceCentimes = 20_000L, networkOnline = true)
            vm.updateReferenceInput("REF-555")
            vm.processReceiptBytes(byteArrayOf(4, 5, 6))
            runCurrent()

            vm.submitDeposit("rider-uid")
            runCurrent()
            vm.submitDeposit("rider-uid")
            runCurrent()

            assertEquals(2, gateway.uploadedPaths.size)
            assertNotEquals(gateway.uploadedPaths[0], gateway.uploadedPaths[1])
            assertTrue(vm.uiState.value.submitSuccess)
        }

    @Test
    fun `offline blocks submit with OFFLINE error and strings are non-blank in EN AR FR`() =
        runTest(testDispatcher) {
            val gateway = FakeCodDepositGateway()
            val vm = CodDepositViewModel(gateway = gateway, ioDispatcher = testDispatcher)
            vm.updateSession(activeProdRider = true, balanceCentimes = 10_000L, networkOnline = false)
            vm.submitDeposit("rider-uid")
            runCurrent()
            assertEquals(DepositLocalError.OFFLINE, vm.uiState.value.localError)
            assertEquals(0, gateway.uploadedPaths.size)

            AppLanguage.entries.forEach { lang ->
                val s = codDepositStringsFor(lang)
                assertTrue(s.depositCashButton.isNotBlank())
                assertTrue(s.instructionsUnavailable.isNotBlank())
                assertTrue(s.errorDuplicateReference.isNotBlank())
                assertTrue(s.errorTooManyPending.isNotBlank())
                assertTrue(s.errorExceedsBalance.isNotBlank())
                assertTrue(s.sendNewDepositButton.isNotBlank())
            }
        }
}
