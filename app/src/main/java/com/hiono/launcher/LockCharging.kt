package com.hiono.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LockChargingPanel() {
    val ctx = LocalContext.current
    var charging by remember { mutableStateOf(false) }
    var level by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Mengisi daya") }

    fun readBattery(intent: Intent?) {
        val i = intent ?: ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (i != null) {
            val raw = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            level = (raw * 100 / scale).coerceIn(0, 100)
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val s = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = plugged != 0 || s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
            status = if (s == BatteryManager.BATTERY_STATUS_FULL || level >= 100) "Terisi penuh"
                else if (s == BatteryManager.BATTERY_STATUS_CHARGING || plugged != 0) "Mengisi daya"
                else "Tidak mengisi"
        }
    }

    DisposableEffect(ctx) {
        readBattery(null)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { readBattery(intent) }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        @Suppress("DEPRECATION")
        ctx.registerReceiver(receiver, filter)
        onDispose { runCatching { ctx.unregisterReceiver(receiver) } }
    }

    if (!charging) return
    val anim = rememberInfiniteTransition(label = "chargingGlass")
    val pulse by anim.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1250, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulse")
    val flow by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Restart), label = "flow")
    val cyan = Color(0xFF70E6FF)
    val blue = Color(0xFF8B9CFF)

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 28.dp).clip(RoundedCornerShape(30.dp))
            .background(Brush.linearGradient(listOf(Color.White.copy(.25f), Color(0xFF9EDFFF).copy(.12f), Color.White.copy(.07f))))
            .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.62f), cyan.copy(.22f), Color.White.copy(.12f))), RoundedCornerShape(30.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PENGISIAN DAYA", color = Color.White.copy(.72f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                Text(status, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Box(contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).blur(10.dp).background(cyan.copy(.55f * pulse), CircleShape))
                Text("ϟ", color = cyan, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$level%", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp)
            Spacer(Modifier.weight(1f))
            Text(if (level >= 100) "Baterai penuh" else "Daya masuk", color = Color.White.copy(.72f), fontSize = 11.sp)
        }
        Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(Color.White.copy(.16f))) {
            Box(
                Modifier.fillMaxWidth(level / 100f).height(12.dp).clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(cyan.copy(.85f), blue, Color.White.copy(.85f))))
            )
            Box(Modifier.fillMaxWidth().height(12.dp).blur(7.dp)) {
                Canvas(Modifier.matchParentSize()) {
                    val x = size.width * flow
                    drawLine(Color.White.copy(.8f), androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x + 34.dp.toPx(), size.height), 5.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
        Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val w = size.width
            for (n in 0..8) {
                val x = ((n / 8f + flow) % 1f) * w
                val y = size.height * (0.25f + (n % 3) * .25f)
                drawCircle(cyan.copy(alpha = .22f + .55f * pulse), 1.4.dp.toPx() + (n % 2) * .8.dp.toPx(), androidx.compose.ui.geometry.Offset(x, y))
                drawCircle(Color.White.copy(.12f), 5.dp.toPx(), androidx.compose.ui.geometry.Offset(x, y), style = Stroke(1.dp.toPx()))
            }
        }
    }
}
