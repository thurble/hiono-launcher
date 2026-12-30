package com.hiono.launcher

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.gestures.detectDragGestures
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

private fun mode(sp: SharedPreferences): String =
    sp.getString("mode", null) ?: if (sp.getString("pin", null) != null) "pin" else "none"

/** Lima salah berturut-turut: tunggu 30 detik, lalu dua kali lipat tiap salah, maksimal 15 menit. */
private fun lockoutMs(fails: Int): Long =
    if (fails < 5) 0L else minOf(30_000L shl (fails - 5).coerceAtMost(5), 900_000L)

@Composable
private fun LockCover() {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
    BackHandler { }
    val activity = ctx as? android.app.Activity
    DisposableEffect(Unit) {
        val win = activity?.window
        // cuplikan layar dan pratinjau aplikasi terbaru diblokir selama layar kunci tampil
        win?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val bars = activity?.let { androidx.core.view.WindowCompat.getInsetsController(it.window, it.window.decorView) }
        val all = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        bars?.hide(all)
        onDispose { win?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE); bars?.show(all) }
    }
    val sp = remember { prefsLock(ctx) }
    val kind = remember { mode(sp) }
    val pinLen = remember { sp.getInt("pinLenSaved", 4) }
    var until by remember { mutableStateOf(sp.getLong("until", 0L)) }
    val remaining = ((until - now.time) / 1000L).coerceAtLeast(0L)
    var pad by remember { mutableStateOf(false) }
    val offset = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    suspend fun unlock() {
        enterTick++
        fade.animateTo(0f, tween(260))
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
    val id = Locale("id", "ID")
    val style = sp.getString("style", "kaca")
    val clockSize = sp.getInt("clockSize", 92)
    val pattern = if (sp.getBoolean("h24", true)) "HH:mm" else "h:mm"
    val tint = when (style) {
        "gelap" -> Color.Black.copy(.82f)
        "terang" -> Color.White.copy(.35f)
        else -> Color.Black.copy(.22f)
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }
            .background(if (pad) tint.copy(alpha = (tint.alpha + .3f).coerceAtMost(.9f)) else tint)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (offset.value < -200f) {
                                if (kind == "none") { offset.animateTo(-size.height.toFloat(), tween(280)); unlock() }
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
                Text(SimpleDateFormat(pattern, id).format(now), color = Color.White, fontSize = clockSize.sp, fontWeight = FontWeight.SemiBold)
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
            if (remaining > 0) LockoutNotice(remaining) { pad = false }
            else if (kind == "pattern") PatternPad("Gambar pola", onCancel = { pad = false }) {
                attempt(hash("pola:$it") == sp.getString("pattern", null))
            } else PinPad("Masukkan kode sandi", pinLen, onCancel = { pad = false }) {
                attempt(hash(it) == sp.getString("pin", null))
            }
        }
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
private fun GlassKey(onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) .9f else 1f, spring(stiffness = 500f), label = "key")
    Box(
        Modifier.size(76.dp).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape)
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
    var stage by remember { mutableStateOf(if (current == "none") "new" else "verify") }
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
    var on by remember { mutableStateOf(sp.getBoolean("lock", true)) }
    var kind by remember { mutableStateOf(mode(sp)) }
    var len by remember { mutableStateOf(sp.getInt("pinLen", 4)) }
    var editor by remember { mutableStateOf<String?>(null) }
    var guide by remember { mutableStateOf(false) }
    var style by remember { mutableStateOf(sp.getString("style", "kaca") ?: "kaca") }
    var clockSize by remember { mutableStateOf(sp.getInt("clockSize", 92)) }
    var h24 by remember { mutableStateOf(sp.getBoolean("h24", true)) }
    Section("Gaya layar kunci") {
        ChipsRow("Latar", listOf("Kaca" to "kaca", "Gelap" to "gelap", "Terang" to "terang"), style) {
            style = it; sp.edit().putString("style", it).apply()
        }
        SliderRow("Ukuran jam", clockSize.toFloat(), 56f..120f, { "${it.toInt()}" }) {
            clockSize = it.toInt(); sp.edit().putInt("clockSize", clockSize).apply()
        }
        SwitchRow("Jam 24 jam", h24) { h24 = it; sp.edit().putBoolean("h24", it).apply() }
    }
    Section("Keamanan") {
        ChipsRow("Jenis kunci", listOf("Tanpa" to "none", "Sandi" to "pin", "Pola" to "pattern"), kind) { want ->
            when (want) {
                "none" -> editor = "remove"
                "pin" -> if (sp.getString("pin", null) != null) { sp.edit().putString("mode", "pin").apply(); kind = "pin" } else editor = "pin"
                else -> if (sp.getString("pattern", null) != null) { sp.edit().putString("mode", "pattern").apply(); kind = "pattern" } else editor = "pattern"
            }
        }
        ChipsRow("Panjang sandi", listOf("4 angka" to 4, "6 angka" to 6), len) { len = it; sp.edit().putInt("pinLen", it).apply() }
        ActionRow("Atur atau ganti sandi", "$len angka") { editor = "pin" }
        ActionRow("Atur atau ganti pola", "Minimal 4 titik") { editor = "pattern" }
        if (kind != "none") ActionRow("Hapus kunci", "Sandi dan pola dihapus") { editor = "remove" }
        Text(
            "Salah 5 kali berturut-turut: layar terkunci 30 detik, lalu makin lama sampai 15 menit. Cuplikan layar diblokir saat layar kunci tampil.",
            color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
    Section("Layar kunci") {
        SwitchRow("Layar kunci Hiono", on) { on = it; sp.edit().putBoolean("lock", it).apply() }
        ActionRow("Izinkan tampil di atas aplikasi lain", if (Settings.canDrawOverlays(ctx)) "Sudah diizinkan" else "Belum diizinkan") {
            ctx.open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}")))
        }
        ActionRow("Buka Opsi pengembang", "Aktifkan: Jangan gunakan layar kunci") {
            ctx.open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        }
        ActionRow("Coba layar kunci", "Tampilkan sekarang") { lockShown = true }
        ActionRow("Tutorial", if (guide) "Ketuk untuk menutup" else "Cara memakai layar kunci") { guide = !guide }
        if (guide) Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val gray = Color.Gray
            Text("1. Jadikan Hiono sebagai launcher default, lalu ketuk Izinkan tampil di atas aplikasi lain.", color = gray, fontSize = 13.sp)
            Text("2. Buka Pengaturan HP, Pengaturan Tambahan, lalu ketuk Opsi pengembang.", color = gray, fontSize = 13.sp)
            Image(
                androidx.compose.ui.res.painterResource(R.drawable.tutor_1), "Langkah 1",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
            )
            Text("3. Aktifkan sakelar Jangan gunakan layar kunci.", color = gray, fontSize = 13.sp)
            Image(
                androidx.compose.ui.res.painterResource(R.drawable.tutor_2), "Langkah 2",
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)), contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
            )
            Text("4. Kembali ke Hiono, pilih jenis kunci (sandi atau pola), lalu matikan dan nyalakan layar untuk mencoba.", color = gray, fontSize = 13.sp)
            Text(
                "Catatan: ini bukan pengaman sistem. Sandi bisa dilewati lewat restart atau bilah notifikasi. " +
                    "Jika lupa sandi, restart HP. Nama menu bisa berbeda di tiap HP.",
                color = gray, fontSize = 12.sp,
            )
        }
    }
    editor?.let { act ->
        CredentialEditor(sp, act, len) { editor = null; kind = mode(sp) }
    }
}
