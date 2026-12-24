package com.example.i18n

enum class AppLanguage(val code: String, val displayLabel: String, val isRtl: Boolean) {
    EN("en", "English", false),
    AR("ar", "العربية", true),
    FR("fr", "Français", false)
}

data class AwidegStrings(
    val brandName: String,
    val brandTagline: String,
    val welcomeTitle: String,
    val welcomeSubtitle: String,
    val welcomeCta: String,
    val profileTitle: String,
    val languageSetting: String,
    val darkThemeSetting: String
)

fun stringsFor(language: AppLanguage): AwidegStrings = when (language) {
    AppLanguage.EN -> AwidegStrings(
        brandName = "Awideg",
        brandTagline = "Fresh kitchens, swift delivery",
        welcomeTitle = "Welcome to Awideg Rider",
        welcomeSubtitle = "Accept delivery assignments, navigate routes and complete every drop-off",
        welcomeCta = "Get started now",
        profileTitle = "Account & Preferences",
        languageSetting = "Language (RTL supported)",
        darkThemeSetting = "Dark Appearance"
    )

    AppLanguage.AR -> AwidegStrings(
        brandName = "أويدغ",
        brandTagline = "مطابخ طازجة وتوصيل سريع",
        welcomeTitle = "مرحباً بكم في أويدغ رايدر",
        welcomeSubtitle = "اقبل مهام التوصيل، وتابع المسار وأكمل كل توصيلة بسهولة",
        welcomeCta = "ابدأ الآن",
        profileTitle = "الحساب والتفضيلات",
        languageSetting = "اللغة (دعم RTL)",
        darkThemeSetting = "المظهر الداكن"
    )

    AppLanguage.FR -> AwidegStrings(
        brandName = "Awideg",
        brandTagline = "Cuisines locales, livraison rapide",
        welcomeTitle = "Bienvenue sur Awideg Rider",
        welcomeSubtitle = "Acceptez vos livraisons, suivez l'itinéraire et finalisez chaque course",
        welcomeCta = "Commencer maintenant",
        profileTitle = "Compte et Préférences",
        languageSetting = "Langue (support RTL)",
        darkThemeSetting = "Mode sombre"
    )
}
