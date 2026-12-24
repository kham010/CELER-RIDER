package com.example.auth

import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderAuthResult
import com.example.domain.auth.RiderProfile
import com.example.domain.auth.RiderSessionState
import com.example.i18n.AppLanguage
import com.example.ui.auth.AuthGate
import com.example.ui.auth.AuthViewModel
import com.example.ui.theme.AwidegTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AuthGateRoutingTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun profileWithStatus(
        status: RiderAccountStatus,
        rejectionReason: String? = null
    ) = RiderProfile(
        id = "rider-42",
        fullName = "Youssef",
        phone = "+212612345678",
        city = "Marrakech",
        vehicleType = "motorcycle",
        accountStatus = status,
        rejectionReason = rejectionReason
    )

    private fun renderGate(repo: FakeRiderAuthRepository, language: AppLanguage = AppLanguage.EN) {
        val vm = AuthViewModel(repository = repo, isDebugBuild = false)
        composeRule.setContent {
            AwidegTheme(darkTheme = true, language = language) {
                AuthGate(repository = repo, authViewModel = vm) { _, _ ->
                    Text(
                        text = "ACTIVE_APP_CONTENT",
                        modifier = Modifier.testTag("active_app_content_marker")
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `unauthenticated session routes to LoginScreen`() {
        val repo = FakeRiderAuthRepository(initialSession = RiderSessionState.Unauthenticated)
        renderGate(repo)
        composeRule.onNodeWithTag("auth_login_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("active_app_content_marker").assertDoesNotExist()
    }

    @Test
    fun `authenticated user without riders row shows NotRiderAccount screen`() {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Authenticated("user-99", "customer@awideg.ma"),
            profileResult = RiderAuthResult.Success(null)
        )
        renderGate(repo)
        composeRule.onNodeWithTag("auth_status_not_rider_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_status_sign_out_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("active_app_content_marker").assertDoesNotExist()
    }

    @Test
    fun `PROFILE_INCOMPLETE routes to profile incomplete screen with sign out`() {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Authenticated("rider-42", "rider@awideg.ma"),
            profileResult = RiderAuthResult.Success(profileWithStatus(RiderAccountStatus.PROFILE_INCOMPLETE))
        )
        renderGate(repo)
        composeRule.onNodeWithTag("auth_status_profile_incomplete_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_status_sign_out_btn").assertIsDisplayed()
    }

    @Test
    fun `PENDING_REVIEW routes to review screen with refresh button`() {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Authenticated("rider-42", "rider@awideg.ma"),
            profileResult = RiderAuthResult.Success(profileWithStatus(RiderAccountStatus.PENDING_REVIEW))
        )
        renderGate(repo)
        composeRule.onNodeWithTag("auth_status_pending_review_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_status_refresh_btn").assertIsDisplayed()
    }

    @Test
    fun `REJECTED routes to rejected screen and displays rejection reason`() {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Authenticated("rider-42", "rider@awideg.ma"),
            profileResult = RiderAuthResult.Success(
                profileWithStatus(RiderAccountStatus.REJECTED, rejectionReason = "Expired driver license")
            )
        )
        renderGate(repo)
        composeRule.onNodeWithTag("auth_status_rejected_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_rejection_reason_card").assertIsDisplayed()
        composeRule.onNodeWithText("Expired driver license").assertIsDisplayed()
    }

    @Test
    fun `SUSPENDED routes to suspended screen`() {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Authenticated("rider-42", "rider@awideg.ma"),
            profileResult = RiderAuthResult.Success(profileWithStatus(RiderAccountStatus.SUSPENDED))
        )
        renderGate(repo)
        composeRule.onNodeWithTag("auth_status_suspended_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_status_sign_out_btn").assertIsDisplayed()
    }

    @Test
    fun `ACTIVE routes to existing app content`() {
        val repo = FakeRiderAuthRepository(
            initialSession = RiderSessionState.Authenticated("rider-42", "rider@awideg.ma"),
            profileResult = RiderAuthResult.Success(profileWithStatus(RiderAccountStatus.ACTIVE))
        )
        renderGate(repo)
        composeRule.onNodeWithTag("active_app_content_marker").assertIsDisplayed()
    }
}
