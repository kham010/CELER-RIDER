package com.example.data.local

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RiderNotificationEntity::class,
        RiderDeliveryEntity::class,
        DeliveryVerificationEntity::class,
        ExceptionalDeliveryOutboxEntity::class
    ],
    version = 4,
    exportSchema = true
)
@TypeConverters(RiderTypeConverters::class)
abstract class RiderDatabase : RoomDatabase() {
    abstract fun riderDao(): RiderDao
    abstract fun riderDeliveryDao(): RiderDeliveryDao
    abstract fun deliveryVerificationDao(): DeliveryVerificationDao
    abstract fun exceptionalDeliveryOutboxDao(): ExceptionalDeliveryOutboxDao

    companion object {
        const val DATABASE_NAME = "awideg_rider_db"
        const val CURRENT_VERSION = 4

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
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
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rider_deliveries_stage` ON `rider_deliveries` (`stage`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rider_deliveries_completedAtMillis` ON `rider_deliveries` (`completedAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rider_deliveries_acceptedAtMillis` ON `rider_deliveries` (`acceptedAtMillis`)"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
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
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_delivery_verifications_status` ON `delivery_verifications` (`status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_delivery_verifications_updatedAtMillis` ON `delivery_verifications` (`updatedAtMillis`)"
                )
            }
        }

        /**
         * Migrates financial columns from SQLite REAL (MAD) to SQLite INTEGER (centimes, 1 MAD = 100 centimes)
         * using SQLite's `CAST(ROUND(value * 100.0) AS INTEGER)` nearest-centime rounding rule,
         * separates expected COD from rider-reported collected cash (explicit NULL when unknown/unreported),
         * and creates the durable `exceptional_delivery_outbox` table.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `rider_deliveries_v4` (
                        `deliveryId` TEXT NOT NULL,
                        `orderNumber` TEXT NOT NULL,
                        `stage` TEXT NOT NULL,
                        `paymentType` TEXT NOT NULL,
                        `expectedCodCentimes` INTEGER NOT NULL,
                        `reportedCashCollectedCentimes` INTEGER,
                        `codCollectionStatus` TEXT NOT NULL,
                        `baseDeliveryFeeCentimes` INTEGER NOT NULL,
                        `tipCentimes` INTEGER NOT NULL,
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
                db.execSQL(
                    """
                    INSERT INTO `rider_deliveries_v4` (
                        `deliveryId`,
                        `orderNumber`,
                        `stage`,
                        `paymentType`,
                        `expectedCodCentimes`,
                        `reportedCashCollectedCentimes`,
                        `codCollectionStatus`,
                        `baseDeliveryFeeCentimes`,
                        `tipCentimes`,
                        `distanceKm`,
                        `itemCount`,
                        `itemSummary`,
                        `deliveryNotes`,
                        `acceptedAtMillis`,
                        `arrivedAtPickupAtMillis`,
                        `pickedUpAtMillis`,
                        `arrivedAtDropoffAtMillis`,
                        `completedAtMillis`,
                        `cancelledAtMillis`,
                        `pickup_label`,
                        `pickup_address`,
                        `pickup_latitude`,
                        `pickup_longitude`,
                        `pickup_contactName`,
                        `pickup_contactPhone`,
                        `dropoff_label`,
                        `dropoff_address`,
                        `dropoff_latitude`,
                        `dropoff_longitude`,
                        `dropoff_contactName`,
                        `dropoff_contactPhone`
                    )
                    SELECT
                        `deliveryId`,
                        `orderNumber`,
                        `stage`,
                        `paymentType`,
                        CASE
                            WHEN `paymentType` = 'CASH_ON_DELIVERY' THEN CAST(ROUND(`cashToCollectMad` * 100.0) AS INTEGER)
                            ELSE 0
                        END,
                        CASE
                            WHEN `paymentType` = 'PREPAID' THEN 0
                            WHEN `stage` = 'DELIVERED' AND `cashCollectedMad` > 0.0 THEN CAST(ROUND(`cashCollectedMad` * 100.0) AS INTEGER)
                            ELSE NULL
                        END,
                        CASE
                            WHEN `paymentType` = 'PREPAID' THEN 'NOT_APPLICABLE'
                            WHEN `stage` = 'DELIVERED' AND `cashCollectedMad` > 0.0 THEN 'LEGACY_MIGRATED_UNVERIFIED'
                            ELSE 'UNKNOWN_UNREPORTED'
                        END,
                        CAST(ROUND(`baseDeliveryFeeMad` * 100.0) AS INTEGER),
                        CAST(ROUND(`tipMad` * 100.0) AS INTEGER),
                        `distanceKm`,
                        `itemCount`,
                        `itemSummary`,
                        `deliveryNotes`,
                        `acceptedAtMillis`,
                        `arrivedAtPickupAtMillis`,
                        `pickedUpAtMillis`,
                        `arrivedAtDropoffAtMillis`,
                        `completedAtMillis`,
                        `cancelledAtMillis`,
                        `pickup_label`,
                        `pickup_address`,
                        `pickup_latitude`,
                        `pickup_longitude`,
                        `pickup_contactName`,
                        `pickup_contactPhone`,
                        `dropoff_label`,
                        `dropoff_address`,
                        `dropoff_latitude`,
                        `dropoff_longitude`,
                        `dropoff_contactName`,
                        `dropoff_contactPhone`
                    FROM `rider_deliveries`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `rider_deliveries`")
                db.execSQL("ALTER TABLE `rider_deliveries_v4` RENAME TO `rider_deliveries`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rider_deliveries_stage` ON `rider_deliveries` (`stage`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rider_deliveries_completedAtMillis` ON `rider_deliveries` (`completedAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_rider_deliveries_acceptedAtMillis` ON `rider_deliveries` (`acceptedAtMillis`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exceptional_delivery_outbox` (
                        `deliveryId` TEXT NOT NULL,
                        `orderNumber` TEXT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `sanitizedNote` TEXT,
                        `syncStatus` TEXT NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `supportCaseId` TEXT,
                        `lastFailureReason` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        `lastAttemptAtMillis` INTEGER NOT NULL,
                        `syncedAtMillis` INTEGER,
                        PRIMARY KEY(`deliveryId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_exceptional_delivery_outbox_idempotencyKey` ON `exceptional_delivery_outbox` (`idempotencyKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_exceptional_delivery_outbox_syncStatus` ON `exceptional_delivery_outbox` (`syncStatus`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_exceptional_delivery_outbox_lastAttemptAtMillis` ON `exceptional_delivery_outbox` (`lastAttemptAtMillis`)"
                )
            }
        }

        @Volatile
        private var INSTANCE: RiderDatabase? = null

        fun getInstance(context: Context): RiderDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RiderDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        @VisibleForTesting
        fun resetForTesting() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
