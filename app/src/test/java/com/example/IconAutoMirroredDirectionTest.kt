package com.example

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.LayoutDirection
import com.example.i18n.AppLanguage
import com.example.i18n.sharedUiStringsFor
import com.example.i18n.stringsFor
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.ProfileSettingsUiState
import com.example.ui.screens.WelcomeScreen
import com.example.ui.theme.AwidegTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IconAutoMirroredDirectionTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun migratedDirectionalIcons_enableAutoMirror_andNonDirectionalIconsRemainUnmirrored() {
        val autoMirroredIcons = listOf(
            Icons.AutoMirrored.Filled.ReceiptLong,
            Icons.AutoMirrored.Outlined.ReceiptLong,
            Icons.AutoMirrored.Filled.Chat,
            Icons.AutoMirrored.Filled.Send,
            Icons.AutoMirrored.Filled.Sort,
            Icons.AutoMirrored.Filled.FormatListBulleted,
            Icons.AutoMirrored.Filled.HelpOutline,
            Icons.AutoMirrored.Filled.ArrowBack,
            Icons.AutoMirrored.Filled.ArrowForward,
            Icons.AutoMirrored.Filled.KeyboardArrowRight
        )
        autoMirroredIcons.forEach { icon ->
            assertTrue("${icon.name} should have autoMirror = true", icon.autoMirror)
        }

        val nonDirectionalIcons = listOf(
            Icons.Filled.Search,
            Icons.Filled.Star,
            Icons.Filled.LocationOn,
            Icons.Filled.Call,
            Icons.Filled.Share,
            Icons.Filled.Favorite,
            Icons.Filled.Explore,
            Icons.Filled.ShoppingCart,
            Icons.Filled.Person
        )
        nonDirectionalIcons.forEach { icon ->
            assertFalse("${icon.name} should remain non-mirrored", icon.autoMirror)
        }
    }

    @Test
    fun arabicRtl_resolvesRtlLayoutDirectionAndRendersProfileMirroredIcons() {
        var arDirection: LayoutDirection? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.AR) {
                arDirection = LocalLayoutDirection.current
                ProfileSettingsScreen(
                    state = ProfileSettingsUiState(
                        fullName = "كريم العلمي",
                        email = "karim@awideg.ma",
                        phone = "+212661457890",
                        language = AppLanguage.AR
                    ),
                    onUpdateProfile = { _, _, _ -> },
                    onToggleOrderNotifications = {},
                    onMarkNotificationRead = {},
                    onMarkAllNotificationsRead = {},
                    onSelectLanguage = {},
                    onToggleDarkMode = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Rtl, arDirection)
        composeRule.onNodeWithText(stringsFor(AppLanguage.AR).profileTitle).assertIsDisplayed()
        val arSupportTitle = sharedUiStringsFor(AppLanguage.AR).supportTitle
        composeRule.onNodeWithTag("profile_lazy_column").performScrollToNode(hasText(arSupportTitle))
        composeRule.onNodeWithText(arSupportTitle).assertIsDisplayed()
    }

    @Test
    fun frenchLtr_resolvesLtrLayoutDirectionAndRendersProfileMirroredIcons() {
        var frDirection: LayoutDirection? = null
        val frShared = sharedUiStringsFor(AppLanguage.FR)

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.FR) {
                frDirection = LocalLayoutDirection.current
                ProfileSettingsScreen(
                    state = ProfileSettingsUiState(
                        fullName = "Youssef Benali",
                        email = "youssef@awideg.ma",
                        phone = "+212661457890",
                        language = AppLanguage.FR
                    ),
                    onUpdateProfile = { _, _, _ -> },
                    onToggleOrderNotifications = {},
                    onMarkNotificationRead = {},
                    onMarkAllNotificationsRead = {},
                    onSelectLanguage = {},
                    onToggleDarkMode = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Ltr, frDirection)
        composeRule.onNodeWithText(stringsFor(AppLanguage.FR).profileTitle).assertIsDisplayed()
        composeRule.onNodeWithTag("profile_lazy_column").performScrollToNode(hasText(frShared.supportTitle))
        composeRule.onNodeWithText(frShared.supportTitle).assertIsDisplayed()
    }

    @Test
    fun englishLtr_resolvesLtrLayoutDirectionAndRendersWelcomeMirroredIcons() {
        var enDirection: LayoutDirection? = null

        composeRule.setContent {
            AwidegTheme(language = AppLanguage.EN) {
                enDirection = LocalLayoutDirection.current
                WelcomeScreen(
                    onGetStarted = {},
                    onSelectLanguage = {}
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(3200L)
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Ltr, enDirection)
        composeRule.onNodeWithText(stringsFor(AppLanguage.EN).welcomeTitle).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(stringsFor(AppLanguage.EN).welcomeCta).assertIsDisplayed()
    }
}
