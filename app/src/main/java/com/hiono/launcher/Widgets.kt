package com.hiono.launcher

import android.app.Activity
import android.app.ActivityManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** kind: "sys" (widget bawaan HP / aplikasi) | "clock" | "analog" | "date" | "battery" | "storage" | "todo" | "photo" | "note". Ukuran & posisi dalam dp. */
data class WidgetItem(
    val uid: String,
    val kind: String,
    val appWidgetId: Int = -1,
    val x: Float = 0f,
    val y: Float = 0f,
    val w: Float = 160f,
    val h: Float = 120f,
    val text: String = "",
    val color: Long = 0xFFFFFFFFL,
    val bgAlpha: Float = 0.45f,
    val page: Int = 0,
)

fun encodeWidgets(l: List<WidgetItem>): String {
    val arr = JSONArray()
    l.forEach {
        arr.put(
            JSONObject()
                .put("uid", it.uid).put("kind", it.kind).put("id", it.appWidgetId)
                .put("x", it.x.toDouble()).put("y", it.y.toDouble())
                .put("w", it.w.toDouble()).put("h", it.h.toDouble())
                .put("text", it.text).put("color", it.color).put("bg", it.bgAlpha.toDouble())
                .put("page", it.page)
        )
    }
    return arr.toString()
}

fun decodeWidgets(s: String): List<WidgetItem> {
    val arr = JSONArray(s)
    return (0 until arr.length()).map { n ->
        val o = arr.getJSONObject(n)
        WidgetItem(
            uid = o.getString("uid"), kind = o.getString("kind"), appWidgetId = o.optInt("id", -1),
            x = o.optDouble("x", 0.0).toFloat(), y = o.optDouble("y", 0.0).toFloat(),
            w = o.optDouble("w", 160.0).toFloat(), h = o.optDouble("h", 120.0).toFloat(),
            text = o.optString("text", ""), color = o.optLong("color", 0xFFFFFFFFL),
            bgAlpha = o.optDouble("bg", 0.45).toFloat(), page = o.optInt("page", 0),
        )
    }.filter { it.kind == "sys" || it.kind == "clock" || it.kind == "banner" }
}

