package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.mock.SharedNotificationFixtures
import com.example.data.model.AppNotification
import com.example.data.model.NotificationType
import com.example.data.repository.AwidegRepository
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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NotificationPersistenceTest {

    private suspend fun seedTestNotifications(repo: AwidegRepository) {
        repo.seedInitialDataIfNeeded()
        SharedNotificationFixtures.initialNotifications.forEach { repo.pushNotification(it) }
    }

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setNotificationsClearedByUser(false)
            PreferencesManager(app).setLegacyNotificationsImported(false)
            File(app.filesDir, "datastore").deleteRecursively()
        }
    }

    @After
    fun tearDown() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            PreferencesManager(app).setNotificationsClearedByUser(false)
            PreferencesManager(app).setLegacyNotificationsImported(false)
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

    @Test
    fun `RiderDatabase creates version 2 awideg_rider_db with notifications schema and seeds initial data`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val dao = db.riderDao()

        assertTrue(dao.observeNotifications().first().isEmpty())

        var userVersion = -1
        db.openHelper.readableDatabase.query("PRAGMA user_version").use { cursor ->
            if (cursor.moveToFirst()) userVersion = cursor.getInt(0)
        }
        assertEquals(RiderDatabase.CURRENT_VERSION, userVersion)

        val notificationIndices = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA index_list(`notifications`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) notificationIndices += cursor.getString(nameIdx)
            }
        }
        assertTrue(notificationIndices.contains("index_notifications_createdAtMillis"))
        assertTrue(notificationIndices.contains("index_notifications_isRead"))

        val repo = AwidegRepository(app)
        repo.seedInitialDataIfNeeded()
        val seeded = repo.notifications.first()
        assertTrue(seeded.isEmpty())
    }

    @Test
    fun `notifications persist across restart with arrival order and read state preserved`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = AwidegRepository(app)
        repo.seedInitialDataIfNeeded()

        val tNewest = System.currentTimeMillis() + 50_000L
        val tMiddle = System.currentTimeMillis() + 20_000L

        repo.pushNotification(
            AppNotification(
                id = "notif_middle",
                title = "Middle notification",
                body = "Arrived before newest",
                type = NotificationType.SYSTEM,
                createdAtMillis = tMiddle,
                isRead = false
            )
        )
        repo.pushNotification(
            AppNotification(
                id = "notif_newest",
                title = "Newest notification",
                body = "Arrived most recently",
                type = NotificationType.ORDER,
                createdAtMillis = tNewest,
                isRead = false,
                orderId = "ord_99"
            )
        )

        val vm1 = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job1 = GlobalScope.launch(Dispatchers.Main.immediate) { vm1.uiState.collect {} }
        try {
            waitUntil { vm1.uiState.value.notifications.any { it.id == "notif_newest" } }
            val list1 = vm1.uiState.value.notifications
            assertEquals("notif_newest", list1[0].id)
            assertEquals("notif_middle", list1[1].id)
            assertTrue(list1[0].createdAtMillis >= list1[1].createdAtMillis)
            for (i in 0 until list1.size - 1) {
                assertTrue(list1[i].createdAtMillis >= list1[i + 1].createdAtMillis)
            }

            vm1.markNotificationRead("notif_newest")
            waitUntil {
                vm1.uiState.value.notifications.firstOrNull { it.id == "notif_newest" }?.isRead == true
            }
        } finally {
            job1.cancel()
        }

        // Simulate full app restart by closing Room singleton and creating a fresh ViewModel
        RiderDatabase.resetForTesting()
        val vm2 = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job2 = GlobalScope.launch(Dispatchers.Main.immediate) { vm2.uiState.collect {} }
        try {
            waitUntil { vm2.uiState.value.notifications.any { it.id == "notif_newest" } }
            val list2 = vm2.uiState.value.notifications
            assertEquals("notif_newest", list2[0].id)
            assertEquals("notif_middle", list2[1].id)
            assertTrue(list2.first { it.id == "notif_newest" }.isRead)
            assertFalse(list2.first { it.id == "notif_middle" }.isRead)
            assertEquals("ord_99", list2.first { it.id == "notif_newest" }.orderId)

            vm2.markAllNotificationsRead()
            waitUntil { vm2.uiState.value.unreadNotificationCount == 0 }
        } finally {
            job2.cancel()
        }

        // Second restart: verify all notifications remain read
        RiderDatabase.resetForTesting()
        val vm3 = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job3 = GlobalScope.launch(Dispatchers.Main.immediate) { vm3.uiState.collect {} }
        try {
            waitUntil { vm3.uiState.value.notifications.isNotEmpty() }
            assertEquals(0, vm3.uiState.value.unreadNotificationCount)
            assertTrue(vm3.uiState.value.notifications.all { it.isRead })
        } finally {
            job3.cancel()
        }
    }

    @Test
    fun `no duplicate notifications on reload or duplicate push and read state is not overwritten`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = AwidegRepository(app)

        seedTestNotifications(repo)
        val initialCount = repo.notifications.first().size
        assertEquals(SharedNotificationFixtures.initialNotifications.size, initialCount)

        // Repeated seeding must not duplicate fixtures
        repo.seedInitialDataIfNeeded()
        repo.seedInitialDataIfNeeded()
        assertEquals(initialCount, repo.notifications.first().size)

        // Mark an existing notification as read, then push duplicate ID with isRead = false
        val targetId = SharedNotificationFixtures.initialNotifications.first().id
        repo.markNotificationRead(targetId)
        assertTrue(repo.notifications.first().first { it.id == targetId }.isRead)

        repo.pushNotification(
            AppNotification(
                id = targetId,
                title = "Duplicate attempt",
                body = "Should be ignored",
                type = NotificationType.SYSTEM,
                createdAtMillis = System.currentTimeMillis() + 10_000L,
                isRead = false
            )
        )
        repo.seedInitialDataIfNeeded()

        val afterReload = repo.notifications.first()
        assertEquals(initialCount, afterReload.size)
        assertEquals(1, afterReload.count { it.id == targetId })
        assertTrue(afterReload.first { it.id == targetId }.isRead)

        // Duplicate custom push must also be ignored
        val custom = AppNotification(
            id = "notif_custom_once",
            title = "Rider assigned",
            body = "Rider is on the way",
            type = NotificationType.ORDER,
            createdAtMillis = System.currentTimeMillis() + 20_000L,
            orderId = "ord_77"
        )
        repo.pushNotification(custom)
        repo.pushNotification(custom.copy(body = "Duplicate push"))
        val finalNotifications = repo.notifications.first()
        assertEquals(initialCount + 1, finalNotifications.size)
        assertEquals(1, finalNotifications.count { it.id == "notif_custom_once" })
        assertEquals("Rider is on the way", finalNotifications.first { it.id == "notif_custom_once" }.body)
    }

    @Test
    fun `deleting single notification and clearing all persists across restart without reseeding`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo1 = AwidegRepository(app)
        seedTestNotifications(repo1)

        val initial = repo1.notifications.first()
        assertEquals(SharedNotificationFixtures.initialNotifications.size, initial.size)
        val removedId = initial.first().id

        repo1.deleteNotification(removedId)
        val afterSingleDelete = repo1.notifications.first()
        assertEquals(initial.size - 1, afterSingleDelete.size)
        assertFalse(afterSingleDelete.any { it.id == removedId })

        // Restart app: deleted notification must remain deleted, others must remain present
        RiderDatabase.resetForTesting()
        val vmAfterSingleDelete = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job1 = GlobalScope.launch(Dispatchers.Main.immediate) { vmAfterSingleDelete.uiState.collect {} }
        try {
            waitUntil { vmAfterSingleDelete.uiState.value.notifications.size == initial.size - 1 }
            assertFalse(vmAfterSingleDelete.uiState.value.notifications.any { it.id == removedId })

            // Clear all notifications via ViewModel and wait for both Room and DataStore persistence
            vmAfterSingleDelete.clearNotifications()
            waitUntil {
                vmAfterSingleDelete.uiState.value.notifications.isEmpty() &&
                    runBlocking { PreferencesManager(app).isNotificationsClearedByUser() }
            }
            assertTrue(runBlocking { PreferencesManager(app).isNotificationsClearedByUser() })
            assertEquals(0, RiderDatabase.getInstance(app).riderDao().countNotifications())
        } finally {
            job1.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }

        // Restart app after clearing all: seedInitialDataIfNeeded must NOT resurrect cleared notifications
        RiderDatabase.resetForTesting()
        val vmAfterClear = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job2 = GlobalScope.launch(Dispatchers.Main.immediate) { vmAfterClear.uiState.collect {} }
        try {
            // Give init seedInitialDataIfNeeded() time to run
            shadowOf(Looper.getMainLooper()).idleFor(150, TimeUnit.MILLISECONDS)
            val repoCheck = AwidegRepository(app)
            repoCheck.seedInitialDataIfNeeded()
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)

            assertTrue(vmAfterClear.uiState.value.notifications.isEmpty())

            // New notifications arriving later still persist normally
            repoCheck.pushNotification(
                AppNotification(
                    id = "notif_after_clear",
                    title = "New Order Update",
                    body = "Fresh notification after clear",
                    type = NotificationType.ORDER,
                    createdAtMillis = System.currentTimeMillis() + 30_000L
                )
            )
            waitUntil { vmAfterClear.uiState.value.notifications.any { it.id == "notif_after_clear" } }
            assertEquals(1, vmAfterClear.uiState.value.notifications.size)
        } finally {
            job2.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
