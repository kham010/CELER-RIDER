package com.example.domain.onboarding

import com.example.i18n.AppLanguage

enum class VehicleType(val remoteValue: String) {
    BICYCLE("BICYCLE"),
    SCOOTER("SCOOTER"),
    MOTORCYCLE("MOTORCYCLE"),
    CAR("CAR");

    companion object {
        fun fromRemote(raw: String?): VehicleType? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.remoteValue.equals(raw.trim(), ignoreCase = true) }
        }
    }
}

enum class RiderDocumentType(val remoteValue: String) {
    NATIONAL_ID_FRONT("NATIONAL_ID_FRONT"),
    NATIONAL_ID_BACK("NATIONAL_ID_BACK"),
    SELFIE("SELFIE"),
    DRIVING_LICENSE("DRIVING_LICENSE"),
    VEHICLE_REGISTRATION("VEHICLE_REGISTRATION");

    companion object {
        val BICYCLE_REQUIRED: List<RiderDocumentType> = listOf(
            NATIONAL_ID_FRONT,
            NATIONAL_ID_BACK,
            SELFIE
        )

        val MOTORIZED_REQUIRED: List<RiderDocumentType> = listOf(
            NATIONAL_ID_FRONT,
            NATIONAL_ID_BACK,
            SELFIE,
            DRIVING_LICENSE,
            VEHICLE_REGISTRATION
        )

        fun requiredFor(vehicleType: VehicleType): List<RiderDocumentType> =
            if (vehicleType == VehicleType.BICYCLE) BICYCLE_REQUIRED else MOTORIZED_REQUIRED

        fun fromRemote(raw: String?): RiderDocumentType? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.remoteValue.equals(raw.trim(), ignoreCase = true) }
        }
    }
}

enum class OnboardingError {
    NOT_A_RIDER,
    INVALID_STATUS,
    EMAIL_NOT_CONFIRMED,
    PROFILE_INCOMPLETE,
    MISSING_DOCUMENTS,
    INVALID_FULL_NAME,
    INVALID_PHONE,
    INVALID_CITY,
    FILE_TOO_LARGE,
    UNSUPPORTED_FILE_TYPE,
    IMAGE_PROCESSING_FAILED,
    CAMERA_UNAVAILABLE,
    NOT_AUTHENTICATED,
    STORAGE_DELETE_FAILED,
    STORAGE_UPLOAD_FAILED,
    DB_DELETE_FAILED,
    DB_INSERT_FAILED,
    NETWORK_ERROR,
    UNKNOWN
}

sealed interface RiderOnboardingResult<out T> {
    data class Success<T>(val data: T) : RiderOnboardingResult<T>
    data class MissingDocuments(val documents: List<RiderDocumentType>) : RiderOnboardingResult<Nothing>
    data class Error(val error: OnboardingError) : RiderOnboardingResult<Nothing>
}

data class MoroccanCity(
    val key: String,
    val fr: String,
    val en: String,
    val ar: String
) {
    fun localizedName(language: AppLanguage): String = when (language) {
        AppLanguage.FR -> fr
        AppLanguage.EN -> en
        AppLanguage.AR -> ar
    }
}

object MoroccanCities {
    const val OTHER_KEY = "OTHER"

    val list: List<MoroccanCity> = listOf(
        MoroccanCity("Casablanca", "Casablanca", "Casablanca", "الدار البيضاء"),
        MoroccanCity("Rabat", "Rabat", "Rabat", "الرباط"),
        MoroccanCity("Marrakech", "Marrakech", "Marrakech", "مراكش"),
        MoroccanCity("Tanger", "Tanger", "Tangier", "طنجة"),
        MoroccanCity("Fes", "Fès", "Fes", "فاس"),
        MoroccanCity("Agadir", "Agadir", "Agadir", "أكادير"),
        MoroccanCity("Meknes", "Meknès", "Meknes", "مكناس"),
        MoroccanCity("Oujda", "Oujda", "Oujda", "وجدة"),
        MoroccanCity("Kenitra", "Kénitra", "Kenitra", "القنيطرة"),
        MoroccanCity("Tetouan", "Tétouan", "Tetouan", "تطوان"),
        MoroccanCity("Sale", "Salé", "Sale", "سلا"),
        MoroccanCity("Mohammedia", "Mohammédia", "Mohammedia", "المحمدية"),
        MoroccanCity("El Jadida", "El Jadida", "El Jadida", "الجديدة"),
        MoroccanCity("Safi", "Safi", "Safi", "آسفي"),
        MoroccanCity("Beni Mellal", "Béni Mellal", "Beni Mellal", "بني ملال"),
        MoroccanCity("Nador", "Nador", "Nador", "الناظور"),
        MoroccanCity("Ouarzazate", "Ouarzazate", "Ouarzazate", "ورزازات"),
        MoroccanCity(OTHER_KEY, "Autre ville", "Other city", "مدينة أخرى")
    )

    fun matchInitialCity(rawCity: String?): Pair<String, String> {
        val trimmed = rawCity?.trim().orEmpty()
        if (trimmed.isEmpty()) return "" to ""
        val matched = list.firstOrNull { city ->
            city.key != OTHER_KEY && (
                city.key.equals(trimmed, ignoreCase = true) ||
                    city.fr.equals(trimmed, ignoreCase = true) ||
                    city.en.equals(trimmed, ignoreCase = true) ||
                    city.ar.equals(trimmed, ignoreCase = true)
                )
        }
        return if (matched != null) {
            matched.key to ""
        } else {
            OTHER_KEY to trimmed
        }
    }
}

interface RiderOnboardingRepository {
    suspend fun updateProfile(
        fullName: String,
        phone: String,
        city: String,
        vehicleType: VehicleType
    ): RiderOnboardingResult<Unit>

    suspend fun listUploadedDocuments(): RiderOnboardingResult<Set<RiderDocumentType>>

    suspend fun uploadDocument(
        type: RiderDocumentType,
        bytes: ByteArray,
        mimeType: String
    ): RiderOnboardingResult<Unit>

    suspend fun submitForReview(): RiderOnboardingResult<Unit>
}
