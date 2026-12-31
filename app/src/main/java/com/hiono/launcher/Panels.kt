package com.hiono.launcher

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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.animation.core.spring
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
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.animation.core.LinearEasing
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
                when (i?.action) {
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                        if (!sp.getBoolean("lock", true)) return
                        // Mulai ulang sesi kunci saat layar bangun, termasuk setelah game/aplikasi.
                        lockEpoch++
                        lockAllowOther = false
                        lockShown = true
                        OwnerLock.bar(app, true)
                        handler.postDelayed({ launchFront(app); ensureFront(app, 1) }, 320)
                        return
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        lockEpoch++
                        lockAllowOther = false
                        lockShown = sp.getBoolean("lock", true)
                        if (lockShown) OwnerLock.bar(app, true)
                        if (lockShown) { launchFront(app); handler.postDelayed({ ensureFront(app, 1) }, 900) }
                    }
                }
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(
            app, r,
            IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) },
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

private fun copyWallpaperMediaAtomically(ctx: Context, uri: android.net.Uri, destination: File) {
    val temp = File(destination.parentFile, "${destination.name}.tmp")
    temp.delete()
    try {
        val input = ctx.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("File media tidak bisa dibuka")
        input.use { source ->
            temp.outputStream().buffered().use { target -> source.copyTo(target) }
        }
        if (!temp.exists() || temp.length() <= 0L) throw IllegalStateException("File media kosong")
        if (destination.exists() && !destination.delete()) throw IllegalStateException("Wallpaper lama tidak bisa diganti")
        if (!temp.renameTo(destination)) {
            temp.copyTo(destination, overwrite = true)
            temp.delete()
        }
    } catch (e: Exception) {
        temp.delete()
        throw e
    }
}

fun lockBgFile(ctx: Context) = File(ctx.filesDir, "lock_bg.jpg")
fun lockBgGif(ctx: Context) = File(ctx.filesDir, "lock_bg.gif")
fun lockBgVideo(ctx: Context) = File(ctx.filesDir, "lock_bg.mp4")
fun lockFgFile(ctx: Context) = File(ctx.filesDir, "lock_fg.png")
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

