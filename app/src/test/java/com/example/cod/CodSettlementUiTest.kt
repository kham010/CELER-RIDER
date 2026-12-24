package com.example.cod

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.domain.cod.CodDepositMethod
import com.example.domain.cod.CodLedgerEntry
import com.example.domain.cod.CodLedgerEntryType
import com.example.domain.cod.CodSummary
import com.example.i18n.AppLanguage
import com.example.ui.components.CodBlockedWarningBanner
import com.example.ui.components.CodCashBalanceCard
import com.example.ui.components.CodLedgerSheetContent
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.CodErrorKind
import com.example.ui.viewmodel.CodSettlementUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CodSettlementUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun summary(
        balanceCentimes: Long = 5000L,
        capCentimes: Long? = 10_000L,
        discrepancyOpenCount: Int = 0,
        isDispatchBlocked: Boolean = false
    ) = CodSummary(
        balanceCentimes = balanceCentimes,
        unsettledCount = 2,
        discrepancyOpenCount = discrepancyOpenCount,
        lastDepositCentimes = -3000L,
        lastDepositAtMillis = 1_700_000_000_000L,
        capCentimes = capCentimes,
        isDispatchBlocked = isDispatchBlocked,
        serverNowMillis = 1_700_000_600_000L
    )

    @Test
    fun `card is hidden when not visible (demo mode)`() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodCashBalanceCard(
                    state = CodSettlementUiState(isVisible = false, summary = summary()),
                    onRefresh = {},
                    onOpenHistory = {}
                )
            }
        }
        composeRule.onNodeWithTag("cod_cash_balance_card").assertDoesNotExist()
    }

    @Test
    fun `card shows server balance label, discrepancy info, cap bar, blocked text, and offline note`() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodCashBalanceCard(
                    state = CodSettlementUiState(
                        isVisible = true,
                        summary = summary(
                            balanceCentimes = 10_000L,
                            capCentimes = 10_000L,
                            discrepancyOpenCount = 2,
                            isDispatchBlocked = true
                        ),
                        lastUpdatedAtMillis = 1_700_000_600_000L,
                        isOfflineShowingCached = true
                    ),
                    onRefresh = {},
                    onOpenHistory = {},
                    currentTimeMillis = 1_700_000_600_000L
                )
            }
        }
        composeRule.onNodeWithTag("cod_server_balance_label").assertIsDisplayed()
        composeRule.onNodeWithText("Server balance").assertIsDisplayed()
        composeRule.onNodeWithText("100.00 MAD").assertIsDisplayed()
        composeRule.onNodeWithTag("cod_cap_progress_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("cod_limit_blocked_message").assertIsDisplayed()
        composeRule.onNodeWithText("Cash limit reached. Deposit your cash to receive new orders.")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("cod_discrepancy_info").assertIsDisplayed()
        composeRule.onNodeWithText("2 deliveries are being reviewed by the team").assertIsDisplayed()
        composeRule.onNodeWithTag("cod_offline_cached_note").assertIsDisplayed()
    }

    @Test
    fun `blocked warning banner on home renders message and dismisses`() {
        var dismissed = false
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodBlockedWarningBanner(onDismiss = { dismissed = true })
            }
        }
        composeRule.onNodeWithText("Cash limit reached. Deposit your cash to receive new orders.")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("cod_blocked_home_banner_dismiss").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun `history sheet renders empty state`() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodLedgerSheetContent(
                    state = CodSettlementUiState(isVisible = true, ledgerItems = emptyList()),
                    onRetry = {},
                    onLoadMore = {}
                )
            }
        }
        composeRule.onNodeWithTag("cod_ledger_empty").assertIsDisplayed()
        composeRule.onNodeWithText("No cash movements yet").assertIsDisplayed()
    }

    @Test
    fun `history sheet renders error state with working retry button`() {
        var retried = false
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodLedgerSheetContent(
                    state = CodSettlementUiState(
                        isVisible = true,
                        ledgerItems = emptyList(),
                        ledgerError = CodErrorKind.NETWORK
                    ),
                    onRetry = { retried = true },
                    onLoadMore = {}
                )
            }
        }
        composeRule.onNodeWithTag("cod_ledger_error").assertIsDisplayed()
        composeRule.onNodeWithTag("cod_ledger_error_retry").performClick()
        assertTrue(retried)
    }

    @Test
    fun `history sheet renders collection, deposit, and adjustment rows`() {
        val entries = listOf(
            CodLedgerEntry("1", CodLedgerEntryType.COLLECTION, 12000L, null, null, null, "AWD-800", 1_700_000_300_000L),
            CodLedgerEntry("2", CodLedgerEntryType.DEPOSIT, -5000L, null, CodDepositMethod.HUB_CASH, null, null, 1_700_000_200_000L),
            CodLedgerEntry("3", CodLedgerEntryType.ADJUSTMENT, 250L, "Manual fee adjustment", null, null, null, 1_700_000_100_000L)
        )
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodLedgerSheetContent(
                    state = CodSettlementUiState(isVisible = true, ledgerItems = entries),
                    onRetry = {},
                    onLoadMore = {}
                )
            }
        }
        composeRule.onNodeWithText("AWD-800").assertIsDisplayed()
        composeRule.onNodeWithText("Hub cash deposit").assertIsDisplayed()
        composeRule.onNodeWithText("-50.00 MAD").assertIsDisplayed()
        composeRule.onNodeWithText("Manual fee adjustment").assertIsDisplayed()
    }
}
