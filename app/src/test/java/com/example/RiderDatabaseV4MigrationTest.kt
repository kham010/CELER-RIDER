package com.example

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.RiderDatabase
import com.example.data.model.CodCollectionStatus
import com.example.data.model.DeliveryPaymentType
import com.example.data.model.DeliveryStage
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
class RiderDatabaseV4MigrationTest {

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

    private fun createV3RiderDatabase(app: Application) {
        val dbFile = app.getDatabasePath(RiderDatabase.DATABASE_NAME)
        dbFile.parentFile?.mkdirs()
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            sqlite.execSQL(
                "CREATE TABLE IF NOT EXISTS `notifications` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `typeName` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `isRead` INTEGER NOT NULL, `orderId` TEXT, PRIMARY KEY(`id`))"
            )
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_createdAtMillis` ON `notifications` (`createdAtMillis`)")
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_notifications_isRead` ON `notifications` (`isRead`)")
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
            sqlite.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `delivery_verifications` (
                    `deliveryId` TEXT NOT NULL,
                    `orderNumber` TEXT NOT NULL,
                    `method` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `idempotencyKey` TEXT NOT NULL,
                    `payloadFingerprint` TEXT,
                    `failureReason` TEXT,
                    `remainingOtpAttempts` INTEGER,
                    `attemptCount` INTEGER NOT NULL,
                    `exceptionalReason` TEXT,
                    `exceptionalNote` TEXT,
                    `serverConfirmationId` TEXT,
                    `supportCaseId` TEXT,
                    `requestedAtMillis` INTEGER NOT NULL,
                    `updatedAtMillis` INTEGER NOT NULL,
                    `confirmedAtMillis` INTEGER,
                    PRIMARY KEY(`deliveryId`)
                )
                """.trimIndent()
            )
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_delivery_verifications_status` ON `delivery_verifications` (`status`)")
            sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_delivery_verifications_updatedAtMillis` ON `delivery_verifications` (`updatedAtMillis`)")

            // Row 1: Active COD with fractional fees & zero cashCollectedMad -> NULL / UNKNOWN_UNREPORTED
            sqlite.execSQL(
                """
                INSERT INTO `rider_deliveries` VALUES (
                    'del_v3_active', 'AW-401', 'ARRIVED_AT_DROPOFF', 'CASH_ON_DELIVERY',
                    145.495, 0.0, 18.345, 2.005, 3.2, 2, '2x Tajine', 'Door code 12',
                    1000, 2000, 3000, 4000, NULL, NULL,
                    'Cafe Atlas', '10 Bd Anfa', 33.59, -7.62, 'Omar', NULL,
                    'Client Home', '22 Rue Sebou', 33.58, -7.63, 'Salma', NULL
                )
                """.trimIndent()
            )
            // Row 2: Legacy DELIVERED COD with positive cashCollectedMad -> LEGACY_MIGRATED_UNVERIFIED
            sqlite.execSQL(
                """
                INSERT INTO `rider_deliveries` VALUES (
                    'del_v3_cod_legacy', 'AW-400', 'DELIVERED', 'CASH_ON_DELIVERY',
                    95.0, 95.0, 15.0, 3.0, 1.9, 1, '1x Pastilla', NULL,
                    500, 600, 700, 800, 900, NULL,
                    'Cafe Atlas', '10 Bd Anfa', 33.59, -7.62, 'Omar', NULL,
                    'Client Home', '22 Rue Sebou', 33.58, -7.63, 'Salma', NULL
                )
                """.trimIndent()
            )
            // Row 3: Legacy DELIVERED COD with 0.0 cashCollectedMad -> NULL / UNKNOWN_UNREPORTED
            sqlite.execSQL(
                """
                INSERT INTO `rider_deliveries` VALUES (
                    'del_v3_cod_zero', 'AW-399', 'DELIVERED', 'CASH_ON_DELIVERY',
                    80.0, 0.0, 14.0, 0.0, 1.5, 1, '1x Salad', NULL,
                    100, 200, 300, 400, 450, NULL,
                    'Cafe Atlas', '10 Bd Anfa', 33.59, -7.62, 'Omar', NULL,
                    'Client Home', '22 Rue Sebou', 33.58, -7.63, 'Salma', NULL
                )
                """.trimIndent()
            )
            // Row 4: Delivered PREPAID -> expectedCod=0, reportedCash=0, NOT_APPLICABLE
            sqlite.execSQL(
                """
                INSERT INTO `rider_deliveries` VALUES (
                    'del_v3_prepaid', 'AW-398', 'DELIVERED', 'PREPAID',
                    0.0, 0.0, 12.25, 5.50, 1.1, 1, '1x Tea', NULL,
                    50, 60, 70, 80, 90, NULL,
                    'Cafe Atlas', '10 Bd Anfa', 33.59, -7.62, 'Omar', NULL,
                    'Client Home', '22 Rue Sebou', 33.58, -7.63, 'Salma', NULL
                )
                """.trimIndent()
            )
            sqlite.version = 3
        } finally {
            sqlite.close()
        }
    }

    @Test
    fun `explicit migration v3 to v4 rounds REAL MAD to INTEGER centimes, separates COD, and creates exceptional_delivery_outbox`() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        createV3RiderDatabase(app)

        val db = RiderDatabase.getInstance(app)

        var userVersion = -1
        db.openHelper.readableDatabase.query("PRAGMA user_version").use { cursor ->
            if (cursor.moveToFirst()) userVersion = cursor.getInt(0)
        }
        assertEquals(4, userVersion)

        val outboxIndices = mutableSetOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA index_list(`exceptional_delivery_outbox`)").use { cursor ->
            val idx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (idx >= 0) outboxIndices += cursor.getString(idx)
            }
        }
        assertTrue(outboxIndices.contains("index_exceptional_delivery_outbox_idempotencyKey"))
        assertTrue(outboxIndices.contains("index_exceptional_delivery_outbox_syncStatus"))
        assertTrue(outboxIndices.contains("index_exceptional_delivery_outbox_lastAttemptAtMillis"))

        val dao = db.riderDeliveryDao()

        val activeRow = dao.getDeliveryById("del_v3_active")
        assertNotNull(activeRow)
        assertEquals(DeliveryStage.ARRIVED_AT_DROPOFF, activeRow!!.stage)
        assertEquals(14550L, activeRow.expectedCodCentimes)
        assertNull(activeRow.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.UNKNOWN_UNREPORTED, activeRow.codCollectionStatus)
        assertEquals(1835L, activeRow.baseDeliveryFeeCentimes)
        assertEquals(201L, activeRow.tipCentimes)

        val legacyCodRow = dao.getDeliveryById("del_v3_cod_legacy")
        assertNotNull(legacyCodRow)
        assertEquals(9500L, legacyCodRow!!.expectedCodCentimes)
        assertEquals(9500L, legacyCodRow.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.LEGACY_MIGRATED_UNVERIFIED, legacyCodRow.codCollectionStatus)
        assertEquals(1500L, legacyCodRow.baseDeliveryFeeCentimes)
        assertEquals(300L, legacyCodRow.tipCentimes)

        val zeroCodDeliveredRow = dao.getDeliveryById("del_v3_cod_zero")
        assertNotNull(zeroCodDeliveredRow)
        assertEquals(8000L, zeroCodDeliveredRow!!.expectedCodCentimes)
        assertNull(zeroCodDeliveredRow.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.UNKNOWN_UNREPORTED, zeroCodDeliveredRow.codCollectionStatus)

        val prepaidRow = dao.getDeliveryById("del_v3_prepaid")
        assertNotNull(prepaidRow)
        assertEquals(DeliveryPaymentType.PREPAID, prepaidRow!!.paymentType)
        assertEquals(0L, prepaidRow.expectedCodCentimes)
        assertEquals(0L, prepaidRow.reportedCashCollectedCentimes)
        assertEquals(CodCollectionStatus.NOT_APPLICABLE, prepaidRow.codCollectionStatus)
        assertEquals(1225L, prepaidRow.baseDeliveryFeeCentimes)
        assertEquals(550L, prepaidRow.tipCentimes)
    }
}
