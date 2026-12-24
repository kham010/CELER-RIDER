package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.data.model.AppNotification
import com.example.data.model.NotificationType

@Entity(
    tableName = "notifications",
    indices = [
        Index(value = ["createdAtMillis"]),
        Index(value = ["isRead"])
    ]
)
data class RiderNotificationEntity(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val typeName: String,
    val createdAtMillis: Long,
    val isRead: Boolean = false,
    val orderId: String? = null
)

fun AppNotification.toEntity(): RiderNotificationEntity = RiderNotificationEntity(
    id = id,
    title = title,
    body = body,
    typeName = type.name,
    createdAtMillis = createdAtMillis,
    isRead = isRead,
    orderId = orderId
)

fun RiderNotificationEntity.toDomain(): AppNotification = AppNotification(
    id = id,
    title = title,
    body = body,
    type = NotificationType.entries.find { it.name == typeName } ?: NotificationType.SYSTEM,
    createdAtMillis = createdAtMillis,
    isRead = isRead,
    orderId = orderId
)
