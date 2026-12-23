package com.tiptv.desktop

import androidx.compose.animation.Crossfade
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.tiptv.app.data.Category
import com.tiptv.app.data.Channel
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Series
import com.tiptv.app.data.Store
import com.tiptv.app.data.Trending
import com.tiptv.app.data.Stremio
import com.tiptv.app.data.StremioItem
import com.tiptv.app.data.DRIVE_MOVIES
import com.tiptv.app.data.DRIVE_SERIES
import com.tiptv.app.data.isDriveCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val CAT_ALL = "__all"
const val CAT_FAV = "__fav"
const val CAT_RECENT = "__recent"

// ------------------------------------------------------------------ home

@Composable
fun HomeScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val watch = Store.watch
    val favs = Store.favorites
    val recent = Store.recent
    val now by rememberNow()

    val trending by produceState<Trending.Result?>(null, lib) { value = runCatching { Trending.load(lib) }.getOrNull() }
    val featured = remember(lib, trending) {
        (trending?.movies?.takeIf { it.isNotEmpty() } ?: lib.latestMovies)
            .asSequence().filter { !it.poster.isNullOrBlank() || !it.backdrop.isNullOrBlank() }.take(8).toList()
    }
    val continueItems = remember(watch, lib) { Store.continueWatching().take(20) }
    val favChannels = remember(lib, favs) { lib.channels.filter { Store.isFavorite(MediaKind.LIVE, it.id) } }
    val recentChannels = remember(lib, recent) { Store.recentIds().mapNotNull { lib.channelMap[it] } }
    val movieCats = remember(lib) { lib.movieCategories.filter { !isDriveCategory(it.id) && (lib.moviesByCategory[it.id]?.size ?: 0) >= 4 }.take(4) }
    val seriesCats = remember(lib) { lib.seriesCategories.filter { !isDriveCategory(it.id) && (lib.seriesByCategory[it.id]?.size ?: 0) >= 4 }.take(3) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
        item {
            if (featured.isNotEmpty()) Hero(featured, nav) else Spacer(Modifier.height(TopBarHeight + 20.dp))
        }
        item {
            RowSection("Continue watching", continueItems) { w ->
                WideCard(w.title, w.image, { Playback.playVod(listOf(Playback.entryItem(w))) }, subtitle = w.subtitle, progress = progressOf(w.position, w.duration))
            }
        }
        item { MovieRow("Trending movies", trending?.movies.orEmpty(), nav) }
        item { SeriesRow("Trending series", trending?.series.orEmpty(), nav) }
        item { MovieRow("Top rated movies", trending?.topMovies.orEmpty(), nav) }
        item { SeriesRow("Top rated series", trending?.topSeries.orEmpty(), nav) }
        // Catalogs from Stremio add-ons (Settings → Add-ons).
        items(Stremio.browseCatalogs().take(8)) { c -> StremioCatalogRow(c, nav) }
        item {
            RowSection("Favorite channels", favChannels) { ch -> ChannelCard(ch, now) { Playback.playChannels(favChannels, favChannels.indexOf(ch)) } }
        }
        item {
            RowSection("Recently watched channels", recentChannels) { ch -> ChannelCard(ch, now) { Playback.playChannels(recentChannels, recentChannels.indexOf(ch)) } }
        }
        items(movieCats) { c -> MovieRow(c.name, lib.moviesByCategory[c.id].orEmpty().take(30), nav) }
        items(seriesCats) { c -> SeriesRow(c.name, lib.seriesByCategory[c.id].orEmpty().take(30), nav) }
    }
}

