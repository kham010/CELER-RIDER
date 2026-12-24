package com.example.i18n

import com.example.domain.onboarding.OnboardingError
import com.example.domain.onboarding.RiderDocumentType
import com.example.domain.onboarding.VehicleType

/**
 * Dedicated localized strings for rider onboarding, document upload, and review submission
 * across FR (default), EN, and AR.
 *
 * Kept outside [RiderStrings] so [RiderStrings] stays well under the JVM 255-parameter
 * constructor limit.
 */
data class OnboardingStrings(
    val screenTitle: String,
    val screenSubtitle: String,
    val rejectedScreenTitle: String,
    val rejectedBannerTitle: String,
    val rejectedBannerHint: String,
    val profileSectionTitle: String,
    val fullNameLabel: String,
    val fullNamePlaceholder: String,
    val fullNameError: String,
    val phoneLabel: String,
    val phoneError: String,
    val cityLabel: String,
    val cityPlaceholder: String,
    val customCityLabel: String,
    val customCityPlaceholder: String,
    val cityError: String,
    val vehicleTypeLabel: String,
    val vehicleBicycle: String,
    val vehicleScooter: String,
    val vehicleMotorcycle: String,
    val vehicleCar: String,
    val vehicleChangeNote: String,
    val documentsSectionTitle: String,
    val documentsProgressPrefix: String,
    val documentsLoadingLabel: String,
    val docNationalIdFront: String,
    val docNationalIdBack: String,
    val docSelfie: String,
    val docDrivingLicense: String,
    val docVehicleRegistration: String,
    val docStatusNotUploaded: String,
    val docStatusUploading: String,
    val docStatusUploaded: String,
    val docStatusFailed: String,
    val takePhotoAction: String,
    val chooseFromGalleryAction: String,
    val retryUploadAction: String,
    val privacyNoticeTitle: String,
    val privacyNoticeText: String,
    val privacyConsentCheckboxLabel: String,
    val privacyConsentAcceptAction: String,
    val privacyConsentCancelAction: String,
    val submitForReviewAction: String,
    val submittingLabel: String,
    val submitIncompleteHint: String,
    val missingDocumentsPrefix: String,
    val errorNotARider: String,
    val errorInvalidStatus: String,
    val errorEmailNotConfirmed: String,
    val errorProfileIncomplete: String,
    val errorMissingDocuments: String,
    val errorFileTooLarge: String,
    val errorUnsupportedFileType: String,
    val errorImageProcessingFailed: String,
    val errorCameraUnavailable: String,
    val errorStorageDeleteFailed: String,
    val errorStorageUploadFailed: String,
    val errorDbDeleteFailed: String,
    val errorDbInsertFailed: String,
    val errorNotAuthenticated: String,
    val errorNetwork: String,
    val errorUnknown: String
) {
    fun vehicleLabel(type: VehicleType): String = when (type) {
        VehicleType.BICYCLE -> vehicleBicycle
        VehicleType.SCOOTER -> vehicleScooter
        VehicleType.MOTORCYCLE -> vehicleMotorcycle
        VehicleType.CAR -> vehicleCar
    }

    fun documentLabel(type: RiderDocumentType): String = when (type) {
        RiderDocumentType.NATIONAL_ID_FRONT -> docNationalIdFront
        RiderDocumentType.NATIONAL_ID_BACK -> docNationalIdBack
        RiderDocumentType.SELFIE -> docSelfie
        RiderDocumentType.DRIVING_LICENSE -> docDrivingLicense
        RiderDocumentType.VEHICLE_REGISTRATION -> docVehicleRegistration
    }

    fun errorMessage(error: OnboardingError): String = when (error) {
        OnboardingError.NOT_A_RIDER -> errorNotARider
        OnboardingError.INVALID_STATUS -> errorInvalidStatus
        OnboardingError.EMAIL_NOT_CONFIRMED -> errorEmailNotConfirmed
        OnboardingError.PROFILE_INCOMPLETE -> errorProfileIncomplete
        OnboardingError.MISSING_DOCUMENTS -> errorMissingDocuments
        OnboardingError.INVALID_FULL_NAME -> fullNameError
        OnboardingError.INVALID_PHONE -> phoneError
        OnboardingError.INVALID_CITY -> cityError
        OnboardingError.FILE_TOO_LARGE -> errorFileTooLarge
        OnboardingError.UNSUPPORTED_FILE_TYPE -> errorUnsupportedFileType
        OnboardingError.IMAGE_PROCESSING_FAILED -> errorImageProcessingFailed
        OnboardingError.CAMERA_UNAVAILABLE -> errorCameraUnavailable
        OnboardingError.NOT_AUTHENTICATED -> errorNotAuthenticated
        OnboardingError.STORAGE_DELETE_FAILED -> errorStorageDeleteFailed
        OnboardingError.STORAGE_UPLOAD_FAILED -> errorStorageUploadFailed
        OnboardingError.DB_DELETE_FAILED -> errorDbDeleteFailed
        OnboardingError.DB_INSERT_FAILED -> errorDbInsertFailed
        OnboardingError.NETWORK_ERROR -> errorNetwork
        OnboardingError.UNKNOWN -> errorUnknown
    }
}

