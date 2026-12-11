package com.tiptv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiptv.app.Playback
import com.tiptv.app.data.Category
import com.tiptv.app.data.Channel
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val CAT_ALL = "__all"
const val CAT_FAV = "__fav"
const val CAT_RECENT = "__recent"

class LiveState {
    var category by mutableStateOf(CAT_ALL)
    var selected by mutableStateOf<Channel?>(null)
    val categoryList = LazyListState()
    val channelList = LazyListState()
    var focusIndex = -1
}

@Composable
fun LiveScreen(nav: Nav) {
    val lib = Repo.library ?: return
    if (lib.channels.isEmpty()) {
        EmptyState("${Store.active?.name ?: "This source"} has no live channels.\nAdd an Xtream or M3U source in Settings for Live TV.")
        return
    }
    val ctx = LocalContext.current
    val st = nav.state("live") { LiveState() }
    val favs = Store.favorites
    val recent = Store.recent
    val scope = rememberCoroutineScope()
    val now by rememberNow()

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

    fun selectCategory(id: String) {
        if (id == st.category) return
        st.category = id
        st.focusIndex = -1
        scope.launch { runCatching { st.channelList.scrollToItem(0) } }
    }

    val restore = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (st.focusIndex >= 0) {
            delay(80)
            runCatching { restore.requestFocus() }
        }
    }
    val selected = st.selected
    val preview = rememberLivePreview()
    LaunchedEffect(selected?.id) {
        if (selected != null) {
            delay(400)
            Repo.requestShortEpg(selected)
            // Start the mini player once the highlight has settled, not for every channel scrolled past.
            delay(350)
            preview.play(selected)
        }
    }
    fun watch(list: List<Channel>, index: Int) {
        preview.stop() // free the provider connection before the full player opens
        Playback.playChannels(ctx, list, index)
    }

    if (MobileApp) {
        MobileLiveLayout(st, cats, channels, now, preview, { selectCategory(it) }, { list, i -> watch(list, i) })
        return
    }

    Row(Modifier.fillMaxSize()) {
        // Categories
        Column(Modifier.width(210.dp).fillMaxHeight().background(Palette.Panel).padding(top = 24.dp)) {
            Text("Live TV", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 18.dp))
            Text(
                "${lib.channels.size} channels",
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
            )
            LazyColumn(
                state = st.categoryList,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                items(cats) { c ->
                    CategoryItem(
                        c.name,
                        selected = c.id == st.category,
                        onClick = { selectCategory(c.id) },
                        onFocused = { selectCategory(c.id) },
                    )
                }
            }
        }

        // Channel list
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (channels.isEmpty()) {
                EmptyState(
                    when (st.category) {
                        CAT_FAV -> "No favorite channels yet.\nSelect a channel and press Favorite."
                        CAT_RECENT -> "Channels you watch will appear here."
                        else -> "No channels in this category."
                    }
                )
            } else {
                LazyColumn(
                    state = st.channelList,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(channels, key = { i, c -> "$i|${c.id}" }) { i, ch ->
                        ChannelRow(
                            ch = ch,
                            now = now,
                            favorite = Store.isFavorite(MediaKind.LIVE, ch.id),
                            modifier = if (i == st.focusIndex) Modifier.focusRequester(restore) else Modifier,
                            onFocused = {
                                st.selected = ch
                                st.focusIndex = i
                            },
                            onClick = { watch(channels, i) },
                        )
                    }
                }
            }
        }

        // Guide panel
        ChannelInfoPanel(
            ch = selected,
            now = now,
            preview = preview,
            onPlay = {
                if (selected != null) {
                    val idx = channels.indexOf(selected)
                    if (idx >= 0) watch(channels, idx) else watch(listOf(selected), 0)
                }
            },
            modifier = Modifier.width(290.dp).fillMaxHeight(),
        )
    }
}

@Composable
private fun ChannelRow(
    ch: Channel,
    now: Long,
    favorite: Boolean,
    modifier: Modifier,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    val (cur, _) = Repo.nowNext(ch, now)
    FocusCard(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(62.dp),
        focusScale = 1.02f,
        background = Palette.Card,
        focusedBackground = Palette.Raised,
        onFocused = onFocused,
    ) { focused ->
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                ch.num.toString(),
                color = if (focused) Palette.Text else Palette.Faint,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(44.dp),
                maxLines = 1,
            )
            Img(
                ch.logo,
                ch.name,
                Modifier.width(62.dp).height(38.dp).clip(RoundedCornerShape(6.dp)),
                contentScale = ContentScale.Fit,
                background = Color.Transparent,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    ch.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (cur != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            cur.title,
                            color = Palette.Muted,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(10.dp))
                        ProgressLine(progressOf(now - cur.start, cur.end - cur.start) ?: 0f, Modifier.width(60.dp))
                    }
                }
            }
            if (favorite) {
                Icon(Icons.Rounded.Favorite, null, tint = Palette.Accent, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun ChannelInfoPanel(ch: Channel?, now: Long, preview: LivePreview, onPlay: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(10.dp).frosted(RoundedCornerShape(18.dp), strong = true).padding(14.dp)) {
        if (ch == null) {
            Text("Select a channel to see what's on.", color = Palette.Muted)
        } else {
            LivePreviewWindow(preview, ch, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
            Spacer(Modifier.height(14.dp))
            Text(ch.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))

            val programs = Repo.programs(ch).filter { it.end > now }.take(5)
            val cur = programs.firstOrNull()?.takeIf { it.start <= now }
            val upcoming = programs.drop(if (cur != null) 1 else 0).take(2)
            if (programs.isEmpty()) {
                Text("No guide information", color = Palette.Faint, style = MaterialTheme.typography.bodyMedium)
            }
            if (cur != null) {
                Text("NOW", style = MaterialTheme.typography.labelMedium, color = Palette.Accent)
                Spacer(Modifier.height(4.dp))
                Text(cur.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${fmtTime(cur.start)} – ${fmtTime(cur.end)}",
                    color = Palette.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(6.dp))
                ProgressLine(progressOf(now - cur.start, cur.end - cur.start) ?: 0f, Modifier.fillMaxWidth())
                if (!cur.desc.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(cur.desc, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (upcoming.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("UP NEXT", style = MaterialTheme.typography.labelMedium, color = Palette.Muted)
                upcoming.forEach { p ->
                    Row(Modifier.padding(top = 6.dp)) {
                        Text(fmtTime(p.start), color = Palette.Faint, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(64.dp))
                        Text(p.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            val fav = Store.isFavorite(MediaKind.LIVE, ch.id)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Watch", onPlay, icon = Icons.Rounded.PlayArrow, primary = true)
                PillButton(
                    if (fav) "Saved" else "Favorite",
                    onClick = { Store.toggleFavorite(MediaKind.LIVE, ch.id) },
                    icon = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                )
            }
        }
    }
}
