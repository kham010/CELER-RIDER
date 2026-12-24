package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.data.location.LiveTrackingManager
import com.example.i18n.liveTrackingStringsFor

/**
 * Location foreground service started strictly from the foreground UI while an ACTIVE rider
 * is online (not in demo mode). Removes location updates on stop/destroy.
 *
 * Never uses WakeLocks, polling loops, or ACCESS_BACKGROUND_LOCATION, and never logs coordinates.
 */
class RiderLocationTrackingService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_GO_OFFLINE -> {
                val stopped = LiveTrackingManager.handleGoOfflineFromNotification(applicationContext)
                if (stopped) {
                    stopForegroundCompat()
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_STOP -> {
                LiveTrackingManager.getController(applicationContext).onServiceStopped()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                if (!LiveTrackingManager.hasForegroundLocationPermission(applicationContext)) {
                    LiveTrackingManager.getController(applicationContext).onServiceStopped()
                    stopSelf()
                    return START_NOT_STICKY
                }
                ensureNotificationChannel(applicationContext)
                val notification = buildTrackingNotification(applicationContext)
                val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    0
                }
                try {
                    ServiceCompat.startForeground(
                        this,
                        NOTIFICATION_ID,
                        notification,
                        serviceType
                    )
                } catch (_: SecurityException) {
                    LiveTrackingManager.getController(applicationContext).onServiceStopped()
                    stopSelf()
                    return START_NOT_STICKY
                }
                LiveTrackingManager.getController(applicationContext).onServiceStarted()
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        LiveTrackingManager.getController(applicationContext).onServiceStopped()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val strings = liveTrackingStringsFor(LiveTrackingManager.currentLanguage)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            strings.notificationChannelName,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = strings.notificationChannelDescription
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildTrackingNotification(context: Context): Notification {
        val strings = liveTrackingStringsFor(LiveTrackingManager.currentLanguage)
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openAppPendingIntent = PendingIntent.getActivity(
            context,
            REQUEST_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val goOfflineIntent = Intent(context, RiderLocationTrackingService::class.java).apply {
            action = ACTION_GO_OFFLINE
        }
        val goOfflinePendingIntent = PendingIntent.getService(
            context,
            REQUEST_GO_OFFLINE,
            goOfflineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rider_launcher_badge)
            .setContentTitle(strings.notificationTitle)
            .setContentText(strings.notificationText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppPendingIntent)
            .addAction(
                0,
                strings.notificationGoOfflineAction,
                goOfflinePendingIntent
            )
            .build()
    }

    companion object {
        const val CHANNEL_ID = "awideg_live_location_channel"
        const val NOTIFICATION_ID = 4107

        const val ACTION_START = "com.aistudio.awideg.rider.action.START_LOCATION_TRACKING"
        const val ACTION_STOP = "com.aistudio.awideg.rider.action.STOP_LOCATION_TRACKING"
        const val ACTION_GO_OFFLINE = "com.aistudio.awideg.rider.action.GO_OFFLINE_FROM_TRACKING"

        private const val REQUEST_OPEN_APP = 4108
        private const val REQUEST_GO_OFFLINE = 4109
    }
}
