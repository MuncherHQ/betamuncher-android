package com.betamuncher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.rememberNavController
import com.betamuncher.app.data.repository.SessionRepository
import com.betamuncher.app.premium.PremiumFeatures
import com.betamuncher.app.ui.navigation.BetaMuncherNavGraph
import com.betamuncher.app.ui.component.PrivacyConsentGate
import com.betamuncher.app.ui.theme.BetaMuncherTheme
import com.betamuncher.app.util.AnalyticsManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var sessionRepository: SessionRepository

    @Inject
    lateinit var analyticsManager: AnalyticsManager

    @Inject
    lateinit var premiumFeatures: PremiumFeatures

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            BetaMuncherTheme {
                PrivacyConsentGate(
                    context = this,
                    analyticsManager = analyticsManager,
                ) {
                    // The session check decrypts from disk; resolve it off the main thread and
                    // hold a neutral background until it lands, so the nav graph is created once
                    // with the correct start destination (no login/home flash).
                    val isLoggedIn by produceState<Boolean?>(initialValue = null, sessionRepository) {
                        value = sessionRepository.checkLoggedIn()
                    }

                    when (val loggedIn = isLoggedIn) {
                        null -> SessionLoadingPlaceholder()
                        else -> {
                            val navController = rememberNavController()
                            BetaMuncherNavGraph(
                                navController = navController,
                                isLoggedIn = loggedIn,
                                analyticsManager = analyticsManager,
                                proFeaturesEnabled = premiumFeatures.isProBuild,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            premiumFeatures.restorePurchases(notifyUser = false)
        }
    }
}

/**
 * Neutral hold shown for the frame(s) it takes the session check to resolve. Deliberately draws
 * nothing over the window background so neither Login nor Home can flash before the start
 * destination is known.
 */
@Composable
private fun SessionLoadingPlaceholder() {
    Box(modifier = Modifier.fillMaxSize())
}
