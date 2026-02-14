package com.betamuncher.app.ui.screen.wishlist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.app.premium.PremiumFeatures
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class WishlistViewModel @Inject constructor(
    private val wishlistDao: WishlistDao,
    private val premiumFeatures: PremiumFeatures,
) : ViewModel() {

    val isPremium: StateFlow<Boolean> = premiumFeatures.isPremium
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val wishlistItems: StateFlow<List<WishlistEntity>> = wishlistDao.getAllFlow()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addToWishlist(packageName: String) {
        viewModelScope.launch {
            premiumFeatures.addToWishlist(packageName)
            wishlistDao.upsert(
                WishlistEntity(
                    packageName = packageName,
                    addedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun removeFromWishlist(packageName: String) {
        viewModelScope.launch {
            premiumFeatures.removeFromWishlist(packageName)
            wishlistDao.remove(packageName)
        }
    }
}