/** Mengurus AppWidgetHost (widget bawaan HP) + daftar widget yang ditempatkan di halaman widget. */
class WidgetController(private val activity: Activity, private val prefs: Prefs) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(activity)
    val host = AppWidgetHost(activity, HOST_ID)

    var items by mutableStateOf(prefs.widgets())
        private set

    private var pendingId = -1
    private var pendingPage = 0
    private var pendingTopY = 0f
    private var pendingInfo: AppWidgetProviderInfo? = null

    init {
        // pulihkan proses "tambah widget" yang terputus (mis. aplikasi dimatikan sistem saat layar izin/konfigurasi terbuka)
        prefs.pendingWidget()?.let { (id, comp) ->
            pendingId = id
            pendingInfo = runCatching {
                manager.installedProviders.firstOrNull { it.provider.flattenToString() == comp }
            }.getOrNull()
        }
    }

    fun start() { runCatching { host.startListening() } }
    fun stop() { runCatching { host.stopListening() } }

    fun providers(): List<AppWidgetProviderInfo> = runCatching {
        manager.installedProviders.filter {
            (it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0
        }
    }.getOrDefault(emptyList())

    private fun toast(msg: String) {
        runCatching { Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun save(l: List<WidgetItem>) {
        items = l
        prefs.setWidgets(l)
    }

    /** Posisi awal widget baru: di bawah widget terakhir pada halaman itu (atau di bawah jam/banner). */
    private fun nextY(page: Int, topY: Float): Float =
        maxOf(topY, items.filter { it.page == page }.maxOfOrNull { it.y + it.h + 12f } ?: 0f)

    fun update(i: WidgetItem) = save(items.map { if (it.uid == i.uid) i else it })

    /** Ubah isi teks widget (catatan / tugas / foto) tanpa menimpa gaya terbaru. */
    fun setText(uid: String, text: String) {
        if (items.none { it.uid == uid && it.text != text }) return
        save(items.map { if (it.uid == uid) it.copy(text = text) else it })
    }

    fun remove(i: WidgetItem) {
        if (i.kind == "sys" && i.appWidgetId >= 0) runCatching { host.deleteAppWidgetId(i.appWidgetId) }
        if (i.kind == "photo") runCatching { widgetPhotoFile(activity, i.uid).delete() }
        save(items.filter { it.uid != i.uid })
    }

    fun addBanner(height: Float) {
        if (items.any { it.kind == "banner" }) return
        val width = activity.resources.configuration.screenWidthDp - 36f
        save(items + WidgetItem(UUID.randomUUID().toString(), "banner", -1, 0f, 0f, width, height, page = 0))
    }

    fun addCustom(kind: String, page: Int, topY: Float) {
        val (w, h) = when (kind) {
            "clock" -> 220f to 120f
            "analog" -> 170f to 170f
            "date" -> 130f to 130f
            "battery" -> 170f to 90f
            "storage" -> 200f to 130f
            "todo" -> 230f to 210f
            "photo" -> 200f to 200f
            else -> 230f to 150f
        }
        save(items + WidgetItem(UUID.randomUUID().toString(), kind, -1, 0f, nextY(page, topY), w, h, page = page))
    }

    private fun setPending(id: Int, info: AppWidgetProviderInfo?) {
        pendingId = id
        pendingInfo = info
        if (id >= 0 && info != null) prefs.setPendingWidget(id, info.provider.flattenToString())
        else prefs.clearPendingWidget()
    }

    /** Alur resmi: alokasi id -> bind (minta izin bila perlu) -> konfigurasi (bila ada) -> tempatkan. */
    fun startAddSystem(info: AppWidgetProviderInfo, page: Int, topY: Float) {
        cancelPending()
        pendingPage = page
        pendingTopY = topY
        val id = runCatching { host.allocateAppWidgetId() }.getOrDefault(-1)
        if (id < 0) {
            toast("Widget ini tidak bisa ditambahkan")
            return
        }
        setPending(id, info)
        val allowed = runCatching { manager.bindAppWidgetIdIfAllowed(id, info.provider) }.getOrDefault(false)
        if (allowed) {
            configureOrFinish(id, info)
        } else {
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            val ok = runCatching { activity.startActivityForResult(i, REQ_BIND) }.isSuccess
            if (!ok) {
                cancelPending()
                toast("Layar izin widget tidak bisa dibuka")
            }
        }
    }

    /** true bila hasilnya milik widget. */
    fun handleResult(requestCode: Int, resultCode: Int): Boolean {
        if (requestCode == REQ_RECONFIG) return true
        if (requestCode != REQ_BIND && requestCode != REQ_CONFIG) return false
        val id = pendingId
        val info = pendingInfo
        if (id < 0) return true
        if (info == null) {
            cancelPending()
            return true
        }
        if (resultCode != Activity.RESULT_OK) {
            cancelPending()
            return true
        }
        if (requestCode == REQ_BIND) configureOrFinish(id, info) else finishAdd(id, info)
        return true
    }

    private fun configureOrFinish(id: Int, info: AppWidgetProviderInfo) {
        if (info.configure != null) {
            val ok = runCatching {
                host.startAppWidgetConfigureActivityForResult(activity, id, 0, REQ_CONFIG, null)
            }.isSuccess
            if (!ok) finishAdd(id, info)
        } else {
            finishAdd(id, info)
        }
    }

    private fun finishAdd(id: Int, info: AppWidgetProviderInfo) {
        val d = activity.resources.displayMetrics.density
        val w = (info.minWidth / d).coerceIn(120f, 360f)
        val h = (info.minHeight / d).coerceIn(90f, 420f)
        setPending(-1, null)
        save(items + WidgetItem(UUID.randomUUID().toString(), "sys", id, 0f, nextY(pendingPage, pendingTopY), w, h, page = pendingPage))
    }

    private fun cancelPending() {
        if (pendingId >= 0) runCatching { host.deleteAppWidgetId(pendingId) }
        setPending(-1, null)
    }

    /** Widget sistem yang mendukung "konfigurasi ulang" (Android 9+). */
    fun canReconfigure(item: WidgetItem): Boolean {
        if (item.kind != "sys" || Build.VERSION.SDK_INT < 28) return false
        val info = runCatching { manager.getAppWidgetInfo(item.appWidgetId) }.getOrNull() ?: return false
        return info.configure != null &&
            (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0
    }

    fun reconfigure(item: WidgetItem) {
        val ok = runCatching {
            host.startAppWidgetConfigureActivityForResult(activity, item.appWidgetId, 0, REQ_RECONFIG, null)
        }.isSuccess
        if (!ok) toast("Widget ini tidak bisa dikonfigurasi ulang")
    }

    companion object {
        const val HOST_ID = 4242
        const val REQ_BIND = 7001
        const val REQ_CONFIG = 7002
        const val REQ_RECONFIG = 7003
    }
}

private val FMT_DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())
private val FMT_DAY = DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())
private val FMT_NUM = DateTimeFormatter.ofPattern("d")
private val FMT_MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
private val FMT_24 = DateTimeFormatter.ofPattern("HH:mm")

@Composable
private fun Text2(
    s: String, modifier: Modifier = Modifier, size: Int = 15, weight: FontWeight = FontWeight.Normal,
    color: Color = Color.Unspecified, align: TextAlign? = null,
) {
    androidx.compose.material3.Text(
        s, modifier = modifier, color = if (color == Color.Unspecified) Color.White else color,
        fontSize = size.sp, fontWeight = weight, textAlign = align,
    )
}

@Composable
private fun Pill(label: String, onClick: () -> Unit) {
    Box(
        Modifier.height(34.dp).fieldGlass(RoundedCornerShape(17.dp)).clickable { onClick() }.padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text2(label, size = 13, color = themeText()) }
}

@Composable
fun WidgetFrame(
    item: WidgetItem, areaW: Float, areaH: Float, edit: Boolean,
    ctl: WidgetController, onStyle: (WidgetItem) -> Unit, onPageMove: (Int) -> Unit = {},
) {
    val dens = LocalDensity.current.density
    var live by remember(item) { mutableStateOf(item) }
    var dragging by remember(item.uid) { mutableStateOf(false) }
    val shape = RoundedCornerShape(22.dp)
    val canCfg = remember(item.appWidgetId) { item.kind == "sys" && ctl.canReconfigure(item) }
    val w = live.w.coerceIn(90f, maxOf(areaW, 90f))
    val h = live.h.coerceIn(64f, 900f)
    val x = if (dragging) live.x.coerceIn(-w * 0.6f, areaW - w * 0.4f) else live.x.coerceIn(0f, maxOf(areaW - w, 0f))
    val y = live.y.coerceIn(0f, maxOf(areaH - h, 0f))
    // Posisi mengikuti jari tanpa jeda saat diseret, lalu kembali halus dengan pegas saat dilepas.
    val settledX by animateFloatAsState(
        targetValue = x,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 300f),
        label = "widgetSettleX",
    )
    val settledY by animateFloatAsState(
        targetValue = y,
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 300f),
        label = "widgetSettleY",
    )
    val displayX = if (dragging) x else settledX
    val displayY = if (dragging) y else settledY
    // animasi muncul (pegas) saat widget baru ditambahkan
    val appear = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(enterTick) {
        appear.snapTo(0f)
        appear.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.82f, stiffness = 260f))
    }

    Box(
        Modifier.offset { IntOffset((displayX * dens).roundToInt(), (displayY * dens).roundToInt()) }.size(w.dp, h.dp)
            .graphicsLayer {
                val a = appear.value
                scaleX = 0.8f + 0.2f * a
                scaleY = 0.8f + 0.2f * a
                alpha = a.coerceIn(0f, 1f)
            }
    ) {
        WidgetContent(item.copy(w = w, h = h), ctl)
        if (edit) {
            Box(
                Modifier.matchParentSize().clip(shape)
                    .background(Color.Black.copy(.22f))
                    .border(1.5.dp, Color.White.copy(.85f), shape)
                    .pointerInput(item.uid) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                // seret melewati tepi kiri/kanan = pindah ke halaman sebelah
                                val cx = live.x + live.w / 2f
                                val np = when {
                                    cx < 0f -> item.page - 1
                                    cx > areaW -> item.page + 1
                                    else -> item.page
                                }.coerceAtLeast(0)
                                val maxX = maxOf(areaW - live.w, 0f)
                                if (np != item.page) {
                                    val moved = live.copy(page = np, x = if (np > item.page) 0f else maxX)
                                    ctl.update(moved)
                                    onPageMove(np)
                                } else ctl.update(live.copy(x = live.x.coerceIn(0f, maxX)))
                            },
                            onDragCancel = { dragging = false; ctl.update(live.copy(x = live.x.coerceIn(0f, maxOf(areaW - live.w, 0f)))) },
                        ) { change, drag ->
                            change.consume()
                            live = live.copy(
                                x = (live.x + drag.x / dens).coerceIn(-live.w * 0.6f, areaW - live.w * 0.4f),
                                y = (live.y + drag.y / dens).coerceIn(0f, maxOf(areaH - live.h, 0f)),
                            )
                        }
                    }
            )
            // hapus
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(28.dp).clip(CircleShape)
                    .background(Color(0xFF48484A)).border(1.dp, Color.White.copy(.6f), CircleShape).clickable { ctl.remove(item) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Close, contentDescription = "Hapus widget", tint = Color.White, modifier = Modifier.size(15.dp)) }
            // konfigurasi ulang widget sistem (bila didukung)
            if (canCfg) {
                Box(
                    Modifier.align(Alignment.BottomStart).padding(6.dp).size(30.dp).clip(CircleShape)
                        .background(Color.White.copy(.92f)).clickable { ctl.reconfigure(item) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Settings, contentDescription = "Pengaturan widget", tint = Color.Black, modifier = Modifier.size(17.dp)) }
            }
            // ganti foto (widget Foto)
            if (item.kind == "photo") {
                val pick = rememberPhotoPicker(item, ctl)
                Box(
                    Modifier.align(Alignment.BottomStart).padding(6.dp).size(30.dp).clip(CircleShape)
                        .background(Color.White.copy(.92f)).clickable { pick() },
                    contentAlignment = Alignment.Center,
                ) { Text2("Foto", size = 10, color = Color.Black) }
            }
            // gaya (widget Hiono, kecuali Foto)
            if (item.kind != "sys" && item.kind != "photo") {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape)
                        .background(Color.White.copy(.92f)).clickable { onStyle(live) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Edit, contentDescription = "Ubah gaya widget", tint = Color.Black, modifier = Modifier.size(16.dp)) }
            }
            // ubah ukuran
            Box(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).size(30.dp).clip(CircleShape)
                    .background(Color.White.copy(.92f))
                    .pointerInput(item.uid) {
                        detectDragGestures(
                            onDragEnd = { ctl.update(live) },
                            onDragCancel = { ctl.update(live) },
                        ) { change, drag ->
                            change.consume()
                            live = live.copy(
                                w = (live.w + drag.x / dens).coerceIn(90f, maxOf(areaW - live.x, 90f)),
                                h = (live.h + drag.y / dens).coerceIn(64f, maxOf(areaH - live.y, 64f)),
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.Canvas(Modifier.size(12.dp)) {
                    val w = size.width
                    drawLine(Color.Black, androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(w, w), 2.dp.toPx())
                    drawLine(Color.Black, androidx.compose.ui.geometry.Offset(w, w / 4), androidx.compose.ui.geometry.Offset(w, w), 2.dp.toPx())
                    drawLine(Color.Black, androidx.compose.ui.geometry.Offset(w / 4, w), androidx.compose.ui.geometry.Offset(w, w), 2.dp.toPx())
                }
            }
        }
    }
}

