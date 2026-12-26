package com.example

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.RiderDatabase
import com.example.data.mock.SharedNotificationFixtures
import com.example.data.local.PreferencesManager
import com.example.data.model.NotificationType
import com.example.data.repository.AwidegRepository
import com.example.i18n.AppLanguage
import com.example.i18n.sharedUiStringsFor
import com.example.ui.components.NotificationsSheet
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.ProfileSettingsUiState
import com.example.ui.theme.AwidegTheme
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.ui.viewmodel.AwidegViewModel
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class NotificationManagementUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val createdStores = mutableListOf<ViewModelStore>()

    private suspend fun seedTestNotifications(app: Application) {
        val repo = AwidegRepository(app)
        repo.seedInitialDataIfNeeded()
        SharedNotificationFixtures.initialNotifications.forEach { repo.pushNotification(it) }
    }

    private fun createManagedViewModel(app: Application): AwidegViewModel {
        val store = ViewModelStore().also { createdStores += it }
        val factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
        return ViewModelProvider(store, factory)[AwidegViewModel::class.java]
    }

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            createdStores.forEach { it.clear() }
            createdStores.clear()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            val prefs = PreferencesManager(app)
            prefs.setOrderNotificationsEnabled(true)
            prefs.setNotificationsClearedByUser(false)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            createdStores.forEach { it.clear() }
            createdStores.clear()
            shadowOf(Looper.getMainLooper()).idle()
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            val prefs = PreferencesManager(app)
            prefs.setOrderNotificationsEnabled(true)
            prefs.setNotificationsClearedByUser(false)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    private fun waitUntil(timeoutMs: Long = 5000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            composeRule.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        composeRule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `NotificationsSheet preserves read and unread behavior while deleting one notification persists across restart`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking { seedTestNotifications(app) }
        val vm1 = createManagedViewModel(app)

        composeRule.setContent {
            val state by vm1.uiState.collectAsState()
            AwidegTheme(darkTheme = false, language = AppLanguage.EN) {
                NotificationsSheet(
                    notifications = state.notifications,
                    onMarkRead = vm1::markNotificationRead,
                    onMarkAllRead = vm1::markAllNotificationsRead,
                    onDeleteNotification = vm1::deleteNotification,
                    onClearNotifications = vm1::clearNotifications,
                    onDismiss = {}
                )
            }
        }

        waitUntil {
            vm1.uiState.value.notifications.size >= 2 &&
                vm1.uiState.value.notifications.any { !it.isRead }
        }

        val initialCount = vm1.uiState.value.notifications.size
        val firstUnread = vm1.uiState.value.notifications.first { !it.isRead }
        val otherNotif = vm1.uiState.value.notifications.first { it.id != firstUnread.id }

        // Unread dot and Mark all read are visible initially
        composeRule.onNodeWithTag("notification_card_${firstUnread.id}").assertIsDisplayed()
        composeRule.onNodeWithTag("notification_unread_dot_${firstUnread.id}", useUnmergedTree = true)
            .assertExists()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("notifications_mark_all_read_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("notifications_clear_all_btn").assertIsDisplayed()

        // Tap notification card -> marks single notification as read without deleting any
        composeRule.onNodeWithTag("notification_card_${firstUnread.id}").performClick()
        waitUntil { vm1.uiState.value.notifications.first { it.id == firstUnread.id }.isRead }
        composeRule.onNodeWithTag("notification_unread_dot_${firstUnread.id}", useUnmergedTree = true)
            .assertDoesNotExist()
        assertEquals(initialCount, vm1.uiState.value.notifications.size)

        // Delete one notification -> only that notification is removed
        composeRule.onNodeWithTag("delete_notification_${otherNotif.id}").performClick()
        waitUntil {
            vm1.uiState.value.notifications.size == initialCount - 1 &&
                vm1.uiState.value.notifications.none { it.id == otherNotif.id }
        }
        composeRule.onNodeWithTag("notification_card_${otherNotif.id}").assertDoesNotExist()
        composeRule.onNodeWithTag("notification_card_${firstUnread.id}").assertIsDisplayed()

        // Tap Mark all read -> remaining unread notifications become read
        if (vm1.uiState.value.notifications.any { !it.isRead }) {
            composeRule.onNodeWithTag("notifications_mark_all_read_btn").performClick()
            waitUntil { vm1.uiState.value.notifications.all { it.isRead } }
        }
        composeRule.onNodeWithTag("notifications_mark_all_read_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("notifications_clear_all_btn").assertIsDisplayed()

        // Simulate app restart: deleted notification must stay deleted, read flags must persist
        RiderDatabase.resetForTesting()
        val vmRestart = createManagedViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job = GlobalScope.launch(Dispatchers.Main.immediate) { vmRestart.uiState.collect {} }
        try {
            waitUntil {
                vmRestart.uiState.value.notifications.size == initialCount - 1
            }
            assertFalse(vmRestart.uiState.value.notifications.any { it.id == otherNotif.id })
            assertTrue(vmRestart.uiState.value.notifications.all { it.isRead })
        } finally {
            job.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `NotificationsSheet clear-all cancellation keeps items and confirmation clears permanently across restart`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking { AwidegRepository(app).seedInitialDataIfNeeded() }
        val vm1 = createManagedViewModel(app)

        composeRule.setContent {
            val state by vm1.uiState.collectAsState()
            AwidegTheme(darkTheme = false, language = AppLanguage.EN) {
                NotificationsSheet(
                    notifications = state.notifications,
                    onMarkRead = vm1::markNotificationRead,
                    onMarkAllRead = vm1::markAllNotificationsRead,
                    onDeleteNotification = vm1::deleteNotification,
                    onClearNotifications = vm1::clearNotifications,
                    onDismiss = {}
                )
            }
        }

        waitUntil { vm1.uiState.value.notifications.size >= 2 }
        val initialCount = vm1.uiState.value.notifications.size
        val initialUnreadCount = vm1.uiState.value.notifications.count { !it.isRead }

        // Tap Clear all -> confirmation dialog appears
        composeRule.onNodeWithTag("notifications_clear_all_btn").performClick()
        composeRule.onNodeWithText("Clear all notifications?").assertIsDisplayed()
        composeRule.onNodeWithTag("cancel_clear_notifications_btn").assertIsDisplayed()
        composeRule.onNodeWithTag("confirm_clear_notifications_btn").assertIsDisplayed()

        // Cancel confirmation -> nothing deleted, unread count preserved
        composeRule.onNodeWithTag("cancel_clear_notifications_btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Clear all notifications?").assertDoesNotExist()
        assertEquals(initialCount, vm1.uiState.value.notifications.size)
        assertEquals(initialUnreadCount, vm1.uiState.value.notifications.count { !it.isRead })

        // Tap Clear all again and confirm -> all cleared and empty state displayed
        composeRule.onNodeWithTag("notifications_clear_all_btn").performClick()
        composeRule.onNodeWithTag("confirm_clear_notifications_btn").performClick()
        waitUntil { vm1.uiState.value.notifications.isEmpty() }

        composeRule.onNodeWithTag("notifications_empty_state").assertIsDisplayed()
        composeRule.onNodeWithTag("notifications_clear_all_btn").assertDoesNotExist()
        composeRule.onNodeWithTag("notifications_mark_all_read_btn").assertDoesNotExist()

        // Simulate app restart and verify cleared notifications do not reappear
        RiderDatabase.resetForTesting()
        val vmAfterRestart = createManagedViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job = GlobalScope.launch(Dispatchers.Main.immediate) { vmAfterRestart.uiState.collect {} }
        try {
            waitUntil { runBlocking { PreferencesManager(app).isNotificationsClearedByUser() } }
            runBlocking {
                val repo = AwidegRepository(app)
                repo.seedInitialDataIfNeeded()
                assertTrue(repo.notifications.first().isEmpty())
            }
            shadowOf(Looper.getMainLooper()).idleFor(150, TimeUnit.MILLISECONDS)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(vmAfterRestart.uiState.value.notifications.isEmpty())
        } finally {
            job.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test
    fun `ProfileSettingsScreen opens NotificationsSheet wired to delete while respecting order notification preference`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking { AwidegRepository(app).seedInitialDataIfNeeded() }
        val vm = createManagedViewModel(app)

        composeRule.setContent {
            val state by vm.uiState.collectAsState()
            AwidegTheme(darkTheme = false, language = AppLanguage.EN) {
                ProfileSettingsScreen(
                    state = ProfileSettingsUiState(
                        fullName = state.preferences.fullName,
                        email = state.preferences.email,
                        phone = state.preferences.phone,
                        language = state.preferences.language,
                        darkMode = state.preferences.darkMode,
                        orderNotificationsEnabled = state.preferences.orderNotificationsEnabled,
                        notifications = state.notifications,
                        unreadNotificationCount = state.unreadNotificationCount
                    ),
                    onUpdateProfile = { _, _, _ -> },
                    onToggleOrderNotifications = vm::setOrderNotificationsEnabled,
                    onMarkNotificationRead = vm::markNotificationRead,
                    onMarkAllNotificationsRead = vm::markAllNotificationsRead,
                    onDeleteNotification = vm::deleteNotification,
                    onClearNotifications = vm::clearNotifications,
                    onSelectLanguage = {},
                    onToggleDarkMode = {}
                )
            }
        }

        waitUntil {
            vm.uiState.value.notifications.any { it.type == NotificationType.ORDER } &&
                vm.uiState.value.notifications.any { it.type == NotificationType.SYSTEM }
        }

        val orderNotif = vm.uiState.value.notifications.first { it.type == NotificationType.ORDER }
        val systemNotif = vm.uiState.value.notifications.first { it.type == NotificationType.SYSTEM }

        // Disable order notifications via ProfileSettingsScreen switch
        composeRule.onNodeWithTag("profile_lazy_column")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("order_notifications_switch"))
        composeRule.onNodeWithTag("order_notifications_switch").performClick()
        waitUntil {
            !vm.uiState.value.preferences.orderNotificationsEnabled &&
                vm.uiState.value.notifications.none { it.type == NotificationType.ORDER }
        }

        // Open NotificationsSheet via Profile shortcut card
        val enShared = sharedUiStringsFor(AppLanguage.EN)
        composeRule.onNodeWithTag("profile_lazy_column")
            .performScrollToNode(androidx.compose.ui.test.hasTestTag("profile_notifications_shortcut"))
        composeRule.onNodeWithText(enShared.notificationsShortcut).performClick()
        composeRule.waitForIdle()

        // Hidden order notification stays hidden; visible system notification can be deleted
        composeRule.onNodeWithTag("notification_card_${orderNotif.id}").assertDoesNotExist()
        composeRule.onNodeWithTag("notification_card_${systemNotif.id}").assertIsDisplayed()

        composeRule.onNodeWithTag("delete_notification_${systemNotif.id}").performClick()
        waitUntil { vm.uiState.value.notifications.none { it.id == systemNotif.id } }
        composeRule.onNodeWithTag("notification_card_${systemNotif.id}").assertDoesNotExist()

        // Re-enabling order notifications restores retained order notification, while deleted system stays gone
        vm.setOrderNotificationsEnabled(true)
        waitUntil { vm.uiState.value.notifications.any { it.id == orderNotif.id } }
        assertFalse(vm.uiState.value.notifications.any { it.id == systemNotif.id })
    }
}
