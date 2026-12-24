package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.AppNotification
import com.example.i18n.AppLanguage
import com.example.ui.components.LiveTrackingProfilePrivacyCard
import com.example.ui.components.NotificationsSheet
import com.example.ui.theme.LocalAwidegStrings
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.LocalSharedUiStrings
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart
import com.example.util.ProfileValidator

data class ProfileSettingsUiState(
    val fullName: String,
    val email: String,
    val phone: String,
    val language: AppLanguage = AppLanguage.FR,
    val darkMode: Boolean = true,
    val orderNotificationsEnabled: Boolean = true,
    val demoModeEnabled: Boolean = false,
    val notifications: List<AppNotification> = emptyList(),
    val unreadNotificationCount: Int = notifications.count { !it.isRead }
)

@Composable
fun ProfileSettingsScreen(
    state: ProfileSettingsUiState,
    onUpdateProfile: (fullName: String, email: String, phone: String) -> Unit,
    onToggleOrderNotifications: (Boolean) -> Unit,
    onMarkNotificationRead: (String) -> Unit,
    onMarkAllNotificationsRead: () -> Unit,
    onDeleteNotification: (String) -> Unit = {},
    onClearNotifications: () -> Unit = {},
    onSelectLanguage: (AppLanguage) -> Unit,
    onToggleDarkMode: (Boolean) -> Unit,
    supportPhone: String? = null,
    onCallSupport: ((String?) -> Unit)? = null,
    onToggleDemoMode: ((Boolean) -> Unit)? = null,
    onSignOut: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalAwidegStrings.current
    val sharedStrings = LocalSharedUiStrings.current
    val riderStrings = LocalRiderStrings.current

    var showEditProfile by remember { mutableStateOf(false) }
    var showNotifications by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("profile_lazy_column"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = strings.profileTitle,
                style = MaterialTheme.typography.titleLarge
            )
        }

        // Editable Profile Card
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = ZelligeTerracottaStart
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Person,
                            contentDescription = state.fullName.ifBlank { sharedStrings.fullNameLabel },
                            tint = Color.White,
                            modifier = Modifier
                                .padding(14.dp)
                                .size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = state.fullName.ifBlank { sharedStrings.localProfileUnsetName },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (state.fullName.isNotBlank()) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        if (state.email.isNotBlank()) {
                            Text(
                                text = state.email,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = state.phone.ifBlank { sharedStrings.localProfilePhoneHint },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.phone.isNotBlank()) {
                                ZelligeArchGold
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = sharedStrings.localProfileLocalOnlyNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { showEditProfile = true },
                        modifier = Modifier.testTag("edit_profile_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = sharedStrings.editProfile,
                            tint = ZelligeArchGold
                        )
                    }
                }
            }
        }

        // Notifications Shortcut Card
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.22f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showNotifications = true }
                    .testTag("profile_notifications_shortcut")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = sharedStrings.notificationsShortcut,
                        tint = ZelligeTerracottaStart,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = sharedStrings.notificationsShortcut,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${state.unreadNotificationCount}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ZelligeArchGold
                    )
                }
            }
        }

        // Language
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.2f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Language, contentDescription = null, tint = ZelligeArchGold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.languageSetting, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            val selected = state.language == lang
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectLanguage(lang) },
                                label = { Text(lang.displayLabel) },
                                shape = RoundedCornerShape(50),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ZelligeTerracottaStart,
                                    selectedLabelColor = Color.White
                                ),
                                modifier = Modifier.testTag("lang_${lang.code}")
                            )
                        }
                    }
                }
            }
        }

        // Appearance & Notification Toggles
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.2f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.DarkMode, contentDescription = null, tint = ZelligeArchGold)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(strings.darkThemeSetting, style = MaterialTheme.typography.titleMedium)
                        }
                        Switch(
                            checked = state.darkMode,
                            onCheckedChange = onToggleDarkMode,
                            modifier = Modifier.testTag("dark_mode_switch")
                        )
                    }
                    HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.14f))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(sharedStrings.orderUpdatesLabel, style = MaterialTheme.typography.bodyLarge)
                        Switch(
                            checked = state.orderNotificationsEnabled,
                            onCheckedChange = onToggleOrderNotifications,
                            modifier = Modifier.testTag("order_notifications_switch")
                        )
                    }
                    if (onToggleDemoMode != null) {
                        HorizontalDivider(color = ZelligeArchGold.copy(alpha = 0.14f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Science,
                                    contentDescription = null,
                                    tint = StatusWarning
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = riderStrings.demoModeToggleTitle,
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = riderStrings.demoModeToggleSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = state.demoModeEnabled,
                                onCheckedChange = onToggleDemoMode,
                                modifier = Modifier.testTag("demo_mode_switch")
                            )
                        }
                    }
                }
            }
        }

        // Live location privacy & battery optimization tip
        item {
            LiveTrackingProfilePrivacyCard()
        }

        // Help & Support Card
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.18f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = null, tint = ZelligeArchGold)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sharedStrings.supportTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = sharedStrings.supportSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val supportCallAction = onCallSupport
                    if (!supportPhone.isNullOrBlank() && supportCallAction != null) {
                        IconButton(
                            onClick = { supportCallAction(supportPhone) },
                            modifier = Modifier.testTag("support_call_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Call,
                                contentDescription = sharedStrings.supportTitle,
                                tint = ZelligeArchGold
                            )
                        }
                    }
                }
            }
        }

        if (onSignOut != null) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, StatusError.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSignOut() }
                        .testTag("profile_sign_out_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = riderStrings.auth.signOutAction,
                            tint = StatusError,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = riderStrings.auth.signOutAction,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = StatusError
                        )
                    }
                }
            }
        }
    }

    if (showEditProfile) {
        EditProfileDialog(
            initialName = state.fullName,
            initialEmail = state.email,
            initialPhone = state.phone,
            onSave = onUpdateProfile,
            onDismiss = { showEditProfile = false }
        )
    }

    if (showNotifications) {
        NotificationsSheet(
            notifications = state.notifications,
            onMarkRead = onMarkNotificationRead,
            onMarkAllRead = onMarkAllNotificationsRead,
            onDeleteNotification = onDeleteNotification,
            onClearNotifications = onClearNotifications,
            onDismiss = { showNotifications = false }
        )
    }
}

