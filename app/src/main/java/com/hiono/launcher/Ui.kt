@file:OptIn(ExperimentalFoundationApi::class)

package com.hiono.launcher

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Efek kaca: tint gelap tipis + gradasi putih + garis tepi berkilau. */
fun Modifier.glass(shape: Shape, a: Float = 0.16f, base: Float = 0.10f): Modifier = this
    .clip(shape)
    .background(Color.Black.copy(base))
    .background(Brush.verticalGradient(listOf(Color.White.copy(a * 1.7f), Color.White.copy(a * 0.7f))))
    .border(0.6.dp, Brush.verticalGradient(listOf(Color.White.copy(0.32f), Color.White.copy(0.03f))), shape)

@Composable
fun HionoApp(apps: List<AppInfo>, drawerOpen: Boolean, setDrawer: (Boolean) -> Unit, setBlur: (Int) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var mode by remember { mutableStateOf(prefs.mode()) }
    var showSettings by remember { mutableStateOf(false) }
    var dockKeys by remember { mutableStateOf(prefs.dock()) }
    val dock = remember(apps, dockKeys) {
        (dockKeys ?: defaultDock(ctx, apps)).mapNotNull { k -> apps.find { it.key == k } }.take(5)
    }
    var menuApp by remember { mutableStateOf<AppInfo?>(null) }
    val p by animateFloatAsState(if (drawerOpen) 1f else 0f, tween(300), label = "drawer")
    LaunchedEffect(p) { setBlur((p * 90).toInt()) }
    BackHandler(drawerOpen || menuApp != null || showSettings) {
        if (menuApp != null) menuApp = null else if (showSettings) showSettings = false else setDrawer(false)
    }
    val open: (AppInfo) -> Unit = { launchApp(ctx, it); setDrawer(false) }
    val std = mode == "standard"
    val lay = Modifier.graphicsLayer { alpha = 1f - p * 0.7f; scaleX = 1f - p * 0.05f; scaleY = 1f - p * 0.05f }

    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(.15f), Color.Black.copy(.35f))))
    ) {
        if (std) {
            val keys = dock.map { it.key }.toSet()
            StandardHome(
                apps.filter { it.key !in keys }, dock, { setDrawer(true) }, { showSettings = true },
                open, { menuApp = it }, lay,
            )
        } else {
            HomeLayer(dock, { setDrawer(true) }, { showSettings = true }, open, { menuApp = it }, lay)
        }
        if (p > 0.01f) DrawerLayer(apps, p, std, { setDrawer(false) }, open, { menuApp = it })
        menuApp?.let { app ->
            val keys = dock.map { it.key }
            val pinned = app.key in keys
            AppMenu(app, pinned, { menuApp = null }) {
                val n = if (pinned) keys - app.key else (keys + app.key).takeLast(5)
                prefs.setDock(n)
                dockKeys = n
            }
        }
        if (showSettings) SettingsSheet(mode, { mode = it; prefs.setMode(it) }, { showSettings = false })
    }
}

/** Mode Drawer: layar utama bersih, geser ke atas untuk semua aplikasi. */
@Composable
fun HomeLayer(
    dock: List<AppInfo>, onOpen: () -> Unit, onSettings: () -> Unit, onLaunch: (AppInfo) -> Unit,
    onLong: (AppInfo) -> Unit, modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragEnd = { if (dy < -120f) onOpen() },
                ) { _, d -> dy += d }
            },
    ) {
        ClockCard(onSettings)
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
        Spacer(Modifier.height(14.dp))
        DockBar(dock, onLaunch, onLong)
    }
}

/** Mode Standar: semua aplikasi di halaman layar utama ala iOS, geser kiri/kanan. Tarik ke bawah untuk cari. */
@Composable
fun StandardHome(
    rest: List<AppInfo>, dock: List<AppInfo>, onSearch: () -> Unit, onSettings: () -> Unit,
    onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit, modifier: Modifier = Modifier,
) {
    val pages = remember(rest) { listOf(rest.take(12)) + rest.drop(12).chunked(20) }
    val pager = rememberPagerState { pages.size }
    Column(
        modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(
                    onDragStart = { dy = 0f },
                    onDragEnd = { if (dy > 120f) onSearch() },
                ) { _, d -> dy += d }
            },
    ) {
        HorizontalPager(state = pager, modifier = Modifier.weight(1f).fillMaxWidth()) { i ->
            Column(Modifier.fillMaxWidth()) {
                if (i == 0) {
                    ClockCard(onSettings)
                    Spacer(Modifier.height(22.dp))
                } else {
                    Spacer(Modifier.height(28.dp))
                }
                IconGrid(pages[i], onLaunch, onLong)
            }
        }
        if (pages.size > 1) {
            Row(
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                repeat(pages.size) { n ->
                    Box(
                        Modifier.size(7.dp).clip(CircleShape)
                            .background(Color.White.copy(if (n == pager.currentPage) .95f else .35f))
                    )
                }
            }
        }
        DockBar(dock, onLaunch, onLong)
    }
}

