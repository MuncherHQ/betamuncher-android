package com.betamuncher.app.util

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.test.core.app.ApplicationProvider
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.core.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertFalse(helper.showAutoEnrolledNotification(listOf("Example")))
        assertFalse(helper.showSignInReminder())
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
        assertFalse(helper.showAutoEnrolledNotification(listOf("Example")))
        assertFalse(helper.showSignInReminder())
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test
    fun `allowed alerts are posted and reported as posted`() {
        assertTrue(helper.showNewBetasNotification(listOf(beta)))
        assertTrue(helper.showSlotOpenedNotification(listOf(beta)))
        assertTrue(helper.showWishlistOpenNotification(listOf(wishlist)))
        assertTrue(helper.showAutoEnrolledNotification(listOf("Example")))

        assertEquals(4, manager.activeNotifications.size)
    }

    @Test
    @Config(sdk = [32])
    fun `Android before runtime notification permission still posts alerts`() {
        shadowOf(application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

        assertTrue(helper.showNewBetasNotification(listOf(beta)))
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test
    fun `the alert channel keeps its id and takes its label from resources`() {
        val channel = manager.getNotificationChannel("beta_alerts")

        assertEquals("Beta Alerts", channel.name.toString())
        assertEquals("Notifications when new beta programs become available", channel.description)
    }

    @Test
    fun `alert text names a single app and counts several`() {
        val other = beta.copy(packageName = "com.example.other", appName = "Other")

        helper.showNewBetasNotification(listOf(beta))
        assertPosted("Example has an open beta!", "Example")
        helper.showNewBetasNotification(listOf(beta, other))
        assertPosted("2 new open betas found", "Example, Other")

        helper.showSlotOpenedNotification(listOf(beta))
        assertPosted("Beta slot opened: Example", "Example now has available beta slots. Enroll now!")
        helper.showSlotOpenedNotification(listOf(beta, other))
        assertPosted("2 beta slots opened!", "Example, Other")

        // A wishlist entry may not have a label yet; the package name stands in for it.
        helper.showWishlistOpenNotification(listOf(wishlist.copy(appName = null)))
        assertPosted("Watchlist beta available: com.example.wish", "com.example.wish")
        helper.showWishlistOpenNotification(listOf(wishlist, wishlist.copy(packageName = "com.example.other", appName = "Other")))
        assertPosted("2 Watchlist betas now open!", "Wish, Other")

        helper.showAutoEnrolledNotification(listOf("Example"))
        assertPosted("Joined the Example beta automatically", "You\u2019re now a tester. The beta version arrives through Google Play.")
        helper.showAutoEnrolledNotification(listOf("Example", "Other"))
        assertPosted("Joined 2 betas automatically", "Example, Other")
    }

    @Test
    fun `the sign-in reminder posts on its own channel`() {
        val channel = manager.getNotificationChannel("sign_in_reminders")
        assertEquals("Sign-in reminders", channel.name.toString())

        assertTrue(helper.showSignInReminder())

        assertEquals("sign_in_reminders", manager.activeNotifications.single().notification.channelId)
        assertPosted("Sign in to keep checking for betas", "Your Google Play session ended. Tap to sign in again.")
    }

    @Test
    fun `muting beta alerts does not silence the sign-in reminder`() {
        // The reminder is the only sign that background checking stopped altogether.
        manager.createNotificationChannel(NotificationChannel("beta_alerts", "Beta Alerts", NotificationManager.IMPORTANCE_NONE))

        assertFalse(helper.showNewBetasNotification(listOf(beta)))
        assertTrue(helper.showSignInReminder())
    }

    @Test
    fun `muting sign-in reminders leaves beta alerts posting`() {
        manager.createNotificationChannel(
            NotificationChannel("sign_in_reminders", "Sign-in reminders", NotificationManager.IMPORTANCE_NONE),
        )

        assertFalse(helper.showSignInReminder())
        assertTrue(helper.showNewBetasNotification(listOf(beta)))
    }

    @Test
    fun `cancelling the sign-in reminder withdraws only that notification`() {
        helper.showNewBetasNotification(listOf(beta))
        helper.showSignInReminder()

        helper.cancelSignInReminder()

        assertEquals("beta_alerts", manager.activeNotifications.single().notification.channelId)
    }

    @Test
    fun `alerts use the app's monochrome status bar icon`() {
        // The framework's ic_dialog_info "i" said nothing about which app was speaking.
        helper.showNewBetasNotification(listOf(beta))

        assertEquals(R.drawable.ic_notification, manager.activeNotifications.single().notification.smallIcon.resId)
    }

    @Test
    fun `tapping an alert opens this app's launcher activity by name`() {
        val launcher = ComponentName(application.packageName, "com.example.Launcher")
        shadowOf(application.packageManager).apply {
            addActivityIfNotPresent(launcher)
            addIntentFilterForActivity(
                launcher,
                IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) },
            )
        }

        helper.showNewBetasNotification(listOf(beta))

        val contentIntent = manager.activeNotifications.single().notification.contentIntent
        assertEquals(launcher, shadowOf(contentIntent).savedIntent.component)
    }

    @Test
    fun `without a launcher activity an alert opens nothing rather than an implicit intent`() {
        // An empty Intent in a PendingIntent could be claimed by any app on the device.
        assertTrue(helper.showNewBetasNotification(listOf(beta)))

        assertNull(manager.activeNotifications.single().notification.contentIntent)
    }

    @Test
    fun `empty alerts are not reported as posted`() {
        assertFalse(helper.showNewBetasNotification(emptyList()))
        assertFalse(helper.showSlotOpenedNotification(emptyList()))
        assertFalse(helper.showWishlistOpenNotification(emptyList()))
        assertFalse(helper.showAutoEnrolledNotification(emptyList()))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    /** Asserts the single active notification's text, then clears it for the next assertion. */
    private fun assertPosted(title: String, text: String) {
        val notification = manager.activeNotifications.single().notification
        assertEquals(title, notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertEquals(text, notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        manager.cancelAll()
    }
}
