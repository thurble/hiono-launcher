package com.hiono.launcher

import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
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
import java.io.File

data class AppInfo(val label: String, val pkg: String, val cls: String) {
    val key get() = "$pkg/$cls"
    val component get() = ComponentName(pkg, cls)
}

data class Cfg(
    val mode: String = "standard",
    val cols: Int = 4,
    val rows: Int = 6,
    val iconSize: Int = 58,
    val showLabel: Boolean = true,
    val showDock: Boolean = true,
    val dockMax: Int = 4,
    val dockIcon: Int = 58,
    val dockAlpha: Float = 0.2f,
    val clockStyle: String = "glass",
    val clockColor: Long = 0xFF0A84FFL,
    val clockAlpha: Float = 0.55f,
    val clockRadius: Int = 30,
    val clockTextColor: Long = 0xFFFFFFFFL,
    val clockSize: Int = 60,
    val clockAlign: String = "start",
    val clock24: Boolean = true,
    val showDate: Boolean = true,
    // banner jam
    val clockHeight: Int = 150,
    val clockDim: Float = 0.22f,
    val clockVAlign: String = "center",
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

fun launchApp(ctx: Context, app: AppInfo) {
    val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setComponent(app.component)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
    runCatching { ctx.startActivity(i) }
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

fun saveClockBg(ctx: Context, uri: Uri): Boolean = savePhotoJpeg(ctx, uri, clockBgFile(ctx), 1200)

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

    fun cfg(): Cfg {
        val d = Cfg()
        return Cfg(
            mode = sp.getString("mode", d.mode) ?: d.mode,
            cols = sp.getInt("cols", d.cols),
            rows = sp.getInt("rows", d.rows),
            iconSize = sp.getInt("iconSize", d.iconSize),
            showLabel = sp.getBoolean("showLabel", d.showLabel),
            showDock = sp.getBoolean("showDock", d.showDock),
            dockMax = sp.getInt("dockMax", d.dockMax),
            dockIcon = sp.getInt("dockIcon", d.dockIcon),
            dockAlpha = sp.getFloat("dockAlpha", d.dockAlpha),
            clockStyle = sp.getString("clockStyle", d.clockStyle) ?: d.clockStyle,
            clockColor = sp.getLong("clockColor", d.clockColor),
            clockAlpha = sp.getFloat("clockAlpha", d.clockAlpha),
            clockRadius = sp.getInt("clockRadius", d.clockRadius),
            clockTextColor = sp.getLong("clockTextColor", d.clockTextColor),
            clockSize = sp.getInt("clockSize", d.clockSize),
            clockAlign = sp.getString("clockAlign", d.clockAlign) ?: d.clockAlign,
            clock24 = sp.getBoolean("clock24", d.clock24),
            showDate = sp.getBoolean("showDate", d.showDate),
            clockHeight = sp.getInt("clockHeight", d.clockHeight),
            clockDim = sp.getFloat("clockDim", d.clockDim),
            clockVAlign = sp.getString("clockVAlign", d.clockVAlign) ?: d.clockVAlign,
        )
    }

    fun save(c: Cfg) {
        sp.edit()
            .putString("mode", c.mode).putInt("cols", c.cols).putInt("rows", c.rows)
            .putInt("iconSize", c.iconSize).putBoolean("showLabel", c.showLabel)
            .putBoolean("showDock", c.showDock).putInt("dockMax", c.dockMax)
            .putInt("dockIcon", c.dockIcon).putFloat("dockAlpha", c.dockAlpha)
            .putString("clockStyle", c.clockStyle).putLong("clockColor", c.clockColor)
            .putFloat("clockAlpha", c.clockAlpha).putInt("clockRadius", c.clockRadius)
            .putLong("clockTextColor", c.clockTextColor).putInt("clockSize", c.clockSize)
            .putString("clockAlign", c.clockAlign).putBoolean("clock24", c.clock24)
            .putBoolean("showDate", c.showDate)
            .putInt("clockHeight", c.clockHeight).putFloat("clockDim", c.clockDim)
            .putString("clockVAlign", c.clockVAlign)
            .apply()
    }
}

/**
 * Ikon di-"panggang" sekali menjadi bitmap squircle bergaya glass liquid, lalu disimpan di cache.
 * Pemanggangan dilakukan di thread latar (dipanaskan lebih dulu oleh MainActivity), jadi scroll tidak patah-patah.
 */
object IconCache {
    private val cache = LruCache<String, ImageBitmap>(360)
    fun clear() = cache.evictAll()
    fun peek(key: String): ImageBitmap? = cache.get(key)

    fun bakeSync(ctx: Context, app: AppInfo): ImageBitmap {
        cache.get(app.key)?.let { return it }
        val pm = ctx.packageManager
        val d = runCatching { pm.getActivityIcon(app.component) }.getOrElse { pm.defaultActivityIcon }
        return bake(d.toBitmap(192, 192)).asImageBitmap().also { cache.put(app.key, it) }
    }

    suspend fun get(ctx: Context, app: AppInfo): ImageBitmap {
        cache.get(app.key)?.let { return it }
        return withContext(Dispatchers.Default) { bakeSync(ctx, app) }
    }

    private fun bake(src: Bitmap): Bitmap {
        val n = src.width
        val nf = n.toFloat()
        val out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val r = nf * 0.225f
        val rect = RectF(0f, 0f, nf, nf)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        // dasar kaca + ikon asli
        c.drawColor(0x2EFFFFFF)
        c.drawBitmap(src, 0f, 0f, p)
        // kilau diagonal, kubah atas, cahaya tepi bawah
        p.shader = LinearGradient(
            0f, 0f, nf, nf,
            intArrayOf(0x70FFFFFF, 0x18FFFFFF, 0x00FFFFFF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
        )
        c.drawRect(rect, p)
        p.shader = LinearGradient(0f, 0f, 0f, nf * 0.48f, 0x3AFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(rect, p)
        p.shader = LinearGradient(0f, nf * 0.58f, 0f, nf, 0x00FFFFFF, 0x30FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(rect, p)
        p.shader = null
        // potong jadi squircle dengan tepi ANTI-ALIAS (clipPath biasa bergerigi)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        c.drawRoundRect(rect, r, r, p)
        p.xfermode = null
        // rim tipis terang ala liquid glass
        p.style = Paint.Style.STROKE
        p.strokeWidth = nf * 0.012f
        p.shader = LinearGradient(0f, 0f, 0f, nf, 0x88FFFFFF.toInt(), 0x18FFFFFF, Shader.TileMode.CLAMP)
        val inset = p.strokeWidth / 2f
        c.drawRoundRect(RectF(inset, inset, nf - inset, nf - inset), r - inset, r - inset, p)
        return out
    }
}
