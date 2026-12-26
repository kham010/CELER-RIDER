package com.example

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.RiderDatabase
import com.example.data.local.PreferencesManager
import com.example.data.local.toEntity
import com.example.data.mock.SharedNotificationFixtures
import com.example.data.model.AppNotification
import com.example.data.model.NotificationType
import com.example.data.repository.AwidegRepository
import com.example.domain.NotificationPreferencesPolicy
import com.example.i18n.AppLanguage
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.ProfileSettingsUiState
import com.example.ui.theme.AwidegTheme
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
class NotificationPreferencesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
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
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private suspend fun seedTestNotifications(repo: AwidegRepository) {
        repo.seedInitialDataIfNeeded()seedTestNotifications(repo)
        SharedNotificationFixtures.initialNotifications.forEach { repo.pushNotification(it) }
    }

    private fun sampleOrderNotification(
        id: String,
        title: String = "Delivery update $id",
        orderId: String = "ord_$id",
        createdAtMillis: Long = System.currentTimeMillis()
    ): AppNotification = AppNotification(
        id = id,
        title = title,
        body = "Route update for $orderId",
        type = NotificationType.ORDER,
        createdAtMillis = createdAtMillis,
        orderId = orderId
    )

    @Test
    fun `order toggle hides and blocks ORDER notifications without deleting Room history`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = AwidegRepository(app)
        val dao = RiderDatabase.getInstance(app).riderDao()
        seedTestNotifications(repo)

        repo.pushNotification(sampleOrderNotification("notif_ord_before"))

        val vm = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job = GlobalScope.launch(Dispatchers.Main.immediate) { vm.uiState.collect {} }
        try {
            waitUntil { vm.uiState.value.notifications.any { it.id == "notif_ord_before" } }
            assertTrue(vm.uiState.value.preferences.orderNotificationsEnabled)

            // Disable order notifications -> old order notifications are hidden immediately, NOT deleted from Room
            vm.setOrderNotificationsEnabled(false)
            waitUntil {
                !vm.uiState.value.preferences.orderNotificationsEnabled &&
                    vm.uiState.value.notifications.none { it.type == NotificationType.ORDER }
            }

            val storedWhileDisabled = dao.observeNotifications().first()
            assertTrue(storedWhileDisabled.any { it.id == "notif_ord_before" })
            assertTrue(storedWhileDisabled.any { it.id == "notif_1" })

            // New ORDER notifications are blocked while preference is off
            repo.pushNotification(sampleOrderNotification("notif_ord_blocked"))
            assertFalse(dao.observeNotifications().first().any { it.id == "notif_ord_blocked" })

            // Re-enable order notifications -> preserved historical notification reappears; blocked one never existed
            vm.setOrderNotificationsEnabled(true)
            waitUntil {
                vm.uiState.value.preferences.orderNotificationsEnabled &&
                    vm.uiState.value.notifications.any { it.id == "notif_ord_before" }
            }
            val visibleAfterReenable = vm.uiState.value.notifications
            assertTrue(visibleAfterReenable.any { it.id == "notif_1" })
            assertFalse(visibleAfterReenable.any { it.id == "notif_ord_blocked" })

            // New order notification created after re-enabling immediately persists and appears
            repo.pushNotification(sampleOrderNotification("notif_ord_after"))
            waitUntil { vm.uiState.value.notifications.any { it.id == "notif_ord_after" } }
            assertTrue(dao.observeNotifications().first().any { it.id == "notif_ord_after" })
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `Customer PROMO notifications are excluded from Rider seeds, blocked on push, and filtered out`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = AwidegRepository(app)
        val dao = RiderDatabase.getInstance(app).riderDao()
        val prefs = PreferencesManager(app).currentPreferences()

        assertTrue(SharedNotificationFixtures.initialNotifications.none { it.type == NotificationType.PROMO })
        assertFalse(NotificationPreferencesPolicy.isTypeEnabled(NotificationType.PROMO, prefs))

        seedTestNotifications(repo)
        val promoAttempt = AppNotification(
            id = "notif_promo_blocked",
            title = "Customer Promo",
            body = "10% off food order",
            type = NotificationType.PROMO,
            createdAtMillis = System.currentTimeMillis() + 5_000L
        )
        repo.pushNotification(promoAttempt)
        assertFalse(dao.observeNotifications().first().any { it.id == "notif_promo_blocked" })

        // Even if a legacy PROMO row already exists in Room, Rider policy hides it cleanly
        dao.upsertNotification(
            AppNotification(
                id = "notif_legacy_promo",
                title = "Legacy Promo",
                body = "Should stay hidden in Rider",
                type = NotificationType.PROMO,
                createdAtMillis = System.currentTimeMillis() + 10_000L
            ).toEntity()
        )
        val visible = repo.notifications.first()
        assertFalse(visible.any { it.type == NotificationType.PROMO })
        assertTrue(visible.any { it.type == NotificationType.ORDER })
        assertTrue(visible.any { it.type == NotificationType.SYSTEM })
    }

    @Test
    fun `system notifications stay active when order notifications toggle is disabled`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = AwidegRepository(app)
        seedTestNotifications(repo)

        val vm = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job = GlobalScope.launch(Dispatchers.Main.immediate) { vm.uiState.collect {} }
        try {
            waitUntil { vm.uiState.value.notifications.size == SharedNotificationFixtures.initialNotifications.size }

            vm.setOrderNotificationsEnabled(false)
            waitUntil {
                !vm.uiState.value.preferences.orderNotificationsEnabled &&
                    vm.uiState.value.notifications.size == 1
            }

            assertEquals(NotificationType.SYSTEM, vm.uiState.value.notifications.single().type)
            assertEquals("notif_3", vm.uiState.value.notifications.single().id)

            repo.pushNotification(
                AppNotification(
                    id = "notif_sys_alert",
                    title = "App Update",
                    body = "Scheduled maintenance complete.",
                    type = NotificationType.SYSTEM,
                    createdAtMillis = System.currentTimeMillis() + 20_000L
                )
            )
            waitUntil { vm.uiState.value.notifications.any { it.id == "notif_sys_alert" } }
            assertEquals(2, vm.uiState.value.notifications.size)
            assertTrue(vm.uiState.value.notifications.all { it.type == NotificationType.SYSTEM })
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `order notification preference persists across app restart and continues gating new events`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedTestNotifications(AwidegRepository(app))
        val vm1 = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job1 = GlobalScope.launch(Dispatchers.Main.immediate) { vm1.uiState.collect {} }
        try {
            waitUntil { vm1.uiState.value.notifications.size == SharedNotificationFixtures.initialNotifications.size }
            vm1.setOrderNotificationsEnabled(false)
            waitUntil {
                !vm1.uiState.value.preferences.orderNotificationsEnabled &&
                    vm1.uiState.value.notifications.none { it.type == NotificationType.ORDER }
            }
        } finally {
            job1.cancel()
        }

        // Simulate full app restart
        RiderDatabase.resetForTesting()
        val vm2 = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job2 = GlobalScope.launch(Dispatchers.Main.immediate) { vm2.uiState.collect {} }
        try {
            waitUntil { vm2.uiState.value.notifications.any { it.type == NotificationType.SYSTEM } }
            assertFalse(vm2.uiState.value.preferences.orderNotificationsEnabled)
            assertTrue(vm2.uiState.value.notifications.none { it.type == NotificationType.ORDER })
            // Unread count only includes visible enabled notifications (SYSTEM = 1), not hidden ORDER
            assertEquals(1, vm2.uiState.value.unreadNotificationCount)

            // After restart, new ORDER notifications remain blocked while new SYSTEM notifications succeed
            val repo2 = AwidegRepository(app)
            repo2.pushNotification(sampleOrderNotification("notif_ord_post_restart"))
            repo2.pushNotification(
                AppNotification(
                    id = "notif_sys_post_restart",
                    title = "Dispatch notice",
                    body = "Persisted setting works",
                    type = NotificationType.SYSTEM,
                    createdAtMillis = System.currentTimeMillis() + 30_000L
                )
            )
            waitUntil { vm2.uiState.value.notifications.any { it.id == "notif_sys_post_restart" } }
            val dao2 = RiderDatabase.getInstance(app).riderDao()
            assertFalse(dao2.observeNotifications().first().any { it.id == "notif_ord_post_restart" })
            assertTrue(dao2.observeNotifications().first().any { it.id == "notif_1" })
        } finally {
            job2.cancel()
        }
    }

    @Test
    fun `ProfileSettingsScreen switch immediately toggles order notification preference`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking { seedTestNotifications(AwidegRepository(app)) }
        val vm = AwidegViewModel(app)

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
                    onSelectLanguage = {},
                    onToggleDarkMode = {}
                )
            }
        }

        waitUntil { vm.uiState.value.notifications.size == SharedNotificationFixtures.initialNotifications.size }

        composeRule.onNodeWithTag("profile_lazy_column")
            .performScrollToNode(hasTestTag("order_notifications_switch"))
        composeRule.onNodeWithTag("order_notifications_switch").assertIsOn()

        composeRule.onNodeWithTag("order_notifications_switch").performClick()
        waitUntil {
            !vm.uiState.value.preferences.orderNotificationsEnabled &&
                vm.uiState.value.notifications.none { it.type == NotificationType.ORDER }
        }
        composeRule.onNodeWithTag("order_notifications_switch").assertIsOff()
        assertTrue(vm.uiState.value.notifications.any { it.type == NotificationType.SYSTEM })
    }
}
