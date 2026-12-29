package com.hiono.launcher

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.widget.Toast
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
import java.util.concurrent.Executors
import java.util.function.Consumer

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
            // Jangan memanggang seluruh ikon sekaligus: itu menghabiskan CPU dan RAM
            // tepat saat launcher sedang dibuka. AppIcon akan mengisi cache sesuai kebutuhan.
        }
    }

    /** Android 11+ menyimpan alasan proses sebelumnya keluar, termasuk crash, ANR, dan low memory. */
    private fun inspectPreviousExit() {
        if (Build.VERSION.SDK_INT < 30) return
        val am = getSystemService(ACTIVITY_SERVICE) as ActivityManager
        val exit = runCatching {
            am.getHistoricalProcessExitReasons(packageName, 0, 8)
                .firstOrNull { it.reason in setOf(
                    ApplicationExitInfo.REASON_CRASH,
                    ApplicationExitInfo.REASON_CRASH_NATIVE,
                    ApplicationExitInfo.REASON_ANR,
                    ApplicationExitInfo.REASON_LOW_MEMORY,
                    ApplicationExitInfo.REASON_SIGNALED,
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
                ) }
        }.getOrNull() ?: return
        val reason = when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH -> "Java/Kotlin crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
            ApplicationExitInfo.REASON_ANR -> "ANR / aplikasi macet"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Dihentikan karena RAM rendah"
            ApplicationExitInfo.REASON_SIGNALED -> "Proses dihentikan sinyal sistem"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Pemakaian resource berlebihan"
            else -> "Keluar tidak normal"
        }
        val description = exit.description ?: ""
        val summary = "$reason · status=${exit.status} · $description"
        getSharedPreferences("hiono_diagnostics", MODE_PRIVATE).edit()
            .putString("last_abnormal_exit", summary)
            .putLong("last_abnormal_exit_time", exit.timestamp)
            .apply()
        android.util.Log.w("HionoExitDiagnostics", summary)
        // Beri tahu sekali saat launcher dibuka lagi; pengguna tidak perlu mencari logcat.
        val prefs = getSharedPreferences("hiono_diagnostics", MODE_PRIVATE)
        val shown = prefs.getLong("shown_exit_time", 0L)
        if (shown != exit.timestamp && System.currentTimeMillis() - exit.timestamp < 24L * 60L * 60L * 1000L) {
            Toast.makeText(this, "Pemeriksaan Hiono: $reason", Toast.LENGTH_LONG).show()
            prefs.edit().putLong("shown_exit_time", exit.timestamp).apply()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                HionoApp(apps, drawerOpen, tick, widgets, blurOk, { drawerOpen = it }, ::setBlur)
            }
        }
    }

    override fun onStart() {
        super.onStart()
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

    private fun setBlur(r: Int) {
        if (Build.VERSION.SDK_INT >= 31) runCatching { window.setBackgroundBlurRadius(r) }
    }

    override fun onDestroy() {
        unregisterReceiver(receiver)
        worker.shutdown()
        super.onDestroy()
    }
}
