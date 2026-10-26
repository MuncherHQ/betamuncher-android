package com.betamuncher.app.ui.navigation

import android.content.Context
import android.net.Uri
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.navigation.navArgument
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The changelog route carries the app name as a path segment, so it has to survive Navigation's
 * decoding untouched — every character a real app name can contain, not only the space that
 * turned "Google Maps" into "Google+Maps".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenTest {

    private val appNames = listOf(
        "Google Maps",
        "C++ Builder",
        "AC/DC Live",
        "100% Organic",
        "Tom & Jerry",
        "What? #1",
        "Don't Starve (Pocket)!",
        "Pokémon GO",
        "微信",
        "Яндекс Карты",
    )

    @Test
    fun `changelog route percent-encodes a space instead of writing a plus`() {
        val route = Screen.Changelog.createRoute("com.google.android.apps.maps", "Google Maps")

        assertEquals("changelog/com.google.android.apps.maps/Google%20Maps", route)
    }

    @Test
    fun `encoded app name stays one path segment and decodes back to the original`() {
        appNames.forEach { appName ->
            val segments = Screen.Changelog.createRoute("com.example.app", appName).split('/')

            assertEquals("route for '$appName' must keep three segments", 3, segments.size)
            assertFalse("'$appName' must not be form-encoded", '+' in segments[2])
            assertEquals(appName, Uri.decode(segments[2]))
        }
    }

    @Test
    fun `navigation hands the changelog destination the original names`() {
        val navController = NavHostController(ApplicationProvider.getApplicationContext<Context>())
        navController.navigatorProvider.addNavigator(ComposeNavigator())
        // Mirrors the Changelog registration in NavGraph, so this exercises the same route
        // matching and argument decoding the real back stack entry goes through.
        navController.graph = navController.createGraph(startDestination = "start") {
            composable("start") {}
            composable(
                route = Screen.Changelog.route,
                arguments = listOf(
                    navArgument("packageName") { type = NavType.StringType },
                    navArgument("appName") { type = NavType.StringType },
                ),
            ) {}
        }

        appNames.forEach { appName ->
            navController.navigate(Screen.Changelog.createRoute("com.UCMobile.intl", appName))

            val arguments = navController.currentBackStackEntry?.arguments
            assertEquals("com.UCMobile.intl", arguments?.getString("packageName"))
            assertEquals(appName, arguments?.getString("appName"))
        }
    }
}
