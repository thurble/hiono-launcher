@file:OptIn(ExperimentalFoundationApi::class)

package com.hiono.launcher

import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Efek kaca ringan (untuk dock, kartu jam, bar pencarian). */
fun Modifier.glass(shape: Shape, a: Float = 0.16f, base: Float = 0.17f): Modifier = this
    .clip(shape)
    .background(Color.Black.copy(base))
    .background(Brush.verticalGradient(listOf(Color.White.copy(a * 1.7f), Color.White.copy(a * 0.7f))))
    .border(0.6.dp, Brush.verticalGradient(listOf(Color.White.copy(0.32f), Color.White.copy(0.03f))), shape)

/** True bila blur lintas-jendela sistem aktif (Android 12+, bukan mode hemat baterai). Bila tidak, skrim dibuat lebih pekat. */
val LocalBlurOk = staticCompositionLocalOf { true }

/**
 * Panel popup ala iOS liquid glass: pekat (minimal 80%), kilau di atas, rim terang tipis.
 * Opasitas rendah dari pemanggil lama otomatis dinaikkan supaya tidak tembus pandang.
 */
fun Modifier.popupGlass(shape: Shape, opacity: Float = 0.92f): Modifier = this
    .clip(shape)
    .background(Color(0xFF1C1C1E).copy(opacity.coerceIn(0.80f, 0.98f)))
    .background(Brush.verticalGradient(listOf(Color.White.copy(.17f), Color.White.copy(.04f), Color.Transparent)))
    .border(
        0.8.dp,
        Brush.verticalGradient(listOf(Color.White.copy(.46f), Color.White.copy(.07f), Color.White.copy(.18f))),
        shape,
    )

/**
 * Skrim di belakang popup/drawer: gelap kebiruan, makin pekat ke bawah. [strength] menambah kepekatan.
 * Tanpa blur sistem skrim otomatis lebih pekat agar isi tetap terbaca dan tidak "bolong".
 */
@Composable
fun Modifier.liquidScrim(strength: Float = 0f): Modifier {
    val extra = strength + if (LocalBlurOk.current) 0f else 0.20f
    val tint = Color(0xFF0A0B10)
    return background(
        Brush.verticalGradient(
            listOf(tint.copy((0.60f + extra).coerceAtMost(0.96f)), tint.copy((0.74f + extra).coerceAtMost(0.97f))),
        ),
    )
}

