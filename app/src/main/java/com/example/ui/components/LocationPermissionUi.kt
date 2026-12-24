package com.example.ui.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.i18n.RiderStrings
import com.example.ui.theme.ZelligeTerracottaStart

/**
 * Foreground location permission states evaluated locally via Android SDK APIs.
 */
enum class LocationPermissionAccessState {
    GRANTED,
    DENIED,
    PERMANENTLY_DENIED
}

private const val LOCATION_PERMISSION_PREFS = "awideg_location_permission_ui"
private const val KEY_LOCATION_PERMISSION_REQUESTED = "location_permission_requested"

val FOREGROUND_LOCATION_PERMISSIONS: Array<String> = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION
)

/**
 * Evaluates whether foreground location permission (FINE or COARSE) is granted,
 * denied (can be requested again), or permanently denied (must open app settings).
 */
fun checkLocationPermissionAccessState(
    context: Context,
    hasRequestedBefore: Boolean
): LocationPermissionAccessState {
    val fineGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    val coarseGranted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED
    if (fineGranted || coarseGranted) {
        return LocationPermissionAccessState.GRANTED
    }

    val activity = findHostActivity(context)
    if (activity != null) {
        val shouldShowRationale =
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) || ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        if (shouldShowRationale) {
            return LocationPermissionAccessState.DENIED
        }
        if (hasRequestedBefore) {
            return LocationPermissionAccessState.PERMANENTLY_DENIED
        }
    }

    return LocationPermissionAccessState.DENIED
}

fun openAppLocationSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun findHostActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun readHasRequestedLocationPermission(context: Context): Boolean =
    context.getSharedPreferences(LOCATION_PERMISSION_PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_LOCATION_PERMISSION_REQUESTED, false)

private fun markLocationPermissionRequested(context: Context) {
    context.getSharedPreferences(LOCATION_PERMISSION_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_LOCATION_PERMISSION_REQUESTED, true)
        .apply()
}

class LocationPermissionController(
    val accessState: LocationPermissionAccessState,
    val requestPermission: () -> Unit,
    val openSettings: () -> Unit
)

/**
 * Holds foreground location permission state, launches FINE + COARSE together on explicit user
 * action, and triggers [onRefreshLocation] strictly when:
 * 1) Permission is immediately granted via the launcher callback.
 * 2) Screen returns to ON_RESUME while permission is already granted.
 *
 * Never requests permissions automatically on launch and never performs continuous tracking.
 */
@Composable
fun rememberLocationPermissionController(
    onRefreshLocation: (() -> Unit)?
): LocationPermissionController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnRefresh by rememberUpdatedState(onRefreshLocation)

    var hasRequestedBefore by remember(context) {
        mutableStateOf(readHasRequestedLocationPermission(context))
    }
    var accessState by remember(context) {
        mutableStateOf(checkLocationPermissionAccessState(context, hasRequestedBefore))
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasRequestedBefore = true
        markLocationPermissionRequested(context)
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val updatedState = checkLocationPermissionAccessState(context, hasRequestedBefore = true)
        accessState = if (granted) LocationPermissionAccessState.GRANTED else updatedState
        if (granted) {
            currentOnRefresh?.invoke()
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = checkLocationPermissionAccessState(context, hasRequestedBefore)
                accessState = updated
                if (updated == LocationPermissionAccessState.GRANTED) {
                    currentOnRefresh?.invoke()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    return LocationPermissionController(
        accessState = accessState,
        requestPermission = {
            launcher.launch(FOREGROUND_LOCATION_PERMISSIONS)
        },
        openSettings = {
            openAppLocationSettings(context)
        }
    )
}

/**
 * Compact action button embedded in the Home location card when permission is missing.
 */
@Composable
fun LocationPermissionActionButton(
    accessState: LocationPermissionAccessState,
    strings: RiderStrings,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (accessState == LocationPermissionAccessState.PERMANENTLY_DENIED) {
        OutlinedButton(
            onClick = onOpenSettings,
            shape = RoundedCornerShape(12.dp),
            modifier = modifier
                .heightIn(min = 48.dp)
                .testTag("rider_location_open_settings_btn")
        ) {
            Text(
                text = strings.openLocationSettingsAction,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    } else {
        Button(
            onClick = onRequestPermission,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
            modifier = modifier
                .heightIn(min = 48.dp)
                .testTag("rider_location_allow_btn")
        ) {
            Text(
                text = strings.grantLocationPermissionAction,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/**
 * Explanatory rationale dialog displayed when the rider tries to go ONLINE without location
 * permission. Never blocks going ONLINE.
 */
@Composable
fun LocationPermissionRationaleDialog(
    accessState: LocationPermissionAccessState,
    strings: RiderStrings,
    onAllowClick: () -> Unit,
    onLaterClick: () -> Unit
) {
    val primaryLabel = if (accessState == LocationPermissionAccessState.PERMANENTLY_DENIED) {
        strings.openLocationSettingsAction
    } else {
        strings.grantLocationPermissionAction
    }

    AlertDialog(
        onDismissRequest = onLaterClick,
        title = {
            Text(
                text = strings.locationPermissionRationaleTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = strings.locationPermissionRationaleMessage,
                style = MaterialTheme.typography.bodyMedium
            )
        },
        confirmButton = {
            Button(
                onClick = onAllowClick,
                colors = ButtonDefaults.buttonColors(containerColor = ZelligeTerracottaStart),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("location_rationale_allow_btn")
            ) {
                Text(text = primaryLabel, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onLaterClick,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("location_rationale_later_btn")
            ) {
                Text(text = strings.locationPermissionLaterAction)
            }
        },
        modifier = Modifier.testTag("location_rationale_dialog")
    )
}
