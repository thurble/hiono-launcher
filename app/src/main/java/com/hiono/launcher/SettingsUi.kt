package com.hiono.launcher

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val Palette = listOf(
    0xFFFFFFFFL, 0xFF000000L, 0xFF8E8E93L, 0xFFFF453AL, 0xFFFF9F0AL, 0xFFFFD60AL,
    0xFF30D158L, 0xFF30B0C7L, 0xFF0A84FFL, 0xFFBF5AF2L, 0xFFFF2D55L, 0xFF1C1C1EL,
)

@Composable
fun SettingsScreen(
    cfg: Cfg, tick: Int, onCfg: (Cfg) -> Unit, onBgPicked: () -> Unit, onClearBg: () -> Unit,
    onResetOrder: () -> Unit, onResetDock: () -> Unit,
    hidden: List<AppInfo>, onUnhide: (AppInfo) -> Unit, onFontPicked: () -> Unit, onClearFont: () -> Unit,
    onClose: () -> Unit, onRecentApps: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { saveClockBg(ctx, uri) }
                if (ok) onBgPicked()
            }
        }
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { saveFont(ctx, uri) }
                if (ok) onFontPicked()
            }
        }
    }
    var defTick by remember { mutableIntStateOf(0) }
    val roleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { defTick++ }
    val isDef = remember(tick, defTick) { isDefaultLauncher(ctx) }
    val hasFont = remember(cfg.font, tick, defTick) { fontFile(ctx).exists() }
    val hasBg = remember(cfg.clockStyle, tick, defTick) { clockBgFile(ctx).exists() }

    Box(
        Modifier.fillMaxSize().liquidScrim(0.12f)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Pengaturan", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                    Text("Hiono Launcher · by devnsepele", color = Color.White.copy(.65f), fontSize = 12.sp)
                }
                Box(
                    Modifier.height(36.dp).popupGlass(RoundedCornerShape(18.dp), 0.6f).clickable { onClose() }
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Selesai", color = Color.White, fontSize = 14.sp) }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Section("Launcher default") {
                    ActionRow(
                        "Atur sebagai launcher default",
                        if (isDef) "Hiono sudah jadi launcher default" else "Belum default. Ketuk untuk mengatur",
                    ) {
                        val ri = defaultLauncherRoleIntent(ctx)
                        if (ri != null) roleLauncher.launch(ri) else openDefaultLauncherSettings(ctx)
                    }
                }
                Section("Layar utama") {
                    Text(
                        "Tahan area kosong di layar utama untuk mode edit: tambah widget atau folder, geser, ubah ukuran, " +
                            "dan hapus widget (termasuk jam bawaan). Tahan ikon untuk menu: sembunyikan, folder, dock.",
                        color = Color.White.copy(.6f), fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                Section("Jam dan banner") {
                    SwitchRow("Tampilkan jam & banner", cfg.showClock) { onCfg(cfg.copy(showClock = it)) }
                    ChipsRow(
                        "Latar jam",
                        listOf("Kaca" to "glass", "Warna" to "color", "Banner" to "image", "Tanpa" to "none"),
                        cfg.clockStyle,
                    ) { onCfg(cfg.copy(clockStyle = it)) }
                    if (cfg.clockStyle == "color") {
                        ColorRow("Warna latar", cfg.clockColor) { onCfg(cfg.copy(clockColor = it)) }
                        SliderRow("Transparansi latar", cfg.clockAlpha * 100f, 5f..100f, { "${it.roundToInt()}%" }) {
                            onCfg(cfg.copy(clockAlpha = it / 100f))
                        }
                    }
                    if (cfg.clockStyle == "image") {
                        ActionRow(
                            "Pilih gambar banner",
                            if (hasBg) "Ganti gambar dari galeri" else "Ambil dari galeri",
                        ) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        if (hasBg) ActionRow("Hapus gambar banner", "Kembali ke latar kaca") { onClearBg() }
                        SliderRow("Gelapkan gambar", cfg.clockDim * 100f, 0f..70f, { "${it.roundToInt()}%" }) {
                            onCfg(cfg.copy(clockDim = it / 100f))
                        }
                    }
                    SliderRow("Tinggi banner", cfg.clockHeight.toFloat(), 110f..260f, { "${it.roundToInt()}" }) {
                        onCfg(cfg.copy(clockHeight = it.roundToInt()))
                    }
                    SliderRow("Sudut membulat", cfg.clockRadius.toFloat(), 0f..48f, { "${it.roundToInt()}" }) {
                        onCfg(cfg.copy(clockRadius = it.roundToInt()))
                    }
                    ColorRow("Warna teks jam", cfg.clockTextColor) { onCfg(cfg.copy(clockTextColor = it)) }
                    SliderRow("Ukuran jam", cfg.clockSize.toFloat(), 36f..96f, { "${it.roundToInt()}" }) {
                        onCfg(cfg.copy(clockSize = it.roundToInt()))
                    }
                    ChipsRow(
                        "Rata teks", listOf("Kiri" to "start", "Tengah" to "center", "Kanan" to "end"), cfg.clockAlign,
                    ) { onCfg(cfg.copy(clockAlign = it)) }
                    ChipsRow(
                        "Posisi teks", listOf("Atas" to "top", "Tengah" to "center", "Bawah" to "bottom"),
                        cfg.clockVAlign,
                    ) { onCfg(cfg.copy(clockVAlign = it)) }
                    SwitchRow("Tampilkan tanggal", cfg.showDate) { onCfg(cfg.copy(showDate = it)) }
                    SwitchRow("Format 24 jam", cfg.clock24) { onCfg(cfg.copy(clock24 = it)) }
                }
                Section("Grid aplikasi") {
                    ChipsRow("Kolom", listOf(3, 4, 5, 6).map { "$it" to it }, cfg.cols) { onCfg(cfg.copy(cols = it)) }
                    ChipsRow("Baris per halaman", listOf(4, 5, 6, 7).map { "$it" to it }, cfg.rows) {
                        onCfg(cfg.copy(rows = it))
                    }
                    SliderRow("Ukuran ikon", cfg.iconSize.toFloat(), 44f..72f, { "${it.roundToInt()}" }) {
                        onCfg(cfg.copy(iconSize = it.roundToInt()))
                    }
                    ChipsRow(
                        "Bentuk ikon",
                        listOf("iOS" to "squircle", "Membulat" to "rounded", "Lingkaran" to "circle", "Kotak" to "square"),
                        cfg.iconShape,
                    ) { onCfg(cfg.copy(iconShape = it)) }
                    SwitchRow("Tampilkan nama aplikasi", cfg.showLabel) { onCfg(cfg.copy(showLabel = it)) }
                }
                Section("Teks") {
                    ChipsRow(
                        "Font",
                        listOf("iOS" to "ios", "Sistem" to "system", "Serif" to "serif", "Mono" to "mono", "Sempit" to "condensed"),
                        if (cfg.font == "custom") "" else cfg.font,
                    ) { onCfg(cfg.copy(font = it)) }
                    ActionRow(
                        "Font kustom",
                        if (cfg.font == "custom") "Sedang dipakai. Ketuk untuk mengganti (.ttf / .otf)" else "Pilih berkas font .ttf / .otf (mis. SF Pro)",
                    ) { fontPicker.launch(arrayOf("*/*")) }
                    if (hasFont) ActionRow("Hapus font kustom", "Kembali ke font iOS") { onClearFont() }
                    SliderRow("Ukuran nama aplikasi", cfg.labelSize.toFloat(), 9f..15f, { "${it.roundToInt()}" }) {
                        onCfg(cfg.copy(labelSize = it.roundToInt()))
                    }
                    ColorRow("Warna nama aplikasi", cfg.labelColor) { onCfg(cfg.copy(labelColor = it)) }
                    SwitchRow("Nama aplikasi tebal", cfg.labelBold) { onCfg(cfg.copy(labelBold = it)) }
                }
                Section("Dock") {
                    SwitchRow("Tampilkan dock", cfg.showDock) { onCfg(cfg.copy(showDock = it)) }
                    ChipsRow("Jumlah ikon dock", listOf(3, 4, 5).map { "$it" to it }, cfg.dockMax) {
                        onCfg(cfg.copy(dockMax = it))
                    }
                    SliderRow("Ukuran ikon dock", cfg.dockIcon.toFloat(), 44f..62f, { "${it.roundToInt()}" }) {
                        onCfg(cfg.copy(dockIcon = it.roundToInt()))
                    }
                    SliderRow("Transparansi dock", cfg.dockAlpha * 100f, 5f..50f, { "${it.roundToInt()}%" }) {
                        onCfg(cfg.copy(dockAlpha = it / 100f))
                    }
                }
                Section("Multitasking") {
                    ActionRow("Recent Apps · Liquid Glass", "Tampilan aplikasi terakhir bergaya iOS") { onRecentApps() }
                }
                Section("Susunan") {
                    ActionRow("Atur ulang susunan ikon", "Kembali urut abjad") { onResetOrder() }
                    ActionRow("Atur ulang dock", "Kembali ke bawaan") { onResetDock() }
                }
                Section("Aplikasi tersembunyi") {
                    if (hidden.isEmpty()) {
                        Text(
                            "Belum ada. Tahan ikon lalu pilih Sembunyikan aplikasi.", color = Color.White.copy(.6f),
                            fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    hidden.forEach { a -> ActionRow(a.label, "Ketuk untuk menampilkan lagi") { onUnhide(a) } }
                }
                Section("Tentang") {
                    Text(
                        "Hiono Launcher 1.5", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    )
                    Text(
                        "by devnsepele", color = Color.White.copy(.7f), fontSize = 14.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 14.dp),
                    )
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title.uppercase(), color = Color.White.copy(.6f), fontSize = 12.sp,
            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
        )
        Column(
            Modifier.fillMaxWidth().popupGlass(RoundedCornerShape(22.dp), 0.55f).padding(vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
fun <T> ChipsRow(title: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, color = Color.White, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (label, v) ->
                val sel = v == selected
                Box(
                    Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(18.dp))
                        .background(if (sel) Color.White.copy(.92f) else Color.White.copy(.14f))
                        .clickable { onSelect(v) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (sel) Color.Black else Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
fun ColorRow(title: String, selected: Long, onSelect: (Long) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, color = Color.White, fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        Palette.chunked(6).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                row.forEach { c ->
                    val sel = c == selected
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                            .border(
                                if (sel) 2.5.dp else 0.8.dp,
                                if (sel) Color.White else Color.White.copy(.35f), CircleShape,
                            )
                            .clickable { onSelect(c) }
                    )
                }
            }
        }
    }
}

@Composable
fun SliderRow(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>,
    fmt: (Float) -> String, onCommit: (Float) -> Unit,
) {
    var v by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(fmt(v), color = Color.White.copy(.7f), fontSize = 14.sp)
        }
        Slider(
            value = v, onValueChange = { v = it }, valueRange = range,
            onValueChangeFinished = { onCommit(v) },
            colors = SliderDefaults.colors(
                thumbColor = Color.White, activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(.28f),
            ),
        )
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF34C759),
                uncheckedThumbColor = Color.White, uncheckedTrackColor = Color.White.copy(.25f),
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
fun ActionRow(title: String, sub: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(sub, color = Color.White.copy(.65f), fontSize = 12.sp)
        }
        Text("›", color = Color.White.copy(.6f), fontSize = 22.sp)
    }
}

