@file:OptIn(ExperimentalFoundationApi::class)

package com.hiono.launcher

import androidx.compose.material3.LocalTextStyle
import android.app.Activity
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Typeface as ComposeTypeface
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/** Efek kaca ringan (untuk dock, kartu jam, bar pencarian). */
fun Modifier.glass(shape: Shape, a: Float = 0.16f, base: Float = 0.17f): Modifier = this
    .clip(shape)
    .background(Color.Black.copy(base))
    .background(Brush.verticalGradient(listOf(Color.White.copy(a * 1.7f), Color.White.copy(a * 0.7f))))
    .border(0.6.dp, Brush.verticalGradient(listOf(Color.White.copy(0.32f), Color.White.copy(0.03f))), shape)

/** True bila blur lintas-jendela sistem aktif (Android 12+, bukan mode hemat baterai). Bila tidak, skrim dibuat lebih pekat. */
val LocalBlurOk = staticCompositionLocalOf { true }

/** Android 7–11 tidak mendukung RenderEffect blur; gunakan tanpa blur agar layar tidak crash. */
fun Modifier.safeBlur(radius: Dp): Modifier = if (Build.VERSION.SDK_INT >= 31) this.blur(radius) else this

/**
 * Panel popup ala iOS liquid glass, hanya hitam (mode gelap) atau putih (mode cerah).
 * Hampir pekat supaya tidak ada isi layar yang tembus di belakangnya; kilau atas + rim tipis memberi kesan kaca.
 */
@Composable
fun Modifier.popupGlass(shape: Shape, opacity: Float = 0.92f): Modifier {
    val dark = LocalPopupDark.current
    val a = if (dark) (opacity - 0.60f).coerceIn(.28f, .40f) else (opacity - 0.36f).coerceIn(.52f, .62f)
    val base = if (dark) Color(0xFF0A0A0A) else Color.White
    val top = if (dark) Color.White.copy(.16f) else Color.White
    val mid = if (dark) Color.White.copy(.05f) else Color(0xFFEDEDED).copy(.55f)
    val rimHi = if (dark) Color.White.copy(.55f) else Color.Black.copy(.20f)
    val rimLo = if (dark) Color.White.copy(.10f) else Color.Black.copy(.05f)
    val rimEnd = if (dark) Color.White.copy(.30f) else Color.Black.copy(.12f)
    return this.clip(shape)
        .background(base.copy(a))
        .background(Brush.verticalGradient(listOf(top, mid, Color.Transparent)))
        .border(1.dp, Brush.verticalGradient(listOf(rimHi, rimLo, rimEnd)), shape)
}

/** Warna teks/ikon di dalam popup & pengaturan: putih di mode gelap, hitam di mode cerah. */
@Composable
fun themeText(): Color = if (LocalPopupDark.current) Color.White else Color.Black

@Composable
fun themeSub(): Color = themeText().copy(.58f)

/** Kebalikan warna teks, dipakai di atas isian tombol/chip terpilih. */
@Composable
fun themeInverse(): Color = if (LocalPopupDark.current) Color.Black else Color.White

/** Kolom isian bersih untuk di dalam popup. */
@Composable
fun Modifier.fieldGlass(shape: Shape): Modifier {
    val dark = LocalPopupDark.current
    val tint = if (dark) Color.White else Color.Black
    return this.clip(shape)
        .background(tint.copy(if (dark) .12f else .07f))
        .border(0.8.dp, tint.copy(if (dark) .28f else .16f), shape)
}

/**
 * Skrim di belakang popup/drawer: gelap kebiruan, makin pekat ke bawah. [strength] menambah kepekatan.
 * Tanpa blur sistem skrim otomatis lebih pekat agar isi tetap terbaca dan tidak "bolong".
 */
@Composable
fun Modifier.liquidScrim(strength: Float = 0f): Modifier = this

/** Tepi atas/bawah daftar memudar halus, jadi isi yang digulir tidak terlihat terpotong tajam. */
fun Modifier.fadeEdges(top: Dp, bottom: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = size.height
        if (h > 0f) {
            val t = (top.toPx() / h).coerceIn(0f, 0.45f)
            val b = (1f - bottom.toPx() / h).coerceIn(0.55f, 1f)
            drawRect(
                Brush.verticalGradient(
                    0f to Color.Transparent, t to Color.Black, b to Color.Black, 1f to Color.Transparent,
                ),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }
    }

/**
 * Latar penuh & pekat untuk layar Pengaturan dan Tambah widget: hitam murni (gelap) atau putih murni (cerah),
 * dengan kilau netral sangat tipis. Tidak memakai blur dan tidak ada isi home yang tembus.
 */
@Composable
fun LiquidBackdrop(modifier: Modifier = Modifier) {
    val dark = LocalPopupDark.current
    val base = if (dark) listOf(Color(0xFF000000), Color(0xFF0B0B0B), Color(0xFF000000))
    else listOf(Color(0xFFFFFFFF), Color(0xFFF5F5F5), Color(0xFFFFFFFF))
    val glow = if (dark) Color.White.copy(.07f) else Color.Black.copy(.05f)
    Canvas(modifier.fillMaxSize().noRipple { }) {
        drawRect(Brush.verticalGradient(base))
        val ra = size.width * 0.8f
        val ca = Offset(size.width * 0.95f, size.height * 0.12f)
        drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent), center = ca, radius = ra), radius = ra, center = ca)
        val cb = Offset(size.width * 0.05f, size.height * 0.9f)
        drawCircle(Brush.radialGradient(listOf(glow, Color.Transparent), center = cb, radius = ra), radius = ra, center = cb)
    }
}

// ---------------------------------------------------------------- bentuk, font, state global UI

/** Bentuk squircle iOS (superellipse n=5), sama dengan bentuk ikon yang dipanggang. */
object SquircleShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = minOf(size.width, size.height) * 0.235f
        return Outline.Rounded(
            androidx.compose.ui.geometry.RoundRect(
                0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(r, r),
            ),
        )
    }
}

class LabelStyle(val size: Int, val color: Color, val bold: Boolean)

val LocalLabel = staticCompositionLocalOf { LabelStyle(11, Color.White, false) }
val LocalEditMode = staticCompositionLocalOf { false }
val LocalRemovingApps = staticCompositionLocalOf { emptySet<String>() }
val LocalJiggle = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0f) }
/** id folder -> aplikasi di dalamnya (untuk gambar ikon folder). */
val LocalFolderApps = staticCompositionLocalOf<Map<String, List<AppInfo>>> { emptyMap() }
val LocalIconShape = staticCompositionLocalOf<Shape> { SquircleShape }
val LocalPopupDark = staticCompositionLocalOf { false }

fun appFont(ctx: android.content.Context, name: String): FontFamily = when (name) {
    "custom" -> runCatching {
        FontFamily(ComposeTypeface(android.graphics.Typeface.createFromFile(fontFile(ctx))))
    }.getOrDefault(FontFamily.SansSerif)
    "serif" -> FontFamily.Serif
    "mono" -> FontFamily.Monospace
    "condensed" -> FontFamily(
        ComposeTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)),
    )
    else -> FontFamily.SansSerif
}

/** Aksi berbahaya tetap hitam/putih mengikuti tema (tanpa warna lain). */
private val Destructive = Color(0xFFFF3B30)
private val EditBadge = Color(0xFF48484A)

// ---------------------------------------------------------------- aplikasi utama

