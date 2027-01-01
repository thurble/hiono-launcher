package com.hiono.launcher

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

data class AppInfo(val label: String, val pkg: String, val cls: String) {
    val key get() = "$pkg/$cls"
    val component get() = ComponentName(pkg, cls)
    val isFolder get() = pkg == FOLDER_PKG
}

const val FOLDER_PKG = "hiono.folder"

data class Folder(val id: String, val name: String, val keys: List<String>) {
    fun asApp() = AppInfo(name, FOLDER_PKG, id)
}

/** Titik asal animasi buka aplikasi (ikon yang diketuk). */
object LaunchOrigin {
    var rect: android.graphics.Rect? = null
    fun take(): android.graphics.Rect? = rect.also { rect = null }
}

tailrec fun Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun fontFile(ctx: Context) = File(ctx.filesDir, "custom_font.ttf")

/** Salin berkas font (.ttf/.otf) pilihan pengguna; false bila bukan font yang valid. */
fun saveFont(ctx: Context, uri: Uri): Boolean = runCatching {
    ctx.contentResolver.openInputStream(uri)!!.use { i -> fontFile(ctx).outputStream().use { o -> i.copyTo(o) } }
    val tf = android.graphics.Typeface.createFromFile(fontFile(ctx))
    if (tf == null || tf == android.graphics.Typeface.DEFAULT) { fontFile(ctx).delete(); false } else true
}.getOrDefault(false)

data class Cfg(
    val mode: String = "standard",
    val cols: Int = 4,
    val rows: Int = 6,
    val iconSize: Int = 58,
    val iconShape: String = "squircle",
    val showLabel: Boolean = true,
    val showDock: Boolean = true,
    val dockMax: Int = 4,
    val dockIcon: Int = 58,
    val dockAlpha: Float = 0.2f,
    val dockPadV: Int = 14,
    val rowGap: Int = 0,
    val clockStyle: String = "glass",
    val clockColor: Long = 0xFF0A84FFL,
    val clockAlpha: Float = 0.55f,
    val clockRadius: Int = 30,
    val widgetRadius: Int = 24,
    val widgetAlpha: Float = .16f,
    val clockTextColor: Long = 0xFFFFFFFFL,
    val clockSize: Int = 60,
    val clockAlign: String = "start",
    val clock24: Boolean = true,
    val showDate: Boolean = true,
    // banner jam
    val clockHeight: Int = 150,
    val clockDim: Float = 0.22f,
    val clockVAlign: String = "center",
    // jam bisa dihapus + gaya teks
    val showClock: Boolean = true,
    val font: String = "ios",
    val labelSize: Int = 11,
    val labelColor: Long = 0xFFFFFFFFL,
    val labelBold: Boolean = false,
    val pageAnimEnabled: Boolean = true,
    val pageAnimStyle: String = "slide",
    val pageAnimDuration: Int = 320,
    val showDots: Boolean = false,
)

/** Tinggi kartu jam/banner (dp). Tidak pernah lebih kecil dari isi teksnya. */
fun clockCardHeight(c: Cfg): Dp =
    maxOf(c.clockHeight.toFloat(), c.clockSize * 1.25f + (if (c.showDate) 26f else 0f) + 36f).dp

