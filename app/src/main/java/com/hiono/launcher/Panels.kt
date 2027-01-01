package com.hiono.launcher

import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clipToBounds
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import android.graphics.BitmapFactory
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import android.content.*
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.provider.Settings
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import androidx.compose.animation.core.FastOutSlowInEasing
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** true saat layar kunci Hiono sedang tampil. */
var lockShown by mutableStateOf(false)

/** Naik setiap layar mati; membuat layar kunci dimulai dari awal (tampilan jam, bukan kolom sandi yang tadi terbuka). */
var lockEpoch by mutableIntStateOf(0)

/** 0..1: seberapa terlihat beranda di balik layar kunci saat dibuka (supaya tidak ada kedip kosong). */
var lockReveal by mutableFloatStateOf(0f)

/** true saat prompt sidik jari sedang tampil, agar layanan aksesibilitas tidak membatalkannya. */
@Volatile var bioBusy = false

/** true bila MainActivity sedang di depan (resumed). */
@Volatile var hionoResumed = false

/** true setelah pintasan telepon/kamera dipakai: izinkan app lain tanpa ditendang kembali. Direset saat layar mati atau Hiono kembali. */
@Volatile var lockAllowOther = false

private val glass = Color.White.copy(.18f)

private fun prefsLock(c: Context) = c.getSharedPreferences("panels", Context.MODE_PRIVATE)
private fun hash(pin: String) = MessageDigest.getInstance("SHA-256")
    .digest("hiono:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

private fun Context.open(intent: Intent) {
    runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

fun clockGifFile(ctx: Context) = File(ctx.filesDir, "clock_bg.gif")

/** Banner GIF bergerak (Android 9 ke atas; di bawahnya tampil bingkai pertama). */
@Composable
fun GifBanner(key: Any, modifier: Modifier) {
    val ctx = LocalContext.current
    if (Build.VERSION.SDK_INT < 28 || !clockGifFile(ctx).exists()) return
    val drawable = remember(key) {
        runCatching {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(clockGifFile(ctx))) { d, info, _ ->
                if (info.size.width > 1200) d.setTargetSampleSize(2)
            }
        }.getOrNull()
    } ?: return
    AndroidView(
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
        update = { it.setImageDrawable(drawable); (drawable as? AnimatedImageDrawable)?.start() },
        modifier = modifier,
    )
}

@Composable
fun LockScreen() {
    if (lockShown) androidx.compose.runtime.key(lockEpoch) { LockCover() }
}

/**
 * Pemantau layar mati/nyala di tingkat proses (didaftarkan dari LauncherApplication), jadi tetap jalan
 * walau Hiono sedang di latar belakang atau activity-nya sudah ditutup sistem.
 */
object LockWatcher {
    private var started = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    fun start(app: android.app.Application) {
        if (started) return
        started = true
        val kg = app.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val sp = prefsLock(app)
                handler.removeCallbacksAndMessages(null)
                if (i?.action == Intent.ACTION_SCREEN_ON) {
                    if (kg.isKeyguardLocked) { lockShown = false; LockA11yService.instance?.guard(false); return }
                    // beri waktu activity naik sendiri; bila belum, paksa lewat beberapa jalur
                    if (lockShown) handler.postDelayed({ ensureFront(app, 1) }, 600)
                    return
                }
                lockEpoch++
                lockAllowOther = false
                lockShown = sp.getBoolean("lock", true)
                if (lockShown) LockA11yService.instance?.guard(true)
                if (lockShown) { launchFront(app); handler.postDelayed({ ensureFront(app, 1) }, 900) }
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            app, r,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) },
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** Dipanggil MainActivity saat tampil di depan: hentikan semua upaya paksa dan hapus notifikasi cadangan. */
    fun onFront(ctx: Context) {
        handler.removeCallbacksAndMessages(null)
        lockAllowOther = false
        runCatching { (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager).cancel(8) }
    }

    /** Ulangi sampai Hiono benar-benar di depan: buka activity, tekan HOME lewat aksesibilitas (tidak dibatasi Android), lalu notifikasi layar penuh. */
    private fun ensureFront(app: Context, attempt: Int) {
        if (!lockShown || hionoResumed) return
        if (attempt % 2 == 1) LockA11yService.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
        else launchFront(app)
        if (attempt == 4) postFullScreen(app)
        if (attempt < 8) handler.postDelayed({ ensureFront(app, attempt + 1) }, 500)
    }

    /** Android 10+ menahan activity dari latar belakang; jendela kecil tak terlihat ini membuatnya diizinkan, jadi diberi waktu tampil dulu. */
    private fun launchFront(app: Context) {
        if (!Settings.canDrawOverlays(app)) return
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager
        var v: android.view.View? = null
        runCatching {
            @Suppress("DEPRECATION")
            val type = if (Build.VERSION.SDK_INT >= 26) android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else android.view.WindowManager.LayoutParams.TYPE_PHONE
            val view = android.view.View(app)
            wm.addView(
                view,
                android.view.WindowManager.LayoutParams(
                    1, 1, type,
                    android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    android.graphics.PixelFormat.TRANSLUCENT,
                ),
            )
            v = view
        }
        handler.postDelayed({
            app.open(
                Intent(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }, 250)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ v?.let { runCatching { wm.removeView(it) } } }, 4000)
    }

    private fun postFullScreen(app: Context) {
        runCatching {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
                android.app.NotificationChannel("lockfs", "Buka layar kunci", android.app.NotificationManager.IMPORTANCE_HIGH),
            )
            val pi = android.app.PendingIntent.getActivity(
                app, 1,
                Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            )
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(app, "lockfs") else android.app.Notification.Builder(app)
            nm.notify(
                8,
                b.setSmallIcon(android.R.drawable.ic_lock_idle_lock).setContentTitle("Layar kunci Hiono")
                    .setContentText("Ketuk untuk membuka layar kunci").setFullScreenIntent(pi, true).setContentIntent(pi).setAutoCancel(true).build(),
            )
        }
    }
}

private fun mode(sp: SharedPreferences): String =
    sp.getString("mode", null) ?: if (sp.getString("pin", null) != null) "pin" else "none"

/** Lima salah berturut-turut: tunggu 30 detik, lalu dua kali lipat tiap salah, maksimal 15 menit. */
private fun lockoutMs(fails: Int): Long =
    if (fails < 5) 0L else minOf(30_000L shl (fails - 5).coerceAtMost(5), 900_000L)

fun lockBgFile(ctx: Context) = File(ctx.filesDir, "lock_bg.jpg")
fun lockBgGif(ctx: Context) = File(ctx.filesDir, "lock_bg.gif")
fun lockBgVideo(ctx: Context) = File(ctx.filesDir, "lock_bg.mp4")
fun lockFgFile(ctx: Context) = File(ctx.filesDir, "lock_fg.png")
/** Simpan latar pilihan: gambar (JPEG), GIF, atau video; file latar lama dihapus. */
fun saveLockBg(ctx: Context, uri: android.net.Uri) {
    val type = ctx.contentResolver.getType(uri).orEmpty()
    lockBgFile(ctx).delete(); lockBgGif(ctx).delete(); lockBgVideo(ctx).delete()
    when {
        type.startsWith("video/") -> copyUriTo(ctx, uri, lockBgVideo(ctx))
        type == "image/gif" -> copyUriTo(ctx, uri, lockBgGif(ctx))
        else -> savePhotoJpeg(ctx, uri, lockBgFile(ctx), 1600)
    }
}
private fun anyLockBg(ctx: Context) = lockBgFile(ctx).exists() || lockBgGif(ctx).exists() || lockBgVideo(ctx).exists()

@android.annotation.SuppressLint("NewApi")
private fun bioAvailable(ctx: Context): Boolean = runCatching {
    if (Build.VERSION.SDK_INT >= 29) {
        val m = ctx.getSystemService(android.hardware.biometrics.BiometricManager::class.java)
        m.canAuthenticate() == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
    } else Build.VERSION.SDK_INT >= 28
}.getOrDefault(false)

@android.annotation.SuppressLint("NewApi")
@Suppress("DEPRECATION")
private fun askFinger(ctx: Context, device: Boolean = false, onOk: () -> Unit) {
    if (Build.VERSION.SDK_INT < 28) return
    runCatching {
        val exec = ctx.mainExecutor
        val b = android.hardware.biometrics.BiometricPrompt.Builder(ctx).setTitle("Buka kunci Hiono")
        when {
            device && Build.VERSION.SDK_INT >= 30 -> {
                b.setSubtitle("Memakai kunci HP")
                b.setAllowedAuthenticators(
                    android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL,
                )
            }
            device && Build.VERSION.SDK_INT == 29 -> { b.setSubtitle("Memakai kunci HP"); b.setDeviceCredentialAllowed(true) }
            else -> b.setNegativeButton("Batal", exec) { _, _ -> }
        }
        bioBusy = true
        b.build().authenticate(
            android.os.CancellationSignal(), exec,
            object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { bioBusy = false; onOk() }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { bioBusy = false }
            },
        )
    }
}

private fun lockColor(name: String?): Color = Color(
    when (name) {
        "kuning" -> 0xFFFFE066
        "biru" -> 0xFF8FD3FF
        "pink" -> 0xFFFFB3D1
        "hijau" -> 0xFFB6F2C2
        else -> 0xFFFFFFFF
    },
)

fun lockFontFile(ctx: Context) = java.io.File(ctx.filesDir, "lock_clock_font")
var clockFontVer by mutableIntStateOf(0)

private fun clockTypeface(ctx: Context): android.graphics.Typeface? {
    val f = lockFontFile(ctx)
    return if (f.exists()) runCatching { android.graphics.Typeface.createFromFile(f) }.getOrNull() else null
}

