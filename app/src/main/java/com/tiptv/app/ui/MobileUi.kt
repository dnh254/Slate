package com.tiptv.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.material.icons.rounded.SystemUpdate
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tiptv.app.Playback
import com.tiptv.app.Updater
import com.tiptv.app.data.Category
import com.tiptv.app.data.Channel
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
import com.tiptv.app.data.WatchEntry
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.delay
import androidx.compose.material.icons.rounded.Movie as MovieIcon

/*
 * Slate Mobile: the phone and tablet layout. Same data, navigation and settings as the TV app,
 * laid out for touch: a tab bar at the bottom, full-width artwork, chips instead of side columns,
 * and finger-sized buttons with their labels always shown.
 */

val MobileTopBarHeight = 56.dp
val MobileTabBarHeight = 62.dp

/** Space to leave at the end of tab screens' lists so the last row clears the floating dock. */
val DockClearance = if (MobileApp) 92.dp else 0.dp

private class MobileTab(val route: Route, val label: String, val icon: ImageVector)

private val mobileTabs = listOf(
    MobileTab(Route.Home, "Home", Icons.Rounded.Home),
    MobileTab(Route.MoviesTab, "Movies", Icons.Rounded.MovieIcon),
    MobileTab(Route.SeriesTab, "Series", Icons.Rounded.Tv),
    MobileTab(Route.LiveTab, "Live TV", Icons.Rounded.LiveTv),
    MobileTab(Route.Favorites, "My List", Icons.Rounded.Bookmark),
)

private fun isTab(route: Route) = route == Route.DriveTab || mobileTabs.any { it.route == route }

// The plugged-in drive gets its own tab in the dock, only while it's connected.
private fun dockTabs(): List<MobileTab> =
    if (Repo.driveLabel != null) mobileTabs + MobileTab(Route.DriveTab, "Drive", Icons.Rounded.Usb) else mobileTabs

/** Onboarding → loading → the phone shell. */
@Composable
fun MobileRoot() = TiptvRoot { MobileShell() }

@Composable
private fun MobileShell() {
    val nav = remember { Nav() }
    val current = nav.current
    BackHandler(enabled = nav.stack.size > 1 || current != Route.Home) { nav.back() }
    val driveOn = Repo.driveLabel != null
    LaunchedEffect(driveOn) { if (!driveOn && nav.stack.first() == Route.DriveTab) nav.root(Route.Home) }
    val frost = remember { HazeState() }

    Column(Modifier.fillMaxSize().background(Palette.Bg)) {
    // Update banner: slides down from the top and pushes the app down; Later shrinks it to a slim bar.
    MobileUpdateBanner()
    Box(Modifier.fillMaxWidth().weight(1f)) {
        Crossfade(
            targetState = current,
            modifier = Modifier.fillMaxSize().haze(frost),
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            label = "route",
        ) { route ->
            val tab = isTab(route)
            // Home's spotlight runs under the top bar; detail pages draw their own back button.
            val backBar = !tab && route !is Route.MovieInfo && route !is Route.SeriesInfo
            Column(
                Modifier.fillMaxSize().padding(
                    top = if (tab && route != Route.Home) MobileTopBarHeight else 0.dp,
                    // Tab screens run under the floating dock (so it has something to blur);
                    // their lists end with DockClearance of empty space instead.
                    bottom = 0.dp,
                )
            ) {
                if (backBar) {
                    Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") { nav.back() }
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) { MobileRouteContent(route, nav) }
            }
        }
        CompositionLocalProvider(LocalFrostSource provides frost) {
            if (isTab(current)) {
                MobileTopBar(
                    overArt = current == Route.Home,
                    showGuide = current == Route.LiveTab,
                    nav = nav,
                )
                MobileTabBar(selected = current, modifier = Modifier.align(Alignment.BottomCenter)) { nav.root(it) }
            }
        }
    }
    }
    LaunchedEffect(Unit) {
        delay(4000) // let the app settle first
        runCatching { Updater.check() }
    }
}

