package com.betamuncher.app.ui.screen.wishlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.data.remote.AuthenticationRequiredException
import com.betamuncher.app.data.remote.BetaCheckUnavailableException
import com.betamuncher.app.data.repository.BetaRepository
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class WishlistViewModel @Inject constructor(
    private val wishlistDao: WishlistDao,
    private val betaRepository: BetaRepository,
    private val syncScheduler: SyncScheduler,
    private val analyticsManager: AnalyticsManager,
) : ViewModel() {

    val wishlistItems: StateFlow<List<WishlistEntity>> = wishlistDao.getAllFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addToWishlist(packageName: String) {
        viewModelScope.launch {
            wishlistDao.upsert(
                WishlistEntity(
                    packageName = packageName,
                    addedAt = System.currentTimeMillis(),
                ),
            )
            // A newly added package has no status until something checks it, which would otherwise
            // be the next periodic sync (12h by default). runImmediateSync uses
            // ExistingWorkPolicy.KEEP, so adding several apps in a row coalesces into one run
            // rather than queueing a check per app.
            syncScheduler.runImmediateSync()
            // No package property: the analytics opt-in promises anonymous usage data.
            analyticsManager.capture("wishlist_added")
        }
    }

    /** Rechecks one app after the user comes back from its page on Play. */
    fun recheckApp(packageName: String) {
        viewModelScope.launch {
            try {
                betaRepository.recheck(packageName)
            } catch (_: BetaCheckUnavailableException) {
                // No answer: the status on screen stays, and the next sync checks again.
            } catch (_: AuthenticationRequiredException) {
                // Home owns the way back to sign-in and takes it on its next refresh.
            }
        }
    }

    fun removeFromWishlist(packageName: String) {
        viewModelScope.launch {
            wishlistDao.remove(packageName)
            analyticsManager.capture("wishlist_removed")
        }
    }
}
