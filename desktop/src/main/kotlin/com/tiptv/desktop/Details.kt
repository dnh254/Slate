package com.tiptv.desktop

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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Replay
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.tiptv.app.data.CastMember
import com.tiptv.app.data.Episode
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Movie
import com.tiptv.app.data.MovieDetail
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Series
import com.tiptv.app.data.SeriesDetail
import com.tiptv.app.data.Store
import kotlinx.coroutines.CancellationException
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale

fun prettyDate(value: String?): String? {
    if (value.isNullOrBlank()) return null
    return runCatching {
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(value.take(10))!!
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(d)
    }.getOrDefault(value)
}

private fun genreSet(g: String?): Set<String> =
    g?.split(',', '/', '|')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }?.toSet().orEmpty()

/** The title as a logo image when TMDB has one, otherwise as large text. */
@Composable
fun TitleBlock(logo: String?, title: String, maxHeight: Int = 110) {
    var failed by remember(logo) { mutableStateOf(false) }
    if (!logo.isNullOrBlank() && !failed) {
        AsyncImage(
            model = logo,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterStart,
            modifier = Modifier.heightIn(max = maxHeight.dp).widthIn(max = 480.dp),
            onError = { failed = true },
        )
    } else {
        Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun MetaRow(rating: String?, date: String?, genre: String?, extra: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (rating != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                Text(it, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (extra != null) Text(extra, style = MaterialTheme.typography.labelLarge, color = Palette.Muted)
    }
}

@Composable
internal fun Plot(plot: String?) {
    if (plot.isNullOrBlank()) return
    var expanded by remember(plot) { mutableStateOf(false) }
    Text(plot, style = MaterialTheme.typography.bodyLarge, maxLines = if (expanded) 20 else 4, overflow = TextOverflow.Ellipsis)
    if (plot.length > 260) {
        Spacer(Modifier.height(4.dp))
        Chip(if (expanded) "Less" else "More", false, { expanded = !expanded })
    }
}

@Composable
internal fun FactsPanel(facts: List<Pair<String, String?>>) {
    val shown = facts.filter { !it.second.isNullOrBlank() }
    if (shown.isEmpty()) return
    Column(
        Modifier.width(320.dp).frosted(RoundedCornerShape(16.dp), strong = true).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        shown.forEach { (label, value) ->
            Row {
                Text(label, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(86.dp))
                Text(value.orEmpty(), style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun CastRow(people: List<CastMember>) {
    if (people.isEmpty()) return
    Column {
        Text("Cast", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = Gutter, top = 20.dp, bottom = 4.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = Gutter, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            items(people) { p ->
                Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Img(p.photo, p.name, Modifier.size(90.dp).clip(CircleShape))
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

/** Backdrop filling the page with the info at the bottom of the first screenful. */
@Composable
internal fun DetailPage(backdrop: String?, header: @Composable () -> Unit, facts: @Composable () -> Unit, rest: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val heroHeight = maxHeight
        Box(Modifier.fillMaxSize()) {
            if (!backdrop.isNullOrBlank()) {
                AsyncImage(model = backdrop, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Palette.Bg, 0.45f to Palette.Bg.copy(alpha = 0.75f), 0.8f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.Bg)))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
            item {
                Box(Modifier.fillMaxWidth().height(heroHeight), contentAlignment = Alignment.BottomStart) {
                    Row(Modifier.fillMaxWidth().padding(start = Gutter, end = Gutter, bottom = 36.dp), verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f).widthIn(max = 720.dp)) { header() }
                        Spacer(Modifier.width(28.dp))
                        facts()
                    }
                }
            }
            item { Box(Modifier.fillMaxWidth().background(Palette.Bg).height(1.dp)) }
            rest()
        }
    }
}

@Composable
fun MovieDetailScreen(movie: Movie, nav: Nav) {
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
        (lib.moviesByCategory[movie.categoryId].orEmpty() + byGenre).filter { it.id != movie.id }.distinctBy { it.id }.take(24)
    }
    val rating = imdbRating(movie.name, movie.year, tv = false)

    DetailPage(
        backdrop = d?.backdrop ?: movie.backdrop ?: d?.poster ?: movie.poster,
        header = {
            TitleBlock(d?.logo, movie.name)
            Spacer(Modifier.height(14.dp))
            MetaRow(rating, prettyDate(d?.released) ?: d?.year ?: movie.year, d?.genre ?: movie.genre, d?.duration)
            Spacer(Modifier.height(12.dp))
            Plot(d?.plot ?: movie.plot)
            if (resumable && entry != null) {
                Spacer(Modifier.height(12.dp))
                ProgressLine(progressOf(entry.position, entry.duration) ?: 0f, Modifier.width(320.dp))
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (resumable) "Resume" else "Play", { Playback.playVod(listOf(item), resume = true) }, icon = Icons.Rounded.PlayArrow, primary = true)
                if (resumable) PillButton("From start", { Playback.playVod(listOf(item), resume = false) }, icon = Icons.Rounded.Replay)
                PillButton(if (fav) "In My List" else "My List", { Store.toggleFavorite(MediaKind.MOVIE, movie.id) }, icon = if (fav) Icons.Rounded.Check else Icons.Rounded.Add)
                PillButton(
                    if (watched) "Watched" else "Mark watched",
                    { if (watched) Repo.markUnwatched(item) else Repo.markWatched(item) },
                    icon = if (watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                )
            }
        },
        facts = {
            FactsPanel(
                listOf(
                    "Type" to "Film",
                    "Released" to (prettyDate(d?.released) ?: d?.year ?: movie.year),
                    "Runtime" to d?.duration,
                    "Genres" to (d?.genre ?: movie.genre),
                    "IMDb" to rating?.let { "$it / 10" },
                    "Director" to d?.director,
                    "Cast" to (d?.cast ?: d?.people?.take(4)?.joinToString(", ") { it.name }?.ifEmpty { null }),
                )
            )
        },
    ) {
        item { CastRow(d?.people.orEmpty()) }
        item { MovieRow("More like this", similar, nav) }
    }
}

@Composable
fun SeriesDetailScreen(series: Series, nav: Nav) {
    val lib = Repo.library
    var detail by remember(series.id) { mutableStateOf<SeriesDetail?>(null) }
    var error by remember(series.id) { mutableStateOf<String?>(null) }
    var seasonPick by remember(series.id) { mutableIntStateOf(-1) }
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
    val seasons = d?.seasons?.keys?.toList().orEmpty()
    val season = if (seasonPick in seasons) seasonPick else seasons.firstOrNull() ?: -1
    val episodes = d?.seasons?.get(season).orEmpty()
    val episodeCount = d?.seasons?.values?.sumOf { it.size } ?: 0

    // Resume the last episode watched (or the next one if it was finished).
    val resumeTarget: Pair<List<Episode>, Int>? = remember(d, watch) {
        if (d == null) return@remember null
        val all = d.seasons.values.flatten()
        if (all.isEmpty()) return@remember null
        val last = Store.watch.values.filter { it.kind == MediaKind.EPISODE && it.parentId == series.id && it.position > 0 }.maxByOrNull { it.updated }
        val idx = if (last == null) 0 else all.indexOfFirst { Store.key(MediaKind.EPISODE, it.id) == last.key }
        if (idx < 0) return@remember all to 0
        val finished = last != null && !Store.isResumable(last) && last.position > 0
        if (finished && idx + 1 < all.size) all to idx + 1 else all to idx
    }
    val similar = remember(lib, series.id, d?.genre) {
        if (lib == null) return@remember emptyList<Series>()
        val genres = genreSet(d?.genre ?: series.genre)
        val byGenre = if (genres.isEmpty()) emptyList() else lib.series.filter { s -> genreSet(s.genre).any { it in genres } }
        (lib.seriesByCategory[series.categoryId].orEmpty() + byGenre).filter { it.id != series.id }.distinctBy { it.id }.take(24)
    }
    val rating = imdbRating(series.name, series.year, tv = true)

    DetailPage(
        backdrop = d?.backdrop ?: series.backdrop ?: d?.poster ?: series.cover,
        header = {
            TitleBlock(d?.logo, series.name)
            Spacer(Modifier.height(14.dp))
            MetaRow(
                rating, prettyDate(d?.released) ?: d?.year ?: series.year, d?.genre ?: series.genre,
                if (seasons.isNotEmpty()) "${seasons.size} season${if (seasons.size == 1) "" else "s"}" else null,
            )
            Spacer(Modifier.height(12.dp))
            Plot(d?.plot ?: series.plot)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val target = resumeTarget
                if (target != null) {
                    val ep = target.first[target.second]
                    val started = Store.isResumable(watch[Store.key(MediaKind.EPISODE, ep.id)])
                    PillButton(
                        "${if (started) "Resume" else "Play"} S${ep.season} E${ep.episode}",
                        { Playback.playVod(target.first.map { Playback.episodeItem(series, it, d?.tmdbId) }, target.second) },
                        icon = Icons.Rounded.PlayArrow,
                        primary = true,
                    )
                } else if (d == null && error == null) {
                    CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
                }
                PillButton(if (fav) "In My List" else "My List", { Store.toggleFavorite(MediaKind.SERIES, series.id) }, icon = if (fav) Icons.Rounded.Check else Icons.Rounded.Add)
            }
            error?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Danger)
            }
        },
        facts = {
            FactsPanel(
                listOf(
                    "Type" to "Series",
                    "First aired" to (prettyDate(d?.released) ?: d?.year ?: series.year),
                    "Seasons" to seasons.size.takeIf { it > 0 }?.let { "$it  ·  $episodeCount episodes" },
                    "Runtime" to d?.runtime,
                    "Genres" to (d?.genre ?: series.genre),
                    "IMDb" to rating?.let { "$it / 10" },
                    "Cast" to (d?.cast ?: d?.people?.take(4)?.joinToString(", ") { it.name }?.ifEmpty { null }),
                )
            )
        },
    ) {
        if (seasons.size > 1) {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = Gutter, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(seasons) { n -> Chip(if (n == 0) "Specials" else "Season $n", n == season, { seasonPick = n }) }
                }
            }
        } else {
            item { Spacer(Modifier.height(16.dp)) }
        }
        itemsIndexed(episodes) { i, ep ->
            val w = watch[Store.key(MediaKind.EPISODE, ep.id)]
            EpisodeRow(series, ep, w?.let { progressOf(it.position, it.duration) }, Store.isWatched(w)) {
                Playback.playVod(episodes.map { Playback.episodeItem(series, it, d?.tmdbId) }, i)
            }
        }
        item { CastRow(d?.people.orEmpty()) }
        item { SeriesRow("More like this", similar, nav) }
    }
}

@Composable
private fun EpisodeRow(series: Series, ep: Episode, progress: Float?, watched: Boolean, onClick: () -> Unit) {
    HoverCard(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = Gutter, vertical = 5.dp).fillMaxWidth().widthIn(max = 1100.dp).height(112.dp),
        shape = RoundedCornerShape(12.dp),
        hoverScale = 1.01f,
        background = Palette.Card.copy(alpha = 0.85f),
        hoverBackground = Palette.Raised,
    ) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxHeight().aspectRatio(16f / 9f)) {
                Img(ep.image ?: series.cover, ep.title, Modifier.fillMaxSize())
                if (progress != null && !watched) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp))
                if (watched) {
                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).background(Palette.Accent, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Check, "Watched", tint = Palette.OnAccent, modifier = Modifier.size(14.dp))
                    }
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${ep.episode}.  ${ep.title}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (ep.durationSec > 0) {
                        Spacer(Modifier.width(10.dp))
                        Text("${ep.durationSec / 60} min", color = Palette.Faint, style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (!ep.plot.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(ep.plot, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