@Composable
private fun WidgetContent(item: WidgetItem, ctl: WidgetController) {
    when (item.kind) {
        "sys" -> {
            // bungkus widget bawaan HP dengan kaca melengkung
            val (radius, alpha) = LocalWidgetGlass.current
            val sh = RoundedCornerShape(radius.dp)
            Box(
                Modifier.fillMaxSize().clip(sh)
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha + .08f), Color.White.copy(alpha * .5f))))
                    .border(1.dp, Color.White.copy(.35f), sh).padding(6.dp),
            ) { Box(Modifier.fillMaxSize().clip(RoundedCornerShape((radius - 6).coerceAtLeast(0).dp))) { SysWidget(item, ctl) } }
        }
        "banner" -> LocalBanner.current()
        "clock" -> ClockWidget(item)
        "analog" -> AnalogWidget(item)
        "date" -> DateWidget(item)
        "battery" -> BatteryWidget(item)
        "storage" -> StorageWidget(item)
        "todo" -> TodoWidget(item, ctl)
        "photo" -> PhotoWidget(item, ctl)
        else -> NoteWidget(item, ctl)
    }
}

@Composable
private fun CustomCard(item: WidgetItem, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxSize().clip(shape)
            .background(Color(0xFF1C1C1E).copy(alpha = item.bgAlpha))
            .background(Brush.verticalGradient(listOf(Color.White.copy(.10f), Color.White.copy(.02f))))
            .border(0.6.dp, Brush.verticalGradient(listOf(Color.White.copy(.30f), Color.White.copy(.04f))), shape)
            .padding(14.dp),
        content = content,
    )
}

