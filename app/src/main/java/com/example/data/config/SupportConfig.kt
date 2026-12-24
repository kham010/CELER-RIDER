package com.example.data.config

import com.example.util.PhoneValidator

/**
 * Central configuration for support contact information.
 * Keep [SUPPORT_PHONE] null until a verified production number is supplied.
 */
object SupportConfig {
    val SUPPORT_PHONE: String? = null

    /**
     * Returns a normalized support phone number only when [SUPPORT_PHONE] is non-null
     * and passes [PhoneValidator], otherwise null (which keeps the call-support button hidden).
     */
    fun validatedSupportPhone(): String? =
        SUPPORT_PHONE?.let { PhoneValidator.normalizePhoneNumber(it) }
}