@Composable
fun MovieRow(title: String, list: List<Movie>, nav: Nav) {
    RowSection(title, list) { m ->
        PosterCard(m.name, m.poster, { nav.push(Route.MovieInfo(m)) }, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
    }
}

@Composable
fun SeriesRow(title: String, list: List<Series>, nav: Nav) {
    RowSection(title, list) { s ->
        PosterCard(s.name, s.cover, { nav.push(Route.SeriesInfo(s)) }, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
    }
}

@Composable
fun ChannelCard(ch: Channel, now: Long, onClick: () -> Unit) {
    val (cur, _) = Repo.nowNext(ch, now)
    WideCard(ch.name, ch.logo, onClick, width = 210.dp, subtitle = cur?.title, progress = cur?.let { progressOf(now - it.start, it.end - it.start) }, fit = true)
}

/** Rotating spotlight of trending films across the top of Home. */
@Composable
private fun Hero(items: List<Movie>, nav: Nav) {
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(items) {
        while (items.size > 1) {
            delay(10_000)
            index = (index + 1) % items.size
        }
    }
    val m = items[index % items.size]
    var backdrop by remember(m.id) { mutableStateOf(m.backdrop) }
    var logo by remember(m.id) { mutableStateOf<String?>(null) }
    var plot by remember(m.id) { mutableStateOf(m.plot) }
    var genre by remember(m.id) { mutableStateOf(m.genre) }
    LaunchedEffect(m.id) {
        runCatching { Repo.movieDetail(m) }.getOrNull()?.let { d ->
            if (backdrop == null) backdrop = d.backdrop
            logo = d.logo
            plot = plot?.takeIf { it.isNotBlank() } ?: d.plot
            genre = genre ?: d.genre
        }
    }
    val fav = Store.isFavorite(MediaKind.MOVIE, m.id)
    Box(Modifier.fillMaxWidth().height(560.dp)) {
        Crossfade(targetState = backdrop ?: m.poster, modifier = Modifier.fillMaxSize(), label = "hero") { url ->
            AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
        }
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(0f to Palette.Bg, 0.38f to Palette.Bg.copy(alpha = 0.8f), 0.75f to Color.Transparent)))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Palette.Bg)))
        Column(Modifier.align(Alignment.BottomStart).padding(start = Gutter, bottom = 40.dp).widthIn(max = 560.dp)) {
            TitleBlock(logo, m.name, 110)
            Spacer(Modifier.height(14.dp))
            MetaRow(imdbRating(m.name, m.year, tv = false), m.year, genre)
            Spacer(Modifier.height(10.dp))
            Text(plot.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 3, minLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Play", { Playback.playVod(listOf(Playback.movieItem(m))) }, icon = Icons.Rounded.PlayArrow, primary = true)
                PillButton(if (fav) "In My List" else "My List", { Store.toggleFavorite(MediaKind.MOVIE, m.id) }, icon = if (fav) Icons.Rounded.Check else Icons.Rounded.Add)
                PillButton("More info", { nav.push(Route.MovieInfo(m)) }, icon = Icons.Rounded.Info)
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(end = Gutter, bottom = 48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items.indices.forEach { i ->
                val on = i == index % items.size
                HoverCard({ index = i }, Modifier.size(if (on) 10.dp else 8.dp), CircleShape, 1.2f, if (on) Palette.Text else Palette.Faint, Palette.Text, ring = false) {}
            }
        }
    }
}

// ------------------------------------------------------------------ movies & series

class BrowseState {
    var category by mutableStateOf(CAT_ALL)
    val categories = LazyListState()
    val grid = LazyGridState()
}

@Composable
fun MoviesScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val st = nav.state("movies") { BrowseState() }
    val favs = Store.favorites
    val cats = remember(lib) { listOf(Category(CAT_ALL, "All movies"), Category(CAT_FAV, "My List")) + lib.movieCategories.filterNot { isDriveCategory(it.id) } }
    val items = remember(lib, st.category, favs) {
        when (st.category) {
            CAT_ALL -> lib.latestMovies.filterNot { isDriveCategory(it.categoryId) }
            CAT_FAV -> lib.movies.filter { Store.isFavorite(MediaKind.MOVIE, it.id) }
            else -> lib.moviesByCategory[st.category].orEmpty()
        }
    }
    BrowseLayout(st, "Movies", "${lib.movies.size} titles", cats, items.size, "No movies here.") { i ->
        val m = items[i]
        PosterCard(m.name, m.poster, { nav.push(Route.MovieInfo(m)) }, width = null, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, false)), tv = false)
    }
}

@Composable
fun SeriesScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val st = nav.state("series") { BrowseState() }
    val favs = Store.favorites
    val cats = remember(lib) { listOf(Category(CAT_ALL, "All series"), Category(CAT_FAV, "My List")) + lib.seriesCategories.filterNot { isDriveCategory(it.id) } }
    val items = remember(lib, st.category, favs) {
        when (st.category) {
            CAT_ALL -> lib.latestSeries.filterNot { isDriveCategory(it.categoryId) }
            CAT_FAV -> lib.series.filter { Store.isFavorite(MediaKind.SERIES, it.id) }
            else -> lib.seriesByCategory[st.category].orEmpty()
        }
    }
    BrowseLayout(st, "Series", "${lib.series.size} shows", cats, items.size, "No series here.") { i ->
        val s = items[i]
        PosterCard(s.name, s.cover, { nav.push(Route.SeriesInfo(s)) }, width = null, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, true)), tv = true)
    }
}

