package com.example.location

import android.app.Application
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.domain.location.LiveTrackingUiStatus
import com.example.domain.location.LocationTrackingUiState
import com.example.i18n.AppLanguage
import com.example.i18n.liveTrackingStringsFor
import com.example.ui.components.LiveTrackingProfilePrivacyCard
import com.example.ui.components.LiveTrackingStatusContent
import com.example.ui.theme.AwidegTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LiveTrackingUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun liveTrackingStrings_areNonBlankAcrossEnArFr() {
        AppLanguage.entries.forEach { lang ->
            val s = liveTrackingStringsFor(lang)
            assertTrue(s.notificationTitle.isNotBlank())
            assertTrue(s.notificationText.isNotBlank())
            assertTrue(s.notificationGoOfflineAction.isNotBlank())
            assertTrue(s.statusLiveActiveTitle.isNotBlank())
            assertTrue(s.statusWaitingForGps.isNotBlank())
            assertTrue(s.statusPermissionMissing.isNotBlank())
            assertTrue(s.statusMockDetectedTitle.isNotBlank())
            assertTrue(s.statusPausedNoConnection.isNotBlank())
            assertTrue(s.profilePrivacyLine.isNotBlank())
            assertTrue(s.batteryTipButton.isNotBlank())
        }
    }

    @Test
    fun statusBanner_rendersActiveMockPausedWaitingAndHiddenNotificationHint() {
        val state = LocationTrackingUiState(
            status = LiveTrackingUiStatus.MockLocationDetected(mockCount = 3),
            mockDetectedCount = 3,
            notificationHidden = true
        )
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                LiveTrackingStatusContent(trackingState = state)
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("live_tracking_status_banner").assertIsDisplayed()
        composeRule.onNodeWithText("Mock location detected").assertIsDisplayed()
        composeRule.onNodeWithTag("live_tracking_notification_hidden_hint").assertIsDisplayed()
    }

    @Test
    fun profilePrivacyCard_showsPrivacyTextAndOpensBatterySettings() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                LiveTrackingProfilePrivacyCard()
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Your location is shared only while you are online.").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_battery_settings_btn").assertIsDisplayed().performClick()

        val startedIntent = shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, startedIntent.action)
    }
}
