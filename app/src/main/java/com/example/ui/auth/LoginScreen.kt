package com.example.ui.auth

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.i18n.AppLanguage
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.ZelligeArchGold

@Composable
fun LoginScreen(
    isLoading: Boolean,
    error: AuthScreenError?,
    onSignIn: (email: String, password: String) -> Unit,
    onCreateAccountClick: () -> Unit,
    onSelectLanguage: ((AppLanguage) -> Unit)? = null,
    onDebugBypassClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    AuthScreenScaffold(
        title = strings.auth.loginTitle,
        subtitle = strings.auth.loginSubtitle,
        onSelectLanguage = onSelectLanguage,
        modifier = modifier.testTag("auth_login_screen")
    ) {
        if (error != null) {
            AuthBannerMessage(
                message = strings.auth.errorMessage(error),
                isError = true,
                modifier = Modifier.testTag("auth_login_error_banner")
            )
        }

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text(strings.auth.emailLabel) },
            placeholder = { Text(strings.auth.emailPlaceholder) },
            leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_login_email_input")
        )

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(strings.auth.passwordLabel) },
            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
            trailingIcon = {
                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier.testTag("auth_login_toggle_password")
                ) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (passwordVisible) strings.auth.hidePassword else strings.auth.showPassword
                    )
                }
            },
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_login_password_input")
        )

        Spacer(modifier = Modifier.height(4.dp))

        ZelligeGradientButton(
            onClick = { onSignIn(email, password) },
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_login_submit_btn")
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
                text = strings.auth.signInAction,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        TextButton(
            onClick = onCreateAccountClick,
            enabled = !isLoading,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .testTag("auth_go_to_register_btn")
        ) {
            Text(
                text = strings.auth.createAccountLink,
                color = ZelligeArchGold,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (BuildConfig.DEBUG && onDebugBypassClick != null) {
            TextButton(
                onClick = onDebugBypassClick,
                enabled = !isLoading,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .testTag("auth_debug_bypass_btn")
            ) {
                Text(
                    text = strings.auth.debugBypassLink,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
