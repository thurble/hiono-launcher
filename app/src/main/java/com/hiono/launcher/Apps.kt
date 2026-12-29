package com.hiono.launcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppInfo(val label: String, val pkg: String, val cls: String) {
    val key get() = "$pkg/$cls"
    val component get() = ComponentName(pkg, cls)
}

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

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("hiono", Context.MODE_PRIVATE)
    fun dock(): List<String>? = sp.getString("dock", null)?.split(",")?.filter { it.isNotBlank() }
    fun mode(): String = sp.getString("mode", "standard") ?: "standard"
    fun setMode(m: String) { sp.edit().putString("mode", m).apply() }
    fun setDock(l: List<String>) { sp.edit().putString("dock", l.joinToString(",")).apply() }
}

object IconCache {
    private val cache = LruCache<String, ImageBitmap>(300)
    fun clear() = cache.evictAll()
    suspend fun get(ctx: Context, app: AppInfo): ImageBitmap {
        cache.get(app.key)?.let { return it }
        return withContext(Dispatchers.Default) {
            val pm = ctx.packageManager
            val d = runCatching { pm.getActivityIcon(app.component) }.getOrElse { pm.defaultActivityIcon }
            d.toBitmap(160, 160).asImageBitmap().also { cache.put(app.key, it) }
        }
    }
}
