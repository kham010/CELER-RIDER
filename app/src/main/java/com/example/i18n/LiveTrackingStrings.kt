package com.example.i18n

/**
 * Dedicated localized strings for live rider GPS tracking across EN, AR, and FR.
 *
 * Kept in its own file because [RiderStrings] is at the JVM 255-parameter constructor limit.
 */
data class LiveTrackingStrings(
    val notificationChannelName: String,
    val notificationChannelDescription: String,
    val notificationTitle: String,
    val notificationText: String,
    val notificationGoOfflineAction: String,
    val notificationRationaleTitle: String,
    val notificationRationaleMessage: String,
    val notificationRationaleAllowAction: String,
    val notificationRationaleLaterAction: String,
    val notificationHiddenHint: String,
    val statusLiveActiveTitle: String,
    val statusLastUpdatePrefix: String,
    val statusWaitingForGps: String,
    val statusPermissionMissing: String,
    val statusMockDetectedTitle: String,
    val statusMockDetectedMessage: String,
    val statusMockCountPrefix: String,
    val statusPausedNoConnection: String,
    val statusStoppedNotActive: String,
    val profilePrivacyLine: String,
    val batteryTipTitle: String,
    val batteryTipMessage: String,
    val batteryTipButton: String
)

fun liveTrackingStringsFor(language: AppLanguage): LiveTrackingStrings = when (language) {
    AppLanguage.EN -> LiveTrackingStrings(
        notificationChannelName = "Live location sharing",
        notificationChannelDescription = "Shown while you are online and sharing your live position.",
        notificationTitle = "Awideg Rider is online",
        notificationText = "Sharing your location while you are online",
        notificationGoOfflineAction = "Go offline",
        notificationRationaleTitle = "Show online tracking notice",
        notificationRationaleMessage = "Allow notifications so you can see when your location is being shared and go offline in one tap.",
        notificationRationaleAllowAction = "Allow notifications",
        notificationRationaleLaterAction = "Not now",
        notificationHiddenHint = "Notifications are disabled, so the tracking notice is hidden while location sharing continues.",
        statusLiveActiveTitle = "Live location active",
        statusLastUpdatePrefix = "Last update:",
        statusWaitingForGps = "Waiting for GPS signal",
        statusPermissionMissing = "Permission missing",
        statusMockDetectedTitle = "Mock location detected",
        statusMockDetectedMessage = "Disable mock GPS apps to resume sharing. Simulated positions are never uploaded.",
        statusMockCountPrefix = "Ignored mock fixes:",
        statusPausedNoConnection = "Tracking paused (no connection)",
        statusStoppedNotActive = "Tracking stopped: account is not active.",
        profilePrivacyLine = "Your location is shared only while you are online.",
        batteryTipTitle = "Keep GPS reliable",
        batteryTipMessage = "If your phone stops location updates in the background, you can review battery optimization settings.",
        batteryTipButton = "Battery settings"
    )

    AppLanguage.FR -> LiveTrackingStrings(
        notificationChannelName = "Partage de position en direct",
        notificationChannelDescription = "Affichée lorsque vous êtes en ligne et partagez votre position.",
        notificationTitle = "Awideg Rider est en ligne",
        notificationText = "Partage de votre position tant que vous êtes en ligne",
        notificationGoOfflineAction = "Passer hors ligne",
        notificationRationaleTitle = "Afficher l'avis de suivi en direct",
        notificationRationaleMessage = "Autorisez les notifications pour voir quand votre position est partagée et passer hors ligne en un geste.",
        notificationRationaleAllowAction = "Autoriser",
        notificationRationaleLaterAction = "Plus tard",
        notificationHiddenHint = "Les notifications sont désactivées : l'avis est masqué mais le suivi continue.",
        statusLiveActiveTitle = "Localisation en direct active",
        statusLastUpdatePrefix = "Dernière mise à jour :",
        statusWaitingForGps = "En attente du signal GPS",
        statusPermissionMissing = "Autorisation manquante",
        statusMockDetectedTitle = "Position simulée détectée",
        statusMockDetectedMessage = "Désactivez les applications de GPS fictif. Les positions simulées ne sont pas envoyées.",
        statusMockCountPrefix = "Positions simulées ignorées :",
        statusPausedNoConnection = "Suivi en pause (hors connexion)",
        statusStoppedNotActive = "Suivi arrêté : votre compte n'est pas actif.",
        profilePrivacyLine = "Votre position est partagée uniquement lorsque vous êtes en ligne.",
        batteryTipTitle = "Assurer la fiabilité du GPS",
        batteryTipMessage = "Si votre téléphone interrompt le GPS en arrière-plan, vous pouvez vérifier les paramètres d'optimisation de batterie.",
        batteryTipButton = "Paramètres batterie"
    )

    AppLanguage.AR -> LiveTrackingStrings(
        notificationChannelName = "مشاركة الموقع المباشر",
        notificationChannelDescription = "تظهر أثناء اتصالك بالإنترنت ومشاركتك لموقعك المباشر.",
        notificationTitle = "Awideg Rider متصل الآن",
        notificationText = "تتم مشاركة موقعك أثناء اتصالك بالإنترنت",
        notificationGoOfflineAction = "إيقاف الاتصال",
        notificationRationaleTitle = "إظهار إشعار التتبع المباشر",
        notificationRationaleMessage = "اسمح بالإشعارات لمتابعة مشاركة موقعك وإيقاف الاتصال بلمسة واحدة.",
        notificationRationaleAllowAction = "السماح بالإشعارات",
        notificationRationaleLaterAction = "ليس الآن",
        notificationHiddenHint = "الإشعارات معطّلة؛ تم إخفاء إشعار التتبع مع استمرار مشاركة الموقع.",
        statusLiveActiveTitle = "الموقع المباشر نشط",
        statusLastUpdatePrefix = "آخر تحديث:",
        statusWaitingForGps = "بانتظار إشارة GPS",
        statusPermissionMissing = "صلاحية الموقع مفقودة",
        statusMockDetectedTitle = "تم اكتشاف موقع وهمي",
        statusMockDetectedMessage = "يرجى إيقاف تطبيقات الموقع الوهمي؛ لا يتم رفع المواقع المحاكاة.",
        statusMockCountPrefix = "مواقع وهمية تم تجاهلها:",
        statusPausedNoConnection = "تتبع الموقع متوقف مؤقتاً (لا يوجد اتصال)",
        statusStoppedNotActive = "توقف التتبع: الحساب غير نشط.",
        profilePrivacyLine = "تتم مشاركة موقعك فقط أثناء اتصالك بالإنترنت.",
        batteryTipTitle = "الحفاظ على دقة GPS",
        batteryTipMessage = "إذا كان الهاتف يوقف تحديث الموقع في الخلفية، يمكنك مراجعة إعدادات تحسين البطارية.",
        batteryTipButton = "إعدادات البطارية"
    )
}
