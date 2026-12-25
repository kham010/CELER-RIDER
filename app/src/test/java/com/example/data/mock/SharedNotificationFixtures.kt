package com.example.data.mock

import com.example.data.model.AppNotification
import com.example.data.model.NotificationType

object SharedNotificationFixtures {

    val initialNotifications: List<AppNotification> = listOf(
        AppNotification(
            id = "notif_1",
            title = "Delivery #AWD-1042 assigned",
            body = "Pickup ready in Maarif — open Deliveries for route details.",
            type = NotificationType.ORDER,
            createdAtMillis = System.currentTimeMillis() - 8 * 60_000L,
            orderId = "ord_live_1042"
        ),
        AppNotification(
            id = "notif_3",
            title = "Rider profile ready",
            body = "Keep your contact number and language settings up to date.",
            type = NotificationType.SYSTEM,
            createdAtMillis = System.currentTimeMillis() - 26 * 3600_000L
        )
    )
}
