package com.example.ui.screens

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.data.model.RiderAvailability
import com.example.domain.location.LocationPermissionStatus
import com.example.domain.location.RiderCoordinates
import com.example.domain.location.RiderLocationState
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
class LocationPermissionUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allowButton_isDisplayedWhenPermissionMissing() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        locationState = RiderLocationState.PermissionMissing
                    ),
                    riderName = "يوسف",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    onRefreshLocation = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_home_screen")
            .performScrollToNode(hasTestTag("rider_home_location_status"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rider_location_allow_btn").assertIsDisplayed()
    }

    @Test
    fun allowButton_isHiddenWhenLocationAvailable() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.ONLINE_IDLE,
                        locationState = RiderLocationState.Available(
                            coordinates = RiderCoordinates(33.5912, -7.6245),
                            permissionStatus = LocationPermissionStatus(true, true)
                        )
                    ),
                    riderName = "Youssef",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    onRefreshLocation = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_home_screen")
            .performScrollToNode(hasTestTag("rider_home_location_status"))
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("rider_location_allow_btn").fetchSemanticsNodes().size
        )
    }

    @Test
    fun allowButton_isHiddenWhenLocationUnavailable() {
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        locationState = RiderLocationState.Unavailable
                    ),
                    riderName = "Youssef",
                    onNavigateToProfile = {},
                    onGoOnline = {},
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    onRefreshLocation = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_home_screen")
            .performScrollToNode(hasTestTag("rider_home_location_status"))
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("rider_location_allow_btn").fetchSemanticsNodes().size
        )
    }

    @Test
    fun goOnlineWithoutPermission_showsRationaleDialogWithoutBlockingGoOnline() {
        var goOnlineClicks = 0

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                RiderHomeScreen(
                    uiState = RiderUiState(
                        isLoading = false,
                        availability = RiderAvailability.OFFLINE,
                        locationState = RiderLocationState.PermissionMissing
                    ),
                    riderName = "Youssef",
                    onNavigateToProfile = {},
                    onGoOnline = { goOnlineClicks++ },
                    onGoOffline = {},
                    onAcceptOffer = {},
                    onDeclineOffer = {},
                    onExpireOffer = {},
                    onAdvanceDeliveryStage = {},
                    onDismissError = {},
                    onRefreshLocation = {}
                )
            }
        }

        composeRule.onNodeWithTag("rider_go_online_btn").performClick()
        composeRule.waitForIdle()

        assertEquals(1, goOnlineClicks)
        composeRule.onNodeWithTag("location_rationale_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("location_rationale_allow_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("location_rationale_later_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag("location_rationale_dialog").fetchSemanticsNodes().size
        )
    }
}
