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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
)

fun formatClock(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%d:%02d", m, sec)
}

/**
 * Full-screen controls for movies and episodes: title at the top, a thin seek bar with
 * elapsed / remaining time, and a row of round buttons. ◀ / ▶ on the seek bar skip 10 s
 * (faster when held), OK plays / pauses.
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
    val now by rememberNow()

    Box(
        Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onBackgroundTap() } }
    ) {
        // Top: title and clock
        Box(
            Modifier.fillMaxWidth().height(150.dp).background(
                Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))
            )
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 44.dp, vertical = 28.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        ui.title,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!ui.subtitle.isNullOrBlank()) {
                        Text(ui.subtitle, color = Palette.Muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(fmtTime(now), style = MaterialTheme.typography.titleLarge, color = Palette.Text)
            }
        }

        // Centre: big play icon while paused
        if (!ui.playing) {
            Box(
                Modifier.align(Alignment.Center).size(84.dp).background(Color(0x66000000), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, "Paused", tint = Color.White, modifier = Modifier.size(52.dp))
            }
        }

        // Bottom: seek bar and buttons
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))
            ).padding(start = 44.dp, end = 44.dp, top = 70.dp, bottom = 26.dp)
        ) {
            SeekBar(ui, seekFocus, onSeekBy, onSeekTo, onPlayPause)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                Text(formatClock(ui.positionMs), color = Palette.Text, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                if (ui.durationMs > 0) {
                    Text("−" + formatClock(ui.durationMs - ui.positionMs), color = Palette.Muted, style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CtlButton(if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (ui.playing) "Pause" else "Play", onPlayPause, big = true)
                CtlButton(Icons.Rounded.Replay10, "Back 10 s", { onSeekBy(-10_000) })
                CtlButton(Icons.Rounded.Forward10, "Forward 10 s", { onSeekBy(10_000) })
                Spacer(Modifier.weight(1f))
                if (ui.nextLabel != null) CtlButton(Icons.Rounded.SkipNext, "Next: ${ui.nextLabel}", onNext)
                CtlButton(Icons.Rounded.Subtitles, "Audio & subtitles", onTracks)
                CtlButton(
                    Icons.Rounded.Speed,
                    if (ui.speed == 1f) "Speed" else "Speed ${speedLabel(ui.speed)}",
                    onSpeed,
                    badge = if (ui.speed == 1f) null else speedLabel(ui.speed),
                )
            }
        }
    }
}

fun speedLabel(s: Float): String = (if (s % 1f == 0f) s.toInt().toString() else s.toString()) + "×"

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
            .height(26.dp)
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
                detectTapGestures { o -> onSeekTo((o.x / size.width * dur).toLong()) }
            }
            .pointerInput(dur) {
                detectHorizontalDragGestures { change, _ ->
                    onSeekTo((change.position.x / size.width * dur).toLong().coerceIn(0, dur))
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackH = if (focused) 8.dp else 4.dp
        Box(Modifier.fillMaxWidth().height(trackH).background(Color(0x40FFFFFF), RoundedCornerShape(4.dp)))
        Box(Modifier.fillMaxWidth(buffered).height(trackH).background(Color(0x66FFFFFF), RoundedCornerShape(4.dp)))
        Box(Modifier.fillMaxWidth(played).height(trackH).background(Palette.Accent, RoundedCornerShape(4.dp)))
        val thumb = if (focused) 18.dp else 12.dp
        Box(
            Modifier
                .offset(x = maxWidth * played - thumb / 2)
                .size(thumb)
                .background(Color.White, CircleShape)
        )
    }
}

/** Round icon button; its label shows next to it while it's highlighted. */
@Composable
private fun CtlButton(icon: ImageVector, label: String, onClick: () -> Unit, big: Boolean = false, badge: String? = null) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.height(if (big) 52.dp else 46.dp),
        shape = RoundedCornerShape(26.dp),
        focusScale = 1f,
        background = Color(0x33FFFFFF),
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        Row(
            Modifier.fillMaxHeight().padding(horizontal = if (focused) 16.dp else if (big) 14.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(if (big) 28.dp else 24.dp))
            if (focused) {
                Spacer(Modifier.width(8.dp))
                Text(label, color = Color.Black, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (badge != null) {
                Spacer(Modifier.width(4.dp))
                Text(badge, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