fun loadApps(ctx: Context): List<AppInfo> {
    val pm = ctx.packageManager
    val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(q, 0)
        .filter { it.activityInfo.packageName != ctx.packageName }
        .map { AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
        .sortedBy { it.label.lowercase() }
}

/** Buka aplikasi dengan animasi zoom dari ikon (ala iOS). */
fun launchApp(ctx: Context, app: AppInfo, from: android.graphics.Rect? = null) {
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(app.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    val opts = runCatching {
        val act = ctx.findActivity()
        if (from != null && act != null && from.width() > 0) {
            android.app.ActivityOptions.makeClipRevealAnimation(
                act.window.decorView, from.left, from.top, from.width(), from.height(),
            ).toBundle()
        } else null
    }.getOrNull()
    runCatching { ctx.startActivity(i, opts) }
}

fun defaultDock(ctx: Context, apps: List<AppInfo>): List<String> {
    val pm = ctx.packageManager
    val intents = listOf(
        Intent(Intent.ACTION_DIAL),
        Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
        Intent(MediaStore.ACTION_IMAGE_CAPTURE),
    )
    val r = intents
        .mapNotNull { pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }
        .mapNotNull { p -> apps.firstOrNull { it.pkg == p }?.key }
        .distinct()
    return r.ifEmpty { apps.take(4).map { it.key } }
}

fun isDefaultLauncher(ctx: Context): Boolean {
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val r = ctx.packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
    return r?.activityInfo?.packageName == ctx.packageName
}

/** Dialog resmi sistem "Jadikan launcher default" (Android 10+). null bila tidak tersedia / sudah default. */
fun defaultLauncherRoleIntent(ctx: Context): Intent? {
    if (Build.VERSION.SDK_INT < 29) return null
    val rm = ctx.getSystemService(RoleManager::class.java) ?: return null
    if (!rm.isRoleAvailable(RoleManager.ROLE_HOME) || rm.isRoleHeld(RoleManager.ROLE_HOME)) return null
    return rm.createRequestRoleIntent(RoleManager.ROLE_HOME)
}

fun openDefaultLauncherSettings(ctx: Context) {
    val list = listOf(
        Intent(Settings.ACTION_HOME_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (i in list) {
        if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}

fun clockBgFile(ctx: Context) = File(ctx.filesDir, "clock_bg.jpg")

/** Decode gambar (dikecilkan, EXIF diputar) lalu simpan sebagai JPEG ke [dest]. */
fun savePhotoJpeg(ctx: Context, uri: Uri, dest: File, maxPx: Int): Boolean = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > maxPx) sample *= 2
    val o = BitmapFactory.Options().apply { inSampleSize = sample }
    var bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        ?: return@runCatching false
    val rot = runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { st ->
            when (ExifInterface(st).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90f
                3 -> 180f
                8 -> 270f
                else -> 0f
            }
        } ?: 0f
    }.getOrDefault(0f)
    if (rot != 0f) {
        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
    }
    dest.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 86, it) }
    true
}.getOrDefault(false)

fun saveClockBg(ctx: Context, uri: Uri): Boolean {
    if (!savePhotoJpeg(ctx, uri, clockBgFile(ctx), 1200)) return false
    val gif = clockGifFile(ctx)
    gif.delete()
    if (ctx.contentResolver.getType(uri) == "image/gif") runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { input -> gif.outputStream().use { input.copyTo(it) } }
    }
    return true
}

fun widgetPhotoFile(ctx: Context, uid: String) = File(ctx.filesDir, "wphoto_$uid.jpg")

fun saveWidgetPhoto(ctx: Context, uri: Uri, dest: File): Boolean = savePhotoJpeg(ctx, uri, dest, 1000)

