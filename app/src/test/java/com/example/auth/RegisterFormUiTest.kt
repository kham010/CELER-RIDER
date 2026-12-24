package com.example.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.i18n.AppLanguage
import com.example.ui.auth.RegisterScreen
import com.example.ui.theme.AwidegTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RegisterFormUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `RegisterScreen blocks invalid email, invalid phone, short password, and mismatched confirm`() {
        var submittedEmail: String? = null
        var submittedPhone: String? = null

        composeRule.setContent {
            AwidegTheme(darkTheme = true, language = AppLanguage.EN) {
                RegisterScreen(
                    isLoading = false,
                    error = null,
                    onSignUp = { email, _, _, phone ->
                        submittedEmail = email
                        submittedPhone = phone
                    },
                    onBackToLoginClick = {}
                )
            }
        }

        // Submit with all invalid values
        composeRule.onNodeWithTag("auth_register_email_input").performTextInput("not-an-email")
        composeRule.onNodeWithTag("auth_register_phone_input").performTextInput("1234")
        composeRule.onNodeWithTag("auth_register_password_input").performTextInput("short")
        composeRule.onNodeWithTag("auth_register_confirm_input").performTextInput("different")
        composeRule.onNodeWithTag("auth_register_submit_btn").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertNull(submittedEmail)
        assertNull(submittedPhone)
        composeRule.onNodeWithTag("auth_register_email_error", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_register_phone_error", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_register_password_error", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_register_confirm_error", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `RegisterScreen submits normalized email and phone when all fields are valid`() {
        var submittedEmail: String? = null
        var submittedPhone: String? = null
        var submittedPassword: String? = null

        composeRule.setContent {
            AwidegTheme(darkTheme = true, language = AppLanguage.EN) {
                RegisterScreen(
                    isLoading = false,
                    error = null,
                    onSignUp = { email, password, _, phone ->
                        submittedEmail = email
                        submittedPassword = password
                        submittedPhone = phone
                    },
                    onBackToLoginClick = {}
                )
            }
        }

        composeRule.onNodeWithTag("auth_register_email_input").performTextInput("  rider@awideg.ma ")
        composeRule.onNodeWithTag("auth_register_phone_input").performTextInput("+212 612-345-678")
        composeRule.onNodeWithTag("auth_register_password_input").performTextInput("strongPass1")
        composeRule.onNodeWithTag("auth_register_confirm_input").performTextInput("strongPass1")
        composeRule.onNodeWithTag("auth_register_submit_btn").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals("rider@awideg.ma", submittedEmail)
        assertEquals("+212612345678", submittedPhone)
        assertEquals("strongPass1", submittedPassword)
    }
}
