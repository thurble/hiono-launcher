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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private data class Media(
    val c: MediaController, val title: String, val artist: String, val art: ImageBitmap?,
    val playing: Boolean, val pos: Long, val len: Long,
) {
    val progress: Float get() = if (len > 0) (pos.toFloat() / len).coerceIn(0f, 1f) else 0f
}

private fun readMedia(ctx: Context): Media? = runCatching {
    val sessions = (ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager)
        .getActiveSessions(ComponentName(ctx, NotifService::class.java))
    val c = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        ?: sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PAUSED } ?: return null
    val m = c.metadata ?: return null
    val s = c.playbackState
    val playing = s?.state == PlaybackState.STATE_PLAYING
    var pos = s?.position ?: 0L
    if (playing && s != null) pos += ((android.os.SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
    val len = m.getLong(MediaMetadata.METADATA_KEY_DURATION)
    Media(
        c, m.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return null,
        m.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
        (m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART))?.asImageBitmap(),
        playing, if (len > 0) pos.coerceIn(0L, len) else pos, len,
    )
}.getOrNull()

private fun clock(ms: Long): String {
    val t = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(t / 60, t % 60)
}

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
    AnimatedVisibility(
        media != null && !stopped, modifier,
        enter = fadeIn(tween(280)) + expandVertically(tween(320)) + scaleIn(tween(320), initialScale = .92f),
        exit = fadeOut(tween(200)) + shrinkVertically(tween(280)) + scaleOut(tween(280), targetScale = .92f),
    ) { last?.let { x -> Player(x) { x.c.transportControls.pause(); x.c.transportControls.stop(); stopped = true } } }
}

@Composable
private fun Player(x: Media, onStop: () -> Unit) {
    val progress by animateFloatAsState(x.progress, tween(1000, easing = LinearEasing), label = "progres")
    val shape = RoundedCornerShape(30.dp)
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(shape)) {
        // pantulan warna sampul di balik kaca (blur aktif di Android 12+)
        x.art?.let { Image(it, null, Modifier.matchParentSize().blur(40.dp).alpha(.5f), contentScale = ContentScale.Crop) }
        Column(
            Modifier.background(Brush.linearGradient(listOf(Color.White.copy(.26f), Color.White.copy(.07f), Color.Black.copy(.28f))))
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.65f), Color.White.copy(.04f), Color.White.copy(.3f))), shape)
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(.14f))) {
                    x.art?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(x.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (x.artist.isNotBlank()) Text(x.artist, color = Color.White.copy(.65f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Tap(36.dp, onStop) { Glyph("close", 12.dp) }
            }
            // progres: ketuk untuk pindah posisi
            var w by remember { mutableIntStateOf(0) }
            Box(
                Modifier.padding(top = 10.dp, end = 4.dp).fillMaxWidth().height(22.dp).onSizeChanged { w = it.width }
                    .pointerInput(x.c, x.len) {
                        detectTapGestures { o -> if (x.len > 0 && w > 0) x.c.transportControls.seekTo((o.x / w * x.len).toLong()) }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(.2f))) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(Color.White.copy(.9f)))
                }
            }
            if (x.len > 0) Row(Modifier.fillMaxWidth().padding(end = 4.dp)) {
                Text(clock(x.pos), color = Color.White.copy(.6f), fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                Text("-" + clock(x.len - x.pos), color = Color.White.copy(.6f), fontSize = 11.sp)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Tap(52.dp, { x.c.transportControls.skipToPrevious() }) { Glyph("prev", 22.dp) }
                Crossfade(x.playing, animationSpec = tween(180), label = "putar") { on ->
                    Tap(60.dp, { if (on) x.c.transportControls.pause() else x.c.transportControls.play() }, glass = true) {
                        Glyph(if (on) "pause" else "play", 26.dp)
                    }
                }
                Tap(52.dp, { x.c.transportControls.skipToNext() }) { Glyph("next", 22.dp) }
            }
        }
    }
}

@Composable
private fun Tap(size: androidx.compose.ui.unit.Dp, onClick: () -> Unit, glass: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .86f else 1f, spring(stiffness = 500f), label = "tekan")
    Box(
        Modifier.size(size).scale(scale).clip(CircleShape)
            .then(if (glass) Modifier.background(Color.White.copy(if (pressed) .34f else .2f)).border(1.dp, Color.White.copy(.35f), CircleShape) else Modifier)
            .clickable(src, null, onClick = onClick),
        contentAlignment = Alignment.Center, content = content,
    )
}

@Composable
private fun Glyph(icon: String, size: androidx.compose.ui.unit.Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        fun bar(x: Float, width: Float) = drawRoundRect(Color.White, Offset(x * w, h * .08f), Size(width * w, h * .84f), androidx.compose.ui.geometry.CornerRadius(w * .06f))
        fun tri(from: Float, to: Float) = drawPath(
            Path().apply { moveTo(from * w, h * .1f); lineTo(to * w, h * .5f); lineTo(from * w, h * .9f); close() }, Color.White,
        )
        when (icon) {
            "play" -> tri(.2f, .95f)
            "pause" -> { bar(.15f, .26f); bar(.59f, .26f) }
            "next" -> { tri(0f, .52f); tri(.48f, 1f); bar(.92f, .1f) }
            "prev" -> { tri(1f, .48f); tri(.52f, 0f); bar(-.02f, .1f) }
            else -> {
                val sw = 2.2.dp.toPx()
                drawLine(Color.White.copy(.85f), Offset(0f, 0f), Offset(w, h), sw, StrokeCap.Round)
                drawLine(Color.White.copy(.85f), Offset(w, 0f), Offset(0f, h), sw, StrokeCap.Round)
            }
        }
    }
}
