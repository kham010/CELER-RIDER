package com.example.ui.auth

import com.example.util.PhoneValidator
import com.example.util.ProfileValidator

data class LoginFormValidation(
    val isEmailValid: Boolean,
    val isPasswordValid: Boolean,
    val normalizedEmail: String
) {
    val isValid: Boolean get() = isEmailValid && isPasswordValid
}

data class RegisterFormValidation(
    val isEmailValid: Boolean,
    val isPhoneValid: Boolean,
    val isPasswordValid: Boolean,
    val isConfirmPasswordValid: Boolean,
    val normalizedEmail: String,
    val normalizedPhone: String?
) {
    val isValid: Boolean
        get() = isEmailValid && isPhoneValid && isPasswordValid && isConfirmPasswordValid
}

object AuthFormValidator {
    const val MIN_PASSWORD_LENGTH = 8

    fun isValidRequiredEmail(rawEmail: String): Boolean {
        val trimmed = rawEmail.trim()
        return trimmed.isNotEmpty() && ProfileValidator.isValidEmail(trimmed)
    }

    fun validateLogin(email: String, password: String): LoginFormValidation {
        val trimmedEmail = email.trim()
        return LoginFormValidation(
            isEmailValid = isValidRequiredEmail(trimmedEmail),
            isPasswordValid = password.isNotEmpty(),
            normalizedEmail = trimmedEmail
        )
    }

    fun validateRegister(
        email: String,
        phone: String,
        password: String,
        confirmPassword: String
    ): RegisterFormValidation {
        val trimmedEmail = email.trim()
        val normalizedPhone = PhoneValidator.normalizePhoneNumber(phone)
        return RegisterFormValidation(
            isEmailValid = isValidRequiredEmail(trimmedEmail),
            isPhoneValid = normalizedPhone != null,
            isPasswordValid = password.length >= MIN_PASSWORD_LENGTH,
            isConfirmPasswordValid = confirmPassword.isNotEmpty() && confirmPassword == password,
            normalizedEmail = trimmedEmail,
            normalizedPhone = normalizedPhone
        )
    }
}