@Composable
fun HionoApp(
    apps: List<AppInfo>, drawerOpen: Boolean, tick: Int, widgets: WidgetController, blurOk: Boolean,
    setDrawer: (Boolean) -> Unit, setBlur: (Int) -> Unit, setLightBars: (Boolean) -> Unit = {},
) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var cfg by remember { mutableStateOf(prefs.cfg()) }
    val popupThemePrefs = remember { ctx.getSharedPreferences("hiono_popup_ui", 0) }
    var popupDark by remember { mutableStateOf(popupThemePrefs.getBoolean("dark", false)) }
    var showSettings by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var styleItem by remember { mutableStateOf<WidgetItem?>(null) }
    var edit by remember { mutableStateOf(false) }
    var dockKeys by remember { mutableStateOf(prefs.dock()) }
    var order by remember { mutableStateOf(prefs.order()) }
    var bgVer by remember { mutableIntStateOf(0) }
    var fontVer by remember { mutableIntStateOf(0) }
    var menuApp by remember { mutableStateOf<AppInfo?>(null) }
    var folders by remember { mutableStateOf(prefs.folders()) }
    var hidden by remember { mutableStateOf(prefs.hidden()) }
    var removingKeys by remember { mutableStateOf(emptySet<String>()) }
    val hideScope = rememberCoroutineScope()
    var openFolder by remember { mutableStateOf<String?>(null) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showFolderEditor by remember { mutableStateOf(false) }
    var folderChooser by remember { mutableStateOf<AppInfo?>(null) }
    var curPage by remember { mutableIntStateOf(0) }
    // gambar banner dimuat di thread latar
    val clockBg by produceState<ImageBitmap?>(null, bgVer) {
        value = withContext(Dispatchers.IO) { loadClockBg(ctx) }
    }

    var shownApps by remember { mutableStateOf(apps) }
    var uninstalling by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(apps) {
        val keys = apps.map { it.key }.toSet()
        val gone = shownApps.filter { it.key !in keys }
        if (gone.isEmpty() || shownApps.isEmpty()) { shownApps = apps; uninstalling = emptySet(); return@LaunchedEffect }
        uninstalling = gone.map { it.key }.toSet()
        shownApps = apps + gone
        delay(300)
        shownApps = apps
        uninstalling = emptySet()
    }
    val visible = remember(shownApps, hidden) { shownApps.filter { it.key !in hidden } }
    val byKey = remember(visible) { visible.associateBy { it.key } }
    val inFolder = remember(folders) { folders.flatMap { it.keys }.toSet() }
    val folderApps = remember(folders, byKey) { folders.associate { f -> f.id to f.keys.mapNotNull { byKey[it] } } }
    val ordered = remember(visible, folders, inFolder, order) {
        val idx = order.withIndex().associate { it.value to it.index }
        val all = visible.filter { it.key !in inFolder } + folders.map { it.asApp() }
        all.sortedBy { idx[it.key] ?: Int.MAX_VALUE }
    }
    val dock = remember(visible, dockKeys, cfg.dockMax) {
        (dockKeys ?: defaultDock(ctx, visible)).mapNotNull { k -> byKey[k] }.take(cfg.dockMax)
    }
    val rest = remember(ordered, dock) {
        val s = dock.map { it.key }.toSet()
        ordered.filter { it.key !in s }
    }

    val popup = showSettings || menuApp != null || showPicker || styleItem != null || openFolder != null ||
        showAddMenu || showFolderEditor || folderChooser != null
    // Jangan mengubah system navigation bar: beberapa ROM ColorOS dapat menutup
    // activity saat controller system bars dipanggil dari komposisi.
    // Dock aplikasi disembunyikan melalui konfigurasi home saat overlay terbuka.
    val pAnim = animateFloatAsState(if (drawerOpen) 1f else 0f, tween(300), label = "drawer")
    val dimAnim = animateFloatAsState(if (popup) 1f else 0f, tween(220), label = "popupDim")
    val drawerVisible by remember { derivedStateOf { pAnim.value > 0.01f } }
    val setBlurNow by rememberUpdatedState(setBlur)
    LaunchedEffect(Unit) {
        snapshotFlow { (maxOf(pAnim.value, dimAnim.value) * 80f / 6f).roundToInt() * 6 }
            .distinctUntilChanged()
            .collect { setBlurNow(it) }
    }
    val lightBarsNow by rememberUpdatedState(setLightBars)
    LaunchedEffect(showSettings, showPicker, popupDark) {
        lightBarsNow((showSettings || showPicker) && !popupDark)
    }
    BackHandler(true) {
        when {
            styleItem != null -> styleItem = null
            showPicker -> showPicker = false
            folderChooser != null -> folderChooser = null
            showFolderEditor -> showFolderEditor = false
            showAddMenu -> showAddMenu = false
            menuApp != null -> menuApp = null
            showSettings -> showSettings = false
            openFolder != null -> openFolder = null
            edit -> edit = false
            else -> setDrawer(false)
        }
    }

    fun saveDock(l: List<AppInfo>) {
        val k = l.map { it.key }
        prefs.setDock(k)
        dockKeys = k
    }
    // Bekukan dock bawaan: kalau tidak, menyembunyikan/menghapus app dock membuat sistem memilih 4 app lain
    // ke dock dan seluruh susunan layar utama bergeser sendiri.
    LaunchedEffect(dock) { if (dockKeys == null && dock.isNotEmpty()) saveDock(dock) }
    fun reorder(drag: String, target: String) {
        val keys = ordered.map { it.key }.toMutableList()
        val from = keys.indexOf(drag)
        val to = keys.indexOf(target)
        if (from < 0 || to < 0 || from == to) return
        keys.removeAt(from)
        keys.add(to, drag)
        order = keys
        prefs.setOrder(keys)
    }
    fun saveFolders(l: List<Folder>) { folders = l; prefs.setFolders(l) }
    fun newFolder(name: String, keys: List<String>): String? {
        if (keys.isEmpty()) return null
        val f = Folder(java.util.UUID.randomUUID().toString().take(8), name.trim().ifBlank { "Folder" }, keys)
        val ks = ordered.map { it.key }.toMutableList()
        val at = ks.indexOfFirst { it in keys }.coerceAtLeast(0)
        ks.removeAll(keys.toSet())
        ks.add(at.coerceAtMost(ks.size), f.asApp().key)
        order = ks
        prefs.setOrder(ks)
        saveFolders(folders + f)
        return f.asApp().key
    }
    fun leaveFolder(key: String) {
        val l = folders.mapNotNull { f ->
            if (key in f.keys) {
                val k = f.keys - key
                if (k.isEmpty()) null else f.copy(keys = k)
            } else f
        }
        saveFolders(l)
        val nextOrder = order.filterNot { it == key } + key
        order = nextOrder
        prefs.setOrder(nextOrder)
        if (openFolder != null && l.none { it.id == openFolder }) openFolder = null
    }
    fun deleteFolder(id: String) {
        saveFolders(folders.filter { it.id != id })
        if (openFolder == id) openFolder = null
    }
    fun hide(key: String) {
        if (key in hidden || key in removingKeys) return
        removingKeys = removingKeys + key
        menuApp = null
        hideScope.launch {
            delay(300)
            val h = hidden + key
            hidden = h
            prefs.setHidden(h)
            if (dock.any { it.key == key }) saveDock(dock.filter { it.key != key })
            // Aplikasi tersembunyi tidak boleh tertinggal di dalam folder.
            if (folders.any { key in it.keys }) saveFolders(folders.mapNotNull { folder ->
                if (key !in folder.keys) folder else {
                    val remaining = folder.keys - key
                    if (remaining.isEmpty()) null else folder.copy(keys = remaining)
                }
            })
            removingKeys = removingKeys - key
        }
    }
    fun unhide(key: String) {
        val h = hidden - key
        hidden = h
        prefs.setHidden(h)
    }
    fun go(i: android.content.Intent) {
        runCatching { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    val open: (AppInfo) -> Unit = { a ->
        if (a.isFolder) openFolder = a.cls
        else { launchApp(ctx, a, LaunchOrigin.take()); setDrawer(false) }
    }
    val blurOn = popup && Build.VERSION.SDK_INT >= 31
    val lay = remember(blurOn) {
        val m = Modifier.graphicsLayer {
            val p = pAnim.value
            alpha = if (lockShown) lockReveal else (1f - p).coerceIn(0f, 1f) * (1f - dimAnim.value)
            scaleX = 1f - p * 0.06f
            scaleY = 1f - p * 0.06f
        }
        m
    }
    val bgBrush = remember { Brush.verticalGradient(listOf(Color.Black.copy(.15f), Color.Black.copy(.35f))) }

    // goyang ala iOS di mode edit (satu animasi dipakai semua ikon)
    val jig: State<Float> = if (edit) {
        val t = rememberInfiniteTransition(label = "jig")
        t.animateFloat(-1f, 1f, infiniteRepeatable(tween(130, easing = LinearEasing), RepeatMode.Reverse), label = "j")
    } else remember { mutableFloatStateOf(0f) }
    val font = remember(cfg.font, fontVer) { appFont(ctx, cfg.font) }
    val labelStyle = remember(cfg.labelSize, cfg.labelColor, cfg.labelBold) {
        LabelStyle(cfg.labelSize, Color(cfg.labelColor), cfg.labelBold)
    }
    val tracking = if (cfg.font == "ios") (-0.2).sp else 0.sp
    LaunchedEffect(cfg.showClock) {
        if (cfg.showClock) {
            widgets.addBanner(clockCardHeight(cfg).value)
            cfg = cfg.copy(showClock = false).also { prefs.save(it) }
        }
    }
    val clockTopY = if (curPage == 0 && cfg.showClock) clockCardHeight(cfg).value + 8f else 0f

    ProvideTextStyle(TextStyle(fontFamily = font, letterSpacing = tracking)) {
    val baseDensity = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides androidx.compose.ui.unit.Density(baseDensity.density, baseDensity.fontScale.coerceAtMost(1.1f)),
        LocalBanner provides { ClockCard(cfg, clockBg, false, { showSettings = true }, {}) },
        LocalWidgetGlass provides (cfg.widgetRadius to cfg.widgetAlpha),
        LocalBlurOk provides blurOk, LocalPopupDark provides popupDark,
        LocalEditMode provides edit, LocalJiggle provides jig,
        LocalRemovingApps provides (removingKeys + uninstalling),
        LocalFolderApps provides folderApps, LocalLabel provides labelStyle,
        LocalIconShape provides when (cfg.iconShape) {
            "rounded" -> RoundedCornerShape(22.dp)
            "circle" -> CircleShape
            "square" -> RoundedCornerShape(10.dp)
            else -> SquircleShape
        },
    ) {
    Box(Modifier.fillMaxSize().background(bgBrush)) {
        StandardHome(
            rest = rest, dock = if (popup) emptyList() else dock,
            cfg = if (popup) cfg.copy(showDock = false) else cfg,
            clockBg = clockBg, ctl = widgets,
            edit = edit, setEdit = { edit = it }, onStyleWidget = { styleItem = it },
            onRemoveClock = { cfg = cfg.copy(showClock = false).also { prefs.save(it) } },
            onPage = { curPage = it },
            onSearch = { setDrawer(true) }, onSettings = { showSettings = true },
            onLaunch = open, onMenu = { menuApp = it },
            onStack = { target, app ->
                if (target.isFolder) {
                    saveFolders(folders.map { if (it.id == target.cls && app.key !in it.keys) it.copy(keys = it.keys + app.key) else it })
                    null
                } else newFolder("Folder", listOf(target.key, app.key))
            },
            onDock = { saveDock(it) }, onReorder = { a, b -> reorder(a, b) }, modifier = lay,
        )
        if (drawerVisible) Box(Modifier.graphicsLayer { alpha = 1f - dimAnim.value }) {
            DrawerLayer(visible, { pAnim.value }, true, cfg, blurOn, { setDrawer(false) }, open) { menuApp = it }
        }

        // Backdrop tunggal, pekat, untuk seluruh popup: tidak ada teks home yang terlihat di belakangnya.
        if (popup && !showSettings) {
            val blurred = blurOk && Build.VERSION.SDK_INT >= 31
            val dim = if (blurred) (if (popupDark) .28f else .18f) else (if (popupDark) .66f else .52f)
            Box(Modifier.fillMaxSize().noRipple { }.background(Color.Black.copy(dim)))
        }

        AnimatedVisibility(
            visible = edit && !drawerVisible && !popup,
            enter = fadeIn(tween(220)) + slideInVertically { -it / 2 },
            exit = fadeOut(tween(150)) + slideOutVertically { -it / 2 },
        ) {
            EditBar({ showAddMenu = true }, { showSettings = true }) { edit = false }
        }
        openFolder?.let { fid ->
            folders.find { it.id == fid }?.let { f ->
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (menuApp != null) 0f else 1f }) {
                FolderView(
                    f, folderApps[f.id].orEmpty(), { n -> saveFolders(folders.map { if (it.id == fid) it.copy(name = n) else it }) },
                    { a -> launchApp(ctx, a, LaunchOrigin.take()); openFolder = null },
                    { menuApp = it }, { openFolder = null },
                    { a -> leaveFolder(a.key); openFolder = null },
                )
                }
            }
        }
        menuApp?.let { app ->
            val pinned = dock.any { it.key == app.key }
            val owner = folders.find { app.key in it.keys }
            val acts = buildList<MenuAction> {
                if (app.isFolder) {
                    add(MenuAction("Buka folder") { openFolder = app.cls })
                    add(MenuAction("Hapus folder", Destructive) { deleteFolder(app.cls) })
                } else {
                    add(MenuAction("Info aplikasi") {
                        go(android.content.Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:${app.pkg}"),
                        ))
                    })
                    if (pinned) add(MenuAction("Lepas dari dock") { saveDock(dock.filter { it.key != app.key }) })
                    else if (dock.size < cfg.dockMax && owner == null) add(MenuAction("Sematkan di dock") { saveDock(dock + app) })
                    if (owner != null) add(MenuAction("Keluarkan dari folder") { leaveFolder(app.key) })
                    else if (!pinned) add(MenuAction("Masukkan ke folder") { folderChooser = app })
                    add(MenuAction("Sembunyikan aplikasi") { hide(app.key) })
                    add(MenuAction("Copot pemasangan", Destructive) {
                        go(android.content.Intent(
                            android.content.Intent.ACTION_DELETE, android.net.Uri.parse("package:${app.pkg}"),
                        ))
                    })
                }
            }
            AppMenu(app, acts) { menuApp = null }
        }
        LaunchedEffect(lockShown) {
            if (lockShown) { openFolder = null; menuApp = null; showSettings = false; edit = false; setDrawer(false) }
        }
        LockScreen()
        if (showAddMenu) {
            AddMenu(
                onWidget = { showAddMenu = false; showPicker = true },
                onFolder = { showAddMenu = false; showFolderEditor = true },
                onClose = { showAddMenu = false },
            )
        }
        if (showFolderEditor) {
            FolderEditor(
                rest.filter { !it.isFolder },
                { n, k -> newFolder(n, k); showFolderEditor = false },
            ) { showFolderEditor = false }
        }
        folderChooser?.let { app ->
            FolderChooser(
                app, folders,
                onPick = { f ->
                    saveFolders(folders.map { if (it.id == f.id && app.key !in it.keys) it.copy(keys = it.keys + app.key) else it })
                    folderChooser = null
                },
                onNew = { newFolder("Folder", listOf(app.key)); folderChooser = null },
                onClose = { folderChooser = null },
            )
        }
        SettingsScreen(
            visible = showSettings, widgets = widgets,
            cfg = cfg, tick = tick, popupDark = popupDark,
            onPopupDark = { popupDark = it; popupThemePrefs.edit().putBoolean("dark", it).apply() },
            onCfg = { cfg = it; prefs.save(it) },
            onBgPicked = { bgVer++; cfg = cfg.copy(clockStyle = "image").also { prefs.save(it) } },
            onClearBg = {
                clockBgFile(ctx).delete()
                clockGifFile(ctx).delete()
                bgVer++
                cfg = cfg.copy(clockStyle = "glass").also { prefs.save(it) }
            },
            onResetOrder = { order = emptyList(); prefs.setOrder(emptyList()); prefs.setPositions(emptyMap()); posTick++ },
            onResetDock = { dockKeys = null; prefs.clearDock() },
            hidden = apps.filter { it.key in hidden }, onUnhide = { unhide(it.key) },
            onFontPicked = { fontVer++; cfg = cfg.copy(font = "custom").also { prefs.save(it) } },
            onClearFont = {
                fontFile(ctx).delete()
                fontVer++
                cfg = cfg.copy(font = "ios").also { prefs.save(it) }
            },
            onClose = { showSettings = false },
        )
        if (showPicker) {
            WidgetPicker(
                widgets, curPage, clockTopY, !cfg.showClock,
                { cfg = cfg.copy(showClock = true).also { prefs.save(it) } },
            ) { showPicker = false }
        }
        styleItem?.let { si ->
            WidgetStyleDialog(si, { widgets.update(it) }) { styleItem = null }
        }
    }
    }
    }
}

