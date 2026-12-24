package com.example.util

data class ProfileValidationResult(
    val isValid: Boolean,
    val normalizedName: String,
    val normalizedEmail: String,
    val normalizedPhone: String?,
    val isNameValid: Boolean,
    val isEmailValid: Boolean,
    val isPhoneValid: Boolean
)

object ProfileValidator {
    private val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun isValidEmail(rawEmail: String): Boolean {
        val trimmed = rawEmail.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed.contains("..")) return false
        return emailRegex.matches(trimmed)
    }

    fun validate(fullName: String, email: String, phone: String): ProfileValidationResult {
        val normalizedName = fullName.trim()
        val normalizedEmail = email.trim()
        val normalizedPhone = PhoneValidator.normalizePhoneNumber(phone)
        val isNameValid = normalizedName.isNotEmpty()
        val isEmailValid = isValidEmail(normalizedEmail)
        val isPhoneValid = normalizedPhone != null
        return ProfileValidationResult(
            isValid = isNameValid && isEmailValid && isPhoneValid,
            normalizedName = normalizedName,
            normalizedEmail = normalizedEmail,
            normalizedPhone = normalizedPhone,
            isNameValid = isNameValid,
            isEmailValid = isEmailValid,
            isPhoneValid = isPhoneValid
        )
    }
}