@Composable
fun HionoApp(
    apps: List<AppInfo>, drawerOpen: Boolean, tick: Int, widgets: WidgetController, blurOk: Boolean,
    setDrawer: (Boolean) -> Unit, setBlur: (Int) -> Unit,
) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var cfg by remember { mutableStateOf(prefs.cfg()) }
    var showSettings by remember { mutableStateOf(false) }
    var showPicker by remember { mutableStateOf(false) }
    var styleItem by remember { mutableStateOf<WidgetItem?>(null) }
    var editWidgets by remember { mutableStateOf(false) }
    var dockKeys by remember { mutableStateOf(prefs.dock()) }
    var order by remember { mutableStateOf(prefs.order()) }
    var bgVer by remember { mutableIntStateOf(0) }
    var menuApp by remember { mutableStateOf<AppInfo?>(null) }
    // gambar banner dimuat di thread latar (dulu di main thread -> patah-patah)
    val clockBg by produceState<ImageBitmap?>(null, bgVer) {
        value = withContext(Dispatchers.IO) { loadClockBg(ctx) }
    }

    val ordered = remember(apps, order) {
        val idx = order.withIndex().associate { it.value to it.index }
        apps.sortedWith(compareBy<AppInfo>({ idx[it.key] ?: Int.MAX_VALUE }, { it.label.lowercase() }))
    }
    val dock = remember(apps, dockKeys, cfg.dockMax) {
        (dockKeys ?: defaultDock(ctx, apps)).mapNotNull { k -> apps.find { it.key == k } }.take(cfg.dockMax)
    }
    val rest = remember(ordered, dock) {
        val s = dock.map { it.key }.toSet()
        ordered.filter { it.key !in s }
    }

    val popup = showSettings || menuApp != null || showPicker || styleItem != null
    val pAnim = animateFloatAsState(if (drawerOpen) 1f else 0f, tween(300), label = "drawer")
    val dimAnim = animateFloatAsState(if (popup) 1f else 0f, tween(220), label = "popupDim")
    val drawerVisible by remember { derivedStateOf { pAnim.value > 0.01f } }
    val setBlurNow by rememberUpdatedState(setBlur)
    // Blur wallpaper (jendela) ikut animasi buka/tutup, bertahap per 6px supaya WindowManager tidak dibanjiri update.
    LaunchedEffect(Unit) {
        snapshotFlow { (maxOf(pAnim.value, dimAnim.value) * 80f / 6f).roundToInt() * 6 }
            .distinctUntilChanged()
            .collect { setBlurNow(it) }
    }
    BackHandler(drawerOpen || popup || editWidgets) {
        when {
            styleItem != null -> styleItem = null
            showPicker -> showPicker = false
            menuApp != null -> menuApp = null
            showSettings -> showSettings = false
            editWidgets -> editWidgets = false
            else -> setDrawer(false)
        }
    }

    fun saveDock(l: List<AppInfo>) {
        val k = l.map { it.key }
        prefs.setDock(k)
        dockKeys = k
    }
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

    val open: (AppInfo) -> Unit = { launchApp(ctx, it); setDrawer(false) }
    val std = cfg.mode == "standard"
    // Blur Compose (RenderEffect) hanya aktif saat ada popup. Dibaca lewat lambda agar tidak recompose tiap frame.
    val blurOn = popup && Build.VERSION.SDK_INT >= 31
    val lay = remember(blurOn) {
        val m = Modifier.graphicsLayer {
            val p = pAnim.value
            alpha = 1f - p * 0.85f
            scaleX = 1f - p * 0.06f
            scaleY = 1f - p * 0.06f
        }
        if (blurOn) m.blur(22.dp) else m
    }
    val bgBrush = remember { Brush.verticalGradient(listOf(Color.Black.copy(.15f), Color.Black.copy(.35f))) }

    CompositionLocalProvider(LocalBlurOk provides blurOk) {
    Box(Modifier.fillMaxSize().background(bgBrush)) {
        if (std) {
            StandardHome(
                rest = rest, dock = dock, cfg = cfg, clockBg = clockBg, ctl = widgets,
                editWidgets = editWidgets, setEdit = { editWidgets = it },
                onAddWidget = { showPicker = true }, onStyleWidget = { styleItem = it },
                onSearch = { setDrawer(true) }, onSettings = { showSettings = true },
                onLaunch = open, onMenu = { menuApp = it },
                onDock = { saveDock(it) }, onReorder = { a, b -> reorder(a, b) }, modifier = lay,
            )
        } else {
            HomeLayer(
                dock, cfg, clockBg, widgets, editWidgets, { editWidgets = it },
                { showPicker = true }, { styleItem = it },
                { setDrawer(true) }, { showSettings = true }, open, { menuApp = it }, lay,
            )
        }
        if (drawerVisible) DrawerLayer(ordered, { pAnim.value }, std, cfg, blurOn, { setDrawer(false) }, open) { menuApp = it }
        menuApp?.let { app ->
            val pinned = dock.any { it.key == app.key }
            AppMenu(app, pinned, { menuApp = null }) {
                if (pinned) saveDock(dock.filter { it.key != app.key })
                else if (dock.size < cfg.dockMax) saveDock(dock + app)
            }
        }
        if (showSettings) {
            SettingsScreen(
                cfg = cfg, tick = tick,
                onCfg = { cfg = it; prefs.save(it) },
                onBgPicked = { bgVer++; cfg = cfg.copy(clockStyle = "image").also { prefs.save(it) } },
                onClearBg = {
                    clockBgFile(ctx).delete()
                    bgVer++
                    cfg = cfg.copy(clockStyle = "glass").also { prefs.save(it) }
                },
                onResetOrder = { order = emptyList(); prefs.setOrder(emptyList()) },
                onResetDock = { dockKeys = null; prefs.clearDock() },
                onAddWidget = { showPicker = true },
                onClose = { showSettings = false },
            )
        }
        if (showPicker) WidgetPicker(widgets) { showPicker = false }
        styleItem?.let { si ->
            WidgetStyleDialog(si, { widgets.update(it) }) { styleItem = null }
        }
    }
    }
}

