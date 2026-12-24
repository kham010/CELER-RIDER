package com.example.domain

import com.example.data.local.UserPreferences
import com.example.data.model.AppNotification
import com.example.data.model.NotificationType

/**
 * Enforces Rider notification preferences across notification creation and display.
 *
 * - [NotificationType.ORDER] is controlled by [UserPreferences.orderNotificationsEnabled],
 *   covering delivery and order lifecycle notifications.
 * - [NotificationType.PROMO] is Customer-only and is blocked/hidden in Awideg Rider.
 * - [NotificationType.SYSTEM] has no opt-out toggle in settings and remains active.
 */
object NotificationPreferencesPolicy {

    fun isTypeEnabled(type: NotificationType, preferences: UserPreferences): Boolean =
        when (type) {
            NotificationType.ORDER -> preferences.orderNotificationsEnabled
            NotificationType.PROMO -> false
            NotificationType.SYSTEM -> true
        }

    fun isAllowed(notification: AppNotification, preferences: UserPreferences): Boolean =
        isTypeEnabled(notification.type, preferences)

    fun filterVisible(
        notifications: List<AppNotification>,
        preferences: UserPreferences
    ): List<AppNotification> =
        notifications.filter { isAllowed(it, preferences) }
}