@Composable
private fun MobileRouteContent(route: Route, nav: Nav) {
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

/** Wordmark on the left; guide, search and settings on the right. */
@Composable
private fun MobileTopBar(overArt: Boolean, showGuide: Boolean, nav: Nav) {
    Box(
        Modifier.fillMaxWidth().height(MobileTopBarHeight + if (overArt) 24.dp else 0.dp).background(
            if (overArt) Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))
            else Brush.verticalGradient(listOf(Palette.Bg, Palette.Bg))
        )
    ) {
        Row(
            Modifier.fillMaxWidth().height(MobileTopBarHeight).padding(start = 16.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Wordmark(22.sp)
            Spacer(Modifier.weight(1f))
            if (showGuide) PlainIcon(Icons.Rounded.DateRange, "TV Guide") { nav.push(Route.Guide) }
            PlainIcon(Icons.Rounded.Search, "Search") { nav.push(Route.Search) }
            PlainIcon(Icons.Rounded.Settings, "Settings") { nav.push(Route.Settings) }
        }
    }
}

/** Floating dock: a frosted-glass pill like the TV's top bar, with the current tab lit inside it. */
@Composable
private fun MobileTabBar(selected: Route, modifier: Modifier, onSelect: (Route) -> Unit) {
    Row(
        modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .height(MobileTabBarHeight)
            .frosted(RoundedCornerShape(MobileTabBarHeight / 2), strong = true)
            .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dockTabs().forEach { t ->
            val sel = t.route == selected
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(if (sel) Color(0x33FFFFFF) else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(t.route) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(t.icon, null, tint = if (sel) Palette.Text else Palette.Muted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(2.dp))
                Text(
                    t.label,
                    color = if (sel) Palette.Text else Palette.Muted,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun PlainIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = Palette.Text, modifier = Modifier.size(24.dp))
    }
}

/** Round frosted icon button (back button over artwork). */
@Composable
private fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(42.dp).frosted(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = Palette.Text, modifier = Modifier.size(22.dp))
    }
}

/** Icon with its label underneath (My List, Watched, Subtitles, Info…). */
@Composable
private fun MobileAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.width(76.dp),
        shape = RoundedCornerShape(12.dp),
        focusScale = 1f,
        background = Color.Transparent,
        focusedBackground = Palette.Raised,
        showRing = false,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, label, tint = if (active) Palette.Accent else Palette.Text, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Palette.Muted, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

/** Full-width button: white (main action) or frosted glass. */
@Composable
private fun WideButton(text: String, icon: ImageVector?, primary: Boolean, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(12.dp),
        focusScale = 1f,
        background = if (primary) Color.White else Color.Transparent,
        focusedBackground = Color.White,
        showRing = false,
        glass = !primary,
    ) { focused ->
        val color = if (primary || focused) Color.Black else Palette.Text
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

// ------------------------------------------------------------------ home

/** Swipeable spotlight: full-width artwork, title, and Play / My List / Info underneath. */
@Composable
internal fun MobileHero(items: List<Movie>, nav: Nav) {
    val pager = rememberPagerState { items.size }
    LaunchedEffect(items) {
        if (items.size > 1) {
            while (true) {
                delay(8_000)
                if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % items.size)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Phones upright: a tall poster. Tablets and sideways: a wide backdrop.
        val conf = androidx.compose.ui.platform.LocalConfiguration.current
        val wide = conf.screenWidthDp > conf.screenHeightDp || maxWidth > 600.dp
        val height = if (wide) maxWidth * 0.5f else maxWidth * 1.35f
        Box(Modifier.fillMaxWidth().height(height)) {
            HorizontalPager(pager, Modifier.fillMaxSize()) { page -> MobileHeroPage(items[page], wide, nav) }
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items.indices.forEach { i ->
                    val on = i == pager.currentPage
                    Box(Modifier.size(if (on) 7.dp else 5.dp).background(if (on) Palette.Text else Palette.Faint, CircleShape))
                }
            }
        }
    }
}

@Composable
private fun MobileHeroPage(m: Movie, wide: Boolean, nav: Nav) {
    val ctx = LocalContext.current
    var backdrop by remember(m.id) { mutableStateOf(m.backdrop) }
    var logo by remember(m.id) { mutableStateOf<String?>(null) }
    var genre by remember(m.id) { mutableStateOf(m.genre) }
    LaunchedEffect(m.id) {
        runCatching { Repo.movieDetail(m) }.getOrNull()?.let { d ->
            if (backdrop == null) backdrop = d.backdrop
            logo = d.logo
            genre = genre ?: d.genre
        }
    }
    val fav = Store.isFavorite(MediaKind.MOVIE, m.id)
    Box(
        Modifier.fillMaxSize().clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
        ) { nav.push(Route.MovieInfo(m)) }
    ) {
        AsyncImage(
            model = if (wide) backdrop ?: m.poster else m.poster ?: backdrop,
            contentDescription = m.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
        )
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 0.97f to Palette.Bg)))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.height(84.dp), contentAlignment = Alignment.BottomCenter) {
                if (logo != null) {
                    AsyncImage(
                        model = logo,
                        contentDescription = m.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.height(84.dp).fillMaxWidth(0.75f),
                    )
                } else {
                    Text(
                        m.name,
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            val meta = listOfNotNull(
                m.year,
                genre?.split(',', '/')?.firstOrNull()?.trim()?.ifEmpty { null },
                imdbRating(m.name, m.year, tv = false)?.let { "IMDb $it" },
            ).joinToString("  •  ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelLarge, color = Palette.Text)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MobileAction(if (fav) Icons.Rounded.Check else Icons.Rounded.Add, "My List", active = fav) {
                    Store.toggleFavorite(MediaKind.MOVIE, m.id)
                }
                PillButton(
                    "Play",
                    onClick = { Playback.playVod(ctx, listOf(Playback.movieItem(m))) },
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    modifier = Modifier.width(120.dp),
                )
                MobileAction(Icons.Rounded.Info, "Info") { nav.push(Route.MovieInfo(m)) }
            }
        }
    }
}

