package com.hiono.launcher

import android.app.Notification
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class LockNotif(
    val key: String, val app: String, val title: String, val text: String, val time: Long,
    val image: android.graphics.Bitmap? = null,
    val icon: android.graphics.Bitmap? = null,
)

/** Layanan yang sedang tersambung, dipakai untuk menghapus notifikasi asli saat digeser di layar kunci. */
var notifService: NotifService? = null

/** Notifikasi aktif yang akan ditampilkan di layar kunci Hiono. */
var lockNotifs by mutableStateOf(listOf<LockNotif>())

fun notifAccessOn(ctx: Context): Boolean =
    Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")?.contains(ctx.packageName) == true

class NotifService : NotificationListenerService() {
    override fun onListenerConnected() { notifService = this; refresh() }
    override fun onListenerDisconnected() { if (notifService === this) notifService = null }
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
                val pic = pictureOf(e)
                if (title.isBlank() && text.isBlank() && pic == null) return@mapNotNull null
                val app = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(n.packageName, 0)).toString() }
                    .getOrDefault(n.packageName)
                LockNotif(n.key, app, title, text, n.postTime, pic, iconOf(n.packageName))
            }
            .take(6)
    }

    private val iconCache = HashMap<String, android.graphics.Bitmap?>()

    /** Ikon aplikasi pengirim notifikasi (kecil, disimpan per paket). */
    private fun iconOf(pkg: String): android.graphics.Bitmap? = iconCache.getOrPut(pkg) {
        runCatching {
            val d = packageManager.getApplicationIcon(pkg)
            val s = 96
            val b = android.graphics.Bitmap.createBitmap(s, s, android.graphics.Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, s, s)
            d.draw(android.graphics.Canvas(b))
            b
        }.getOrNull()
    }

    /** Gambar besar dari notifikasi (BigPictureStyle: foto kiriman WhatsApp dan sejenisnya), diperkecil agar hemat memori. */
    @Suppress("DEPRECATION")
    private fun pictureOf(e: android.os.Bundle): android.graphics.Bitmap? = runCatching {
        var bmp = e.getParcelable<android.graphics.Bitmap>(Notification.EXTRA_PICTURE)
        if (bmp == null && android.os.Build.VERSION.SDK_INT >= 31) {
            val d = e.getParcelable<android.graphics.drawable.Icon>("android.pictureIcon")?.loadDrawable(this)
            if (d != null) {
                val w = d.intrinsicWidth.coerceIn(1, 640)
                val h = d.intrinsicHeight.coerceIn(1, 640)
                bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, w, h)
                d.draw(android.graphics.Canvas(bmp))
            }
        }
        bmp?.let {
            if (it.width <= 640) it
            else android.graphics.Bitmap.createScaledBitmap(it, 640, (it.height * 640f / it.width).toInt().coerceAtLeast(1), true)
        }
    }.getOrNull()
}
