package com.example.onboarding

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.example.domain.auth.RiderAccountStatus
import com.example.domain.auth.RiderProfile
import com.example.domain.onboarding.RiderDocumentType
import com.example.i18n.AppLanguage
import com.example.ui.onboarding.ProfileSetupScreen
import com.example.ui.onboarding.ProfileSetupViewModel
import com.example.ui.theme.AwidegTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ProfileSetupScreenUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun renderScreen(
        profile: RiderProfile,
        uploaded: Set<RiderDocumentType> = emptySet()
    ) {
        val repo = FakeRiderOnboardingRepository(initialUploadedDocs = uploaded)
        val vm = ProfileSetupViewModel(
            initialProfile = profile,
            repository = repo,
            autoLoadDocuments = false
        )
        composeRule.setContent {
            AwidegTheme(darkTheme = true, language = AppLanguage.EN) {
                ProfileSetupScreen(
                    profile = profile,
                    onSignOut = {},
                    onSubmittedToReview = {},
                    onEmailNotConfirmed = {},
                    repository = repo,
                    setupViewModel = vm
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `REJECTED profile displays rejection reason prominently at top`() {
        renderScreen(
            RiderProfile(
                id = "rider-1",
                fullName = "Amine",
                phone = "+212612345678",
                city = "Rabat",
                vehicleType = "SCOOTER",
                accountStatus = RiderAccountStatus.REJECTED,
                rejectionReason = "Blurry national ID photo"
            )
        )
        composeRule.onNodeWithTag("auth_status_rejected_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_rejection_reason_card").assertIsDisplayed()
        composeRule.onNodeWithText("Blurry national ID photo").assertIsDisplayed()
    }

    @Test
    fun `BICYCLE displays exactly 3 required document cards`() {
        renderScreen(
            RiderProfile(
                id = "rider-2",
                fullName = "Salma",
                phone = "+212612345678",
                city = "Casablanca",
                vehicleType = "BICYCLE",
                accountStatus = RiderAccountStatus.PROFILE_INCOMPLETE,
                rejectionReason = null
            )
        )
        RiderDocumentType.BICYCLE_REQUIRED.forEach { doc ->
            composeRule.onNodeWithTag("onboarding_doc_card_${doc.name}").performScrollTo().assertIsDisplayed()
        }
        composeRule.onNodeWithTag("onboarding_doc_card_${RiderDocumentType.DRIVING_LICENSE.name}").assertDoesNotExist()
        composeRule.onNodeWithTag("onboarding_doc_card_${RiderDocumentType.VEHICLE_REGISTRATION.name}").assertDoesNotExist()
        composeRule.onNodeWithTag("onboarding_submit_review_btn").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun `MOTORCYCLE displays all 5 required document cards`() {
        renderScreen(
            RiderProfile(
                id = "rider-3",
                fullName = "Karim",
                phone = "+212612345678",
                city = "Marrakech",
                vehicleType = "MOTORCYCLE",
                accountStatus = RiderAccountStatus.PROFILE_INCOMPLETE,
                rejectionReason = null
            )
        )
        RiderDocumentType.MOTORIZED_REQUIRED.forEach { doc ->
            composeRule.onNodeWithTag("onboarding_doc_card_${doc.name}").performScrollTo().assertIsDisplayed()
        }
        composeRule.onNodeWithTag("onboarding_submit_review_btn").performScrollTo().assertIsNotEnabled()
    }
}
