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
import androidx.compose.material.icons.filled.Phone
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
import com.example.i18n.AppLanguage
import com.example.ui.components.ZelligeGradientButton
import com.example.ui.theme.LocalRiderStrings
import com.example.ui.theme.ZelligeArchGold

@Composable
fun RegisterScreen(
    isLoading: Boolean,
    error: AuthScreenError?,
    onSignUp: (email: String, password: String, confirmPassword: String, phone: String) -> Unit,
    onBackToLoginClick: () -> Unit,
    onSelectLanguage: ((AppLanguage) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val strings = LocalRiderStrings.current
    var email by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var confirmPasswordVisible by rememberSaveable { mutableStateOf(false) }

    var emailError by rememberSaveable { mutableStateOf(false) }
    var phoneError by rememberSaveable { mutableStateOf(false) }
    var passwordError by rememberSaveable { mutableStateOf(false) }
    var confirmError by rememberSaveable { mutableStateOf(false) }

    AuthScreenScaffold(
        title = strings.auth.registerTitle,
        subtitle = strings.auth.registerSubtitle,
        onSelectLanguage = onSelectLanguage,
        modifier = modifier.testTag("auth_register_screen")
    ) {
        if (error != null) {
            AuthBannerMessage(
                message = strings.auth.errorMessage(error),
                isError = true,
                modifier = Modifier.testTag("auth_register_error_banner")
            )
        }

        OutlinedTextField(
            value = email,
            onValueChange = {
                email = it
                emailError = false
            },
            label = { Text(strings.auth.emailLabel) },
            placeholder = { Text(strings.auth.emailPlaceholder) },
            leadingIcon = { Icon(Icons.Filled.Email, contentDescription = null) },
            isError = emailError,
            supportingText = if (emailError) {
                {
                    Text(
                        text = strings.auth.fieldInvalidEmail,
                        modifier = Modifier.testTag("auth_register_email_error")
                    )
                }
            } else null,
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_register_email_input")
        )

        OutlinedTextField(
            value = phone,
            onValueChange = {
                phone = it
                phoneError = false
            },
            label = { Text(strings.auth.phoneLabel) },
            placeholder = { Text(strings.auth.phonePlaceholder) },
            leadingIcon = { Icon(Icons.Filled.Phone, contentDescription = null) },
            isError = phoneError,
            supportingText = if (phoneError) {
                {
                    Text(
                        text = strings.auth.fieldInvalidPhone,
                        modifier = Modifier.testTag("auth_register_phone_error")
                    )
                }
            } else null,
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_register_phone_input")
        )

        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                passwordError = false
            },
            label = { Text(strings.auth.passwordLabel) },
            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
            trailingIcon = {
                IconButton(
                    onClick = { passwordVisible = !passwordVisible },
                    modifier = Modifier.testTag("auth_register_toggle_password")
                ) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (passwordVisible) strings.auth.hidePassword else strings.auth.showPassword
                    )
                }
            },
            isError = passwordError,
            supportingText = if (passwordError) {
                {
                    Text(
                        text = strings.auth.fieldWeakPassword,
                        modifier = Modifier.testTag("auth_register_password_error")
                    )
                }
            } else null,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_register_password_input")
        )

        OutlinedTextField(
            value = confirmPassword,
            onValueChange = {
                confirmPassword = it
                confirmError = false
            },
            label = { Text(strings.auth.confirmPasswordLabel) },
            leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
            trailingIcon = {
                IconButton(
                    onClick = { confirmPasswordVisible = !confirmPasswordVisible },
                    modifier = Modifier.testTag("auth_register_toggle_confirm_password")
                ) {
                    Icon(
                        imageVector = if (confirmPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (confirmPasswordVisible) strings.auth.hidePassword else strings.auth.showPassword
                    )
                }
            },
            isError = confirmError,
            supportingText = if (confirmError) {
                {
                    Text(
                        text = strings.auth.fieldPasswordMismatch,
                        modifier = Modifier.testTag("auth_register_confirm_error")
                    )
                }
            } else null,
            visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_register_confirm_input")
        )

        Spacer(modifier = Modifier.height(4.dp))

        ZelligeGradientButton(
            onClick = {
                val result = AuthFormValidator.validateRegister(email, phone, password, confirmPassword)
                emailError = !result.isEmailValid
                phoneError = !result.isPhoneValid
                passwordError = !result.isPasswordValid
                confirmError = !result.isConfirmPasswordValid
                if (result.isValid && result.normalizedPhone != null) {
                    onSignUp(result.normalizedEmail, password, confirmPassword, result.normalizedPhone)
                }
            },
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("auth_register_submit_btn")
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
                text = strings.auth.signUpAction,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }

        TextButton(
            onClick = onBackToLoginClick,
            enabled = !isLoading,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .testTag("auth_go_to_login_btn")
        ) {
            Text(
                text = strings.auth.alreadyHaveAccountLink,
                color = ZelligeArchGold,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