/** Mode Drawer: layar utama bersih (jam + pencarian + dock), geser kanan = widget, geser ke atas = semua aplikasi. */
@Composable
fun HomeLayer(
    dock: List<AppInfo>, cfg: Cfg, clockBg: ImageBitmap?, ctl: WidgetController,
    editWidgets: Boolean, setEdit: (Boolean) -> Unit, onAddWidget: () -> Unit, onStyleWidget: (WidgetItem) -> Unit,
    onOpen: () -> Unit, onSettings: () -> Unit,
    onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit, modifier: Modifier = Modifier,
) {
    val pager = rememberPagerState(initialPage = 1) { 2 }
    Column(
        modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(horizontal = 18.dp, vertical = 8.dp)
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragEnd = { if (dy < -120f) onOpen() },
                ) { _, d -> dy += d }
            },
    ) {
        HorizontalPager(
            state = pager, userScrollEnabled = !editWidgets,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { i ->
            if (i == 0) {
                WidgetPage(ctl, editWidgets, setEdit, onAddWidget, onStyleWidget)
            } else {
                Column(Modifier.fillMaxSize()) {
                    ClockCard(cfg, clockBg, onSettings)
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).width(38.dp).height(4.dp)
                            .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(.5f))
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        Modifier.fillMaxWidth().height(46.dp).glass(RoundedCornerShape(23.dp))
                            .clickable { onOpen() }.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Search, null, tint = Color.White.copy(.8f), modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Cari aplikasi", color = Color.White.copy(.7f), fontSize = 15.sp)
                    }
                }
            }
        }
        PageDots(2, pager.currentPage, Modifier.align(Alignment.CenterHorizontally))
        if (cfg.showDock) {
            DockBar(dock, cfg, onLaunch, onLong)
        }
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
            Box(
                Modifier.size(7.dp).clip(CircleShape)
                    .background(Color.White.copy(if (n == current) .95f else .35f))
            )
        }
    }
}

/**
 * Mode Standar: halaman widget (kiri) + halaman aplikasi ala iOS.
 * Tahan ikon lalu geser untuk memindah (ikon lain bergeser otomatis), seret ke tepi layar untuk pindah halaman,
 * seret ke dock untuk menyematkan, lepas tanpa menggeser untuk membuka menu.
 */