fun loadClockBg(ctx: Context): ImageBitmap? =
    clockBgFile(ctx).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hiono", Context.MODE_PRIVATE)
    fun dock(): List<String>? = sp.getString("dock", null)?.split(",")?.filter { it.isNotBlank() }
    fun setDock(l: List<String>) { sp.edit().putString("dock", l.joinToString(",")).apply() }
    fun clearDock() { sp.edit().remove("dock").apply() }
    fun order(): List<String> = (sp.getString("order", "") ?: "").split("\n").filter { it.isNotBlank() }
    fun setOrder(l: List<String>) { sp.edit().putString("order", l.joinToString("\n")).apply() }

    fun widgets(): List<WidgetItem> =
        runCatching { decodeWidgets(sp.getString("widgets", "[]") ?: "[]") }.getOrDefault(emptyList())
    fun setWidgets(l: List<WidgetItem>) { sp.edit().putString("widgets", encodeWidgets(l)).apply() }

    /** Widget sistem yang sedang ditambahkan (id + nama komponen). Disimpan agar selamat bila aplikasi dimatikan sistem. */
    fun pendingWidget(): Pair<Int, String>? {
        val id = sp.getInt("pendingWidgetId", -1)
        val comp = sp.getString("pendingWidgetComp", null)
        return if (id >= 0 && comp != null) id to comp else null
    }
    fun setPendingWidget(id: Int, comp: String) { sp.edit().putInt("pendingWidgetId", id).putString("pendingWidgetComp", comp).apply() }
    fun clearPendingWidget() { sp.edit().remove("pendingWidgetId").remove("pendingWidgetComp").apply() }

    fun positions(): Map<String, Pair<Int, Int>> = (sp.getString("pos2", "") ?: "").split("\n").mapNotNull {
        val v = it.split("\t")
        val p = v.getOrNull(1)?.toIntOrNull()
        val c = v.getOrNull(2)?.toIntOrNull()
        if (p != null && c != null) v[0] to (p to c) else null
    }.toMap()
    fun setPositions(m: Map<String, Pair<Int, Int>>) {
        sp.edit().putString("pos2", m.entries.joinToString("\n") { "${it.key}\t${it.value.first}\t${it.value.second}" }).apply()
    }
    fun hidden(): Set<String> = (sp.getString("hidden", "") ?: "").split("\n").filter { it.isNotBlank() }.toSet()
    fun setHidden(s: Set<String>) { sp.edit().putString("hidden", s.joinToString("\n")).apply() }

    fun folders(): List<Folder> = runCatching {
        val arr = JSONArray(sp.getString("folders", "[]") ?: "[]")
        (0 until arr.length()).map { n ->
            val o = arr.getJSONObject(n)
            val k = o.getJSONArray("keys")
            Folder(o.getString("id"), o.optString("name", "Folder"), (0 until k.length()).map { k.getString(it) })
        }
    }.getOrDefault(emptyList())

    fun setFolders(l: List<Folder>) {
        val arr = JSONArray()
        l.forEach { f ->
            arr.put(JSONObject().put("id", f.id).put("name", f.name).put("keys", JSONArray(f.keys)))
        }
        sp.edit().putString("folders", arr.toString()).apply()
    }

    fun cfg(): Cfg {
        val d = Cfg()
        return Cfg(
            mode = sp.getString("mode", d.mode) ?: d.mode,
            cols = sp.getInt("cols", d.cols),
            rows = sp.getInt("rows", d.rows),
            iconSize = sp.getInt("iconSize", d.iconSize),
            iconShape = sp.getString("iconShape", d.iconShape) ?: d.iconShape,
            showLabel = sp.getBoolean("showLabel", d.showLabel),
            showDock = sp.getBoolean("showDock", d.showDock),
            dockMax = sp.getInt("dockMax", d.dockMax),
            dockIcon = sp.getInt("dockIcon", d.dockIcon),
            dockAlpha = sp.getFloat("dockAlpha", d.dockAlpha),
            dockPadV = sp.getInt("dockPadV", d.dockPadV),
            rowGap = sp.getInt("rowGap", d.rowGap),
            clockStyle = sp.getString("clockStyle", d.clockStyle) ?: d.clockStyle,
            clockColor = sp.getLong("clockColor", d.clockColor),
            clockAlpha = sp.getFloat("clockAlpha", d.clockAlpha),
            clockRadius = sp.getInt("clockRadius", d.clockRadius),
            widgetRadius = sp.getInt("widgetRadius", d.widgetRadius),
            widgetAlpha = sp.getFloat("widgetAlpha", d.widgetAlpha),
            clockTextColor = sp.getLong("clockTextColor", d.clockTextColor),
            clockSize = sp.getInt("clockSize", d.clockSize),
            clockAlign = sp.getString("clockAlign", d.clockAlign) ?: d.clockAlign,
            clock24 = sp.getBoolean("clock24", d.clock24),
            showDate = sp.getBoolean("showDate", d.showDate),
            clockHeight = sp.getInt("clockHeight", d.clockHeight),
            clockDim = sp.getFloat("clockDim", d.clockDim),
            clockVAlign = sp.getString("clockVAlign", d.clockVAlign) ?: d.clockVAlign,
            showClock = sp.getBoolean("showClock", d.showClock),
            font = sp.getString("font", d.font) ?: d.font,
            labelSize = sp.getInt("labelSize", d.labelSize),
            labelColor = sp.getLong("labelColor", d.labelColor),
            labelBold = sp.getBoolean("labelBold", d.labelBold),
            pageAnimEnabled = sp.getBoolean("pageAnimEnabled", d.pageAnimEnabled),
            pageAnimStyle = sp.getString("pageAnimStyle", d.pageAnimStyle) ?: d.pageAnimStyle,
            pageAnimDuration = sp.getInt("pageAnimDuration", d.pageAnimDuration),
            showDots = sp.getBoolean("showDots", d.showDots),
        )
    }

    fun save(c: Cfg) {
        sp.edit()
            .putString("mode", c.mode).putInt("cols", c.cols).putInt("rows", c.rows)
            .putInt("iconSize", c.iconSize).putString("iconShape", c.iconShape).putBoolean("showLabel", c.showLabel)
            .putBoolean("showDock", c.showDock).putInt("dockMax", c.dockMax)
            .putInt("dockIcon", c.dockIcon).putFloat("dockAlpha", c.dockAlpha)
            .putInt("dockPadV", c.dockPadV).putInt("rowGap", c.rowGap)
            .putString("clockStyle", c.clockStyle).putLong("clockColor", c.clockColor)
            .putFloat("clockAlpha", c.clockAlpha).putInt("clockRadius", c.clockRadius)
            .putInt("widgetRadius", c.widgetRadius).putFloat("widgetAlpha", c.widgetAlpha)
            .putLong("clockTextColor", c.clockTextColor).putInt("clockSize", c.clockSize)
            .putString("clockAlign", c.clockAlign).putBoolean("clock24", c.clock24)
            .putBoolean("showDate", c.showDate)
            .putInt("clockHeight", c.clockHeight).putFloat("clockDim", c.clockDim)
            .putString("clockVAlign", c.clockVAlign)
            .putBoolean("showClock", c.showClock).putString("font", c.font)
            .putInt("labelSize", c.labelSize).putLong("labelColor", c.labelColor)
            .putBoolean("labelBold", c.labelBold)
            .putBoolean("pageAnimEnabled", c.pageAnimEnabled)
            .putString("pageAnimStyle", c.pageAnimStyle)
            .putInt("pageAnimDuration", c.pageAnimDuration)
            .putBoolean("showDots", c.showDots)
            .apply()
    }
}

