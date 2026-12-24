package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.local.UserPreferences
import com.example.data.model.AppNotification
import com.example.data.network.ConnectivityObserver
import com.example.data.repository.AwidegRepository
import com.example.data.repository.RiderServiceProvider
import com.example.i18n.AppLanguage
import com.example.ui.components.MapTileStore
import com.example.util.ProfileValidator
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AwidegUiState(
    val preferences: UserPreferences = UserPreferences(),
    val notifications: List<AppNotification> = emptyList(),
    val isOnline: Boolean = true
) {
    val unreadNotificationCount: Int
        get() = notifications.count { !it.isRead }
}

class AwidegViewModel internal constructor(
    application: Application,
    private val connectivityObserver: ConnectivityObserver,
    private val allowDemoMode: Boolean = BuildConfig.DEBUG
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application = application,
        connectivityObserver = RiderServiceProvider.getConnectivityObserver(application),
        allowDemoMode = BuildConfig.DEBUG
    )

    private val repository = AwidegRepository(application)

    val uiState: StateFlow<AwidegUiState> = combine(
        repository.userPreferences,
        repository.notifications,
        connectivityObserver.isOnline
    ) { preferences, notifications, isOnline ->
        AwidegUiState(
            preferences = preferences,
            notifications = notifications,
            isOnline = isOnline
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AwidegUiState(isOnline = connectivityObserver.isOnline.value)
    )

    init {
        viewModelScope.launch {
            repository.seedInitialDataIfNeeded(seedFixtures = false)
        }
        viewModelScope.launch {
            var wasOnline = connectivityObserver.isOnline.value
            connectivityObserver.isOnline
                .collect { online ->
                    if (!wasOnline && online) {
                        MapTileStore.onConnectivityRestored()
                    }
                    wasOnline = online
                }
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch { repository.markNotificationRead(notificationId) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { repository.markAllNotificationsRead() }
    }

    fun deleteNotification(notificationId: String) {
        viewModelScope.launch { repository.deleteNotification(notificationId) }
    }

    fun clearNotifications() {
        viewModelScope.launch { repository.clearNotifications() }
    }

    fun updateProfile(fullName: String, email: String, phone: String): Boolean {
        val result = ProfileValidator.validate(fullName, email, phone)
        val validPhone = result.normalizedPhone ?: return false
        if (!result.isValid) return false
        viewModelScope.launch {
            repository.setProfile(result.normalizedName, result.normalizedEmail, validPhone)
        }
        return true
    }

    fun setOrderNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setOrderNotificationsEnabled(enabled) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { repository.setLanguage(language) }
    }

    fun setDarkMode(enabled: Boolean) {
        viewModelScope.launch { repository.setDarkMode(enabled) }
    }

    fun setDemoModeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (!allowDemoMode) {
                repository.setDemoModeEnabled(false)
                repository.clearDemoFixturesIfSeeded()
                return@launch
            }
            repository.setDemoModeEnabled(enabled)
            if (enabled) {
                repository.seedInitialDataIfNeeded(
                    seedFixtures = true,
                    markAsDemoSeeded = true
                )
            } else {
                repository.clearDemoFixturesIfSeeded()
            }
        }
    }

    fun retryNetworkConnectivity() {
        val online = connectivityObserver.refresh()
        if (online) {
            MapTileStore.retryFailedTiles()
        }
    }

    override fun onCleared() {
        connectivityObserver.release()
        super.onCleared()
    }
}