@Composable
private fun SysWidget(item: WidgetItem, ctl: WidgetController) {
    val info = remember(item.appWidgetId) { runCatching { ctl.manager.getAppWidgetInfo(item.appWidgetId) }.getOrNull() }
    if (info == null) {
        CustomCard(item.copy(bgAlpha = 0.6f)) {
            Text2(
                "Widget tidak tersedia (aplikasinya mungkin sudah dihapus). Masuk mode Edit lalu hapus.",
                Modifier.align(Alignment.Center), 12, color = Color.White.copy(.8f), align = TextAlign.Center,
            )
        }
        return
    }
    val wDp = item.w.toInt()
    val hDp = item.h.toInt()
    val dens = LocalDensity.current.density
    AndroidView(
        factory = { c ->
            ctl.host.createView(c, item.appWidgetId, info).apply {
                setPadding(0, 0, 0, 0)
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) {
                        o.setRoundRect(0, 0, v.width, v.height, 22f * dens)
                    }
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
        update = { v: AppWidgetHostView ->
            v.updateAppWidgetSize(Bundle(), wDp, hDp, wDp, hDp)
        },
    )
}

@Composable
private fun ClockWidget(item: WidgetItem) {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
        }
    }
    val c = Color(item.color)
    CustomCard(item) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.Text(
                now.format(FMT_24), color = c, fontWeight = FontWeight.Light,
                fontSize = (item.h * 0.40f).coerceIn(22f, 72f).sp,
            )
            androidx.compose.material3.Text(
                now.format(FMT_DATE), color = c.copy(alpha = .8f), fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DateWidget(item: WidgetItem) {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L)
        }
    }
    val c = Color(item.color)
    CustomCard(item) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.Text(
                now.format(FMT_DAY).uppercase(), color = c.copy(alpha = .7f), fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
            androidx.compose.material3.Text(
                now.format(FMT_NUM), color = c, fontWeight = FontWeight.Light,
                fontSize = (item.h * 0.42f).coerceIn(26f, 72f).sp,
            )
            androidx.compose.material3.Text(
                now.format(FMT_MONTH), color = c.copy(alpha = .75f), fontSize = 11.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BatteryWidget(item: WidgetItem) {
    val ctx = LocalContext.current
    val bat by produceState(Pair(0, false)) {
        while (true) {
            val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lv = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val sc = (i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100).coerceAtLeast(1)
            val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            value = Pair(if (lv >= 0) lv * 100 / sc else 0, charging)
            delay(20_000L)
        }
    }
    val c = Color(item.color)
    CustomCard(item) {
        Column(Modifier.align(Alignment.Center).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.Text(
                "${bat.first}%", color = c, fontWeight = FontWeight.Light,
                fontSize = (item.h * 0.36f).coerceIn(22f, 56f).sp,
            )
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(c.copy(alpha = .22f))) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(bat.first / 100f).clip(RoundedCornerShape(4.dp))
                        .background(c.copy(alpha = if (bat.first <= 20 && !bat.second) .55f else .95f))
                )
            }
            Spacer(Modifier.height(4.dp))
            androidx.compose.material3.Text(
                if (bat.second) "Sedang mengisi" else "Baterai", color = c.copy(alpha = .75f), fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun NoteWidget(item: WidgetItem, ctl: WidgetController) {
    var t by remember(item.uid) { mutableStateOf(item.text) }
    LaunchedEffect(t) {
        delay(400)
        ctl.setText(item.uid, t)
    }
    val c = Color(item.color)
    CustomCard(item) {
        BasicTextField(
            value = t, onValueChange = { t = it },
            textStyle = TextStyle(color = c, fontSize = 15.sp),
            cursorBrush = SolidColor(c),
            modifier = Modifier.fillMaxSize(),
            decorationBox = { inner ->
                if (t.isEmpty()) {
                    androidx.compose.material3.Text("Ketuk untuk menulis catatan...", color = c.copy(alpha = .5f), fontSize = 15.sp)
                }
                inner()
            },
        )
    }
}

// ---------------------------------------------------------------- widget Hiono tambahan

@Composable
private fun AnalogWidget(item: WidgetItem) {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(1000L - System.currentTimeMillis() % 1000L + 15L)
        }
    }
    val c = Color(item.color)
    CustomCard(item) {
        Canvas(Modifier.fillMaxSize()) {
            val r = minOf(size.width, size.height) / 2f
            for (i in 0 until 12) {
                val major = i % 3 == 0
                val a = Math.toRadians(i * 30.0 - 90.0)
                val len = if (major) r * 0.15f else r * 0.07f
                val dx = cos(a).toFloat()
                val dy = sin(a).toFloat()
                drawLine(
                    c.copy(alpha = if (major) 0.95f else 0.45f),
                    Offset(center.x + (r - len) * dx, center.y + (r - len) * dy),
                    Offset(center.x + r * dx, center.y + r * dy),
                    strokeWidth = if (major) 3.5f else 1.8f, cap = StrokeCap.Round,
                )
            }
            val hourDeg = ((now.hour % 12) + now.minute / 60.0 + now.second / 3600.0) * 30.0
            val minDeg = (now.minute + now.second / 60.0) * 6.0
            val secDeg = now.second * 6.0
            drawHand(hourDeg, r * 0.50f, 6f, c)
            drawHand(minDeg, r * 0.74f, 4f, c)
            drawHand(secDeg, r * 0.82f, 2f, c.copy(alpha = .6f))
            drawCircle(c, radius = 5f, center = center)
        }
    }
}

private fun DrawScope.drawHand(deg: Double, len: Float, width: Float, color: Color) {
    val a = Math.toRadians(deg - 90.0)
    drawLine(
        color, center,
        Offset(center.x + len * cos(a).toFloat(), center.y + len * sin(a).toFloat()),
        strokeWidth = width, cap = StrokeCap.Round,
    )
}

private data class MemStat(val storUsed: Long, val storTotal: Long, val ramUsed: Long, val ramTotal: Long)

private fun readMem(ctx: Context): MemStat {
    val sf = StatFs(Environment.getDataDirectory().path)
    val total = sf.blockCountLong * sf.blockSizeLong
    val free = sf.availableBlocksLong * sf.blockSizeLong
    val mi = ActivityManager.MemoryInfo()
    (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
    return MemStat(total - free, total, mi.totalMem - mi.availMem, mi.totalMem)
}

private fun gb(bytes: Long): String = String.format(Locale.getDefault(), "%.1f", bytes / 1_000_000_000.0)

@Composable
private fun UsageRow(label: String, used: Long, total: Long, c: Color) {
    val f = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Text2(label, Modifier.weight(1f), 12, FontWeight.Medium, c)
            Text2("${gb(used)} / ${gb(total)} GB", size = 11, color = c.copy(alpha = .75f))
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(c.copy(alpha = .22f))) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(f).clip(RoundedCornerShape(4.dp))
                    .background(c.copy(alpha = if (f > 0.9f) .55f else .95f))
            )
        }
    }
}