/** Salin font pilihan pengguna. Hanya TTF/OTF/TTC yang diterima (diperiksa dari 4 byte awal). */
private fun saveClockFont(ctx: Context, uri: android.net.Uri): Boolean = runCatching {
    val tmp = java.io.File(ctx.filesDir, "lock_clock_font.tmp")
    ctx.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
    val h = ByteArray(4)
    tmp.inputStream().use { it.read(h) }
    val tag = String(h, Charsets.ISO_8859_1)
    val ok = tmp.length() in 1024L..(20L * 1024 * 1024) &&
        (tag == "OTTO" || tag == "true" || tag == "ttcf" || (h[0].toInt() == 0 && h[1].toInt() == 1 && h[2].toInt() == 0 && h[3].toInt() == 0))
    if (ok) { lockFontFile(ctx).delete(); tmp.renameTo(lockFontFile(ctx)) } else { tmp.delete(); false }
}.getOrDefault(false)

@Composable
private fun LockClock(now: Date, pattern: String, size: Int, style: String, color: Color, showDate: Boolean, custom: String = "", screenHdp: Float = 800f) {
    val id = Locale("id", "ID")
    val lctx = LocalContext.current
    val tf = remember(clockFontVer) { clockTypeface(lctx) }
    val ff = remember(tf) { tf?.let { androidx.compose.ui.text.font.FontFamily(it) } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (showDate) Text(
            SimpleDateFormat(if (style == "tinggi") "EEE d MMMM" else "EEEE, d MMMM", id).format(now), color = color.copy(alpha = .92f),
            fontSize = 19.sp, fontWeight = FontWeight.Medium,
        )
        if (style == "tinggi") {
            val h = minOf(size * 4f, screenHdp * .36f).dp
            TallDigits(SimpleDateFormat(pattern, id).format(now), color, h, tf)
            if (custom.isNotBlank()) Text(custom, color = color.copy(.9f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
            return@Column
        }
        val glassFill = if (style == "ios") Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(listOf(color.copy(alpha = .98f), color.copy(alpha = .42f))), blendMode = BlendMode.SrcIn)
            } else Modifier
        Text(
            SimpleDateFormat(pattern, id).format(now), color = color, fontSize = size.sp, fontFamily = ff,
            fontWeight = when (style) { "tipis" -> FontWeight.ExtraLight; "tebal" -> FontWeight.Black; else -> FontWeight.Bold },
            modifier = glassFill,
        )
    }
}

@Composable
private fun NotifCards(list: List<LockNotif>, showBody: Boolean, maxH: Dp) {
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    // tampilkan hanya kartu yang muat di ruang tersedia agar tidak menutupi tombol telepon dan kamera
    var used = 0f
    var count = 0
    for (n in list) {
        val h = 84f + (if (showBody && n.image != null) 178f else 0f) + 8f
        if (count > 0 && used + h > maxH.value - 26f) break
        used += h
        count++
    }
    Column(Modifier.fillMaxWidth().heightIn(max = maxH), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.take(count).forEach { n ->
            androidx.compose.runtime.key(n.key) {
                NotifCard(n, showBody, fmt) {
                    lockNotifs = lockNotifs.filter { it.key != n.key }
                    runCatching { notifService?.cancelNotification(n.key) }
                }
            }
        }
        if (list.size > count) Text("+${list.size - count} lainnya", color = Color.White.copy(.8f), fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

/** Digit tinggi-ramping bergaya kaca redup, direntangkan pas ke lebar layar. */
@Composable
private fun TallDigits(text: String, color: Color, height: Dp, tf: android.graphics.Typeface? = null) {
    val paint = remember(tf) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            typeface = tf ?: android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)
            textSize = 400f
            textScaleX = .7f
        }
    }
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(height).padding(top = 8.dp)) {
        val r = android.graphics.Rect()
        paint.getTextBounds(text, 0, text.length, r)
        val c = drawContext.canvas.nativeCanvas
        c.save()
        c.scale(size.width / r.width(), size.height / r.height())
        c.translate(-r.left.toFloat(), -r.top.toFloat())
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = color.copy(alpha = .30f).toArgb()
        c.drawText(text, 0f, 0f, paint)
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = color.copy(alpha = .55f).toArgb()
        c.drawText(text, 0f, 0f, paint)
        c.restore()
    }
}

/** Geser atas: bersih -> tumpuk -> daftar. Geser bawah: kebalikannya. */
@Composable
private fun NotifStack(list: List<LockNotif>, showBody: Boolean, maxH: Dp, mode: Int, onMode: (Int) -> Unit) {
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val current by rememberUpdatedState(mode)
    Box(
        Modifier.fillMaxWidth().pointerInput(Unit) {
            var dy = 0f
            detectVerticalDragGestures(
                onDragStart = { dy = 0f },
                onDragEnd = { if (dy < -40f) onMode((current + 1).coerceAtMost(2)) else if (dy > 40f) onMode((current - 1).coerceAtLeast(0)) },
            ) { c, d -> c.consume(); dy += d }
        },
        contentAlignment = Alignment.BottomCenter,
    ) {
        androidx.compose.animation.AnimatedContent(
            mode, contentAlignment = Alignment.BottomCenter, label = "notif",
            transitionSpec = {
                (androidx.compose.animation.fadeIn(tween(220)) + androidx.compose.animation.slideInVertically(tween(260)) { it / 5 })
                    .togetherWith(androidx.compose.animation.fadeOut(tween(140)))
                    .using(androidx.compose.animation.SizeTransform(clip = false))
            },
        ) { shown -> when (shown) {
            0 -> Text("${list.size} notifikasi - geser ke atas", color = Color.White.copy(.7f), fontSize = 13.sp, modifier = Modifier.padding(14.dp))
            1 -> Box(contentAlignment = Alignment.BottomCenter) {
                // lapisan di belakang kartu teratas
                for (i in minOf(list.size - 1, 2) downTo 1) Box(
                    Modifier.padding(horizontal = (14 * i).dp).fillMaxWidth().height(40.dp)
                        .clip(RoundedCornerShape(22.dp)).background(Color.White.copy(.16f / i)),
                )
                val n = list.first()
                Box(Modifier.padding(bottom = (8 * minOf(list.size - 1, 2)).dp)) {
                    // kartu di belakang naik ke depan dengan halus setelah kartu teratas dihapus
                    androidx.compose.animation.AnimatedContent(
                        n, contentKey = { it.key }, contentAlignment = Alignment.BottomCenter, label = "teratas",
                        transitionSpec = {
                            (androidx.compose.animation.fadeIn(tween(260)) +
                                androidx.compose.animation.scaleIn(tween(320, easing = FastOutSlowInEasing), initialScale = .9f) +
                                androidx.compose.animation.slideInVertically(tween(320, easing = FastOutSlowInEasing)) { it / 6 })
                                .togetherWith(androidx.compose.animation.fadeOut(tween(120)))
                                .using(androidx.compose.animation.SizeTransform(clip = false))
                        },
                    ) { top ->
                        NotifCard(top, showBody, fmt) {
                            lockNotifs = lockNotifs.filter { it.key != top.key }
                            runCatching { notifService?.cancelNotification(top.key) }
                        }
                    }
                }
            }
            else -> NotifCards(list, showBody, maxH)
        } }
    }
}

