package com.example

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.RiderDatabase
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryStage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RiderDatabaseV3MigrationTest {

    @Before
    fun setup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        RiderDatabase.resetForTesting()
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
    }

    @After
    fun tearDown() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        RiderDatabase.resetForTesting()
        app.deleteDatabase(RiderDatabase.DATABASE_NAME)
    }

    private fun createV2RiderDatabase(app: Application) {
        val dbFile = app.getDatabasePath(RiderDatabase.DATABASE_NAME)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS `notifications` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `typeName` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `isRead` INTEGER NOT NULL, `orderId` TEXT, PRIMARY KEY(`id`))"
            )
            sqlite.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_notifications_createdAtMillis` ON `notifications` (`createdAtMillis`)"
            )
            sqlite.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_notifications_isRead` ON `notifications` (`isRead`)"
            )
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `rider_deliveries` (
                    `deliveryId` TEXT NOT NULL,
                    `orderNumber` TEXT NOT NULL,
                    `stage` TEXT NOT NULL,
                    `paymentType` TEXT NOT NULL,
                    `cashToCollectMad` REAL NOT NULL,
                    `cashCollectedMad` REAL NOT NULL,
                    `baseDeliveryFeeMad` REAL NOT NULL,
                    `tipMad` REAL NOT NULL,
                    `distanceKm` REAL NOT NULL,
                    `itemCount` INTEGER NOT NULL,
                    `itemSummary` TEXT NOT NULL,
                    `deliveryNotes` TEXT,
                    `acceptedAtMillis` INTEGER NOT NULL,
                    `arrivedAtPickupAtMillis` INTEGER,
                    `pickedUpAtMillis` INTEGER,
                    `arrivedAtDropoffAtMillis` INTEGER,
                    `completedAtMillis` INTEGER,
                    `cancelledAtMillis` INTEGER,
                    `pickup_label` TEXT NOT NULL,
                    `pickup_address` TEXT NOT NULL,
                    `pickup_latitude` REAL NOT NULL,
                    `pickup_longitude` REAL NOT NULL,
                    `pickup_contactName` TEXT NOT NULL,
                    `pickup_contactPhone` TEXT,
                    `dropoff_label` TEXT NOT NULL,
                    `dropoff_address` TEXT NOT NULL,
                    `dropoff_latitude` REAL NOT NULL,
                    `dropoff_longitude` REAL NOT NULL,
                    `dropoff_contactName` TEXT NOT NULL,
                    `dropoff_contactPhone` TEXT,
                    PRIMARY KEY(`deliveryId`)
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_rider_deliveries_stage` ON `rider_deliveries` (`stage`)")
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_rider_deliveries_completedAtMillis` ON `rider_deliveries` (`completedAtMillis`)")
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_rider_deliveries_acceptedAtMillis` ON `rider_deliveries` (`acceptedAtMillis`)")
            sqlite.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            sqlite.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'a490d62ee2d4c559905b2aee781de3d3')")
            sqlite.execSQL("INSERT INTO `notifications` VALUES ('notif_v2', 'Order #AW-300', 'Arrived', 'ORDER', 1730000100000, 0, 'ord_300')")
            sqlite.execSQL(
                """
                INSERT INTO `rider_deliveries` VALUES (
                    'del_v2_active', 'AW-300', 'ARRIVED_AT_DROPOFF', 'CASH_ON_DELIVERY',
                    140.0, 0.0, 16.0, 4.0, 2.5, 2, '2x Tajine', NULL,
                    1000, 2000, 3000, 4000, NULL, NULL,
                    'Cafe Atlas', '10 Bd Anfa', 33.59, -7.62, 'Omar', NULL,
                    'Client Home', '22 Rue Sebou', 33.58, -7.63, 'Salma', NULL
                )
                """.trimIndent()
            )
            sqlite.version = 2
        } finally {
            sqlite.close()
        }
    }

    @Test
    fun `explicit migration v2 to v3 preserves existing deliveries and creates delivery_verifications table`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        createV2RiderDatabase(app)

        val db = RiderDatabase.getInstance(app)

        var userVersion = -1
        db.openHelper.readableDatabase.query("PRAGMA user_version").use { cursor ->
            if (cursor.moveToFirst()) userVersion = cursor.getInt(0)
        }
        assertEquals(RiderDatabase.CURRENT_VERSION, userVersion)

        val indices = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA index_list(`delivery_verifications`)").use { cursor ->
            val idx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (idx >= 0) indices += cursor.getString(idx)
            }
        }
        assertTrue(indices.contains("index_delivery_verifications_status"))
        assertTrue(indices.contains("index_delivery_verifications_updatedAtMillis"))

        val preservedNotification = db.riderDao().observeNotifications().first().single()
        assertEquals("notif_v2", preservedNotification.id)

        val preservedDelivery = db.riderDeliveryDao().getDeliveryById("del_v2_active")
        assertNotNull(preservedDelivery)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, preservedDelivery!!.stage)
        assertEquals("AW-300", preservedDelivery.orderNumber)
        assertEquals(14000L, preservedDelivery.expectedCodCentimes)
        assertNull(preservedDelivery.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.UNKNOWN_UNREPORTED, preservedDelivery.codCollectionStatus)
        assertEquals(1600L, preservedDelivery.baseDeliveryFeeCentimes)
        assertEquals(400L, preservedDelivery.tipCentimes)
    }
}
