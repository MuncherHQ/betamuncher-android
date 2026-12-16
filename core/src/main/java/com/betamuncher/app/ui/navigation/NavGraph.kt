package com.betamuncher.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.ui.screen.changelog.ChangelogScreen
import com.betamuncher.app.ui.screen.home.HomeScreen
import com.betamuncher.app.ui.screen.login.LoginScreen
import com.betamuncher.app.ui.screen.enrollmenthistory.EnrollmentHistoryScreen
import com.betamuncher.app.ui.screen.settings.HiddenAppsScreen
import com.betamuncher.app.ui.screen.settings.SettingsScreen
import com.betamuncher.app.ui.screen.wishlist.WishlistScreen

@Composable
fun BetaMuncherNavGraph(navController: NavHostController, isLoggedIn: Boolean, startSignIn: Boolean, analyticsManager: AnalyticsManager) {
    val startDestination = if (isLoggedIn) {
        Screen.Home.route
    } else {
        Screen.Login.route
    }

    // First run only: setup has just explained sign-in. Later visits to Login, after signing out or
    // losing the session, start on its own explanation.
    var skipLoginIntro by rememberSaveable { mutableStateOf(startSignIn) }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Screen.Login.route) {
            LaunchedEffect(Unit) { analyticsManager.screen("Login") }
            LoginScreen(
                skipIntro = skipLoginIntro,
                onLoginSuccess = {
                    skipLoginIntro = false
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