@Composable
private fun NotifCard(n: LockNotif, showBody: Boolean, fmt: SimpleDateFormat, onDismiss: () -> Unit) {
    val off = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var w by remember { mutableFloatStateOf(1f) }
    val img = remember(n.image) { n.image?.asImageBitmap() }
    val appIcon = remember(n.icon) { n.icon?.asImageBitmap() }
    Column(
        Modifier.fillMaxWidth()
            .onSizeChanged { w = it.width.toFloat() }
            .pointerInput(n.key) {
                androidx.compose.foundation.gestures.detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (kotlin.math.abs(off.value) > w * .3f) {
                                off.animateTo(if (off.value > 0) w * 1.3f else -w * 1.3f, tween(180, easing = FastOutSlowInEasing))
                                onDismiss()
                            } else off.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
                        }
                    },
                    onDragCancel = { scope.launch { off.animateTo(0f, tween(220)) } },
                ) { c, d ->
                    c.consume()
                    scope.launch { off.snapTo(off.value + d) }
                }
            }
            .graphicsLayer {
                translationX = off.value
                alpha = 1f - (kotlin.math.abs(off.value) / w).coerceIn(0f, 1f) * .9f
            }
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(Color.White.copy(.24f), Color.White.copy(.10f))))
            .border(1.dp, Color.White.copy(.25f), RoundedCornerShape(22.dp)).padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (appIcon != null) {
                Image(appIcon, null, Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)))
                Spacer(Modifier.width(8.dp))
            }
            Text(n.app, color = Color.White.copy(.8f), fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
            Text(fmt.format(Date(n.time)), color = Color.White.copy(.7f), fontSize = 12.sp)
        }
        Spacer(Modifier.height(3.dp))
        if (showBody) {
            if (n.title.isNotBlank()) Text(n.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (n.text.isNotBlank()) Text(n.text, color = Color.White.copy(.9f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (img != null) {
                Spacer(Modifier.height(8.dp))
                Image(
                    img, null,
                    Modifier.fillMaxWidth().heightIn(max = 170.dp).clip(RoundedCornerShape(14.dp)),
                    contentScale = ContentScale.Crop,
                )
            }
        } else Text("Notifikasi baru", color = Color.White, fontSize = 14.sp)
    }
}

@Composable
private fun LockCover() {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    val pm = remember { ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager }
    var interactive by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { while (true) { now = Date(); interactive = pm.isInteractive; delay(1000) } }
    BackHandler { }
    val activity = ctx as? android.app.Activity
    val sp = remember { prefsLock(ctx) }
    val devSecure = remember { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure }
    val bioOk = remember { bioAvailable(ctx) }
    // sidik jari hilang dari HP dan tidak ada kunci HP: jatuh ke geser biasa agar tidak terkunci permanen
    val kind = remember { mode(sp).let { if (it == "finger" && !bioOk && !devSecure) "none" else it } }
    val useDevice = devSecure && kind != "none"
    val fingerKind = kind == "finger" || useDevice
    val pinLen = remember { sp.getInt("pinLenSaved", 4) }
    val pinSys = remember { sp.getBoolean("pinSys", false) && kind != "none" }
    val bioOn = remember { fingerKind || (sp.getBoolean("bio", false) && kind != "none" && bioOk) }

    // wallpaper dan posisi: bisa diatur langsung di layar kunci (tahan area kosong)
    var ver by remember { mutableIntStateOf(0) }
    val bg = remember(ver) { lockBgFile(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    val bgGif = remember(ver) { lockBgGif(ctx).takeIf { it.exists() } }
    val bgVideo = remember(ver) { lockBgVideo(ctx).takeIf { it.exists() } }
    val fg = remember(ver) { lockFgFile(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    var clockDx by remember { mutableFloatStateOf(sp.getFloat("clockDx", 0f).coerceIn(-160f, 160f)) }
    var clockDy by remember { mutableFloatStateOf(sp.getFloat("clockDy", 0f).coerceIn(-80f, 450f)) }
    var clockZoom by remember { mutableFloatStateOf(sp.getFloat("clockZoom", 1f)) }
    var fgS by remember { mutableFloatStateOf(sp.getFloat("fgS", 1f)) }
    var fgDx by remember { mutableFloatStateOf(sp.getFloat("fgDx", 0f)) }
    var fgDy by remember { mutableFloatStateOf(sp.getFloat("fgDy", 0f)) }
    var bgS by remember { mutableFloatStateOf(sp.getFloat("bgS", 1f)) }
    var bgDx by remember { mutableFloatStateOf(sp.getFloat("bgDx", 0f)) }
    var bgDy by remember { mutableFloatStateOf(sp.getFloat("bgDy", 0f)) }
    var editing by remember { mutableStateOf(false) }
    var clockText by remember { mutableStateOf(sp.getString("clockText", "") ?: "") }
    var clockH by remember { mutableIntStateOf(0) }
    val editFade by androidx.compose.animation.core.animateFloatAsState(if (editing) 0f else 1f, tween(240), label = "edit")
    var notifMode by remember { mutableIntStateOf(sp.getInt("notifMode", 1)) } // 0 bersih, 1 tumpuk, 2 daftar
    var tab by remember { mutableStateOf("posisi") }
    var target by remember { mutableStateOf("jam") }
    val notifTab = editing && tab == "notif"
    // tab Notif: jam diciutkan agar kartu musik dan notifikasi terlihat di atas panel
    val notifFade by androidx.compose.animation.core.animateFloatAsState(if (!editing || notifTab) 1f else 0f, tween(240), label = "nf")
    val clockCollapse by androidx.compose.animation.core.animateFloatAsState(if (notifTab) 1f else 0f, tween(260), label = "cc")
    fun saveLayout() {
        sp.edit().putFloat("clockDx", clockDx).putFloat("clockDy", clockDy).putFloat("clockZoom", clockZoom)
            .putFloat("fgS", fgS).putFloat("fgDx", fgDx).putFloat("fgDy", fgDy)
            .putFloat("bgS", bgS).putFloat("bgDx", bgDx).putFloat("bgDy", bgDy).apply()
    }
    var anim by remember { mutableStateOf(sp.getString("unlockAnim", "standar") ?: "standar") }
    val fx = anim != "standar"

    var unlocking by remember { mutableStateOf(false) }
    val bars = activity?.let { androidx.core.view.WindowCompat.getInsetsController(it.window, it.window.decorView) }
    val all = androidx.core.view.WindowInsetsCompat.Type.systemBars()
    DisposableEffect(Unit) {
        val win = activity?.window
        // cuplikan layar dan pratinjau aplikasi terbaru diblokir selama layar kunci tampil
        win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        bars?.hide(all)
        LockA11yService.instance?.guard(true)
        onDispose {
            saveLayout()
            win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            bars?.show(all)
            lockReveal = 0f
            LockA11yService.instance?.guard(false)
            runCatching { activity?.stopLockTask() }
        }
    }
    // sematkan layar: memblokir bilah notifikasi, tombol home dan aplikasi terbaru
    // minta sematkan layar SEKALI per sesi layar kunci (tidak berulang tiap activity dimulai ulang)
    var pinTried by remember { mutableStateOf(false) }
    LaunchedEffect(enterTick) {
        if (pinSys && !unlocking && !pinTried) {
            pinTried = true
            val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            if (am.lockTaskModeState == android.app.ActivityManager.LOCK_TASK_MODE_NONE) runCatching { activity?.startLockTask() }
        }
    }
    var until by remember { mutableStateOf(sp.getLong("until", 0L)) }
    val remaining = ((until - now.time) / 1000L).coerceAtLeast(0L)
    var pad by remember { mutableStateOf(false) }
    val prog = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val fxT = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val padVisible by remember { derivedStateOf { kind != "none" && prog.value > 0.01f } }
    val homeVisible by remember { derivedStateOf { prog.value < 0.99f } }
    fun rv(): Float = if (kind == "none") prog.value else fxT.value
    if (sp.getBoolean("blockBar", true)) LockGuard()
    fun cancelPad() { scope.launch { prog.animateTo(0f, tween(240, easing = FastOutSlowInEasing)); pad = false } }
    suspend fun unlock() {
        unlocking = true
        bars?.show(all)
        enterTick++
        if (kind != "none") {
            if (fx) fxT.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) else fade.animateTo(0f, tween(240))
        }
        lockShown = false
    }
    fun attempt(ok: Boolean): Boolean {
        if (ok) {
            sp.edit().putInt("fails", 0).putLong("until", 0L).apply()
            scope.launch { unlock() }
            return true
        }
        val f = sp.getInt("fails", 0) + 1
        val wait = lockoutMs(f)
        val u = if (wait > 0) System.currentTimeMillis() + wait else 0L
        sp.edit().putInt("fails", f).putLong("until", u).apply()
        until = u
        return false
    }
    // mode edit hanya dari layar kunci (bukan dari layar sandi); isinya cuma tampilan, tidak ada pengaturan keamanan
    fun startEdit() { if (!pad && !editing && !unlocking && prog.value < .02f) editing = true }
    LaunchedEffect(pad) { if (pad && bioOn && remaining == 0L) { delay(260); askFinger(ctx, useDevice) { attempt(true) } } }
    fun shortcut(i: Intent) { runCatching { activity?.stopLockTask() }; pinTried = false; lockAllowOther = true; ctx.open(i) }
    LaunchedEffect(Unit) { snapshotFlow { if (fx) rv() else if (kind == "none") prog.value else 1f - fade.value }.collect { lockReveal = it } }

    // sidik jari langsung di layar (tanpa dialog sistem); ketuk ikon untuk dialog sistem bila sensor tidak mendukung
    val finger = remember { InlineFinger(ctx) }
    val fpOk = remember { sp.getBoolean("inlineFinger", true) && (fingerKind || (kind != "none" && sp.getBoolean("bio", false))) && finger.available() }
    var fpTick by remember { mutableIntStateOf(0) }
    var fpMsg by remember { mutableStateOf("") }
    var fpShake by remember { mutableIntStateOf(0) }
    var fpRetries by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { finger.stop() } }
    LaunchedEffect(enterTick, fpTick, pad, editing, interactive, remaining) {
        if (!fpOk || unlocking || pad || editing || remaining > 0L || !interactive || !hionoResumed || fpRetries > 6) { finger.stop(); return@LaunchedEffect }
        finger.start(
            onOk = { fpMsg = ""; fpRetries = 0; attempt(true) },
            onFail = { fpMsg = "Tidak cocok, coba lagi"; fpShake++ },
            onErr = { code ->
                if (code == 7 || code == 9) fpMsg = "Sidik jari dikunci sementara. Ketuk ikon untuk cara lain"
                else if (code != 10) scope.launch { fpRetries++; delay(700); fpTick++ }
            },
        )
    }

    var style by remember { mutableStateOf(sp.getString("style", "kaca") ?: "kaca") }
    var clockStyle by remember { mutableStateOf(sp.getString("clockStyle", "ios") ?: "ios") }
    var clockColorName by remember { mutableStateOf(sp.getString("clockColor", "putih") ?: "putih") }
    val clockColor = lockColor(clockColorName)
    var clockPos by remember { mutableStateOf(sp.getString("clockPos", "atas") ?: "atas") }
    var clockSize by remember { mutableIntStateOf(sp.getInt("clockSize", 92)) }
    var showDate by remember { mutableStateOf(sp.getBoolean("showDate", true)) }
    var shortcuts by remember { mutableStateOf(sp.getBoolean("shortcuts", true)) }
    var h24 by remember { mutableStateOf(sp.getBoolean("h24", true)) }
    var chargeCard by remember { mutableStateOf(sp.getBoolean("chargeCard", true)) }
    // status pengisian daya (untuk kartu mengisi daya di bawah jam)
    var battLevel by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    var battFull by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        fun read(i: Intent?) {
            if (i == null) return
            val st = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
            val lv = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
            val sc = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            battLevel = if (lv >= 0) lv * 100 / sc else -1
            battFull = st == android.os.BatteryManager.BATTERY_STATUS_FULL
            charging = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || battFull ||
                i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
        }
        val r = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { read(i) } }
        read(androidx.core.content.ContextCompat.registerReceiver(ctx, r, IntentFilter(Intent.ACTION_BATTERY_CHANGED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED))
        onDispose { runCatching { ctx.unregisterReceiver(r) } }
    }
    var notifPref by remember { mutableStateOf(sp.getBoolean("notif", true)) }
    var notifBodyOn by remember { mutableStateOf(sp.getBoolean("notifBody", false)) }
    var mediaOn by remember { mutableStateOf(sp.getBoolean("mediaCard", true)) }
    var mediaStyle by remember { mutableStateOf(sp.getString("mediaStyle", "kaca") ?: "kaca") }
    var btnBottom by remember { mutableFloatStateOf(sp.getFloat("btnBottom", 28f)) }
    var pinSysOn by remember { mutableStateOf(sp.getBoolean("pinSys", false)) }
    // dasar jendela yang pernah terukur (tanpa animasi geser): dipakai agar tombol tidak naik bila dasar jendela naik
    var innerBottom by remember { mutableFloatStateOf(0f) }
    var innerBottomMax by remember { mutableFloatStateOf(0f) }
    val notifOn = notifPref && notifAccessOn(ctx)
    val notifBody = notifBodyOn
    val pattern = if (h24) "HH:mm" else "h:mm"
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    val screenHdp0 = remember { ctx.resources.displayMetrics.let { it.heightPixels / it.density } }
    val screenHdp = maxOf(screenHdp0, innerBottomMax / dens + 24f)
    val navPad = remember { if (a11yOn(ctx) && threeButtonNav(ctx)) 52.dp else 8.dp }
    val tintBase = when (style) {
        "gelap" -> Color.Black.copy(.82f)
        "terang" -> Color.White.copy(.35f)
        else -> Color.Black.copy(.22f)
    }
    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) { saveLockBg(ctx, uri); ver++ }
    }
    val pickFg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) { savePhotoPng(ctx, uri, lockFgFile(ctx), 1600); ver++ }
    }
    val pickFont = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        lockAllowOther = false
        if (uri != null) scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { saveClockFont(ctx, uri) }
            if (ok) clockFontVer++ else android.widget.Toast.makeText(ctx, "File bukan font TTF atau OTF yang valid", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragCancel = { scope.launch { if (!pad && !editing) prog.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) } },
                    onDragEnd = {
                        scope.launch {
                            if (pad || editing) return@launch
                            if (prog.value > .3f) {
                                if (kind == "none") { bars?.show(all); prog.animateTo(1f, tween(280, easing = FastOutSlowInEasing)); unlock() }
                                else { pad = true; prog.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
                            } else prog.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
                        }
                    },
                ) { c, d ->
                    c.consume()
                    if (!pad && !editing) {
                        dy = (dy + d).coerceAtMost(0f)
                        val dist = size.height * .35f
                        scope.launch { prog.snapTo((-dy / dist).coerceIn(0f, 1f)) }
                    }
                }
            }
            .graphicsLayer {
                alpha = if (!fx) fade.value * (if (kind == "none") 1f - prog.value else 1f)
                else 1f - ((rv() - .5f) / .5f).coerceIn(0f, 1f)
            }
            // tahan lama = mode edit. Sebelumnya .clickable di belakang menelan sentuhan awal sehingga tahan lama tidak pernah terdeteksi
            .pointerInput(Unit) { androidx.compose.foundation.gestures.detectTapGestures(onTap = {}, onLongPress = { startEdit() }) },
    ) {
        if (bgVideo != null || bgGif != null) Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = bgS; scaleY = bgS
                translationX = bgDx * density; translationY = bgDy * density
            },
        ) {
            if (bgVideo != null) LockVideo(bgVideo, Modifier.fillMaxSize())
            else if (bgGif != null) LockGif(bgGif, Modifier.fillMaxSize())
        } else if (bg != null) androidx.compose.foundation.Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val k = maxOf(size.width / bg.width, size.height / bg.height) * bgS
            val w = bg.width * k
            val h = bg.height * k
            drawImage(
                bg,
                dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - w) / 2 + bgDx * density).toInt(), ((size.height - h) / 2 + bgDy * density).toInt()),
                dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()),
            )
        }
        Box(Modifier.fillMaxSize().background(tintBase))
        if (kind != "none") Box(Modifier.fillMaxSize().graphicsLayer { alpha = prog.value }.background(Color.Black.copy(.32f)))
        // jam di belakang karakter: lapisan jam tersendiri, lalu karakter menutupinya
        if (fg != null) {
            if (homeVisible) Box(Modifier.fillMaxSize().padding(24.dp)) {
                Column(
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = -prog.value * size.height * .08f
                        if (kind != "none") alpha = (1f - prog.value * 1.5f).coerceIn(0f, 1f)
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (clockPos == "tengah") Spacer(Modifier.height((screenHdp * .2f).dp)) else Spacer(Modifier.height(64.dp))
                    Box(
                        Modifier.graphicsLayer {
                            translationX = clockDx * density; translationY = clockDy * density
                            scaleX = clockZoom; scaleY = clockZoom
                        },
                    ) { androidx.compose.runtime.key(clockStyle) { LockClock(now, pattern, clockSize, clockStyle, clockColor, showDate, clockText, screenHdp) } }
                }
            }
            androidx.compose.foundation.Canvas(
                Modifier.fillMaxSize().graphicsLayer { if (kind != "none") alpha = (1f - prog.value * 1.5f).coerceIn(0f, 1f) },
            ) {
                val k = maxOf(size.width / fg.width, size.height / fg.height) * fgS
                val w = fg.width * k
                val h = fg.height * k
                drawImage(
                    fg,
                    dstOffset = androidx.compose.ui.unit.IntOffset(((size.width - w) / 2 + fgDx * density).toInt(), ((size.height - h) / 2 + fgDy * density).toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()),
                )
            }
        }
        Box(
            Modifier.fillMaxSize().padding(24.dp).onGloballyPositioned {
                if (prog.value == 0f && !unlocking) {
                    val b = it.boundsInWindow().bottom
                    innerBottom = b
                    if (b > innerBottomMax) innerBottomMax = b
                }
            },
        ) {
            if (homeVisible) Column(
                Modifier.fillMaxSize().padding(
                    bottom = ((if (shortcuts) (btnBottom + 66f).dp + (navPad - 8.dp) - 24.dp else navPad) -
                        ((innerBottomMax - innerBottom).coerceAtLeast(0f) / dens).dp).coerceAtLeast(0.dp),
                ).graphicsLayer {
                    translationY = -prog.value * size.height * .08f
                    if (kind != "none") alpha = (1f - prog.value * 1.5f).coerceIn(0f, 1f)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(((if (clockPos == "tengah") screenHdp * .2f else 64f) * (1f - clockCollapse)).dp))
                Box(
                    Modifier.layout { m, c ->
                        val p = m.measure(c)
                        layout(p.width, (p.height * (1f - clockCollapse)).toInt()) { p.place(0, 0) }
                    }.onSizeChanged { clockH = it.height }.graphicsLayer {
                        alpha = if (fg != null) 0f else 1f - clockCollapse
                        translationX = clockDx * density; translationY = clockDy * density
                        scaleX = clockZoom; scaleY = clockZoom
                    },
                ) { androidx.compose.runtime.key(clockStyle) { LockClock(now, pattern, clockSize, clockStyle, clockColor, showDate, clockText, screenHdp) } }
                // graphicsLayer tidak mengubah layout, jadi pergeseran/zoom jam diberi ruang di sini
                Spacer(Modifier.height((clockDy + clockH * (clockZoom - 1f) / 2f / LocalContext.current.resources.displayMetrics.density).coerceIn(0f, 180f).times(1f - clockCollapse).dp))
                if (charging && chargeCard && battLevel >= 0) ChargingCard(battLevel, battFull)
                if (notifOn && mediaOn) MediaCard(Modifier.graphicsLayer { alpha = notifFade }, mediaStyle, notifTab)
                if (notifOn && lockNotifs.isNotEmpty()) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().graphicsLayer { alpha = notifFade }, contentAlignment = Alignment.BottomCenter) {
                        androidx.compose.runtime.key(clockStyle) { NotifStack(lockNotifs, notifBody && maxHeight > 270.dp, maxHeight, notifMode) { notifMode = it } }
                    }
                    Spacer(Modifier.height(8.dp))
                } else Spacer(Modifier.weight(1f))
                if (fpOk) Box(Modifier.graphicsLayer { alpha = editFade }) { FingerHint(fpMsg, fpShake) { askFinger(ctx, useDevice) { attempt(true) } } }
            }
            // tombol dijangkar ke dasar layar. Bila dasar jendela naik (bilah sistem muncul saat notifikasi masuk), posisinya dikoreksi
            if (homeVisible && shortcuts && editFade > .01f) Row(
                Modifier.align(Alignment.BottomCenter)
                    .offset {
                        val gap = (btnBottom.dp + (navPad - 8.dp)).toPx()
                        androidx.compose.ui.unit.IntOffset(0, (innerBottomMax + 24.dp.toPx() - gap - innerBottom).toInt())
                    }
                    .fillMaxWidth().height(54.dp).padding(horizontal = 10.dp)
                    .graphicsLayer { alpha = editFade * if (kind != "none") (1f - prog.value * 1.5f).coerceIn(0f, 1f) else 1f },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                GlassKey({ shortcut(Intent(Intent.ACTION_DIAL)) }, 54.dp) {
                    Icon(HionoIcons.of("phone"), "Telepon", tint = Color.White, modifier = Modifier.size(24.dp))
                }
                GlassKey({ shortcut(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }, 54.dp) {
                    Icon(HionoIcons.of("camera"), "Kamera", tint = Color.White, modifier = Modifier.size(24.dp))
                }
            }
            if (padVisible) Box(
                Modifier.align(Alignment.Center).graphicsLayer {
                    val p = prog.value
                    alpha = ((p - .15f) / .85f).coerceIn(0f, 1f)
                    translationY = (1f - p) * size.height * .05f
                    scaleX = .94f + .06f * p; scaleY = scaleX
                },
            ) {
                if (remaining > 0) LockoutNotice(remaining) { cancelPad() }
                else if (fingerKind) FingerPanel(useDevice, { askFinger(ctx, useDevice) { attempt(true) } }) { cancelPad() }
                else if (kind == "pattern") PatternPad("Gambar pola", onCancel = { cancelPad() }) {
                    attempt(hash("pola:$it") == sp.getString("pattern", null))
                } else PinPad("Masukkan kode sandi", pinLen, onCancel = { cancelPad() }) {
                    attempt(hash(it) == sp.getString("pin", null))
                }
            }
            if (padVisible && pad && bioOn && !fingerKind && remaining == 0L) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) {
                GlassKey({ askFinger(ctx) { attempt(true) } }, 58.dp) {
                    Icon(HionoIcons.of("finger"), "Sidik jari", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        }
        LaunchedEffect(clockDx, clockDy, clockZoom, fgS, fgDx, fgDy, bgS, bgDx, bgDy) {
            kotlinx.coroutines.delay(250); saveLayout()
        }
        LaunchedEffect(editing, lockNotifs.size) { if (!editing) bars?.hide(all) }
        if (editing) {
            // satu jari memindah, dua jari mencubit untuk besar/kecil
            Box(
                Modifier.fillMaxSize().systemGestureExclusion().pointerInput(target, ver) {
                    androidx.compose.foundation.gestures.detectTransformGestures { _, pan, zoom, _ ->
                        val d = density
                        when (target) {
                            "jam" -> { clockDx = (clockDx + pan.x / d).coerceIn(-160f, 160f); clockDy = (clockDy + pan.y / d).coerceIn(-80f, 450f); clockZoom = (clockZoom * zoom).coerceIn(.4f, 3f) }
                            "karakter" -> {
                                fgS = (fgS * zoom).coerceIn(.3f, 3f)
                                // pusat karakter tidak boleh keluar layar
                                val mx = size.width / 2f / d
                                val my = size.height / 2f / d
                                fgDx = (fgDx + pan.x / d).coerceIn(-mx, mx); fgDy = (fgDy + pan.y / d).coerceIn(-my, my)
                            }
                            else -> {
                                bgS = (bgS * zoom).coerceIn(1f, 4f)
                                // batas geser = bagian gambar yang berada di luar layar (tanpa tepi hitam)
                                val cover = bg?.let { maxOf(size.width.toFloat() / it.width, size.height.toFloat() / it.height) }
                                val mx = (((bg?.let { it.width * cover!! } ?: size.width.toFloat()) * bgS - size.width) / 2f / d).coerceAtLeast(0f)
                                val my = (((bg?.let { it.height * cover!! } ?: size.height.toFloat()) * bgS - size.height) / 2f / d).coerceAtLeast(0f)
                                bgDx = (bgDx + pan.x / d).coerceIn(-mx, mx); bgDy = (bgDy + pan.y / d).coerceIn(-my, my)
                            }
                        }
                    }
                },
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            editing, Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.slideInVertically(tween(260)) { it } + androidx.compose.animation.fadeIn(tween(200)),
            exit = androidx.compose.animation.slideOutVertically(tween(220)) { it } + androidx.compose.animation.fadeOut(tween(180)),
        ) { Box {
            GlassSheet(tab, { tab = it; if (it == "latar") target = "latar" else if (it == "jam") target = "jam" }, { saveLayout(); lockAllowOther = false; editing = false }) {
                when (tab) {
                    "posisi" -> {
                        GlassChips(
                            "Yang digeser", listOf("Jam" to "jam") + (if (fg != null) listOf("Karakter" to "karakter") else emptyList()) + listOf("Latar" to "latar"),
                            target,
                        ) { target = it }
                        GlassHint("Geser satu jari untuk memindah. Cubit dua jari untuk memperbesar atau mengecilkan.")
                        GlassAction("Atur ulang posisi dan ukuran") {
                            when (target) {
                                "jam" -> { clockDx = 0f; clockDy = 0f; clockZoom = 1f }
                                "karakter" -> { fgS = 1f; fgDx = 0f; fgDy = 0f }
                                else -> { bgS = 1f; bgDx = 0f; bgDy = 0f }
                            }
                        }
                    }
                    "jam" -> {
                        GlassChips("Gaya jam", listOf("Tinggi" to "tinggi", "iOS kaca" to "ios", "Tipis" to "tipis", "Tebal" to "tebal"), clockStyle) { clockStyle = it; sp.edit().putString("clockStyle", it).apply() }
                        GlassChips("Warna jam", listOf("Putih" to "putih", "Kuning" to "kuning", "Biru" to "biru", "Pink" to "pink", "Hijau" to "hijau"), clockColorName) { clockColorName = it; sp.edit().putString("clockColor", it).apply() }
                        GlassChips("Posisi awal", listOf("Atas" to "atas", "Tengah" to "tengah"), clockPos) { clockPos = it; sp.edit().putString("clockPos", it).apply() }
                        GlassSlider("Ukuran jam", clockSize.toFloat(), 56f..120f, "$clockSize") { clockSize = it.toInt(); sp.edit().putInt("clockSize", clockSize).apply() }
                        GlassAction("Tampilkan jam (reset posisi)") { clockDx = 0f; clockDy = 0f; clockZoom = 1f }
                        if (clockStyle == "tinggi") androidx.compose.foundation.text.BasicTextField(
                            clockText, { clockText = it.take(40); sp.edit().putString("clockText", clockText).apply() },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 15.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(.14f)).padding(12.dp),
                            decorationBox = { field -> Box { if (clockText.isEmpty()) Text("Teks custom di bawah jam", color = Color.White.copy(.5f), fontSize = 15.sp); field() } },
                        )
                        val hasFont = clockFontVer >= 0 && lockFontFile(ctx).exists()
                        GlassAction(if (hasFont) "Ganti font jam (TTF atau OTF)" else "Pilih font jam (TTF atau OTF)") {
                            lockAllowOther = true; pickFont.launch(arrayOf("*/*"))
                        }
                        if (hasFont) GlassAction("Hapus font jam") { lockFontFile(ctx).delete(); clockFontVer++ }
                        GlassSwitch("Jam 24 jam", h24) { h24 = it; sp.edit().putBoolean("h24", it).apply() }
                        GlassSwitch("Tampilkan tanggal", showDate) { showDate = it; sp.edit().putBoolean("showDate", it).apply() }
                    }
                    "latar" -> {
                        GlassChips("Gaya latar", listOf("Kaca" to "kaca", "Gelap" to "gelap", "Terang" to "terang"), style) { style = it; sp.edit().putString("style", it).apply() }
                        GlassAction("Ganti latar (gambar, GIF, video)") { lockAllowOther = true; pickBg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
                        if (bg != null || bgGif != null || bgVideo != null) GlassAction("Hapus latar") {
                            lockBgFile(ctx).delete(); lockBgGif(ctx).delete(); lockBgVideo(ctx).delete(); ver++
                        }
                        GlassAction("Ganti karakter (PNG transparan)") { lockAllowOther = true; pickFg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        if (fg != null) GlassAction("Hapus karakter") { lockFgFile(ctx).delete(); ver++ }
                    }
                    "notif" -> {
                        GlassSwitch("Tampilkan notifikasi", notifPref) { notifPref = it; sp.edit().putBoolean("notif", it).apply() }
                        GlassSwitch("Tampilkan isi pesan", notifBodyOn) { notifBodyOn = it; sp.edit().putBoolean("notifBody", it).apply() }
                        GlassChips("Gaya notifikasi", listOf("Tumpuk" to "1", "Daftar" to "2", "Bersih" to "0"), notifMode.toString()) {
                            notifMode = it.toInt(); sp.edit().putInt("notifMode", notifMode).apply()
                        }
                        GlassSwitch("Kartu musik", mediaOn) { mediaOn = it; sp.edit().putBoolean("mediaCard", it).apply() }
                        GlassChips("Gaya kartu musik", listOf("Kaca" to "kaca", "Ringkas" to "ringkas", "Mini" to "mini"), mediaStyle) {
                            mediaStyle = it; sp.edit().putString("mediaStyle", it).apply()
                        }
                        GlassHint(if (notifAccessOn(ctx)) "Kartu musik contoh tampil di atas saat tab ini dibuka." else "Akses notifikasi untuk Hiono belum aktif, jadi notifikasi dan kartu musik tidak tampil.")
                    }
                    "efek" -> {
                        GlassChips("Animasi buka layar kunci", listOf("Standar" to "standar", "Gelombang air" to "gelombang", "Awan" to "awan", "Gelembung" to "gelembung"), anim) {
                            anim = it; sp.edit().putString("unlockAnim", it).apply()
                        }
                        GlassHint("Geser layar ke atas untuk melihat efeknya setelah menekan Selesai.")
                    }
                    else -> {
                        GlassSwitch("Tombol telepon dan kamera", shortcuts) { shortcuts = it; sp.edit().putBoolean("shortcuts", it).apply() }
                        if (shortcuts) GlassSlider("Tinggi tombol dari bawah", btnBottom, 0f..120f, "${btnBottom.toInt()} dp") { btnBottom = it; sp.edit().putFloat("btnBottom", it).apply() }
                        GlassSwitch("Blokir Recent Apps penuh (sematkan layar)", pinSysOn) { on ->
                            pinSysOn = on; sp.edit().putBoolean("pinSys", on).apply()
                            runCatching { if (on) activity?.startLockTask() else activity?.stopLockTask() }
                        }
                        GlassHint("Hanya penyematan layar yang bisa memblokir Recent Apps sepenuhnya. Android meminta konfirmasi saat menyematkan. Untuk melepas, tahan tombol Kembali dan Recent Apps bersamaan.")
                        GlassSwitch("Kartu mengisi daya", chargeCard) { chargeCard = it; sp.edit().putBoolean("chargeCard", it).apply() }
                        GlassHint("Pengaturan notifikasi, kunci, dan keamanan ada di menu Pengaturan Hiono.")
                    }
                }
            }
        } }
        if (fx) UnlockFx(anim) { rv() }
    }
}

@Composable
private fun FingerHint(msg: String, shake: Int, onTap: () -> Unit) {
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "fp")
    val pulse by inf.animateFloat(
        0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(tween(1600, easing = androidx.compose.animation.core.LinearEasing)),
        label = "pulse",
    )
    val off = remember { Animatable(0f) }
    LaunchedEffect(shake) {
        if (shake > 0) {
            repeat(3) { off.animateTo(14f, tween(45)); off.animateTo(-14f, tween(45)) }
            off.animateTo(0f, tween(45))
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp).graphicsLayer { translationX = off.value }, contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2f * (.72f + .28f * pulse)
                drawCircle(Color.White.copy(alpha = (1f - pulse) * .4f), radius = r, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
            GlassKey(onTap, 58.dp) { Icon(HionoIcons.of("finger"), "Sidik jari", tint = Color.White, modifier = Modifier.size(28.dp)) }
        }
        Text(if (msg.isNotEmpty()) msg else "Sentuh sensor sidik jari", color = Color.White.copy(.85f), fontSize = 12.sp)
    }
}

@Composable
private fun EditChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(if (selected) .36f else .14f))
            .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun BoxScope.GlassSheet(tab: String, onTab: (String) -> Unit, onDone: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(34.dp)
    Column(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding().padding(10.dp).clip(shape)
            .background(Color.Black.copy(.30f))
            .background(Brush.verticalGradient(listOf(Color.White.copy(.22f), Color.White.copy(.07f))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.6f), Color.White.copy(.06f))), shape)
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text("by devnsepele", color = Color.White.copy(.6f), fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
        Box(Modifier.align(Alignment.CenterHorizontally).size(38.dp, 5.dp).clip(CircleShape).background(Color.White.copy(.45f)))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(50)).background(Color.White.copy(.12f)).padding(3.dp)
                    .horizontalScroll(rememberScrollState()),
            ) {
                listOf("Posisi" to "posisi", "Jam" to "jam", "Notif" to "notif", "Latar" to "latar", "Efek" to "efek", "Lainnya" to "lain").forEach { (l, k) ->
                    Text(
                        l, color = Color.White, fontSize = 13.sp, fontWeight = if (tab == k) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(if (tab == k) Color.White.copy(.32f) else Color.Transparent)
                            .clickable { onTab(k) }.padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "Selesai", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(.3f)).clickable { onDone() }.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
        )
    }
}

