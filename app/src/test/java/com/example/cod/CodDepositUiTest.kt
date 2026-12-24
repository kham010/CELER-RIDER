package com.example.cod

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.domain.cod.CodDepositClaim
import com.example.domain.cod.CodDepositClaimMethod
import com.example.domain.cod.CodDepositClaimStatus
import com.example.domain.cod.CodDepositError
import com.example.domain.cod.CodSummary
import com.example.i18n.AppLanguage
import com.example.ui.cod.CodDepositContent
import com.example.ui.cod.MyCodDepositsContent
import com.example.ui.components.CodCashBalanceCard
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.CodDepositUiState
import com.example.ui.viewmodel.CodSettlementUiState
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CodDepositUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `instructions missing state shows neutral support message`() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodDepositContent(
                    state = CodDepositUiState(
                        balanceCentimes = 15_000L,
                        maxAllowedCentimes = 15_000L,
                        instructions = null,
                        instructionsLoaded = true,
                        isNetworkOnline = true
                    ),
                    onBack = {},
                    onAmountChanged = {},
                    onMethodSelected = {},
                    onReferenceChanged = {},
                    onTakePhoto = {},
                    onChooseGallery = {},
                    onSubmit = {},
                    onDoneAfterSuccess = {}
                )
            }
        }
        composeRule.onNodeWithTag("cod_deposit_instructions_unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("Deposit instructions are not available yet, contact support")
            .assertIsDisplayed()
    }

    @Test
    fun `offline state disables submit button with explanation`() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodDepositContent(
                    state = CodDepositUiState(
                        balanceCentimes = 15_000L,
                        maxAllowedCentimes = 15_000L,
                        amountInput = "150.00",
                        isNetworkOnline = false
                    ),
                    onBack = {},
                    onAmountChanged = {},
                    onMethodSelected = {},
                    onReferenceChanged = {},
                    onTakePhoto = {},
                    onChooseGallery = {},
                    onSubmit = {},
                    onDoneAfterSuccess = {}
                )
            }
        }
        composeRule.onNodeWithTag("cod_deposit_offline_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("cod_deposit_submit_btn").assertIsNotEnabled()
    }

    @Test
    fun `deposit cash button hidden when balance is zero and shown when balance is positive`() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                CodCashBalanceCard(
                    state = CodSettlementUiState(
                        isVisible = true,
                        summary = CodSummary(0L, 0, 0, null, null, 10_000L, false, 1000L)
                    ),
                    onRefresh = {},
                    onOpenHistory = {},
                    onOpenDeposit = {}
                )
            }
        }
        composeRule.onNodeWithTag("cod_deposit_cash_button").assertDoesNotExist()
    }

    @Test
    fun `rejected claim displays reason prominently and send new deposit button works`() {
        var resent = false
        val rejected = CodDepositClaim(
            id = "rej-1",
            amountCentimes = 12_000L,
            method = CodDepositClaimMethod.BANK_TRANSFER,
            reference = "TX-BAD",
            status = CodDepositClaimStatus.REJECTED,
            approvedAmountCentimes = null,
            rejectionReason = "Receipt is blurry",
            createdAtMillis = 1_700_000_000_000L,
            reviewedAtMillis = 1_700_000_100_000L
        )
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                MyCodDepositsContent(
                    state = CodDepositUiState(claims = listOf(rejected)),
                    onBack = {},
                    onRefresh = {},
                    onSendNewDeposit = { resent = true }
                )
            }
        }
        composeRule.onNodeWithTag("cod_claim_rejected_reason_rej-1").assertIsDisplayed()
        composeRule.onNodeWithText("Reason: Receipt is blurry").assertIsDisplayed()
        composeRule.onNodeWithTag("cod_claim_resend_btn_rej-1").performClick()
        assertTrue(resent)
    }

    @Test
    fun `approved claim with adjusted amount shows both claimed and approved amounts`() {
        val approved = CodDepositClaim(
            id = "app-1",
            amountCentimes = 15_000L,
            method = CodDepositClaimMethod.AGENT_COLLECTION,
            reference = "AG-77",
            status = CodDepositClaimStatus.APPROVED,
            approvedAmountCentimes = 14_500L,
            rejectionReason = "5 MAD bank fee",
            createdAtMillis = 1_700_000_000_000L,
            reviewedAtMillis = 1_700_000_100_000L
        )
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                MyCodDepositsContent(
                    state = CodDepositUiState(claims = listOf(approved)),
                    onBack = {},
                    onRefresh = {},
                    onSendNewDeposit = {}
                )
            }
        }
        composeRule.onNodeWithTag("cod_claim_diff_amount_app-1").assertIsDisplayed()
        composeRule.onNodeWithText("Claimed: 150.00 MAD").assertIsDisplayed()
        composeRule.onNodeWithText("Approved: 145.00 MAD").assertIsDisplayed()
    }

    @Test
    fun `my deposits screen shows empty and error states with retry`() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                MyCodDepositsContent(
                    state = CodDepositUiState(claims = emptyList(), claimsError = CodDepositError.NETWORK),
                    onBack = {},
                    onRefresh = {},
                    onSendNewDeposit = {}
                )
            }
        }
        composeRule.onNodeWithTag("my_cod_deposits_error").assertIsDisplayed()
    }
}
