package com.example.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.data.model.ActiveDelivery
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.i18n.AppLanguage
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.RiderUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CodCashInputUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val pickup = LocationPoint("Kitchen", "10 Rue de Fes", 33.59, -7.62, "Chef")
    private val dropoff = LocationPoint("Customer", "25 Bd Zerktouni", 33.58, -7.63, "Nadia")

    private fun sampleDelivery(
        paymentType: DeliveryPaymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
        expectedCodCentimes: Long = 12050L,
        reportedCashCollectedCentimes: Long? = null
    ) = ActiveDelivery(
        deliveryId = "del_ui_cod_1",
        orderNumber = "AW-901",
        stage = DeliveryStage.ARRIVED_AT_DROPOFF,
        pickupLocation = pickup,
        dropoffLocation = dropoff,
        paymentType = paymentType,
        expectedCodCentimes = expectedCodCentimes,
        baseDeliveryFeeCentimes = 1500L,
        tipCentimes = 300L,
        itemCount = 2,
        itemSummary = "2x Tajine",
        acceptedAtMillis = 1_000L,
        reportedCashCollectedCentimes = reportedCashCollectedCentimes,
        codCollectionStatus = if (reportedCashCollectedCentimes != null) {
            CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED
        } else {
            CodCollectionStatus.UNKNOWN_UNREPORTED
        }
    )

    @Test
    fun codDelivery_showsCardAndDisablesVerificationUntilConfirmed() {
        var reportedAmount: Long? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        activeDelivery = sampleDelivery(
                            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                            expectedCodCentimes = 12050L,
                            reportedCashCollectedCentimes = null
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    onReportCodCashCollected = { reportedAmount = it },
                    initialMode = VerificationScreenMode.OTP_ENTRY
                )
            }
        }

        composeRule.onNodeWithTag("cod_cash_card").assertIsDisplayed()
        composeRule.onNodeWithTag("cod_expected_amount_text").assertTextContains("120.50 MAD", substring = true)

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_mode_selector"))
        composeRule.onNodeWithTag("verification_tab_qr").assertIsNotEnabled()
        composeRule.onNodeWithTag("verification_tab_otp").assertIsNotEnabled()
        composeRule.onNodeWithTag("verification_tab_exceptional").assertIsNotEnabled()

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_otp_submit_btn"))
        composeRule.onNodeWithTag("verification_otp_submit_btn").assertIsNotEnabled()

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("cod_cash_card"))
        composeRule.onNodeWithTag("cod_collect_full_btn").performClick()
        composeRule.waitForIdle()
        assertEquals(12050L, reportedAmount)
    }

    @Test
    fun codDelivery_afterConfirmation_showsRecordedStatusAndEnablesVerification() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        activeDelivery = sampleDelivery(
                            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                            expectedCodCentimes = 12050L,
                            reportedCashCollectedCentimes = 12050L
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    onReportCodCashCollected = {},
                    initialMode = VerificationScreenMode.EXCEPTIONAL_DELIVERY
                )
            }
        }

        composeRule.onNodeWithTag("cod_confirmed_status_text")
            .assertIsDisplayed()
            .assertTextContains("120.50 MAD", substring = true)
        composeRule.onNodeWithTag("cod_edit_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("verification_tab_qr").assertIsEnabled()
        composeRule.onNodeWithTag("verification_tab_otp").assertIsEnabled()
        composeRule.onNodeWithTag("verification_tab_exceptional").assertIsEnabled()

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("verification_exceptional_submit_btn"))
        composeRule.onNodeWithTag("verification_exceptional_submit_btn").assertIsEnabled()
    }

    @Test
    fun prepaidDelivery_hidesCodCardAndKeepsVerificationEnabled() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        activeDelivery = sampleDelivery(
                            paymentType = DeliveryPaymentType.PREPAID,
                            expectedCodCentimes = 0L,
                            reportedCashCollectedCentimes = 0L
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    onReportCodCashCollected = {},
                    initialMode = VerificationScreenMode.EXCEPTIONAL_DELIVERY
                )
            }
        }

        assertEquals(0, composeRule.onAllNodesWithTag("cod_cash_card").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("verification_tab_qr").assertIsEnabled()
        composeRule.onNodeWithTag("verification_tab_otp").assertIsEnabled()
        composeRule.onNodeWithTag("verification_tab_exceptional").assertIsEnabled()
    }

    @Test
    fun differentAmountFlow_showsDiscrepancyWarningAndReasons() {
        var reportedAmount: Long? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                DeliveryVerificationScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        activeDelivery = sampleDelivery(
                            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
                            expectedCodCentimes = 12050L,
                            reportedCashCollectedCentimes = null
                        )
                    ),
                    onBack = {},
                    onSubmitQrPayload = {},
                    onSubmitOtp = {},
                    onRetryPendingVerification = {},
                    onReportExceptionalDelivery = { _, _ -> },
                    onClearFeedback = {},
                    onReportCodCashCollected = { reportedAmount = it }
                )
            }
        }

        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("cod_cash_card"))
        composeRule.onNodeWithTag("cod_different_amount_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("verification_scroll_list")
            .performScrollToNode(hasTestTag("cod_cash_card"))
        composeRule.onNodeWithTag("cod_custom_amount_input").performTextInput("100.00")
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("cod_diff_preview_text").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cod_discrepancy_warning")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("cod_reason_CUSTOMER_SHORTAGE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("cod_confirm_custom_btn").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(10000L, reportedAmount)
    }
}
