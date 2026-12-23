package com.tiptv.desktop

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiptv.app.data.Cloud
import com.tiptv.app.data.CloudSync
import com.tiptv.app.data.LoadState
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Playlist
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Series
import com.tiptv.app.data.Store
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.delay

sealed interface Route {
    data object Home : Route
    data object Movies : Route
    data object SeriesTab : Route
    data object Live : Route
    data object MyList : Route
    data object Drive : Route
    data object Search : Route
    data object Settings : Route
    data object AddSource : Route
    data class EditSource(val playlist: Playlist) : Route
    data class MovieInfo(val movie: Movie) : Route
    data class SeriesInfo(val series: Series) : Route
    data class StremioInfo(val item: com.tiptv.app.data.StremioItem) : Route
}

/** Back stack plus per-screen state that survives going back. */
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
        stack.clear()
        stack.add(route)
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> state(key: String, create: () -> T): T = states.getOrPut(key, create) as T
}

/** The window's current back handler (Esc / mouse back), set by the main shell. */
object BackKey {
    var handler: (() -> Boolean)? = null
}

/** Gate: sign in (once) → add a source → loading → the app. */
@Composable
fun Root() {
    LaunchedEffect(Store.active?.id) {
        if (Store.active != null && Repo.state is LoadState.Idle) Repo.reload()
    }
    var editing by remember { mutableStateOf<Route?>(null) }

    if (Cloud.configured && CloudSync.account == null && !CloudSync.accountSkipped) {
        AccountScreen()
        return
    }
    if (Store.playlists.isEmpty()) {
        SourceEditor(existing = null, onDone = {}, onCancel = null)
        return
    }
    when (val e = editing) {
        is Route.EditSource -> {
            SourceEditor(e.playlist, onDone = { editing = null }, onCancel = { editing = null })
            return
        }
        Route.AddSource -> {
            SourceEditor(null, onDone = { editing = null }, onCancel = { editing = null })
            return
        }
        else -> Unit
    }
    when (val s = Repo.state) {
        LoadState.Ready -> MainShell()
        is LoadState.Failed -> ErrorScreen(
            s.message,
            onEdit = { Store.active?.let { editing = Route.EditSource(it) } },
            onAdd = { editing = Route.AddSource },
        )
        is LoadState.Loading -> LoadingScreen(s.message)
        LoadState.Idle -> LoadingScreen("Starting…")
    }
}

val TopBarHeight = 68.dp

private class Tab(val route: Route, val label: String)

private val tabs = listOf(
    Tab(Route.Home, "Home"),
    Tab(Route.Movies, "Movies"),
    Tab(Route.SeriesTab, "Series"),
    Tab(Route.Live, "Live TV"),
    Tab(Route.MyList, "My List"),
)

@Composable
fun MainShell() {
    val nav = remember { Nav() }
    val current = nav.current
    BackKey.handler = { nav.back() }
    val driveOn = Repo.driveLabel != null
    LaunchedEffect(driveOn) { if (!driveOn && nav.stack.first() == Route.Drive) nav.root(Route.Home) }
    // Notice the drive being plugged in or out (Windows has no event for a chosen folder appearing).
    LaunchedEffect(Unit) {
        var present = Store.driveRoot.isNotBlank() && java.io.File(Store.driveRoot).exists()
        while (true) {
            delay(5_000)
            val now = Store.driveRoot.isNotBlank() && java.io.File(Store.driveRoot).exists()
            if (now != present) {
                present = now
                Repo.refreshDrive()
            }
        }
    }
    val frost = remember { HazeState() }

    Box(Modifier.fillMaxSize().background(Palette.Bg)) {
        Crossfade(
            targetState = current,
            modifier = Modifier.fillMaxSize().haze(frost),
            animationSpec = tween(220, easing = FastOutSlowInEasing),
            label = "route",
        ) { route ->
            val underBar = route == Route.Home || route is Route.MovieInfo || route is Route.SeriesInfo || route is Route.StremioInfo
            Box(Modifier.fillMaxSize().padding(top = if (underBar) 0.dp else TopBarHeight)) {
                RouteContent(route, nav)
            }
        }
        Box(
            Modifier.fillMaxWidth().height(TopBarHeight + 28.dp)
                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
        )
        CompositionLocalProvider(LocalFrostSource provides frost) {
            TopBar(nav)
            UpdateBanner(Modifier.align(Alignment.BottomEnd).padding(24.dp))
        }
    }
    LaunchedEffect(Unit) {
        delay(3000)
        runCatching { DesktopUpdater.check() }
    }
}

