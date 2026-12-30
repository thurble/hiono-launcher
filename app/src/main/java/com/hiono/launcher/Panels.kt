package com.hiono.launcher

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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** true saat layar kunci Hiono sedang tampil. */
var lockShown by mutableStateOf(false)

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
    val ctx = LocalContext.current
    val keyguard = remember { ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i?.action == Intent.ACTION_SCREEN_ON) {
                    if (keyguard.isKeyguardLocked) lockShown = false
                    return
                }
                lockShown = prefsLock(ctx).getBoolean("lock", true) && !keyguard.isDeviceSecure
                if (lockShown && Settings.canDrawOverlays(ctx)) ctx.open(
                    Intent(ctx, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
        ctx.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
        onDispose { ctx.unregisterReceiver(receiver) }
    }
    if (lockShown) LockCover()
}

@Composable
private fun LockCover() {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
    BackHandler { }
    val activity = ctx as? android.app.Activity
    DisposableEffect(Unit) {
        val bars = activity?.let { androidx.core.view.WindowCompat.getInsetsController(it.window, it.window.decorView) }
        val all = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        bars?.hide(all)
        onDispose { bars?.show(all) }
    }
    val pin = remember { prefsLock(ctx).getString("pin", null) }
    var pad by remember { mutableStateOf(false) }
    val offset = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    suspend fun unlock() {
        enterTick++
        fade.animateTo(0f, tween(260))
        lockShown = false
    }
    val id = Locale("id", "ID")
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }
            .background(Color.Black.copy(if (pad) .6f else .22f))
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (offset.value < -200f) {
                                if (pin == null) { offset.animateTo(-size.height.toFloat(), tween(280)); unlock() }
                                else { pad = true; offset.snapTo(0f) }
                            } else offset.animateTo(0f)
                        }
                    },
                ) { c, d -> c.consume(); if (!pad) scope.launch { offset.snapTo((offset.value + d).coerceAtMost(0f)) } }
            }
            .clickable(remember { MutableInteractionSource() }, null) {}
            .padding(24.dp),
    ) {
        AnimatedVisibility(!pad, enter = fadeIn(), exit = fadeOut()) {
            Column(
                Modifier.fillMaxSize().graphicsLayer { translationY = offset.value },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(72.dp))
                Text(SimpleDateFormat("EEEE, d MMMM", id).format(now), color = Color.White, fontSize = 18.sp)
                Text(SimpleDateFormat("HH:mm", id).format(now), color = Color.White, fontSize = 92.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("Geser ke atas untuk membuka", color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(24.dp)).background(glass).padding(horizontal = 24.dp, vertical = 12.dp))
                Spacer(Modifier.height(16.dp))
            }
        }
        AnimatedVisibility(
            pad, Modifier.align(Alignment.Center),
            enter = fadeIn(tween(220)) + slideInVertically(tween(280)) { it / 4 }, exit = fadeOut(),
        ) {
            PinPad("Masukkan kode sandi", onCancel = { pad = false }) { typed ->
                (hash(typed) == pin).also { ok -> if (ok) scope.launch { unlock() } }
            }
        }
    }
}

/** Papan sandi 4 angka. onDone mengembalikan false bila salah. */
@Composable
private fun PinPad(title: String, onCancel: () -> Unit, onDone: (String) -> Boolean) {
    var typed by remember { mutableStateOf("") }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun press(d: String) {
        if (typed.length >= 4) return
        typed += d
        if (typed.length == 4) scope.launch {
            delay(120)
            val ok = onDone(typed)
            typed = ""
            if (!ok) for (x in listOf(30f, -26f, 18f, -10f, 0f)) shake.animateTo(x, tween(55))
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Row(
            Modifier.padding(vertical = 22.dp).graphicsLayer { translationX = shake.value },
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            repeat(4) {
                Box(Modifier.size(13.dp).clip(CircleShape).border(1.5.dp, Color.White, CircleShape)
                    .background(if (it < typed.length) Color.White else Color.Transparent))
            }
        }
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("0")).forEach { row ->
            Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                row.forEach { n ->
                    Box(
                        Modifier.size(74.dp).clip(CircleShape).background(glass)
                            .border(1.dp, Color.White.copy(.25f), CircleShape).clickable { press(n) },
                        contentAlignment = Alignment.Center,
                    ) { Text(n, color = Color.White, fontSize = 30.sp) }
                }
            }
        }
        Row(Modifier.width(266.dp).padding(top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Batal", color = Color.White, fontSize = 15.sp, modifier = Modifier.clickable { onCancel() }.padding(8.dp))
            Text("Hapus", color = Color.White, fontSize = 15.sp, modifier = Modifier.clickable { typed = typed.dropLast(1) }.padding(8.dp))
        }
    }
}

@Composable
fun LockSettings() {
    val ctx = LocalContext.current
    val sp = remember { prefsLock(ctx) }
    var on by remember { mutableStateOf(sp.getBoolean("lock", true)) }
    var pin by remember { mutableStateOf(sp.getString("pin", null)) }
    var editing by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf<String?>(null) }
    var guide by remember { mutableStateOf(false) }
    Section("Layar kunci") {
        SwitchRow("Layar kunci Hiono", on) { on = it; sp.edit().putBoolean("lock", it).apply() }
        ActionRow(if (pin == null) "Atur kode sandi" else "Hapus kode sandi", "Sandi 4 angka") { first = null; editing = true }
        ActionRow("Izinkan tampil di atas aplikasi lain", if (Settings.canDrawOverlays(ctx)) "Sudah diizinkan" else "Belum diizinkan") {
            ctx.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")))
        }
        ActionRow("Buka Opsi pengembang", "Aktifkan: Jangan gunakan layar kunci") {
            ctx.open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
        ActionRow("Coba layar kunci", "Tampilkan sekarang") { lockShown = true }
        ActionRow("Tutorial", if (guide) "Ketuk untuk menutup" else "Cara memakai layar kunci") { guide = !guide }
        if (guide) Text(
            "1. Jadikan Hiono sebagai launcher default.\n" +
                "2. Izinkan tampil di atas aplikasi lain.\n" +
                "3. Buka Pengaturan, Pengaturan Tambahan, Opsi pengembang, lalu aktifkan Jangan gunakan layar kunci.\n" +
                "4. Atur kode sandi, lalu matikan dan nyalakan layar.\n\n" +
                "Catatan: ini bukan pengaman sistem. Sandi bisa dilewati lewat restart, bilah notifikasi, atau tombol aplikasi terbaru. " +
                "Jika lupa sandi, restart HP.",
            color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(16.dp),
        )
    }
    if (editing) Dialog({ editing = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xF20A0D14)), contentAlignment = Alignment.Center) {
            val title = if (pin != null) "Masukkan sandi lama" else if (first == null) "Buat kode sandi" else "Ulangi kode sandi"
            PinPad(title, onCancel = { editing = false }) { typed ->
                when {
                    pin != null -> (hash(typed) == pin).also { if (it) { sp.edit().remove("pin").apply(); pin = null; editing = false } }
                    first == null -> { first = typed; true }
                    typed == first -> { pin = hash(typed); sp.edit().putString("pin", pin).apply(); editing = false; true }
                    else -> { first = null; false }
                }
            }
        }
    }
}
