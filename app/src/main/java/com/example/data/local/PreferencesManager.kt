package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.data.model.RiderAvailability
import com.example.i18n.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.awidegDataStore: DataStore<Preferences> by preferencesDataStore(name = "awideg_prefs")

/**
 * Local UI display preferences stored on device.
 * Profile fields are optional display metadata only and do NOT represent an
 * authenticated or verified rider identity.
 */
data class UserPreferences(
    val language: AppLanguage = AppLanguage.FR,
    val darkMode: Boolean = true,
    val fullName: String = "",
    val email: String = "",
    val phone: String = "",
    val orderNotificationsEnabled: Boolean = true,
    val demoModeEnabled: Boolean = false
)

class PreferencesManager(
    private val context: Context,
    private val allowDemoMode: Boolean = BuildConfig.DEBUG
) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val DARK_MODE = booleanPreferencesKey("dark_mode")
        val FULL_NAME = stringPreferencesKey("full_name")
        val EMAIL = stringPreferencesKey("email")
        val PHONE = stringPreferencesKey("phone")
        val ORDER_NOTIFICATIONS = booleanPreferencesKey("order_notifications")
        val NOTIFICATIONS_USER_CLEARED = booleanPreferencesKey("notifications_user_cleared")
        val LEGACY_NOTIFICATIONS_IMPORTED = booleanPreferencesKey("legacy_notifications_imported")
        val RIDER_AVAILABILITY = stringPreferencesKey("rider_availability")
        val DEMO_MODE_ENABLED = booleanPreferencesKey("demo_mode_enabled")
        val DEMO_FIXTURES_SEEDED = booleanPreferencesKey("demo_fixtures_seeded")
    }

    val preferencesFlow: Flow<UserPreferences> = context.awidegDataStore.data.map { prefs ->
        val lang = AppLanguage.entries.find { it.name == prefs[Keys.LANGUAGE] } ?: AppLanguage.FR
        UserPreferences(
            language = lang,
            darkMode = prefs[Keys.DARK_MODE] ?: true,
            fullName = prefs[Keys.FULL_NAME] ?: "",
            email = prefs[Keys.EMAIL] ?: "",
            phone = prefs[Keys.PHONE] ?: "",
            orderNotificationsEnabled = prefs[Keys.ORDER_NOTIFICATIONS] ?: true,
            demoModeEnabled = allowDemoMode && (prefs[Keys.DEMO_MODE_ENABLED] ?: false)
        )
    }

    val demoModeEnabledFlow: Flow<Boolean> = context.awidegDataStore.data.map { prefs ->
        allowDemoMode && (prefs[Keys.DEMO_MODE_ENABLED] ?: false)
    }

    val riderAvailabilityFlow: Flow<RiderAvailability> = context.awidegDataStore.data.map { prefs ->
        val raw = prefs[Keys.RIDER_AVAILABILITY]
        RiderAvailability.entries.find { it.name == raw } ?: RiderAvailability.OFFLINE
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.awidegDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.awidegDataStore.edit { it[Keys.DARK_MODE] = enabled }
    }

    suspend fun setProfile(fullName: String, email: String, phone: String) {
        context.awidegDataStore.edit { prefs ->
            prefs[Keys.FULL_NAME] = fullName.trim()
            prefs[Keys.EMAIL] = email.trim()
            prefs[Keys.PHONE] = phone.trim()
        }
    }

    suspend fun setOrderNotificationsEnabled(enabled: Boolean) {
        context.awidegDataStore.edit { it[Keys.ORDER_NOTIFICATIONS] = enabled }
    }

    suspend fun currentPreferences(): UserPreferences = preferencesFlow.first()

    suspend fun isNotificationsClearedByUser(): Boolean =
        context.awidegDataStore.data.first()[Keys.NOTIFICATIONS_USER_CLEARED] ?: false

    suspend fun setNotificationsClearedByUser(cleared: Boolean) {
        context.awidegDataStore.edit { it[Keys.NOTIFICATIONS_USER_CLEARED] = cleared }
    }

    suspend fun isLegacyNotificationsImported(): Boolean =
        context.awidegDataStore.data.first()[Keys.LEGACY_NOTIFICATIONS_IMPORTED] ?: false

    suspend fun setLegacyNotificationsImported(imported: Boolean) {
        context.awidegDataStore.edit { it[Keys.LEGACY_NOTIFICATIONS_IMPORTED] = imported }
    }

    suspend fun getRiderAvailability(): RiderAvailability = riderAvailabilityFlow.first()

    suspend fun setRiderAvailability(availability: RiderAvailability) {
        context.awidegDataStore.edit { it[Keys.RIDER_AVAILABILITY] = availability.name }
    }

    suspend fun isDemoModeEnabled(): Boolean = demoModeEnabledFlow.first()

    suspend fun setDemoModeEnabled(enabled: Boolean) {
        val persistedValue = allowDemoMode && enabled
        context.awidegDataStore.edit { it[Keys.DEMO_MODE_ENABLED] = persistedValue }
    }

    val demoFixturesSeededFlow: Flow<Boolean> = context.awidegDataStore.data.map { prefs ->
        prefs[Keys.DEMO_FIXTURES_SEEDED] ?: false
    }

    suspend fun isDemoFixturesSeeded(): Boolean = demoFixturesSeededFlow.first()

    suspend fun setDemoFixturesSeeded(seeded: Boolean) {
        context.awidegDataStore.edit { it[Keys.DEMO_FIXTURES_SEEDED] = seeded }
    }
}
