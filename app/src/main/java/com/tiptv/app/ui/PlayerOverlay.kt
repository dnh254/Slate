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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiptv.app.data.Catchup
import com.tiptv.app.data.Channel
import com.tiptv.app.data.Program
import com.tiptv.app.data.Repo
import kotlinx.coroutines.delay

/** One line of the overlay schedule: a show, or the "Start over" action for the show on now. */
private sealed interface ScheduleLine {
    data class Show(val p: Program) : ScheduleLine
    data class StartOver(val p: Program) : ScheduleLine
}

/**
 * See-through guide shown over live TV (◀ in the player): the channel list on the left,
 * the highlighted channel's schedule on the right, with catch-up for past shows.
 */
@Composable
fun PlayerGuideOverlay(
    channels: List<Channel>,
    currentIndex: Int,
    onPlay: (Int) -> Unit,
    onCatchup: (Int, Program) -> Unit,
) {
    var selected by remember { mutableIntStateOf(currentIndex.coerceIn(0, (channels.size - 1).coerceAtLeast(0))) }
    val now by rememberNow()
    val listState = rememberLazyListState((currentIndex - 3).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { currentFocus.requestFocus() }
    }

    Row(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                0f to Color(0xF2000000),
                0.72f to Color(0xD9000000),
                1f to Color(0x00000000),
            )
        )
    ) {
        // Channels
        Column(Modifier.width(360.dp).fillMaxHeight().padding(top = 28.dp, start = 28.dp)) {
            Text("Channels", style = MaterialTheme.typography.titleLarge)
            Text(
                "${selected + 1} of ${channels.size}   ·   OK to watch   ·   ▶ for schedule",
                color = Palette.Muted,
                style = MaterialTheme.typography.labelSmall,
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 28.dp, end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(channels, key = { i, c -> "$i|${c.id}" }) { i, ch ->
                    OverlayChannelRow(
                        ch = ch,
                        now = now,
                        playing = i == currentIndex,
                        modifier = if (i == currentIndex) Modifier.focusRequester(currentFocus) else Modifier,
                        onFocused = { selected = i },
                        onClick = { onPlay(i) },
                    )
                }
            }
        }

        // Schedule of the highlighted channel
        val ch = channels.getOrNull(selected)
        if (ch != null) {
            key(ch.id, selected) {
                OverlaySchedule(ch, now, onPlayLive = { onPlay(selected) }, onCatchup = { onCatchup(selected, it) })
            }
        }
    }
}