// ---------------------------------------------------------------- layar utama

/** Bagi aplikasi ke halaman; sel yang tertutup widget dilewati (ikon mengalir di sekitar widget). */
var enterTick by mutableIntStateOf(0)

private var posTick by mutableIntStateOf(0)

private fun layoutPages(
    rest: List<AppInfo>, cols: Int, rows: Int, rows0: Int, cellW: Float, cellH: Float, cellH0: Float, headerH: Float,
    widgets: List<WidgetItem>, pos: Map<String, Pair<Int, Int>>,
): List<List<AppInfo?>> {
    fun size(p: Int) = cols * (if (p == 0) rows0 else rows)
    fun free(p: Int, cell: Int): Boolean {
        val cx = (cell % cols) * cellW
        val h = if (p == 0) cellH0 else cellH
        val cy = (if (p == 0) headerH else 0f) + (cell / cols) * h
        return widgets.none {
            it.page == p && it.x + 6f < cx + cellW && it.x + it.w - 6f > cx && it.y + 6f < cy + h && it.y + it.h - 6f > cy
        }
    }
    val placed = HashMap<Pair<Int, Int>, AppInfo>()
    val waiting = ArrayList<AppInfo>()
    rest.forEach { a ->
        val s = pos[a.key]
        if (s != null && s.first in 0..59 && s.second < size(s.first) && s !in placed && free(s.first, s.second)) placed[s] = a
        else waiting += a
    }
    var p = 0
    var c = 0
    var n = 0
    while (n < waiting.size && p < 60) {
        if (c >= size(p)) { p++; c = 0; continue }
        if ((p to c) !in placed && free(p, c)) placed[p to c] = waiting[n++]
        c++
    }
    val last = maxOf(placed.keys.maxOfOrNull { it.first } ?: 0, widgets.maxOfOrNull { it.page } ?: 0)
    return (0..last).map { page ->
        val max = placed.keys.filter { it.first == page }.maxOfOrNull { it.second } ?: -1
        (0..max).map { placed[page to it] }
    }
}

