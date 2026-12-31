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
        val blockers = mutableListOf<View>()
        if (Settings.canDrawOverlays(ctx)) runCatching {
            val r = ctx.resources
            @Suppress("DEPRECATION")
            val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

            fun addTouchBlocker(height: Int, gravity: Int) {
                if (height <= 0) return
                val v = View(ctx).apply { setOnTouchListener { _, _ -> true } }
                val lp = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, height, type, flags, PixelFormat.TRANSPARENT,
                ).apply { this.gravity = gravity }
                wm.addView(v, lp)
                blockers.add(v)
            }

            val statusId = r.getIdentifier("status_bar_height", "dimen", "android")
            val statusHeight = (if (statusId > 0) r.getDimensionPixelSize(statusId) else (28 * r.displayMetrics.density).toInt()) +
                (6 * r.displayMetrics.density).toInt()
            val navId = r.getIdentifier("navigation_bar_height", "dimen", "android")
            // Tangkap tombol Recent Apps maupun area gestur bawah sebelum SystemUI memulai animasinya.
            val navHeight = maxOf(
                if (navId > 0) r.getDimensionPixelSize(navId) else 0,
                (32 * r.displayMetrics.density).toInt(),
            ) + (8 * r.displayMetrics.density).toInt()
            addTouchBlocker(statusHeight, Gravity.TOP)
            addTouchBlocker(navHeight, Gravity.BOTTOM)
        }
        val focus = ViewTreeObserver.OnWindowFocusChangeListener { has -> if (!has) collapsePanels(ctx) }
        view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        onDispose {
            runCatching { view.viewTreeObserver.removeOnWindowFocusChangeListener(focus) }
            blockers.forEach { v -> runCatching { wm.removeView(v) } }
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
    companion object { @Volatile var instance: LockA11yService? = null }

    private var last = 0L
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val homePkgs: Set<String> by lazy {
        runCatching {
            packageManager.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
            ).map { it.activityInfo.packageName }.toSet() - packageName
        }.getOrDefault(emptySet())
    }

    override fun onServiceConnected() { instance = this }

    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    private fun home() { if (!bioBusy) performGlobalAction(GLOBAL_ACTION_HOME) }

    private fun closeShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else if (!bioBusy) performGlobalAction(GLOBAL_ACTION_BACK)
    }

    override fun onAccessibilityEvent(e: android.view.accessibility.AccessibilityEvent?) {
        if (e == null || !lockShown) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return
        val cls = e.className?.toString()?.lowercase().orEmpty()
        val isRecentUi = cls.contains("recents") || cls.contains("overview") || cls.contains("recentapps")
        // Jangan ikut debounce event Recent Apps: respons pertama harus langsung dikirim.
        if (isRecentUi) {
            home()
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (now - last < 180) return
        last = now
        if (pkg.contains("systemui")) {
            // Hanya tutup jendela panel yang benar-benar terkait shade/Quick Settings.
            // Event SystemUI lain (mis. animasi navigasi) jangan ditanggapi agar tidak berkedip.
            val isShade = cls.contains("notificationpanel") || cls.contains("notificationshade") ||
                cls.contains("quicksettings") || cls.contains("qspanel") || cls.contains("qscontainer") ||
                cls.contains("shade")
            if (isShade) {
                closeShade()
                handler.postDelayed({ if (lockShown) closeShade() }, 220)
                return
            }
            return
        }
        // Recent Apps yang dihosting launcher bawaan HP
        if (!lockAllowOther && (pkg in homePkgs || cls.contains("recents"))) home()
    }

    override fun onInterrupt() {}
}

/**
 * Layanan latar (dengan notifikasi kecil) yang menjaga proses Hiono tetap hidup walau recents dibersihkan,
 * sehingga pemantau layar mati tetap bisa mengunci dan menahan bilah notifikasi.
 */
class LockKeepService : android.app.Service() {
    override fun onBind(i: android.content.Intent?): android.os.IBinder? = null