// ------------------------------------------------------------------ movies / series

/** Title, a row of category chips, and a poster grid sized to the screen. */
@Composable
internal fun MobileBrowseLayout(
    st: BrowseState,
    title: String,
    subtitle: String,
    categories: List<Category>,
    count: Int,
    emptyText: String,
    select: (String) -> Unit,
    cell: @Composable (index: Int, modifier: Modifier) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.width(10.dp))
            Text(subtitle, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
        }
        LazyRow(
            state = st.categoryList,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(categories) { c -> Chip(c.name, c.id == st.category, onClick = { select(c.id) }) }
        }
        if (count == 0) {
            EmptyState(emptyText)
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(104.dp),
                state = st.grid,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = DockClearance),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(count) { i -> cell(i, Modifier) }
            }
        }
    }
}

// ------------------------------------------------------------------ live TV

/** Preview player on top, category chips, then the channel list. Tap to preview, tap again to watch. */
@Composable
internal fun MobileLiveLayout(
    st: LiveState,
    cats: List<Category>,
    channels: List<Channel>,
    now: Long,
    preview: LivePreview,
    selectCategory: (String) -> Unit,
    watch: (List<Channel>, Int) -> Unit,
) {
    val selected = st.selected
    fun watchSelected() {
        val ch = st.selected ?: return
        val idx = channels.indexOf(ch)
        if (idx >= 0) watch(channels, idx) else watch(listOf(ch), 0)
    }
    Column(Modifier.fillMaxSize()) {
        if (selected != null) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Keep the list usable on landscape phones: cap the preview height.
                val w = if (maxWidth > 560.dp) 560.dp else maxWidth
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LivePreviewWindow(
                        preview,
                        selected,
                        Modifier.width(w).aspectRatio(16f / 9f).padding(horizontal = 12.dp)
                            .clickable { watchSelected() },
                    )
                }
            }
            val (cur, _) = Repo.nowNext(selected, now)
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(selected.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        cur?.let { "${it.title}  ·  ${fmtTime(it.start)} – ${fmtTime(it.end)}" } ?: "No guide information",
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val fav = Store.isFavorite(MediaKind.LIVE, selected.id)
                PlainIcon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favorite") {
                    Store.toggleFavorite(MediaKind.LIVE, selected.id)
                }
                PillButton("Watch", { watchSelected() }, icon = Icons.Rounded.PlayArrow, primary = true)
            }
        } else {
            Text("Live TV", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(horizontal = 16.dp))
            Text(
                "Tap a channel to preview it, tap again for full screen.",
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        LazyRow(
            state = st.categoryList,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(cats) { c -> Chip(c.name, c.id == st.category, onClick = { selectCategory(c.id) }) }
        }
        if (channels.isEmpty()) {
            EmptyState(
                when (st.category) {
                    CAT_FAV -> "No favorite channels yet.\nTap ♡ on a channel to add it."
                    CAT_RECENT -> "Channels you watch will appear here."
                    else -> "No channels in this category."
                }
            )
        } else {
            LazyColumn(
                state = st.channelList,
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = DockClearance),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(channels, key = { i, c -> "$i|${c.id}" }) { i, ch ->
                    MobileChannelRow(ch, now, Store.isFavorite(MediaKind.LIVE, ch.id), ch.id == selected?.id) {
                        if (ch.id == st.selected?.id) watch(channels, i) else st.selected = ch
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileChannelRow(ch: Channel, now: Long, favorite: Boolean, selected: Boolean, onClick: () -> Unit) {
    val (cur, _) = Repo.nowNext(ch, now)
    FocusCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(68.dp),
        focusScale = 1f,
        shape = RoundedCornerShape(12.dp),
        background = if (selected) Palette.Raised else Color.Transparent,
        focusedBackground = Palette.Raised,
        showRing = false,
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(64.dp).height(42.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Card)) {
                Img(ch.logo, ch.name, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit, background = Color.Transparent)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${ch.num}  ${ch.name}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (cur != null) {
                    Text(cur.title, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    ProgressLine(progressOf(now - cur.start, cur.end - cur.start) ?: 0f, Modifier.width(90.dp))
                }
            }
            if (favorite) Icon(Icons.Rounded.Favorite, null, tint = Palette.Accent, modifier = Modifier.size(18.dp))
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(Icons.Rounded.PlayArrow, "Watch", tint = Palette.Text, modifier = Modifier.size(24.dp))
            }
        }
    }
}

// ------------------------------------------------------------------ detail pages

/** Artwork across the top with a back button, fading into the page. */
@Composable
private fun DetailArt(url: String?, nav: Nav) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val ratio = if (maxWidth > 600.dp) 2.2f else 16f / 10f
        Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
            if (!url.isNullOrBlank()) {
                AsyncImage(model = url, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            }
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Palette.Bg)))
            RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", Modifier.align(Alignment.TopStart).padding(12.dp)) { nav.back() }
        }
    }
}