@Composable
private fun <T> GlassChips(label: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Column {
        Text(label, color = Color.White.copy(.75f), fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (l, v) -> EditChip(l, v == selected) { onSelect(v) } }
        }
    }
}

@Composable
private fun GlassSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val x by animateFloatAsState(if (checked) 1f else 0f, spring(stiffness = 600f), label = "sw")
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Box(
            Modifier.size(50.dp, 30.dp).clip(RoundedCornerShape(50))
                .background(if (checked) Color(0xFF30D158) else Color.White.copy(.25f)).padding(3.dp),
        ) {
            Box(Modifier.size(24.dp).graphicsLayer { translationX = x * 20.dp.toPx() }.clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun GlassSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, onChange: (Float) -> Unit) {
    Column {
        Row {
            Text(label, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(valueText, color = Color.White.copy(.75f), fontSize = 13.sp)
        }
        androidx.compose.material3.Slider(
            value = value, onValueChange = onChange, valueRange = range,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(.3f),
            ),
        )
    }
}

@Composable
private fun GlassAction(text: String, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White.copy(.16f))
            .clickable { onClick() }.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun GlassHint(text: String) {
    Text(text, color = Color.White.copy(.7f), fontSize = 12.sp)
}

/** Kartu mengisi daya gaya kaca cair: isian hijau bergelombang menunjukkan persen baterai. Ada di alur kolom, jadi tidak menimpa jam atau tombol. */
@Composable
private fun ChargingCard(level: Int, full: Boolean) {
    val shape = RoundedCornerShape(26.dp)
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "chg")
    val phase by inf.animateFloat(
        0f, 6.2831855f,
        androidx.compose.animation.core.infiniteRepeatable(tween(2400, easing = androidx.compose.animation.core.LinearEasing)),
        label = "phase",
    )
    val shown by animateFloatAsState(level / 100f, tween(800), label = "lv")
    Box(
        Modifier.padding(top = 14.dp).width(230.dp).height(58.dp).clip(shape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(.26f), Color.White.copy(.10f))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.55f), Color.White.copy(.08f))), shape),
        contentAlignment = Alignment.CenterStart,
    ) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val x = (w * shown).coerceAtLeast(1f)
            val edge = androidx.compose.ui.graphics.Path()
            edge.moveTo(0f, 0f)
            edge.lineTo(x, 0f)
            var y = 0f
            while (y <= h) {
                edge.lineTo(x + 5.dp.toPx() * kotlin.math.sin(y / h * 6.2831855f * 1.5f + phase), y)
                y += 4f
            }
            edge.lineTo(0f, h)
            edge.close()
            drawPath(edge, Brush.horizontalGradient(listOf(Color(0xFF30D158).copy(alpha = .78f), Color(0xFF7CF29B).copy(alpha = .78f)), startX = 0f, endX = x))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Canvas(Modifier.size(14.dp, 20.dp)) {
                val p = androidx.compose.ui.graphics.Path()
                p.moveTo(size.width * .62f, 0f)
                p.lineTo(size.width * .08f, size.height * .56f)
                p.lineTo(size.width * .46f, size.height * .56f)
                p.lineTo(size.width * .36f, size.height)
                p.lineTo(size.width * .94f, size.height * .38f)
                p.lineTo(size.width * .56f, size.height * .38f)
                p.close()
                drawPath(p, Color.White)
            }
            Spacer(Modifier.width(10.dp))
            Text(if (full) "Terisi penuh" else "Mengisi daya", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("$level%", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Efek saat layar kunci dibuka: gelombang air, awan, atau gelembung. p = 0..1 mengikuti geseran/pembukaan. */
@Composable
private fun UnlockFx(anim: String, p: () -> Float) {
    val bubbles = remember {
        val r = kotlin.random.Random(7)
        List(16) { floatArrayOf(r.nextFloat(), r.nextFloat(), 10f + r.nextFloat() * 26f, .6f + r.nextFloat() * .8f) }
    }
    val clouds = remember {
        listOf(
            floatArrayOf(.10f, .20f, 70f, 1f), floatArrayOf(.30f, .32f, 90f, 1.1f), floatArrayOf(.45f, .50f, 80f, .9f),
            floatArrayOf(.70f, .28f, 85f, 1f), floatArrayOf(.90f, .45f, 75f, 1.2f), floatArrayOf(.20f, .62f, 95f, 1f),
            floatArrayOf(.55f, .72f, 85f, 1.1f), floatArrayOf(.85f, .80f, 80f, .95f), floatArrayOf(.35f, .88f, 70f, 1f),
            floatArrayOf(.60f, .15f, 60f, .9f),
        )
    }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val t = p()
        if (t <= .001f) return@Canvas
        when (anim) {
            "gelombang" -> drawWaterFx(t)
            "awan" -> drawCloudFx(t, clouds)
            "gelembung" -> drawBubbleFx(t, bubbles)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWaterFx(t: Float) {
    val w = size.width
    val h = size.height
    val env = 1f - ((t - .75f) / .25f).coerceIn(0f, 1f)
    val amp = 26.dp.toPx()
    fun surface(level: Float, phase: Float, alpha: Float, c1: Color, c2: Color) {
        val path = androidx.compose.ui.graphics.Path()
        path.moveTo(0f, h)
        var x = 0f
        while (x <= w + 12f) {
            path.lineTo(x, level + amp * kotlin.math.sin(x / w * 2f * Math.PI.toFloat() * 1.6f + phase))
            x += 12f
        }
        path.lineTo(w, h)
        path.close()
        drawPath(path, Brush.verticalGradient(listOf(c1.copy(alpha = alpha * env), c2.copy(alpha = alpha * env)), startY = level - amp, endY = h))
    }
    val level = h * (1f - t * 1.15f) + amp
    surface(level + 40.dp.toPx(), t * 9f + 2f, .55f, Color(0xFF7FD3FF), Color(0xFF1B6FD1))
    surface(level, t * 11f, .65f, Color(0xFFB5E7FF), Color(0xFF2F8BE6))
    for (i in 0..2) {
        val r = ((t * 1.3f) - i * .18f).coerceAtLeast(0f) * w
        if (r > 0f) drawCircle(
            Color.White.copy(alpha = (1f - r / (w * 1.2f)).coerceIn(0f, 1f) * .45f * env), radius = r,
            center = androidx.compose.ui.geometry.Offset(w / 2f, h * .92f), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()),
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCloudFx(t: Float, clouds: List<FloatArray>) {
    val w = size.width
    val h = size.height
    val a = minOf(1f, t * 4f) * (1f - ((t - .5f) / .5f).coerceIn(0f, 1f))
    val open = ((t - .2f) / .8f).coerceIn(0f, 1f)
    val puffs = listOf(-1.1f to .15f, -.5f to -.35f, .1f to -.5f, .7f to -.25f, 1.2f to .15f, 0f to .1f)
    for (c in clouds) {
        val dir = if (c[0] < .5f) -1f else 1f
        val cx = c[0] * w + dir * open * w * .9f * c[3]
        val cy = c[1] * h - open * h * .08f
        val r = c[2].dp.toPx()
        for ((ox, oy) in puffs) {
            val center = androidx.compose.ui.geometry.Offset(cx + ox * r, cy + oy * r)
            drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = .95f * a), Color.White.copy(alpha = 0f)), center = center, radius = r * 1.15f),
                radius = r * 1.15f, center = center,
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBubbleFx(t: Float, bubbles: List<FloatArray>) {
    val w = size.width
    val h = size.height
    val a = 1f - ((t - .7f) / .3f).coerceIn(0f, 1f)
    for (q in bubbles) {
        val r = q[2].dp.toPx()
        val y = h + r - (t * 1.25f * q[3]) * (h + 2f * r)
        val x = q[0] * w + kotlin.math.sin(t * 6f + q[1] * 6.28f) * 14.dp.toPx()
        val c = androidx.compose.ui.geometry.Offset(x, y)
        drawCircle(Color.White.copy(alpha = .12f * a), radius = r, center = c)
        drawCircle(Color.White.copy(alpha = .6f * a), radius = r, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f.dp.toPx()))
        drawCircle(Color.White.copy(alpha = .75f * a), radius = r * .18f, center = androidx.compose.ui.geometry.Offset(x - r * .35f, y - r * .35f))
    }
}

@Composable
private fun FingerPanel(device: Boolean, onRetry: () -> Unit, onCancel: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(30.dp)).background(glass)
            .border(1.dp, Color.White.copy(.3f), RoundedCornerShape(30.dp)).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlassKey(onRetry, 76.dp) { Icon(HionoIcons.of("finger"), "Sidik jari", tint = Color.White, modifier = Modifier.size(36.dp)) }
        Spacer(Modifier.height(14.dp))
        Text(if (device) "Buka dengan kunci HP" else "Sentuh sensor sidik jari", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text("Ketuk ikon untuk mencoba lagi", color = Color.White.copy(.75f), fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        Text("Batal", color = Color.White, fontSize = 15.sp, modifier = Modifier.clickable { onCancel() }.padding(8.dp))
    }
}

@Composable
private fun LockoutNotice(sec: Long, onCancel: () -> Unit) {
    val text = if (sec >= 60) "${sec / 60} menit ${sec % 60} detik" else "$sec detik"
    Column(
        Modifier.clip(RoundedCornerShape(30.dp)).background(glass)
            .border(1.dp, Color.White.copy(.3f), RoundedCornerShape(30.dp)).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Terlalu banyak percobaan", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text("Coba lagi dalam $text", color = Color.White.copy(.85f), fontSize = 14.sp)
        Spacer(Modifier.height(18.dp))
        Text("Tutup", color = Color.White, fontSize = 15.sp, modifier = Modifier.clickable { onCancel() }.padding(8.dp))
    }
}

@Composable
private fun GlassKey(onClick: () -> Unit, size: Dp = 76.dp, content: @Composable BoxScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .9f else 1f, spring(stiffness = 500f), label = "key")
    Box(
        Modifier.size(size).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color.White.copy(if (pressed) .44f else .27f), Color.White.copy(if (pressed) .30f else .12f))))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.55f), Color.White.copy(.08f))), CircleShape)
            .clickable(src, null) { onClick() },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Papan sandi. onDone mengembalikan false bila salah. */
