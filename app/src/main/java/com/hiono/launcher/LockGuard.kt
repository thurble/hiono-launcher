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
    companion object { @Volatile var instance: LockA11yService? = null }

    private var last = 0L
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var topGuard: android.view.View? = null
    private var bottomGuard: android.view.View? = null
    private val homePkgs: Set<String> by lazy {
        runCatching {
            packageManager.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME),
                android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
            ).map { it.activityInfo.packageName }.toSet() - packageName
        }.getOrDefault(emptySet())
    }

    override fun onServiceConnected() { instance = this; if (lockShown) guard(true) }

    override fun onUnbind(intent: android.content.Intent?): Boolean { guard(false); instance = null; return super.onUnbind(intent) }

    /**
     * Lapisan sentuh tak terlihat (TYPE_ACCESSIBILITY_OVERLAY, di atas bilah status) yang menelan geseran ke bawah
     * dari tepi atas, dan menutup tombol navigasi 3 tombol (Recent Apps/Back/Home) bila ada.
     */
    fun guard(on: Boolean) {
        handler.post {
            val wm = getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
            if (!on) {
                lastRecentDismiss = 0L
                topGuard?.let { runCatching { wm.removeView(it) } }
                bottomGuard?.let { runCatching { wm.removeView(it) } }
                topGuard = null; bottomGuard = null
                return@post
            }
            if (topGuard != null) return@post
            runCatching {
                val r = resources
                val dp = r.displayMetrics.density
                fun dim(n: String) = r.getIdentifier(n, "dimen", "android").let { if (it > 0) r.getDimensionPixelSize(it) else 0 }
                fun lp(h: Int, g: Int) = android.view.WindowManager.LayoutParams(
                    android.view.WindowManager.LayoutParams.MATCH_PARENT, h,
                    android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT,
                ).apply { gravity = g }
                val top = (dim("status_bar_height").takeIf { it > 0 } ?: (28 * dp).toInt()) + (10 * dp).toInt()
                val v = android.view.View(this).apply { setOnTouchListener { _, _ -> true } }
                wm.addView(v, lp(top, android.view.Gravity.TOP))
                topGuard = v
                val nav = dim("navigation_bar_height")
                // navigasi 3 tombol: tutup bilah tombol. Navigasi gestur: tutup strip tipis di tepi bawah tempat gestur
                // Recent Apps dimulai (berguna di HP yang mengurus gestur lewat jendela sendiri, misalnya Xiaomi)
                // Cegah tombol Recent Apps dan sapuan overview dari area navigasi bawah.
                // Area gestur dibuat lebih tinggi agar sapuan awal tidak lolos ke SystemUI (Android 9+).
                val h = maxOf(nav, (if (threeButtonNav(this)) 48f else 64f).times(dp).toInt())
                if (h > 0) {
                    val b = android.view.View(this).apply { setOnTouchListener { _, _ -> true } }
                    wm.addView(b, lp(h, android.view.Gravity.BOTTOM))
                    bottomGuard = b
                }
            }
        }
    }

    private var lastHome = 0L
    private var lastShade = 0L
    private var lastRecentDismiss = 0L

    /**
     * Recent Apps ditutup dengan BACK, bukan HOME. HOME memindahkan task ke launcher,
     * lalu event perubahan jendela memicu HOME lagi sehingga tampak berkedip/loop.
     * Debounce menahan event SystemUI beruntun selama transisi overview.
     */
    private fun dismissRecent() {
        val now = android.os.SystemClock.uptimeMillis()
        if (!lockShown || lockAllowOther || bioBusy || now - lastRecentDismiss < 1200L) return
        lastRecentDismiss = now
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun home() {
        val n = android.os.SystemClock.uptimeMillis()
        if (bioBusy || n - lastHome < 1000L) return
        lastHome = n
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun closeShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else if (!bioBusy) performGlobalAction(GLOBAL_ACTION_BACK)
    }

    /** Bila jendela aplikasi aktif bukan Hiono (misalnya Recent Apps milik launcher bawaan), kembali ke Hiono. */
    private fun checkWindows() {
        if (lockAllowOther || bioBusy) return
        val act = runCatching { windows.firstOrNull { it.isActive && it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION } }.getOrNull() ?: return
        val root = act.root ?: return
        val pkg = root.packageName?.toString()
        @Suppress("DEPRECATION")
        runCatching { root.recycle() }
        if (pkg == null || pkg == packageName || pkg.contains("systemui")) return
        if (pkg in homePkgs) dismissRecent() else home()
    }

    override fun onAccessibilityEvent(e: android.view.accessibility.AccessibilityEvent?) {
        if (e == null || !lockShown) return
        if (e.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOWS_CHANGED) { checkWindows(); return }
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return
        val cls = e.className?.toString()?.lowercase().orEmpty()
        if (pkg.contains("systemui")) {
            // Recent Apps yang dihosting SystemUI: kembali ke Hiono
            if (cls.contains("recents") || cls.contains("overview")) { dismissRecent(); return }
            // Panel notifikasi / kontrol cepat: tutup, lalu ulangi karena animasi membuka butuh waktu
            val n = android.os.SystemClock.uptimeMillis()
            if (n - lastShade < 120) return
            lastShade = n
            closeShade()
            handler.postDelayed({ if (lockShown) closeShade() }, 150)
            handler.postDelayed({ if (lockShown) closeShade() }, 400)
            return
        }
        // Recent Apps yang dihosting launcher bawaan HP, atau app lain yang naik ke depan
        if (!lockAllowOther && (pkg in homePkgs || cls.contains("recents") || cls.contains("overview"))) dismissRecent()
        else checkWindows()
    }

    override fun onInterrupt() {}
}

/**
 * true hanya bila HP memang memakai navigasi 3 tombol. Xiaomi/HyperOS punya pengaturan gestur sendiri
 * (force_fsg_nav_bar) yang tidak tercermin di pengaturan Android, jadi dicek lebih dulu.
 * Bila tidak bisa dipastikan, dianggap gestur supaya tombol di layar kunci tidak terdorong naik.
 */
fun threeButtonNav(ctx: Context): Boolean = runCatching {
    val cr = ctx.contentResolver
    if (Settings.Global.getInt(cr, "force_fsg_nav_bar", 0) == 1) return@runCatching false
    val mode = Settings.Secure.getInt(cr, "navigation_mode", -1) // 0 = 3 tombol, 1 = 2 tombol, 2 = gestur
    if (mode >= 0) return@runCatching mode == 0
    val id = ctx.resources.getIdentifier("config_navBarInteractionMode", "integer", "android")
    id > 0 && ctx.resources.getInteger(id) == 0
}.getOrDefault(false)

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
