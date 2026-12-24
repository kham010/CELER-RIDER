package com.example.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.location.LiveTrackingUiStatus
import com.example.domain.location.LocationTrackingUiState
import com.example.i18n.LiveTrackingStrings
import com.example.ui.theme.LocalLiveTrackingStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import java.text.DateFormat
import java.util.Date

fun hasPostNotificationsPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS
    ) == PackageManager.PERMISSION_GRANTED
}

/**
 * Opens the system Battery Optimization list screen without requesting
 * REQUEST_IGNORE_BATTERY_OPTIMIZATIONS.
 */
fun openBatteryOptimizationSettings(context: Context): Boolean {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

class NotificationPermissionController(
    val isGranted: Boolean,
    val requestPermission: () -> Unit
)

@Composable
fun rememberNotificationPermissionController(
    onResult: (granted: Boolean) -> Unit
): NotificationPermissionController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnResult by rememberUpdatedState(onResult)

    var isGranted by remember(context) {
        mutableStateOf(hasPostNotificationsPermission(context))
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        isGranted = granted
        currentOnResult(granted)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = hasPostNotificationsPermission(context)
                if (updated != isGranted) {
                    isGranted = updated
                    currentOnResult(updated)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return NotificationPermissionController(
        isGranted = isGranted,
        requestPermission = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                isGranted = true
                currentOnResult(true)
            }
        }
    )
}

@Composable
fun NotificationPermissionRationaleDialog(
    onAllowClick: () -> Unit,
    onLaterClick: () -> Unit,
    strings: LiveTrackingStrings = LocalLiveTrackingStrings.current
) {
    AlertDialog(
        onDismissRequest = onLaterClick,
        title = {
            Text(
                text = strings.notificationRationaleTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = strings.notificationRationaleMessage,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onAllowClick,
                colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("notification_rationale_allow_btn")
            ) {
                Text(text = strings.notificationRationaleAllowAction, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onLaterClick,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("notification_rationale_later_btn")
            ) {
                Text(text = strings.notificationRationaleLaterAction)
            }
        },
        modifier = Modifier.testTag("notification_rationale_dialog")
    )
}

/**
 * Compact status block embedded inside RiderHomeScreen's existing location card.
 */
@Composable
fun LiveTrackingStatusContent(
    trackingState: LocationTrackingUiState,
    strings: LiveTrackingStrings = LocalLiveTrackingStrings.current,
    modifier: Modifier = Modifier
) {
    val status = trackingState.status
    if (status is LiveTrackingUiStatus.Inactive && !trackingState.notificationHidden) {
        return
    }

    val (icon, tint, primaryText, secondaryText) = when (status) {
        is LiveTrackingUiStatus.Active -> {
            val formattedTime = remember(status.lastUploadedAtMillis) {
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(status.lastUploadedAtMillis))
            }
            Quad(
                Icons.Filled.GpsFixed,
                StatusSuccess,
                strings.statusLiveActiveTitle,
                "${strings.statusLastUpdatePrefix} $formattedTime"
            )
        }
        LiveTrackingUiStatus.WaitingForSignal -> Quad(
            Icons.Filled.GpsNotFixed,
            StatusWarning,
            strings.statusWaitingForGps,
            null
        )
        LiveTrackingUiStatus.PermissionMissing -> Quad(
            Icons.Filled.GpsNotFixed,
            StatusWarning,
            strings.statusPermissionMissing,
            null
        )
        is LiveTrackingUiStatus.MockLocationDetected -> Quad(
            Icons.Filled.Warning,
            StatusError,
            strings.statusMockDetectedTitle,
            "${strings.statusMockDetectedMessage} (${strings.statusMockCountPrefix} ${status.mockCount})"
        )
        is LiveTrackingUiStatus.PausedNoConnection -> Quad(
            Icons.Filled.CloudOff,
            StatusWarning,
            strings.statusPausedNoConnection,
            status.lastUploadedAtMillis?.let { ts ->
                "${strings.statusLastUpdatePrefix} ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ts))}"
            }
        )
        LiveTrackingUiStatus.StoppedNotActive -> Quad(
            Icons.Filled.Warning,
            StatusError,
            strings.statusStoppedNotActive,
            null
        )
        LiveTrackingUiStatus.Inactive -> Quad(
            Icons.Filled.GpsNotFixed,
            MaterialTheme.colorScheme.onSurfaceVariant,
            strings.statusWaitingForGps,
            null
        )
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (status !is LiveTrackingUiStatus.Inactive) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tint.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live_tracking_status_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = primaryText,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = tint
                        )
                        if (secondaryText != null) {
                            Text(
                                text = secondaryText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (trackingState.notificationHidden) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("live_tracking_notification_hidden_hint")
            ) {
                Icon(
                    imageVector = Icons.Filled.NotificationsOff,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = strings.notificationHiddenHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Privacy statement and battery optimization tip card displayed in Profile settings.
 */
@Composable
fun LiveTrackingProfilePrivacyCard(
    onOpenBatterySettings: (() -> Unit)? = null,
    strings: LiveTrackingStrings = LocalLiveTrackingStrings.current,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.2f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("profile_location_privacy_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PrivacyTip,
                    contentDescription = null,
                    tint = ZelligeArchGold,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = strings.profilePrivacyLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("profile_location_privacy_text")
                )
            }

            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.BatterySaver,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = strings.batteryTipTitle,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = strings.batteryTipMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    if (onOpenBatterySettings != null) {
                        onOpenBatterySettings()
                    } else {
                        openBatteryOptimizationSettings(context)
                    }
                },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.45f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("profile_battery_settings_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.BatterySaver,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = strings.batteryTipButton,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