    override fun onStartCommand(i: android.content.Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val b = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                android.app.NotificationChannel("keep", "Layar kunci Hiono", android.app.NotificationManager.IMPORTANCE_MIN),
            )
            android.app.Notification.Builder(this, "keep")
        } else {
            @Suppress("DEPRECATION") android.app.Notification.Builder(this)
        }
        val n = b.setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Layar kunci Hiono aktif").setOngoing(true).build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 29) {
                val type = if (Build.VERSION.SDK_INT >= 34) android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                else android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
                startForeground(7, n, type)
            } else startForeground(7, n)
        }
        LockWatcher.start(application)
        return START_STICKY
    }
}

class HionoAdmin : android.app.admin.DeviceAdminReceiver()

/**
 * Blokir penuh bilah status (panel notifikasi/kontrol cepat) dan Recent Apps. Hanya mungkin bila Hiono dijadikan
 * pemilik perangkat lewat adb; selain itu semua fungsi di sini tidak berbuat apa-apa.
 */
@Suppress("DEPRECATION")
object OwnerLock {
    private fun dpm(c: Context) = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as android.app.admin.DevicePolicyManager
    private fun admin(c: Context) = android.content.ComponentName(c, HionoAdmin::class.java)

    fun isOwner(c: Context): Boolean = runCatching { dpm(c).isDeviceOwnerApp(c.packageName) }.getOrDefault(false)

    fun bar(c: Context, off: Boolean) {
        if (isOwner(c)) runCatching { dpm(c).setStatusBarDisabled(admin(c), off) }
    }

    fun enter(a: android.app.Activity) {
        if (!isOwner(a)) return
        runCatching {
            val d = dpm(a)
            val ad = admin(a)
            d.setLockTaskPackages(ad, arrayOf(a.packageName))
            if (Build.VERSION.SDK_INT >= 28) d.setLockTaskFeatures(ad, android.app.admin.DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
            d.setStatusBarDisabled(ad, true)
            a.startLockTask()
        }
    }

    fun leave(a: android.app.Activity) {
        if (!isOwner(a)) return
        runCatching { a.stopLockTask() }
        bar(a, false)
    }

    fun release(c: Context) {
        runCatching { bar(c, false); dpm(c).clearDeviceOwnerApp(c.packageName) }
    }
}

/** GIF bergerak sebagai latar penuh (Android 9 ke atas). */
@Composable
fun LockGif(file: java.io.File, modifier: androidx.compose.ui.Modifier) {
    if (Build.VERSION.SDK_INT < 28) return
    val d = androidx.compose.runtime.remember(file) {
        runCatching { android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(file)) }.getOrNull()
    } ?: return
    DisposableEffect(d) { onDispose { (d as? android.graphics.drawable.AnimatedImageDrawable)?.stop() } }
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { c -> android.widget.ImageView(c).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP } },
        modifier = modifier,
        update = {
            it.setImageDrawable(d)
            (d as? android.graphics.drawable.AnimatedImageDrawable)?.apply { repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE; start() }
        },
    )
}

/** Video diputar berulang, tanpa suara, memenuhi layar (potong tepi). Memakai TextureView agar ikut memudar bersama layar kunci. */
@Composable
fun LockVideo(file: java.io.File, modifier: androidx.compose.ui.Modifier) {
    androidx.compose.ui.viewinterop.AndroidView(
        modifier = modifier,
        factory = { c ->
            android.view.TextureView(c).apply {
                val tv = this
                var mp: android.media.MediaPlayer? = null
                var vw = 0
                var vh = 0
                fun fit() {
                    if (vw <= 0 || vh <= 0 || tv.width == 0 || tv.height == 0) return
                    val s = maxOf(tv.width.toFloat() / vw, tv.height.toFloat() / vh)
                    tv.setTransform(android.graphics.Matrix().apply { setScale(s * vw / tv.width, s * vh / tv.height, tv.width / 2f, tv.height / 2f) })
                }
                surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                        runCatching {
                            mp = android.media.MediaPlayer().apply {
                                setDataSource(file.path)
                                setSurface(android.view.Surface(st))
                                isLooping = true
                                setVolume(0f, 0f)
                                setOnVideoSizeChangedListener { _, a, b -> vw = a; vh = b; fit() }
                                setOnPreparedListener { it.start() }
                                prepareAsync()
                            }
                        }
                    }
                    override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) { fit() }
                    override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                        runCatching { mp?.release() }
                        mp = null
                        return true
                    }
                    override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) {}
                }
            }
        },
    )
}