fun onboardingStringsFor(language: AppLanguage): OnboardingStrings = when (language) {
    AppLanguage.FR -> OnboardingStrings(
        screenTitle = "Compléter votre profil",
        screenSubtitle = "Renseignez vos informations et importez vos documents pour activer votre compte.",
        rejectedScreenTitle = "Mettre à jour votre dossier",
        rejectedBannerTitle = "Dossier refusé — correction requise",
        rejectedBannerHint = "Corrigez les éléments signalés ci-dessus puis renvoyez votre dossier pour examen.",
        profileSectionTitle = "Informations du livreur",
        fullNameLabel = "Nom complet",
        fullNamePlaceholder = "Ex : Youssef Benali",
        fullNameError = "Le nom complet doit contenir entre 2 et 100 caractères.",
        phoneLabel = "Numéro de téléphone",
        phoneError = "Numéro de téléphone invalide (9 à 15 chiffres, + optionnel).",
        cityLabel = "Ville",
        cityPlaceholder = "Choisissez votre ville",
        customCityLabel = "Nom de votre ville",
        customCityPlaceholder = "Saisissez votre ville",
        cityError = "Veuillez sélectionner ou saisir votre ville.",
        vehicleTypeLabel = "Type de véhicule",
        vehicleBicycle = "Vélo",
        vehicleScooter = "Scooter",
        vehicleMotorcycle = "Moto",
        vehicleCar = "Voiture",
        vehicleChangeNote = "Les documents déjà importés restent conservés si vous changez de véhicule.",
        documentsSectionTitle = "Documents requis",
        documentsProgressPrefix = "Importés :",
        documentsLoadingLabel = "Chargement de vos documents...",
        docNationalIdFront = "Carte nationale (recto)",
        docNationalIdBack = "Carte nationale (verso)",
        docSelfie = "Selfie de vérification",
        docDrivingLicense = "Permis de conduire",
        docVehicleRegistration = "Carte grise du véhicule",
        docStatusNotUploaded = "Non importé",
        docStatusUploading = "Importation...",
        docStatusUploaded = "Importé ✓",
        docStatusFailed = "Échec",
        takePhotoAction = "Prendre une photo",
        chooseFromGalleryAction = "Galerie",
        retryUploadAction = "Réessayer",
        privacyNoticeTitle = "Confidentialité de vos documents",
        privacyNoticeText = "Vos documents sont utilisés uniquement pour vérifier votre identité et ne sont visibles que par l'équipe Awideg autorisée.",
        privacyConsentCheckboxLabel = "J'accepte l'utilisation de mes documents pour la vérification de mon identité.",
        privacyConsentAcceptAction = "Accepter et continuer",
        privacyConsentCancelAction = "Annuler",
        submitForReviewAction = "Envoyer pour examen",
        submittingLabel = "Envoi en cours...",
        submitIncompleteHint = "Complétez tous les champs et importez chaque document requis pour envoyer.",
        missingDocumentsPrefix = "Documents manquants :",
        errorNotARider = "Ce compte n'est pas enregistré comme compte livreur.",
        errorInvalidStatus = "Votre compte ne permet pas de soumettre un dossier pour le moment.",
        errorEmailNotConfirmed = "Veuillez d'abord confirmer votre adresse e-mail.",
        errorProfileIncomplete = "Certaines informations du profil sont encore incomplètes.",
        errorMissingDocuments = "Certains documents requis sont manquants.",
        errorFileTooLarge = "Le fichier dépasse la taille maximale autorisée de 5 Mo.",
        errorUnsupportedFileType = "Format non pris en charge. Utilisez JPEG, PNG, WebP ou PDF.",
        errorImageProcessingFailed = "Impossible de traiter cette image. Essayez une autre photo.",
        errorCameraUnavailable = "Appareil photo indisponible ici. Veuillez choisir depuis la galerie.",
        errorStorageDeleteFailed = "Impossible de remplacer l'ancien fichier. Réessayez.",
        errorStorageUploadFailed = "Échec de l'envoi du fichier. Vérifiez votre connexion et réessayez.",
        errorDbDeleteFailed = "Échec de la mise à jour de l'ancien enregistrement. Réessayez.",
        errorDbInsertFailed = "Échec de l'enregistrement du document. Réessayez.",
        errorNotAuthenticated = "Session expirée. Veuillez vous reconnecter.",
        errorNetwork = "Erreur réseau. Vérifiez votre connexion internet et réessayez.",
        errorUnknown = "Une erreur inattendue est survenue. Veuillez réessayer."
    )

    AppLanguage.EN -> OnboardingStrings(
        screenTitle = "Complete your profile",
        screenSubtitle = "Provide your rider details and upload your documents to activate your account.",
        rejectedScreenTitle = "Update your application",
        rejectedBannerTitle = "Application rejected — action required",
        rejectedBannerHint = "Fix the issue noted above, re-upload any affected documents, and submit again.",
        profileSectionTitle = "Rider details",
        fullNameLabel = "Full name",
        fullNamePlaceholder = "e.g. Youssef Benali",
        fullNameError = "Full name must be between 2 and 100 characters.",
        phoneLabel = "Phone number",
        phoneError = "Invalid phone number (9–15 digits, optional +).",
        cityLabel = "City",
        cityPlaceholder = "Select your city",
        customCityLabel = "Enter your city",
        customCityPlaceholder = "City name",
        cityError = "Please select or enter your city.",
        vehicleTypeLabel = "Vehicle type",
        vehicleBicycle = "Bicycle",
        vehicleScooter = "Scooter",
        vehicleMotorcycle = "Motorcycle",
        vehicleCar = "Car",
        vehicleChangeNote = "Previously uploaded documents are kept if you change your vehicle type.",
        documentsSectionTitle = "Required documents",
        documentsProgressPrefix = "Uploaded:",
        documentsLoadingLabel = "Loading your documents...",
        docNationalIdFront = "National ID (front)",
        docNationalIdBack = "National ID (back)",
        docSelfie = "Selfie photo",
        docDrivingLicense = "Driving license",
        docVehicleRegistration = "Vehicle registration",
        docStatusNotUploaded = "Not uploaded",
        docStatusUploading = "Uploading...",
        docStatusUploaded = "Uploaded ✓",
        docStatusFailed = "Failed",
        takePhotoAction = "Take photo",
        chooseFromGalleryAction = "Choose from gallery",
        retryUploadAction = "Retry",
        privacyNoticeTitle = "Document privacy",
        privacyNoticeText = "Your documents are used solely to verify your identity and are only visible to authorized Awideg team members.",
        privacyConsentCheckboxLabel = "I agree to share these documents solely for identity verification.",
        privacyConsentAcceptAction = "Accept and continue",
        privacyConsentCancelAction = "Cancel",
        submitForReviewAction = "Submit for review",
        submittingLabel = "Submitting...",
        submitIncompleteHint = "Complete all profile fields and upload every required document to enable submit.",
        missingDocumentsPrefix = "Missing documents:",
        errorNotARider = "This account is not registered as a rider account.",
        errorInvalidStatus = "Your account status does not allow submitting right now.",
        errorEmailNotConfirmed = "Please confirm your email address first.",
        errorProfileIncomplete = "Some profile fields are still incomplete.",
        errorMissingDocuments = "Some required documents are missing.",
        errorFileTooLarge = "File exceeds the 5 MB maximum size limit after processing.",
        errorUnsupportedFileType = "Unsupported file type. Use JPEG, PNG, WebP, or PDF.",
        errorImageProcessingFailed = "Could not process this image. Please try another photo.",
        errorCameraUnavailable = "Camera is unavailable here. Please choose from the gallery.",
        errorStorageDeleteFailed = "Could not remove the previous file. Please retry.",
        errorStorageUploadFailed = "File upload failed. Check your connection and retry.",
        errorDbDeleteFailed = "Could not clear the previous document record. Please retry.",
        errorDbInsertFailed = "Could not save the document record. Please retry.",
        errorNotAuthenticated = "Session expired. Please sign in again.",
        errorNetwork = "Network error. Please check your internet connection and retry.",
        errorUnknown = "An unexpected error occurred. Please try again."
    )

    AppLanguage.AR -> OnboardingStrings(
        screenTitle = "إكمال الملف الشخصي",
        screenSubtitle = "أدخل معلوماتك وارفع وثائقك المطلوبة لتفعيل حسابك كسائق.",
        rejectedScreenTitle = "تحديث طلبك",
        rejectedBannerTitle = "تم رفض الطلب — يرجى التصحيح",
        rejectedBannerHint = "صحّح الملاحظة المذكورة أعلاه ثم أعد إرسال ملفك للمراجعة.",
        profileSectionTitle = "معلومات السائق",
        fullNameLabel = "الاسم الكامل",
        fullNamePlaceholder = "مثال: يوسف بنعلي",
        fullNameError = "يجب أن يكون الاسم الكامل بين 2 و100 حرف.",
        phoneLabel = "رقم الهاتف",
        phoneError = "رقم الهاتف غير صالح (9 إلى 15 رقماً، مع + اختيارية).",
        cityLabel = "المدينة",
        cityPlaceholder = "اختر مدينتك",
        customCityLabel = "أدخل اسم المدينة",
        customCityPlaceholder = "اسم المدينة",
        cityError = "يرجى اختيار أو إدخال مدينتك.",
        vehicleTypeLabel = "نوع المركبة",
        vehicleBicycle = "دراجة هوائية",
        vehicleScooter = "سكوتر",
        vehicleMotorcycle = "دراجة نارية",
        vehicleCar = "سيارة",
        vehicleChangeNote = "تبقى الوثائق المرفوعة مسبقاً محفوظة عند تغيير نوع المركبة.",
        documentsSectionTitle = "الوثائق المطلوبة",
        documentsProgressPrefix = "المرفوعة:",
        documentsLoadingLabel = "جاري تحميل وثائقك...",
        docNationalIdFront = "البطاقة الوطنية (الوجه الأمامي)",
        docNationalIdBack = "البطاقة الوطنية (الوجه الخلفي)",
        docSelfie = "صورة سيلفي للتحقق",
        docDrivingLicense = "رخصة السياقة",
        docVehicleRegistration = "وثيقة المركبة (البطاقة الرمادية)",
        docStatusNotUploaded = "لم تُرفع",
        docStatusUploading = "جارٍ الرفع...",
        docStatusUploaded = "مرفوعة ✓",
        docStatusFailed = "فشل الرفع",
        takePhotoAction = "التقاط صورة",
        chooseFromGalleryAction = "اختيار من المعرض",
        retryUploadAction = "إعادة المحاولة",
        privacyNoticeTitle = "خصوصية وثائقك",
        privacyNoticeText = "تُستخدم وثائقك للتحقق من هويتك فقط، ولا يراها إلا فريق Awideg المخوّل.",
        privacyConsentCheckboxLabel = "أوافق على استخدام وثائقي للتحقق من هويتي فقط.",
        privacyConsentAcceptAction = "موافق ومتابعة",
        privacyConsentCancelAction = "إلغاء",
        submitForReviewAction = "إرسال للمراجعة",
        submittingLabel = "جارٍ الإرسال...",
        submitIncompleteHint = "أكمل جميع الحقول وارفع كل الوثائق المطلوبة لتفعيل زر الإرسال.",
        missingDocumentsPrefix = "الوثائق الناقصة:",
        errorNotARider = "هذا الحساب غير مسجّل كحساب سائق.",
        errorInvalidStatus = "حالة حسابك لا تسمح بالإرسال حالياً.",
        errorEmailNotConfirmed = "يرجى تأكيد بريدك الإلكتروني أولاً.",
        errorProfileIncomplete = "بعض معلومات الملف الشخصي لا تزال غير مكتملة.",
        errorMissingDocuments = "بعض الوثائق المطلوبة غير مرفوعة.",
        errorFileTooLarge = "حجم الملف يتجاوز الحد الأقصى المسموح به (5 ميجابايت).",
        errorUnsupportedFileType = "نوع الملف غير مدعوم. استخدم JPEG أو PNG أو WebP أو PDF.",
        errorImageProcessingFailed = "تعذرت معالجة هذه الصورة. جرّب صورة أخرى.",
        errorCameraUnavailable = "الكاميرا غير متاحة هنا. يرجى اختيار صورة من المعرض.",
        errorStorageDeleteFailed = "تعذر حذف الملف السابق من التخزين. أعد المحاولة.",
        errorStorageUploadFailed = "فشل رفع الملف. تحقق من اتصالك وأعد المحاولة.",
        errorDbDeleteFailed = "تعذر حذف السجل السابق للوثيقة. أعد المحاولة.",
        errorDbInsertFailed = "تعذر حفظ بيانات الوثيقة. أعد المحاولة.",
        errorNotAuthenticated = "انتهت الجلسة. يرجى تسجيل الدخول مجدداً.",
        errorNetwork = "تعذر الاتصال بالشبكة. تحقق من الإنترنت وأعد المحاولة.",
        errorUnknown = "حدث خطأ غير متوقع. يرجى المحاولة مرة أخرى."
    )
}
