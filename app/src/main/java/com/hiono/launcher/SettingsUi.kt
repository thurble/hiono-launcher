package com.hiono.launcher

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.draw.blur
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

// Tema popup disimpan terpisah agar pilihan Cerah/Gelap bertahan setelah launcher dibuka ulang.
private val Palette = listOf(
    0xFFFFFFFFL, 0xFF000000L, 0xFF8E8E93L, 0xFFFF453AL, 0xFFFF9F0AL, 0xFFFFD60AL,
    0xFF30D158L, 0xFF30B0C7L, 0xFF0A84FFL, 0xFFBF5AF2L, 0xFFFF2D55L, 0xFF1C1C1EL,
)

@Composable
fun SettingsScreen(
    visible: Boolean, cfg: Cfg, tick: Int, popupDark: Boolean, onPopupDark: (Boolean) -> Unit,
    onCfg: (Cfg) -> Unit, onBgPicked: () -> Unit, onClearBg: () -> Unit,
    onResetOrder: () -> Unit, onResetDock: () -> Unit,
    hidden: List<AppInfo>, onUnhide: (AppInfo) -> Unit, onFontPicked: () -> Unit, onClearFont: () -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    var showLockPreview by remember { androidx.compose.runtime.mutableStateOf(false) }
    var showMultiPreview by remember { androidx.compose.runtime.mutableStateOf(false) }
    var selectedCategory by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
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
    // Tunda pemeriksaan PackageManager sampai kategori terkait dibuka; beberapa ROM
    // ColorOS sensitif terhadap query HOME saat layar pengaturan baru dibuat.
    val isDef = remember(tick, defTick, selectedCategory) {
        if (selectedCategory == "Launcher default") runCatching { isDefaultLauncher(ctx) }.getOrDefault(false) else false
    }
    val hasFont = remember(cfg.font, tick, selectedCategory) {
        selectedCategory == "Teks" && runCatching { fontFile(ctx).exists() }.getOrDefault(false)
    }
    val hasBg = remember(cfg.clockStyle, tick, selectedCategory) {
        selectedCategory == "Jam & banner" && runCatching { clockBgFile(ctx).exists() }.getOrDefault(false)
    }

    if (visible) {
    Box(
        Modifier.fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        LiquidBackdrop()
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(selectedCategory ?: "Pengaturan", color = tText(), fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    Modifier.height(36.dp).settingsGlass(RoundedCornerShape(18.dp)).clickable { if (selectedCategory != null) selectedCategory = null else onClose() }
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (selectedCategory != null) "Kembali" else "Selesai", color = tAccent(), fontSize = 14.sp) }
            }
            if (selectedCategory == null) {
                SettingsList(onSelect = { selectedCategory = it })
            } else Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 44.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (selectedCategory == "Tema") {
                Section("Tema") {
                    ChipsRow("Popup & pengaturan", listOf("Cerah" to false, "Gelap" to true), popupDark, onPopupDark)
                }
                }
                if (selectedCategory == "Animasi") {
                Section("Animasi perpindahan halaman") {
                    SwitchRow("Aktifkan animasi halaman", cfg.pageAnimEnabled) {
                        onCfg(cfg.copy(pageAnimEnabled = it))
                    }
                    ChipsRow(
                        "Gaya perpindahan",
                        listOf("Geser" to "slide", "Memudar" to "fade", "3D" to "3d", "Minimal" to "none"),
                        cfg.pageAnimStyle,
                    ) { onCfg(cfg.copy(pageAnimStyle = it)) }
                    SliderRow("Kecepatan animasi", cfg.pageAnimDuration.toFloat(), 180f..600f, { "${it.roundToInt()} ms" }) {
                        onCfg(cfg.copy(pageAnimDuration = it.roundToInt()))
                    }
                }
                }
                if (selectedCategory == "Launcher default") {
                Section("Launcher default") {
                    ActionRow(
                        "Atur sebagai launcher default",
                        if (isDef) "Hiono sudah jadi launcher default" else "Belum default. Ketuk untuk mengatur",
                    ) {
                        val ri = defaultLauncherRoleIntent(ctx)
                        if (ri != null) roleLauncher.launch(ri) else openDefaultLauncherSettings(ctx)
                    }
                }
                }
                if (selectedCategory == "Layar kunci") {
                Section("Layar kunci") {
                    ActionRow("Pratinjau layar kunci", "Liquid Glass") { showLockPreview = true }
                }
                }
                if (selectedCategory == "Multitasking") {
                Section("Multitasking") {
                    ActionRow("Pratinjau multitasking", "Liquid Glass") { showMultiPreview = true }
                }
                }
                if (selectedCategory == "Layar utama") {
                Section("Layar utama") {
                    SwitchRow("Titik halaman", cfg.showDots) { onCfg(cfg.copy(showDots = it)) }
                }
                }
                if (selectedCategory == "Jam & banner") {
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
                }
                if (selectedCategory == "Grid & ikon") {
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
                }
                if (selectedCategory == "Teks") {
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
                }
                if (selectedCategory == "Dock") {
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
                }
                if (selectedCategory == "Susunan") {
                Section("Susunan") {
                    ActionRow("Atur ulang susunan ikon", "Kembali urut abjad") { onResetOrder() }
                    ActionRow("Atur ulang dock", "Kembali ke bawaan") { onResetDock() }
                }
                }
                if (selectedCategory == "Aplikasi tersembunyi") {
                Section("Aplikasi tersembunyi") {
                    hidden.forEach { a -> ActionRow(a.label, "Ketuk untuk menampilkan lagi") { onUnhide(a) } }
                }
                }
                if (selectedCategory == "Tentang") {
                Section("Tentang") {
                    Text(
                        "Hiono Launcher 1.5", color = tText(), fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                    )
                    Text(
                        "by devnsepele", color = tSub(), fontSize = 14.sp,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 14.dp),
                    )
                }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
        if (showLockPreview) LockScreenPreview(onClose = { showLockPreview = false })
        if (showMultiPreview) MultitaskingPreview(onClose = { showMultiPreview = false })
    }
    }
}


