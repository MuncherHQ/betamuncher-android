package com.betamuncher.app.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.betamuncher.app.data.remote.CookieStore
import com.betamuncher.app.ui.screen.changelog.ChangelogScreen
import com.betamuncher.app.ui.screen.home.HomeScreen
import com.betamuncher.app.ui.screen.login.LoginScreen
import com.betamuncher.app.ui.screen.settings.HiddenAppsScreen
import com.betamuncher.app.ui.screen.settings.SettingsScreen
import com.betamuncher.app.ui.screen.wishlist.WishlistScreen

@Composable
fun BetaMuncherNavGraph(
    navController: NavHostController,
    cookieStore: CookieStore,
) {
    val startDestination = if (cookieStore.hasCookies()) {
        Screen.Home.route
    } else {
        Screen.Login.route
    }

    NavHost(navController = navController, startDestination = startDestination) {
        composable(Screen.Login.route) {
            LoginScreen(
                onLoginSuccess = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                },
            )
        }
        composable(Screen.Home.route) {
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
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onLogout = {
                    cookieStore.clear()
                    navController.navigate(Screen.Login.route) {
                        popUpTo(0) { inclusive = true }
                    }
                },
                onNavigateToHiddenApps = {
                    navController.navigate(Screen.HiddenApps.route)
                },
            )
        }
        composable(Screen.Wishlist.route) {
            WishlistScreen(
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.HiddenApps.route) {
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
            ChangelogScreen(
                onBack = { navController.popBackStack() },
            )
        }
    }
}
