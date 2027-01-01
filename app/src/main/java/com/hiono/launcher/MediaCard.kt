package com.hiono.launcher

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private data class Media(val c: MediaController, val title: String, val artist: String, val art: ImageBitmap?, val playing: Boolean, val progress: Float)

private fun readMedia(ctx: Context): Media? = runCatching {
    val sessions = (ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
        .getActiveSessions(ComponentName(ctx, NotifService::class.java))
    val c = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        ?: sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED } ?: return null
    val m = c.metadata ?: return null
    val s = c.playbackState
    val length = m.getLong(MediaMetadata.METADATA_KEY_DURATION)
    val playing = s?.state == PlaybackState.STATE_PLAYING
    var pos = s?.position ?: 0L
    if (playing && s != null) pos += ((android.os.SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
    Media(
        c, m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return null,
        m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
        (m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART))?.asImageBitmap(),
        playing, if (length > 0) (pos.toFloat() / length).coerceIn(0f, 1f) else 0f,
    )
}.getOrNull()

/** Kartu pemutar musik bergaya kaca cair. Butuh akses notifikasi. */
@Composable
fun MediaCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var media by remember { mutableStateOf<Media?>(null) }
    LaunchedEffect(Unit) { while (true) { media = readMedia(ctx); delay(1000) } }
    // dimatikan pengguna: kartu disembunyikan sampai diputar lagi
    var stopped by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf<Media?>(null) }
    media?.let { last = it; if (it.playing) stopped = false }
    androidx.compose.animation.AnimatedVisibility(
        media != null && !stopped, modifier,
        enter = fadeIn(tween(280)) + expandVertically(tween(320)) + scaleIn(tween(320), initialScale = .92f),
        exit = fadeOut(tween(200)) + shrinkVertically(tween(280)) + scaleOut(tween(280), targetScale = .92f),
    ) { last?.let { x -> Player(x) { x.c.transportControls.pause(); x.c.transportControls.stop(); stopped = true } } }
}

@Composable
private fun Player(x: Media, onStop: () -> Unit) {
    val progress by animateFloatAsState(x.progress, tween(1000, easing = LinearEasing), label = "progres")
    val shape = RoundedCornerShape(32.dp)
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(shape)) {
        // pantulan warna sampul di balik kaca (blur aktif di Android 12+)
        x.art?.let { Image(it, null, Modifier.matchParentSize().blur(40.dp).alpha(.55f), contentScale = ContentScale.Crop) }
        Column(
            Modifier.background(Brush.linearGradient(listOf(Color.White.copy(.28f), Color.White.copy(.08f), Color.Black.copy(.25f))))
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.7f), Color.White.copy(.05f), Color.White.copy(.35f))), shape)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(.15f))) {
                    x.art?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(x.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(x.artist, color = Color.White.copy(.65f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Box(Modifier.padding(vertical = 12.dp).fillMaxWidth().height(5.dp).clip(shape).background(Color.White.copy(.2f))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White.copy(.85f)))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Control("prev") { x.c.transportControls.skipToPrevious() }
                androidx.compose.animation.Crossfade(x.playing, animationSpec = tween(180), label = "putar") { on ->
                    Control(if (on) "pause" else "play") {
                        if (on) x.c.transportControls.pause() else x.c.transportControls.play()
                    }
                }
                Control("next") { x.c.transportControls.skipToNext() }
                Control("stop", onStop)
            }
        }
    }
}

@Composable
private fun Control(icon: String, onClick: () -> Unit) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .8f else 1f, spring(stiffness = 500f), label = "tekan")
    Box(Modifier.size(48.dp).scale(scale).clickable(src, null, onClick = onClick), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(if (icon == "play" || icon == "pause") 28.dp else 22.dp)) {
            val w = size.width
            val h = size.height
            fun bar(x: Float, width: Float) = drawRect(Color.White, Offset(x * w, h * .1f), Size(width * w, h * .8f))
            fun tri(from: Float, to: Float) = drawPath(
                Path().apply { moveTo(from * w, h * .1f); lineTo(to * w, h * .5f); lineTo(from * w, h * .9f); close() }, Color.White,
            )
            when (icon) {
                "play" -> tri(.18f, .92f)
                "pause" -> { bar(.18f, .22f); bar(.6f, .22f) }
                "next" -> { tri(0f, .5f); tri(.5f, 1f) }
                "prev" -> { tri(1f, .5f); tri(.5f, 0f) }
                else -> bar(.1f, .8f)
            }
        }
    }
}