@Composable private fun tText(): Color = if (LocalPopupDark.current) Color(0xFFF2F6FB) else Color(0xFF243B55)
@Composable private fun tSub(): Color = if (LocalPopupDark.current) Color(0xFFB4C4D8) else Color(0xFF526B86)
@Composable private fun tAccent(): Color = if (LocalPopupDark.current) Color(0xFFDCEBFA) else Color(0xFF24466A)

@Composable
private fun ColumnScope.SettingsList(onSelect: (String) -> Unit) {
    val groups = listOf(
        "Tampilan" to listOf(
            "Tema" to "theme", "Layar utama" to "home", "Grid & ikon" to "grid",
            "Teks" to "text", "Jam & banner" to "clock", "Dock" to "dock",
        ),
        "Fitur" to listOf(
            "Animasi" to "motion", "Layar kunci" to "lock", "Multitasking" to "multi",
        ),
        "Sistem" to listOf(
            "Launcher default" to "default", "Susunan" to "order",
            "Aplikasi tersembunyi" to "hidden", "Tentang" to "about",
        ),
    )
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        groups.forEach { (title, items) ->
            Text(title.uppercase(), color = tSub(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 10.dp, top = 10.dp))
            Column(Modifier.fillMaxWidth().settingsGlass(RoundedCornerShape(24.dp))) {
                items.forEachIndexed { i, (name, kind) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onSelect(name) }.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                                .background(Color.White.copy(if (LocalPopupDark.current) .10f else .42f)),
                            contentAlignment = Alignment.Center,
                        ) { SettingsCategoryIcon(kind) }
                        Spacer(Modifier.width(14.dp))
                        Text(name, color = tText(), fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 1)
                        Text("›", color = tSub(), fontSize = 22.sp)
                    }
                    if (i < items.size - 1) {
                        Box(Modifier.fillMaxWidth().padding(start = 66.dp).height(0.5.dp).background(tSub().copy(.25f)))
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsCategoryIcon(kind: String) {
    val tint = if (LocalPopupDark.current) Color(0xFF8CC4FF) else Color(0xFF2F6FB0)
    Canvas(Modifier.size(26.dp)) {
        val sw = 2.2.dp.toPx()
        when (kind) {
            "home" -> {
                drawLine(tint, Offset(size.width*.12f,size.height*.48f), Offset(size.width*.5f,size.height*.14f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(tint, Offset(size.width*.5f,size.height*.14f), Offset(size.width*.88f,size.height*.48f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round)
                drawRoundRect(tint, Offset(size.width*.22f,size.height*.43f), androidx.compose.ui.geometry.Size(size.width*.56f,size.height*.46f), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()), style=androidx.compose.ui.graphics.drawscope.Stroke(sw))
            }
            "grid" -> for (y in 0..1) for (x in 0..1) drawRoundRect(tint, Offset(size.width*(.12f+x*.42f),size.height*(.12f+y*.42f)), androidx.compose.ui.geometry.Size(size.width*.30f,size.height*.30f), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()), style=androidx.compose.ui.graphics.drawscope.Stroke(sw))
            "dock" -> drawRoundRect(tint, Offset(size.width*.08f,size.height*.30f), androidx.compose.ui.geometry.Size(size.width*.84f,size.height*.48f), androidx.compose.ui.geometry.CornerRadius(10.dp.toPx()), style=androidx.compose.ui.graphics.drawscope.Stroke(sw))
            "clock" -> { drawCircle(tint, radius=size.width*.38f, style=androidx.compose.ui.graphics.drawscope.Stroke(sw)); drawLine(tint, Offset(size.width*.5f,size.height*.5f), Offset(size.width*.5f,size.height*.25f),sw); drawLine(tint, Offset(size.width*.5f,size.height*.5f), Offset(size.width*.70f,size.height*.60f),sw) }
            "text" -> { for (i in 0..2) drawLine(tint, Offset(size.width*.16f,size.height*(.25f+i*.25f)), Offset(size.width*.84f,size.height*(.25f+i*.25f)),sw, cap=androidx.compose.ui.graphics.StrokeCap.Round) }
            "lock" -> { drawRoundRect(tint, Offset(size.width*.2f,size.height*.42f), androidx.compose.ui.geometry.Size(size.width*.6f,size.height*.46f), androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()), style=androidx.compose.ui.graphics.drawscope.Stroke(sw)); drawArc(tint, 180f,180f,false,Offset(size.width*.32f,size.height*.12f),androidx.compose.ui.geometry.Size(size.width*.36f,size.height*.55f),style=androidx.compose.ui.graphics.drawscope.Stroke(sw)) }
            "motion" -> {
                drawLine(tint, Offset(size.width*.12f,size.height*.5f), Offset(size.width*.88f,size.height*.5f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(tint, Offset(size.width*.66f,size.height*.26f), Offset(size.width*.88f,size.height*.5f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(tint, Offset(size.width*.66f,size.height*.74f), Offset(size.width*.88f,size.height*.5f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(tint, Offset(size.width*.12f,size.height*.28f), Offset(size.width*.34f,size.height*.28f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(tint, Offset(size.width*.12f,size.height*.72f), Offset(size.width*.34f,size.height*.72f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round)
            }
            "theme" -> { drawCircle(tint, radius=size.width*.38f, style=androidx.compose.ui.graphics.drawscope.Stroke(sw)); drawArc(tint, -90f, 180f, true, Offset(size.width*.12f,size.height*.12f), androidx.compose.ui.geometry.Size(size.width*.76f,size.height*.76f)) }
            "default" -> { drawCircle(tint, radius=size.width*.38f, style=androidx.compose.ui.graphics.drawscope.Stroke(sw)); drawLine(tint, Offset(size.width*.3f,size.height*.52f), Offset(size.width*.45f,size.height*.66f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round); drawLine(tint, Offset(size.width*.45f,size.height*.66f), Offset(size.width*.72f,size.height*.36f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round) }
            "order" -> { drawLine(tint, Offset(size.width*.16f,size.height*.28f), Offset(size.width*.84f,size.height*.28f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round); drawLine(tint, Offset(size.width*.16f,size.height*.5f), Offset(size.width*.62f,size.height*.5f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round); drawLine(tint, Offset(size.width*.16f,size.height*.72f), Offset(size.width*.76f,size.height*.72f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round) }
            "hidden" -> { drawOval(tint, Offset(size.width*.08f,size.height*.28f), androidx.compose.ui.geometry.Size(size.width*.84f,size.height*.44f), style=androidx.compose.ui.graphics.drawscope.Stroke(sw)); drawCircle(tint, radius=size.width*.1f, center=Offset(size.width*.5f,size.height*.5f)) }
            "about" -> { drawCircle(tint, radius=size.width*.38f, style=androidx.compose.ui.graphics.drawscope.Stroke(sw)); drawLine(tint, Offset(size.width*.5f,size.height*.46f), Offset(size.width*.5f,size.height*.7f), sw, cap=androidx.compose.ui.graphics.StrokeCap.Round); drawCircle(tint, radius=size.width*.045f, center=Offset(size.width*.5f,size.height*.31f)) }
            "multi" -> { drawRoundRect(tint, Offset(size.width*.2f,size.height*.14f), androidx.compose.ui.geometry.Size(size.width*.56f,size.height*.56f), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()), style=androidx.compose.ui.graphics.drawscope.Stroke(sw)); drawRoundRect(tint, Offset(size.width*.26f,size.height*.3f), androidx.compose.ui.geometry.Size(size.width*.56f,size.height*.56f), androidx.compose.ui.geometry.CornerRadius(5.dp.toPx()), style=androidx.compose.ui.graphics.drawscope.Stroke(sw)) }
            else -> { drawCircle(tint, radius=size.width*.09f, center=Offset(size.width*.25f,size.height*.5f)); drawCircle(tint, radius=size.width*.09f, center=Offset(size.width*.5f,size.height*.5f)); drawCircle(tint, radius=size.width*.09f, center=Offset(size.width*.75f,size.height*.5f)) }
        }
    }
}

@Composable
private fun LockScreenPreview(onClose: () -> Unit) {
    val now = remember { java.time.LocalDateTime.now() }
    val time = now.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
    val date = now.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM", java.util.Locale("id", "ID")))
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFB9DDF8), Color(0xFF789FC9), Color(0xFFDCEBFA))))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 50.dp, y = 130.dp).size(220.dp).clip(CircleShape).background(Color.White.copy(.28f)).safeBlur(54.dp))
        Box(Modifier.align(Alignment.BottomStart).offset(x = (-60).dp, y = (-130).dp).size(240.dp).clip(CircleShape).background(Color(0xFF7CC8FF).copy(.5f)).safeBlur(60.dp))
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("HIONO", color = Color.White.copy(.85f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text(time, color = Color.White, fontSize = 82.sp, fontWeight = FontWeight.Light)
            Text(date.replaceFirstChar { it.uppercase() }, color = Color.White.copy(.94f), fontSize = 17.sp)
            Spacer(Modifier.height(30.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(Color.White.copy(.42f), Color.White.copy(.16f)))).border(1.dp, Color.White.copy(.58f), RoundedCornerShape(28.dp))
                .padding(18.dp)) {
                Text("Layar kunci", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp))
                .background(Color.White.copy(.34f)).border(1.dp, Color.White.copy(.5f), RoundedCornerShape(23.dp)).clickable { onClose() }, contentAlignment = Alignment.Center) {
                Text("Kembali ke Pengaturan", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}


@Composable
private fun MultitaskingPreview(onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF9FC9EE), Color(0xFF718FB7), Color(0xFFD8E8F8))))) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 50.dp, y = 90.dp).size(220.dp).clip(CircleShape).background(Color.White.copy(.32f)).safeBlur(56.dp))
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).padding(horizontal = 22.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Multitasking", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(Modifier.settingsGlass(RoundedCornerShape(20.dp)).clickable { onClose() }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("Tutup", color = tAccent(), fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(22.dp))
            listOf("Pengaturan" to "Kontrol perangkat dan preferensi", "Galeri" to "Foto dan video terbaru", "Musik" to "Sedang diputar").forEachIndexed { i, item ->
                Column(Modifier.fillMaxWidth().padding(bottom = 16.dp).settingsGlass(RoundedCornerShape(30.dp)).padding(18.dp)) {
                    Box(Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(20.dp))
                        .background(Brush.linearGradient(listOf(Color.White.copy(.52f), Color(0xFFB8D7F5).copy(.45f), Color.White.copy(.22f))))) {
                        Text(item.first, Modifier.align(Alignment.Center), color = Color(0xFF284A6D), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(item.first, color = tText(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(item.second, color = tSub(), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Modifier.settingsGlass(shape: RoundedCornerShape): Modifier {
    val dark = LocalPopupDark.current
    return this.clip(shape)
        .background((if (dark) Color(0xFF20364D) else Color(0xFF9BC4E9)).copy(.88f))
        .background(Brush.verticalGradient(listOf(Color.White.copy(if (dark) .20f else .56f), Color.White.copy(.12f), Color.Transparent)))
        .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.82f), Color.White.copy(.24f))), shape)
}

@Composable
fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title.uppercase(), color = tSub(), fontSize = 12.sp,
            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
        )
        Column(
            Modifier.fillMaxWidth().settingsGlass(RoundedCornerShape(22.dp)).padding(vertical = 6.dp),
            content = content,
        )
    }
}

@Composable
fun <T> ChipsRow(title: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, color = tText(), fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (label, v) ->
                val sel = v == selected
                Box(
                    Modifier.widthIn(min = 68.dp).heightIn(min = 40.dp).clip(RoundedCornerShape(20.dp))
                        .background(if (sel) Color.White.copy(.94f) else Color(0xFF6C8BAE).copy(.20f))
                        .border(1.dp, if (sel) Color.White else Color.White.copy(.30f), RoundedCornerShape(20.dp))
                        .clickable { onSelect(v) }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (sel) Color(0xFF243247) else tSub(), fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun ColorRow(title: String, selected: Long, onSelect: (Long) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(title, color = tText(), fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        Palette.chunked(6).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                row.forEach { c ->
                    val sel = c == selected
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(Color(c))
                            .border(
                                if (sel) 2.5.dp else 0.8.dp,
                                if (sel) Color.White else Color(0xFF6C8BAE).copy(.35f), CircleShape,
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
            Text(title, color = tText(), fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(fmt(v), color = tSub(), fontSize = 14.sp)
        }
        Slider(
            value = v, onValueChange = { v = it }, valueRange = range,
            onValueChangeFinished = { onCommit(v) },
            colors = SliderDefaults.colors(
                thumbColor = Color(0xFF3478C8), activeTrackColor = Color(0xFF3478C8),
                inactiveTrackColor = Color(0xFF6C8BAE).copy(.25f),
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
        Text(title, color = tText(), fontSize = 15.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = onChecked,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF34C759),
                uncheckedThumbColor = Color(0xFFF7FAFF), uncheckedTrackColor = Color(0xFF6C8BAE).copy(.25f),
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
            Text(title, color = tText(), fontSize = 15.sp)
            Text(sub, color = tSub(), fontSize = 12.sp)
        }
    }
}

