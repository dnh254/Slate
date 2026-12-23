package com.tiptv.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.tiptv.app.Playback
import com.tiptv.app.data.Channel
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Series
import com.tiptv.app.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class SearchState {
    var query by mutableStateOf("")
}

private class SearchResults(
    val channels: List<Channel> = emptyList(),
    val movies: List<Movie> = emptyList(),
    val series: List<Series> = emptyList(),
) {
    val isEmpty get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty()
}

@Composable
fun SearchScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val ctx = LocalContext.current
    val st = nav.state("search") { SearchState() }
    val focusManager = LocalFocusManager.current
    var results by remember { mutableStateOf(SearchResults()) }
    var searched by remember { mutableStateOf(false) }
    var addonResults by remember { mutableStateOf(emptyList<com.tiptv.app.data.StremioItem>()) }
    val now by rememberNow()

    LaunchedEffect(st.query, lib) {
        val q = st.query.trim()
        if (q.length < 2) {
            results = SearchResults()
            addonResults = emptyList()
            searched = false
            return@LaunchedEffect
        }
        delay(300)
        results = withContext(Dispatchers.Default) {
            SearchResults(
                channels = lib.channels.asSequence().filter { it.name.contains(q, ignoreCase = true) }.take(40).toList(),
                movies = lib.movies.asSequence().filter { it.name.contains(q, ignoreCase = true) }.take(40).toList(),
                series = lib.series.asSequence().filter { it.name.contains(q, ignoreCase = true) }.take(40).toList(),
            )
        }
        searched = true
        addonResults = if (com.tiptv.app.data.Stremio.enabled) runCatching { com.tiptv.app.data.Stremio.search(q) }.getOrDefault(emptyList()) else emptyList()
    }

    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { field.requestFocus() }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item {
            Column(Modifier.padding(start = Gutter, end = Gutter, top = if (MobileApp) 16.dp else 36.dp, bottom = 8.dp)) {
                Text("Search", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    value = st.query,
                    onValueChange = { st.query = it },
                    placeholder = "Channels, movies or series…",
                    leadingIcon = Icons.Rounded.Search,
                    imeAction = ImeAction.Search,
                    onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                    modifier = Modifier.fillMaxWidth(if (MobileApp) 1f else 0.75f),
                    focusRequester = field,
                )
            }
        }
        if (searched && results.isEmpty && addonResults.isEmpty()) {
            item {
                Text(
                    "Nothing found for “${st.query.trim()}”",
                    color = Palette.Muted,
                    modifier = Modifier.padding(horizontal = Gutter, vertical = 24.dp),
                )
            }
        }
        item {
            val list = results.channels
            RowSection("Channels", list) { ch ->
                ChannelCard(ch, now) { Playback.playChannels(ctx, list, list.indexOf(ch)) }
            }
        }
        item {
            RowSection("Movies", results.movies) { m ->
                PosterCard(m.name, m.poster, onClick = { nav.push(Route.MovieInfo(m)) }, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
            }
        }
        item {
            RowSection("Series", results.series) { s ->
                PosterCard(s.name, s.cover, onClick = { nav.push(Route.SeriesInfo(s)) }, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
            }
        }
        item { RowSection("From add-ons", addonResults) { s -> StremioPoster(s, nav) } }
    }
}

@Composable
fun FavoritesScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val ctx = LocalContext.current
    val favs = Store.favorites
    val now by rememberNow()
    val channels = remember(lib, favs) { lib.channels.filter { Store.isFavorite(MediaKind.LIVE, it.id) } }
    val movies = remember(lib, favs) { lib.movies.filter { Store.isFavorite(MediaKind.MOVIE, it.id) } }
    val series = remember(lib, favs) { lib.series.filter { Store.isFavorite(MediaKind.SERIES, it.id) } }
    val addonTitles = remember(favs, Store.stremioList) { com.tiptv.app.data.Stremio.saved() }

    if (channels.isEmpty() && movies.isEmpty() && series.isEmpty() && addonTitles.isEmpty()) {
        EmptyState("No favorites yet.\nOpen a channel, movie or series and choose Favorite.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = if (MobileApp) 12.dp else 24.dp, bottom = 40.dp + DockClearance)) {
        item {
            Text(
                "Favorites",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(start = Gutter, bottom = 4.dp),
            )
        }
        item {
            RowSection("Channels", channels) { ch ->
                ChannelCard(ch, now) { Playback.playChannels(ctx, channels, channels.indexOf(ch)) }
            }
        }
        item {
            RowSection("Movies", movies) { m ->
                PosterCard(m.name, m.poster, onClick = { nav.push(Route.MovieInfo(m)) }, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
            }
        }
        item {
            RowSection("Series", series) { s ->
                PosterCard(s.name, s.cover, onClick = { nav.push(Route.SeriesInfo(s)) }, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
            }
        }
        item { RowSection("From add-ons", addonTitles) { s -> StremioPoster(s, nav) } }
    }
}