@Composable
private fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.height(24.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { n ->
            val a by animateFloatAsState(if (n == current) .95f else .35f, tween(220), label = "dot")
            Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White.copy(a)))
        }
    }
}

/** Tahan area kosong (tanpa ikon/widget) untuk masuk mode edit. Ikon mengonsumsi sentuhannya sendiri, jadi tidak ikut terpicu. */
@Composable
private fun Modifier.onEmptyLongPress(enabled: Boolean, onLong: () -> Unit): Modifier {
    val cb by rememberUpdatedState(onLong)
    return if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            var cancelled = false
            val r = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (!cancelled) {
                    val e = awaitPointerEvent()
                    val ch = e.changes.firstOrNull { it.id == down.id }
                    if (ch == null || ch.isConsumed || !ch.pressed ||
                        (ch.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) cancelled = true
                }
            }
            if (r == null) cb()
        }
    }
}

/**
 * Layar utama ala iOS: halaman aplikasi + widget yang bebas digeser, jam/banner (bisa dihapus), dock.
 * Tahan area kosong = mode edit. Tahan ikon lalu geser = pindah, seret ke tepi = pindah halaman, seret ke dock = sematkan.
 */
@Composable
fun StandardHome(
    rest: List<AppInfo>, dock: List<AppInfo>, cfg: Cfg, clockBg: ImageBitmap?, ctl: WidgetController,
    edit: Boolean, setEdit: (Boolean) -> Unit, onStyleWidget: (WidgetItem) -> Unit, onRemoveClock: () -> Unit,
    onPage: (Int) -> Unit, onSearch: () -> Unit, onSettings: () -> Unit, onLaunch: (AppInfo) -> Unit,
    onMenu: (AppInfo) -> Unit, onDock: (List<AppInfo>) -> Unit, onReorder: (String, String) -> Unit, onStack: (AppInfo, AppInfo) -> String?,
    modifier: Modifier = Modifier,
) {
    val bounds = remember { HashMap<String, Rect>() }
    val prefs = LocalContext.current.applicationContext.let { c -> remember { Prefs(c) } }
    var saved by remember(posTick) { mutableStateOf(prefs.positions()) }
    val grids = remember { HashMap<Int, Rect>() } // kiri, atas, lebar sel, tinggi sel
    val stack = rememberUpdatedState(onStack)
    val dropCell = remember { arrayOfNulls<(AppInfo, Offset, Boolean) -> Unit>(1) }
    val pageScope = rememberCoroutineScope()
    val slots = remember { HashMap<String, Rect>() }
    var dockRect by remember { mutableStateOf<Rect?>(null) }
    var dragApp by remember { mutableStateOf<AppInfo?>(null) }
    var dragFromDock by remember { mutableStateOf(false) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var dragMoved by remember { mutableStateOf(false) }
    var rootW by remember { mutableFloatStateOf(0f) }
    val restKeys = rememberUpdatedState(rest.map { it.key }.toSet())
    val reorderNow = rememberUpdatedState(onReorder)
    val editNow by rememberUpdatedState(edit)
    val pageNow by rememberUpdatedState(onPage)
    val editT by animateFloatAsState(if (edit) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 300f), label = "editT")

    val launchGuard: (AppInfo) -> Unit = { a -> if (!editNow || a.isFolder) onLaunch(a) }

    val startDrag: (AppInfo, Boolean, Offset) -> Unit = { a, fromDock, pos ->
        dragApp = a; dragFromDock = fromDock; dragStart = pos; dragPos = pos; dragMoved = false
    }
    val finishDrop: (Offset) -> Unit = fin@{ pos ->
        val app = dragApp ?: return@fin
        val moved = dragMoved
        val fromDock = dragFromDock
        dragApp = null
        if (!moved) { onMenu(app); return@fin }
        val dr = dockRect
        if (cfg.showDock && dr != null && dr.contains(pos)) {
            if (app.isFolder) return@fin
            val others = dock.filter { it.key != app.key }
            val idx = others.count { (bounds[it.key]?.center?.x ?: 0f) < pos.x }
            if (fromDock || dock.size < cfg.dockMax) onDock(others.take(idx) + app + others.drop(idx))
        } else {
            dropCell[0]?.invoke(app, pos, fromDock)
            if (fromDock) onDock(dock.filter { it.key != app.key })
        }
    }
    val finishRef by rememberUpdatedState(finishDrop)

    val density = LocalDensity.current
    val edgePx = with(density) { 36.dp.toPx() }
    val edge by remember {
        derivedStateOf {
            if (dragApp == null) 0 else if (dragPos.x < edgePx) -1 else if (dragPos.x > rootW - edgePx) 1 else 0
        }
    }
    Box(
        modifier.fillMaxSize()
            .onSizeChanged { rootW = it.width.toFloat() }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (dragApp != null) {
                            val ch = ev.changes.first()
                            ev.changes.forEach { it.consume() }
                            if (!ch.pressed) {
                                finishRef(ch.position)
                            } else {
                                dragPos = ch.position
                                if ((ch.position - dragStart).getDistance() > 16f) dragMoved = true
                            }
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragEnd = {
                        if (!editNow) {
                            if (dy > 120f) onSearch()
                        }
                    },
                ) { _, d -> dy += d }
            },
    ) {
        Column(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(vertical = 8.dp)
                .padding(top = if (edit) 52.dp else 0.dp)
        ) {
            // tata letak berpindah sekali saja; gerak halusnya lewat translasi (tanpa hitung ulang tiap frame)
            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().graphicsLayer {
                    translationY = (editT - (if (edit) 1f else 0f)) * 52.dp.toPx()
                },
            ) {
                val dotsH = 24.dp
                val pageH = maxHeight - dotsH
                val areaW = maxWidth - 36.dp
                val fullH = pageH + (if (edit) 52.dp else 0.dp)
                val gapV = cfg.rowGap
                val natural = cfg.iconSize.dp + (if (cfg.showLabel) (cfg.labelSize * 1.4f + 6f).dp else 0.dp)
                val rowsEff = if (gapV <= 0) cfg.rows else (fullH / (natural + gapV.dp)).toInt().coerceIn(1, 10)
                val cellH = if (gapV <= 0) pageH / rowsEff else natural + gapV.dp
                val cellHFull = if (gapV <= 0) fullH / rowsEff else natural + gapV.dp
                val topWidget = ctl.items.filter { it.page == 0 && it.y < 20f && it.w > areaW.value * .7f }.maxOfOrNull { it.y + it.h }
                val headerH = if (cfg.showClock) clockCardHeight(cfg) + 8.dp else topWidget?.let { (it + 8f).dp } ?: 0.dp
                val minCell = if (gapV > 0) natural + gapV.dp else cfg.iconSize.dp + if (cfg.showLabel) (cfg.labelSize * 1.6f + 16f).dp else 12.dp
                val rows0 = ((fullH - headerH) / minCell).toInt().coerceIn(1, rowsEff)
                val cellH0 = if (gapV > 0) cellH else if (headerH > 0.dp) (pageH - headerH) / rows0 else cellH
                val cellH0Full = if (gapV > 0) cellHFull else if (headerH > 0.dp) (fullH - headerH) / rows0 else cellHFull
                val wItems = ctl.items
                val pages = remember(rest, wItems, cfg.cols, rowsEff, rows0, areaW, cellHFull, cellH0Full, headerH, saved) {
                    layoutPages(rest, cfg.cols, rowsEff, rows0, areaW.value / cfg.cols, cellHFull.value, cellH0Full.value, headerH.value, wItems, saved)
                }
                // simpan posisi setiap ikon agar celah kosong tetap kosong
                LaunchedEffect(pages) {
                    val m = HashMap(saved)
                    pages.forEachIndexed { p, l -> l.forEachIndexed { c, a -> if (a != null && a.key !in m) m[a.key] = p to c } }
                    if (m != saved) { saved = m; prefs.setPositions(m) }
                }
                // saat menyeret, sediakan satu halaman kosong tambahan
                val pageCount = pages.size + if (dragApp != null) 1 else 0
                val pager = rememberPagerState(initialPage = 0) { pageCount }
                LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { pageNow(it) } }

                SideEffect {
                    dropCell[0] = drop@{ app, at, fromDock ->
                        val p = pager.currentPage
                        val g = grids[p] ?: return@drop
                        val col = ((at.x - g.left) / g.width).toInt().coerceIn(0, cfg.cols - 1)
                        val row = ((at.y - g.top) / g.height).toInt().coerceIn(0, (if (p == 0) rows0 else rowsEff) - 1)
                        val cell = row * cfg.cols + col
                        val other = pages.getOrNull(p)?.getOrNull(cell)
                        if (other?.key == app.key) return@drop
                        // dilepas tepat di tengah ikon lain = gabung jadi folder
                        val fx = (at.x - g.left) / g.width - col
                        val fy = (at.y - g.top) / g.height - row
                        if (other != null && !app.isFolder && fx in .25f.. .75f && fy in .15f.. .75f) {
                            val folderKey = stack.value(other, app)
                            val nm = HashMap(saved)
                            nm.remove(app.key)
                            if (folderKey != null) { nm.remove(other.key); nm[folderKey] = p to cell }
                            saved = nm
                            prefs.setPositions(nm)
                            return@drop
                        }
                        val m = HashMap(saved)
                        val old = if (fromDock) null else m[app.key]
                        if (other != null) { if (old != null) m[other.key] = old else m.remove(app.key) }
                        if (other == null || old != null) m[app.key] = p to cell
                        saved = m
                        prefs.setPositions(m)
                    }
                }
                // seret ke tepi layar = pindah halaman
                LaunchedEffect(edge) {
                    if (edge != 0) {
                        while (true) {
                            delay(650)
                            val t = (pager.currentPage + edge).coerceIn(0, pageCount - 1)
                            if (t != pager.currentPage) pager.animateScrollToPage(t)
                        }
                    }
                }

                // pager selebar layar (tanpa padding) agar halaman tidak terpotong saat digeser
                HorizontalPager(
                    state = pager,
                    beyondBoundsPageCount = 1,
                    modifier = Modifier.fillMaxSize().padding(bottom = dotsH),
                    verticalAlignment = Alignment.Top,
                    flingBehavior = PagerDefaults.flingBehavior(
                        state = pager,
                        snapAnimationSpec = spring(
                            dampingRatio = 0.82f,
                            stiffness = (120000f / cfg.pageAnimDuration).coerceIn(150f, 900f),
                        ),
                    ),
                ) { i ->
                    Box(
                        Modifier.fillMaxSize()
                            .graphicsLayer {
                                val offset = (pager.currentPage - i) + pager.currentPageOffsetFraction
                                val distance = abs(offset).coerceIn(0f, 1f)
                                if (!cfg.pageAnimEnabled || cfg.pageAnimStyle == "none") {
                                    alpha = 1f
                                    scaleX = 1f; scaleY = 1f
                                    translationX = 0f
                                    rotationY = 0f
                                } else when (cfg.pageAnimStyle) {
                                    "fade" -> {
                                        alpha = 1f - 0.72f * distance
                                        val scale = 0.96f + 0.04f * (1f - distance)
                                        scaleX = scale; scaleY = scale
                                        translationX = 0f
                                        rotationY = 0f
                                    }
                                    "3d" -> {
                                        alpha = 1f - 0.18f * distance
                                        val scale = 1f - 0.04f * distance
                                        scaleX = scale; scaleY = scale
                                        translationX = -offset * size.width * 0.06f
                                        rotationY = offset * 18f
                                    }
                                    else -> {
                                        // halaman sebelah baru tampak perlahan saat digeser (tidak muncul mendadak)
                                        alpha = (1f - distance * 1.5f).coerceIn(0f, 1f)
                                        val scale = 1f - 0.05f * distance
                                        scaleX = scale; scaleY = scale
                                        translationX = 0f
                                        rotationY = 0f
                                    }
                                }
                            }
                            .onEmptyLongPress(!edit) { setEdit(true) }
                    ) {
                        Box(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                            Column(Modifier.fillMaxSize()) {
                                if (i == 0 && !cfg.showClock && headerH > 0.dp) Spacer(Modifier.height(headerH))
                                if (i == 0 && cfg.showClock) {
                                    ClockCard(cfg, clockBg, edit, onSettings, onRemoveClock)
                                    Spacer(Modifier.height(8.dp))
                                }
                                IconGrid(
                                    list = pages.getOrElse(i) { emptyList() }, cfg = cfg, cellH = if (i == 0) cellH0 else cellH,
                                    onLaunch = launchGuard, onBadge = onMenu, bounds = bounds, dragKey = dragApp?.key,
                                    onHold = { a, pos -> startDrag(a, false, pos) }, slots = slots,
                                    onGrid = { grids[i] = it },
                                )
                            }
                            ctl.items.filter { it.page == i }.forEach { wi ->
                                key(wi.uid) {
                                    WidgetFrame(wi, areaW.value, pageH.value, edit, ctl, onStyleWidget) { np ->
                                        pageScope.launch { delay(160); pager.animateScrollToPage(np) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (cfg.showDots) PageDots(pageCount, pager.currentPage, Modifier.align(Alignment.BottomCenter))
            }
            if (cfg.showDock) {
                DockBar(
                    dock, cfg, launchGuard, onMenu, bounds, { dockRect = it },
                    { a, pos -> startDrag(a, true, pos) }, dragApp?.key, Modifier.padding(horizontal = 18.dp),
                )
            }
        }
        dragApp?.let { a -> DragGhost(a, cfg.iconSize.dp) { dragPos } }
    }
}

@Composable
fun DragGhost(app: AppInfo, size: Dp, pos: () -> Offset) {
    val ctx = LocalContext.current.applicationContext
    val bmp by produceState<ImageBitmap?>(IconCache.peek(app.key), app.key) {
        if (!app.isFolder) value = IconCache.get(ctx, app)
    }
    val half = with(LocalDensity.current) { (size / 2).roundToPx() }
    Box(
        Modifier.offset { IntOffset(pos().x.roundToInt() - half, pos().y.roundToInt() - half) }
            .size(size).graphicsLayer { scaleX = 1.18f; scaleY = 1.18f; alpha = 0.92f },
    ) {
        if (app.isFolder) FolderIcon(app, size)
        else bmp?.let {
            Image(
                it, null,
                Modifier.fillMaxSize().clip(LocalIconShape.current),
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}

/** Grid rapi: lebar sel = lebar halaman / kolom, tinggi sel = tinggi halaman / baris. Sel null = kosong (tertutup widget). */
@Composable
private fun Modifier.slideTo(target: IntOffset): Modifier {
    val anim = remember { androidx.compose.animation.core.Animatable(target, IntOffset.VectorConverter) }
    LaunchedEffect(target) {
        if (anim.targetValue != target) anim.animateTo(target, spring(dampingRatio = 0.82f, stiffness = 520f))
    }
    return this.offset { anim.value }
}

/** Grid rapi: tiap ikon punya posisi sendiri dan meluncur halus saat urutan berubah (pindah, sembunyikan, hapus). */
@Composable
fun IconGrid(
    list: List<AppInfo?>, cfg: Cfg, cellH: Dp, onLaunch: (AppInfo) -> Unit, onBadge: (AppInfo) -> Unit,
    bounds: MutableMap<String, Rect>, dragKey: String?, onHold: (AppInfo, Offset) -> Unit,
    slots: MutableMap<String, Rect>? = null, modifier: Modifier = Modifier,
    onGrid: ((Rect) -> Unit)? = null,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cellW = maxWidth / cfg.cols
        val want = cfg.iconSize.dp
        val fit = cellW - 14.dp
        val icon = if (want < fit) want else fit
        val dens = LocalDensity.current
        val cw = with(dens) { cellW.roundToPx() }
        val ch = with(dens) { cellH.roundToPx() }
        val rowsUsed = (list.size + cfg.cols - 1) / cfg.cols
        // Slot tetap (tanpa animasi) dipakai untuk mendeteksi sasaran drop, supaya ikon yang sedang meluncur
        // tidak dikira sasaran dan memicu susun ulang yang melompat ke atas.
        val origin = remember { FloatArray(3) { 1f } }
        val listNow by rememberUpdatedState(list)
        val colsNow by rememberUpdatedState(cfg.cols)
        val fillSlots: () -> Unit = {
            val sm = slots
            if (sm != null) listNow.forEachIndexed { i, a ->
                if (a != null) {
                    val sc = origin[2]
                    val l = origin[0] + (i % colsNow) * cw * sc
                    val t = origin[1] + (i / colsNow) * ch * sc
                    sm[a.key] = Rect(l, t, l + cw * sc, t + ch * sc)
                }
            }
        }
        SideEffect { fillSlots() }
        DisposableEffect(Unit) {
            onDispose { slots?.let { sm -> listNow.forEach { a -> if (a != null) sm.remove(a.key) } } }
        }
        Box(
            Modifier.fillMaxWidth().height(cellH * rowsUsed).onGloballyPositioned { c ->
                val b = c.boundsInRoot()
                origin[0] = b.left; origin[1] = b.top
                origin[2] = if (c.size.width > 0) b.width / c.size.width else 1f
                fillSlots()
                // posisi tanpa pemotongan layar, supaya tetap benar untuk grid kosong
                val at = c.positionInRoot()
                onGrid?.invoke(Rect(at.x, at.y, at.x + cw * origin[2], at.y + ch * origin[2]))
            },
        ) {
            list.forEachIndexed { i, a ->
                if (a != null) {
                    key(a.key) {
                        val target = IntOffset((i % cfg.cols) * cw, (i / cfg.cols) * ch)
                        Box(Modifier.size(cellW, cellH).slideTo(target), contentAlignment = Alignment.Center) {
                            AppIcon(
                                app = a, size = icon, label = cfg.showLabel,
                                onClick = { onLaunch(a) }, onLong = {},
                                bounds = bounds, hidden = dragKey == a.key,
                                onDragStart = { pos -> onHold(a, pos) }, badge = { onBadge(a) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DockBar(
    dock: List<AppInfo>, cfg: Cfg, onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit,
    bounds: MutableMap<String, Rect>? = null, onRect: ((Rect) -> Unit)? = null,
    onHold: ((AppInfo, Offset) -> Unit)? = null, dragKey: String? = null, modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth()
            .onGloballyPositioned { onRect?.invoke(it.boundsInRoot()) }
            .glass(RoundedCornerShape(34.dp), cfg.dockAlpha)
            .padding(horizontal = 14.dp, vertical = cfg.dockPadV.dp)
            .heightIn(min = cfg.dockIcon.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dock.forEach { a ->
            key(a.key) {
                AppIcon(
                    app = a, size = cfg.dockIcon.dp, label = false,
                    onClick = { onLaunch(a) }, onLong = { onLong(a) },
                    bounds = bounds, hidden = dragKey == a.key,
                    onDragStart = onHold?.let { h -> { pos: Offset -> h(a, pos) } },
                    badge = { onLong(a) },
                )
            }
        }
    }
}

@Composable
fun ClockCard(cfg: Cfg, bg: ImageBitmap?, edit: Boolean, onSettings: () -> Unit, onRemove: () -> Unit) {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }
    val timeFmt = remember(cfg.clock24) { DateTimeFormatter.ofPattern(if (cfg.clock24) "HH:mm" else "h:mm") }
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()) }
    val shape = RoundedCornerShape(cfg.clockRadius.dp)
    val txt = Color(cfg.clockTextColor)
    val base = Modifier.fillMaxWidth().height(clockCardHeight(cfg))
    val useImage = cfg.clockStyle == "image" && bg != null
    val styled = when {
        cfg.clockStyle == "color" -> base.clip(shape).background(Color(cfg.clockColor).copy(alpha = cfg.clockAlpha))
        useImage || cfg.clockStyle == "none" -> base.clip(shape)
        else -> base.glass(shape)
    }
    val align = when (cfg.clockAlign) {
        "center" -> Alignment.CenterHorizontally
        "end" -> Alignment.End
        else -> Alignment.Start
    }
    val vAlign = when (cfg.clockVAlign) {
        "top" -> Alignment.Top
        "bottom" -> Alignment.Bottom
        else -> Alignment.CenterVertically
    }
    val shadow = if (useImage) Shadow(Color.Black.copy(.45f), Offset(0f, 2f), 10f) else null
    Box(styled) {
        if (useImage && bg != null) {
            Image(bg, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            GifBanner(bg, Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(Color.Black.copy(cfg.clockDim)))
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = vAlign) {
            Column(
                Modifier.weight(1f).padding(end = if (cfg.clockAlign == "end") 44.dp else 0.dp),
                horizontalAlignment = align,
            ) {
                Text(
                    now.format(timeFmt), color = txt, fontSize = cfg.clockSize.sp, fontWeight = FontWeight.Light,
                    style = LocalTextStyle.current.copy(shadow = shadow),
                )
                if (cfg.showDate) {
                    Text(
                        now.format(dateFmt), color = txt.copy(alpha = .85f), fontSize = 16.sp,
                        style = LocalTextStyle.current.copy(shadow = shadow),
                    )
                }
            }
        }
        if (edit) {
            Box(Modifier.matchParentSize().border(1.5.dp, Color.White.copy(.85f), shape))
            Box(
                Modifier.align(Alignment.TopStart).padding(8.dp).size(28.dp).clip(CircleShape)
                    .background(EditBadge).border(1.dp, Color.White.copy(.6f), CircleShape).clickable { onRemove() },
                contentAlignment = Alignment.Center,
            ) { ModernGlyph("close", Color.White, 12.dp) }
        } else {
            if (!LocalEditMode.current) Box(
                Modifier.align(Alignment.TopEnd).padding(12.dp).size(38.dp).clip(CircleShape)
                    .background(Color.Black.copy(.32f)).clickable { onSettings() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(HionoIcons.Settings, "Pengaturan", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
fun DrawerLayer(
    apps: List<AppInfo>, p: () -> Float, searchOnly: Boolean, cfg: Cfg, blurred: Boolean, onClose: () -> Unit,
    onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit,
) {
    var q by remember { mutableStateOf("") }
    val list = remember(apps, q) {
        val t = q.trim()
        if (t.isEmpty()) (if (searchOnly) emptyList() else apps) else apps.filter { it.label.contains(t, true) }
    }
    Column(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = p().coerceIn(0f, 1f) }
            // saat ada popup di atas drawer, drawer ikut di-blur (hanya diam, jadi murah)
            .then(if (blurred) Modifier.safeBlur(20.dp) else Modifier)
            .background(Color.Black.copy(.66f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.systemBars)
            .imePadding(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().height(48.dp)
                .glass(RoundedCornerShape(24.dp), 0.16f).padding(horizontal = 16.dp)
                .pointerInput(Unit) {
                    var dy = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dy = 0f },
                        onDragEnd = { if (dy > 100f) onClose() },
                    ) { _, d -> dy += d }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(HionoIcons.Search, null, tint = Color.White.copy(.8f), modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 16.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { list.firstOrNull()?.let(onLaunch) }),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (q.isEmpty()) Text("Cari aplikasi", color = Color.White.copy(.55f), fontSize = 16.sp)
                    inner()
                },
            )
        }
        if (searchOnly && q.isBlank()) {
            Text(
                "Ketik untuk mencari aplikasi", color = Color.White.copy(.6f), fontSize = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center,
            )
        }
        LazyVerticalGrid(
            state = rememberLazyGridState(),
            columns = GridCells.Fixed(cfg.cols),
            modifier = Modifier.fillMaxWidth().weight(1f).fadeEdges(22.dp, 22.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            items(list, key = { it.key }, contentType = { 0 }) { a ->
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AppIcon(
                        app = a, size = cfg.iconSize.dp, label = cfg.showLabel,
                        onClick = { onLaunch(a) }, onLong = { onLong(a) },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- ikon, folder, popup

@Composable
fun FolderIcon(app: AppInfo, size: Dp) {
    val ctx = LocalContext.current.applicationContext
    val list = LocalFolderApps.current[app.cls].orEmpty().take(9)
    val iconShape = LocalIconShape.current
    val pop = remember { androidx.compose.animation.core.Animatable(.6f) }
    LaunchedEffect(app.key, list.size) { pop.snapTo(.8f); pop.animateTo(1f, spring(dampingRatio = .5f, stiffness = 400f)) }
    val minis by produceState(emptyList<ImageBitmap>(), list.map { it.key }) {
        value = list.map { IconCache.get(ctx, it) }
    }
    val pad = size * 0.12f
    val mini = size * 0.22f
    // ikon mini dipotong membulat rapi (bukan kotak) dengan jarak sama rata
    val miniShape = RoundedCornerShape(mini * 0.3f)
    Box(
        Modifier.size(size).graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(iconShape)
            .background(Color.Black.copy(.38f))
            .background(Brush.verticalGradient(listOf(Color.White.copy(.30f), Color.White.copy(.08f))))
            .border(0.8.dp, Brush.verticalGradient(listOf(Color.White.copy(.55f), Color.White.copy(.10f))), iconShape)
            .padding(pad),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            for (r in 0 until 3) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (c in 0 until 3) {
                        Box(Modifier.size(mini).clip(miniShape)) {
                            minis.getOrNull(r * 3 + c)?.let {
                                Image(it, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppIcon(
    app: AppInfo, size: Dp, label: Boolean, onClick: () -> Unit, onLong: () -> Unit,
    modifier: Modifier = Modifier, bounds: MutableMap<String, Rect>? = null, hidden: Boolean = false,
    onDragStart: ((Offset) -> Unit)? = null, badge: (() -> Unit)? = null,
    onDragMove: ((Offset) -> Unit)? = null, onDragEnd: ((Offset) -> Unit)? = null,
) {
    val ctx = LocalContext.current.applicationContext
    val folder = app.isFolder
    // langsung ambil dari cache (tanpa kedip); bila belum ada baru dipanggang di thread latar
    val bmp by produceState<ImageBitmap?>(if (folder) null else IconCache.peek(app.key), app.key) {
        if (!folder && value == null) value = IconCache.get(ctx, app)
    }
    val edit = LocalEditMode.current
    val removing = app.key in LocalRemovingApps.current
    val jig = LocalJiggle.current
    val lbl = LocalLabel.current
    val ph = remember(app.key) { if (app.key.hashCode() and 1 == 0) 1f else -1.2f }
    var pressed by remember { mutableStateOf(false) }
    val s = animateFloatAsState(
        if (pressed) 0.88f else 1f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "press",
    )
    val exitProgress = animateFloatAsState(
        if (removing) 0f else 1f, tween(280), label = "appHide",
    )
    val tap by rememberUpdatedState(onClick)
    val hold by rememberUpdatedState(onLong)
    val drag by rememberUpdatedState(onDragStart)
    val dragMove by rememberUpdatedState(onDragMove)
    val dragEnd by rememberUpdatedState(onDragEnd)
    val rectRef = remember { arrayOfNulls<Rect>(1) }
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(enterTick) {
        enter.snapTo(0f)
        // berurutan dari atas ke bawah
        kotlinx.coroutines.delay(((rectRef[0]?.top ?: 0f) / 9f).toLong().coerceIn(0L, 220L))
        enter.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 320f))
    }
    if (bounds != null) {
        DisposableEffect(app.key) { onDispose { bounds.remove(app.key) } }
    }
    Column(
        modifier
            .onGloballyPositioned { rectRef[0] = it.boundsInRoot(); bounds?.put(app.key, it.boundsInRoot()) }
            .graphicsLayer {
                val exitScale = 0.72f + 0.28f * exitProgress.value
                val inScale = 0.7f + 0.3f * enter.value
                scaleX = s.value * exitScale * inScale; scaleY = s.value * exitScale * inScale
                alpha = if (hidden) 0f else exitProgress.value * enter.value.coerceIn(0f, 1f)
                if (edit) rotationZ = jig.value * 1.8f * ph
            }
            .pointerInput(app.key) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // dikonsumsi agar long-press area kosong (mode edit) tidak ikut terpicu oleh ikon
                    down.consume()
                    pressed = true
                    try {
                        val limit = viewConfiguration.longPressTimeoutMillis
                        val up = withTimeoutOrNull(limit) { waitForUpOrCancellation() }
                        val elapsed = SystemClock.uptimeMillis() - down.uptimeMillis
                        if (up != null) {
                            if ((up.position - down.position).getDistance() < viewConfiguration.touchSlop * 2) {
                                rectRef[0]?.let {
                                    LaunchOrigin.rect = android.graphics.Rect(
                                        it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt(),
                                    )
                                }
                                tap()
                            }
                        } else if (elapsed >= limit - 30) {
                            pressed = false
                            val d = drag
                            if (d != null) {
                                d((rectRef[0]?.topLeft ?: bounds?.get(app.key)?.topLeft ?: Offset.Zero) + down.position)
                                while (true) {
                                    val e = awaitPointerEvent()
                                    val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                                    val pos = (rectRef[0]?.topLeft ?: bounds?.get(app.key)?.topLeft ?: Offset.Zero) + ch.position
                                    if (ch.pressed) dragMove?.invoke(pos) else {
                                        dragEnd?.invoke(pos)
                                        break
                                    }
                                }
                            } else {
                                hold()
                                while (true) {
                                    val e = awaitPointerEvent()
                                    if (e.changes.all { !it.pressed || it.isConsumed }) break
                                }
                            }
                        }
                    } finally {
                        pressed = false
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size)) {
            val b = bmp
            if (folder) {
                FolderIcon(app, size)
            } else if (b != null) {
                // bitmap sudah squircle + anti-alias -> tidak perlu clip per ikon (lebih ringan saat scroll)
                Image(b, null, Modifier.fillMaxSize().clip(LocalIconShape.current), filterQuality = FilterQuality.Medium)
            } else {
                Box(Modifier.fillMaxSize().clip(SquircleShape).background(Color.White.copy(.10f)))
            }
            if (edit && badge != null) {
                Box(
                    Modifier.align(Alignment.TopStart).offset((-5).dp, (-5).dp).size(22.dp).clip(CircleShape)
                        .background(Color(0xF2E5E5EA)).border(0.5.dp, Color.Black.copy(.12f), CircleShape)
                        .clickable { badge() },
                    contentAlignment = Alignment.Center,
                ) { ModernGlyph("minus", Color(0xFF1C1C1E), 13.dp) }
            }
        }
        if (label) {
            Spacer(Modifier.height(6.dp))
            Text(
                app.label, color = lbl.color, fontSize = lbl.size.sp, maxLines = 1,
                fontWeight = if (lbl.bold) FontWeight.SemiBold else FontWeight.Medium,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = LocalTextStyle.current.copy(shadow = if (lbl.color.luminance() > 0.5f) Shadow(Color.Black.copy(.6f), Offset(0f, 1f), 4f) else null),
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

class MenuAction(val text: String, val color: Color = Color.Unspecified, val run: () -> Unit)

private fun Modifier.noRipple(onClick: () -> Unit): Modifier = composed {
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() }
}

@Composable
fun AppMenu(app: AppInfo, actions: List<MenuAction>, onDismiss: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val t = animateFloatAsState(if (shown) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 420f), label = "menuIn")
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = t.value.coerceIn(0f, 1f) }.liquidScrim().noRipple { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(264.dp)
                .graphicsLayer {
                    scaleX = 0.88f + 0.12f * t.value
                    scaleY = 0.88f + 0.12f * t.value
                }
                .popupGlass(RoundedCornerShape(24.dp), 0.92f)
                .noRipple {}
                .padding(top = 4.dp, bottom = 8.dp)
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app, 36.dp, false, {}, {})
                Spacer(Modifier.width(12.dp))
                Text(
                    app.label, color = themeText(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            actions.forEach { a -> MenuItem(a.text, a.color) { a.run(); onDismiss() } }
        }
    }
}

@Composable
private fun ModernGlyph(kind: String, color: Color, size: Dp) {
    androidx.compose.material3.Icon(HionoIcons.of(if (kind == "add") "plus" else kind), null, tint = color, modifier = Modifier.size(size))
}

@Composable
private fun BarIconPill(kind: String, onClick: () -> Unit) {
    Box(Modifier.size(38.dp).glass(CircleShape, 0.2f).clickable { onClick() }, contentAlignment = Alignment.Center) {
        ModernGlyph(kind, Color.White, 17.dp)
    }
}

@Composable
private fun BarPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier.height(34.dp).glass(RoundedCornerShape(17.dp), 0.2f).clickable { onClick() }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium) }
}

/** Bilah mode edit: tombol tambah (widget / folder), Pengaturan, Selesai. */
@Composable
fun EditBar(onAdd: () -> Unit, onSettings: () -> Unit, onDone: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarIconPill("plus", onAdd)
        Spacer(Modifier.width(8.dp))
        BarPill("Pengaturan", onSettings)
        Spacer(Modifier.weight(1f))
        BarPill("Selesai", onDone)
    }
}

@Composable
fun AddMenu(onWidget: () -> Unit, onFolder: () -> Unit, onClose: () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val t = animateFloatAsState(if (shown) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 450f), label = "addIn")
    Box(Modifier.fillMaxSize().noRipple { onClose() }) {
        Column(
            Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 14.dp, top = 54.dp).width(220.dp)
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = 0.8f + 0.2f * t.value; scaleY = 0.8f + 0.2f * t.value
                    alpha = t.value.coerceIn(0f, 1f)
                }
                .popupGlass(RoundedCornerShape(22.dp), 0.92f)
                .noRipple {}
                .padding(vertical = 6.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onWidget).padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModernGlyph("widgets", themeText(), 18.dp)
                Spacer(Modifier.width(12.dp))
                Text("Tambah widget", color = themeText(), fontSize = 15.sp)
            }
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onFolder).padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModernGlyph("folder", themeText(), 18.dp)
                Spacer(Modifier.width(12.dp))
                Text("Folder baru", color = themeText(), fontSize = 15.sp)
            }
        }
    }
}

@Composable
fun FolderView(
    folder: Folder, apps: List<AppInfo>, onRename: (String) -> Unit,
    onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit, onClose: () -> Unit,
    onDragOut: (AppInfo) -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val t by animateFloatAsState(if (shown) 1f else 0f, spring(dampingRatio = 0.78f, stiffness = 380f), label = "folderIn")
    var name by remember(folder.id) { mutableStateOf(folder.name) }
    var folderBounds by remember(folder.id) { mutableStateOf<Rect?>(null) }
    var draggingApp by remember { mutableStateOf<AppInfo?>(null) }
    var dragPosition by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = t.coerceIn(0f, 1f) }.liquidScrim().noRipple { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 26.dp).fillMaxWidth()
                .onGloballyPositioned { folderBounds = it.boundsInRoot() }
                .graphicsLayer { scaleX = 0.7f + 0.3f * t; scaleY = 0.7f + 0.3f * t },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicTextField(
                value = name, onValueChange = { name = it; onRename(it) }, singleLine = true,
                textStyle = TextStyle(
                    color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                ),
                cursorBrush = SolidColor(Color.White),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (name.isEmpty()) Text("Nama folder", color = Color.White.copy(.5f), fontSize = 30.sp)
                        inner()
                    }
                },
            )
            Text("${apps.size} aplikasi", color = Color.White.copy(.65f), fontSize = 13.sp)
            Spacer(Modifier.height(18.dp))
            Column(
                Modifier.fillMaxWidth().popupGlass(RoundedCornerShape(46.dp), 0.9f)
                    .noRipple {}.padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
            CompositionLocalProvider(LocalLabel provides LabelStyle(12, themeText(), false)) {
                Column(
                    Modifier.heightIn(min = 340.dp, max = 440.dp).fadeEdges(14.dp, 14.dp).verticalScroll(rememberScrollState())
                        .padding(vertical = 14.dp),
                ) {
                    apps.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp)) {
                            row.forEach { a ->
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    AppIcon(
                                        a, 62.dp, true, { onLaunch(a) }, { onLong(a) },
                                        onDragStart = { dragPosition = it; draggingApp = a },
                                        onDragMove = { dragPosition = it },
                                        onDragEnd = { p ->
                                            val outside = folderBounds?.inflate(40f)?.contains(p) == false
                                            draggingApp = null
                                            if (outside) onDragOut(a)
                                        },
                                    )
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    if (apps.isEmpty()) {
                        Text("Folder kosong", color = themeSub(), fontSize = 14.sp, modifier = Modifier.padding(20.dp))
                    }
                }
            }
            }
        }
        draggingApp?.let { DragGhost(it, 62.dp) { dragPosition } }
    }
}

@Composable
fun FolderEditor(candidates: List<AppInfo>, onCreate: (String, List<String>) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf("Folder") }
    var sel by remember { mutableStateOf(listOf<String>()) }
    Box(
        Modifier.fillMaxSize().liquidScrim(0.1f).noRipple { onClose() }
            .windowInsetsPadding(WindowInsets.systemBars).imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp).fillMaxWidth().popupGlass(RoundedCornerShape(28.dp), 0.94f)
                .noRipple {}.padding(16.dp)
        ) {
            Text("Folder baru", color = themeText(), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.fillMaxWidth().height(42.dp).fieldGlass(RoundedCornerShape(21.dp)).padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = name, onValueChange = { name = it }, singleLine = true,
                    textStyle = TextStyle(color = themeText(), fontSize = 16.sp),
                    cursorBrush = SolidColor(themeText()), modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text("Pilih aplikasi (${sel.size})", color = themeSub(), fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Column(Modifier.heightIn(max = 360.dp).fadeEdges(10.dp, 14.dp).verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
                candidates.forEach { a ->
                    val on = a.key in sel
                    val toggle = { sel = if (on) sel - a.key else sel + a.key }
                    Row(
                        Modifier.fillMaxWidth().noRipple { toggle() }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(a, 38.dp, false, { toggle() }, {})
                        Spacer(Modifier.width(12.dp))
                        Text(a.label, color = themeText(), fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1)
                        Box(
                            Modifier.size(22.dp).clip(CircleShape)
                                .background(if (on) themeText() else Color.Transparent)
                                .border(1.5.dp, if (on) themeText() else themeText().copy(.5f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (on) ModernGlyph("check", themeInverse(), 13.dp) }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp)).background(themeText().copy(.12f))
                        .clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) { Text("Batal", color = themeText(), fontSize = 15.sp) }
                Box(
                    Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp))
                        .background(if (sel.isEmpty()) themeText().copy(.25f) else themeText())
                        .clickable(enabled = sel.isNotEmpty()) { onCreate(name, sel) },
                    contentAlignment = Alignment.Center,
                ) { Text("Buat", color = themeInverse(), fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
}

@Composable
fun FolderChooser(
    app: AppInfo, folders: List<Folder>, onPick: (Folder) -> Unit, onNew: () -> Unit, onClose: () -> Unit,
) {
    Box(Modifier.fillMaxSize().liquidScrim(0.1f).noRipple { onClose() }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(280.dp).popupGlass(RoundedCornerShape(28.dp), 0.94f).noRipple {}.padding(vertical = 10.dp)
        ) {
            Text(
                "Masukkan ${app.label} ke...", color = themeText(), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Column(Modifier.heightIn(max = 320.dp).fadeEdges(8.dp, 8.dp).verticalScroll(rememberScrollState())) {
                folders.forEach { f -> MenuItem(f.name) { onPick(f) } }
            }
            Row(
                Modifier.fillMaxWidth().clickable { onNew() }.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ModernGlyph("plus", themeText(), 16.dp)
                Spacer(Modifier.width(10.dp))
                Text("Folder baru", color = themeText(), fontSize = 16.sp)
            }
        }
    }
}

@Composable
fun MenuItem(text: String, color: Color = Color.Unspecified, onClick: () -> Unit) {
    val tint = if (color == Color.Unspecified) themeText() else color
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = tint, fontSize = 15.sp, modifier = Modifier.weight(1f))
        MenuSymbol(text, tint)
    }
}

/** Simbol garis bergaya iOS, digambar sendiri (tanpa emoji atau Unicode). */
@Composable
private fun MenuSymbol(text: String, color: Color) {
    val kind = when {
        text.startsWith("Info") -> "info"
        text.startsWith("Sematkan") || text.startsWith("Lepas") -> "pin"
        text.startsWith("Masukkan") || text.contains("older") && !text.startsWith("Hapus") -> "folder"
        text.startsWith("Sembunyikan") -> "hide"
        text.startsWith("Copot") || text.startsWith("Hapus") -> "trash"
        else -> return
    }
    androidx.compose.material3.Icon(HionoIcons.of(kind), null, tint = color, modifier = Modifier.size(19.dp))
}