@Composable
private fun PinPad(title: String, len: Int, onCancel: () -> Unit, onDone: (String) -> Boolean) {
    var typed by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun press(d: String) {
        if (typed.length >= len) return
        typed += d
        if (typed.length == len) scope.launch {
            delay(120)
            val ok = onDone(typed)
            typed = ""
            if (!ok) for (x in listOf(30f, -26f, 18f, -10f, 0f)) shake.animateTo(x, tween(55))
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Row(
            Modifier.padding(vertical = 24.dp).graphicsLayer { translationX = shake.value },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            repeat(len) { i ->
                val a by animateFloatAsState(if (i < typed.length) 1f else 0f, spring(dampingRatio = .5f, stiffness = 500f), label = "dot")
                Box(Modifier.size(14.dp).clip(CircleShape).border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
                    Box(Modifier.size((14f * a).dp).clip(CircleShape).background(Color.White))
                }
            }
        }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9")).forEach { row ->
            Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                row.forEach { n -> GlassKey({ press(n) }) { Text(n, color = Color.White, fontSize = 30.sp) } }
            }
        }
        Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Box(Modifier.size(76.dp).clip(CircleShape).clickable { onCancel() }, contentAlignment = Alignment.Center) {
                Text("Batal", color = Color.White, fontSize = 15.sp)
            }
            GlassKey({ press("0") }) { Text("0", color = Color.White, fontSize = 30.sp) }
            Box(Modifier.size(76.dp).clip(CircleShape).clickable { typed = typed.dropLast(1) }, contentAlignment = Alignment.Center) {
                Text("Hapus", color = Color.White, fontSize = 15.sp)
            }
        }
    }
}