/**
 * Ikon di-"panggang" sekali menjadi bitmap squircle iOS (superellipse, sudut kontinu) bergaya liquid glass.
 * Ikon adaptif digambar penuh (tanpa bingkai), ikon lama diberi alas terang agar tidak tampak kotak/bolong.
 */
object IconCache {
    // Ukuran dan jumlah cache diseimbangkan untuk perangkat Android kelas menengah.
    private const val N = 160
    private val cache = LruCache<String, ImageBitmap>(180)
    private val bakeSlots = Semaphore(2)
    fun clear() = cache.evictAll()
    fun peek(key: String): ImageBitmap? = cache.get(key)

    fun bakeSync(ctx: Context, app: AppInfo): ImageBitmap {
        cache.get(app.key)?.let { return it }
        val pm = ctx.packageManager
        val d = runCatching { pm.getActivityIcon(app.component) }.getOrElse { pm.defaultActivityIcon }
        return bake(d).asImageBitmap().also { cache.put(app.key, it) }
    }

    suspend fun get(ctx: Context, app: AppInfo): ImageBitmap = bakeSlots.withPermit {
        cache.get(app.key)?.let { return@withPermit it }
        withContext(Dispatchers.Default) {
            // Periksa ulang setelah menunggu slot agar ikon yang sama tidak dipanggang berulang.
            cache.get(app.key) ?: bakeSync(ctx, app)
        }
    }