@Composable
private fun StorageWidget(item: WidgetItem) {
    val ctx = LocalContext.current
    val st by produceState(MemStat(0L, 0L, 0L, 0L)) {
        while (true) {
            value = withContext(Dispatchers.IO) {
                runCatching { readMem(ctx) }.getOrDefault(MemStat(0L, 0L, 0L, 0L))
            }
            delay(30_000L)
        }
    }
    val c = Color(item.color)
    CustomCard(item) {
        Column(
            Modifier.align(Alignment.Center).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            UsageRow("Penyimpanan", st.storUsed, st.storTotal, c)
            UsageRow("RAM", st.ramUsed, st.ramTotal, c)
        }
    }
}

/** Format teks tugas: satu baris per tugas, "1|teks" = selesai, "0|teks" = belum. */
private fun parseTodo(t: String): List<Pair<Boolean, String>> =
    t.split("\n")
        .filter { it.length >= 2 && (it[0] == '0' || it[0] == '1') && it[1] == '|' }
        .map { (it[0] == '1') to it.substring(2) }

private fun encodeTodo(l: List<Pair<Boolean, String>>): String =
    l.joinToString("\n") { (if (it.first) "1|" else "0|") + it.second.replace("\n", " ") }

@Composable
private fun TodoWidget(item: WidgetItem, ctl: WidgetController) {
    var rows by remember(item.uid) { mutableStateOf(parseTodo(item.text)) }
    LaunchedEffect(rows) {
        delay(350)
        ctl.setText(item.uid, encodeTodo(rows))
    }
    val c = Color(item.color)
    CustomCard(item) {
        Column(Modifier.fillMaxSize()) {
            Text2("Daftar tugas", size = 13, weight = FontWeight.SemiBold, color = c.copy(alpha = .7f))
            Spacer(Modifier.height(6.dp))
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                rows.forEachIndexed { i, row ->
                    val done = row.first
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(20.dp).clip(CircleShape)
                                .background(if (done) c else Color.Transparent)
                                .border(1.5.dp, if (done) c else c.copy(alpha = .6f), CircleShape)
                                .clickable {
                                    rows = rows.mapIndexed { n, r -> if (n == i) (!r.first to r.second) else r }
                                },
                            contentAlignment = Alignment.Center,
                        ) { if (done) Icon(Icons.Filled.Check, contentDescription = "Selesai", tint = if (c.luminance() > 0.5f) Color.Black else Color.White, modifier = Modifier.size(13.dp)) }
                        Spacer(Modifier.width(10.dp))
                        BasicTextField(
                            value = row.second,
                            onValueChange = { v ->
                                rows = rows.mapIndexed { n, r -> if (n == i) (r.first to v.replace("\n", " ")) else r }
                            },
                            singleLine = true,
                            textStyle = TextStyle(
                                color = if (done) c.copy(alpha = .5f) else c, fontSize = 14.sp,
                                textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                            ),
                            cursorBrush = SolidColor(c),
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            Icons.Filled.Close, contentDescription = "Hapus tugas",
                            modifier = Modifier.clickable { rows = rows.filterIndexed { n, _ -> n != i } }.padding(6.dp).size(15.dp),
                            tint = c.copy(alpha = .55f),
                        )
                    }
                }
            }
            Row(
                Modifier.clickable { rows = rows + (false to "") }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp), tint = c.copy(alpha = .85f))
                Text2("Tambah tugas", size = 13, color = c.copy(alpha = .85f))
            }
        }
    }
}

