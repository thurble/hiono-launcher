package com.hiono.launcher

import android.app.Notification
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class LockNotif(val key: String, val app: String, val title: String, val text: String, val time: Long)

/** Notifikasi aktif yang akan ditampilkan di layar kunci Hiono. */
var lockNotifs by mutableStateOf(listOf<LockNotif>())

fun notifAccessOn(ctx: Context): Boolean =
    Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")?.contains(ctx.packageName) == true

class NotifService : NotificationListenerService() {
    override fun onListenerConnected() { refresh() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { refresh() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { refresh() }

    private fun refresh() {
        val pm = packageManager
        lockNotifs = runCatching { activeNotifications.toList() }.getOrDefault(emptyList())
            .filter {
                it.packageName != packageName && !it.isOngoing &&
                    (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
            }
            .sortedByDescending { it.postTime }
            .mapNotNull { n ->
                val e = n.notification.extras
                val title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
                if (title.isBlank() && text.isBlank()) return@mapNotNull null
                val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(n.packageName, 0)).toString() }
                    .getOrDefault(n.packageName)
                LockNotif(n.key, app, title, text, n.postTime)
            }
            .take(6)
    }
}