@Composable
private fun OverlayChannelRow(
    ch: Channel,
    now: Long,
    playing: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val (cur, _) = Repo.nowNext(ch, now)
    FocusCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(8.dp),
        focusScale = 1f,
        background = if (playing) Palette.AccentSoft else Color.Transparent,
        focusedBackground = Palette.Text,
        showRing = false,
        onFocused = onFocused,
    ) { focused ->
        val main = if (focused) Color.Black else Palette.Text
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                ch.num.toString(),
                color = if (focused) Color.Black else Palette.Muted,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(40.dp),
                maxLines = 1,
            )
            Img(
                ch.logo, ch.name,
                Modifier.width(48.dp).height(30.dp).clip(RoundedCornerShape(4.dp)),
                contentScale = ContentScale.Fit,
                background = Color.Transparent,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(ch.name, color = main, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (cur != null) {
                    Text(
                        cur.title,
                        color = if (focused) Color.DarkGray else Palette.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (ch.catchupDays > 0) {
                Icon(Icons.Rounded.History, "Catch-up", tint = if (focused) Color.Black else Palette.Faint, modifier = Modifier.size(14.dp))
            }
        }
        if (cur != null) {
            ProgressLine(
                progressOf(now - cur.start, cur.end - cur.start) ?: 0f,
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 108.dp, end = 10.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
private fun OverlaySchedule(ch: Channel, now: Long, onPlayLive: () -> Unit, onCatchup: (Program) -> Unit) {
    LaunchedEffect(ch.id) {
        delay(250)
        Repo.requestShortEpg(ch)
    }
    val all = Repo.programs(ch)
    val earliest = if (ch.catchupDays > 0) now - minOf(ch.catchupDays, 7) * 24 * 3_600_000L else now
    val lines = remember(all, now / 60_000) {
        buildList {
            all.filter { it.end > earliest }.take(200).forEach { p ->
                add(ScheduleLine.Show(p))
                if (p.start <= now && p.end > now && Catchup.available(ch, p, now)) add(ScheduleLine.StartOver(p))
            }
        }
    }
    val currentLine = lines.indexOfFirst { it is ScheduleLine.Show && it.p.end > now }.coerceAtLeast(0)
    val state = rememberLazyListState((currentLine - 2).coerceAtLeast(0))

    Column(Modifier.width(380.dp).fillMaxHeight().padding(top = 28.dp, start = 16.dp)) {
        Text(ch.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (ch.catchupDays > 0) "Catch-up: ${ch.catchupDays} day${if (ch.catchupDays == 1) "" else "s"}" else "Schedule",
            color = Palette.Muted,
            style = MaterialTheme.typography.labelSmall,
        )
        Spacer(Modifier.height(10.dp))
        if (lines.isEmpty()) {
            Text("No guide information for this channel.", color = Palette.Faint, style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(bottom = 28.dp, end = 24.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(lines) { _, line ->
                when (line) {
                    is ScheduleLine.Show -> ScheduleRow(ch, line.p, now, onPlayLive, onCatchup)
                    is ScheduleLine.StartOver -> FocusCard(
                        onClick = { onCatchup(line.p) },
                        modifier = Modifier.fillMaxWidth().height(40.dp),
                        shape = RoundedCornerShape(8.dp),
                        focusScale = 1f,
                        background = Color.Transparent,
                        focusedBackground = Palette.Text,
                        showRing = false,
                    ) { focused ->
                        Row(Modifier.fillMaxSize().padding(start = 70.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Replay, null, tint = if (focused) Color.Black else Palette.Accent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Start over", color = if (focused) Color.Black else Palette.Accent, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleRow(ch: Channel, p: Program, now: Long, onPlayLive: () -> Unit, onCatchup: (Program) -> Unit) {
    val onNow = p.start <= now && p.end > now
    val past = p.end <= now
    val catchup = past && Catchup.available(ch, p, now)
    FocusCard(
        onClick = {
            when {
                onNow -> onPlayLive()
                catchup -> onCatchup(p)
            }
        },
        modifier = Modifier.fillMaxWidth().height(if (onNow) 64.dp else 48.dp),
        shape = RoundedCornerShape(8.dp),
        focusScale = 1f,
        background = if (onNow) Palette.Raised.copy(alpha = 0.9f) else Color.Transparent,
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        val main = when {
            focused -> Color.Black
            past && !catchup -> Palette.Faint
            past -> Palette.Muted
            else -> Palette.Text
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(60.dp)) {
                Text(fmtTime(p.start), color = if (focused) Color.Black else Palette.Muted, style = MaterialTheme.typography.labelLarge)
                val day = dayLabel(p.start, now)
                if (day != "Today") Text(day, color = if (focused) Color.DarkGray else Palette.Faint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onNow) {
                        Box(Modifier.background(Palette.Live, RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                            Text("LIVE", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(6.dp))
                    } else if (catchup) {
                        Icon(Icons.Rounded.History, "Catch-up", tint = if (focused) Color.Black else Palette.Accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        p.title.ifBlank { "Untitled" },
                        color = main,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (onNow) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onNow) {
                    Spacer(Modifier.height(5.dp))
                    ProgressLine(progressOf(now - p.start, p.end - p.start) ?: 0f, Modifier.fillMaxWidth())
                }
            }
        }
    }
}