private fun hasUsageAccess(ctx: Context): Boolean = runCatching {
    val ops = ctx.getSystemService(AppOpsManager::class.java)
    val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    } else {
        @Suppress("DEPRECATION")
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    }
    mode == AppOpsManager.MODE_ALLOWED
}.getOrDefault(false)

@Composable
fun RecentAppsScreen(apps: List<AppInfo>, tick: Int, onLaunch: (AppInfo) -> Unit, onClose: () -> Unit, onGrant: () -> Unit) {
    val ctx = LocalContext.current
    val allowed = remember(tick) { hasUsageAccess(ctx) }
    val recent = remember(apps, tick, allowed) {
        if (!allowed) emptyList() else runCatching {
            val now = System.currentTimeMillis()
            val stats = ctx.getSystemService(UsageStatsManager::class.java)
                .queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 604800000L, now)
            val byPackage = apps.associateBy { it.pkg }
            stats.orEmpty().filter { it.lastTimeUsed > 0L && it.packageName != ctx.packageName }
                .groupBy { it.packageName }
                .mapNotNull { (pkg, entries) -> byPackage[pkg]?.let { it to entries.maxOf { e -> e.lastTimeUsed } } }
                .distinctBy { it.first.pkg }.sortedByDescending { it.second }.take(12).map { it.first }
        }.getOrDefault(emptyList())
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF18202D), Color(0xFF07090F))))
        .windowInsetsPadding(WindowInsets.systemBars).padding(horizontal = 18.dp, vertical = 12.dp)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Multitasking", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Text("Recent Apps · Liquid Glass", color = Color.White.copy(.62f), fontSize = 12.sp)
                }
                Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(.14f))
                    .clickable { onClose() }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                    Text("Selesai", color = Color.White, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            if (!allowed) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                    .background(Color.White.copy(.10f)).border(1.dp, Color.White.copy(.18f), RoundedCornerShape(28.dp))
                    .padding(20.dp)) {
                    Text("Izinkan akses penggunaan", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("Android memerlukan izin Akses penggunaan agar Hiono dapat menampilkan aplikasi yang terakhir dibuka.",
                        color = Color.White.copy(.7f), fontSize = 13.sp)
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.clip(RoundedCornerShape(22.dp)).background(Color.White.copy(.18f))
                        .clickable { onGrant() }.padding(horizontal = 18.dp, vertical = 11.dp)) {
                        Text("Buka pengaturan izin", color = Color.White, fontWeight = FontWeight.Medium)
                    }
                }
            } else if (recent.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Belum ada aplikasi terbaru", color = Color.White.copy(.65f), fontSize = 14.sp)
                }
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    recent.forEachIndexed { index, app ->
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF8CA8C8).copy(.24f), Color(0xFF202B3B).copy(.58f), Color.White.copy(.08f))))
                            .border(1.dp, Color.White.copy(.22f), RoundedCornerShape(30.dp))
                            .clickable { onLaunch(app) }.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(app, 42.dp, false, { onLaunch(app) }, {})
                                Spacer(Modifier.size(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(app.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Baru digunakan", color = Color.White.copy(.58f), fontSize = 11.sp)
                                }
                                Text("↗", color = Color.White.copy(.8f), fontSize = 20.sp)
                            }
                            Spacer(Modifier.height(38.dp))
                            Box(Modifier.fillMaxWidth().height(90.dp).clip(RoundedCornerShape(20.dp))
                                .background(Brush.linearGradient(listOf(Color.White.copy(.12f), Color.Black.copy(.16f)))),
                                contentAlignment = Alignment.Center) {
                                Text(app.label, color = Color.White.copy(.16f), fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            Text("Riwayat aplikasi Android · pratinjau visual, bukan screenshot sistem", color = Color.White.copy(.42f),
                fontSize = 10.sp, modifier = Modifier.fillMaxWidth().padding(top = 10.dp), textAlign = TextAlign.Center)
        }
    }
}
