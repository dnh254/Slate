package com.tiptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiptv.app.data.Category
import com.tiptv.app.data.Channel
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LiveState {
    var category by mutableStateOf(CAT_ALL)
    var selected by mutableStateOf<Channel?>(null)
    val categories = LazyListState()
    val channels = LazyListState()
}

/** Categories, channel list, and a panel with what's on. Click once to select, double-click or Watch to play. */
@Composable
fun LiveScreen(nav: Nav) {
    val lib = Repo.library ?: return
    if (lib.channels.isEmpty()) {
        EmptyState("${Store.active?.name ?: "This source"} has no live channels.")
        return
    }
    val st = nav.state("live") { LiveState() }
    val favs = Store.favorites
    val recent = Store.recent
    val now by rememberNow()
    val scope = rememberCoroutineScope()
    val cats = remember(lib) {
        listOf(Category(CAT_ALL, "All channels"), Category(CAT_FAV, "Favorites"), Category(CAT_RECENT, "Recently watched")) + lib.liveCategories
    }
    val channels = remember(lib, st.category, favs, recent) {
        when (st.category) {
            CAT_ALL -> lib.channels
            CAT_FAV -> lib.channels.filter { Store.isFavorite(MediaKind.LIVE, it.id) }
            CAT_RECENT -> Store.recentIds().mapNotNull { lib.channelMap[it] }
            else -> lib.channelsByCategory[st.category].orEmpty()
        }
    }
    val selected = st.selected
    LaunchedEffect(selected?.id) {
        if (selected != null) {
            delay(300)
            Repo.requestShortEpg(selected)
        }
    }
    fun watch(ch: Channel) {
        val i = channels.indexOf(ch)
        if (i >= 0) Playback.playChannels(channels, i) else Playback.playChannels(listOf(ch), 0)
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(250.dp).fillMaxHeight().background(Palette.Panel).padding(top = 20.dp)) {
            Text("Live TV", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 20.dp))
            Text("${lib.channels.size} channels", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            LazyColumn(state = st.categories, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(cats) { c ->
                    CategoryItem(c.name, c.id == st.category) {
                        if (c.id != st.category) {
                            st.category = c.id
                            scope.launch { runCatching { st.channels.scrollToItem(0) } }
                        }
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (channels.isEmpty()) {
                EmptyState(
                    when (st.category) {
                        CAT_FAV -> "No favorite channels yet."
                        CAT_RECENT -> "Channels you watch will appear here."
                        else -> "No channels in this category."
                    }
                )
            } else {
                LazyColumn(state = st.channels, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(channels, key = { i, c -> "$i|${c.id}" }) { _, ch ->
                        ChannelRow(ch, now, Store.isFavorite(MediaKind.LIVE, ch.id), ch.id == selected?.id) {
                            if (ch.id == st.selected?.id) watch(ch) else st.selected = ch
                        }
                    }
                }
            }
        }
        InfoPanel(selected, now, { selected?.let(::watch) }, Modifier.width(340.dp).fillMaxHeight())
    }
}

@Composable
private fun ChannelRow(ch: Channel, now: Long, favorite: Boolean, selected: Boolean, onClick: () -> Unit) {
    val (cur, _) = Repo.nowNext(ch, now)
    HoverCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(64.dp),
        shape = RoundedCornerShape(10.dp),
        hoverScale = 1f,
        background = if (selected) Palette.Raised else Palette.Card,
        hoverBackground = Palette.Raised,
        ring = selected,
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(ch.num.toString(), color = Palette.Faint, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(48.dp), maxLines = 1)
            Img(ch.logo, ch.name, Modifier.width(66.dp).height(40.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Fit, background = Color.Transparent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(ch.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (cur != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(cur.title, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(10.dp))
                        ProgressLine(progressOf(now - cur.start, cur.end - cur.start) ?: 0f, Modifier.width(70.dp))
                    }
                }
            }
            if (favorite) Icon(Icons.Rounded.Favorite, null, tint = Palette.Accent, modifier = Modifier.size(16.dp))
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.PlayArrow, "Watch", tint = Palette.Text, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
private fun InfoPanel(ch: Channel?, now: Long, onWatch: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(12.dp).frosted(RoundedCornerShape(18.dp), strong = true).padding(18.dp)) {
        if (ch == null) {
            Text("Click a channel to see what's on. Click it again (or Watch) to play.", color = Palette.Muted)
            return@Column
        }
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Palette.Card), contentAlignment = Alignment.Center) {
            Img(ch.logo, ch.name, Modifier.fillMaxSize().padding(24.dp), contentScale = ContentScale.Fit, background = Color.Transparent)
        }
        Spacer(Modifier.height(14.dp))
        Text(ch.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(12.dp))
        val programs = Repo.programs(ch).filter { it.end > now }.take(6)
        val cur = programs.firstOrNull()?.takeIf { it.start <= now }
        if (programs.isEmpty()) Text("No guide information", color = Palette.Faint, style = MaterialTheme.typography.bodyMedium)
        if (cur != null) {
            Text("NOW", style = MaterialTheme.typography.labelMedium, color = Palette.Accent)
            Spacer(Modifier.height(4.dp))
            Text(cur.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${fmtTime(cur.start)} – ${fmtTime(cur.end)}", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            ProgressLine(progressOf(now - cur.start, cur.end - cur.start) ?: 0f, Modifier.fillMaxWidth())
            if (!cur.desc.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(cur.desc, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
        val upcoming = programs.drop(if (cur != null) 1 else 0).take(4)
        if (upcoming.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text("UP NEXT", style = MaterialTheme.typography.labelMedium, color = Palette.Muted)
            upcoming.forEach { p ->
                Row(Modifier.padding(top = 6.dp)) {
                    Text(fmtTime(p.start), color = Palette.Faint, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(70.dp))
                    Text(p.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        val fav = Store.isFavorite(MediaKind.LIVE, ch.id)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Watch", onWatch, icon = Icons.Rounded.PlayArrow, primary = true)
            PillButton(if (fav) "Saved" else "Favorite", { Store.toggleFavorite(MediaKind.LIVE, ch.id) }, icon = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder)
        }
    }
}