@Composable
private fun Facts(facts: List<Pair<String, String?>>) {
    val shown = facts.filter { !it.second.isNullOrBlank() }
    if (shown.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        shown.forEach { (label, value) ->
            Row {
                Text(label, color = Palette.Faint, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(92.dp))
                Text(value.orEmpty(), color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SubtitlesButton(item: VodItem, nav: Nav) {
    if (!OpenSubtitles.enabled) return
    val chosen = Store.subtitleChoices.containsKey(item.key)
    MobileAction(Icons.Rounded.ClosedCaption, "Subtitles", active = chosen) { nav.push(Route.Subtitles(item)) }
}

@Composable
internal fun MobileMovieBody(
    movie: Movie,
    d: MovieDetail?,
    item: VodItem,
    entry: WatchEntry?,
    resumable: Boolean,
    watched: Boolean,
    fav: Boolean,
    similar: List<Movie>,
    nav: Nav,
) {
    val ctx = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { DetailArt(d?.backdrop ?: movie.backdrop ?: d?.poster ?: movie.poster, nav) }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                TitleBlock(d?.logo, movie.name, maxHeight = 80)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    MetaRow(
                        rating = imdbRating(movie.name, movie.year, tv = false),
                        date = d?.year ?: movie.year,
                        genre = d?.genre ?: movie.genre,
                        extra = d?.duration,
                    )
                }
                Spacer(Modifier.height(16.dp))
                WideButton(if (resumable) "Resume" else "Play", Icons.Rounded.PlayArrow, primary = true) {
                    Playback.playVod(ctx, listOf(item), resume = true)
                }
                if (resumable && entry != null) {
                    Spacer(Modifier.height(8.dp))
                    ProgressLine(progressOf(entry.position, entry.duration) ?: 0f, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    WideButton("Play from start", Icons.Rounded.Replay, primary = false) {
                        Playback.playVod(ctx, listOf(item), resume = false)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MobileAction(if (fav) Icons.Rounded.Check else Icons.Rounded.Add, "My List", active = fav) {
                        Store.toggleFavorite(MediaKind.MOVIE, movie.id)
                    }
                    MobileAction(
                        if (watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                        "Watched",
                        active = watched,
                    ) { if (watched) Repo.markUnwatched(item) else Repo.markWatched(item) }
                    SubtitlesButton(item, nav)
                }
                Spacer(Modifier.height(14.dp))
                ExpandablePlot(d?.plot ?: movie.plot, lines = 4)
                Spacer(Modifier.height(14.dp))
                Facts(
                    listOf(
                        "Released" to (prettyDate(d?.released) ?: d?.year ?: movie.year),
                        "Genres" to (d?.genre ?: movie.genre),
                        "Director" to d?.director,
                        "Cast" to (d?.cast ?: d?.people?.take(4)?.joinToString(", ") { it.name }?.ifEmpty { null }),
                    )
                )
            }
        }
        item { CastRow(d?.people.orEmpty()) }
        item {
            RowSection("More like this", similar) { m ->
                PosterCard(m.name, m.poster, onClick = { nav.push(Route.MovieInfo(m)) }, width = 112.dp, subtitle = posterMeta(m.year, imdbRating(m.name, m.year, tv = false)), tv = false)
            }
        }
    }
}

@Composable
internal fun MobileSeriesBody(
    series: Series,
    d: SeriesDetail?,
    error: String?,
    seasonNumbers: List<Int>,
    season: Int,
    onSeason: (Int) -> Unit,
    episodes: List<Episode>,
    resumeTarget: Pair<List<Episode>, Int>?,
    fav: Boolean,
    similar: List<Series>,
    nav: Nav,
) {
    val ctx = LocalContext.current
    val watch = Store.watch
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { DetailArt(d?.backdrop ?: series.backdrop ?: d?.poster ?: series.cover, nav) }
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                TitleBlock(d?.logo, series.name, maxHeight = 80)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    MetaRow(
                        rating = imdbRating(series.name, series.year, tv = true),
                        date = d?.year ?: series.year,
                        genre = d?.genre ?: series.genre,
                        extra = if (seasonNumbers.isNotEmpty()) "${seasonNumbers.size} season${if (seasonNumbers.size == 1) "" else "s"}" else null,
                    )
                }
                Spacer(Modifier.height(16.dp))
                if (resumeTarget != null) {
                    val ep = resumeTarget.first[resumeTarget.second]
                    val started = Store.isResumable(watch[Store.key(MediaKind.EPISODE, ep.id)])
                    WideButton("${if (started) "Resume" else "Play"} S${ep.season} E${ep.episode}", Icons.Rounded.PlayArrow, primary = true) {
                        Playback.playVod(ctx, resumeTarget.first.map { Playback.episodeItem(series, it, d?.tmdbId) }, resumeTarget.second)
                    }
                } else if (d == null && error == null) {
                    Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                    }
                }
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Palette.Danger)
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MobileAction(if (fav) Icons.Rounded.Check else Icons.Rounded.Add, "My List", active = fav) {
                        Store.toggleFavorite(MediaKind.SERIES, series.id)
                    }
                    if (resumeTarget != null) {
                        SubtitlesButton(Playback.episodeItem(series, resumeTarget.first[resumeTarget.second], d?.tmdbId), nav)
                    }
                }
                Spacer(Modifier.height(14.dp))
                ExpandablePlot(d?.plot ?: series.plot, lines = 4)
                Spacer(Modifier.height(14.dp))
                Facts(
                    listOf(
                        "First aired" to (prettyDate(d?.released) ?: d?.year ?: series.year),
                        "Genres" to (d?.genre ?: series.genre),
                        "Cast" to (d?.cast ?: d?.people?.take(4)?.joinToString(", ") { it.name }?.ifEmpty { null }),
                    )
                )
            }
        }
        if (seasonNumbers.size > 1) {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(seasonNumbers) { n ->
                        Chip(if (n == 0) "Specials" else "Season $n", selected = n == season, onClick = { onSeason(n) })
                    }
                }
            }
        } else {
            item { Spacer(Modifier.height(14.dp)) }
        }
        itemsIndexed(episodes) { i, ep ->
            val w = watch[Store.key(MediaKind.EPISODE, ep.id)]
            MobileEpisodeRow(series, ep, w?.let { progressOf(it.position, it.duration) }, Store.isWatched(w)) {
                Playback.playVod(ctx, episodes.map { Playback.episodeItem(series, it, d?.tmdbId) }, i)
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
        item { CastRow(d?.people.orEmpty()) }
        item {
            RowSection("More like this", similar) { s ->
                PosterCard(s.name, s.cover, onClick = { nav.push(Route.SeriesInfo(s)) }, width = 112.dp, subtitle = posterMeta(s.year, imdbRating(s.name, s.year, tv = true)), tv = true)
            }
        }
    }
}

