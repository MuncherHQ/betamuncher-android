package com.betamuncher.app.ui.screen.wishlist

import com.betamuncher.app.data.local.dao.WishlistDao
import com.betamuncher.app.util.AnalyticsManager
import com.betamuncher.app.worker.SyncScheduler
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WishlistViewModelTest {
    private val wishlistDao = mockk<WishlistDao>(relaxed = true)
    private val scheduler = mockk<SyncScheduler>(relaxed = true)
    private val analytics = mockk<AnalyticsManager>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { wishlistDao.getAllFlow() } returns flowOf(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `wishlist analytics never name the app`() = runTest {
        val vm = WishlistViewModel(wishlistDao, scheduler, analytics)

        vm.addToWishlist("com.example.private")
        advanceUntilIdle()
        vm.removeFromWishlist("com.example.private")
        advanceUntilIdle()

        coVerify(exactly = 1) { wishlistDao.remove("com.example.private") }
        verify(exactly = 1) { analytics.capture("wishlist_added", null) }
        verify(exactly = 1) { analytics.capture("wishlist_removed", null) }
        verify(exactly = 0) { analytics.capture(any(), match<Map<String, Any>> { "package" in it }) }
    }
}
