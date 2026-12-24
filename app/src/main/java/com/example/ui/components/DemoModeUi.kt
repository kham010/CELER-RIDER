package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.demo.DemoCredentials
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.MoroccanNavySurface
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.ZelligeArchGold
import com.example.ui.theme.ZelligeCream

/**
 * Visible banner rendered at the top of the app strictly while Demo Mode is enabled.
 */
@Composable
fun DemoModeTopBanner(
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current
    Surface(
        color = StatusWarning.copy(alpha = 0.2f),
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .testTag("demo_mode_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Science,
                contentDescription = strings.demoModeBannerText,
                tint = StatusWarning,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = strings.demoModeBannerText,
                style = MaterialTheme.typography.labelMedium,
                color = ZelligeCream,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Small collapsible card shown strictly in Demo Mode to expose valid QR/OTP codes
 * for the active delivery so verification can be tested on a single device.
 */
@Composable
fun DemoCredentialsCollapsibleCard(
    credentials: DemoCredentials,
    onFillOtp: (String) -> Unit,
    onSubmitDemoQr: (String) -> Unit,
    actionsEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    var copiedLabel by rememberSaveable { mutableStateOf<String?>(null) }

    Surface(
        color = MoroccanNavySurface,
        border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("demo_credentials_card")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("demo_credentials_toggle"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Science,
                    contentDescription = null,
                    tint = StatusWarning,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${strings.demoCredentialsCardTitle} (#${credentials.orderNumber})",
                    style = MaterialTheme.typography.labelLarge,
                    color = StatusWarning,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) {
                        strings.demoCredentialsHideAction
                    } else {
                        strings.demoCredentialsShowAction
                    },
                    tint = StatusWarning
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.demoCredentialsOtpLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = credentials.otpCode,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = ZelligeArchGold,
                                modifier = Modifier.testTag("demo_otp_value")
                            )
                        }
                        TextButton(
                            onClick = {
                                copyToClipboard(context, "Demo OTP", credentials.otpCode)
                                copiedLabel = strings.demoCredentialsCopiedHint
                            },
                            modifier = Modifier.testTag("demo_copy_otp_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = strings.demoCredentialsCopyAction,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(strings.demoCredentialsCopyAction)
                        }
                        TextButton(
                            onClick = { onFillOtp(credentials.otpCode) },
                            enabled = actionsEnabled,
                            modifier = Modifier.testTag("demo_fill_otp_btn")
                        ) {
                            Text(strings.demoCredentialsFillOtpAction, color = ZelligeArchGold)
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = strings.demoCredentialsQrLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = credentials.qrPayloadUri,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = ZelligeCream,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("demo_qr_value")
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    copyToClipboard(context, "Demo QR", credentials.qrPayloadUri)
                                    copiedLabel = strings.demoCredentialsCopiedHint
                                },
                                modifier = Modifier.testTag("demo_copy_qr_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = strings.demoCredentialsCopyAction,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(strings.demoCredentialsCopyAction)
                            }
                            OutlinedButton(
                                onClick = { onSubmitDemoQr(credentials.qrPayloadUri) },
                                enabled = actionsEnabled,
                                border = BorderStroke(1.dp, StatusWarning.copy(alpha = 0.7f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusWarning),
                                modifier = Modifier.testTag("demo_submit_qr_btn")
                            ) {
                                Text(strings.demoCredentialsTestQrAction)
                            }
                        }
                    }

                    copiedLabel?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusWarning
                        )
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    manager.setPrimaryClip(ClipData.newPlainText(label, text))
}
