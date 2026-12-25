package com.example.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.data.local.LegacyDatabaseImporter
import com.example.data.local.PreferencesManager
import com.example.data.local.RiderDatabase
import com.example.data.local.UserPreferences
import com.example.data.local.toDomain
import com.example.data.local.toEntity
import com.example.data.model.AppNotification
import com.example.domain.NotificationPreferencesPolicy
import com.example.domain.repository.RiderNotificationsRepository
import com.example.i18n.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class AwidegRepository internal constructor(
    context: Context,
    private val database: RiderDatabase = RiderDatabase.getInstance(context),
    private val prefs: PreferencesManager = PreferencesManager(context)
) : RiderNotificationsRepository {
    constructor(context: Context) : this(
        context = context,
        database = RiderDatabase.getInstance(context),
        prefs = PreferencesManager(context)
    )

    private val appContext = context.applicationContext
    private val dao = database.riderDao()

    val userPreferences: Flow<UserPreferences> = prefs.preferencesFlow

    val storedNotifications: Flow<List<AppNotification>> = dao.observeNotifications().map { entities ->
        entities.map { it.toDomain() }
    }

    override val notifications: Flow<List<AppNotification>> = combine(
        storedNotifications,
        prefs.preferencesFlow
    ) { items, userPrefs ->
        NotificationPreferencesPolicy.filterVisible(items, userPrefs)
    }

    /** Imports only user-owned legacy notifications; never inserts demo fixtures. */
    @Suppress("UNUSED_PARAMETER")
    suspend fun seedInitialDataIfNeeded(
        seedFixtures: Boolean = false,
        markAsDemoSeeded: Boolean = false
    ) {
        LegacyDatabaseImporter.importNotificationsIfNeeded(
            context = appContext,
            dao = dao,
            prefs = prefs
        )
        clearDemoFixturesIfSeeded()
        prefs.setDemoModeEnabled(false)

        val deliveryDao = database.riderDeliveryDao()
        val verificationDao = database.deliveryVerificationDao()
        val outboxDao = database.exceptionalDeliveryOutboxDao()
        database.withTransaction {
            val simulatedDeliveries = deliveryDao.getByOrderNumbers(listOf("SIM-101", "SIM-102"))
            simulatedDeliveries.forEach { delivery ->
                verificationDao.deleteByDeliveryId(delivery.deliveryId)
                outboxDao.deleteByDeliveryId(delivery.deliveryId)
                deliveryDao.deleteByDeliveryId(delivery.deliveryId)
            }
        }
    }

    suspend fun clearDemoFixturesIfSeeded() {
        if (!prefs.isDemoFixturesSeeded()) return
        listOf("notif_1", "notif_3").forEach(dao::deleteNotification)
        prefs.setDemoFixturesSeeded(false)
    }

    override suspend fun markNotificationRead(notificationId: String) {
        dao.markNotificationRead(notificationId)
    }

    override suspend fun markAllNotificationsRead() {
        dao.markAllNotificationsRead()
    }

    override suspend fun pushNotification(notification: AppNotification) {
        val currentPrefs = prefs.currentPreferences()
        if (!NotificationPreferencesPolicy.isAllowed(notification, currentPrefs)) {
            return
        }
        val insertedRowId = dao.insertNotificationIfAbsent(notification.toEntity())
        if (insertedRowId != -1L) {
            prefs.setNotificationsClearedByUser(false)
        }
    }

    override suspend fun deleteNotification(notificationId: String) {
        dao.deleteNotification(notificationId)
        if (dao.countNotifications() == 0) {
            prefs.setNotificationsClearedByUser(true)
        }
    }

    override suspend fun clearNotifications() {
        dao.clearNotifications()
        prefs.setNotificationsClearedByUser(true)
    }

    suspend fun setLanguage(language: AppLanguage) = prefs.setLanguage(language)

    suspend fun setDarkMode(enabled: Boolean) = prefs.setDarkMode(enabled)

    suspend fun setProfile(fullName: String, email: String, phone: String) =
        prefs.setProfile(fullName, email, phone)

    suspend fun setOrderNotificationsEnabled(enabled: Boolean) =
        prefs.setOrderNotificationsEnabled(enabled)

    suspend fun setDemoModeEnabled(enabled: Boolean) =
        prefs.setDemoModeEnabled(enabled)
}
