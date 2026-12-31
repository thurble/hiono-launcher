package com.hiono.launcher

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.os.Process
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/**
 * Simpan crash tanpa bergantung pada layar Pengaturan. Android 10+ memakai
 * MediaStore sehingga file langsung muncul di folder Download tanpa izin storage.
 * Android 7–9 memakai folder Download khusus aplikasi sebagai fallback aman.
 */
private object HionoCrashLog {
    private val installed = AtomicBoolean(false)

    fun install(context: Context) {
        if (!installed.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { save(appContext, "CRASH LANGSUNG", error.stackTraceToString()) }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    fun save(context: Context, title: String, details: String, timestamp: Long = System.currentTimeMillis()) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(timestamp))
        val body = buildString {
            appendLine("HIONO LAUNCHER - LAPORAN ERROR")
            appendLine("Waktu: ${Date(timestamp)}")
            appendLine("Jenis: $title")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Perangkat: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine()
            appendLine(details.ifBlank { "Stack trace tidak tersedia dari sistem." })
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "Hiono_Error_$stamp.txt")
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Hiono Launcher")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Tidak bisa membuat file di Download")
            try {
                resolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(body) }
                    ?: throw IllegalStateException("Tidak bisa menulis file log")
                val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                resolver.update(uri, ready, null, null)
            } catch (e: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
        } else {
            val folder = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, "Hiono Launcher")
            if (!folder.exists() && !folder.mkdirs()) throw IllegalStateException("Tidak bisa membuat folder log")
            File(folder, "Hiono_Error_$stamp.txt").writeText(body, Charsets.UTF_8)
        }
    }
}

class MainActivity : ComponentActivity() {
    private var apps by mutableStateOf<List<AppInfo>>(emptyList())
    private var drawerOpen by mutableStateOf(false)
    private var tick by mutableIntStateOf(0)
    // blur lintas-jendela aktif? (Android 12+, mati saat hemat baterai / dimatikan pengguna)
    private var blurOk by mutableStateOf(Build.VERSION.SDK_INT >= 31)
    private val blurListener = Consumer<Boolean> { blurOk = it }
    private lateinit var widgets: WidgetController
    private val worker = Executors.newSingleThreadExecutor()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            IconCache.clear()
            refreshApps()
        }
    }

    /** Muat daftar aplikasi di thread latar; ikon diproses bertahap saat benar-benar terlihat. */
    private fun refreshApps() {
        val app = applicationContext
        worker.execute {
            val list = runCatching { loadApps(app) }.getOrDefault(emptyList())
            runOnUiThread { if (!isDestroyed) apps = list }
            // panaskan cache ikon di latar agar halaman berikutnya tidak muncul telat saat digeser
            list.take(96).forEach { runCatching { IconCache.bakeSync(app, it) } }
            // Jangan memanggang seluruh ikon sekaligus: itu menghabiskan CPU dan RAM
            // tepat saat launcher sedang dibuka. AppIcon akan mengisi cache sesuai kebutuhan.
        }
    }

    /** Ambil alasan DAN stack trace dari proses Hiono terakhir; jangan salah membaca crash lama. */
    private fun inspectPreviousExit() {
        if (Build.VERSION.SDK_INT < 30) return
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val exit = runCatching {
            // Riwayat diurutkan dari yang paling baru. Hanya periksa proses terakhir.
            am.getHistoricalProcessExitReasons(packageName, 0, 1).firstOrNull()
        }.getOrNull() ?: return
        val reason = when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH -> "Java/Kotlin crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
            ApplicationExitInfo.REASON_ANR -> "ANR / aplikasi macet"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Dihentikan karena RAM rendah"
            ApplicationExitInfo.REASON_SIGNALED -> "Proses dihentikan sinyal sistem"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Pemakaian resource berlebihan"
            else -> return
        }
        val trace = runCatching {
            exit.traceInputStream?.bufferedReader()?.use { it.readText().take(16000) }.orEmpty()
        }.getOrDefault("")
        val summary = "$reason, status=${exit.status}, ${exit.description.orEmpty()}"
        val prefs = getSharedPreferences("hiono_diagnostics", MODE_PRIVATE)
        prefs.edit()
            .putString("last_abnormal_exit", summary)
            .putString("last_crash_trace", trace)
            .putLong("last_abnormal_exit_time", exit.timestamp)
            .apply()
        android.util.Log.e("HionoExitDiagnostics", "$summary\\n$trace")
        if (prefs.getLong("exported_exit_time", 0L) != exit.timestamp) {
            runCatching { HionoCrashLog.save(this, "CRASH SEBELUMNYA: $summary", trace, exit.timestamp) }
                .onSuccess { prefs.edit().putLong("exported_exit_time", exit.timestamp).apply() }
                .onFailure { android.util.Log.e("HionoExitDiagnostics", "Gagal menyimpan log ke Download", it) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HionoCrashLog.install(this)
        syncKeepService(this)
        if (!lockShown) OwnerLock.bar(this, false)
        inspectPreviousExit()
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(clear), SystemBarStyle.dark(clear))
        widgets = WidgetController(this, Prefs(this))
        refreshApps()
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, receiver, f, ContextCompat.RECEIVER_EXPORTED)
        setContent {
            MaterialTheme {
                HionoApp(apps, drawerOpen, tick, widgets, blurOk, { drawerOpen = it }, ::setBlur, ::setLightBars)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        enterTick++
        if (Build.VERSION.SDK_INT >= 31) {
            blurOk = windowManager.isCrossWindowBlurEnabled
            windowManager.addCrossWindowBlurEnabledListener(mainExecutor, blurListener)
        }
        widgets.start()
    }

    override fun onStop() {
        if (Build.VERSION.SDK_INT >= 31) runCatching { windowManager.removeCrossWindowBlurEnabledListener(blurListener) }
        widgets.stop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        tick++
        hionoResumed = true
        LockWatcher.onFront(this)
    }

    override fun onPause() {
        hionoResumed = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) drawerOpen = false
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (!widgets.handleResult(requestCode, resultCode)) {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    /** Ikon status bar gelap saat layar Pengaturan mode cerah (putih) terbuka; hanya mengubah tampilan ikon. */
    private fun setLightBars(light: Boolean) {
        runCatching {
            val c = WindowCompat.getInsetsController(window, window.decorView)
            c.isAppearanceLightStatusBars = light
            c.isAppearanceLightNavigationBars = light
        }
    }

    private fun setBlur(r: Int) {
        if (Build.VERSION.SDK_INT >= 31) runCatching { window.setBackgroundBlurRadius(r) }
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        worker.shutdown()
        super.onDestroy()
    }
}