/** Pola 3x3, minimal 4 titik. onDone menerima urutan titik, mengembalikan false bila salah. */
@Composable
private fun PatternPad(title: String, onCancel: () -> Unit, onDone: (String) -> Boolean) {
    val side = 270.dp
    val cell = with(LocalDensity.current) { side.toPx() / 3f }
    var path by remember { mutableStateOf(listOf<Int>()) }
    var finger by remember { mutableStateOf<Offset?>(null) }
    var bad by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun center(i: Int) = Offset((i % 3 + .5f) * cell, (i / 3 + .5f) * cell)
    fun hit(p: Offset) {
        val i = (0..8).firstOrNull { (center(it) - p).getDistance() < cell * .32f } ?: return
        if (i in path) return
        val last = path.lastOrNull()
        if (last != null) {
            val ra = last / 3; val ca = last % 3; val rb = i / 3; val cb = i % 3
            if ((ra + rb) % 2 == 0 && (ca + cb) % 2 == 0) {
                val m = (ra + rb) / 2 * 3 + (ca + cb) / 2
                if (m != last && m != i && m !in path) path = path + m
            }
        }
        path = path + i
    }
    fun finish() {
        finger = null
        val p = path
        if (p.isEmpty()) return
        scope.launch {
            val ok = if (p.size < 4) { hint = "Hubungkan minimal 4 titik"; false } else onDone(p.joinToString("-"))
            if (!ok) {
                bad = true
                for (x in listOf(26f, -22f, 14f, -8f, 0f)) shake.animateTo(x, tween(55))
                delay(250)
            }
            path = emptyList(); bad = false
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier.graphicsLayer { translationX = shake.value }.clip(RoundedCornerShape(38.dp))
                .background(Brush.verticalGradient(listOf(Color.White.copy(.20f), Color.White.copy(.07f))))
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.5f), Color.White.copy(.06f))), RoundedCornerShape(38.dp))
                .padding(14.dp),
        ) {
            Box(
                Modifier.size(side).pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { o -> path = emptyList(); bad = false; hint = ""; finger = o; hit(o) },
                        onDrag = { change, _ -> change.consume(); finger = change.position; hit(change.position) },
                        onDragEnd = { finish() },
                        onDragCancel = { finish() },
                    )
                },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val col = if (bad) Color(0xFFFF453A) else Color.White
                    val w = 5.dp.toPx()
                    for (k in 0 until path.size - 1) drawLine(col.copy(.8f), center(path[k]), center(path[k + 1]), w, StrokeCap.Round)
                    val f = finger
                    if (path.isNotEmpty() && f != null) drawLine(col.copy(.5f), center(path.last()), f, w, StrokeCap.Round)
                    for (i in 0..8) {
                        if (i in path) {
                            drawCircle(col.copy(.22f), 24.dp.toPx(), center(i))
                            drawCircle(col, 9.dp.toPx(), center(i))
                        } else {
                            drawCircle(Color.White.copy(.18f), 14.dp.toPx(), center(i))
                            drawCircle(Color.White.copy(.55f), 14.dp.toPx(), center(i), style = Stroke(1.5.dp.toPx()))
                        }
                    }
                }
            }
        }
        Text(hint, color = Color(0xFFFF453A), fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp).height(20.dp))
        Text("Batal", color = Color.White, fontSize = 15.sp, modifier = Modifier.clickable { onCancel() }.padding(10.dp))
    }
}