    private fun squircle(l: Float, t: Float, r: Float, b: Float): Path {
        val p = Path()
        val rad = (r - l) * 0.235f
        p.addRoundRect(RectF(l, t, r, b), rad, rad, Path.Direction.CW)
        return p
    }

    private fun render(d: Drawable, n: Int): Bitmap {
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
            val m = (n * 0.25f).toInt()
            d.background?.let { it.setBounds(-m, -m, n + m, n + m); it.draw(c) }
            d.foreground?.let { it.setBounds(-m, -m, n + m, n + m); it.draw(c) }
        } else {
            d.setBounds(0, 0, n, n)
            d.draw(c)
        }
        return out
    }

    private fun cornersOpaque(b: Bitmap): Boolean {
        val n = b.width
        val o = n / 16
        return listOf(
            b.getPixel(o, o), b.getPixel(n - 1 - o, o), b.getPixel(o, n - 1 - o), b.getPixel(n - 1 - o, n - 1 - o),
        ).all { android.graphics.Color.alpha(it) > 235 }
    }

    private fun bake(d: Drawable): Bitmap {
        val n = N
        val nf = n.toFloat()
        val src = render(d, n)
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val rect = RectF(0f, 0f, nf, nf)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if ((Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) || cornersOpaque(src)) {
            c.drawBitmap(src, 0f, 0f, p)
        } else {
            // ikon transparan: alas terang + ikon sedikit mengecil
            p.shader = LinearGradient(0f, 0f, nf, nf, 0xFFFFFFFF.toInt(), 0xFFDDE0EA.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(rect, p)
            p.shader = null
            val k = nf * 0.11f
            c.drawBitmap(src, null, RectF(k, k, nf - k, nf - k), p)
        }
        // lapisan kaca: kilau diagonal, kubah atas, cahaya tepi bawah
        p.shader = LinearGradient(
            0f, 0f, nf, nf,
            intArrayOf(0x66FFFFFF, 0x14FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(rect, p)
        p.shader = LinearGradient(0f, 0f, 0f, nf * 0.5f, 0x38FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(rect, p)
        p.shader = LinearGradient(0f, nf * 0.6f, 0f, nf, 0x00FFFFFF, 0x2CFFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(rect, p)
        p.shader = null
        // potong jadi squircle dengan tepi halus (anti-alias)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        p.color = 0xFF000000.toInt()
        c.drawPath(squircle(0f, 0f, nf, nf), p)
        p.xfermode = null
        // rim tipis terang ala liquid glass
        p.style = Paint.Style.STROKE
        p.strokeWidth = nf * 0.014f
        p.shader = LinearGradient(0f, 0f, 0f, nf, 0xAAFFFFFF.toInt(), 0x22FFFFFF, Shader.TileMode.CLAMP)
        val ins = p.strokeWidth / 2f
        c.drawPath(squircle(ins, ins, nf - ins, nf - ins), p)
        return out
    }
}

/** Simpan gambar sebagai PNG agar transparansi (karakter tanpa latar) tetap ada. */
fun savePhotoPng(ctx: Context, uri: Uri, dest: File, maxPx: Int): Boolean = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > maxPx) sample *= 2
    val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        ?: return@runCatching false
    dest.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    true
}.getOrDefault(false)

/** Salin berkas apa adanya (GIF / video). */
fun copyUriTo(ctx: Context, uri: Uri, dest: File): Boolean = runCatching {
    ctx.contentResolver.openInputStream(uri)?.use { i -> dest.outputStream().use { o -> i.copyTo(o) } } != null
}.getOrDefault(false)
