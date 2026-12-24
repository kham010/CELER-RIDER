package com.example

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.LegacyDatabaseImporter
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
class RiderDatabaseIsolationAndMigrationTest {

    @Before
    fun setup() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            RiderDatabase.resetForTesting()
            app.deleteDatabase(RiderDatabase.DATABASE_NAME)
            app.deleteDatabase(LegacyDatabaseImporter.LEGACY_DATABASE_NAME)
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
            app.deleteDatabase(LegacyDatabaseImporter.LEGACY_DATABASE_NAME)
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

    private fun readTableNames(db: RiderDatabase): Set<String> {
        val tables = mutableSetOf<String>()
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'table'"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                tables += cursor.getString(0)
            }
        }
        return tables
    }

    private fun readIndexNames(db: RiderDatabase, tableName: String): Set<String> {
        val names = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA index_list(`$tableName`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) names += cursor.getString(nameIdx)
            }
        }
        return names
    }

    private fun createLegacyV7Database(app: Application, includeNotifications: Boolean = true) {
        val dbFile = app.getDatabasePath(LegacyDatabaseImporter.LEGACY_DATABASE_NAME)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqlite.execSQL("CREATE TABLE IF NOT EXISTS `orders` (`id` TEXT NOT NULL PRIMARY KEY, `orderNumber` TEXT NOT NULL)")
            sqlite.execSQL("INSERT INTO `orders` VALUES ('ord_legacy_1', '#AWD-9001')")

            sqlite.execSQL("CREATE TABLE IF NOT EXISTS `reviews` (`id` TEXT NOT NULL PRIMARY KEY, `comment` TEXT NOT NULL)")
            sqlite.execSQL("INSERT INTO `reviews` VALUES ('rev_legacy_1', 'Customer review')")

            sqlite.execSQL("CREATE TABLE IF NOT EXISTS `addresses` (`id` TEXT NOT NULL PRIMARY KEY, `label` TEXT NOT NULL)")
            sqlite.execSQL("INSERT INTO `addresses` VALUES ('addr_legacy_1', 'Home')")

            sqlite.execSQL("CREATE TABLE IF NOT EXISTS `cart_items` (`id` TEXT NOT NULL PRIMARY KEY, `quantity` INTEGER NOT NULL)")
            sqlite.execSQL("INSERT INTO `cart_items` VALUES ('cart_legacy_1', 2)")

            if (includeNotifications) {
                sqlite.execSQL(
                    "CREATE TABLE IF NOT EXISTS `notifications` (" +
                        "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, " +
                        "`typeName` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                        "`isRead` INTEGER NOT NULL, `orderId` TEXT, PRIMARY KEY(`id`))"
                )
                sqlite.execSQL(
                    "INSERT INTO `notifications` VALUES (" +
                        "'notif_legacy_order', 'Delivery #AWD-9001', 'Drop-off completed', 'ORDER', 1730000100000, 0, 'ord_legacy_1')"
                )
                sqlite.execSQL(
                    "INSERT INTO `notifications` VALUES (" +
                        "'notif_legacy_sys', 'Rider account verified', 'Documents approved', 'SYSTEM', 1730000050000, 1, NULL)"
                )
                sqlite.execSQL(
                    "INSERT INTO `notifications` VALUES (" +
                        "'notif_legacy_promo', 'Customer Promo', '20% off', 'PROMO', 1730000200000, 0, NULL)"
                )
                sqlite.version = 7
            } else {
                sqlite.version = 5
            }
        } finally {
            sqlite.close()
        }
    }

    @Test
    fun `fresh RiderDatabase initializes version 2 awideg_rider_db with Rider tables only`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("awideg_rider_db", RiderDatabase.DATABASE_NAME)

        val db = RiderDatabase.getInstance(app)
        db.riderDao().countNotifications()

        val dbFile = app.getDatabasePath(RiderDatabase.DATABASE_NAME)
        assertTrue(dbFile.exists())

        var userVersion = -1
        db.openHelper.readableDatabase.query("PRAGMA user_version").use { cursor ->
            if (cursor.moveToFirst()) userVersion = cursor.getInt(0)
        }
        assertEquals(RiderDatabase.CURRENT_VERSION, userVersion)

        val tables = readTableNames(db)
        assertTrue(tables.contains("notifications"))
        assertTrue(tables.contains("rider_deliveries"))
        assertFalse(tables.contains("orders"))
        assertFalse(tables.contains("reviews"))
        assertFalse(tables.contains("addresses"))
        assertFalse(tables.contains("cart_items"))
        assertFalse(tables.contains("restaurants"))

        val indices = readIndexNames(db, "notifications")
        assertTrue(indices.contains("index_notifications_createdAtMillis"))
        assertTrue(indices.contains("index_notifications_isRead"))
    }

    @Test
    fun `fresh Rider setup operates independently without creating legacy awideg database`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        runBlocking { AwidegRepository(app).seedInitialDataIfNeeded(seedFixtures = true) }
        val vm = AwidegViewModel(app)
        @Suppress("OPT_IN_USAGE")
        val job = GlobalScope.launch(Dispatchers.Main.immediate) { vm.uiState.collect {} }
        try {
            waitUntil { vm.uiState.value.notifications.size == SharedNotificationFixtures.initialNotifications.size }
            assertTrue(app.getDatabasePath(RiderDatabase.DATABASE_NAME).exists())
            assertFalse(app.getDatabasePath(LegacyDatabaseImporter.LEGACY_DATABASE_NAME).exists())
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `legacy awideg v7 database preserves Rider notifications once without copying Customer tables or deleting legacy file`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        createLegacyV7Database(app, includeNotifications = true)
        val legacyFile = app.getDatabasePath(LegacyDatabaseImporter.LEGACY_DATABASE_NAME)
        assertTrue(legacyFile.exists())

        val repo = AwidegRepository(app)
        repo.seedInitialDataIfNeeded(seedFixtures = true)

        // Legacy file is never deleted or wiped
        assertTrue(legacyFile.exists())

        val db = RiderDatabase.getInstance(app)
        val stored = db.riderDao().observeNotifications().first()
        assertEquals(2, stored.size)
        val orderNotif = stored.first { it.id == "notif_legacy_order" }
        val systemNotif = stored.first { it.id == "notif_legacy_sys" }

        assertEquals(NotificationType.ORDER.name, orderNotif.typeName)
        assertFalse(orderNotif.isRead)
        assertEquals("ord_legacy_1", orderNotif.orderId)
        assertEquals(1730000100000L, orderNotif.createdAtMillis)

        assertEquals(NotificationType.SYSTEM.name, systemNotif.typeName)
        assertTrue(systemNotif.isRead)
        assertEquals(1730000050000L, systemNotif.createdAtMillis)

        // Customer PROMO notifications and Customer tables are excluded
        assertFalse(stored.any { it.id == "notif_legacy_promo" || it.typeName == NotificationType.PROMO.name })
        val riderTables = readTableNames(db)
        assertFalse(riderTables.contains("orders"))
        assertFalse(riderTables.contains("reviews"))
        assertFalse(riderTables.contains("addresses"))
        assertFalse(riderTables.contains("cart_items"))

        // Clear notifications and simulate app restart -> must NEVER re-import from legacy "awideg"
        repo.clearNotifications()
        assertTrue(repo.notifications.first().isEmpty())

        RiderDatabase.resetForTesting()
        val repoAfterRestart = AwidegRepository(app)
        repoAfterRestart.seedInitialDataIfNeeded(seedFixtures = true)
        assertTrue(repoAfterRestart.notifications.first().isEmpty())
        assertTrue(RiderDatabase.getInstance(app).riderDao().observeNotifications().first().isEmpty())
    }

    @Test
    fun `legacy awideg v5 database without notifications table falls back cleanly to Rider seeds`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        createLegacyV7Database(app, includeNotifications = false)
        val legacyFile = app.getDatabasePath(LegacyDatabaseImporter.LEGACY_DATABASE_NAME)

        val repo = AwidegRepository(app)
        repo.seedInitialDataIfNeeded(seedFixtures = true)

        assertTrue(legacyFile.exists())
        val notifications = repo.notifications.first()
        assertEquals(SharedNotificationFixtures.initialNotifications.size, notifications.size)
        assertEquals(
            SharedNotificationFixtures.initialNotifications.map { it.id }.toSet(),
            notifications.map { it.id }.toSet()
        )
    }

    @Test
    fun `legacy awideg notifications are skipped when user had already cleared notifications`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        PreferencesManager(app).setNotificationsClearedByUser(true)
        createLegacyV7Database(app, includeNotifications = true)

        val repo = AwidegRepository(app)
        repo.seedInitialDataIfNeeded(seedFixtures = true)

        assertTrue(repo.notifications.first().isEmpty())
        assertTrue(RiderDatabase.getInstance(app).riderDao().observeNotifications().first().isEmpty())

        // Subsequent pushes after user clear still persist normally
        repo.pushNotification(
            AppNotification(
                id = "notif_fresh_rider",
                title = "New shift available",
                body = "Casablanca Centre zone open",
                type = NotificationType.SYSTEM,
                createdAtMillis = System.currentTimeMillis()
            )
        )
        assertEquals(1, repo.notifications.first().size)
    }
}
