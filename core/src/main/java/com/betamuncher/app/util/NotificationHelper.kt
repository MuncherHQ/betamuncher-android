package com.betamuncher.app.util

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.betamuncher.app.data.local.entity.BetaStatusEntity
import com.betamuncher.app.data.local.entity.WishlistEntity
import com.betamuncher.core.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class NotificationHelper @Inject constructor(@ApplicationContext private val context: Context) {

    fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_beta_alerts_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.notification_channel_beta_alerts_description)
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
        // The reminder gets its own channel so it and the beta alerts can be silenced separately.
        // It is the only sign that background checking has stopped altogether, so muting a busy
        // beta-alert channel must not take it down too.
        manager.createNotificationChannel(
            NotificationChannel(
                SIGN_IN_CHANNEL_ID,
                context.getString(R.string.notification_channel_sign_in_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.notification_channel_sign_in_description)
            },
        )
    }

    fun showNewBetasNotification(betas: List<BetaStatusEntity>): Boolean {
        if (betas.isEmpty()) return false

        val title = if (betas.size == 1) {
            context.getString(R.string.notification_new_beta_title, betas[0].appName)
        } else {
            context.resources.getQuantityString(R.plurals.notification_new_beta_count_title, betas.size, betas.size)
        }

        val body = betas.joinToString(", ") { it.appName }
        return showNotification(NOTIFICATION_ID_NEW_BETAS, title, body)
    }

    fun showSlotOpenedNotification(betas: List<BetaStatusEntity>): Boolean {
        if (betas.isEmpty()) return false

        val title = if (betas.size == 1) {
            context.getString(R.string.notification_slot_opened_title, betas[0].appName)
        } else {
            context.resources.getQuantityString(R.plurals.notification_slot_opened_count_title, betas.size, betas.size)
        }

        val body = if (betas.size == 1) {
            context.getString(R.string.notification_slot_opened_body, betas[0].appName)
        } else {
            betas.joinToString(", ") { it.appName }
        }

        return showNotification(NOTIFICATION_ID_SLOT_OPENED, title, body, highPriority = true)
    }

    fun showWishlistOpenNotification(items: List<WishlistEntity>): Boolean {
        if (items.isEmpty()) return false

        val title = if (items.size == 1) {
            context.getString(R.string.notification_wishlist_open_title, items[0].appName ?: items[0].packageName)
        } else {
            context.resources.getQuantityString(R.plurals.notification_wishlist_open_count_title, items.size, items.size)
        }

        val body = items.joinToString(", ") { it.appName ?: it.packageName }
        return showNotification(NOTIFICATION_ID_WISHLIST, title, body, highPriority = true)
    }

    /** Betas the background worker joined on the user's behalf in one run, by display name. */
    fun showAutoEnrolledNotification(appNames: List<String>): Boolean {
        if (appNames.isEmpty()) return false

        val title = if (appNames.size == 1) {
            context.getString(R.string.notification_auto_enrolled_title, appNames[0])
        } else {
            context.resources.getQuantityString(R.plurals.notification_auto_enrolled_count_title, appNames.size, appNames.size)
        }

        val body = if (appNames.size == 1) {
            context.getString(R.string.notification_auto_enrolled_body)
        } else {
            appNames.joinToString(", ")
        }

        return showNotification(NOTIFICATION_ID_AUTO_ENROLLED, title, body)
    }

    /**
     * Google Play stopped accepting the stored session, so background checks and auto-enroll have
     * stopped. Tapping opens the app, which routes to Login whenever no session is stored.
     */
    fun showSignInReminder(): Boolean = showNotification(
        id = NOTIFICATION_ID_SIGN_IN,
        title = context.getString(R.string.notification_sign_in_title),
        body = context.getString(R.string.notification_sign_in_body),
        channelId = SIGN_IN_CHANNEL_ID,
    )

    /** Withdraws an unread reminder once a sync shows the user has signed in again. */
    fun cancelSignInReminder() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID_SIGN_IN)
    }

    fun canShowBetaAlerts(): Boolean = canShowNotification(CHANNEL_ID)

    private fun canShowNotification(channelId: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(channelId)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    // The notify() call below is guarded by an explicit POST_NOTIFICATIONS runtime check,
    // but lint's data-flow analysis doesn't credit the guard on pre-API-33 paths (where the
    // permission is implicitly granted), so it is suppressed here.
    @SuppressLint("MissingPermission")
    private fun showNotification(
        id: Int,
        title: String,
        body: String,
        highPriority: Boolean = false,
        channelId: String = CHANNEL_ID,
    ): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!canShowNotification(channelId)) return false

        // The launch intent names this app's own activity. Without one the alert opens nothing:
        // an empty Intent in a PendingIntent is implicit, and the system could hand it to any app
        // that claims it (CodeQL java/android/implicit-pendingintents).
        val pendingIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { intent ->
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(
                if (highPriority) {
                    NotificationCompat.PRIORITY_HIGH
                } else {
                    NotificationCompat.PRIORITY_DEFAULT
                },
            )
            .build()

        manager.notify(id, notification)
        return true
    }

    companion object {
        // Android stores the user's per-channel choices (muted, sound, importance) under these IDs,
        // so they stay fixed even though each channel's displayed name and description are resources.
        private const val CHANNEL_ID = "beta_alerts"
        private const val SIGN_IN_CHANNEL_ID = "sign_in_reminders"
        private const val NOTIFICATION_ID_NEW_BETAS = 1001
        private const val NOTIFICATION_ID_SLOT_OPENED = 1002
        private const val NOTIFICATION_ID_WISHLIST = 1003
        private const val NOTIFICATION_ID_SIGN_IN = 1004
        private const val NOTIFICATION_ID_AUTO_ENROLLED = 1005
    }
}