/** Pemilih foto: mengembalikan fungsi untuk membuka galeri; hasilnya disimpan per widget. */
@Composable
private fun rememberPhotoPicker(item: WidgetItem, ctl: WidgetController): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { saveWidgetPhoto(ctx, uri, widgetPhotoFile(ctx, item.uid)) }
                if (ok) ctl.setText(item.uid, System.currentTimeMillis().toString())
            }
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
private fun PhotoWidget(item: WidgetItem, ctl: WidgetController) {
    val ctx = LocalContext.current
    val pick = rememberPhotoPicker(item, ctl)
    val bmp by produceState<ImageBitmap?>(null, item.text) {
        value = if (item.text.isEmpty()) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(widgetPhotoFile(ctx, item.uid).path)?.asImageBitmap() }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxSize().clip(shape)
            .background(Color(0xFF1C1C1E).copy(alpha = item.bgAlpha.coerceAtLeast(0.3f)))
            .border(0.6.dp, Brush.verticalGradient(listOf(Color.White.copy(.30f), Color.White.copy(.04f))), shape)
            .clickable(enabled = bmp == null) { pick() },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(b, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text2("Ketuk untuk memilih foto", size = 13, color = Color.White.copy(.7f), align = TextAlign.Center)
            }
        }
    }
}

