package com.tiptv.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiptv.app.data.LoadState
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Playlist
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Series
import com.tiptv.app.data.Store
import com.tiptv.app.data.VodItem
import kotlinx.coroutines.delay
import androidx.compose.material.icons.rounded.Movie as MovieIcon

val RailWidth = 76.dp

sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object LiveTab : Route
    data object Guide : Route
    data object MoviesTab : Route
    data object SeriesTab : Route
    data object Favorites : Route
    data object Settings : Route
    data object AddPlaylist : Route
    data class EditPlaylist(val playlist: Playlist) : Route
    data class MovieInfo(val movie: Movie) : Route
    data class SeriesInfo(val series: Series) : Route
    data class Subtitles(val item: VodItem) : Route
}

/** Simple back stack plus per-screen state that survives navigating away and back. */
class Nav {
    val stack = mutableStateListOf<Route>(Route.Home)
    private val states = HashMap<String, Any>()

    val current: Route get() = stack.last()

    fun push(route: Route) {
        stack.add(route)
    }

    fun back(): Boolean {
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
            return true
        }
        if (stack[0] != Route.Home) {
            stack[0] = Route.Home
            return true
        }
        return false
    }

    fun root(route: Route) {
        stack.add(route)
        while (stack.size > 1) stack.removeAt(0)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> state(key: String, create: () -> T): T = states.getOrPut(key, create) as T
}

/** Top-level gate: onboarding → loading → main shell. */
@Composable
fun TiptvRoot() {
    var overlay by remember { mutableStateOf<Route?>(null) }

    LaunchedEffect(Unit) {
        if (Store.active != null && Repo.state is LoadState.Idle) Repo.reload()
    }

    if (Store.playlists.isEmpty()) {
        PlaylistEditor(existing = null, onDone = {}, onCancel = null)
        return
    }
    when (val ov = overlay) {
        is Route.EditPlaylist -> {
            PlaylistEditor(ov.playlist, onDone = { overlay = null }, onCancel = { overlay = null })
            return
        }
        Route.AddPlaylist -> {
            PlaylistEditor(null, onDone = { overlay = null }, onCancel = { overlay = null })
            return
        }
        else -> Unit
    }

    when (val s = Repo.state) {
        LoadState.Ready -> MainShell()
        is LoadState.Failed -> ErrorScreen(
            message = s.message,
            onEdit = { Store.active?.let { overlay = Route.EditPlaylist(it) } },
            onAdd = { overlay = Route.AddPlaylist },
        )
        is LoadState.Loading -> LoadingScreen(s.message)
        LoadState.Idle -> LoadingScreen("Starting…")
    }
}

@Composable
fun MainShell() {
    val nav = remember { Nav() }
    val current = nav.current
    BackHandler(enabled = nav.stack.size > 1 || current != Route.Home) { nav.back() }

    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        Box(Modifier.fillMaxSize().padding(start = RailWidth)) {
            key(current) { RouteContent(current, nav) }
        }
        NavRail(selected = nav.stack.first(), onSelect = { nav.root(it) })
    }
}

@Composable
private fun RouteContent(route: Route, nav: Nav) {
    when (route) {
        Route.Home -> HomeScreen(nav)
        Route.Search -> SearchScreen(nav)
        Route.LiveTab -> LiveScreen(nav)
        Route.Guide -> GuideScreen(nav)
        Route.MoviesTab -> MoviesScreen(nav)
        Route.SeriesTab -> SeriesScreen(nav)
        Route.Favorites -> FavoritesScreen(nav)
        Route.Settings -> SettingsScreen(nav)
        Route.AddPlaylist -> PlaylistEditor(null, onDone = { nav.back() }, onCancel = { nav.back() })
        is Route.EditPlaylist -> PlaylistEditor(route.playlist, onDone = { nav.back() }, onCancel = { nav.back() })
        is Route.MovieInfo -> MovieDetailScreen(route.movie, nav)
        is Route.SeriesInfo -> SeriesDetailScreen(route.series, nav)
        is Route.Subtitles -> SubtitleScreen(route.item, nav)
    }
}

private class RailItem(val route: Route, val label: String, val icon: ImageVector)