/** action: "pin", "pattern", atau "remove". Meminta kunci lama dulu bila sudah ada. */
@Composable
private fun CredentialEditor(sp: SharedPreferences, action: String, newLen: Int, onClose: () -> Unit) {
    val current = remember { mode(sp) }
    var stage by remember { mutableStateOf(if (current == "none" || current == "finger") "new" else "verify") }
    var first by remember { mutableStateOf<String?>(null) }
    val oldLen = sp.getInt("pinLenSaved", 4)
    fun save(secret: String) {
        val e = sp.edit()
        if (action == "pin") e.putString("pin", hash(secret)).putInt("pinLenSaved", newLen).putString("mode", "pin")
        else e.putString("pattern", hash("pola:$secret")).putString("mode", "pattern")
        e.putInt("fails", 0).putLong("until", 0L).apply()
    }
    fun verified(ok: Boolean): Boolean {
        if (!ok) return false
        if (action == "remove") {
            sp.edit().remove("pin").remove("pattern").putString("mode", "none").apply()
            onClose()
        } else stage = "new"
        return true
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xF20A0D14)), contentAlignment = Alignment.Center) {
            when (stage) {
                "verify" -> if (current == "pattern") PatternPad("Gambar pola lama", onClose) {
                    verified(hash("pola:$it") == sp.getString("pattern", null))
                } else PinPad("Masukkan sandi lama", oldLen, onClose) {
                    verified(hash(it) == sp.getString("pin", null))
                }
                "new" -> if (action == "pattern") PatternPad("Buat pola baru", onClose) { first = it; stage = "confirm"; true }
                else PinPad("Buat kode sandi", newLen, onClose) { first = it; stage = "confirm"; true }
                else -> if (action == "pattern") PatternPad("Ulangi pola", onClose) {
                    (it == first).also { ok -> if (ok) { save(it); onClose() } else { first = null; stage = "new" } }
                } else PinPad("Ulangi kode sandi", newLen, onClose) {
                    (it == first).also { ok -> if (ok) { save(it); onClose() } else { first = null; stage = "new" } }
                }
            }
        }
    }
}