// ---------------------------------------------------------------- pemilih widget

private data class ProviderRow(val info: AppWidgetProviderInfo, val label: String, val appLabel: String)

private fun plainText(s: String): String =
    s.filter { it.code < 128 || it.isLetterOrDigit() || it.isWhitespace() }.trim()

private fun plain(s: String): String =
    s.filter { it.code in 32..126 }.replace(Regex(" +"), " ").trim().ifBlank { "Widget" }

private val CUSTOM_KINDS = listOf(
    Triple("clock", "Jam digital", "Jam dengan tanggal"),
)

@Composable
fun WidgetPicker(
    ctl: WidgetController, page: Int, topY: Float, clockOption: Boolean, onAddClock: () -> Unit, onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val rows by produceState(emptyList<ProviderRow>()) {
        value = withContext(Dispatchers.Default) {
            val pm = ctx.packageManager
            ctl.providers().map { p ->
                val app = runCatching { pm.getApplicationInfo(p.provider.packageName, 0).loadLabel(pm).toString() }
                    .getOrDefault(p.provider.packageName)
                ProviderRow(p, plainText(runCatching { p.loadLabel(pm) }.getOrDefault(app)), plainText(app))
            }.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
        }
    }
    var q by remember { mutableStateOf("") }
    val t = q.trim()
    val customShown = CUSTOM_KINDS.filter { t.isEmpty() || it.second.contains(t, true) || it.third.contains(t, true) }
    val rowsShown = remember(rows, t) {
        if (t.isEmpty()) rows else rows.filter { it.label.contains(t, true) || it.appLabel.contains(t, true) }
    }
    Box(
        Modifier.fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        LiquidBackdrop()
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text2("Tambah widget", Modifier.weight(1f), 20, FontWeight.SemiBold, themeText())
                Pill("Tutup", onClose)
            }
            Row(
                Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp).fillMaxWidth().height(44.dp)
                    .fieldGlass(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = q, onValueChange = { q = it }, singleLine = true,
                    textStyle = TextStyle(color = themeText(), fontSize = 15.sp),
                    cursorBrush = SolidColor(themeText()),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (q.isEmpty()) Text2("Cari widget", color = themeText().copy(.55f))
                        inner()
                    },
                )
            }
            LazyColumn(
                Modifier.weight(1f).padding(horizontal = 16.dp).fadeEdges(10.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 10.dp, bottom = 32.dp),
            ) {
                if (clockOption && (t.isEmpty() || "jam banner".contains(t, true))) {
                    item { PickRow("Jam & banner", "Kartu jam bawaan layar utama", null) { onAddClock(); onClose() } }
                }
                if (customShown.isNotEmpty()) {
                    item { Text2("WIDGET HIONO", Modifier.padding(start = 8.dp), 12, color = themeSub()) }
                    items(customShown) { (kind, title, desc) ->
                        PickRow(title, desc, null) { ctl.addCustom(kind, page, topY); onClose() }
                    }
                }
                item {
                    Text2(
                        "WIDGET BAWAAN HP & APLIKASI (${rowsShown.size})",
                        Modifier.padding(start = 8.dp, top = 10.dp), 12, color = themeSub(),
                    )
                }
                items(rowsShown) { r ->
                    ProviderRowUi(r) { ctl.startAddSystem(r.info, page, topY); onClose() }
                }
            }
        }
    }
}

