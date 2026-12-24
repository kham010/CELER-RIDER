package com.example.ui.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.onboarding.RiderDocumentType
import com.example.i18n.OnboardingStrings
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeTerracottaStart

@Composable
internal fun OnboardingDocumentCard(
    docType: RiderDocumentType,
    status: DocumentUploadState,
    canRetryInPlace: Boolean,
    isHighlightedMissing: Boolean,
    strings: OnboardingStrings,
    onTakePhoto: () -> Unit,
    onPickGallery: () -> Unit,
    onRetryUpload: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isUploading = status is DocumentUploadState.Uploading
    val isUploaded = status is DocumentUploadState.Uploaded
    val failedState = status as? DocumentUploadState.Failed

    val borderColor = when {
        failedState != null || isHighlightedMissing -> StatusError.copy(alpha = 0.65f)
        isUploaded -> StatusSuccess.copy(alpha = 0.55f)
        else -> ZelligeArchGold.copy(alpha = 0.25f)
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .testTag("onboarding_doc_card_${docType.name}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isUploaded) {
                        StatusSuccess.copy(alpha = 0.14f)
                    } else {
                        ZelligeTerracottaStart.copy(alpha = 0.12f)
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = docTypeIcon(docType),
                        contentDescription = null,
                        tint = if (isUploaded) StatusSuccess else ZelligeTerracottaStart,
                        modifier = Modifier.padding(9.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = strings.documentLabel(docType),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    DocumentStatusBadge(status = status, strings = strings)
                }
            }

            if (failedState != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StatusError.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = StatusError,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = strings.errorMessage(failedState.error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (failedState != null && canRetryInPlace) {
                OutlinedButton(
                    onClick = onRetryUpload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_doc_retry_${docType.name}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = strings.retryUploadAction)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onTakePhoto,
                    enabled = !isUploading,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("onboarding_doc_camera_${docType.name}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.takePhotoAction,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = onPickGallery,
                    enabled = !isUploading,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("onboarding_doc_gallery_${docType.name}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = strings.chooseFromGalleryAction,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun DocumentStatusBadge(
    status: DocumentUploadState,
    strings: OnboardingStrings
) {
    when (status) {
        is DocumentUploadState.NotUploaded -> Text(
            text = strings.docStatusNotUploaded,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        is DocumentUploadState.Uploading -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CircularProgressIndicator(
                strokeWidth = 2.dp,
                color = ZelligeArchGold,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = strings.docStatusUploading,
                style = MaterialTheme.typography.labelMedium,
                color = ZelligeArchGold
            )
        }
        is DocumentUploadState.Uploaded -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = StatusSuccess,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = strings.docStatusUploaded,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = StatusSuccess
            )
        }
        is DocumentUploadState.Failed -> Text(
            text = strings.docStatusFailed,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = StatusError
        )
    }
}

@Composable
internal fun PrivacyConsentCard(
    accepted: Boolean,
    strings: OnboardingStrings,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = ZelligeArchGold.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, ZelligeArchGold.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("onboarding_privacy_notice_card")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.PrivacyTip,
                    contentDescription = null,
                    tint = ZelligeArchGold,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = strings.privacyNoticeTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = strings.privacyNoticeText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = accepted,
                    onCheckedChange = onCheckedChange,
                    modifier = Modifier.testTag("onboarding_privacy_consent_checkbox")
                )
                Text(
                    text = strings.privacyConsentCheckboxLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
internal fun PrivacyConsentDialog(
    strings: OnboardingStrings,
    onAccept: () -> Unit,
    onDismiss: () -> Unit
) {
    var checked by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.PrivacyTip,
                contentDescription = null,
                tint = ZelligeArchGold
            )
        },
        title = {
            Text(
                text = strings.privacyNoticeTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = strings.privacyNoticeText,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { checked = it },
                        modifier = Modifier.testTag("onboarding_privacy_dialog_checkbox")
                    )
                    Text(
                        text = strings.privacyConsentCheckboxLabel,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            ZelligeGradientButton(
                onClick = onAccept,
                enabled = checked,
                modifier = Modifier.testTag("onboarding_privacy_dialog_accept_btn")
            ) {
                Text(
                    text = strings.privacyConsentAcceptAction,
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = strings.privacyConsentCancelAction)
            }
        }
    )
}

private fun docTypeIcon(type: RiderDocumentType): ImageVector = when (type) {
    RiderDocumentType.NATIONAL_ID_FRONT,
    RiderDocumentType.NATIONAL_ID_BACK -> Icons.Filled.Badge
    RiderDocumentType.SELFIE -> Icons.Filled.Face
    RiderDocumentType.DRIVING_LICENSE -> Icons.Filled.UploadFile
    RiderDocumentType.VEHICLE_REGISTRATION -> Icons.Filled.DirectionsCar
}
