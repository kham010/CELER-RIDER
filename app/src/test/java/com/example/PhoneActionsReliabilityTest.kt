package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.i18n.AppLanguage
import com.example.i18n.sharedUiStringsFor
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.ProfileSettingsUiState
import com.example.ui.theme.AwidegTheme
import com.example.ui.viewmodel.AwidegViewModel
import com.example.util.PhoneActionHelper
import com.example.util.PhoneDialOutcome
import com.example.util.ProfileValidator
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneActionsReliabilityTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setProfile("", "", "")
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setProfile("", "", "")
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    private fun registerDialerActivity(app: Application) {
        val shadowPm = shadowOf(app.packageManager)
        val dialerComponent = ComponentName("com.android.dialer", "com.android.dialer.DialtactsActivity")
        shadowPm.addActivityIfNotPresent(dialerComponent)
        val filter = IntentFilter(Intent.ACTION_DIAL).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("tel")
        }
        shadowPm.addIntentFilterForActivity(dialerComponent, filter)
    }

    private fun waitIdle() {
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `valid local and international phone numbers normalize cleanly and open ACTION_DIAL`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        registerDialerActivity(app)

        // Valid Moroccan local number
        val localResult = PhoneActionHelper.openPhoneDialer(app, "0661-45-78-90")
        assertEquals(PhoneDialOutcome.DIAL_OPENED, localResult.outcome)
        assertEquals("0661457890", localResult.normalizedNumber)

        val localIntent = shadowOf(app).nextStartedActivity
        assertNotNull(localIntent)
        assertEquals(Intent.ACTION_DIAL, localIntent.action)
        assertEquals(Uri.fromParts("tel", "0661457890", null), localIntent.data)

        // Valid international format with parentheses, spaces, and bidi directional markers
        val intlResult = PhoneActionHelper.openPhoneDialer(app, "\u202A+1 (415) 555-2671\u202C")
        assertEquals(PhoneDialOutcome.DIAL_OPENED, intlResult.outcome)
        assertEquals("+14155552671", intlResult.normalizedNumber)

        val intlIntent = shadowOf(app).nextStartedActivity
        assertNotNull(intlIntent)
        assertEquals(Intent.ACTION_DIAL, intlIntent.action)
        assertEquals(Uri.fromParts("tel", "+14155552671", null), intlIntent.data)

        // Valid Moroccan international format
        val maResult = PhoneActionHelper.openPhoneDialer(app, "+212 522-31-44-10")
        assertEquals(PhoneDialOutcome.DIAL_OPENED, maResult.outcome)
        assertEquals("+212522314410", maResult.normalizedNumber)

        val maIntent = shadowOf(app).nextStartedActivity
        assertNotNull(maIntent)
        assertEquals(Intent.ACTION_DIAL, maIntent.action)
        assertEquals(Uri.fromParts("tel", "+212522314410", null), maIntent.data)
    }

    @Test
    fun `missing and invalid phone numbers are rejected gracefully without starting any intent`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        registerDialerActivity(app)

        // Missing numbers
        listOf(null, "", "   ", "\u200E\u200F").forEach { missing ->
            val result = PhoneActionHelper.openPhoneDialer(app, missing)
            assertEquals(PhoneDialOutcome.MISSING_NUMBER, result.outcome)
            assertNull(result.normalizedNumber)
            assertNull(shadowOf(app).nextStartedActivity)
        }

        // Invalid numbers
        listOf("123", "not-a-phone", "+212 6AB 11 22 33", "1234567890123456", "+").forEach { invalid ->
            val result = PhoneActionHelper.openPhoneDialer(app, invalid)
            assertEquals("Expected INVALID_NUMBER for $invalid", PhoneDialOutcome.INVALID_NUMBER, result.outcome)
            assertNull(result.normalizedNumber)
            assertNull(shadowOf(app).nextStartedActivity)
        }

        // Localized error messages exist in EN, AR, FR
        AppLanguage.entries.forEach { lang ->
            val strings = sharedUiStringsFor(lang)
            assertTrue(PhoneActionHelper.errorMessageFor(PhoneDialOutcome.MISSING_NUMBER, strings)!!.isNotBlank())
            assertTrue(PhoneActionHelper.errorMessageFor(PhoneDialOutcome.INVALID_NUMBER, strings)!!.isNotBlank())
            assertTrue(PhoneActionHelper.errorMessageFor(PhoneDialOutcome.NO_DIALER_APP, strings)!!.isNotBlank())
            assertNull(PhoneActionHelper.errorMessageFor(PhoneDialOutcome.DIAL_OPENED, strings))
        }
    }

    @Test
    fun `missing dialer application is handled safely without crashing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // No dialer Activity registered in PackageManager
        val result = PhoneActionHelper.openPhoneDialer(app, "+212 6 70 11 22 33")
        assertEquals(PhoneDialOutcome.NO_DIALER_APP, result.outcome)
        assertEquals("+212670112233", result.normalizedNumber)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `ProfileValidator validates full name, optional email, and phone via PhoneValidator`() {
        // Blank name rejected
        val blankName = ProfileValidator.validate("   ", "rider@awideg.ma", "+212 6 61 42 89 10")
        assertFalse(blankName.isValid)
        assertFalse(blankName.isNameValid)

        // Blank email allowed, valid email accepted, malformed email rejected
        val noEmail = ProfileValidator.validate("Khalid Amou", "", "+212 6 61-42-89-10")
        assertTrue(noEmail.isValid)
        assertEquals("", noEmail.normalizedEmail)
        assertEquals("+212661428910", noEmail.normalizedPhone)

        val badEmail = ProfileValidator.validate("Khalid Amou", "not-an-email", "+212 6 61-42-89-10")
        assertFalse(badEmail.isValid)
        assertFalse(badEmail.isEmailValid)

        val valid = ProfileValidator.validate("  Khalid Amou ", " khalid@awideg.ma ", "+212 6 61-42-89-10")
        assertTrue(valid.isValid)
        assertEquals("Khalid Amou", valid.normalizedName)
        assertEquals("khalid@awideg.ma", valid.normalizedEmail)
        assertEquals("+212661428910", valid.normalizedPhone)
    }

    @Test
    fun `ProfileSettingsScreen validates profile fields and hides support dial button when unconfigured`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        registerDialerActivity(app)
        val vm = AwidegViewModel(app)

        // ViewModel rejects invalid profile phone/email/name and normalizes valid input
        assertFalse(vm.updateProfile("Khalid", "khalid@awideg.ma", "123"))
        assertFalse(vm.updateProfile("", "khalid@awideg.ma", "+212 6 61-42-89-10"))
        assertFalse(vm.updateProfile("Khalid", "invalid-email", "+212 6 61-42-89-10"))
        assertTrue(vm.updateProfile("Khalid", "", "+212 6 61-42-89-10"))
        assertTrue(vm.updateProfile("Khalid", "khalid@awideg.ma", "+212 6 61-42-89-10"))

        var savedArgs: Triple<String, String, String>? = null
        val enShared = sharedUiStringsFor(AppLanguage.EN)
        composeRule.setContent {
            AwidegTheme(darkTheme = false, language = AppLanguage.EN) {
                ProfileSettingsScreen(
                    state = ProfileSettingsUiState(
                        fullName = "Amina El Fassi",
                        email = "amina@awideg.ma",
                        phone = "+212 6 61 45 78 90",
                        language = AppLanguage.EN
                    ),
                    onUpdateProfile = { name, email, phone ->
                        savedArgs = Triple(name, email, phone)
                    },
                    onToggleOrderNotifications = {},
                    onMarkNotificationRead = {},
                    onMarkAllNotificationsRead = {},
                    onSelectLanguage = {},
                    onToggleDarkMode = {},
                    supportPhone = null,
                    onCallSupport = null
                )
            }
        }
        waitIdle()

        // No invented support phone button when supportPhone is null
        composeRule.onNodeWithTag("support_call_button").assertDoesNotExist()

        // Open EditProfileDialog, enter invalid name/email/phone -> blocked with localized error messages
        composeRule.onNodeWithContentDescription(enShared.editProfile).performClick()
        waitIdle()
        composeRule.onNodeWithTag("profile_name_input").performTextReplacement("   ")
        composeRule.onNodeWithTag("profile_email_input").performTextReplacement("bad-email")
        composeRule.onNodeWithTag("profile_phone_input").performTextReplacement("bad-phone")
        composeRule.onNodeWithTag("save_profile_button").performClick()
        waitIdle()

        assertNull(savedArgs)
        composeRule.onNodeWithText(enShared.invalidNameError).assertIsDisplayed()
        composeRule.onNodeWithText(enShared.invalidEmailError).assertIsDisplayed()
        composeRule.onNodeWithText(enShared.invalidPhoneNumberError).assertIsDisplayed()

        // Fix name, clear optional email, enter valid international phone -> normalized and saved cleanly
        composeRule.onNodeWithTag("profile_name_input").performTextReplacement("Youssef Rider")
        composeRule.onNodeWithTag("profile_email_input").performTextReplacement("")
        composeRule.onNodeWithTag("profile_phone_input").performTextReplacement("+212 6 70-11-22-33")
        composeRule.onNodeWithTag("save_profile_button").performClick()
        waitIdle()

        val captured = requireNotNull(savedArgs)
        assertEquals("Youssef Rider", captured.first)
        assertEquals("", captured.second)
        assertEquals("+212670112233", captured.third)
    }

    @Test
    fun `ProfileSettingsScreen support call button opens ACTION_DIAL when configured`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        registerDialerActivity(app)
        var outcome: PhoneDialOutcome? = null

        composeRule.setContent {
            AwidegTheme(darkTheme = false, language = AppLanguage.FR) {
                ProfileSettingsScreen(
                    state = ProfileSettingsUiState(
                        fullName = "Karim Rider",
                        email = "karim@awideg.ma",
                        phone = "+212 6 61 45 78 90",
                        language = AppLanguage.FR
                    ),
                    onUpdateProfile = { _, _, _ -> },
                    onToggleOrderNotifications = {},
                    onMarkNotificationRead = {},
                    onMarkAllNotificationsRead = {},
                    onSelectLanguage = {},
                    onToggleDarkMode = {},
                    supportPhone = "+212 522-48-19-20",
                    onCallSupport = { phone ->
                        outcome = PhoneActionHelper.openPhoneDialer(app, phone).outcome
                    }
                )
            }
        }
        waitIdle()

        composeRule.onNodeWithTag("profile_lazy_column")
            .performScrollToNode(hasTestTag("support_call_button"))
        composeRule.onNodeWithTag("support_call_button").assertIsDisplayed().performClick()
        waitIdle()

        assertEquals(PhoneDialOutcome.DIAL_OPENED, outcome)
        val started = shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_DIAL, started.action)
        assertEquals(Uri.fromParts("tel", "+212522481920", null), started.data)
    }

    @Test
    fun `PreferencesManager defaults have no hardcoded rider identity and ProfileSettingsScreen handles unset profile`(): Unit = runBlocking {
        val modelDefaults = com.example.data.local.UserPreferences()
        assertEquals("", modelDefaults.fullName)
        assertEquals("", modelDefaults.email)
        assertEquals("", modelDefaults.phone)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = PreferencesManager(app).currentPreferences()
        assertEquals("", prefs.fullName)
        assertEquals("", prefs.email)
        assertEquals("", prefs.phone)

        val frShared = sharedUiStringsFor(AppLanguage.FR)
        composeRule.setContent {
            AwidegTheme(darkTheme = false, language = AppLanguage.FR) {
                ProfileSettingsScreen(
                    state = ProfileSettingsUiState(
                        fullName = prefs.fullName,
                        email = prefs.email,
                        phone = prefs.phone,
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
        waitIdle()
        composeRule.onNodeWithText(frShared.localProfileUnsetName).assertIsDisplayed()
        composeRule.onNodeWithText(frShared.localProfileLocalOnlyNote).assertIsDisplayed()
    }
}
