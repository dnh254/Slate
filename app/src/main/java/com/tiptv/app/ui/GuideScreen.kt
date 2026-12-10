package com.tiptv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tiptv.app.Playback
import com.tiptv.app.data.Catchup
import com.tiptv.app.data.Category
import com.tiptv.app.data.Channel
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Program
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val MIN = 60_000L
private const val HALF_HOUR = 30 * MIN
private const val WINDOW_MIN = 120
private const val WINDOW = WINDOW_MIN * MIN
private const val DAY = 24 * 60 * MIN

/** Focus key for a row's channel cell (programme cells use their start time). */
private const val CHANNEL_CELL = Long.MIN_VALUE
/** Focus key for the placeholder cell of a channel with no listings. */
private const val NO_INFO_CELL = Long.MIN_VALUE + 1

private val ChannelCol = 210.dp
private val RowHeight = 60.dp

/** Start of the local half hour containing [t]. */
fun floorHalfHour(t: Long): Long {
    val off = TimeZone.getDefault().getOffset(t)
    return Math.floorDiv(t + off, HALF_HOUR) * HALF_HOUR - off
}

/** "Today", "Tomorrow", "Yesterday" or a short date. */
fun dayLabel(t: Long, now: Long = System.currentTimeMillis()): String {
    fun dayOf(x: Long) = Calendar.getInstance().apply { timeInMillis = x }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
    return when (dayOf(t)) {
        dayOf(now) -> "Today"
        dayOf(now + DAY) -> "Tomorrow"
        dayOf(now - DAY) -> "Yesterday"
        else -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(t))
    }
}

class GuideState {
    var category by mutableStateOf(CAT_ALL)
    var windowStart by mutableLongStateOf(0L)
    val list = LazyListState()
    /** (channel id, focus key) of the cell that should take focus once it's on screen. */
    var pendingFocus by mutableStateOf<Pair<String, Long>?>(null)
    var focusedChannel by mutableStateOf<Channel?>(null)
    var focusedProgram by mutableStateOf<Program?>(null)
    var message by mutableStateOf<String?>(null)
    var opened = false
}

