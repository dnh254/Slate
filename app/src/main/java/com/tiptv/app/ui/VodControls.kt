package com.tiptv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Locale

/** What the movie / episode controls show. */
data class VodUi(
    val title: String,
    val subtitle: String?,
    val positionMs: Long,
    val durationMs: Long,
    val bufferedMs: Long,
    val playing: Boolean,
    val speed: Float,
    val nextLabel: String?,
    /** Title logo (TMDB), shown instead of the title text when available. */
    val logo: String? = null,
)

private val SeekRed = Color(0xFFE50914)

fun formatClock(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%02d:%02d", m, sec)
}

fun speedLabel(s: Float): String = (if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "×"

/**
 * Full-screen controls for movies and episodes: the title logo and episode name bottom-left,
 * a row of small icons, then a full-width red seek bar with elapsed and remaining time.
 * ◀ / ▶ on the seek bar skip 10 s (faster when held), OK plays / pauses, ▲ reaches the icons.
 */
@Composable
fun VodControls(
    ui: VodUi,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onTracks: () -> Unit,
    onSpeed: () -> Unit,
    onBackgroundTap: () -> Unit,
) {
    val seekFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(40)
        runCatching { seekFocus.requestFocus() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color(0x33000000), 1f to Color(0xCC000000)))
            .background(Brush.horizontalGradient(0f to Color(0x99000000), 0.55f to Color.Transparent))
            .pointerInput(Unit) { detectTapGestures { onBackgroundTap() } }
    ) {
        if (!ui.playing) {
            Box(
                Modifier.align(Alignment.Center).size(76.dp).background(Color(0x59000000), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, "Paused", tint = Color.White, modifier = Modifier.size(46.dp))
            }
        }

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 26.dp)
        ) {
            TitleArea(ui)
            Spacer(Modifier.height(28.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconChip(if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (ui.playing) "Pause" else "Play", onPlayPause)
                IconChip(Icons.Rounded.Replay, "Start over", { onSeekTo(0) })
                if (ui.nextLabel != null) IconChip(Icons.Rounded.SkipNext, "Next: ${ui.nextLabel}", onNext)
                IconChip(Icons.Rounded.Subtitles, "Audio & subtitles", onTracks)
                IconChip(
                    Icons.Rounded.Speed,
                    if (ui.speed == 1f) "Speed" else "Speed ${speedLabel(ui.speed)}",
                    onSpeed,
                    badge = if (ui.speed == 1f) null else speedLabel(ui.speed),
                )
            }
            Spacer(Modifier.height(10.dp))
            SeekBar(ui, seekFocus, onSeekBy, onSeekTo, onPlayPause)
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(formatClock(ui.positionMs), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                if (ui.durationMs > 0) {
                    Text(formatClock(ui.durationMs - ui.positionMs), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Title logo (or the title in large type) with the episode line under it. */
@Composable
private fun TitleArea(ui: VodUi) {
    var logoFailed by remember(ui.logo) { mutableStateOf(false) }
    if (ui.logo != null && !logoFailed) {
        AsyncImage(
            model = ui.logo,
            contentDescription = ui.title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            onError = { logoFailed = true },
            modifier = Modifier.widthIn(max = 280.dp).heightIn(max = 96.dp),
        )
    } else {
        Text(
            ui.title,
            style = MaterialTheme.typography.displaySmall,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 520.dp),
        )
    }
    val line = ui.subtitle?.replace(" · ", ": ")?.ifBlank { null }
    if (line != null) {
        Spacer(Modifier.height(10.dp))
        Text(line, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SeekBar(
    ui: VodUi,
    focus: FocusRequester,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onPlayPause: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val dur = ui.durationMs.coerceAtLeast(1)
    val played = (ui.positionMs.toFloat() / dur).coerceIn(0f, 1f)
    val buffered = (ui.bufferedMs.toFloat() / dur).coerceIn(0f, 1f)

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .focusRequester(focus)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val repeat = e.nativeKeyEvent.repeatCount
                val step = when {
                    repeat >= 12 -> 60_000L
                    repeat >= 4 -> 30_000L
                    else -> 10_000L
                }
                when (e.key) {
                    Key.DirectionLeft -> { onSeekBy(-step); true }
                    Key.DirectionRight -> { onSeekBy(step); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        if (repeat == 0) onPlayPause()
                        true
                    }
                    else -> false
                }
            }
            .focusable(interactionSource = source)
            .pointerInput(dur) {
                detectTapGestures { o -> onSeekTo((o.x / size.width * dur).toLong().coerceIn(0, dur)) }
            }
            .pointerInput(dur) {
                detectHorizontalDragGestures { change, _ ->
                    onSeekTo((change.position.x / size.width * dur).toLong().coerceIn(0, dur))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackH = if (focused) 5.dp else 3.dp
        // Track: dim white, the buffered part brighter, then the played part in red.
        Box(Modifier.fillMaxWidth().height(trackH).background(Color(0x59FFFFFF), RoundedCornerShape(3.dp)))
        Box(Modifier.fillMaxWidth(buffered).height(trackH).background(Color(0xD9FFFFFF), RoundedCornerShape(3.dp)))
        Box(Modifier.fillMaxWidth(played).height(trackH).background(SeekRed, RoundedCornerShape(3.dp)))
        val thumb = if (focused) 20.dp else 15.dp
        Box(
            Modifier
                .offset(x = maxWidth * played - thumb / 2)
                .size(thumb)
                .background(Color.White, CircleShape)
        )
    }
}

/** Small flat icon; when highlighted it becomes a white pill with its name. */
@Composable
private fun IconChip(icon: ImageVector, label: String, onClick: () -> Unit, badge: String? = null) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.height(36.dp),
        shape = RoundedCornerShape(18.dp),
        focusScale = 1f,
        background = Color.Transparent,
        focusedBackground = Color.White,
        showRing = false,
    ) { focused ->
        Row(
            Modifier.fillMaxHeight().padding(horizontal = if (focused) 12.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(22.dp))
            if (focused) {
                Spacer(Modifier.width(6.dp))
                Text(label, color = Color.Black, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (badge != null) {
                Spacer(Modifier.width(3.dp))
                Text(badge, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