/** Categories down the left, poster grid on the right. */
@Composable
private fun BrowseLayout(
    st: BrowseState,
    title: String,
    subtitle: String,
    categories: List<Category>,
    count: Int,
    emptyText: String,
    cell: @Composable (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(250.dp).fillMaxHeight().background(Palette.Panel).padding(top = 20.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 20.dp))
            Text(subtitle, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            LazyColumn(state = st.categories, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(categories) { c ->
                    CategoryItem(c.name, c.id == st.category) {
                        if (c.id != st.category) {
                            st.category = c.id
                            scope.launch { runCatching { st.grid.scrollToItem(0) } }
                        }
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (count == 0) {
                EmptyState(emptyText)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    state = st.grid,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    items(count) { i -> cell(i) }
                }
            }
        }
    }
}

@Composable
fun CategoryItem(name: String, selected: Boolean, onClick: () -> Unit) {
    HoverCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(40.dp),
        shape = RoundedCornerShape(8.dp),
        hoverScale = 1f,
        background = if (selected) Palette.AccentSoft else Color.Transparent,
        hoverBackground = if (selected) Palette.AccentSoft else Color(0x14FFFFFF),
        ring = false,
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                name,
                color = if (selected) Palette.Text else Palette.Muted,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ------------------------------------------------------------------ my list & search

@Composable
fun MyListScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val favs = Store.favorites
    val now by rememberNow()
    val channels = remember(lib, favs) { lib.channels.filter { Store.isFavorite(MediaKind.LIVE, it.id) } }
    val movies = remember(lib, favs) { lib.movies.filter { Store.isFavorite(MediaKind.MOVIE, it.id) } }
    val series = remember(lib, favs) { lib.series.filter { Store.isFavorite(MediaKind.SERIES, it.id) } }
    val addonTitles = remember(favs, Store.stremioList) { Stremio.saved() }
    if (channels.isEmpty() && movies.isEmpty() && series.isEmpty() && addonTitles.isEmpty()) {
        EmptyState("Nothing in My List yet.\nOpen a channel, movie or series and add it.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp)) {
        item { Text("My List", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = Gutter)) }
        item { RowSection("Channels", channels) { ch -> ChannelCard(ch, now) { Playback.playChannels(channels, channels.indexOf(ch)) } } }
        item { MovieRow("Movies", movies, nav) }
        item { SeriesRow("Series", series, nav) }
        item { RowSection("From add-ons", addonTitles) { s -> StremioPoster(s, nav) } }
    }
}

class SearchState {
    var query by mutableStateOf("")
}

@Composable
fun SearchScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val st = nav.state("search") { SearchState() }
    val now by rememberNow()
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var movies by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var series by remember { mutableStateOf<List<Series>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    var addonResults by remember { mutableStateOf<List<StremioItem>>(emptyList()) }
    LaunchedEffect(st.query, lib) {
        val q = st.query.trim()
        if (q.length < 2) {
            channels = emptyList(); movies = emptyList(); series = emptyList(); searched = false; addonResults = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        withContext(Dispatchers.Default) {
            val c = lib.channels.asSequence().filter { it.name.contains(q, true) }.take(40).toList()
            val m = lib.movies.asSequence().filter { it.name.contains(q, true) }.take(60).toList()
            val s = lib.series.asSequence().filter { it.name.contains(q, true) }.take(60).toList()
            withContext(Dispatchers.Main) { channels = c; movies = m; series = s; searched = true }
            val a = if (Stremio.enabled) runCatching { Stremio.search(q) }.getOrDefault(emptyList()) else emptyList()
            withContext(Dispatchers.Main) { addonResults = a }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            Column(Modifier.padding(start = Gutter, end = Gutter, top = 16.dp, bottom = 8.dp)) {
                Text("Search", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(14.dp))
                TextInput("Channels, movies or series…", st.query, { st.query = it }, Modifier.widthIn(max = 720.dp).fillMaxWidth())
            }
        }
        if (searched && channels.isEmpty() && movies.isEmpty() && series.isEmpty() && addonResults.isEmpty()) {
            item { Text("Nothing found for “${st.query.trim()}”", color = Palette.Muted, modifier = Modifier.padding(horizontal = Gutter, vertical = 24.dp)) }
        }
        item { RowSection("Channels", channels) { ch -> ChannelCard(ch, now) { Playback.playChannels(channels, channels.indexOf(ch)) } } }
        item { MovieRow("Movies", movies, nav) }
        item { SeriesRow("Series", series, nav) }
        item { RowSection("From add-ons", addonResults) { s -> StremioPoster(s, nav) } }
    }
}

// ------------------------------------------------------------------ your drive

/** The chosen folder / drive's own tab (only while it's connected). */
@Composable
fun DriveScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val movies = remember(lib) { lib.moviesByCategory[DRIVE_MOVIES].orEmpty() }
    val shows = remember(lib) { lib.seriesByCategory[DRIVE_SERIES].orEmpty() }
    if (movies.isEmpty() && shows.isEmpty()) {
        EmptyState("The drive isn't connected.")
        return
    }
    val st = nav.state("drive") { BrowseState().apply { category = DRIVE_MOVIES } }
    val cats = buildList {
        if (movies.isNotEmpty()) add(Category(DRIVE_MOVIES, "Movies"))
        if (shows.isNotEmpty()) add(Category(DRIVE_SERIES, "TV shows"))
    }
    val cat = if (cats.any { it.id == st.category }) st.category else cats.first().id
    androidx.compose.runtime.SideEffect { if (st.category != cat) st.category = cat }
    val showingMovies = cat == DRIVE_MOVIES
    BrowseLayout(st, Repo.driveLabel ?: "Your drive", "${movies.size} movies · ${shows.size} shows", cats, if (showingMovies) movies.size else shows.size, "Nothing here.") { i ->
        if (showingMovies) {
            val m = movies[i]
            PosterCard(m.name, m.poster, { nav.push(Route.MovieInfo(m)) }, width = null, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, false)), tv = false)
        } else {
            val s = shows[i]
            PosterCard(s.name, s.cover, { nav.push(Route.SeriesInfo(s)) }, width = null, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, true)), tv = true)
        }
    }
}
