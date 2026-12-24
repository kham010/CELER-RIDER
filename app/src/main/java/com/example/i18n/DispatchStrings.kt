package com.example.i18n

/**
 * Dedicated localized strings for real-time Supabase dispatch across EN, AR, and FR.
 *
 * Kept in its own file because [RiderStrings] is at the JVM 255-parameter constructor limit.
 */
data class DispatchStrings(
    val offerExpired: String,
    val offerNotPending: String,
    val orderUnavailable: String,
    val offerNotFound: String,
    val riderNotActive: String,
    val unauthenticated: String,
    val alreadyHasActiveDelivery: String,
    val deliveryNotFound: String,
    val invalidTransition: String,
    val stageUpdateRetry: String,
    val deliveryNoLongerActive: String,
    val networkError: String,
    val genericError: String
)

fun dispatchStringsFor(language: AppLanguage): DispatchStrings = when (language) {
    AppLanguage.EN -> DispatchStrings(
        offerExpired = "This offer has expired. Checking for new offers.",
        offerNotPending = "This offer is no longer available. Checking for new offers.",
        orderUnavailable = "This order is no longer available. Checking for new offers.",
        offerNotFound = "Offer not found. Refreshing available offers.",
        riderNotActive = "Your rider account is not active for dispatch.",
        unauthenticated = "Please sign in again to continue receiving deliveries.",
        alreadyHasActiveDelivery = "You already have an active delivery. Syncing it now.",
        deliveryNotFound = "Delivery could not be found on the server.",
        invalidTransition = "This delivery step cannot be completed right now.",
        stageUpdateRetry = "Could not update the delivery step. Check your connection and retry.",
        deliveryNoLongerActive = "This delivery is no longer active",
        networkError = "No connection. Please check your internet and try again.",
        genericError = "Could not sync dispatch. Please try again."
    )

    AppLanguage.FR -> DispatchStrings(
        offerExpired = "Cette offre a expiré. Recherche de nouvelles offres.",
        offerNotPending = "Cette offre n'est plus disponible. Recherche de nouvelles offres.",
        orderUnavailable = "Cette commande n'est plus disponible. Recherche de nouvelles offres.",
        offerNotFound = "Offre introuvable. Actualisation des offres.",
        riderNotActive = "Votre compte livreur n'est pas actif.",
        unauthenticated = "Veuillez vous reconnecter pour recevoir des livraisons.",
        alreadyHasActiveDelivery = "Vous avez déjà une livraison active. Synchronisation en cours.",
        deliveryNotFound = "Livraison introuvable sur le serveur.",
        invalidTransition = "Cette étape de livraison ne peut pas être effectuée maintenant.",
        stageUpdateRetry = "Impossible de mettre à jour l'étape. Vérifiez votre connexion et réessayez.",
        deliveryNoLongerActive = "Cette livraison n'est plus active",
        networkError = "Pas de connexion. Vérifiez votre réseau et réessayez.",
        genericError = "Impossible de synchroniser le dispatch. Veuillez réessayer."
    )

    AppLanguage.AR -> DispatchStrings(
        offerExpired = "انتهت صلاحية هذا العرض. جارٍ التحقق من عروض جديدة.",
        offerNotPending = "لم يعد هذا العرض متاحًا. جارٍ التحقق من عروض جديدة.",
        orderUnavailable = "لم يعد هذا الطلب متاحًا. جارٍ التحقق من عروض جديدة.",
        offerNotFound = "العرض غير موجود. جارٍ تحديث العروض المتاحة.",
        riderNotActive = "حساب السائق غير نشط حاليًا لاستقبال الطلبات.",
        unauthenticated = "يرجى تسجيل الدخول مجددًا لمواصلة استقبال التوصيلات.",
        alreadyHasActiveDelivery = "لديك توصيلة نشطة بالفعل. جارٍ مزامنتها الآن.",
        deliveryNotFound = "تعذّر العثور على التوصيلة على الخادم.",
        invalidTransition = "لا يمكن تنفيذ هذه الخطوة من التوصيلة الآن.",
        stageUpdateRetry = "تعذّر تحديث حالة التوصيلة. تحقّق من الاتصال وأعد المحاولة.",
        deliveryNoLongerActive = "هذه التوصيلة لم تعد نشطة",
        networkError = "لا يوجد اتصال. يرجى التحقق من الإنترنت والمحاولة مجددًا.",
        genericError = "تعذّرت مزامنة الإسناد. يرجى المحاولة مجددًا."
    )
}