@Composable
fun LockSettings() {
    val ctx = LocalContext.current
    val sp = remember { prefsLock(ctx) }
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(sp.getBoolean("lock", true)) }
    var kind by remember { mutableStateOf(mode(sp)) }
    var len by remember { mutableStateOf(sp.getInt("pinLen", 4)) }
    var editor by remember { mutableStateOf<String?>(null) }
    var guide by remember { mutableStateOf(false) }
    var notif by remember { mutableStateOf(sp.getBoolean("notif", true)) }
    var notifBody by remember { mutableStateOf(sp.getBoolean("notifBody", false)) }
    var bio by remember { mutableStateOf(sp.getBoolean("bio", false)) }
    var blockBar by remember { mutableStateOf(sp.getBoolean("blockBar", true)) }
    var keep by remember { mutableStateOf(sp.getBoolean("keep", true)) }
    var inlineFinger by remember { mutableStateOf(sp.getBoolean("inlineFinger", true)) }
    val devSecure = remember { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure }
    var bioNote by remember { mutableStateOf("") }
    var pinSys by remember { mutableStateOf(sp.getBoolean("pinSys", false)) }
    val gray = Color.Gray
    Section("Layar kunci") {
        SwitchRow("Layar kunci Hiono", on) { on = it; sp.edit().putBoolean("lock", it).apply(); syncKeepService(ctx) }
        ActionRow("Izinkan tampil di atas aplikasi lain", if (Settings.canDrawOverlays(ctx)) "Sudah diizinkan" else "Belum diizinkan") {
            ctx.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")))
        }
        ActionRow("Buka Opsi pengembang", "Aktifkan: Jangan gunakan layar kunci") {
            ctx.open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
        ActionRow("Coba layar kunci", "Tampilkan sekarang") { lockShown = true }
        ActionRow("Tutorial", if (guide) "Ketuk untuk menutup" else "Cara memakai layar kunci") { guide = !guide }
        if (guide) Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("1. Jadikan Hiono sebagai launcher default, lalu ketuk Izinkan tampil di atas aplikasi lain.", color = gray, fontSize = 13.sp)
            Text("2. Buka Pengaturan HP, Pengaturan Tambahan, lalu ketuk Opsi pengembang.", color = gray, fontSize = 13.sp)
            Image(
                androidx.compose.ui.res.painterResource(R.drawable.tutor_1), "Langkah 1",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.FillWidth,
            )
            Text("3. Aktifkan sakelar Jangan gunakan layar kunci.", color = gray, fontSize = 13.sp)
            Image(
                androidx.compose.ui.res.painterResource(R.drawable.tutor_2), "Langkah 2",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)), contentScale = ContentScale.FillWidth,
            )
            Text("4. Kembali ke Hiono, pilih jenis kunci (sandi atau pola), lalu matikan dan nyalakan layar untuk mencoba.", color = gray, fontSize = 13.sp)
            Text("5. Untuk notifikasi, ketuk Izin akses notifikasi lalu aktifkan Hiono Launcher.", color = gray, fontSize = 13.sp)
            Text("6. Untuk mengubah tampilan (jam, warna, latar, karakter, animasi, kartu mengisi daya), tahan area kosong di layar kunci.", color = gray, fontSize = 13.sp)
            Text(
                "Catatan: ini bukan pengaman sistem. Sandi bisa dilewati lewat restart atau bilah notifikasi bila Kunci sistem mati. " +
                    "Jika lupa sandi, restart HP. Nama menu bisa berbeda di tiap HP.",
                color = gray, fontSize = 12.sp,
            )
        }
    }
    Section("Notifikasi di layar kunci") {
        SwitchRow("Tampilkan notifikasi", notif) { notif = it; sp.edit().putBoolean("notif", it).apply() }
        SwitchRow("Tampilkan isi pesan", notifBody) { notifBody = it; sp.edit().putBoolean("notifBody", it).apply() }
        ActionRow("Izin akses notifikasi", if (notifAccessOn(ctx)) "Sudah diizinkan" else "Belum diizinkan") {
            ctx.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        Text(
            "Isi pesan dimatikan secara bawaan karena layar ini bisa dilihat orang lain. Tanpa isi, hanya nama aplikasi yang tampil.",
            color = gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
    Section("Keamanan") {
        ChipsRow("Jenis kunci", listOf("Tanpa" to "none", "Sandi" to "pin", "Pola" to "pattern", "Sidik jari" to "finger"), kind) { want ->
            bioNote = ""
            when (want) {
                "none" -> if (kind == "finger") { sp.edit().putString("mode", "none").apply(); kind = "none" } else if (kind != "none") editor = "remove"
                "finger" -> if (!bioAvailable(ctx) && !devSecure) bioNote = "Belum ada sidik jari terdaftar di HP, atau HP tidak mendukung."
                    else askFinger(ctx, devSecure) { sp.edit().putString("mode", "finger").putBoolean("bio", false).apply(); kind = "finger"; bio = false }
                "pin" -> if (sp.getString("pin", null) != null) { sp.edit().putString("mode", "pin").apply(); kind = "pin" } else editor = "pin"
                else -> if (sp.getString("pattern", null) != null) { sp.edit().putString("mode", "pattern").apply(); kind = "pattern" } else editor = "pattern"
            }
        }
        ChipsRow("Panjang sandi", listOf("4 angka" to 4, "6 angka" to 6), len) { len = it; sp.edit().putInt("pinLen", it).apply() }
        ActionRow("Atur atau ganti sandi", "$len angka") { editor = "pin" }
        ActionRow("Atur atau ganti pola", "Minimal 4 titik") { editor = "pattern" }
        if (kind != "none") ActionRow("Hapus kunci", "Sandi dan pola dihapus") { editor = "remove" }
        if ((devSecure && kind != "none") || kind == "finger") Text(
            "Sidik jari harus sudah terdaftar di Pengaturan HP (Android mewajibkan PIN HP untuk itu). Hiono hanya memakainya untuk membuka layar kunci Hiono; layar kunci bawaan HP matikan lewat Opsi pengembang.",
            color = gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        SwitchRow("Sidik jari langsung di layar kunci", inlineFinger) { inlineFinger = it; sp.edit().putBoolean("inlineFinger", it).apply() }
        if (kind != "finger") SwitchRow("Buka dengan sidik jari", bio) { want ->
            bioNote = ""
            when {
                !want -> { bio = false; sp.edit().putBoolean("bio", false).apply() }
                kind == "none" -> bioNote = "Atur sandi atau pola dulu. Sidik jari hanya jalan pintas."
                !bioAvailable(ctx) -> bioNote = "Belum ada sidik jari terdaftar di HP, atau HP tidak mendukung."
                else -> askFinger(ctx) { bio = true; sp.edit().putBoolean("bio", true).apply() }
            }
        }
        if (bioNote.isNotEmpty()) Text(bioNote, color = Color(0xFFFF453A), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        SwitchRow("Blokir geser bilah notifikasi dan pengaturan cepat", blockBar) { blockBar = it; sp.edit().putBoolean("blockBar", it).apply() }
        SwitchRow("Jaga layar kunci tetap aktif", keep) { keep = it; sp.edit().putBoolean("keep", it).apply(); syncKeepService(ctx) }
        ActionRow("Layanan aksesibilitas Hiono", if (a11yOn(ctx)) "Aktif: bilah notifikasi ditutup otomatis" else "Belum aktif. Ketuk untuk mengaktifkan") {
            ctx.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        Text(
            "Alternatif blokir untuk Android 9 ke atas: saat layar kunci tampil, area bilah status ditutup lapisan sentuh, panel notifikasi/kontrol cepat dan Recent Apps langsung ditutup. Hanya melihat nama aplikasi yang sedang di depan, tidak membaca isi layar. Pada navigasi gestur Recent Apps bisa sempat tampil sesaat sebelum ditutup; penutup penuh hanya lewat Kunci sistem di bawah. Bila tombolnya abu-abu (Android 13+): Info aplikasi Hiono, menu titik tiga, Izinkan pengaturan terbatas.",
            color = gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        SwitchRow("Kunci sistem (sematkan layar)", pinSys) { pinSys = it; sp.edit().putBoolean("pinSys", it).apply() }
        ActionRow("Pengaturan keamanan HP", "Cari Penyematan layar, lalu aktifkan") { ctx.open(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
        Text(
            "Kunci sistem memblokir bilah notifikasi, tombol home, dan aplikasi terbaru selama layar kunci tampil, sehingga pengaturan tidak bisa dibuka. " +
                "Sistem akan meminta konfirmasi. Penyematan bisa dilepas dengan menahan tombol Kembali dan Terbaru (atau geser atas lalu tahan), jadi ini bukan pengaman penuh. " +
                "Salah 5 kali berturut-turut mengunci 30 detik, lalu makin lama sampai 15 menit. Cuplikan layar diblokir saat layar kunci tampil.",
            color = gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
    editor?.let { act ->
        CredentialEditor(sp, act, len) { editor = null; kind = mode(sp) }
    }
}

/** Menyalakan atau mematikan layanan latar yang menjaga proses Hiono tetap hidup (agar layar kunci tetap bekerja setelah recents dibersihkan). */
fun syncKeepService(ctx: Context) {
    val sp = prefsLock(ctx)
    val i = Intent(ctx, LockKeepService::class.java)
    runCatching {
        if (sp.getBoolean("lock", true) && sp.getBoolean("keep", true)) androidx.core.content.ContextCompat.startForegroundService(ctx, i)
        else ctx.stopService(i)
    }
}
