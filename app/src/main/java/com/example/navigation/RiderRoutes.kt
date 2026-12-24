package com.example.navigation

object RiderRoutes {
    const val WELCOME = "welcome"
    const val HOME = "home"
    const val DELIVERIES = "deliveries"
    const val EARNINGS = "earnings"
    const val PROFILE = "profile"
    const val DELIVERY_VERIFICATION = "delivery_verification"
    const val COD_DEPOSIT = "cod_deposit"
    const val COD_MY_DEPOSITS = "cod_my_deposits"

    val bottomBarRoutes = setOf(HOME, DELIVERIES, EARNINGS, PROFILE)
}
