package com.betamuncher.app.ui.navigation

sealed class Screen(val route: String) {
    data object Login : Screen("login")
    data object Home : Screen("home")
    data object Settings : Screen("settings")
    data object Wishlist : Screen("wishlist")
    data object HiddenApps : Screen("hidden_apps")
    data object EnrollmentHistory : Screen("enrollment_history")
    data object Changelog : Screen("changelog/{packageName}/{appName}") {
        fun createRoute(packageName: String, appName: String): String =
            "changelog/$packageName/${java.net.URLEncoder.encode(appName, "UTF-8")}"
    }
}
