package com.betamuncher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.navigation.compose.rememberNavController
import com.betamuncher.app.data.remote.CookieStore
import com.betamuncher.app.ui.navigation.BetaMuncherNavGraph
import com.betamuncher.app.ui.theme.BetaMuncherTheme
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.util.NotificationHelper
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var cookieStore: CookieStore

    @Inject
    lateinit var notificationHelper: NotificationHelper

    @Inject
    lateinit var analyticsManager: AnalyticsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        notificationHelper.createChannel()

        setContent {
            BetaMuncherTheme {
                val navController = rememberNavController()
                BetaMuncherNavGraph(
                    navController = navController,
                    cookieStore = cookieStore,
                    analyticsManager = analyticsManager,
                )
            }
        }
    }
}
