package com.example.ui.auth

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.ZelligeArchGold

@Composable
fun EmailVerificationPendingScreen(
    email: String,
    cooldownSecondsRemaining: Int,
    isLoading: Boolean,
    error: AuthScreenError?,
    infoMessage: AuthInfoMessage?,
    onConfirmedClick: () -> Unit,
    onResendClick: () -> Unit,
    onBackToLoginClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current
    val resendEnabled = !isLoading && cooldownSecondsRemaining <= 0

    AuthScreenScaffold(
        title = strings.auth.verifyEmailTitle,
        modifier = modifier.testTag("auth_verify_email_screen")
    ) {
        Icon(
            imageVector = Icons.Filled.MarkEmailRead,
            contentDescription = strings.auth.verifyEmailTitle,
            tint = ZelligeArchGold,
            modifier = Modifier
                .size(56.dp)
                .align(Alignment.CenterHorizontally)
        )

        Text(
            text = "${strings.auth.verifyEmailBodyPrefix} $email",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = strings.auth.verifyEmailHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        if (error != null) {
            AuthBannerMessage(
                message = strings.auth.errorMessage(error),
                isError = true,
                modifier = Modifier.testTag("auth_verify_error_banner")
            )
        } else if (infoMessage == AuthInfoMessage.CONFIRMATION_EMAIL_RESENT) {
            AuthBannerMessage(
                message = strings.auth.verifyEmailResentNotice,
                isError = false,
                modifier = Modifier.testTag("auth_verify_info_banner")
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        ZelligeGradientButton(
            onClick = onConfirmedClick,
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_verify_confirmed_btn")
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = strings.auth.verifyConfirmedAction,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        OutlinedButton(
            onClick = onResendClick,
            enabled = resendEnabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_verify_resend_btn")
        ) {
            val label = if (cooldownSecondsRemaining > 0) {
                "${strings.auth.verifyResendCooldownPrefix} $cooldownSecondsRemaining${strings.auth.verifyResendCooldownSuffix}"
            } else {
                strings.auth.verifyResendAction
            }
            Text(text = label)
        }

        TextButton(
            onClick = onBackToLoginClick,
            enabled = !isLoading,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .testTag("auth_verify_back_to_login_btn")
        ) {
            Text(text = strings.auth.backToLoginAction, color = ZelligeArchGold)
        }
    }
}
