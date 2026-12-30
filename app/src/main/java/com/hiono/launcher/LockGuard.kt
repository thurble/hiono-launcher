package com.hiono.launcher

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView

/**
 * Menahan geser bilah status (notifikasi, Wi-Fi, data) selama layar kunci tampil.
 * Android tidak mengizinkan aplikasi biasa memblokirnya penuh, jadi ini dua lapis terbaik-usaha:
 * lapisan transparan di atas bilah status, dan menutup panel segera bila tetap terbuka.
 * Untuk blokir penuh, aktifkan juga "Kunci sistem (sematkan layar)".
 */
@Composable
fun LockGuard() {
    val ctx = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        var blocker: View? = null
        if (Settings.canDrawOverlays(ctx)) runCatching {
            val r = ctx.resources
            val id = r.getIdentifier("status_bar_height", "dimen", "android")
            val h = (if (id > 0) r.getDimensionPixelSize(id) else (28 * r.displayMetrics.density).toInt()) +
                (6 * r.displayMetrics.density).toInt()
            @Suppress("DEPRECATION")
            val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, h, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSPARENT,
            ).apply { gravity = Gravity.TOP }
            val v = View(ctx).apply { setOnTouchListener { _, _ -> true } }
            wm.addView(v, lp)
            blocker = v
        }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { has -> if (!has) collapsePanels(ctx) }
        view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        onDispose {
            runCatching { view.viewTreeObserver.removeOnWindowFocusChangeListener(focus) }
            blocker?.let { runCatching { wm.removeView(it) } }
        }
    }
}

private fun collapsePanels(ctx: Context) {
    runCatching {
        val sb = ctx.getSystemService("statusbar")
        Class.forName("android.app.StatusBarManager").getMethod("collapsePanels").invoke(sb)
    }
}

fun a11yOn(ctx: Context): Boolean = runCatching {
    (Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "").contains("${ctx.packageName}/")
}.getOrDefault(false)

/**
 * Saat layar kunci Hiono tampil dan jendela SystemUI muncul (bilah notifikasi ditarik), tutup bilah itu.
 * Tidak membaca isi layar (canRetrieveWindowContent = false).
 */
class LockA11yService : android.accessibilityservice.AccessibilityService() {
    private var last = 0L

    override fun onAccessibilityEvent(e: android.view.accessibility.AccessibilityEvent?) {
        if (e == null || !lockShown) return
        if (e.packageName?.toString()?.contains("systemui") != true) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - last < 150) return
        last = now
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else if (!bioBusy) performGlobalAction(GLOBAL_ACTION_BACK)
    }

    override fun onInterrupt() {}
}