@Composable
private fun LockAtmosphere(style: String, swipeProgress: Float) {
    if (style == "off" || swipeProgress <= 0.01f) return
    val transition = rememberInfiniteTransition(label = "lockAtmosphere")
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5200, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "phase",
    )
    val secondary by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "secondary",
    )
    val transitionAlpha = (swipeProgress * 2.4f).coerceIn(0f, 1f) * (1f - swipeProgress * .55f)
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = transitionAlpha }) {
        when (style) {
            "water" -> {
                val cx = size.width * .5f
                val cy = size.height * .61f
                val base = minOf(size.width, size.height)
                val stroke = 1.15.dp.toPx()
                // Diffused light around the droplet impact point.
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White.copy(.11f), Color(0xFF8BDFFF).copy(.035f), Color.Transparent),
                        center = Offset(cx, cy), radius = base * .48f,
                    ),
                    radius = base * .48f,
                    center = Offset(cx, cy),
                )
                // Expanding rings with soft refracted highlights.
                for (i in 0..4) {
                    val p = (phase + i * .20f) % 1f
                    val radius = base * (.025f + p * .48f)
                    val alpha = (1f - p) * (1f - p) * .34f
                    drawCircle(
                        brush = Brush.sweepGradient(
                            0f to Color.White.copy(alpha * .12f),
                            .22f to Color.White.copy(alpha),
                            .48f to Color(0xFF9BE4FF).copy(alpha * .38f),
                            .72f to Color.White.copy(alpha * .08f),
                            1f to Color.White.copy(alpha * .12f),
                            center = Offset(cx, cy),
                        ),
                        radius = radius,
                        center = Offset(cx, cy),
                        style = Stroke(width = stroke * (1f + p * .45f)),
                    )
                    drawCircle(
                        color = Color(0xFFB8ECFF).copy(alpha * .20f),
                        radius = radius + stroke * 2.2f,
                        center = Offset(cx, cy),
                        style = Stroke(width = stroke * 2.8f),
                    )
                }
                // A tiny falling water bead, followed by a brief impact splash.
                val dropT = secondary
                val dropX = cx + base * .055f * kotlin.math.sin(dropT * 6.28318f)
                val dropY = cy - base * (.19f - .13f * dropT)
                val dropRadius = 2.2.dp.toPx() * (1f - dropT * .45f)
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color.White, Color(0xFFB9EFFF).copy(.72f), Color.Transparent),
                        center = Offset(dropX - dropRadius * .35f, dropY - dropRadius * .4f),
                        radius = dropRadius * 2.4f,
                    ),
                    radius = dropRadius * 2.4f,
                    center = Offset(dropX, dropY),
                )
                val splash = (1f - kotlin.math.abs(dropT - .92f) / .12f).coerceIn(0f, 1f)
                if (splash > 0f) {
                    drawOval(
                        color = Color.White.copy(.38f * splash),
                        topLeft = Offset(cx - base * .055f, cy - 2.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(base * .11f, 4.dp.toPx()),
                        style = Stroke(width = stroke),
                    )
                    for (side in listOf(-1f, 1f)) {
                        drawCircle(
                            color = Color.White.copy(.48f * splash),
                            radius = 1.4.dp.toPx(),
                            center = Offset(cx + side * base * .055f, cy - base * .025f),
                        )
                    }
                }
                // A moving specular glint follows the expanding wave.
                val angle = phase * 6.28318f
                val glintRadius = base * (.10f + phase * .34f)
                drawCircle(
                    Color.White.copy(.28f * (1f - phase)),
                    2.dp.toPx(),
                    Offset(cx + kotlin.math.cos(angle) * glintRadius, cy + kotlin.math.sin(angle) * glintRadius),
                )
            }
            "cloud" -> {
                val y = size.height * .24f
                for (i in 0..4) {
                    val x = ((phase * .28f + i * .23f) % 1.35f - .15f) * size.width
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White.copy(.13f), Color.White.copy(.035f), Color.Transparent),
                            center = Offset(x, y + (i % 2) * 38.dp.toPx()),
                            radius = 115.dp.toPx(),
                        ),
                        radius = 115.dp.toPx(),
                        center = Offset(x, y + (i % 2) * 38.dp.toPx()),
                    )
                }
            }
        }
    }
}

