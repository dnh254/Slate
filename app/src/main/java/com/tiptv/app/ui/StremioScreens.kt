package com.tiptv.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiptv.app.Playback
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Store
import com.tiptv.app.data.Stremio
import com.tiptv.app.data.StremioCatalog
import com.tiptv.app.data.StremioItem
import com.tiptv.app.data.StremioMeta
import com.tiptv.app.data.StremioStream
import com.tiptv.app.data.StremioVideo
import com.tiptv.app.data.VodItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Poster card for a title from a Stremio add-on. */
@Composable
fun StremioPoster(s: StremioItem, nav: Nav, width: androidx.compose.ui.unit.Dp? = 124.dp) {
    PosterCard(
        s.name, s.poster,
        onClick = { nav.push(Route.StremioInfo(s)) },
        width = width,
        subtitle = posterMeta(s.year, s.imdbRating ?: imdbRating(s.name, s.year, tv = s.isSeries)),
        tv = s.isSeries,
    )
}

/** One add-on catalog as a row on Home ("Popular · Cinemeta"). */
@Composable
fun StremioCatalogRow(c: StremioCatalog, nav: Nav) {
    val list by produceState(emptyList<StremioItem>(), c) { value = Stremio.catalog(c) }
    RowSection("${c.name} · ${c.addonName}", list) { s -> StremioPoster(s, nav) }
}

/** Movie / series page for an add-on title: info, episodes, and a picker of the links add-ons offer. */
@Composable
fun StremioDetailScreen(item: StremioItem, nav: Nav) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var meta by remember(item.id) { mutableStateOf<StremioMeta?>(null) }
    LaunchedEffect(item.id) { meta = Stremio.meta(item) }
    val m = meta?.item ?: item
    val videos = meta?.videos.orEmpty()
    val seasons = remember(videos) { videos.map { it.season }.distinct() }
    var season by remember(item.id) { mutableIntStateOf(-1) }
    val shownSeason = if (season in seasons) season else seasons.firstOrNull { it > 0 } ?: seasons.firstOrNull() ?: -1
    val episodes = videos.filter { it.season == shownSeason }
    val watch = Store.watch

    // Source picker
    var pickerOpen by remember { mutableStateOf(false) }
    var pickingFor by remember { mutableStateOf<StremioVideo?>(null) }
    var streams by remember { mutableStateOf<List<StremioStream>?>(null) }
    fun openPicker(v: StremioVideo?) {
        pickingFor = v
        streams = null
        pickerOpen = true
        scope.launch { streams = Stremio.streams(m.type, v?.id ?: m.id) }
    }
    fun play(s: StremioStream) {
        val v = pickingFor
        val vod = if (v == null) {
            VodItem(m.watchKey, MediaKind.MOVIE, m.name, m.year, m.background ?: m.poster, s.url, null, year = m.year)
        } else {
            VodItem(v.watchKey, MediaKind.EPISODE, m.name, Stremio.episodeLabel(v), v.thumbnail ?: m.background ?: m.poster, s.url, m.id, m.year, v.season, v.episode)
        }
        pickerOpen = false
        Playback.playVod(ctx, listOf(vod), resume = true)
    }

    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { playFocus.requestFocus() }
    }

    Box(Modifier.fillMaxSize()) {
        Backdrop(m.background ?: m.poster)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Column(Modifier.padding(start = Gutter, end = Gutter, top = if (MobileApp) 24.dp else 180.dp).widthIn(max = 720.dp)) {
                    TitleBlock(m.logo, m.name)
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.horizontalScroll(rememberScrollState())) {
                        MetaRow(rating = m.imdbRating ?: imdbRating(m.name, m.year, m.isSeries), date = m.year, genre = m.genres, extra = meta?.runtime)
                    }
                    Spacer(Modifier.height(12.dp))
                    ExpandablePlot(m.description)
                    val entry = watch[m.watchKey]
                    if (!m.isSeries && Store.isResumable(entry) && entry != null) {
                        Spacer(Modifier.height(12.dp))
                        ProgressLine(progressOf(entry.position, entry.duration) ?: 0f, Modifier.width(300.dp))
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!m.isSeries) {
                            PillButton(
                                if (Store.isResumable(entry)) "Resume" else "Play",
                                { openPicker(null) },
                                Modifier.focusRequester(playFocus),
                                icon = Icons.Rounded.PlayArrow,
                                primary = true,
                            )
                        } else if (meta == null) {
                            CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                        }
                        val fav = Stremio.isSaved(m)
                        PillButton(
                            if (fav) "In My List" else "My List",
                            { Stremio.toggleSaved(m) },
                            if (m.isSeries) Modifier.focusRequester(playFocus) else Modifier,
                            icon = if (fav) Icons.Rounded.Check else Icons.Rounded.Add,
                        )
                    }
                    meta?.cast?.let {
                        Spacer(Modifier.height(12.dp))
                        Text("Cast: $it", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (m.isSeries && seasons.size > 1) {
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = Gutter, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(seasons) { n -> Chip(if (n == 0) "Specials" else "Season $n", n == shownSeason, onClick = { season = n }, onFocused = { season = n }) }
                    }
                }
            } else if (m.isSeries) {
                item { Spacer(Modifier.height(16.dp)) }
            }
            itemsIndexed(episodes) { _, v ->
                val w = watch[v.watchKey]
                StremioEpisodeRow(v, m, w?.let { progressOf(it.position, it.duration) }, Store.isWatched(w)) { openPicker(v) }
            }
        }
        if (pickerOpen) {
            StreamPicker(
                title = pickingFor?.let { "${m.name} · ${Stremio.episodeLabel(it)}" } ?: m.name,
                streams = streams,
                onPick = ::play,
                onClose = { pickerOpen = false },
            )
        }
    }
}