@Composable
fun IconGrid(list: List<AppInfo>, onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        list.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { a -> AppIcon(a, 60.dp, true, { onLaunch(a) }, { onLong(a) }, Modifier.weight(1f)) }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun DockBar(dock: List<AppInfo>, onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit) {
    if (dock.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(34.dp), 0.2f).padding(14.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        dock.forEach { a -> AppIcon(a, 58.dp, false, { onLaunch(a) }, { onLong(a) }) }
    }
}

@Composable
fun ClockCard(onSettings: () -> Unit) {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 24.dp).glass(RoundedCornerShape(30.dp)).padding(22.dp)) {
        Column(Modifier.weight(1f)) {
            Text(
                now.format(DateTimeFormatter.ofPattern("HH:mm")),
                color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Light,
            )
            Text(
                now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())),
                color = Color.White.copy(.8f), fontSize = 16.sp,
            )
        }
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(.18f)).clickable { onSettings() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Settings, "Pengaturan", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun DrawerLayer(
    apps: List<AppInfo>, p: Float, searchOnly: Boolean, onClose: () -> Unit,
    onLaunch: (AppInfo) -> Unit, onLong: (AppInfo) -> Unit,
) {
    var q by remember { mutableStateOf("") }
    val list = remember(apps, q) {
        val t = q.trim()
        if (t.isEmpty()) (if (searchOnly) emptyList() else apps) else apps.filter { it.label.contains(t, true) }
    }
    Column(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = p; translationY = (1f - p) * 160.dp.toPx() }
            .background(Color.Black.copy(.25f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .windowInsetsPadding(WindowInsets.systemBars)
            .imePadding(),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().height(48.dp)
                .glass(RoundedCornerShape(24.dp)).padding(horizontal = 16.dp)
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
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(list, key = { it.key }) { a ->
                AppIcon(a, 62.dp, true, { onLaunch(a) }, { onLong(a) }, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun AppIcon(
    app: AppInfo, size: Dp, label: Boolean, onClick: () -> Unit, onLong: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current.applicationContext
    val bmp by produceState<ImageBitmap?>(null, app.key) { value = IconCache.get(ctx, app) }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.88f else 1f, tween(120), label = "press")
    val shape = RoundedCornerShape(size * 0.225f)
    Column(
        modifier.graphicsLayer { scaleX = s; scaleY = s }
            .combinedClickable(interactionSource = src, indication = null, onClick = onClick, onLongClick = onLong),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(size).shadow(5.dp, shape).clip(shape)
                .background(Color.Black.copy(.18f))
                .background(Brush.verticalGradient(listOf(Color.White.copy(.30f), Color.White.copy(.10f))))
                .drawWithContent {
                    drawContent()
                    // Kilau liquid glass: highlight diagonal atas-kiri, sheen atas, pantulan lembut bawah
                    drawRect(
                        Brush.linearGradient(
                            0f to Color.White.copy(.42f), .45f to Color.White.copy(.08f), 1f to Color.Transparent,
                            start = Offset.Zero, end = Offset(this.size.width, this.size.height),
                        )
                    )
                    drawRect(Brush.verticalGradient(0f to Color.White.copy(.18f), .45f to Color.Transparent))
                    drawRect(Brush.verticalGradient(.62f to Color.Transparent, 1f to Color.White.copy(.18f)))
                }
        ) {
            bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.96f) }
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
    fun go(i: Intent) { runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(.4f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(270.dp).glass(RoundedCornerShape(28.dp), 0.14f, 0.45f)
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
                go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.pkg}")))
                onDismiss()
            }
            MenuItem(if (pinned) "Lepas dari dock" else "Sematkan di dock") { onPin(); onDismiss() }
            MenuItem("Copot pemasangan", Color(0xFFFF6B6B)) {
                go(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}")))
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


@Composable
fun SettingsSheet(mode: String, onMode: (String) -> Unit, onDismiss: () -> Unit) {
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(.4f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(300.dp).glass(RoundedCornerShape(28.dp), 0.14f, 0.45f)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(vertical = 12.dp)
        ) {
            Text(
                "Mode tampilan", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            ModeRow("Standar", "Semua aplikasi di layar utama, seperti iOS", mode == "standard") { onMode("standard") }
            ModeRow("Drawer", "Layar utama bersih, geser ke atas untuk semua aplikasi", mode == "drawer") { onMode("drawer") }
        }
    }
}

@Composable
fun ModeRow(title: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            Text(sub, color = Color.White.copy(.65f), fontSize = 12.sp)
        }
        if (selected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}
