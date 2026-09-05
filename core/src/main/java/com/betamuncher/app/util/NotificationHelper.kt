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
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class NotificationHelper @Inject constructor(@ApplicationContext private val context: Context) {

    fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Beta Alerts",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifications when new beta programs become available"
        }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    fun showNewBetasNotification(betas: List<BetaStatusEntity>): Boolean {
        if (betas.isEmpty()) return false

        val title = if (betas.size == 1) {
            "${betas[0].appName} has an open beta!"
        } else {
            "${betas.size} new open betas found"
        }

        val body = betas.joinToString(", ") { it.appName }
        return showNotification(NOTIFICATION_ID_NEW_BETAS, title, body)
    }

    fun showSlotOpenedNotification(betas: List<BetaStatusEntity>): Boolean {
        if (betas.isEmpty()) return false

        val title = if (betas.size == 1) {
            "Beta slot opened: ${betas[0].appName}"
        } else {
            "${betas.size} beta slots opened!"
        }

        val body = if (betas.size == 1) {
            "${betas[0].appName} now has available beta slots. Enroll now!"
        } else {
            betas.joinToString(", ") { it.appName }
        }

        return showNotification(NOTIFICATION_ID_SLOT_OPENED, title, body, highPriority = true)
    }

    fun showWishlistOpenNotification(items: List<WishlistEntity>): Boolean {
        if (items.isEmpty()) return false

        val title = if (items.size == 1) {
            "Wishlist beta available: ${items[0].appName ?: items[0].packageName}"
        } else {
            "${items.size} wishlist betas now open!"
        }

        val body = items.joinToString(", ") { it.appName ?: it.packageName }
        return showNotification(NOTIFICATION_ID_WISHLIST, title, body, highPriority = true)
    }

    // The notify() call below is guarded by an explicit POST_NOTIFICATIONS runtime check,
    // but lint's data-flow analysis doesn't credit the guard on pre-API-33 paths (where the
    // permission is implicitly granted), so it is suppressed here.
    @SuppressLint("MissingPermission")
    private fun showNotification(id: Int, title: String, body: String, highPriority: Boolean = false): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ActivityCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE
        ) {
            return false
        }

        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        } ?: Intent()

        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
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
        private const val CHANNEL_ID = "beta_alerts"
        private const val NOTIFICATION_ID_NEW_BETAS = 1001
        private const val NOTIFICATION_ID_SLOT_OPENED = 1002
        private const val NOTIFICATION_ID_WISHLIST = 1003
    }
}
