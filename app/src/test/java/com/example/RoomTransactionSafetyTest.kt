package com.example

import android.app.Application
import android.database.sqlite.SQLiteException
import android.os.Looper
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.model.AppNotification
import com.example.data.model.NotificationType
import com.example.data.repository.AwidegRepository
import com.example.ui.viewmodel.AwidegViewModel
import java.io.File
import java.io.IOException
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
class RoomTransactionSafetyTest {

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

    private fun sampleNotification(
        id: String,
        isRead: Boolean = false,
        createdAtMillis: Long = 1730000000000L
    ): AppNotification = AppNotification(
        id = id,
        title = "Rider Notification $id",
        body = "Body for $id",
        type = NotificationType.ORDER,
        createdAtMillis = createdAtMillis,
        isRead = isRead,
        orderId = "ord_$id"
    )

    @Test
    fun `RiderDatabase withTransaction inserts and updates notifications atomically across reopen`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val dao = db.riderDao()

        db.withTransaction {
            dao.insertNotificationsIfAbsent(
                listOf(
                    sampleNotification("n_tx_1", createdAtMillis = 100L).toEntity(),
                    sampleNotification("n_tx_2", createdAtMillis = 200L).toEntity()
                )
            )
            dao.markNotificationRead("n_tx_1")
        }

        val saved = dao.observeNotifications().first().map { it.toDomain() }
        assertEquals(2, saved.size)
        assertTrue(saved.first { it.id == "n_tx_1" }.isRead)
        assertFalse(saved.first { it.id == "n_tx_2" }.isRead)

        RiderDatabase.resetForTesting()
        val reopened = RiderDatabase.getInstance(app).riderDao().observeNotifications().first().map { it.toDomain() }
        assertEquals(2, reopened.size)
        assertTrue(reopened.first { it.id == "n_tx_1" }.isRead)
        assertFalse(reopened.first { it.id == "n_tx_2" }.isRead)
    }

    @Test
    fun `RiderDatabase withTransaction rolls back notification batch when post-step throws`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val dao = db.riderDao()

        dao.insertNotificationIfAbsent(sampleNotification("n_keep").toEntity())

        val failure = runCatching {
            db.withTransaction {
                dao.insertNotificationIfAbsent(sampleNotification("n_rolled_back").toEntity())
                dao.markNotificationRead("n_keep")
                throw IOException("Simulated failure inside transaction")
            }
        }.exceptionOrNull()
        assertTrue(failure is IOException)

        val notifications = dao.observeNotifications().first().map { it.toDomain() }
        assertEquals(1, notifications.size)
        assertEquals("n_keep", notifications.single().id)
        assertFalse(notifications.single().isRead)
    }

    @Test
    fun `RiderDatabase withTransaction rolls back when SQLite trigger aborts update`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val dao = db.riderDao()

        dao.insertNotificationIfAbsent(sampleNotification("n_1", isRead = false).toEntity())
        dao.insertNotificationIfAbsent(sampleNotification("n_2", isRead = false).toEntity())

        val writableDb = db.openHelper.writableDatabase
        writableDb.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS fail_notification_read_update
            BEFORE UPDATE ON notifications
            WHEN NEW.id = 'n_2' AND NEW.isRead = 1
            BEGIN
                SELECT RAISE(ABORT, 'Simulated SQLite notification update failure');
            END;
            """.trimIndent()
        )

        val failure = runCatching {
            db.withTransaction {
                dao.markNotificationRead("n_1")
                dao.markNotificationRead("n_2")
            }
        }.exceptionOrNull()
        assertTrue(failure is SQLiteException)

        writableDb.execSQL("DROP TRIGGER IF EXISTS fail_notification_read_update")

        val afterRollback = dao.observeNotifications().first().map { it.toDomain() }
        assertFalse(afterRollback.first { it.id == "n_1" }.isRead)
        assertFalse(afterRollback.first { it.id == "n_2" }.isRead)
    }

    @Test
    fun `Rider ViewModel and repository keep notification and preference state consistent across Room operations`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val repo = AwidegRepository(app)
        runBlocking { repo.seedInitialDataIfNeeded(seedFixtures = true) }
        val vm = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job = GlobalScope.launch(Dispatchers.Main.immediate) { vm.uiState.collect {} }

        try {
            waitUntil { vm.uiState.value.notifications.isNotEmpty() }

            runBlocking {
                repo.pushNotification(
                    AppNotification(
                        id = "notif_rider_tx",
                        title = "Pickup update",
                        body = "Customer verified address",
                        type = NotificationType.ORDER,
                        createdAtMillis = System.currentTimeMillis() + 5_000L
                    )
                )
            }
            waitUntil { vm.uiState.value.notifications.any { it.id == "notif_rider_tx" } }

            vm.markNotificationRead("notif_rider_tx")
            waitUntil { vm.uiState.value.notifications.first { it.id == "notif_rider_tx" }.isRead }

            vm.clearNotifications()
            waitUntil { vm.uiState.value.notifications.isEmpty() }

            runBlocking {
                repo.seedInitialDataIfNeeded(seedFixtures = true)
                assertTrue(repo.notifications.first().isEmpty())
            }
        } finally {
            job.cancel()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
