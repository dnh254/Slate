package com.tiptv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiptv.app.data.SubTiming
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs

data class SubOption(val id: String, val label: String, val detail: String? = null)

/** What the player's subtitle menu shows. */
data class SubPanelState(
    val options: List<SubOption>,
    val selectedId: String,
    /** Timing controls apply (a downloaded subtitle file is showing). */
    val timingEditable: Boolean,
    val timing: SubTiming,
    val syncStatus: String,
    val audioOptions: List<SubOption> = emptyList(),
    val selectedAudio: String? = null,
)

fun formatOffset(ms: Long): String {
    val s = String.format(Locale.US, "%.1f", abs(ms) / 1000.0)
    return when {
        ms > 0 -> "+$s s"
        ms < 0 -> "−$s s"
        else -> "0.0 s"
    }
}

/** See-through subtitle menu over the video (▼ in the player): pick a track, adjust or auto-sync timing. */
@Composable
fun SubtitlePanel(
    state: SubPanelState,
    onSelect: (String) -> Unit,
    onNudge: (Long) -> Unit,
    onAutoSync: () -> Unit,
    onResetTiming: () -> Unit,
    onSelectAudio: (String) -> Unit = {},
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { first.requestFocus() }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                0f to Color(0x00000000),
                0.45f to Color(0xC0000000),
                1f to Color(0xF2000000),
            )
        ),
        contentAlignment = Alignment.CenterEnd,
    ) {
        LazyColumn(
            Modifier.width(440.dp).fillMaxHeight(),
            contentPadding = PaddingValues(top = 32.dp, bottom = 32.dp, start = 16.dp, end = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (state.audioOptions.size > 1) {
                item {
                    Text("Audio", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                }
                items(state.audioOptions, key = { "a:" + it.id }) { o ->
                    PanelRow(
                        label = o.label,
                        detail = o.detail,
                        icon = if (o.id == state.selectedAudio) Icons.Rounded.Check else null,
                        modifier = Modifier,
                        onClick = { onSelectAudio(o.id) },
                    )
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
            item {
                Text("Subtitles", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
            }
            items(state.options, key = { it.id }) { o ->
                val selected = o.id == state.selectedId
                PanelRow(
                    label = o.label,
                    detail = o.detail,
                    icon = if (selected) Icons.Rounded.Check else null,
                    modifier = if (selected) Modifier.focusRequester(first) else Modifier,
                    onClick = { onSelect(o.id) },
                )
            }
            if (state.timingEditable) {
                item {
                    Spacer(Modifier.height(16.dp))
                    Text("Timing", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    DelayRow(state.timing, onNudge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        state.syncStatus,
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                }
                item { PanelRow("Auto-sync again", "Match the subtitles to the dialogue", Icons.Rounded.AutoFixHigh, Modifier, onAutoSync) }
                item { PanelRow("Original timing", "Undo all timing changes", Icons.Rounded.Restore, Modifier, onResetTiming) }
            }
        }
    }
}

@Composable
private fun PanelRow(label: String, detail: String?, icon: ImageVector?, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(if (detail != null) 58.dp else 46.dp),
        shape = RoundedCornerShape(8.dp),
        focusScale = 1f,
        background = Color.Transparent,
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(30.dp)) {
                if (icon != null) Icon(icon, null, tint = if (focused) Color.Black else Palette.Accent, modifier = Modifier.size(20.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    color = if (focused) Color.Black else Palette.Text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (detail != null) {
                    Text(
                        detail,
                        color = if (focused) Color.DarkGray else Palette.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** "Delay +1.8 s" — ◀ / ▶ move the subtitles 0.1 s earlier / later. */
@Composable
private fun DelayRow(timing: SubTiming, onNudge: (Long) -> Unit) {
    FocusCard(
        onClick = {},
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { onNudge(-100); true }
                    Key.DirectionRight -> { onNudge(100); true }
                    else -> false
                }
            },
        shape = RoundedCornerShape(8.dp),
        focusScale = 1f,
        background = Palette.Raised.copy(alpha = 0.7f),
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        val c = if (focused) Color.Black else Palette.Text
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ChevronLeft, "Earlier", tint = c, modifier = Modifier.size(26.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Delay  ${formatOffset(timing.offsetMs)}", color = c, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (timing.scale != 1.0) "◀ earlier  ·  ▶ later  ·  speed corrected" else "◀ earlier  ·  ▶ later",
                    color = if (focused) Color.DarkGray else Palette.Muted,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Icon(Icons.Rounded.ChevronRight, "Later", tint = c, modifier = Modifier.size(26.dp))
        }
    }
}
