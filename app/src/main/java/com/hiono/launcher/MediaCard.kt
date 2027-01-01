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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private data class Media(
    val c: MediaController?, val title: String, val artist: String, val art: ImageBitmap?,
    val playing: Boolean, val pos: Long, val len: Long,
) {
    val progress: Float get() = if (len > 0) (pos.toFloat() / len).coerceIn(0f, 1f) else 0f
}

/** Contoh tampilan untuk pratinjau di mode edit saat tidak ada musik diputar. */
private val demo = Media(null, "Judul Lagu", "Nama Artis", null, true, 83_000L, 215_000L)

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

/**
 * Kartu pemutar musik bergaya kaca cair. Butuh akses notifikasi.
 * style: "kaca" (lengkap), "ringkas" (satu baris + progres), "mini" (kapsul). preview: tampilkan contoh bila tidak ada musik.
 */
@Composable
fun MediaCard(modifier: Modifier = Modifier, style: String = "kaca", preview: Boolean = false) {
    val ctx = LocalContext.current
    var media by remember { mutableStateOf<Media?>(null) }
    LaunchedEffect(Unit) { while (true) { media = readMedia(ctx); delay(1000) } }
    // dimatikan pengguna: kartu disembunyikan sampai diputar lagi
    var stopped by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf<Media?>(null) }
    val shown = media ?: if (preview) demo else null
    shown?.let { last = it; if (it.playing) stopped = false }
    AnimatedVisibility(
        shown != null && (!stopped || preview), modifier,
        enter = fadeIn(tween(280)) + expandVertically(tween(320)) + scaleIn(tween(320), initialScale = .92f),
        exit = fadeOut(tween(200)) + shrinkVertically(tween(280)) + scaleOut(tween(280), targetScale = .92f),
    ) {
        last?.let { x ->
            Box(Modifier.animateContentSize()) {
                Crossfade(style, animationSpec = tween(220), label = "gaya") { s ->
                    Player(x, s) { x.c?.transportControls?.let { t -> t.pause(); t.stop() }; stopped = true }
                }
            }
        }
    }
}

@Composable
private fun Player(x: Media, style: String, onStop: () -> Unit) {
    val progress by animateFloatAsState(x.progress, tween(1000, easing = LinearEasing), label = "progres")
    when (style) {
        "mini" -> Shell(x, 28.dp, PaddingValues(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Art(x, 40.dp, 20.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Titles(x, 15.sp, 12.sp) }
                PlayPause(x, 44.dp, 18.dp)
                Tap(36.dp, { x.c?.transportControls?.skipToNext() }) { Glyph("next", 16.dp) }
            }
        }
        "ringkas" -> Shell(x, 26.dp, PaddingValues(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Art(x, 46.dp, 12.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Titles(x, 15.sp, 13.sp) }
                Tap(38.dp, { x.c?.transportControls?.skipToPrevious() }) { Glyph("prev", 16.dp) }
                PlayPause(x, 44.dp, 18.dp)
                Tap(38.dp, { x.c?.transportControls?.skipToNext() }) { Glyph("next", 16.dp) }
            }
            Bar(x, progress, Modifier.padding(end = 4.dp))
        }
        else -> Shell(x, 30.dp, PaddingValues(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Art(x, 56.dp, 14.dp)
                Column(Modifier.weight(1f).padding(horizontal = 14.dp)) { Titles(x, 16.sp, 14.sp) }
                Tap(36.dp, onStop) { Glyph("close", 12.dp) }
            }
            Bar(x, progress, Modifier.padding(top = 10.dp, end = 4.dp))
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
                Tap(52.dp, { x.c?.transportControls?.skipToPrevious() }) { Glyph("prev", 22.dp) }
                PlayPause(x, 60.dp, 26.dp)
                Tap(52.dp, { x.c?.transportControls?.skipToNext() }) { Glyph("next", 22.dp) }
            }
        }
    }
}

@Composable
private fun Shell(x: Media, radius: Dp, pad: PaddingValues, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(radius)
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(shape)) {
        // pantulan warna sampul di balik kaca (blur aktif di Android 12+)
        x.art?.let { Image(it, null, Modifier.matchParentSize().blur(40.dp).alpha(.5f), contentScale = ContentScale.Crop) }
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(Color.White.copy(.26f), Color.White.copy(.07f), Color.Black.copy(.28f))))
                .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.65f), Color.White.copy(.04f), Color.White.copy(.3f))), shape)
                .padding(pad),
            content = content,
        )
    }
}

@Composable
private fun Art(x: Media, size: Dp, radius: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(Color.White.copy(.14f))) {
        x.art?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun Titles(x: Media, title: TextUnit, artist: TextUnit) {
    Text(x.title, color = Color.White, fontSize = title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (x.artist.isNotBlank()) Text(x.artist, color = Color.White.copy(.65f), fontSize = artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Garis progres: ketuk untuk pindah posisi. */
@Composable
private fun Bar(x: Media, progress: Float, modifier: Modifier = Modifier) {
    var w by remember { mutableIntStateOf(0) }
    Box(
        modifier.fillMaxWidth().height(22.dp).onSizeChanged { w = it.width }
            .pointerInput(x.c, x.len) {
                detectTapGestures { o -> if (x.len > 0 && w > 0) x.c?.transportControls?.seekTo((o.x / w * x.len).toLong()) }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(Color.White.copy(.2f))) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(Color.White.copy(.9f)))
        }
    }
}

@Composable
private fun PlayPause(x: Media, box: Dp, glyph: Dp) {
    Crossfade(x.playing, animationSpec = tween(180), label = "putar") { on ->
        Tap(box, { x.c?.transportControls?.let { if (on) it.pause() else it.play() } }, glass = true) {
            Glyph(if (on) "pause" else "play", glyph)
        }
    }
}

@Composable
private fun Tap(size: Dp, onClick: () -> Unit, glass: Boolean = false, content: @Composable BoxScope.() -> Unit) {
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
private fun Glyph(icon: String, size: Dp) {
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