/** Grid TV guide: channels down the side, a two-hour timeline across, a line marking now. */
@Composable
fun GuideScreen(nav: Nav) {
    val lib = Repo.library ?: return
    if (lib.channels.isEmpty()) {
        EmptyState("${Store.active?.name ?: "This source"} has no live channels.\nAdd an Xtream or M3U source in Settings for the TV guide.")
        return
    }
    val ctx = LocalContext.current
    val st = nav.state("guide") { GuideState() }
    val now by rememberNow()
    val favs = Store.favorites
    val recent = Store.recent
    val scope = rememberCoroutineScope()

    if (st.windowStart == 0L) st.windowStart = floorHalfHour(now)
    val pastDays = minOf(lib.maxCatchupDays, 7)
    val minStart = floorHalfHour(now) - if (pastDays > 0) pastDays * DAY else 3 * 60 * MIN
    val maxStart = floorHalfHour(now) + 34 * 60 * MIN
    fun setWindow(t: Long) {
        st.windowStart = t.coerceIn(minStart, maxStart)
    }

    val cats = remember(lib) {
        buildList {
            add(Category(CAT_ALL, "All channels"))
            add(Category(CAT_FAV, "Favorites"))
            add(Category(CAT_RECENT, "Recently watched"))
            addAll(lib.liveCategories)
        }
    }
    val channels = remember(lib, st.category, favs, recent) {
        when (st.category) {
            CAT_ALL -> lib.channels
            CAT_FAV -> lib.channels.filter { Store.isFavorite(MediaKind.LIVE, it.id) }
            CAT_RECENT -> Store.recentIds().mapNotNull { lib.channelMap[it] }
            else -> lib.channelsByCategory[st.category].orEmpty()
        }
    }

    fun focusFirstRow(list: List<Channel>) {
        val ch = list.firstOrNull() ?: return
        val cur = Repo.nowNext(ch).first
        st.pendingFocus = ch.id to (cur?.start ?: CHANNEL_CELL)
    }

    LaunchedEffect(Unit) {
        if (!st.opened) {
            st.opened = true
            delay(100)
            focusFirstRow(channels)
        } else {
            val ch = st.focusedChannel
            if (ch != null) st.pendingFocus = ch.id to (st.focusedProgram?.start ?: CHANNEL_CELL)
        }
    }
    // A focus request nobody could take (row scrolled away) shouldn't linger.
    LaunchedEffect(st.pendingFocus) {
        if (st.pendingFocus != null) {
            delay(1500)
            st.pendingFocus = null
        }
    }
    LaunchedEffect(st.message) {
        if (st.message != null) {
            delay(3500)
            st.message = null
        }
    }

    fun open(index: Int, ch: Channel, p: Program?) {
        val t = System.currentTimeMillis()
        when {
            p == null || (p.start <= t && p.end > t) -> Playback.playChannels(ctx, channels, index)
            p.start < t -> if (Catchup.available(ch, p, t)) {
                Playback.playChannels(ctx, channels, index, catchup = p)
            } else {
                st.message = "Catch-up isn't available for ${ch.name}"
            }
            else -> st.message = "${p.title} starts ${dayLabel(p.start).lowercase()} at ${fmtTime(p.start)}"
        }
    }

    Column(Modifier.fillMaxSize()) {
        GuideHeader(st, now, onNow = {
            setWindow(floorHalfHour(System.currentTimeMillis()))
            focusFirstRow(channels)
            scope.launch { runCatching { st.list.scrollToItem(0) } }
        })

        LazyRow(
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(cats) { c ->
                Chip(c.name, selected = c.id == st.category, onClick = {
                    if (st.category != c.id) {
                        st.category = c.id
                        scope.launch { runCatching { st.list.scrollToItem(0) } }
                    }
                })
            }
        }

        if (channels.isEmpty()) {
            EmptyState(
                when (st.category) {
                    CAT_FAV -> "No favorite channels yet."
                    CAT_RECENT -> "Channels you watch will appear here."
                    else -> "No channels in this category."
                }
            )
            return@Column
        }

        // Touch screens: swipe sideways to move through time, half an hour at a time.
        var dragged by remember { mutableFloatStateOf(0f) }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragged = 0f },
                    onHorizontalDrag = { change, amount ->
                        dragged += amount
                        val step = 120.dp.toPx()
                        if (dragged <= -step) {
                            setWindow(st.windowStart + HALF_HOUR)
                            dragged = 0f
                            change.consume()
                        } else if (dragged >= step) {
                            setWindow(st.windowStart - HALF_HOUR)
                            dragged = 0f
                            change.consume()
                        }
                    },
                )
            }
        ) {
            val timelineWidth = maxWidth - ChannelCol - 16.dp
            val dpPerMin = timelineWidth / WINDOW_MIN.toFloat()
            val windowStart = st.windowStart

            Column(Modifier.fillMaxSize()) {
                TimeRuler(windowStart, timelineWidth, dpPerMin, now)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = st.list,
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(channels, key = { i, c -> "$i|${c.id}" }) { i, ch ->
                            GuideRow(
                                ch = ch,
                                st = st,
                                now = now,
                                windowStart = windowStart,
                                timelineWidth = timelineWidth,
                                dpPerMin = dpPerMin,
                                minStart = minStart,
                                setWindow = ::setWindow,
                                onOpen = { p -> open(i, ch, p) },
                            )
                        }
                    }
                    // The "now" line.
                    if (now in windowStart until windowStart + WINDOW) {
                        Box(
                            Modifier
                                .offset(x = ChannelCol + dpPerMin * ((now - windowStart) / MIN.toFloat()))
                                .width(2.dp)
                                .fillMaxHeight()
                                .background(Palette.Live)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideHeader(st: GuideState, now: Long, onNow: () -> Unit) {
    val ch = st.focusedChannel
    val p = st.focusedProgram
    Row(
        Modifier.fillMaxWidth().height(132.dp).padding(start = 24.dp, end = 24.dp, top = 20.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                p?.title?.ifBlank { null } ?: ch?.name ?: "TV Guide",
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val catchup = ch != null && p != null && p.end <= now && Catchup.available(ch, p, now)
            val meta = listOfNotNull(
                ch?.let { "${it.num}  ${it.name}" },
                p?.let { "${dayLabel(it.start, now)}  ${fmtTime(it.start)} – ${fmtTime(it.end)}" },
                when {
                    p == null -> null
                    p.start <= now && p.end > now -> "On now"
                    catchup -> "Catch-up available"
                    else -> null
                },
            ).joinToString("   ·   ")
            if (meta.isNotEmpty()) {
                Text(meta, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
            val msg = st.message
            if (msg != null) {
                Spacer(Modifier.height(6.dp))
                Text(msg, color = Palette.Accent, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            } else if (!p?.desc.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    p?.desc ?: "",
                    color = Palette.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(fmtTime(now), style = MaterialTheme.typography.headlineSmall)
            Text(
                SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date(now)),
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Chip("Jump to now", selected = false, onClick = onNow)
        }
    }
}

@Composable
private fun TimeRuler(windowStart: Long, timelineWidth: Dp, dpPerMin: Dp, now: Long) {
    Row(Modifier.fillMaxWidth().height(28.dp)) {
        Box(Modifier.width(ChannelCol).fillMaxHeight().padding(start = 24.dp), contentAlignment = Alignment.CenterStart) {
            Text(dayLabel(windowStart, now), color = Palette.Accent, style = MaterialTheme.typography.labelLarge)
        }
        Box(Modifier.width(timelineWidth).fillMaxHeight()) {
            for (k in 0 until WINDOW_MIN / 30) {
                val t = windowStart + k * HALF_HOUR
                Text(
                    fmtTime(t),
                    color = Palette.Muted,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.offset(x = dpPerMin * (k * 30f)).padding(start = 6.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun GuideRow(
    ch: Channel,
    st: GuideState,
    now: Long,
    windowStart: Long,
    timelineWidth: Dp,
    dpPerMin: Dp,
    minStart: Long,
    setWindow: (Long) -> Unit,
    onOpen: (Program?) -> Unit,
) {
    val epg = Repo.epg
    LaunchedEffect(ch.id, epg) {
        delay(350)
        Repo.requestShortEpg(ch)
    }
    val all = Repo.programs(ch)
    val windowEnd = windowStart + WINDOW
    val visible = all.filter { it.end > windowStart && it.start < windowEnd }
    val favorite = Store.isFavorite(MediaKind.LIVE, ch.id)

    fun keyHandler(p: Program?): (androidx.compose.ui.input.key.KeyEvent) -> Boolean = handler@{ e ->
        if (e.type != KeyEventType.KeyDown) return@handler false
        val ws = st.windowStart
        val we = ws + WINDOW
        when (e.key) {
            Key.DirectionRight -> {
                if (p == null) return@handler true
                val i = all.indexOfFirst { it.start == p.start }
                val next = all.getOrNull(i + 1)
                if (next == null) {
                    if (p.end > we) setWindow(ws + HALF_HOUR)
                    return@handler true
                }
                if (next.start >= we - 10 * MIN) {
                    setWindow(maxOf(ws + HALF_HOUR, floorHalfHour(next.start) - HALF_HOUR))
                    st.pendingFocus = ch.id to next.start
                    return@handler true
                }
                false
            }
            Key.DirectionLeft -> {
                if (p == null) return@handler false
                val i = all.indexOfFirst { it.start == p.start }
                val prev = all.getOrNull(i - 1)
                if (prev == null) {
                    if (p.start < ws && ws > minStart) {
                        setWindow(ws - HALF_HOUR)
                        return@handler true
                    }
                    return@handler false
                }
                if (prev.end <= ws + 10 * MIN) {
                    if (ws <= minStart) return@handler false
                    setWindow(minOf(ws - HALF_HOUR, floorHalfHour(prev.start)))
                    st.pendingFocus = ch.id to prev.start
                    return@handler true
                }
                false
            }
            else -> false
        }
    }

    Row(Modifier.fillMaxWidth().height(RowHeight).padding(vertical = 2.dp)) {
        // Channel cell
        val chRequester = remember { FocusRequester() }
        PendingFocus(st, ch.id, CHANNEL_CELL, chRequester)
        FocusCard(
            onClick = { onOpen(null) },
            modifier = Modifier.width(ChannelCol).fillMaxHeight().padding(start = 12.dp, end = 4.dp).focusRequester(chRequester),
            shape = RoundedCornerShape(8.dp),
            focusScale = 1f,
            background = Palette.Panel,
            focusedBackground = Palette.Text,
            showRing = false,
            onFocused = {
                st.focusedChannel = ch
                st.focusedProgram = Repo.nowNext(ch).first
            },
        ) { focused ->
            val color = if (focused) Color.Black else Palette.Text
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ch.num.toString(),
                    color = if (focused) Color.Black else Palette.Faint,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.width(34.dp),
                    maxLines = 1,
                )
                Img(
                    ch.logo,
                    ch.name,
                    Modifier.width(46.dp).height(30.dp).clip(RoundedCornerShape(4.dp)),
                    contentScale = ContentScale.Fit,
                    background = Color.Transparent,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    ch.name,
                    color = color,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (favorite) {
                    Icon(Icons.Rounded.Favorite, null, tint = if (focused) Color.Black else Palette.Accent, modifier = Modifier.size(12.dp))
                }
            }
        }

        // Timeline
        Box(Modifier.width(timelineWidth).fillMaxHeight()) {
            if (visible.isEmpty()) {
                key(NO_INFO_CELL) {
                    ProgramCell(
                        ch = ch, p = null, st = st, now = now, focusKey = NO_INFO_CELL,
                        x = 0.dp, width = timelineWidth - 3.dp,
                        onKey = keyHandler(null), onClick = { onOpen(null) },
                    )
                }
            } else {
                visible.forEach { p ->
                    key(p.start) {
                        val s = maxOf(p.start, windowStart)
                        val e = minOf(p.end, windowEnd)
                        val x = dpPerMin * ((s - windowStart) / MIN.toFloat())
                        val w = (dpPerMin * ((e - s) / MIN.toFloat()) - 3.dp).coerceAtLeast(6.dp)
                        ProgramCell(
                            ch = ch, p = p, st = st, now = now, focusKey = p.start,
                            x = x, width = w,
                            onKey = keyHandler(p), onClick = { onOpen(p) },
                        )
                    }
                }
            }
        }
    }
}

/** Requests focus for this cell when it's the one [GuideState.pendingFocus] is waiting for. */
@Composable
private fun PendingFocus(st: GuideState, channelId: String, focusKey: Long, requester: FocusRequester) {
    val target = st.pendingFocus
    if (target != null && target.first == channelId && target.second == focusKey) {
        LaunchedEffect(target) {
            delay(30)
            if (runCatching { requester.requestFocus() }.isSuccess) st.pendingFocus = null
        }
    }
}

@Composable
private fun ProgramCell(
    ch: Channel,
    p: Program?,
    st: GuideState,
    now: Long,
    focusKey: Long,
    x: Dp,
    width: Dp,
    onKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean,
    onClick: () -> Unit,
) {
    val requester = remember { FocusRequester() }
    PendingFocus(st, ch.id, focusKey, requester)
    val onNow = p != null && p.start <= now && p.end > now
    val past = p != null && p.end <= now
    val catchup = p != null && p.start < now && Catchup.available(ch, p, now)

    FocusCard(
        onClick = onClick,
        modifier = Modifier
            .offset(x = x)
            .width(width)
            .fillMaxHeight()
            .onPreviewKeyEvent(onKey)
            .focusRequester(requester),
        shape = RoundedCornerShape(6.dp),
        focusScale = 1f,
        background = if (onNow) Palette.Raised else Palette.Card,
        focusedBackground = Palette.Text,
        showRing = false,
        onFocused = {
            st.focusedChannel = ch
            st.focusedProgram = p
        },
    ) { focused ->
        val main = when {
            focused -> Color.Black
            past -> Palette.Muted
            else -> Palette.Text
        }
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (catchup && past) {
                    Icon(
                        Icons.Rounded.History,
                        contentDescription = "Catch-up",
                        tint = if (focused) Color.Black else Palette.Accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    p?.title?.ifBlank { null } ?: if (p == null) "No information" else "Untitled",
                    color = if (p == null && !focused) Palette.Faint else main,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (onNow) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (p != null && width > 110.dp) {
                Text(
                    "${fmtTime(p.start)} – ${fmtTime(p.end)}",
                    color = if (focused) Color.DarkGray else Palette.Faint,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
        if (onNow && p != null) {
            ProgressLine(
                progressOf(now - p.start, p.end - p.start) ?: 0f,
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}