@Composable
private fun PickRow(title: String, sub: String, img: ImageBitmap?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().popupGlass(RoundedCornerShape(18.dp), 0.92f).clickable { onClick() }.padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (img != null) {
            Image(
                img, null, Modifier.width(92.dp).height(62.dp).clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Fit,
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text2(title, size = 15, weight = FontWeight.Medium, color = themeText())
            Text2(sub, size = 12, color = themeSub())
        }
        Icon(Icons.Filled.Add, contentDescription = "Tambah widget", modifier = Modifier.size(22.dp), tint = themeText().copy(.8f))
    }
}

@Composable
private fun ProviderRowUi(row: ProviderRow, onPick: () -> Unit) {
    val ctx = LocalContext.current
    val img by produceState<ImageBitmap?>(null, row.info.provider) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val dpi = ctx.resources.displayMetrics.densityDpi
                val d = row.info.loadPreviewImage(ctx, dpi) ?: row.info.loadIcon(ctx, dpi)
                val iw = d.intrinsicWidth.coerceAtLeast(1)
                val ih = d.intrinsicHeight.coerceAtLeast(1)
                val tw = 240
                val th = (tw * ih / iw).coerceIn(60, 300)
                d.toBitmap(tw, th).asImageBitmap()
            }.getOrNull()
        }
    }
    val dens = ctx.resources.displayMetrics.density
    val cw = ((row.info.minWidth / dens + 30f) / 70f).toInt().coerceAtLeast(1)
    val ch = ((row.info.minHeight / dens + 30f) / 70f).toInt().coerceAtLeast(1)
    PickRow(plain(row.label), "${plain(row.appLabel)}, ukuran ${cw}x${ch}", img, onPick)
}

// ---------------------------------------------------------------- gaya widget Hiono

@Composable
fun WidgetStyleDialog(item: WidgetItem, onChange: (WidgetItem) -> Unit, onClose: () -> Unit) {
    var cur by remember(item.uid) { mutableStateOf(item) }
    Box(
        Modifier.fillMaxSize().liquidScrim()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.padding(horizontal = 24.dp).fillMaxWidth().popupGlass(RoundedCornerShape(28.dp), 0.9f)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(vertical = 14.dp),
        ) {
            Text2("Gaya widget", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), 18, FontWeight.SemiBold, themeText())
            ColorRow("Warna teks", cur.color) { cur = cur.copy(color = it); onChange(cur) }
            SliderRow("Kepekatan latar", cur.bgAlpha * 100f, 0f..95f, { "${it.roundToInt()}%" }) {
                cur = cur.copy(bgAlpha = it / 100f); onChange(cur)
            }
            Box(
                Modifier.align(Alignment.End).padding(end = 16.dp, top = 6.dp).height(36.dp)
                    .clip(RoundedCornerShape(18.dp)).background(themeText())
                    .clickable { onClose() }.padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center,
            ) { Text2("Selesai", size = 14, color = themeInverse(), weight = FontWeight.Medium) }
        }
    }
}

val LocalBanner = androidx.compose.runtime.staticCompositionLocalOf<@Composable () -> Unit> { {} }
val LocalWidgetGlass = androidx.compose.runtime.compositionLocalOf { 24 to .16f }
