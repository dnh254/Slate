package com.tiptv.app.ui

import dev.chrisbanes.haze.haze

import dev.chrisbanes.haze.HazeState

import androidx.compose.runtime.CompositionLocalProvider

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tiptv.app.Playback
import com.tiptv.app.data.Channel
import com.tiptv.app.data.isDriveCategory
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import com.tiptv.app.data.Tmdb
import com.tiptv.app.data.Trending
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val ctx = LocalContext.current
    val watch = Store.watch
    val favs = Store.favorites
    val recent = Store.recent

    // Trending titles in this library (TMDB this week; highest-rated without the TMDB add-on).
    val trending by produceState<Trending.Result?>(null, lib) { value = runCatching { Trending.load(lib) }.getOrNull() }
    val featured = remember(lib, trending) {
        val source = trending?.movies?.takeIf { it.isNotEmpty() } ?: lib.latestMovies
        source.asSequence().filter { !it.poster.isNullOrBlank() || !it.backdrop.isNullOrBlank() }.take(8).toList()
    }
    val continueItems = remember(watch, lib) { Store.continueWatching().take(20) }
    val favChannels = remember(lib, favs) { lib.channels.filter { Store.isFavorite(MediaKind.LIVE, it.id) } }
    val recentChannels = remember(lib, recent) { Store.recentIds().mapNotNull { lib.channelMap[it] } }
    val topMovieCats = remember(lib) {
        lib.movieCategories.filter { !isDriveCategory(it.id) && (lib.moviesByCategory[it.id]?.size ?: 0) >= 4 }.take(4)
    }
    val topSeriesCats = remember(lib) {
        lib.seriesCategories.filter { !isDriveCategory(it.id) && (lib.seriesByCategory[it.id]?.size ?: 0) >= 4 }.take(3)
    }
    val now by rememberNow()

    val heroFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { heroFocus.requestFocus() }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp + DockClearance)) {
        item {
            if (featured.isNotEmpty()) {
                if (MobileApp) MobileHero(featured, nav) else Hero(featured, nav, heroFocus)
            } else {
                WelcomeHeader(nav, heroFocus, lib.channels.size)
            }
        }
        item {
            RowSection("Continue watching", continueItems) { w ->
                WideCard(
                    title = w.title,
                    image = w.image,
                    subtitle = w.subtitle,
                    progress = progressOf(w.position, w.duration),
                    onClick = { Playback.playVod(ctx, listOf(Playback.entryItem(w))) },
                )
            }
        }
        // Order: Continue watching → Trending → Top rated → channels → categories.
        item {
            RowSection("Trending movies", trending?.movies.orEmpty()) { m ->
                PosterCard(m.name, m.poster, onClick = { nav.push(Route.MovieInfo(m)) }, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
            }
        }
        item {
            RowSection("Trending series", trending?.series.orEmpty()) { s ->
                PosterCard(s.name, s.cover, onClick = { nav.push(Route.SeriesInfo(s)) }, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
            }
        }
        item {
            RowSection("Top rated movies", trending?.topMovies.orEmpty()) { m ->
                PosterCard(m.name, m.poster, onClick = { nav.push(Route.MovieInfo(m)) }, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
            }
        }
        item {
            RowSection("Top rated series", trending?.topSeries.orEmpty()) { s ->
                PosterCard(s.name, s.cover, onClick = { nav.push(Route.SeriesInfo(s)) }, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
            }
        }
        // Catalogs from Stremio add-ons (Settings → Add-ons).
        items(com.tiptv.app.data.Stremio.browseCatalogs().take(8)) { c -> StremioCatalogRow(c, nav) }
        item {
            RowSection("Favorite channels", favChannels) { ch ->
                ChannelCard(ch, now) { Playback.playChannels(ctx, favChannels, favChannels.indexOf(ch)) }
            }
        }
        item {
            RowSection("Recently watched channels", recentChannels) { ch ->
                ChannelCard(ch, now) { Playback.playChannels(ctx, recentChannels, recentChannels.indexOf(ch)) }
            }
        }
        items(topMovieCats) { cat ->
            RowSection(cat.name, lib.moviesByCategory[cat.id].orEmpty().take(30)) { m ->
                PosterCard(m.name, m.poster, onClick = { nav.push(Route.MovieInfo(m)) }, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
            }
        }
        items(topSeriesCats) { cat ->
            RowSection(cat.name, lib.seriesByCategory[cat.id].orEmpty().take(30)) { s ->
                PosterCard(s.name, s.cover, onClick = { nav.push(Route.SeriesInfo(s)) }, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
            }
        }
    }
}

@Composable
fun ChannelCard(ch: Channel, now: Long, onClick: () -> Unit) {
    val (cur, _) = Repo.nowNext(ch, now)
    WideCard(
        title = ch.name,
        image = ch.logo,
        width = 180.dp,
        subtitle = cur?.title,
        progress = cur?.let { progressOf(now - it.start, it.end - it.start) },
        fit = true,
        onClick = onClick,
    )
}

private data class HeroInfo(
    val id: String,
    val name: String,
    val logo: String?,
    val rating: String?,
    val year: String?,
    val genre: String?,
    val plot: String?,
)

/** Big rotating spotlight at the top of Home. */
@Composable
private fun Hero(items: List<Movie>, nav: Nav, focus: FocusRequester) {
    val ctx = LocalContext.current
    var index by remember { mutableIntStateOf(0) }
    // Rotates every 10 s, but holds still while you're on its buttons.
    var heroFocused by remember { mutableStateOf(false) }
    val heroFrost = remember { HazeState() }
    LaunchedEffect(items) {
        if (items.size > 1) {
            while (true) {
                delay(10_000)
                if (!heroFocused) index = (index + 1) % items.size
            }
        }
    }
    val m = items[index % items.size]
    var backdrop by remember(m.id) { mutableStateOf(m.backdrop) }
    var logo by remember(m.id) { mutableStateOf<String?>(null) }
    var rating by remember(m.id) { mutableStateOf(m.rating) }
    var genre by remember(m.id) { mutableStateOf(m.genre) }
    var plot by remember(m.id) { mutableStateOf(m.plot) }
    LaunchedEffect(m.id) {
        // Details fill in the backdrop, and the title logo when the TMDB add-on is on.
        if (backdrop == null || Tmdb.enabled || plot.isNullOrBlank()) {
            runCatching { Repo.movieDetail(m) }.getOrNull()?.let { d ->
                if (backdrop == null) backdrop = d.backdrop
                logo = d.logo
                rating = rating ?: d.rating
                genre = genre ?: d.genre
                plot = plot?.takeIf { it.isNotBlank() } ?: d.plot
            }
        }
    }
    val fav = Store.isFavorite(MediaKind.MOVIE, m.id)

    Box(Modifier.fillMaxWidth().height(440.dp).onFocusChanged { heroFocused = it.hasFocus }) {
        Crossfade(targetState = backdrop ?: m.poster, modifier = Modifier.fillMaxSize().haze(heroFrost), label = "hero") { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
            )
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.horizontalGradient(
                    0f to Palette.Bg,
                    0.35f to Palette.Bg.copy(alpha = 0.85f),
                    0.7f to Palette.Bg.copy(alpha = 0.25f),
                    1f to Color.Transparent,
                )
            )
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0.5f to Color.Transparent, 0.97f to Palette.Bg)
            )
        )
        CompositionLocalProvider(LocalFrostSource provides heroFrost) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 40.dp, bottom = 36.dp).width(500.dp)
        ) {
            // Text fades between spotlight titles; fixed heights stop the buttons from jumping.
            val info = HeroInfo(m.id, m.name, logo, imdbRating(m.name, m.year, tv = false), m.year, genre, plot)
            Crossfade(
                targetState = info,
                animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
                label = "heroText",
            ) { h ->
                Column {
                    Box(Modifier.height(110.dp), contentAlignment = Alignment.BottomStart) {
                        TitleBlock(h.logo, h.name, maxHeight = 110)
                    }
                    Spacer(Modifier.height(14.dp))
                    MetaRow(rating = h.rating, date = h.year, genre = h.genre)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        h.plot.orEmpty(),
                        style = MaterialTheme.typography.bodyLarge,
                        minLines = 3,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(
                    "Play",
                    onClick = { Playback.playVod(ctx, listOf(Playback.movieItem(m))) },
                    modifier = Modifier.focusRequester(focus),
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                )
                IconAction(
                    if (fav) Icons.Rounded.Check else Icons.Rounded.Add,
                    if (fav) "In my list" else "My list",
                    { Store.toggleFavorite(MediaKind.MOVIE, m.id) },
                    active = fav,
                )
                IconAction(Icons.Rounded.Info, "More info", { nav.push(Route.MovieInfo(m)) })
            }
        }
        }
        Row(
            Modifier.align(Alignment.BottomEnd).padding(end = 40.dp, bottom = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items.indices.forEach { i ->
                Box(
                    Modifier.size(if (i == index % items.size) 9.dp else 6.dp)
                        .background(if (i == index % items.size) Palette.Text else Palette.Faint, CircleShape)
                )
            }
        }
    }
}

@Composable
private fun WelcomeHeader(nav: Nav, focus: FocusRequester, channelCount: Int) {
    Column(Modifier.fillMaxWidth().padding(start = Gutter, top = if (MobileApp) 72.dp else 48.dp, bottom = 12.dp)) {
        Text("WELCOME BACK", style = MaterialTheme.typography.labelMedium, color = Palette.Accent)
        Spacer(Modifier.height(6.dp))
        Text(Store.active?.name ?: "Slate", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(6.dp))
        Text("$channelCount live channels ready", color = Palette.Muted)
        Spacer(Modifier.height(18.dp))
        PillButton(
            "Open Live TV",
            onClick = { nav.root(Route.LiveTab) },
            modifier = Modifier.focusRequester(focus),
            icon = Icons.Rounded.LiveTv,
            primary = true,
        )
    }
}
