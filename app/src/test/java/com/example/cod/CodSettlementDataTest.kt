package com.example.cod

import com.example.data.cod.parseCodLedgerJson
import com.example.data.cod.parseCodSummaryJson
import com.example.domain.cod.CodCapLevel
import com.example.domain.cod.CodDepositMethod
import com.example.domain.cod.CodLedgerEntry
import com.example.domain.cod.CodLedgerEntryType
import com.example.domain.cod.CodResult
import com.example.domain.cod.CodSummary
import com.example.domain.cod.codCapProgressPercent
import com.example.domain.cod.evaluateCodCapLevel
import com.example.domain.cod.formatEpochMillisToIsoUtc
import com.example.i18n.AppLanguage
import com.example.i18n.codSettlementStringsFor
import com.example.ui.viewmodel.CodErrorKind
import com.example.ui.viewmodel.CodSettlementViewModel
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CodSettlementDataTest {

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
    fun `parses summary DTO with null deposit fields and null cap`() {
        val raw = """
            {
              "balanceCentimes": 12550,
              "unsettledCount": 3,
              "discrepancyOpenCount": 1,
              "lastDepositCentimes": null,
              "lastDepositAtMillis": null,
              "capCentimes": null,
              "isDispatchBlocked": false,
              "serverNowMillis": 1700000000000,
              "extraIgnored": true
            }
        """.trimIndent()

        val summary = parseCodSummaryJson(raw)
        assertEquals(12550L, summary.balanceCentimes)
        assertEquals(3, summary.unsettledCount)
        assertEquals(1, summary.discrepancyOpenCount)
        assertNull(summary.lastDepositCentimes)
        assertNull(summary.lastDepositAtMillis)
        assertNull(summary.capCentimes)
        assertFalse(summary.isDispatchBlocked)
        assertEquals(1700000000000L, summary.serverNowMillis)
    }

    @Test
    fun `parses ledger DTO entries for collection, deposit, and adjustment keeping Long centimes`() {
        val raw = """
            [
              {
                "id": "e1",
                "type": "COLLECTION",
                "amountCentimes": 18000,
                "note": null,
                "method": null,
                "reference": "ref-1",
                "orderNumber": "AWD-501",
                "createdAtMillis": 1700000300000
              },
              {
                "id": "e2",
                "type": "DEPOSIT",
                "amountCentimes": -15000,
                "note": null,
                "method": "BANK_TRANSFER",
                "reference": "ref-2",
                "orderNumber": null,
                "createdAtMillis": 1700000200000
              },
              {
                "id": "e3",
                "type": "ADJUSTMENT",
                "amountCentimes": -500,
                "note": "Rounding correction",
                "method": null,
                "reference": null,
                "orderNumber": null,
                "createdAtMillis": 1700000100000
              }
            ]
        """.trimIndent()

        val entries = parseCodLedgerJson(raw)
        assertEquals(3, entries.size)
        assertEquals(CodLedgerEntryType.COLLECTION, entries[0].type)
        assertEquals(18000L, entries[0].amountCentimes)
        assertEquals("AWD-501", entries[0].orderNumber)

        assertEquals(CodLedgerEntryType.DEPOSIT, entries[1].type)
        assertEquals(-15000L, entries[1].amountCentimes)
        assertEquals(CodDepositMethod.BANK_TRANSFER, entries[1].method)

        assertEquals(CodLedgerEntryType.ADJUSTMENT, entries[2].type)
        assertEquals(-500L, entries[2].amountCentimes)
        assertEquals("Rounding correction", entries[2].note)
    }

    @Test
    fun `evaluates cap states below 80 percent, at or above 80 percent, null cap, and blocked`() {
        fun s(balance: Long, cap: Long?, blocked: Boolean = false) = CodSummary(
            balanceCentimes = balance,
            unsettledCount = 1,
            discrepancyOpenCount = 0,
            lastDepositCentimes = null,
            lastDepositAtMillis = null,
            capCentimes = cap,
            isDispatchBlocked = blocked,
            serverNowMillis = 1000L
        )

        assertEquals(CodCapLevel.NONE, evaluateCodCapLevel(s(5000L, null)))
        assertEquals(CodCapLevel.NONE, evaluateCodCapLevel(s(5000L, 0L)))
        assertEquals(CodCapLevel.NORMAL, evaluateCodCapLevel(s(7999L, 10_000L)))
        assertEquals(CodCapLevel.WARNING, evaluateCodCapLevel(s(8000L, 10_000L)))
        assertEquals(CodCapLevel.WARNING, evaluateCodCapLevel(s(9500L, 10_000L)))
        // Non-divisible cap rounding: 80% of 101 is 80.8 -> 80 is below 80%, 81 is >= 80%.
        assertEquals(CodCapLevel.NORMAL, evaluateCodCapLevel(s(80L, 101L)))
        assertEquals(CodCapLevel.WARNING, evaluateCodCapLevel(s(81L, 101L)))
        assertEquals(CodCapLevel.BLOCKED, evaluateCodCapLevel(s(10_000L, 10_000L, blocked = true)))
        assertEquals(CodCapLevel.BLOCKED, evaluateCodCapLevel(s(500L, null, blocked = true)))

        assertEquals(0, codCapProgressPercent(500L, null))
        assertEquals(79, codCapProgressPercent(7999L, 10_000L))
        assertEquals(80, codCapProgressPercent(8000L, 10_000L))
        assertEquals(100, codCapProgressPercent(15_000L, 10_000L))
    }

    @Test
    fun `ledger paging passes ISO-8601 UTC cursor, deduplicates, and stops on short page`() =
        runTest(testDispatcher) {
            val page1 = listOf(
                CodLedgerEntry("1", CodLedgerEntryType.COLLECTION, 5000L, null, null, null, "AWD-1", 1_700_000_200_000L),
                CodLedgerEntry("2", CodLedgerEntryType.DEPOSIT, -2000L, null, CodDepositMethod.HUB_CASH, null, null, 1_700_000_100_000L)
            )
            val page2 = listOf(
                CodLedgerEntry("2", CodLedgerEntryType.DEPOSIT, -2000L, null, CodDepositMethod.HUB_CASH, null, null, 1_700_000_100_000L),
                CodLedgerEntry("3", CodLedgerEntryType.ADJUSTMENT, 100L, "Fee adj", null, null, null, 1_700_000_050_000L)
            )
            val gateway = FakeCodSettlementGateway(
                summaryResult = CodResult.Success(
                    CodSummary(3100L, 1, 0, -2000L, 1_700_000_100_000L, 10_000L, false, 1_700_000_250_000L)
                ),
                ledgerHandler = { _, before ->
                    if (before == null) CodResult.Success(page1) else CodResult.Success(page2)
                }
            )
            val vm = CodSettlementViewModel(gateway = gateway, ledgerPageSize = 2)
            vm.updateSession(activeRider = true, demoMode = false, networkOnline = true)
            vm.openHistory()
            runCurrent()

            assertEquals(1, gateway.ledgerCalls.size)
            assertEquals(2 to null, gateway.ledgerCalls[0])
            assertTrue(vm.uiState.value.hasMoreLedger)

            vm.loadMoreLedger()
            runCurrent()

            val expectedCursor = formatEpochMillisToIsoUtc(1_700_000_100_000L)
            assertEquals(2, gateway.ledgerCalls.size)
            assertEquals(2 to expectedCursor, gateway.ledgerCalls[1])
            assertEquals(listOf("1", "2", "3"), vm.uiState.value.ledgerItems.map { it.id })
            assertTrue(vm.uiState.value.hasMoreLedger)

            // Return short page -> stops pagination.
            gateway.ledgerHandler = { _, _ -> CodResult.Success(emptyList()) }
            vm.loadMoreLedger()
            runCurrent()
            assertFalse(vm.uiState.value.hasMoreLedger)
        }

    @Test
    fun `offline fallback keeps cached summary in memory and demo mode hides and clears state`() =
        runTest(testDispatcher) {
            val loaded = CodSummary(
                balanceCentimes = 9000L,
                unsettledCount = 2,
                discrepancyOpenCount = 0,
                lastDepositCentimes = -3000L,
                lastDepositAtMillis = 1_700_000_000_000L,
                capCentimes = 10_000L,
                isDispatchBlocked = true,
                serverNowMillis = 1_700_000_100_000L
            )
            val gateway = FakeCodSettlementGateway(summaryResult = CodResult.Success(loaded))
            val vm = CodSettlementViewModel(gateway = gateway, clock = { 1_700_000_100_000L })

            vm.updateSession(activeRider = true, demoMode = false, networkOnline = true)
            runCurrent()
            assertEquals(9000L, vm.uiState.value.summary?.balanceCentimes)
            assertEquals(1_700_000_100_000L, vm.uiState.value.lastUpdatedAtMillis)
            assertFalse(vm.uiState.value.isOfflineShowingCached)
            assertTrue(vm.uiState.value.showHomeBlockedBanner)

            // Go offline -> cached summary stays visible with offline flag, no error wipes it.
            vm.updateSession(activeRider = true, demoMode = false, networkOnline = false)
            vm.refreshSummary()
            runCurrent()
            assertNotNull(vm.uiState.value.summary)
            assertTrue(vm.uiState.value.isOfflineShowingCached)
            assertNull(vm.uiState.value.summaryError)

            // Network failure while online with no cache shows error kind.
            val freshVm = CodSettlementViewModel(
                gateway = FakeCodSettlementGateway(summaryResult = CodResult.Network)
            )
            freshVm.updateSession(activeRider = true, demoMode = false, networkOnline = true)
            runCurrent()
            assertNull(freshVm.uiState.value.summary)
            assertEquals(CodErrorKind.NETWORK, freshVm.uiState.value.summaryError)

            // Demo mode hides card completely and clears cached data without network calls.
            val callsBeforeDemo = gateway.summaryCalls
            vm.updateSession(activeRider = true, demoMode = true, networkOnline = true)
            vm.refreshSummary()
            runCurrent()
            assertFalse(vm.uiState.value.isVisible)
            assertNull(vm.uiState.value.summary)
            assertEquals(callsBeforeDemo, gateway.summaryCalls)
        }

    @Test
    fun `cod settlement strings are non-blank in EN AR and FR`() {
        AppLanguage.entries.forEach { lang ->
            val s = codSettlementStringsFor(lang)
            listOf(
                s.cardTitle,
                s.serverBalanceLabel,
                s.unsettledCountLabel,
                s.lastDepositLabel,
                s.noDepositYet,
                s.discrepancyReviewFormat,
                s.capUsageFormat,
                s.cashLimitReached,
                s.historyButton,
                s.lastUpdatedOfflineFormat,
                s.refreshLabel,
                s.retryLabel,
                s.dismissLabel,
                s.loadingLabel,
                s.errorNetwork,
                s.errorUnauthorized,
                s.errorUnknown,
                s.historyTitle,
                s.historyEmptyTitle,
                s.historyEmptySubtitle,
                s.historyErrorMessage,
                s.typeCollection,
                s.typeDeposit,
                s.typeAdjustment,
                s.methodHubCash,
                s.methodBankTransfer,
                s.methodAgentCollection,
                s.depositMadeLabel,
                s.justNow,
                s.minutesAgoFormat,
                s.hoursAgoFormat,
                s.daysAgoFormat
            ).forEach { value ->
                assertTrue("Blank string for $lang", value.isNotBlank())
            }
        }
        assertEquals(
            "Cash limit reached. Deposit your cash to receive new orders.",
            codSettlementStringsFor(AppLanguage.EN).cashLimitReached
        )
    }
}