@Composable
private fun MobileEpisodeRow(series: Series, ep: Episode, progress: Float?, watched: Boolean, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
        focusScale = 1f,
        shape = RoundedCornerShape(12.dp),
        background = Color.Transparent,
        focusedBackground = Palette.Raised,
        showRing = false,
    ) {
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(136.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
                    Img(ep.image ?: series.cover, ep.title, Modifier.fillMaxSize())
                    Box(
                        Modifier.align(Alignment.Center).size(34.dp).background(Color(0x99000000), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    if (progress != null && !watched) {
                        ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(5.dp))
                    }
                    if (watched) {
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).background(Palette.Accent, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Check, "Watched", tint = Palette.OnAccent, modifier = Modifier.size(13.dp))
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${ep.episode}. ${ep.title}",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (ep.durationSec > 0) {
                        Text("${ep.durationSec / 60} min", color = Palette.Faint, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (!ep.plot.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(ep.plot, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ------------------------------------------------------------------ updates

/**
 * Frosted banner that slides down from the top when an update is out: what's new, Install and
 * Later. Later shrinks it to a slim bar that stays at the top until the update is installed.
 */
@Composable
private fun MobileUpdateBanner() {
    val r = Updater.available
    androidx.compose.animation.AnimatedVisibility(
        visible = r != null,
        enter = androidx.compose.animation.slideInVertically { -it } + androidx.compose.animation.fadeIn(),
    ) {
        val rel = r ?: return@AnimatedVisibility
        val ctx = LocalContext.current
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val p = Updater.progress
        fun install() {
            scope.launch { Updater.install(ctx, rel) }
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 4.dp)
                .glass(RoundedCornerShape(18.dp), strong = true)
                .animateContentSize(tween(250, easing = FastOutSlowInEasing))
                .padding(horizontal = 14.dp, vertical = if (Updater.dismissed) 8.dp else 14.dp)
        ) {
            if (Updater.dismissed) {
                // Slim bar after Later.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.SystemUpdate, null, tint = Palette.Text, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (p != null) "Downloading ${rel.name}… ${(p * 100).toInt()}%" else "${rel.name} is ready",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "Details",
                        color = Palette.Muted,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Updater.dismissed = false }.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                    PillButton("Install", { install() }, primary = true)
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.SystemUpdate, null, tint = Palette.Text, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Update available", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${rel.name}  ·  you have ${com.tiptv.app.BuildConfig.VERSION_NAME}",
                            color = Palette.Muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                val notes = releaseNotes(rel)
                if (notes.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.Text,
                        modifier = Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState()),
                    )
                }
                if (p != null) {
                    Spacer(Modifier.height(10.dp))
                    ProgressLine(p, Modifier.fillMaxWidth())
                    Text("Downloading… ${(p * 100).toInt()}%", color = Palette.Muted, style = MaterialTheme.typography.labelSmall)
                }
                Updater.message?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(if (p != null) "Downloading…" else "Install", { install() }, icon = Icons.Rounded.SystemUpdate, primary = true)
                    PillButton("Later", { Updater.dismissed = true })
                }
            }
        }
    }
}
