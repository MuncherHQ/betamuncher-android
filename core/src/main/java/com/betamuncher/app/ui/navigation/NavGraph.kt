package com.betamuncher.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import android.webkit.CookieManager
import com.betamuncher.app.data.remote.CookieStore
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.ui.screen.changelog.ChangelogScreen
import com.betamuncher.app.ui.screen.home.HomeScreen
import com.betamuncher.app.ui.screen.login.LoginScreen
import com.betamuncher.app.ui.screen.enrollmenthistory.EnrollmentHistoryScreen
import com.betamuncher.app.ui.screen.settings.HiddenAppsScreen
import com.betamuncher.app.ui.screen.settings.SettingsScreen
import com.betamuncher.app.ui.screen.wishlist.WishlistScreen

@Composable
fun BetaMuncherNavGraph(
    navController: NavHostController,
    cookieStore: CookieStore,
    analyticsManager: AnalyticsManager,
    proFeaturesEnabled: Boolean,
) {
    val startDestination = if (cookieStore.hasCookies()) {
        Screen.Home.route
    } else {
        Screen.Login.route
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Screen.Login.route) {
            LaunchedEffect(Unit) { analyticsManager.screen("Login") }
            LoginScreen(
                onLoginSuccess = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                },
            )
        }
        composable(Screen.Home.route) {
            LaunchedEffect(Unit) { analyticsManager.screen("Home") }
            HomeScreen(
                onNavigateToSettings = {
                    navController.navigate(Screen.Settings.route)
                },
                onNavigateToWishlist = {
                    navController.navigate(Screen.Wishlist.route)
                },
                onNavigateToChangelog = { packageName, appName ->
                    navController.navigate(Screen.Changelog.createRoute(packageName, appName))
                },
                onNeedReauth = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(Screen.Home.route) { inclusive = true }
                    }
                },
            )
        }
        composable(Screen.Settings.route) {
            LaunchedEffect(Unit) { analyticsManager.screen("Settings") }
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onLogout = {
                    cookieStore.clear()
                    CookieManager.getInstance().removeAllCookies(null)
                    navController.navigate(Screen.Login.route) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onNavigateToHiddenApps = {
                    navController.navigate(Screen.HiddenApps.route)
                },
                onNavigateToEnrollmentHistory = {
                    navController.navigate(Screen.EnrollmentHistory.route)
                },
            )
        }
        if (proFeaturesEnabled) {
            composable(Screen.EnrollmentHistory.route) {
                LaunchedEffect(Unit) { analyticsManager.screen("EnrollmentHistory") }
                EnrollmentHistoryScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Screen.Wishlist.route) {
                LaunchedEffect(Unit) { analyticsManager.screen("Wishlist") }
                WishlistScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
        composable(Screen.HiddenApps.route) {
            LaunchedEffect(Unit) { analyticsManager.screen("HiddenApps") }
            HiddenAppsScreen(
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            route = Screen.Changelog.route,
            arguments = listOf(
                navArgument("packageName") { type = NavType.StringType },
                navArgument("appName") { type = NavType.StringType },
            ),
        ) {
            LaunchedEffect(Unit) { analyticsManager.screen("Changelog") }
            ChangelogScreen(
                onBack = { navController.popBackStack() },
            )
        }
    }
}
