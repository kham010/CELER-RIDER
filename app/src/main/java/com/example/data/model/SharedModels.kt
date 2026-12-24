package com.example.data.model

enum class NotificationType {
    ORDER,
    PROMO,
    SYSTEM
}

data class AppNotification(
    val id: String,
    val title: String,
    val body: String,
    val type: NotificationType,
    val createdAtMillis: Long,
    val isRead: Boolean = false,
    val orderId: String? = null
)