@Composable
fun StandardHome(
    rest: List<AppInfo>, dock: List<AppInfo>, cfg: Cfg, clockBg: ImageBitmap?, ctl: WidgetController,
    editWidgets: Boolean, setEdit: (Boolean) -> Unit, onAddWidget: () -> Unit, onStyleWidget: (WidgetItem) -> Unit,
    onSearch: () -> Unit, onSettings: () -> Unit, onLaunch: (AppInfo) -> Unit, onMenu: (AppInfo) -> Unit,
    onDock: (List<AppInfo>) -> Unit, onReorder: (String, String) -> Unit, modifier: Modifier = Modifier,
) {
    val bounds = remember { HashMap<String, Rect>() }
    var dockRect by remember { mutableStateOf<Rect?>(null) }
    var dragApp by remember { mutableStateOf<AppInfo?>(null) }
    var dragFromDock by remember { mutableStateOf(false) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var dragMoved by remember { mutableStateOf(false) }
    var rootW by remember { mutableFloatStateOf(0f) }
    val restKeys = rememberUpdatedState(rest.map { it.key }.toSet())
    val reorderNow = rememberUpdatedState(onReorder)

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
            val others = dock.filter { it.key != app.key }
            val idx = others.count { (bounds[it.key]?.center?.x ?: 0f) < pos.x }
            if (fromDock || dock.size < cfg.dockMax) onDock(others.take(idx) + app + others.drop(idx))
        } else if (fromDock) {
            onDock(dock.filter { it.key != app.key })
        }
    }
    val finishRef by rememberUpdatedState(finishDrop)

    // Dihitung lewat derivedStateOf supaya menyeret ikon TIDAK me-recompose seluruh layar tiap frame.
    val density = LocalDensity.current
    val edgePx = with(density) { 56.dp.toPx() }
    val edge by remember {
        derivedStateOf {
            if (dragApp == null) 0 else if (dragPos.x < edgePx) -1 else if (dragPos.x > rootW - edgePx) 1 else 0
        }
    }
    val hoverKey by remember {
        derivedStateOf {
            val a = dragApp
            if (a == null || !dragMoved || dockRect?.contains(dragPos) == true) null
            else bounds.entries.firstOrNull { it.key != a.key && it.value.contains(dragPos) }?.key
        }
    }
    LaunchedEffect(hoverKey) {
        val k = hoverKey ?: return@LaunchedEffect
        delay(150)
        val a = dragApp ?: return@LaunchedEffect
        if (k in restKeys.value) reorderNow.value(a.key, k)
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
                    onDragEnd = { if (dy > 120f) onSearch() },
                ) { _, d -> dy += d }
            },
    ) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val dotsH = 24.dp
                val pageH = maxHeight - dotsH
                // tinggi tiap baris dibagi rata -> ikon selalu rapi & tidak menumpuk
                val cellH = pageH / cfg.rows
                val clockH = clockCardHeight(cfg) + 8.dp
                val rows0 = ((pageH - clockH) / cellH).toInt().coerceIn(1, cfg.rows)
                val p0 = cfg.cols * rows0
                val ps = cfg.cols * cfg.rows
                val appPages = remember(rest, p0, ps) { listOf(rest.take(p0)) + rest.drop(p0).chunked(ps) }
                val pageCount = appPages.size + 1
                val pager = rememberPagerState(initialPage = 1) { pageCount }

                // seret ke tepi layar = pindah halaman
                LaunchedEffect(edge) {
                    if (edge != 0) {
                        while (true) {
                            delay(650)
                            val t = (pager.currentPage + edge).coerceIn(1, pageCount - 1)
                            if (t != pager.currentPage) pager.animateScrollToPage(t)
                        }
                    }
                }

                HorizontalPager(
                    state = pager, userScrollEnabled = !editWidgets,
                    modifier = Modifier.fillMaxSize().padding(bottom = dotsH),
                    verticalAlignment = Alignment.Top,
                ) { i ->
                    if (i == 0) {
                        WidgetPage(ctl, editWidgets, setEdit, onAddWidget, onStyleWidget)
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            if (i == 1) {
                                ClockCard(cfg, clockBg, onSettings)
                                Spacer(Modifier.height(8.dp))
                            }
                            IconGrid(
                                list = appPages.getOrElse(i - 1) { emptyList() }, cfg = cfg, cellH = cellH,
                                onLaunch = onLaunch, bounds = bounds, dragKey = dragApp?.key,
                                onHold = { a, pos -> startDrag(a, false, pos) },
                            )
                        }
                    }
                }
                PageDots(pageCount, pager.currentPage, Modifier.align(Alignment.BottomCenter))
            }
            if (cfg.showDock) {
                DockBar(
                    dock, cfg, onLaunch, onMenu, bounds, { dockRect = it },
                    { a, pos -> startDrag(a, true, pos) }, dragApp?.key,
                )
            }
        }
        dragApp?.let { a -> DragGhost(a, cfg.iconSize.dp) { dragPos } }
    }
}

@Composable
fun DragGhost(app: AppInfo, size: Dp, pos: () -> Offset) {
    val ctx = LocalContext.current.applicationContext
    val bmp by produceState(IconCache.peek(app.key), app.key) { value = IconCache.get(ctx, app) }
    val half = with(LocalDensity.current) { (size / 2).roundToPx() }
    bmp?.let {
        Image(
            it, null,
            Modifier.offset { IntOffset(pos().x.roundToInt() - half, pos().y.roundToInt() - half) }
                .size(size).graphicsLayer { scaleX = 1.18f; scaleY = 1.18f; alpha = 0.92f },
        )
    }
}

