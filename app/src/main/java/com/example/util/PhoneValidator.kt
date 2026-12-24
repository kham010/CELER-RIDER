package com.example.util

/**
 * Pure phone number validation and normalization shared across phone dialing
 * actions and form validation without coupling to Customer checkout domain logic.
 */
object PhoneValidator {

    private val allowedPhoneSeparators = setOf(' ', '-', '(', ')')

    /**
     * Returns a normalized phone value (optional leading '+', digits only) or null when invalid.
     * Spaces, dashes, and parentheses are accepted as formatting; letters and other symbols are not.
     */
    fun normalizePhoneNumber(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val hasPlusPrefix = trimmed.startsWith("+")
        val body = if (hasPlusPrefix) trimmed.substring(1) else trimmed
        if (body.isEmpty()) return null

        val digits = StringBuilder()
        body.forEach { ch ->
            when {
                ch in '0'..'9' -> digits.append(ch)
                ch in allowedPhoneSeparators -> Unit
                else -> return null
            }
        }
        if (digits.length !in 9..15) return null
        return (if (hasPlusPrefix) "+" else "") + digits.toString()
    }

    fun isValidPhoneNumber(raw: String): Boolean = normalizePhoneNumber(raw) != null
}
