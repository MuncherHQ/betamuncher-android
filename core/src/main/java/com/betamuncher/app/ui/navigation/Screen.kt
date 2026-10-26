package com.betamuncher.app.ui.navigation

import android.net.Uri

sealed class Screen(val route: String) {
    data object Login : Screen("login")
    data object Home : Screen("home")
    data object Settings : Screen("settings")
    data object Wishlist : Screen("wishlist")
    data object HiddenApps : Screen("hidden_apps")
    data object EnrollmentHistory : Screen("enrollment_history")
    data object Changelog : Screen("changelog/{packageName}/{appName}") {
        // Navigation decodes path arguments with Uri.decode, so the encoder must be its exact
        // inverse. java.net.URLEncoder is form encoding — it writes a space as '+', which
        // Uri.decode leaves alone, and the changelog title read "Google+Maps".
        fun createRoute(packageName: String, appName: String): String = "changelog/${Uri.encode(packageName)}/${Uri.encode(appName)}"
    }
}