/** Grid rapi: lebar sel = lebar halaman / kolom, tinggi sel = tinggi halaman / baris, ikon di tengah sel. */
@Composable
fun IconGrid(
    list: List<AppInfo>, cfg: Cfg, cellH: Dp, onLaunch: (AppInfo) -> Unit,
    bounds: MutableMap<String, Rect>, dragKey: String?, onHold: (AppInfo, Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cellW = maxWidth / cfg.cols
        val want = cfg.iconSize.dp
        val fit = cellW - 14.dp
        val icon = if (want < fit) want else fit
        Column {
            list.chunked(cfg.cols).forEach { row ->
                Row(Modifier.fillMaxWidth().height(cellH)) {
                    row.forEach { a ->
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            AppIcon(
                                app = a, size = icon, label = cfg.showLabel,
                                onClick = { onLaunch(a) }, onLong = {},
                                bounds = bounds, hidden = dragKey == a.key,
                                onDragStart = { pos -> onHold(a, pos) },
                            )
                        }
                    }
                    repeat(cfg.cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun DockBar(
    dock: List<AppInfo>, cfg: Cfg, onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit,
    bounds: MutableMap<String, Rect>? = null, onRect: ((Rect) -> Unit)? = null,
    onHold: ((AppInfo, Offset) -> Unit)? = null, dragKey: String? = null,
) {
    Row(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { onRect?.invoke(it.boundsInRoot()) }
            .glass(RoundedCornerShape(34.dp), cfg.dockAlpha)
            .padding(14.dp)
            .heightIn(min = cfg.dockIcon.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        dock.forEach { a ->
            AppIcon(
                app = a, size = cfg.dockIcon.dp, label = false,
                onClick = { onLaunch(a) }, onLong = { onLong(a) },
                bounds = bounds, hidden = dragKey == a.key,
                onDragStart = onHold?.let { h -> { pos: Offset -> h(a, pos) } },
            )
        }
    }
}

@Composable
fun ClockCard(cfg: Cfg, bg: ImageBitmap?, onSettings: () -> Unit) {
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
            Box(Modifier.matchParentSize().background(Color.Black.copy(cfg.clockDim)))
        }
        // jam dan teks berada DI ATAS banner
        Row(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = vAlign) {
            Column(
                Modifier.weight(1f).padding(end = if (cfg.clockAlign == "end") 44.dp else 0.dp),
                horizontalAlignment = align,
            ) {
                Text(
                    now.format(timeFmt), color = txt, fontSize = cfg.clockSize.sp, fontWeight = FontWeight.Light,
                    style = TextStyle(shadow = shadow),
                )
                if (cfg.showDate) {
                    Text(
                        now.format(dateFmt), color = txt.copy(alpha = .85f), fontSize = 16.sp,
                        style = TextStyle(shadow = shadow),
                    )
                }
            }
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(12.dp).size(38.dp).clip(CircleShape)
                .background(Color.Black.copy(.32f)).clickable { onSettings() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Settings, "Pengaturan", tint = Color.White, modifier = Modifier.size(20.dp))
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
            .graphicsLayer {
                val v = p()
                alpha = v
                translationY = (1f - v) * 120.dp.toPx()
                val sc = 1.04f - 0.04f * v
                scaleX = sc; scaleY = sc
            }
            // saat ada popup di atas drawer, drawer ikut di-blur (hanya diam, jadi murah)
            .then(if (blurred) Modifier.blur(20.dp) else Modifier)
            .liquidScrim(0.02f)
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
            Icon(Icons.Default.Search, null, tint = Color.White.copy(.8f), modifier = Modifier.size(20.dp))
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
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 32.dp),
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

@Composable
fun AppIcon(
    app: AppInfo, size: Dp, label: Boolean, onClick: () -> Unit, onLong: () -> Unit,
    modifier: Modifier = Modifier, bounds: MutableMap<String, Rect>? = null, hidden: Boolean = false,
    onDragStart: ((Offset) -> Unit)? = null,
) {
    val ctx = LocalContext.current.applicationContext
    // langsung ambil dari cache (tanpa kedip); bila belum ada baru dipanggang di thread latar
    val bmp by produceState(IconCache.peek(app.key), app.key) {
        if (value == null) value = IconCache.get(ctx, app)
    }
    var pressed by remember { mutableStateOf(false) }
    val s = animateFloatAsState(if (pressed) 0.88f else 1f, tween(110), label = "press")
    val tap by rememberUpdatedState(onClick)
    val hold by rememberUpdatedState(onLong)
    val drag by rememberUpdatedState(onDragStart)
    if (bounds != null) {
        DisposableEffect(app.key) { onDispose { bounds.remove(app.key) } }
    }
    val shape = RoundedCornerShape(size * 0.225f)
    Column(
        modifier
            .onGloballyPositioned { bounds?.put(app.key, it.boundsInRoot()) }
            .graphicsLayer {
                scaleX = s.value; scaleY = s.value
                alpha = if (hidden) 0f else 1f
            }
            .pointerInput(app.key) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    try {
                        val limit = viewConfiguration.longPressTimeoutMillis
                        val up = withTimeoutOrNull(limit) { waitForUpOrCancellation() }
                        val elapsed = SystemClock.uptimeMillis() - down.uptimeMillis
                        if (up != null) {
                            if ((up.position - down.position).getDistance() < viewConfiguration.touchSlop * 2) tap()
                        } else if (elapsed >= limit - 30) {
                            pressed = false
                            val d = drag
                            if (d != null) d((bounds?.get(app.key)?.topLeft ?: Offset.Zero) + down.position)
                            else hold()
                            while (true) {
                                val e = awaitPointerEvent()
                                if (e.changes.all { !it.pressed || it.isConsumed }) break
                            }
                        }
                    } finally {
                        pressed = false
                    }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val b = bmp
        if (b != null) {
            // bitmap sudah squircle + anti-alias -> tidak perlu clip per ikon (lebih ringan saat scroll)
            Image(b, null, Modifier.size(size), filterQuality = FilterQuality.Medium)
        } else {
            Box(Modifier.size(size).clip(shape).background(Color.White.copy(.10f)))
        }
        if (label) {
            Spacer(Modifier.height(6.dp))
            Text(
                app.label, color = Color.White, fontSize = 11.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = TextStyle(shadow = Shadow(Color.Black.copy(.6f), Offset(0f, 1f), 4f)),
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}

@Composable
fun AppMenu(app: AppInfo, pinned: Boolean, onDismiss: () -> Unit, onPin: () -> Unit) {
    val ctx = LocalContext.current
    fun go(i: android.content.Intent) {
        runCatching { ctx.startActivity(i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val t = animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "menuIn")
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = t.value }.liquidScrim()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(270.dp)
                .graphicsLayer {
                    scaleX = 0.92f + 0.08f * t.value
                    scaleY = 0.92f + 0.08f * t.value
                }
                .shadow(28.dp, RoundedCornerShape(28.dp), clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                .popupGlass(RoundedCornerShape(28.dp), 0.92f)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(vertical = 10.dp)
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app, 44.dp, false, {}, {})
                Spacer(Modifier.width(12.dp))
                Text(
                    app.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            MenuItem("Info aplikasi") {
                go(android.content.Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${app.pkg}"),
                ))
                onDismiss()
            }
            MenuItem(if (pinned) "Lepas dari dock" else "Sematkan di dock") { onPin(); onDismiss() }
            MenuItem("Copot pemasangan", Color(0xFFFF6B6B)) {
                go(android.content.Intent(
                    android.content.Intent.ACTION_DELETE,
                    android.net.Uri.parse("package:${app.pkg}"),
                ))
                onDismiss()
            }
        }
    }
}

@Composable
fun MenuItem(text: String, color: Color = Color.White, onClick: () -> Unit) {
    Text(
        text, color = color, fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    )
}
