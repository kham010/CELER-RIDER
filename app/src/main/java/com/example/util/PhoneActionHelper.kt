package com.example.util

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.i18n.SharedUiStrings

enum class PhoneDialOutcome {
    DIAL_OPENED,
    MISSING_NUMBER,
    INVALID_NUMBER,
    NO_DIALER_APP
}

data class PhoneDialResult(
    val outcome: PhoneDialOutcome,
    val normalizedNumber: String? = null
)

data class PhoneDialErrorStrings(
    val missingNumber: String,
    val invalidNumber: String,
    val noDialerApp: String
)

object PhoneActionHelper {
    private val bidiControlChars = setOf(
        '\u200E', '\u200F',
        '\u202A', '\u202B', '\u202C', '\u202D', '\u202E',
        '\u2066', '\u2067', '\u2068', '\u2069'
    )

    fun sanitizePhoneInput(rawPhone: String?): String {
        if (rawPhone == null) return ""
        return rawPhone.filterNot { it in bidiControlChars }.trim()
    }

    /**
     * Validates and normalizes local and international phone numbers before opening ACTION_DIAL.
     * Returns null for blank or invalid inputs.
     */
    fun normalizePhoneForDial(rawPhone: String?): String? {
        val cleaned = sanitizePhoneInput(rawPhone)
        if (cleaned.isEmpty()) return null
        return PhoneValidator.normalizePhoneNumber(cleaned)
    }

    fun buildDialIntent(normalizedNumber: String, fromActivity: Boolean = true): Intent {
        return Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", normalizedNumber, null)).apply {
            if (!fromActivity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }

    fun openPhoneDialer(context: Context, rawPhone: String?): PhoneDialResult {
        val cleaned = sanitizePhoneInput(rawPhone)
        if (cleaned.isEmpty()) {
            return PhoneDialResult(PhoneDialOutcome.MISSING_NUMBER)
        }
        val normalized = normalizePhoneForDial(cleaned)
            ?: return PhoneDialResult(PhoneDialOutcome.INVALID_NUMBER)

        val dialIntent = buildDialIntent(normalized, fromActivity = context is Activity)
        if (dialIntent.resolveActivity(context.packageManager) == null) {
            return PhoneDialResult(PhoneDialOutcome.NO_DIALER_APP, normalized)
        }

        return try {
            context.startActivity(dialIntent)
            PhoneDialResult(PhoneDialOutcome.DIAL_OPENED, normalized)
        } catch (_: ActivityNotFoundException) {
            PhoneDialResult(PhoneDialOutcome.NO_DIALER_APP, normalized)
        } catch (_: SecurityException) {
            PhoneDialResult(PhoneDialOutcome.NO_DIALER_APP, normalized)
        } catch (_: RuntimeException) {
            PhoneDialResult(PhoneDialOutcome.NO_DIALER_APP, normalized)
        }
    }

    fun errorMessageFor(outcome: PhoneDialOutcome, strings: PhoneDialErrorStrings): String? {
        return when (outcome) {
            PhoneDialOutcome.DIAL_OPENED -> null
            PhoneDialOutcome.MISSING_NUMBER -> strings.missingNumber
            PhoneDialOutcome.INVALID_NUMBER -> strings.invalidNumber
            PhoneDialOutcome.NO_DIALER_APP -> strings.noDialerApp
        }
    }

    fun errorMessageFor(outcome: PhoneDialOutcome, strings: SharedUiStrings): String? {
        return errorMessageFor(
            outcome = outcome,
            strings = PhoneDialErrorStrings(
                missingNumber = strings.phoneMissingError,
                invalidNumber = strings.phoneInvalidError,
                noDialerApp = strings.noDialerAppFound
            )
        )
    }
}
