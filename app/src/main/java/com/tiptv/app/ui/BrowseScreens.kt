package com.tiptv.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import com.tiptv.app.data.Category
import com.tiptv.app.data.DRIVE_MOVIES
import com.tiptv.app.data.DRIVE_SERIES
import com.tiptv.app.data.isDriveCategory
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BrowseState {
    var category by mutableStateOf(CAT_ALL)
    val categoryList = LazyListState()
    val grid = LazyGridState()
    var focusIndex = -1
}

@Composable
fun MoviesScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val st = nav.state("movies") { BrowseState() }
    val favs = Store.favorites
    val cats = remember(lib) {
        listOf(Category(CAT_ALL, "All movies"), Category(CAT_FAV, "Favorites")) + lib.movieCategories.filterNot { isDriveCategory(it.id) }
    }
    val items = remember(lib, st.category, favs) {
        when (st.category) {
            CAT_ALL -> lib.latestMovies.filterNot { isDriveCategory(it.categoryId) }
            CAT_FAV -> lib.movies.filter { Store.isFavorite(MediaKind.MOVIE, it.id) }
            else -> lib.moviesByCategory[st.category].orEmpty()
        }
    }
    BrowseLayout(
        st = st,
        title = "Movies",
        subtitle = "${lib.movies.size} titles",
        categories = cats,
        count = items.size,
        emptyText = if (st.category == CAT_FAV) "No favorite movies yet." else "No movies here.",
    ) { i, mod ->
        val m = items[i]
        PosterCard(
            m.name,
            m.poster,
            onClick = {
                st.focusIndex = i
                nav.push(Route.MovieInfo(m))
            },
            modifier = mod,
            width = null,
            subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)).orEmpty(),
            onFocused = { st.focusIndex = i },
            tv = false,
        )
    }
}

@Composable
fun SeriesScreen(nav: Nav) {
    val lib = Repo.library ?: return
    val st = nav.state("series") { BrowseState() }
    val favs = Store.favorites
    val cats = remember(lib) {
        listOf(Category(CAT_ALL, "All series"), Category(CAT_FAV, "Favorites")) + lib.seriesCategories.filterNot { isDriveCategory(it.id) }
    }
    val items = remember(lib, st.category, favs) {
        when (st.category) {
            CAT_ALL -> lib.latestSeries.filterNot { isDriveCategory(it.categoryId) }
            CAT_FAV -> lib.series.filter { Store.isFavorite(MediaKind.SERIES, it.id) }
            else -> lib.seriesByCategory[st.category].orEmpty()
        }
    }
    BrowseLayout(
        st = st,
        title = "Series",
        subtitle = "${lib.series.size} shows",
        categories = cats,
        count = items.size,
        emptyText = if (st.category == CAT_FAV) "No favorite series yet." else "No series here.",
    ) { i, mod ->
        val s = items[i]
        PosterCard(
            s.name,
            s.cover,
            onClick = {
                st.focusIndex = i
                nav.push(Route.SeriesInfo(s))
            },
            modifier = mod,
            width = null,
            subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)).orEmpty(),
            onFocused = { st.focusIndex = i },
            tv = true,
        )
    }
}

/** Category column on the left, poster grid on the right. */
@Composable
private fun BrowseLayout(
    st: BrowseState,
    title: String,
    subtitle: String,
    categories: List<Category>,
    count: Int,
    emptyText: String,
    cell: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val restore = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (st.focusIndex >= 0) {
            delay(80)
            runCatching { restore.requestFocus() }
        }
    }

    fun select(id: String) {
        if (id == st.category) return
        st.category = id
        st.focusIndex = -1
        scope.launch { runCatching { st.grid.scrollToItem(0) } }
    }

    if (MobileApp) {
        MobileBrowseLayout(st, title, subtitle, categories, count, emptyText, { select(it) }, cell)
        return
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(210.dp).fillMaxHeight().background(Palette.Panel).padding(top = 24.dp)) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 18.dp))
            Text(
                subtitle,
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
            )
            LazyColumn(
                state = st.categoryList,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                items(categories) { c ->
                    CategoryItem(
                        c.name,
                        selected = c.id == st.category,
                        onClick = { select(c.id) },
                        onFocused = { select(c.id) },
                    )
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (count == 0) {
                EmptyState(emptyText)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(124.dp),
                    state = st.grid,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(count) { i ->
                        cell(i, if (i == st.focusIndex) Modifier.focusRequester(restore) else Modifier)
                    }
                }
            }
        }
    }
}

/** The plugged-in drive's own tab: its movies and TV shows (only shown while it's connected). */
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
    BrowseLayout(
        st = st,
        title = Repo.driveLabel ?: "Your drive",
        subtitle = "${movies.size} movies · ${shows.size} shows",
        categories = cats,
        count = if (showingMovies) movies.size else shows.size,
        emptyText = "Nothing here.",
    ) { i, mod ->
        if (showingMovies) {
            val m = movies[i]
            PosterCard(
                m.name, m.poster,
                onClick = {
                    st.focusIndex = i
                    nav.push(Route.MovieInfo(m))
                },
                modifier = mod, width = null,
                subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)).orEmpty(),
                onFocused = { st.focusIndex = i }, tv = false,
            )
        } else {
            val s = shows[i]
            PosterCard(
                s.name, s.cover,
                onClick = {
                    st.focusIndex = i
                    nav.push(Route.SeriesInfo(s))
                },
                modifier = mod, width = null,
                subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)).orEmpty(),
                onFocused = { st.focusIndex = i }, tv = true,
            )
        }
    }
}
