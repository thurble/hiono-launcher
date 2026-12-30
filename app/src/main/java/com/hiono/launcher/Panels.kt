package com.hiono.launcher

import android.app.usage.UsageStatsManager
import android.content.*
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Panel yang sedang terbuka: "", "control", atau "recent". */
var openPanel by mutableStateOf("")

/** true saat layar kunci Hiono sedang tampil. */
var lockShown by mutableStateOf(false)

private val glass = Color.White.copy(.18f)

private fun Context.open(vararg actions: String) {
    actions.any { a -> runCatching { startActivity(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
}

@Composable
fun SystemPanels(apps: List<AppInfo>) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences("panels", Context.MODE_PRIVATE) }
    var lockOn by remember { mutableStateOf(sp.getBoolean("lock", true)) }
    val keyguard = remember { ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                if (i?.action == Intent.ACTION_SCREEN_ON) {
                    if (keyguard.isKeyguardLocked) lockShown = false
                    return
                }
                openPanel = ""
                lockShown = sp.getBoolean("lock", true) && !keyguard.isDeviceSecure
                if (lockShown && Settings.canDrawOverlays(ctx)) runCatching {
                    ctx.startActivity(
                        Intent(ctx, MainActivity::class.java).addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP,
                        ),
                    )
                }
            }
        }
        ctx.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
        onDispose { ctx.unregisterReceiver(receiver) }
    }
    if (openPanel == "control") Sheet { ControlCenter(lockOn) { lockOn = it; sp.edit().putBoolean("lock", it).apply() } }
    if (openPanel == "recent") Sheet { Recents(apps) }
    if (lockShown) LockCover { lockShown = false }
}

@Composable
private fun Sheet(content: @Composable ColumnScope.() -> Unit) {
    BackHandler { openPanel = "" }
    Column(
        Modifier.fillMaxSize().background(Color.Black.copy(.72f))
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { openPanel = "" }
            .windowInsetsPadding(WindowInsets.systemBars).padding(20.dp),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
private fun Tile(icon: String, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val fg = if (active) Color.Black else Color.White
    Column(
        modifier.height(96.dp).clip(RoundedCornerShape(26.dp))
            .background(if (active) Color.White.copy(.92f) else glass)
            .border(1.dp, Color.White.copy(.28f), RoundedCornerShape(26.dp)).clickable { onClick() }.padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(HionoIcons.of(icon), null, tint = fg, modifier = Modifier.size(28.dp))
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ControlCenter(lockOn: Boolean, onLock: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val cam = remember { ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager }
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var torch by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val cb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) { torch = enabled }
        }
        cam.registerTorchCallback(cb, null)
        onDispose { cam.unregisterTorchCallback(cb) }
    }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat() }
    var volume by remember { mutableStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()) }
    val q = Build.VERSION.SDK_INT >= 29
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("wifi", "Wi-Fi", false, Modifier.weight(1f)) {
                ctx.open(if (q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS)
            }
            Tile("data", "Data seluler", false, Modifier.weight(1f)) {
                ctx.open(if (q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("bluetooth", "Bluetooth", false, Modifier.weight(1f)) { ctx.open(Settings.ACTION_BLUETOOTH_SETTINGS) }
            Tile("plane", "Mode pesawat", false, Modifier.weight(1f)) { ctx.open(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("torch", "Senter", torch, Modifier.weight(1f)) {
                runCatching {
                    val id = cam.cameraIdList.first {
                        cam.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    }
                    cam.setTorchMode(id, !torch)
                }
            }
            Tile("display", "Kecerahan", false, Modifier.weight(1f)) { ctx.open(Settings.ACTION_DISPLAY_SETTINGS) }
        }
        val secure = (ctx.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isDeviceSecure
        val lockText = if (secure) "Layar Hiono jeda: kunci sistem aktif" else if (lockOn) "Layar kunci Hiono aktif" else "Layar kunci Hiono mati"
        Tile("lock", lockText, lockOn && !secure, Modifier.fillMaxWidth()) { onLock(!lockOn) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val allowed = Settings.canDrawOverlays(ctx)
            Tile("display", if (allowed) "Izin tampil: aktif" else "Izinkan tampil", allowed, Modifier.weight(1f)) {
                openPanel = ""
                runCatching {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${ctx.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            Tile("lock", "Kunci bawaan", false, Modifier.weight(1f)) {
                openPanel = ""
                ctx.open(Settings.ACTION_SECURITY_SETTINGS)
            }
        }
        Row(
            Modifier.clip(RoundedCornerShape(26.dp)).background(glass).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(HionoIcons.of("volume"), "Volume", tint = Color.White, modifier = Modifier.size(26.dp))
            Slider(
                value = volume, valueRange = 0f..max,
                onValueChange = {
                    volume = it
                    runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it.toInt(), 0) }
                },
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = glass),
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

@Composable
private fun Recents(apps: List<AppInfo>) {
    val ctx = LocalContext.current
    val list by produceState<List<AppInfo>?>(null, apps) {
        val usage = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val byPkg = apps.associateBy { it.pkg }
        value = runCatching {
            usage.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 86_400_000L, now)
                .sortedByDescending { it.lastTimeUsed }.map { it.packageName }.distinct()
                .filter { it != ctx.packageName }.mapNotNull { byPkg[it] }.take(10)
        }.getOrDefault(emptyList())
    }
    Text("Terakhir dipakai", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(18.dp))
    if (list?.isEmpty() == true) {
        Text("Beri izin Akses penggunaan agar daftar ini terisi.", color = Color.White.copy(.8f), fontSize = 14.sp)
        TextButton({ openPanel = ""; ctx.open(Settings.ACTION_USAGE_ACCESS_SETTINGS) }) { Text("Buka izin", color = Color.White) }
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        items(list.orEmpty(), key = { it.key }) { app ->
            val icon by produceState(IconCache.peek(app.key), app.key) { if (value == null) value = IconCache.get(ctx.applicationContext, app) }
            Column(
                Modifier.size(190.dp, 300.dp).clip(RoundedCornerShape(30.dp)).background(glass)
                    .border(1.dp, Color.White.copy(.3f), RoundedCornerShape(30.dp))
                    .clickable { openPanel = ""; launchApp(ctx, app) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                icon?.let { Image(it, null, Modifier.size(84.dp).clip(RoundedCornerShape(20.dp))) }
                Spacer(Modifier.height(14.dp))
                Text(app.label, color = Color.White, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun LockCover(onOpen: () -> Unit) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(1000) } }
    BackHandler { }
    val activity = LocalContext.current as? android.app.Activity
    DisposableEffect(Unit) {
        val bars = activity?.let { androidx.core.view.WindowCompat.getInsetsController(it.window, it.window.decorView) }
        val all = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        bars?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(all)
        onDispose { bars?.show(all) }
    }
    val id = Locale("id", "ID")
    Column(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(.22f))
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(onDragStart = { dy = 0f }, onDragEnd = { if (dy < -120f) onOpen() }) { c, d -> c.consume(); dy += d }
            }
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
            .windowInsetsPadding(WindowInsets.systemBars).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        Text(SimpleDateFormat("EEEE, d MMMM", id).format(now), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Text(SimpleDateFormat("HH:mm", id).format(now), color = Color.White.copy(.92f), fontSize = 92.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        Box(Modifier.clip(RoundedCornerShape(24.dp)).background(glass).padding(horizontal = 24.dp, vertical = 12.dp)) {
            Text("Geser ke atas untuk membuka", color = Color.White, fontSize = 14.sp)
        }
    }
}