@Composable
private fun EditProfileDialog(
    initialName: String,
    initialEmail: String,
    initialPhone: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val sharedStrings = LocalSharedUiStrings.current
    var name by remember(initialName) { mutableStateOf(initialName) }
    var email by remember(initialEmail) { mutableStateOf(initialEmail) }
    var phone by remember(initialPhone) { mutableStateOf(initialPhone) }
    var nameError by remember(initialName) { mutableStateOf(false) }
    var emailError by remember(initialEmail) { mutableStateOf(false) }
    var phoneError by remember(initialPhone) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(sharedStrings.editProfile, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        nameError = false
                    },
                    label = { Text(sharedStrings.fullNameLabel) },
                    isError = nameError,
                    supportingText = if (nameError) {
                        { Text(sharedStrings.invalidNameError) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_name_input")
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        emailError = false
                    },
                    label = { Text(sharedStrings.emailLabel) },
                    isError = emailError,
                    supportingText = if (emailError) {
                        { Text(sharedStrings.invalidEmailError) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_email_input")
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = {
                        phone = it
                        phoneError = false
                    },
                    label = { Text(sharedStrings.phoneLabel) },
                    isError = phoneError,
                    supportingText = if (phoneError) {
                        { Text(sharedStrings.invalidPhoneNumberError) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("profile_phone_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val result = ProfileValidator.validate(name, email, phone)
                    nameError = !result.isNameValid
                    emailError = !result.isEmailValid
                    phoneError = !result.isPhoneValid
                    val validPhone = result.normalizedPhone
                    if (result.isValid && validPhone != null) {
                        onSave(result.normalizedName, result.normalizedEmail, validPhone)
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("save_profile_button")
            ) {
                Text(sharedStrings.saveChanges, color = ZelligeTerracottaStart, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(sharedStrings.cancel)
            }
        }
    )
}
