package com.tiptv.app.ui

import dev.chrisbanes.haze.haze

import dev.chrisbanes.haze.HazeState

import androidx.compose.runtime.CompositionLocalProvider

import androidx.compose.runtime.produceState
import com.tiptv.app.data.Imdb
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tiptv.app.Playback
import com.tiptv.app.data.CastMember
import com.tiptv.app.data.Episode
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Movie
import com.tiptv.app.data.MovieDetail
import com.tiptv.app.data.OpenSubtitles
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Series
import com.tiptv.app.data.SeriesDetail
import com.tiptv.app.data.Store
import com.tiptv.app.data.VodItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale

/** "2026 · IMDb 7.7" under posters; null when there's nothing to show. */
fun posterMeta(year: String?, rating: String?): String? =
    listOfNotNull(year, rating?.let { "IMDb $it" }).joinToString("  ·  ").ifEmpty { null }

/** IMDb rating for a title (IMDb ratings add-on), loaded when first shown; null if unknown or off. */
@Composable
fun imdbRating(title: String, year: String?, tv: Boolean): String? {
    if (!Imdb.enabled) return null
    val r by produceState(Imdb.cached(title, year, tv), title, year, tv) {
        // Only for cards that stay on screen a moment (not every poster scrolled past): saves the daily quota.
        if (value == null) {
            kotlinx.coroutines.delay(400)
            value = Imdb.rating(title, year, tv)
        }
    }
    return r
}

/** "2026-10-19" -> "Oct 19, 2026" in the TV's language; anything else is returned as is. */
fun prettyDate(value: String?): String? {
    if (value.isNullOrBlank()) return null
    return runCatching {
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value.take(10))!!
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(d)
    }.getOrDefault(value)
}

@Composable
fun Backdrop(url: String?) {
    Box(Modifier.fillMaxSize()) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().alpha(0.95f),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                // Lighter shading than before so more of the artwork shows; dark only where the text sits.
                Brush.horizontalGradient(
                    0f to Palette.Bg.copy(alpha = 0.85f),
                    0.45f to Palette.Bg.copy(alpha = 0.35f),
                    0.75f to Color.Transparent,
                )
            )
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.Bg)))
    }
}

// ------------------------------------------------------------------ shared pieces

/** The title as a logo image when TMDB has one, otherwise as large text. */
@Composable
fun TitleBlock(logo: String?, title: String, maxHeight: Int = 100) {
    var failed by remember(logo) { mutableStateOf(false) }
    if (!logo.isNullOrBlank() && !failed) {
        AsyncImage(
            model = logo,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            modifier = Modifier.heightIn(max = maxHeight.dp).widthIn(max = 440.dp),
            onError = { failed = true },
        )
    } else {
        Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** ★ 7.7   📅 OCT 19, 2026   HORROR */
@Composable
fun MetaRow(rating: String?, date: String?, genre: String?, extra: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (rating != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // IMDb-style yellow badge
                Box(Modifier.background(Color(0xFFF5C518), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp)) {
                    Text("IMDb", color = Color.Black, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(6.dp))
                Text(rating, style = MaterialTheme.typography.labelLarge)
            }
        }
        if (date != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CalendarToday, null, tint = Palette.Muted, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text(date.uppercase(), style = MaterialTheme.typography.labelLarge, color = Palette.Muted)
            }
        }
        genre?.split(',')?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Box(Modifier.background(Palette.Raised.copy(alpha = 0.8f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp)) {
                Text(it, style = MaterialTheme.typography.labelSmall, color = Palette.Text)
            }
        }
        if (extra != null) Text(extra, style = MaterialTheme.typography.labelLarge, color = Palette.Muted)
    }
}

/** Plot limited to a few lines, with a "More" button when it's long. */
@Composable
fun ExpandablePlot(plot: String?, lines: Int = 3) {
    if (plot.isNullOrBlank()) return
    var expanded by remember(plot) { mutableStateOf(false) }
    Text(
        plot,
        style = MaterialTheme.typography.bodyLarge,
        maxLines = if (expanded) 14 else lines,
        overflow = TextOverflow.Ellipsis,
    )
    if (plot.length > 170) {
        Spacer(Modifier.height(6.dp))
        SmallTextButton(if (expanded) "Less" else "More") { expanded = !expanded }
    }
}