@Composable
private fun StremioEpisodeRow(v: StremioVideo, m: StremioItem, progress: Float?, watched: Boolean, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = Gutter, vertical = 5.dp).fillMaxWidth().height(if (MobileApp) 88.dp else 100.dp),
        focusScale = 1.02f,
        shape = RoundedCornerShape(12.dp),
        background = Palette.Card.copy(alpha = 0.85f),
        focusedBackground = Palette.Raised,
    ) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f)) {
                Img(v.thumbnail ?: m.background ?: m.poster, v.title, Modifier.fillMaxSize())
                if (progress != null && !watched) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text(
                    (if (watched) "✓ " else "") + "${v.episode}.  ${v.title}",
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (!v.overview.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(v.overview, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Frosted panel listing the links add-ons offer for a title or episode. */
@Composable
private fun StreamPicker(title: String, streams: List<StremioStream>?, onPick: (StremioStream) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val first = remember { FocusRequester() }
    LaunchedEffect(streams) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    Box(Modifier.fillMaxSize().background(Color(0xB3000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(if (MobileApp) 12.dp else 40.dp).widthIn(max = 720.dp).fillMaxWidth()
                .frosted(RoundedCornerShape(20.dp), strong = true).padding(20.dp)
        ) {
            Text("Choose a source", style = MaterialTheme.typography.titleLarge)
            Text(title, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            when {
                streams == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Asking your add-ons…", color = Palette.Muted)
                }
                streams.isEmpty() -> {
                    Text(
                        "No playable links. Slate plays add-ons that offer ordinary web links; torrent and debrid links aren't supported.",
                        color = Palette.Muted,
                    )
                    Spacer(Modifier.height(14.dp))
                    PillButton("Close", onClose, Modifier.focusRequester(first))
                }
                else -> LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(streams) { i, s ->
                        FocusCard(
                            onClick = { onPick(s) },
                            modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).fillMaxWidth(),
                            focusScale = 1.01f,
                            shape = RoundedCornerShape(12.dp),
                            background = Palette.Card,
                            focusedBackground = Palette.Raised,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                                Text(s.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (s.title.isNotBlank()) {
                                    Text(s.title, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