@Composable
private fun RouteContent(route: Route, nav: Nav) {
    when (route) {
        Route.Home -> HomeScreen(nav)
        Route.Movies -> MoviesScreen(nav)
        Route.SeriesTab -> SeriesScreen(nav)
        Route.Live -> LiveScreen(nav)
        Route.MyList -> MyListScreen(nav)
        Route.Drive -> DriveScreen(nav)
        Route.Search -> SearchScreen(nav)
        Route.Settings -> SettingsScreen(nav)
        Route.AddSource -> SourceEditor(null, onDone = { nav.back() }, onCancel = { nav.back() })
        is Route.EditSource -> SourceEditor(route.playlist, onDone = { nav.back() }, onCancel = { nav.back() })
        is Route.MovieInfo -> MovieDetailScreen(route.movie, nav)
        is Route.SeriesInfo -> SeriesDetailScreen(route.series, nav)
        is Route.StremioInfo -> StremioDetailScreen(route.item, nav)
    }
}

/** Wordmark, a frosted pill of tabs in the middle, search and settings on the right. */
@Composable
private fun TopBar(nav: Nav) {
    val root = nav.stack.first()
    Box(Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 28.dp)) {
        Row(Modifier.align(Alignment.CenterStart), verticalAlignment = Alignment.CenterVertically) {
            if (nav.stack.size > 1) {
                IconButtonGlass(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { nav.back() })
                Spacer(Modifier.size(14.dp))
            }
            Wordmark(24.sp)
        }
        Row(
            Modifier.align(Alignment.Center).frosted(RoundedCornerShape(26.dp)).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The chosen drive gets its own tab, only while it's connected.
            val drive = Repo.driveLabel
            (if (drive != null) tabs + Tab(Route.Drive, drive.take(18)) else tabs).forEach { t ->
                val sel = t.route == root && nav.stack.size == 1
                HoverCard(
                    onClick = { nav.root(t.route) },
                    modifier = Modifier.height(38.dp),
                    shape = RoundedCornerShape(20.dp),
                    hoverScale = 1f,
                    background = if (sel) Color(0x33FFFFFF) else Color.Transparent,
                    hoverBackground = Palette.Text,
                    ring = false,
                ) { hovered ->
                    Box(Modifier.fillMaxHeight().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                        Text(
                            t.label,
                            color = when {
                                hovered -> Color.Black
                                sel -> Palette.Text
                                else -> Palette.Muted
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            IconButtonGlass(Icons.Rounded.Search, "Search", { nav.push(Route.Search) }, active = nav.current == Route.Search)
            IconButtonGlass(Icons.Rounded.Settings, "Settings", { nav.push(Route.Settings) }, active = nav.current == Route.Settings)
        }
    }
}

@Composable
fun LoadingScreen(message: String) {
    Box(Modifier.fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Wordmark(52.sp)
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
    Box(Modifier.fillMaxSize().background(Palette.Bg).padding(48.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 640.dp)) {
            Wordmark(44.sp)
            Spacer(Modifier.height(24.dp))
            Text("Couldn't load ${Store.active?.name ?: "your source"}", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(message, color = Palette.Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Retry", { Repo.reload() }, icon = Icons.Rounded.Refresh, primary = true)
                PillButton("Edit source", onEdit, icon = Icons.Rounded.Edit)
                PillButton("Add another", onAdd)
            }
            val others = Store.playlists.filter { it.id != Store.active?.id }
            if (others.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text("Or switch to", color = Palette.Muted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    others.take(5).forEach { p ->
                        Chip(p.name, false, {
                            Store.setActive(p.id)
                            Repo.reload()
                        })
                    }
                }
            }
        }
    }
}