@Composable
private fun LockClock(now: Date, pattern: String, size: Int, style: String, color: Color, showDate: Boolean) {
    val id = Locale("id", "ID")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (showDate) Text(
            SimpleDateFormat("EEEE, d MMMM", id).format(now), color = color.copy(alpha = .92f),
            fontSize = 19.sp, fontWeight = FontWeight.Medium,
        )
        val glassFill = if (style == "ios") Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(listOf(color.copy(alpha = .98f), color.copy(alpha = .42f))), blendMode = BlendMode.SrcIn)
            } else Modifier
        Text(
            SimpleDateFormat(pattern, id).format(now), color = color, fontSize = size.sp,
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
    Column(Modifier.fillMaxWidth().heightIn(max = maxH).clipToBounds(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                detectDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (kotlin.math.abs(off.value) > w * .3f) {
                                off.animateTo(if (off.value > 0) w else -w, tween(180, easing = FastOutSlowInEasing))
                                onDismiss()
                            } else off.animateTo(0f, tween(220, easing = FastOutSlowInEasing))
                        }
                    },
                    onDragCancel = { scope.launch { off.animateTo(0f, tween(220)) } },
                ) { change, dragAmount ->
                    if (kotlin.math.abs(dragAmount.x) > kotlin.math.abs(dragAmount.y)) {
                        change.consume()
                        scope.launch { off.snapTo(off.value + dragAmount.x) }
                    }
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

@OptIn(ExperimentalFoundationApi::class)

@Composable
private fun LockTutorialCard() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF273B55), Color(0xFF111D30))))
            .border(1.dp, Color.White.copy(.16f), RoundedCornerShape(22.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Panduan layar kunci", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(width = 72.dp, height = 104.dp).clip(RoundedCornerShape(15.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF7097BD), Color(0xFF182B48))))
                    .border(1.dp, Color.White.copy(.55f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("09:41", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(7.dp))
                    Text("↑", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.weight(1f)) {
                Text("1. Tahan area kosong", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Editor akan muncul sebagai panel kaca.", color = Color.White.copy(.78f), fontSize = 11.sp)
                Text("2. Geser dan cubit jam", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Pindahkan posisi dan ubah ukuran dengan dua jari.", color = Color.White.copy(.78f), fontSize = 11.sp)
                Text("3. Pilih wallpaper lalu Simpan", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text("Untuk efek karakter menutupi jam, pilih gambar PNG transparan pada opsi “Karakter di depan jam”.", color = Color.White.copy(.72f), fontSize = 11.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LockCover() {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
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
    var bgVersion by remember { mutableIntStateOf(0) }
    val bg = remember(bgVersion) { lockBgFile(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    val bgGif = remember(bgVersion) { lockBgGif(ctx).takeIf { it.exists() } }
    val bgVideo = remember(bgVersion) { lockBgVideo(ctx).takeIf { it.exists() } }
    var editing by remember { mutableStateOf(false) }
    var clockX by remember { mutableFloatStateOf(sp.getFloat("clockX", 0f)) }
    var clockY by remember { mutableFloatStateOf(sp.getFloat("clockY", 0f)) }
    var clockScale by remember { mutableFloatStateOf(sp.getFloat("clockScale", 1f)) }
    var bgX by remember { mutableFloatStateOf(sp.getFloat("bgX", 0f)) }
    var bgY by remember { mutableFloatStateOf(sp.getFloat("bgY", 0f)) }
    var bgScale by remember { mutableFloatStateOf(sp.getFloat("bgScale", 1f)) }
    var motion by remember { mutableStateOf(sp.getString("lockMotion", "water") ?: "water") }
    val density = LocalDensity.current.density
    val editScope = rememberCoroutineScope()
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) editScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val type = ctx.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
                val name = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "" }.orEmpty()
                }.getOrDefault("").lowercase(Locale.ROOT)
                val video = type.startsWith("video/") || name.endsWith(".mp4") || name.endsWith(".webm") ||
                    name.endsWith(".mkv") || name.endsWith(".3gp") || name.endsWith(".mov")
                val gif = type == "image/gif" || name.endsWith(".gif")
                val target = when {
                    video -> lockBgVideo(ctx)
                    gif -> lockBgGif(ctx)
                    else -> lockBgFile(ctx)
                }
                if (video || gif) copyWallpaperMediaAtomically(ctx, uri, target)
                else savePhotoJpeg(ctx, uri, target, 1600)
                // Hapus format lama hanya setelah file baru berhasil disalin dan siap dipakai.
                listOf(lockBgFile(ctx), lockBgGif(ctx), lockBgVideo(ctx)).filter { it != target }.forEach { it.delete() }
            }.onSuccess {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { bgVersion++ }
            }.onFailure { error ->
                android.util.Log.e("HionoWallpaper", "Gagal memasang wallpaper", error)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    android.widget.Toast.makeText(ctx, "Wallpaper gagal dipasang. Coba file lain.", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    val characterPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) editScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            savePhotoPng(ctx, uri, lockFgFile(ctx), 1600)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { bgVersion++ }
        }
    }
    val fg = remember(bgVersion) { lockFgFile(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() } }
    var fgScale by remember { mutableFloatStateOf(sp.getInt("fgScale", 100) / 100f) }
    var fgX by remember { mutableFloatStateOf(sp.getFloat("fgX", 0f)) }
    var fgY by remember { mutableFloatStateOf(sp.getInt("fgY", 0).toFloat()) }
    val owner = remember { OwnerLock.isOwner(ctx) }
    var unlocking by remember { mutableStateOf(false) }
    val bars = activity?.let { androidx.core.view.WindowCompat.getInsetsController(it.window, it.window.decorView) }
    val all = androidx.core.view.WindowInsetsCompat.Type.systemBars()
    DisposableEffect(Unit) {
        val win = activity?.window
        // cuplikan layar dan pratinjau aplikasi terbaru diblokir selama layar kunci tampil
        win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        bars?.hide(all)
        onDispose {
            win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            bars?.show(all)
            lockReveal = 0f
            if (owner) activity?.let { OwnerLock.leave(it) }
            runCatching { activity?.stopLockTask() }
        }
    }
    // sematkan layar: memblokir bilah notifikasi, tombol home dan aplikasi terbaru
    // minta sematkan layar SEKALI per sesi layar kunci (tidak berulang tiap activity dimulai ulang)
    var pinTried by remember { mutableStateOf(false) }
    LaunchedEffect(enterTick) {
        if (owner && !unlocking) activity?.let { OwnerLock.enter(it) }
        else if (pinSys && !unlocking && !pinTried) {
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
    val scope = rememberCoroutineScope()
    val padVisible by remember { derivedStateOf { kind != "none" && prog.value > 0.01f } }
    val homeVisible by remember { derivedStateOf { prog.value < 0.99f } }
    if (sp.getBoolean("blockBar", true)) LockGuard()
    fun cancelPad() { scope.launch { prog.animateTo(0f, tween(240, easing = FastOutSlowInEasing)); pad = false } }
    suspend fun unlock() {
        unlocking = true
        bars?.show(all)
        enterTick++
        if (kind != "none") fade.animateTo(0f, tween(240))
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
    LaunchedEffect(pad) { if (pad && bioOn && remaining == 0L) { delay(260); askFinger(ctx, useDevice) { attempt(true) } } }
    fun shortcut(i: Intent) { runCatching { activity?.stopLockTask() }; pinTried = false; lockAllowOther = true; ctx.open(i) }
    LaunchedEffect(Unit) { snapshotFlow { if (kind == "none") prog.value else 1f - fade.value }.collect { lockReveal = it } }
    val style = sp.getString("style", "kaca")
    val clockStyle = sp.getString("clockStyle", "ios") ?: "ios"
    val clockColor = lockColor(sp.getString("clockColor", "putih"))
    val clockPos = sp.getString("clockPos", "atas")
    val clockSize = sp.getInt("clockSize", 92)
    val showDate = sp.getBoolean("showDate", true)
    val shortcuts = sp.getBoolean("shortcuts", true)
    val notifOn = sp.getBoolean("notif", true) && notifAccessOn(ctx)
    val notifBody = sp.getBoolean("notifBody", false)
    val pattern = if (sp.getBoolean("h24", true)) "HH:mm" else "h:mm"
    val tintBase = when (style) {
        "gelap" -> Color.Black.copy(.82f)
        "terang" -> Color.White.copy(.35f)
        else -> Color.Black.copy(.22f)
    }
    Box(
        Modifier.fillMaxSize()
            .pointerInput(editing) {
                if (editing) return@pointerInput
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragCancel = { scope.launch { if (!pad) prog.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) } },
                    onDragEnd = {
                        scope.launch {
                            if (pad) return@launch
                            if (prog.value > .3f) {
                                if (kind == "none") { bars?.show(all); prog.animateTo(1f, tween(280, easing = FastOutSlowInEasing)); unlock() }
                                else { pad = true; prog.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
                            } else prog.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
                        }
                    },
                ) { c, d ->
                    c.consume()
                    if (!pad) {
                        dy = (dy + d).coerceAtMost(0f)
                        val dist = size.height * .35f
                        scope.launch { prog.snapTo((-dy / dist).coerceIn(0f, 1f)) }
                    }
                }
            }
            .graphicsLayer {
                alpha = fade.value * (if (kind == "none") 1f - prog.value else 1f)
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = { editing = true },
            ),
    ) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    scaleX = bgScale
                    scaleY = bgScale
                    translationX = bgX * density
                    translationY = bgY * density
                }
                .pointerInput(editing) {
                    if (editing) detectTransformGestures { _, pan, zoom, _ ->
                        bgX = (bgX + pan.x / density).coerceIn(-700f, 700f)
                        bgY = (bgY + pan.y / density).coerceIn(-1100f, 1100f)
                        bgScale = (bgScale * zoom).coerceIn(1f, 4f)
                    }
                },
        ) {
            if (bgVideo != null) LockVideo(bgVideo, Modifier.fillMaxSize())
            else if (bgGif != null) LockGif(bgGif, Modifier.fillMaxSize())
            else if (bg != null) Image(bg, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(tintBase))
        LockAtmosphere(motion, if (kind == "none") prog.value else 0f)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { LockChargingPanel() }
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
                    if (clockPos == "tengah") Spacer(Modifier.weight(.45f)) else Spacer(Modifier.height(64.dp))
                    Box(Modifier.graphicsLayer {
                        translationX = clockX * density
                        translationY = clockY * density
                        scaleX = clockScale; scaleY = clockScale
                    }) { LockClock(now, pattern, clockSize, clockStyle, clockColor, showDate) }
                }
            }
            Image(
                fg, null,
                Modifier.fillMaxSize()
                    .pointerInput(editing) {
                        if (editing) detectTransformGestures { _, pan, zoom, _ ->
                            fgX = (fgX + pan.x / density).coerceIn(-220f, 220f)
                            fgY = (fgY + pan.y / density).coerceIn(-420f, 420f)
                            fgScale = (fgScale * zoom).coerceIn(.35f, 2.8f)
                        }
                    }
                    .graphicsLayer {
                        scaleX = fgScale; scaleY = fgScale
                        translationX = fgX * density
                        translationY = fgY * density
                        if (kind != "none") alpha = (1f - prog.value * 1.5f).coerceIn(0f, 1f)
                    },
                contentScale = ContentScale.Crop,
            )
        }
        Box(Modifier.fillMaxSize().padding(24.dp)) {
            if (homeVisible) Column(
                Modifier.fillMaxSize().graphicsLayer {
                    translationY = -prog.value * size.height * .08f
                    if (kind != "none") alpha = (1f - prog.value * 1.5f).coerceIn(0f, 1f)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (clockPos == "tengah") Spacer(Modifier.weight(.45f)) else Spacer(Modifier.height(64.dp))
                Box(
                    Modifier.graphicsLayer {
                        alpha = if (fg != null) 0f else 1f
                        translationX = clockX * density
                        translationY = clockY * density
                        scaleX = clockScale; scaleY = clockScale
                    }.pointerInput(editing) {
                        if (editing) detectTransformGestures { _, pan, zoom, _ ->
                            clockX = (clockX + pan.x / density).coerceIn(-180f, 180f)
                            clockY = (clockY + pan.y / density).coerceIn(-420f, 420f)
                            clockScale = (clockScale * zoom).coerceIn(.55f, 1.8f)
                        }
                    },
                ) { LockClock(now, pattern, clockSize, clockStyle, clockColor, showDate) }
                if (notifOn && lockNotifs.isNotEmpty()) {
                    Spacer(Modifier.height(22.dp))
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) { NotifCards(lockNotifs, notifBody, maxHeight) }
                    Spacer(Modifier.height(12.dp))
                } else Spacer(Modifier.weight(1f))
                if (shortcuts && !editing) Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    GlassKey({ shortcut(Intent(Intent.ACTION_DIAL)) }, 54.dp) {
                        Icon(HionoIcons.of("phone"), "Telepon", tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                    GlassKey({ shortcut(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }, 54.dp) {
                        Icon(HionoIcons.of("camera"), "Kamera", tint = Color.White, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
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
        AnimatedVisibility(
            visible = editing,
            enter = fadeIn(tween(220)) + scaleIn(initialScale = .96f, animationSpec = tween(280, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = .97f, animationSpec = tween(160)),
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 24.dp)
                        .clip(RoundedCornerShape(30.dp))
                        .background(Brush.linearGradient(listOf(Color.White.copy(.28f), Color.White.copy(.12f), Color(0xFF8EA6C8).copy(.18f))))
                        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.62f), Color.White.copy(.12f))), RoundedCornerShape(30.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Personalisasi", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("Layar kunci", color = Color.White.copy(.78f), fontSize = 12.sp)
                        }
                    }
                    Text("Geser satu jari untuk memindahkan jam, cubit dua jari untuk mengubah ukuran.", color = Color.White.copy(.88f), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassKey({ wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, 44.dp) {
                            Icon(HionoIcons.of("display"), "Wallpaper", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        GlassKey({
                            characterPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }, 44.dp) {
                            Icon(HionoIcons.of("image"), "Pilih karakter PNG", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        if (fg != null) GlassKey({
                            lockFgFile(ctx).delete()
                            fgX = 0f; fgY = 0f; fgScale = 1f; bgVersion++
                            sp.edit().remove("fgX").remove("fgY").remove("fgScale").apply()
                        }, 44.dp) {
                            Icon(HionoIcons.of("trash"), "Hapus karakter", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        GlassKey({
                            clockX = 0f; clockY = 0f; clockScale = 1f
                            bgX = 0f; bgY = 0f; bgScale = 1f
                            sp.edit().remove("clockX").remove("clockY").remove("clockScale")
                                .remove("bgX").remove("bgY").remove("bgScale").apply()
                        }, 44.dp) {
                            Icon(HionoIcons.of("resize"), "Reset posisi", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        GlassKey({
                            sp.edit().putFloat("clockX", clockX).putFloat("clockY", clockY)
                                .putFloat("clockScale", clockScale)
                                .putFloat("bgX", bgX).putFloat("bgY", bgY).putFloat("bgScale", bgScale)
                                .putFloat("fgX", fgX).putInt("fgY", fgY.roundToInt())
                                .putInt("fgScale", (fgScale * 100).roundToInt())
                                .putString("lockMotion", motion).apply()
                            editing = false
                        }, 44.dp) {
                            Icon(HionoIcons.of("check"), "Simpan", tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("water" to "Gelombang", "cloud" to "Awan", "off" to "Mati").forEach { (key, label) ->
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                    .background(if (motion == key) Color.White.copy(.28f) else Color.White.copy(.10f))
                                    .clickable { motion = key }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(label, color = Color.White, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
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
    var style by remember { mutableStateOf(sp.getString("style", "kaca") ?: "kaca") }
    var clockStyle by remember { mutableStateOf(sp.getString("clockStyle", "ios") ?: "ios") }
    var clockColor by remember { mutableStateOf(sp.getString("clockColor", "putih") ?: "putih") }
    var h24 by remember { mutableStateOf(sp.getBoolean("h24", true)) }
    var showDate by remember { mutableStateOf(sp.getBoolean("showDate", true)) }
    var shortcuts by remember { mutableStateOf(sp.getBoolean("shortcuts", true)) }
    var notif by remember { mutableStateOf(sp.getBoolean("notif", true)) }
    var notifBody by remember { mutableStateOf(sp.getBoolean("notifBody", false)) }
    var bio by remember { mutableStateOf(sp.getBoolean("bio", false)) }
    var blockBar by remember { mutableStateOf(sp.getBoolean("blockBar", true)) }
    var keep by remember { mutableStateOf(sp.getBoolean("keep", true)) }
    val devSecure = remember { (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure }
    var bioNote by remember { mutableStateOf("") }
    var pinSys by remember { mutableStateOf(sp.getBoolean("pinSys", false)) }
    var bgVer by remember { mutableStateOf(0) }
    val hasFg = remember(bgVer) { lockFgFile(ctx).exists() }
    var ownerOn by remember { mutableStateOf(OwnerLock.isOwner(ctx)) }
    val gray = Color.Gray
    Section("Tampilan layar kunci") {
        ChipsRow("Latar", listOf("Kaca" to "kaca", "Gelap" to "gelap", "Terang" to "terang"), style) {
            style = it; sp.edit().putString("style", it).apply()
        }
        Text("Tekan lama area kosong pada layar kunci untuk mengganti wallpaper, menggeser jam, dan mengubah ukurannya dengan dua jari.", color = gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        ChipsRow("Gaya jam", listOf("iOS kaca" to "ios", "Tipis" to "tipis", "Tebal" to "tebal"), clockStyle) {
            clockStyle = it; sp.edit().putString("clockStyle", it).apply()
        }
        ChipsRow("Warna jam", listOf("Putih" to "putih", "Kuning" to "kuning", "Biru" to "biru", "Pink" to "pink", "Hijau" to "hijau"), clockColor) {
            clockColor = it; sp.edit().putString("clockColor", it).apply()
        }
        SwitchRow("Jam 24 jam", h24) { h24 = it; sp.edit().putBoolean("h24", it).apply() }
        SwitchRow("Tampilkan tanggal", showDate) { showDate = it; sp.edit().putBoolean("showDate", it).apply() }
        SwitchRow("Tombol telepon dan kamera", shortcuts) { shortcuts = it; sp.edit().putBoolean("shortcuts", it).apply() }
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
        if (ownerOn) ActionRow("Mode pemilik perangkat", "Aktif: bilah status dan Recent Apps diblokir penuh saat layar kunci. Ketuk untuk melepas") {
            OwnerLock.release(ctx); ownerOn = false
        } else androidx.compose.foundation.text.selection.SelectionContainer {
            Text(
                "Blokir penuh (opsional): jalankan satu kali dari Termux atau PC, setelah menghapus sementara akun Google/Mi dari HP:\nadb shell dpm set-device-owner ${ctx.packageName}/.HionoAdmin\nBisa dilepas lewat menu ini. Tanpa ini, blokir hanya terbaik-usaha lewat layanan aksesibilitas.",
                color = gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
        ActionRow("Layanan aksesibilitas Hiono", if (a11yOn(ctx)) "Aktif: bilah notifikasi ditutup otomatis" else "Belum aktif. Ketuk untuk mengaktifkan") {
            ctx.open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        Text(
            "Saat layar kunci tampil, Accessibility mencoba menutup panel notifikasi/Pengaturan Cepat dan mengembalikan layar dari Recent Apps (Android 9+). Hasil bergantung pada versi Android dan ROM; pemblokiran penuh tetap memerlukan Mode pemilik perangkat atau sematkan layar. Hiono tidak membaca isi layar. Bila tombolnya abu-abu (Android 13+): Info aplikasi Hiono, menu titik tiga, Izinkan pengaturan terbatas.",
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
    Section("Layar kunci") {
        SwitchRow("Layar kunci Hiono", on) { on = it; sp.edit().putBoolean("lock", it).apply(); syncKeepService(ctx) }
        ActionRow("Izinkan tampil di atas aplikasi lain", if (Settings.canDrawOverlays(ctx)) "Sudah diizinkan" else "Belum diizinkan") {
            ctx.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")))
        }
        ActionRow("Coba layar kunci", "Tampilkan sekarang") { lockShown = true }
        Text("Tahan area kosong pada layar kunci untuk membuka editor langsung. Geser jam dengan satu jari, cubit dengan dua jari untuk mengatur ukuran, lalu pilih wallpaper dan animasi.", color = gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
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
