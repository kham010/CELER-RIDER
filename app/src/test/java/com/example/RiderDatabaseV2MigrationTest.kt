package com.example

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.RiderDatabase
import com.example.data.local.RiderDeliveryEntity
import com.example.data.local.toActiveDelivery
import com.example.data.local.toCompletedDelivery
import com.example.data.local.toDomain
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
import com.example.data.model.LocationPoint
import com.example.data.model.NotificationType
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
class RiderDatabaseV2MigrationTest {

    private val pickup = LocationPoint(
        label = "Cafe Zellige",
        address = "12 Avenue Hassan II",
        latitude = 33.5910,
        longitude = -7.6200,
        contactName = "Omar",
        contactPhone = "+212600112233"
    )

    private val dropoff = LocationPoint(
        label = "Nadia Idrissi",
        address = "44 Rue Ibnou Batouta",
        latitude = 33.5840,
        longitude = -7.6310,
        contactName = "Nadia Idrissi",
        contactPhone = "+212600445566"
    )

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

    private fun createV1RiderDatabase(app: Application) {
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
                "CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)"
            )
            sqlite.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'df5c63f1c707aa0435cc4de3908422d5')"
            )
            sqlite.execSQL(
                "INSERT INTO `notifications` VALUES ('notif_v1_order', 'Order #AW-12', 'Picked up', 'ORDER', 1730000100000, 0, 'ord_12')"
            )
            sqlite.execSQL(
                "INSERT INTO `notifications` VALUES ('notif_v1_sys', 'Shift Notice', 'Zone active', 'SYSTEM', 1730000200000, 1, NULL)"
            )
            sqlite.version = 1
        } finally {
            sqlite.close()
        }
    }

    @Test
    fun `explicit migration v1 to v2 preserves existing notifications and adds rider_deliveries table`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        createV1RiderDatabase(app)

        val db = RiderDatabase.getInstance(app)

        var userVersion = -1
        db.openHelper.readableDatabase.query("PRAGMA user_version").use { cursor ->
            if (cursor.moveToFirst()) userVersion = cursor.getInt(0)
        }
        assertEquals(RiderDatabase.CURRENT_VERSION, userVersion)

        val tables = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            while (cursor.moveToNext()) tables += cursor.getString(0)
        }
        assertTrue(tables.contains("notifications"))
        assertTrue(tables.contains("rider_deliveries"))
        assertTrue(tables.contains("delivery_verifications"))
        assertTrue(tables.contains("exceptional_delivery_outbox"))

        val indices = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA index_list(`rider_deliveries`)").use { cursor ->
            val idx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (idx >= 0) indices += cursor.getString(idx)
            }
        }
        assertTrue(indices.contains("index_rider_deliveries_stage"))
        assertTrue(indices.contains("index_rider_deliveries_completedAtMillis"))
        assertTrue(indices.contains("index_rider_deliveries_acceptedAtMillis"))

        val preservedNotifications = db.riderDao().observeNotifications().first().map { it.toDomain() }
        assertEquals(2, preservedNotifications.size)
        val sysNotif = preservedNotifications.first { it.id == "notif_v1_sys" }
        val ordNotif = preservedNotifications.first { it.id == "notif_v1_order" }
        assertEquals(NotificationType.SYSTEM, sysNotif.type)
        assertTrue(sysNotif.isRead)
        assertEquals(NotificationType.ORDER, ordNotif.type)
        assertEquals("ord_12", ordNotif.orderId)
    }

    @Test
    fun `active, completed, and cancelled delivery records persist and reconstruct cleanly across reopen`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = RiderDatabase.getInstance(app)
        val dao = db.riderDeliveryDao()

        val activeEntity = RiderDeliveryEntity(
            deliveryId = "del_active",
            orderNumber = "AW-201",
            stage = DeliveryStage.ARRIVED_AT_PICKUP,
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 14000L,
            reportedCashCollectedCentimes = null,
            codCollectionStatus = CodCollectionStatus.UNKNOWN_UNREPORTED,
            baseDeliveryFeeCentimes = 1750L,
            tipCentimes = 400L,
            distanceKm = 2.6,
            itemCount = 3,
            itemSummary = "2x Tajine, 1x Salad",
            deliveryNotes = "Call on arrival",
            acceptedAtMillis = 1_000L,
            arrivedAtPickupAtMillis = 2_000L
        )
        val completedEntity = RiderDeliveryEntity(
            deliveryId = "del_done",
            orderNumber = "AW-200",
            stage = DeliveryStage.DELIVERED,
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.CASH_ON_DELIVERY,
            expectedCodCentimes = 9500L,
            reportedCashCollectedCentimes = 9500L,
            codCollectionStatus = CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED,
            baseDeliveryFeeCentimes = 1500L,
            tipCentimes = 300L,
            distanceKm = 1.9,
            itemCount = 1,
            itemSummary = "1x Pastilla",
            deliveryNotes = null,
            acceptedAtMillis = 500L,
            arrivedAtPickupAtMillis = 600L,
            pickedUpAtMillis = 700L,
            arrivedAtDropoffAtMillis = 800L,
            completedAtMillis = 900L
        )
        val cancelledEntity = RiderDeliveryEntity(
            deliveryId = "del_cancel",
            orderNumber = "AW-199",
            stage = DeliveryStage.CANCELLED,
            pickupLocation = pickup,
            dropoffLocation = dropoff,
            paymentType = DeliveryPaymentType.PREPAID,
            expectedCodCentimes = 0L,
            reportedCashCollectedCentimes = 0L,
            codCollectionStatus = CodCollectionStatus.NOT_APPLICABLE,
            baseDeliveryFeeCentimes = 1400L,
            tipCentimes = 0L,
            distanceKm = 1.4,
            itemCount = 2,
            itemSummary = "2x Juice",
            deliveryNotes = "Cancelled record test",
            acceptedAtMillis = 100L,
            cancelledAtMillis = 250L
        )

        dao.insertDelivery(activeEntity)
        dao.insertDelivery(completedEntity)
        dao.insertDelivery(cancelledEntity)

        RiderDatabase.resetForTesting()
        val reopenedDao = RiderDatabase.getInstance(app).riderDeliveryDao()

        val loadedActive = reopenedDao.observeActiveDelivery().first()
        assertNotNull(loadedActive)
        assertEquals("del_active", loadedActive!!.deliveryId)
        val domainActive = loadedActive.toActiveDelivery()
        assertNotNull(domainActive)
        assertEquals(DeliveryStage.ARRIVED_AT_PICKUP, domainActive!!.stage)
        assertEquals(pickup, domainActive.pickupLocation)
        assertEquals(dropoff, domainActive.dropoffLocation)
        assertEquals(14000L, domainActive.expectedCodCentimes)
        assertEquals(1750L, domainActive.baseDeliveryFeeCentimes)
        assertEquals(400L, domainActive.tipCentimes)
        assertEquals(2_000L, domainActive.arrivedAtPickupAtMillis)
        assertEquals("Call on arrival", domainActive.deliveryNotes)

        val completedList = reopenedDao.observeCompletedDeliveries().first()
        assertEquals(1, completedList.size)
        val domainCompleted = completedList.single().toCompletedDelivery()
        assertNotNull(domainCompleted)
        assertEquals("del_done", domainCompleted!!.deliveryId)
        assertEquals(9500L, domainCompleted.expectedCodCentimes)
        assertEquals(9500L, domainCompleted.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.REPORTED_BY_RIDER_UNVERIFIED, domainCompleted.codCollectionStatus)
        assertEquals(1500L, domainCompleted.baseDeliveryFeeCentimes)
        assertEquals(300L, domainCompleted.tipCentimes)
        assertEquals(1.9, domainCompleted.distanceKm, 0.001)
        assertEquals(900L, domainCompleted.completedAtMillis)

        val cancelledList = reopenedDao.observeCancelledDeliveries().first()
        assertEquals(1, cancelledList.size)
        assertEquals("del_cancel", cancelledList.single().deliveryId)
        assertEquals(DeliveryStage.CANCELLED, cancelledList.single().stage)
        assertEquals(250L, cancelledList.single().cancelledAtMillis)
        assertNull(cancelledList.single().toActiveDelivery())
        assertNull(cancelledList.single().toCompletedDelivery())
    }
}
