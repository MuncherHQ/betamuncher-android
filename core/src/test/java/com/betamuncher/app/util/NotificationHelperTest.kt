package com.betamuncher.app.util

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationHelperTest {
    private lateinit var application: Application
    private lateinit var manager: NotificationManager
    private lateinit var helper: NotificationHelper
    private val beta = BetaStatusEntity("com.example.beta", "Example", "OPEN", checkedAt = 1)
    private val wishlist = WishlistEntity("com.example.wish", "Wish", addedAt = 1, currentStatus = "OPEN")

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        manager = application.getSystemService(NotificationManager::class.java)
        helper = NotificationHelper(application)
        shadowOf(application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        helper.createChannel()
    }

    @Test
    fun `denied runtime permission reports no post for every alert type`() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertFalse(helper.showNewBetasNotification(listOf(beta)))
        assertFalse(helper.showSlotOpenedNotification(listOf(beta)))
        assertFalse(helper.showWishlistOpenNotification(listOf(wishlist)))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun `disabled notification channel reports no post`() {
        manager.createNotificationChannel(NotificationChannel("beta_alerts", "Beta Alerts", NotificationManager.IMPORTANCE_NONE))

        assertFalse(helper.showNewBetasNotification(listOf(beta)))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun `app notifications disabled in Android settings report no post`() {
        shadowOf(manager).setNotificationsEnabled(false)

        assertFalse(helper.showNewBetasNotification(listOf(beta)))
        assertFalse(helper.showSlotOpenedNotification(listOf(beta)))
        assertFalse(helper.showWishlistOpenNotification(listOf(wishlist)))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun `allowed alerts are posted and reported as posted`() {
        assertTrue(helper.showNewBetasNotification(listOf(beta)))
        assertTrue(helper.showSlotOpenedNotification(listOf(beta)))
        assertTrue(helper.showWishlistOpenNotification(listOf(wishlist)))

        assertEquals(3, manager.activeNotifications.size)
    }

    @Test
    @Config(sdk = [32])
    fun `Android before runtime notification permission still posts alerts`() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertTrue(helper.showNewBetasNotification(listOf(beta)))
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test
    fun `empty alerts are not reported as posted`() {
        assertFalse(helper.showNewBetasNotification(emptyList()))
        assertFalse(helper.showSlotOpenedNotification(emptyList()))
        assertFalse(helper.showWishlistOpenNotification(emptyList()))
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
