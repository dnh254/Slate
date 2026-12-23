package com.tiptv.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Shape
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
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
import com.tiptv.app.Updater
import com.tiptv.app.data.LoadState
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Playlist
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Series
import com.tiptv.app.data.Store
import com.tiptv.app.data.VodItem
import kotlinx.coroutines.delay
import androidx.compose.material.icons.rounded.Movie as MovieIcon

sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object LiveTab : Route
    data object Guide : Route
    data object MoviesTab : Route
    data object SeriesTab : Route
    data object Favorites : Route
    data object DriveTab : Route
    data object Settings : Route
    data object AddPlaylist : Route
    data class EditPlaylist(val playlist: Playlist) : Route
    data class MovieInfo(val movie: Movie) : Route
    data class SeriesInfo(val series: Series) : Route
    data class Subtitles(val item: VodItem) : Route
    data class StremioInfo(val item: com.tiptv.app.data.StremioItem) : Route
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
            forget(stack.removeAt(stack.lastIndex))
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
        while (stack.size > 1) forget(stack.removeAt(0))
    }

    /** Drops the saved state of a detail page once it leaves the back stack (keeps memory flat). */
    private fun forget(route: Route) {
        if (route is Route.SeriesInfo && stack.none { it == route }) states.remove("series:${route.series.id}")
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> state(key: String, create: () -> T): T = states.getOrPut(key, create) as T
}

/** Top-level gate: onboarding → loading → main shell. */
@Composable
fun TiptvRoot(shell: @Composable () -> Unit = { MainShell() }) {
    var overlay by remember { mutableStateOf<Route?>(null) }

    // Keyed on the active source: signing in can bring sources from the account.
    LaunchedEffect(Store.active?.id) {
        if (Store.active != null && Repo.state is LoadState.Idle) Repo.reload()
    }

    // 1. Sign in or create an account (once; the device stays signed in). 2. Add a source.
    if (com.tiptv.app.data.Cloud.configured && com.tiptv.app.data.CloudSync.account == null && !com.tiptv.app.data.CloudSync.accountSkipped) {
        AccountScreen()
        return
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
        LoadState.Ready -> shell()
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
    // Drive unplugged while its tab is open: back to Home.
    val driveOn = Repo.driveLabel != null
    LaunchedEffect(driveOn) { if (!driveOn && nav.stack.first() == Route.DriveTab) nav.root(Route.Home) }

    // Pressing ▲ twice quickly jumps straight to the top bar from anywhere on the screen.
    val barFocus = remember { FocusRequester() }
    val frost = remember { HazeState() }
    var lastUp by remember { mutableLongStateOf(0L) }
    // An update takes over the whole screen until it's installed or put off with Later.
    val update = Updater.available
    if (update != null && !Updater.dismissed) {
        TvUpdateScreen(update)
    } else {
    Box(
        Modifier.fillMaxSize().background(Palette.Bg).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionUp || e.nativeKeyEvent.repeatCount > 0) {
                return@onPreviewKeyEvent false
            }
            val t = e.nativeKeyEvent.eventTime
            val double = t - lastUp < 400
            lastUp = if (double) 0L else t
            double && runCatching { barFocus.requestFocus() }.isSuccess
        }
    ) {
        // Screens fade into each other instead of cutting. They're also the blur source for the
        // frosted top bar and update card floating above them.
        Crossfade(
            targetState = current,
            modifier = Modifier.fillMaxSize().haze(frost),
            animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
            label = "route",
        ) { route ->
            // Home's spotlight runs underneath the bar; other screens start below it.
            val underBar = route == Route.Home
            Box(Modifier.fillMaxSize().padding(top = if (underBar) 0.dp else TopBarHeight)) {
                RouteContent(route, nav)
            }
        }
        // Soft shade so the bar stays readable over bright artwork.
        Box(
            Modifier.fillMaxWidth().height(TopBarHeight + 24.dp).background(
                Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))
            )
        )
        CompositionLocalProvider(LocalFrostSource provides frost) {
            TopBar(selected = nav.stack.first(), focus = barFocus, onSelect = { nav.root(it) })
        }
    }
    }
    LaunchedEffect(Unit) {
        delay(1500) // let the app settle first
        runCatching { Updater.check() }
    }
}

/** Release notes for display: the build's change list without the commit trailers. */
internal fun releaseNotes(r: Updater.Release): String =
    r.notes.orEmpty().lines()
        .filterNot { it.startsWith("Co-Authored-By", ignoreCase = true) }
        .joinToString("\n").trim()

/**
 * TV: when an update is out, Slate opens on this full screen (logo, what's new, Install / Later).
 * Later hides it until the app is next opened.
 */
