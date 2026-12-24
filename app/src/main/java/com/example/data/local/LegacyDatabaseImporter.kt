package com.example.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.example.data.model.NotificationType

/**
 * Explicit, one-time, read-only importer that preserves Rider-relevant notifications
 * from an inherited "awideg" SQLite database file (created in R1-R2.4) into [RiderDatabase].
 *
 * Strictly ignores Customer-only tables (orders, reviews, addresses, cart_items) and
 * Customer-only PROMO notifications, and never deletes or mutates the legacy "awideg" file.
 */
internal object LegacyDatabaseImporter {

    const val LEGACY_DATABASE_NAME = "awideg"

    suspend fun importNotificationsIfNeeded(
        context: Context,
        dao: RiderDao,
        prefs: PreferencesManager
    ): Int {
        if (prefs.isLegacyNotificationsImported()) {
            return 0
        }

        val legacyFile = context.getDatabasePath(LEGACY_DATABASE_NAME)
        if (!legacyFile.exists()) {
            return 0
        }

        if (prefs.isNotificationsClearedByUser()) {
            prefs.setLegacyNotificationsImported(true)
            return 0
        }

        val imported = readLegacyNotificationsReadOnly(legacyFile.path)
        if (imported.isNotEmpty()) {
            dao.insertNotificationsIfAbsent(imported)
        }
        prefs.setLegacyNotificationsImported(true)
        return imported.size
    }

    private fun readLegacyNotificationsReadOnly(path: String): List<RiderNotificationEntity> {
        var sqlite: SQLiteDatabase? = null
        return try {
            sqlite = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
            val hasNotificationsTable = sqlite.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'notifications' LIMIT 1",
                null
            ).use { cursor -> cursor.moveToFirst() }

            if (!hasNotificationsTable) {
                return emptyList()
            }

            val results = mutableListOf<RiderNotificationEntity>()
            sqlite.rawQuery(
                """
                SELECT id, title, body, typeName, createdAtMillis, isRead, orderId
                FROM notifications
                WHERE typeName != ?
                """.trimIndent(),
                arrayOf(NotificationType.PROMO.name)
            ).use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow("id")
                val titleIdx = cursor.getColumnIndexOrThrow("title")
                val bodyIdx = cursor.getColumnIndexOrThrow("body")
                val typeIdx = cursor.getColumnIndexOrThrow("typeName")
                val createdIdx = cursor.getColumnIndexOrThrow("createdAtMillis")
                val isReadIdx = cursor.getColumnIndexOrThrow("isRead")
                val orderIdIdx = cursor.getColumnIndexOrThrow("orderId")

                while (cursor.moveToNext()) {
                    val typeName = cursor.getString(typeIdx)
                    if (typeName == NotificationType.PROMO.name) continue
                    results += RiderNotificationEntity(
                        id = cursor.getString(idIdx),
                        title = cursor.getString(titleIdx),
                        body = cursor.getString(bodyIdx),
                        typeName = typeName,
                        createdAtMillis = cursor.getLong(createdIdx),
                        isRead = cursor.getInt(isReadIdx) != 0,
                        orderId = if (cursor.isNull(orderIdIdx)) null else cursor.getString(orderIdIdx)
                    )
                }
            }
            results
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { sqlite?.close() }
        }
    }
}