private val railItems = listOf(
    RailItem(Route.Search, "Search", Icons.Rounded.Search),
    RailItem(Route.Home, "Home", Icons.Rounded.Home),
    RailItem(Route.LiveTab, "Live TV", Icons.Rounded.LiveTv),
    RailItem(Route.Guide, "TV Guide", Icons.Rounded.DateRange),
    RailItem(Route.MoviesTab, "Movies", Icons.Rounded.MovieIcon),
    RailItem(Route.SeriesTab, "Series", Icons.Rounded.Tv),
    RailItem(Route.Favorites, "Favorites", Icons.Rounded.Favorite),
    RailItem(Route.Settings, "Settings", Icons.Rounded.Settings),
)

/** Collapsed icon rail that expands into a labelled menu when it holds focus. */
@Composable
private fun NavRail(selected: Route, onSelect: (Route) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (expanded) 220.dp else RailWidth, label = "railWidth")

    Row(Modifier.fillMaxHeight()) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(width)
                .background(if (expanded) Palette.Panel else Palette.Bg)
                .onFocusChanged { expanded = it.hasFocus }
                .padding(horizontal = 12.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.fillMaxWidth().height(40.dp), contentAlignment = Alignment.CenterStart) {
                if (expanded) {
                    Wordmark(24.sp, Modifier.padding(start = 12.dp))
                } else {
                    Box(
                        Modifier.padding(start = 10.dp).size(32.dp)
                            .background(Palette.Accent, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("T", fontWeight = FontWeight.Black, fontSize = 18.sp, color = Color.White)
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            railItems.forEach { item ->
                RailButton(item, item.route == selected, expanded) { onSelect(item.route) }
            }
        }
        if (expanded) {
            Box(
                Modifier.fillMaxHeight().width(90.dp)
                    .background(Brush.horizontalGradient(listOf(Palette.Panel, Color.Transparent)))
            )
        }
    }
}

@Composable
private fun RailButton(item: RailItem, selected: Boolean, expanded: Boolean, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(46.dp),
        shape = RoundedCornerShape(12.dp),
        focusScale = 1f,
        background = if (selected) Palette.AccentSoft else Color.Transparent,
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        Row(
            Modifier.fillMaxSize().padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                item.icon,
                contentDescription = item.label,
                tint = when {
                    focused -> Color.Black
                    selected -> Palette.Accent
                    else -> Palette.Muted
                },
                modifier = Modifier.size(24.dp),
            )
            if (expanded) {
                Spacer(Modifier.width(16.dp))
                Text(
                    item.label,
                    color = if (focused) Color.Black else Palette.Text,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun LoadingScreen(message: String) {
    Box(Modifier.fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Wordmark(48.sp)
            Spacer(Modifier.height(28.dp))
            CircularProgressIndicator(color = Palette.Accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(18.dp))
            Text(message, color = Palette.Muted, style = MaterialTheme.typography.bodyLarge)
            Store.active?.let {
                Spacer(Modifier.height(4.dp))
                Text(it.name, color = Palette.Faint, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun ErrorScreen(message: String, onEdit: () -> Unit, onAdd: () -> Unit) {
    val retry = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(100)
        runCatching { retry.requestFocus() }
    }
    Box(Modifier.fillMaxSize().background(Palette.Bg).padding(48.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 640.dp)) {
            Wordmark(40.sp)
            Spacer(Modifier.height(24.dp))
            Text("Couldn't load ${Store.active?.name ?: "your source"}", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(message, color = Palette.Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Retry", { Repo.reload() }, Modifier.focusRequester(retry), icon = Icons.Rounded.Refresh, primary = true)
                PillButton("Edit source", onEdit, icon = Icons.Rounded.Edit)
                PillButton("Add another", onAdd)
            }
            val others = Store.playlists.filter { it.id != Store.active?.id }
            if (others.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text("Or switch to", color = Palette.Muted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    others.take(4).forEach { p ->
                        Chip(p.name, selected = false, onClick = {
                            Store.setActive(p.id)
                            Repo.reload()
                        })
                    }
                }
            }
        }
    }
}
