package com.betamuncher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
                    val navController = rememberNavController()
                    BetaMuncherNavGraph(
                        navController = navController,
                        isLoggedIn = sessionRepository.isLoggedIn(),
                        analyticsManager = analyticsManager,
                        proFeaturesEnabled = premiumFeatures.isProBuild,
                    )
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