@Composable
private fun SmallTextButton(text: String, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.height(28.dp),
        shape = RoundedCornerShape(50),
        focusScale = 1.05f,
        background = Color.Transparent,
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        Box(Modifier.fillMaxHeight().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(text, color = if (focused) Color.Black else Palette.Text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Round icon button that shows its label while focused (keeps the button row short on TV). */
@Composable
fun IconAction(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.height(42.dp).widthIn(min = 42.dp),
        shape = RoundedCornerShape(50),
        focusScale = 1.06f,
        background = if (active) Palette.AccentSoft else Color.Transparent,
        focusedBackground = Color.White,
        showRing = false,
        glass = !active,
    ) { focused ->
        Row(
            Modifier.fillMaxHeight().padding(horizontal = if (focused) 16.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, label, tint = if (focused) Color.Black else if (active) Palette.Accent else Palette.Text, modifier = Modifier.size(20.dp))
            if (focused) {
                Spacer(Modifier.width(8.dp))
                Text(label, color = Color.Black, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** Type / Released / Runtime / Genres / Rating / Cast panel on the right of a detail page. */
@Composable
fun FactsPanel(facts: List<Pair<String, String?>>, modifier: Modifier = Modifier) {
    val shown = facts.filter { !it.second.isNullOrBlank() }
    if (shown.isEmpty()) return
    Column(
        modifier
            .width(290.dp)
            .frosted(RoundedCornerShape(16.dp), strong = true)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        shown.forEach { (label, value) ->
            Row {
                Text(label, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(78.dp))
                Text(
                    value ?: "",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (label == "Cast") 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Row of round cast photos with names and characters. */
@Composable
fun CastRow(people: List<CastMember>) {
    if (people.isEmpty()) return
    Column {
        SectionTitle("Cast")
        LazyRow(
            contentPadding = PaddingValues(horizontal = Gutter, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(people) { p ->
                Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    FocusCard(
                        onClick = {},
                        modifier = Modifier.size(84.dp),
                        shape = CircleShape,
                    ) {
                        Img(p.photo, p.name, Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(p.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    if (!p.role.isNullOrBlank()) {
                        Text(p.role.uppercase(), style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

internal fun genreSet(g: String?): Set<String> =
    g?.split(',', '/', '|')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()

/** Opens the OpenSubtitles picker for [item]; hidden when the add-on isn't set up. */
@Composable
internal fun SubtitlesAction(item: VodItem, nav: Nav, suffix: String? = null) {
    if (!OpenSubtitles.enabled) return
    val chosen = Store.subtitleChoices.containsKey(item.key)
    IconAction(
        Icons.Rounded.ClosedCaption,
        listOfNotNull(if (chosen) "Subtitles ✓" else "Subtitles", suffix).joinToString(" · "),
        onClick = { nav.push(Route.Subtitles(item)) },
        active = chosen,
    )
}

// ------------------------------------------------------------------ movie

@Composable
fun MovieDetailScreen(movie: Movie, nav: Nav) {
    val ctx = LocalContext.current
    val lib = Repo.library
    var detail by remember(movie.id) { mutableStateOf<MovieDetail?>(null) }
    LaunchedEffect(movie.id) { detail = runCatching { Repo.movieDetail(movie) }.getOrNull() }
    val d = detail
    val entry = Store.watch[Store.key(MediaKind.MOVIE, movie.id)]
    val resumable = Store.isResumable(entry)
    val watched = Store.isWatched(entry)
    val fav = Store.isFavorite(MediaKind.MOVIE, movie.id)
    val item = Playback.movieItem(movie, d?.tmdbId, d?.backdrop)

    val similar = remember(lib, movie.id, d?.genre) {
        if (lib == null) return@remember emptyList<Movie>()
        val genres = genreSet(d?.genre ?: movie.genre)
        val byGenre = if (genres.isEmpty()) emptyList() else lib.movies.filter { m -> genreSet(m.genre).any { it in genres } }
        (lib.moviesByCategory[movie.categoryId].orEmpty() + byGenre)
            .filter { it.id != movie.id }.distinctBy { it.id }.take(24)
    }

    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { playFocus.requestFocus() }
    }

    if (MobileApp) {
        MobileMovieBody(movie, d, item, entry, resumable, watched, fav, similar, nav)
        return
    }

    Box(Modifier.fillMaxSize()) {
        val frost = remember { HazeState() }
        Box(Modifier.fillMaxSize().haze(frost)) { Backdrop(d?.backdrop ?: movie.backdrop ?: d?.poster ?: movie.poster) }
        val list = rememberLazyListState()
        val scrolled = list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 120
        val dim by animateFloatAsState(if (scrolled) 0.85f else 0f, tween(300), label = "dim")
        Box(Modifier.fillMaxSize().background(Palette.Bg.copy(alpha = dim)))
        // The first screenful is just the artwork with the info at the bottom; cast and
        // "More like this" sit below it and are reached by scrolling down.
        CompositionLocalProvider(LocalFrostSource provides frost) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroHeight = maxHeight - 0.dp
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(heroHeight), contentAlignment = Alignment.BottomStart) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 30.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(Modifier.weight(1f)) {
                        TitleBlock(d?.logo, movie.name)
                        Spacer(Modifier.height(14.dp))
                        MetaRow(
                            rating = imdbRating(movie.name, movie.year, tv = false),
                            date = prettyDate(d?.released) ?: d?.year ?: movie.year,
                            genre = d?.genre ?: movie.genre,
                            extra = d?.duration,
                        )
                        Spacer(Modifier.height(12.dp))
                        ExpandablePlot(d?.plot ?: movie.plot)
                        if (resumable && entry != null) {
                            Spacer(Modifier.height(12.dp))
                            ProgressLine(progressOf(entry.position, entry.duration) ?: 0f, Modifier.width(300.dp))
                        }
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            PillButton(
                                if (resumable) "Resume" else "Play",
                                onClick = { Playback.playVod(ctx, listOf(item), resume = true) },
                                modifier = Modifier.focusRequester(playFocus),
                                icon = Icons.Rounded.PlayArrow,
                                primary = true,
                            )
                            if (resumable) {
                                IconAction(Icons.Rounded.Replay, "From start", { Playback.playVod(ctx, listOf(item), resume = false) })
                            }
                            IconAction(
                                if (fav) Icons.Rounded.Check else Icons.Rounded.Add,
                                if (fav) "In my list" else "My list",
                                { Store.toggleFavorite(MediaKind.MOVIE, movie.id) },
                                active = fav,
                            )
                            IconAction(
                                if (watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                if (watched) "Watched" else "Mark as watched",
                                { if (watched) Repo.markUnwatched(item) else Repo.markWatched(item) },
                                active = watched,
                            )
                            SubtitlesAction(item, nav)
                        }
                    }
                    Spacer(Modifier.width(28.dp))
                    FactsPanel(
                        listOf(
                            "Type" to "Film",
                            "Released" to (prettyDate(d?.released) ?: d?.year ?: movie.year),
                            "Runtime" to d?.duration,
                            "Genres" to (d?.genre ?: movie.genre),
                            "IMDb" to imdbRating(movie.name, movie.year, tv = false)?.let { "$it / 10" },
                            "Director" to d?.director,
                            "Cast" to (d?.cast ?: d?.people?.take(4)?.joinToString(", ") { it.name }?.ifEmpty { null }),
                        )
                    )
                }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
            item { CastRow(d?.people.orEmpty()) }
            item {
                RowSection("More like this", similar) { m ->
                    PosterCard(m.name, m.poster, onClick = { nav.push(Route.MovieInfo(m)) }, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
                }
            }
        }
        }
        }
    }
}

// ------------------------------------------------------------------ series

class SeriesState {
    var season by mutableIntStateOf(-1)
}

@Composable
fun SeriesDetailScreen(series: Series, nav: Nav) {
    val ctx = LocalContext.current
    val lib = Repo.library
    val st = nav.state("series:${series.id}") { SeriesState() }
    var detail by remember(series.id) { mutableStateOf<SeriesDetail?>(null) }
    var error by remember(series.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(series.id) {
        try {
            detail = Repo.seriesDetail(series)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Couldn't load episodes"
        }
    }
    val d = detail
    val fav = Store.isFavorite(MediaKind.SERIES, series.id)
    val watch = Store.watch

    val seasonNumbers = d?.seasons?.keys?.toList().orEmpty()
    val season = if (st.season in seasonNumbers) st.season else seasonNumbers.firstOrNull() ?: -1
    val episodes = d?.seasons?.get(season).orEmpty()
    val episodeCount = d?.seasons?.values?.sumOf { it.size } ?: 0

    // Resume target: most recently watched episode of this show (or the next one if finished).
    val resumeTarget: Pair<List<Episode>, Int>? = remember(d, watch) {
        if (d == null) return@remember null
        val all = d.seasons.values.flatten()
        if (all.isEmpty()) return@remember null
        val last = Store.watch.values
            .filter { it.kind == MediaKind.EPISODE && it.parentId == series.id && it.position > 0 }
            .maxByOrNull { it.updated }
        val idx = if (last == null) 0 else all.indexOfFirst { Store.key(MediaKind.EPISODE, it.id) == last.key }
        if (idx < 0) return@remember all to 0
        val finished = last != null && !Store.isResumable(last) && last.position > 0
        if (finished && idx + 1 < all.size) all to idx + 1 else all to idx
    }

    val similar = remember(lib, series.id, d?.genre) {
        if (lib == null) return@remember emptyList<Series>()
        val genres = genreSet(d?.genre ?: series.genre)
        val byGenre = if (genres.isEmpty()) emptyList() else lib.series.filter { s -> genreSet(s.genre).any { it in genres } }
        (lib.seriesByCategory[series.categoryId].orEmpty() + byGenre)
            .filter { it.id != series.id }.distinctBy { it.id }.take(24)
    }

    val playFocus = remember { FocusRequester() }
    LaunchedEffect(d != null) {
        if (d != null) {
            delay(120)
            runCatching { playFocus.requestFocus() }
        }
    }

    if (MobileApp) {
        MobileSeriesBody(series, d, error, seasonNumbers, season, { st.season = it }, episodes, resumeTarget, fav, similar, nav)
        return
    }

    Box(Modifier.fillMaxSize()) {
        val frost = remember { HazeState() }
        Box(Modifier.fillMaxSize().haze(frost)) { Backdrop(d?.backdrop ?: series.backdrop ?: d?.poster ?: series.cover) }
        val list = rememberLazyListState()
        val scrolled = list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 120
        val dim by animateFloatAsState(if (scrolled) 0.85f else 0f, tween(300), label = "dim")
        Box(Modifier.fillMaxSize().background(Palette.Bg.copy(alpha = dim)))
        // The first screenful is just the artwork with the info at the bottom; cast and
        // "More like this" sit below it and are reached by scrolling down.
        CompositionLocalProvider(LocalFrostSource provides frost) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroHeight = maxHeight - 52.dp
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(heroHeight), contentAlignment = Alignment.BottomStart) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 30.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(Modifier.weight(1f)) {
                        TitleBlock(d?.logo, series.name)
                        Spacer(Modifier.height(14.dp))
                        MetaRow(
                            rating = imdbRating(series.name, series.year, tv = true),
                            date = prettyDate(d?.released) ?: d?.year ?: series.year,
                            genre = d?.genre ?: series.genre,
                            extra = if (seasonNumbers.isNotEmpty()) "${seasonNumbers.size} season${if (seasonNumbers.size == 1) "" else "s"}" else null,
                        )
                        Spacer(Modifier.height(12.dp))
                        ExpandablePlot(d?.plot ?: series.plot)
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            val target = resumeTarget
                            if (target != null) {
                                val ep = target.first[target.second]
                                val started = Store.isResumable(watch[Store.key(MediaKind.EPISODE, ep.id)])
                                PillButton(
                                    "${if (started) "Resume" else "Play"} S${ep.season} E${ep.episode}",
                                    onClick = {
                                        Playback.playVod(ctx, target.first.map { Playback.episodeItem(series, it, d?.tmdbId) }, target.second)
                                    },
                                    modifier = Modifier.focusRequester(playFocus),
                                    icon = Icons.Rounded.PlayArrow,
                                    primary = true,
                                )
                            } else if (d == null && error == null) {
                                CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.dp, modifier = Modifier.height(28.dp).width(28.dp))
                            }
                            IconAction(
                                if (fav) Icons.Rounded.Check else Icons.Rounded.Add,
                                if (fav) "In my list" else "My list",
                                { Store.toggleFavorite(MediaKind.SERIES, series.id) },
                                active = fav,
                            )
                            if (target != null) {
                                val ep = target.first[target.second]
                                SubtitlesAction(Playback.episodeItem(series, ep, d?.tmdbId), nav, "S${ep.season} E${ep.episode}")
                            }
                        }
                        error?.let {
                            Spacer(Modifier.height(10.dp))
                            Text(it, color = Palette.Danger)
                        }
                    }
                    Spacer(Modifier.width(28.dp))
                    FactsPanel(
                        listOf(
                            "Type" to "Series",
                            "First aired" to (prettyDate(d?.released) ?: d?.year ?: series.year),
                            "Seasons" to seasonNumbers.size.takeIf { it > 0 }?.let { "$it  ·  $episodeCount episodes" },
                            "Runtime" to d?.runtime,
                            "Genres" to (d?.genre ?: series.genre),
                            "IMDb" to imdbRating(series.name, series.year, tv = true)?.let { "$it / 10" },
                            "Cast" to (d?.cast ?: d?.people?.take(4)?.joinToString(", ") { it.name }?.ifEmpty { null }),
                        )
                    )
                }
                }
            }
            if (seasonNumbers.size > 1) {
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(seasonNumbers) { n ->
                            Chip(
                                if (n == 0) "Specials" else "Season $n",
                                selected = n == season,
                                onClick = { st.season = n },
                                onFocused = { st.season = n },
                            )
                        }
                    }
                }
            } else {
                item { Spacer(Modifier.height(20.dp)) }
            }
            itemsIndexed(episodes) { i, ep ->
                val w = watch[Store.key(MediaKind.EPISODE, ep.id)]
                EpisodeRow(series, ep, w?.let { progressOf(it.position, it.duration) }, Store.isWatched(w)) {
                    Playback.playVod(ctx, episodes.map { Playback.episodeItem(series, it, d?.tmdbId) }, i)
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
            item { CastRow(d?.people.orEmpty()) }
            item {
                RowSection("More like this", similar) { s ->
                    PosterCard(s.name, s.cover, onClick = { nav.push(Route.SeriesInfo(s)) }, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
                }
            }
        }
        }
        }
    }
}

@Composable
private fun EpisodeRow(series: Series, ep: Episode, progress: Float?, watched: Boolean, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 40.dp, vertical = 5.dp).fillMaxWidth().height(100.dp),
        focusScale = 1.02f,
        shape = RoundedCornerShape(12.dp),
        background = Palette.Card.copy(alpha = 0.85f),
        focusedBackground = Palette.Raised,
    ) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f)) {
                Img(ep.image ?: series.cover, ep.title, Modifier.fillMaxSize())
                if (progress != null && !watched) {
                    ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp))
                }
                if (watched) {
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(Palette.Accent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Check, "Watched", tint = Palette.OnAccent, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${ep.episode}.  ${ep.title}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (ep.durationSec > 0) {
                        Spacer(Modifier.width(10.dp))
                        Text("${ep.durationSec / 60} min", color = Palette.Faint, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (!ep.plot.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ep.plot,
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