@Composable
internal fun TvUpdateScreen(r: Updater.Release) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val install = remember { FocusRequester() }
    BackHandler { Updater.dismissed = true }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { install.requestFocus() }
    }
    // Frosted glass over the library's artwork: a heavily blurred backdrop (Android 12+ blurs;
    // older versions get the same picture under a darker tint), then a glass panel on top.
    val art = remember {
        val lib = Repo.library
        lib?.latestMovies?.firstOrNull { !it.backdrop.isNullOrBlank() }?.backdrop
            ?: lib?.latestMovies?.firstOrNull { !it.poster.isNullOrBlank() }?.poster
    }
    Box(Modifier.fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.Center) {
        if (art != null) {
            coil.compose.AsyncImage(
                model = art,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(60.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                if (android.os.Build.VERSION.SDK_INT >= 31) Color(0x8C000000) else Color(0xD9000000)
            )
        )
        Column(
            Modifier.widthIn(max = 640.dp).padding(28.dp)
                .glass(RoundedCornerShape(28.dp), strong = true)
                .padding(horizontal = 40.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.tiptv.app.R.mipmap.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.size(120.dp),
            )
            Wordmark(40.sp)
            Spacer(Modifier.height(22.dp))
            Text("A new version is ready", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "${r.name}  ·  you have ${com.tiptv.app.BuildConfig.VERSION_NAME}",
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyLarge,
            )
            val notes = releaseNotes(r)
            if (notes.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 190.dp).glass(RoundedCornerShape(16.dp))
                        .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Text("WHAT'S NEW", style = MaterialTheme.typography.labelMedium, color = Palette.Accent)
                    Spacer(Modifier.height(8.dp))
                    Text(notes, style = MaterialTheme.typography.bodyMedium, color = Palette.Text)
                }
            }
            val p = Updater.progress
            if (p != null) {
                Spacer(Modifier.height(16.dp))
                ProgressLine(p, Modifier.fillMaxWidth())
                Text("Downloading… ${(p * 100).toInt()}%", color = Palette.Muted, style = MaterialTheme.typography.labelSmall)
            }
            Updater.message?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(
                    if (p != null) "Downloading…" else "Install update",
                    { scope.launch { Updater.install(ctx, r) } },
                    Modifier.focusRequester(install),
                    icon = Icons.Rounded.SystemUpdate,
                    primary = true,
                )
                PillButton("Later", { Updater.dismissed = true })
            }
        }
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
        Route.DriveTab -> DriveScreen(nav)
        Route.Settings -> SettingsScreen(nav)
        Route.AddPlaylist -> PlaylistEditor(null, onDone = { nav.back() }, onCancel = { nav.back() })
        is Route.EditPlaylist -> PlaylistEditor(route.playlist, onDone = { nav.back() }, onCancel = { nav.back() })
        is Route.MovieInfo -> MovieDetailScreen(route.movie, nav)
        is Route.SeriesInfo -> SeriesDetailScreen(route.series, nav)
        is Route.Subtitles -> SubtitleScreen(route.item, nav)
        is Route.StremioInfo -> StremioDetailScreen(route.item, nav)
    }
}

val TopBarHeight = 64.dp

private class TabItem(val route: Route, val label: String)

private val tabs = listOf(
    TabItem(Route.Home, "Home"),
    TabItem(Route.MoviesTab, "Movies"),
    TabItem(Route.SeriesTab, "Series"),
    TabItem(Route.LiveTab, "Live TV"),
    TabItem(Route.Guide, "TV Guide"),
    TabItem(Route.Favorites, "My List"),
)

/** Top navigation: wordmark, a glass pill of sections in the middle, search and settings on the right. */
@Composable
private fun TopBar(selected: Route, focus: FocusRequester, onSelect: (Route) -> Unit) {
    // The plugged-in drive gets its own tab, only while it's connected.
    val drive = Repo.driveLabel
    val tabs = if (drive != null) tabs + TabItem(Route.DriveTab, drive.take(18)) else tabs
    val inTabs = tabs.any { it.route == selected }
    Box(Modifier.fillMaxWidth().height(TopBarHeight).padding(horizontal = 28.dp)) {
        Wordmark(22.sp, Modifier.align(Alignment.CenterStart))
        Row(
            Modifier.align(Alignment.Center).frosted(RoundedCornerShape(26.dp)).padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { t ->
                val sel = t.route == selected
                val target = sel || (!inTabs && t.route == Route.Home)
                TopTab(t.label, sel, if (target) Modifier.focusRequester(focus) else Modifier) { onSelect(t.route) }
            }
        }
        Row(
            Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIcon(Icons.Rounded.Search, "Search", selected == Route.Search) { onSelect(Route.Search) }
            GlassIcon(Icons.Rounded.Settings, "Settings", selected == Route.Settings) { onSelect(Route.Settings) }
        }
    }
}

@Composable
private fun TopTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = modifier.height(36.dp),
        shape = RoundedCornerShape(20.dp),
        focusScale = 1f,
        background = if (selected) Color(0x33FFFFFF) else Color.Transparent,
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        Box(Modifier.fillMaxHeight().padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = when {
                    focused -> Color.Black
                    selected -> Palette.Text
                    else -> Palette.Muted
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GlassIcon(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Box(Modifier.size(44.dp).frosted(shape)) {
        FocusCard(
            onClick = onClick,
            modifier = Modifier.fillMaxSize(),
            shape = shape,
            focusScale = 1f,
            background = if (selected) Color(0x33FFFFFF) else Color.Transparent,
            focusedBackground = Palette.Text,
            showRing = false,
        ) { focused ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, label, tint = if (focused) Color.Black else Palette.Text, modifier = Modifier.size(22.dp))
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
