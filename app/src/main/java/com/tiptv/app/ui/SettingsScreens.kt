package com.tiptv.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiptv.app.BuildConfig
import com.tiptv.app.Updater
import com.tiptv.app.data.Cloud
import com.tiptv.app.data.CloudSync
import com.tiptv.app.data.Imdb
import com.tiptv.app.data.JellyfinApi
import com.tiptv.app.data.LocalFiles
import com.tiptv.app.data.OpenSubtitles
import com.tiptv.app.data.PlexApi
import com.tiptv.app.data.PlexServer
import com.tiptv.app.data.Playlist
import com.tiptv.app.data.PlaylistType
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import com.tiptv.app.data.Tmdb
import com.tiptv.app.data.XtreamApi
import com.tiptv.app.data.normalizeServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URI
import java.util.Locale
import java.util.UUID

@Composable
fun SettingsScreen(nav: Nav) {
    val lib = Repo.library
    var ua by remember { mutableStateOf(Store.userAgent) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Gutter, vertical = if (MobileApp) 16.dp else 32.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }

        item { SettingsLabel("Sources") }
        items(Store.playlists, key = { it.id }) { p -> SourceRow(p, active = p.id == Store.active?.id, nav = nav) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                PillButton("Add source", { nav.push(Route.AddPlaylist) }, icon = Icons.Rounded.Add, primary = true)
                PillButton("Reload current", { Repo.reload() }, icon = Icons.Rounded.Refresh)
            }
        }

        item { DriveSettings() }

        item { SettingsLabel("Playback") }
        item {
            SettingBlock("Live stream format", "Applies to Xtream sources. Try HLS if channels stutter or won't start.") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Chip("MPEG-TS", Store.liveFormat == "ts", onClick = {
                        if (Store.liveFormat != "ts") {
                            Store.updateLiveFormat("ts")
                            if (Store.active?.type == PlaylistType.XTREAM) Repo.reload()
                        }
                    })
                    Chip("HLS (m3u8)", Store.liveFormat == "m3u8", onClick = {
                        if (Store.liveFormat != "m3u8") {
                            Store.updateLiveFormat("m3u8")
                            if (Store.active?.type == PlaylistType.XTREAM) Repo.reload()
                        }
                    })
                }
            }
        }
        item {
            SettingBlock("User agent", "Some providers only accept particular players. Leave as is unless told otherwise.") {
                FieldRow(field = {
                    Field("User agent", ua, { ua = it }, Modifier.widthIn(max = 460.dp))
                }) {
                    PillButton("Save", { Store.updateUserAgent(ua) }, icon = Icons.Rounded.Check)
                }
            }
        }

        item { SettingsLabel("Add-ons") }
        item { TmdbAddon() }
        item { TvdbAddon() }
        item { ImdbAddon() }
        item { ProgressSyncAddon() }
        item { SubtitleSettings() }
        item { OpenSubtitlesAddon() }
        item { StremioAddonsBlock() }

        item { SettingsLabel("Devices") }
        item { CloudSyncSettings() }

        item { SettingsLabel("Data") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ConfirmButton("Clear watch history", { Store.clearWatch() })
                ConfirmButton("Clear favorites", { Store.clearFavorites() })
            }
        }

        item { SettingsLabel("About") }
        item {
            Column {
                Text("Slate ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                if (lib != null) {
                    Text(
                        "${lib.channels.size} channels · ${lib.movies.size} movies · ${lib.series.size} series",
                        color = Palette.Muted,
                    )
                }
                if (Repo.epgStatus.isNotEmpty()) Text(Repo.epgStatus, color = Palette.Muted)
            }
        }
        item { UpdateCheck() }
    }
}

@Composable
private fun SettingsLabel(text: String) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        color = Palette.Accent,
        modifier = Modifier.padding(top = 18.dp),
    )
}

@Composable
private fun SettingBlock(title: String, help: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().frosted(RoundedCornerShape(14.dp)).padding(18.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(help, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun AddonStatus(on: Boolean, text: String = if (on) "ON" else "OFF") {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = if (on) Palette.Accent else Palette.Faint,
        modifier = Modifier.padding(bottom = 10.dp),
    )
}

@Composable
private fun TmdbAddon() {
    var key by remember { mutableStateOf(Store.tmdbKey) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    SettingBlock(
        "Artwork & descriptions · TMDB",
        "Fills in missing posters, backdrops, episode thumbnails, plots, cast and ratings from The Movie Database. " +
            "Get a free API key at themoviedb.org → Settings → API, then enter it here.",
    ) {
        AddonStatus(Store.tmdbKey.isNotBlank())
        FieldRow(field = {
            Field("TMDB API key or read access token", key, { key = it }, Modifier.widthIn(max = 460.dp))
        }) {
            PillButton(if (busy) "Checking…" else "Save", {
                if (busy) return@PillButton
                if (key.isBlank()) {
                    Store.updateTmdbKey("")
                    Repo.clearDetailCache()
                    message = "TMDB add-on turned off" to true
                    return@PillButton
                }
                busy = true
                scope.launch {
                    try {
                        Tmdb.verify(key)
                        Store.updateTmdbKey(key)
                        Repo.clearDetailCache()
                        message = "Saved. Missing artwork fills in as you browse." to true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        message = "TMDB didn't accept this key (${e.message ?: "error"})" to false
                    } finally {
                        busy = false
                    }
                }
            }, icon = Icons.Rounded.Check)
            if (Store.tmdbKey.isNotBlank()) {
                ConfirmButton("Turn off", {
                    key = ""
                    Store.updateTmdbKey("")
                    Repo.clearDetailCache()
                    message = null
                })
            }
        }
        message?.let { (text, ok) ->
            Spacer(Modifier.height(8.dp))
            Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ProgressSyncAddon() {
    SettingBlock(
        "Watch progress sync · Plex & Jellyfin",
        "Shares resume points and watched status with your Plex or Jellyfin server, so you can stop on the TV " +
            "and carry on in another app. IPTV progress is always kept on this TV.",
    ) {
        AddonStatus(Store.syncProgress)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip("On", Store.syncProgress, onClick = {
                if (!Store.syncProgress) {
                    Store.updateSyncProgress(true)
                    val t = Store.active?.type
                    if (t == PlaylistType.PLEX || t == PlaylistType.JELLYFIN) Repo.reload()
                }
            })
            Chip("Off", !Store.syncProgress, onClick = { Store.updateSyncProgress(false) })
        }
    }
}

@Composable
private fun SubtitleSettings() {
    var lang by remember { mutableStateOf(Store.subLang) }
    SettingBlock(
        "Subtitles",
        "Embedded subtitles and subtitle files on Plex / Jellyfin are always available in the player: press ▼ (or the CC key). " +
            "Turn on to show them automatically in your language.",
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Show automatically", color = Palette.Muted, modifier = Modifier.width(170.dp))
            Chip("On", Store.subtitlesOn, onClick = { Store.updateSubtitles(on = true) })
            Chip("Off", !Store.subtitlesOn, onClick = { Store.updateSubtitles(on = false) })
        }
        Spacer(Modifier.height(12.dp))
        FieldRow(field = {
            Field("Language code (en, fr, es, ar, sw…)", lang, { lang = it.take(3) }, Modifier.widthIn(max = 340.dp))
        }) {
            PillButton("Save", { Store.updateSubtitles(lang = lang) }, icon = Icons.Rounded.Check)
            Text(Locale(Store.subLang).getDisplayLanguage(Locale.getDefault()), color = Palette.Muted)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Text size", color = Palette.Muted, modifier = Modifier.width(170.dp))
            listOf("Small", "Normal", "Large", "Extra large").forEachIndexed { i, label ->
                Chip(label, Store.subSize == i, onClick = { Store.updateSubtitles(size = i) })
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Style", color = Palette.Muted, modifier = Modifier.width(170.dp))
            listOf("outline" to "Outline", "shadow" to "Shadow", "box" to "Dark box").forEach { (value, label) ->
                Chip(label, Store.subStyle == value, onClick = { Store.updateSubtitles(style = value) })
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Auto-sync", color = Palette.Muted, modifier = Modifier.width(170.dp))
            Chip("On", Store.autoSyncSubs, onClick = { Store.updateAutoSyncSubs(true) })
            Chip("Off", !Store.autoSyncSubs, onClick = { Store.updateAutoSyncSubs(false) })
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Lines up downloaded subtitles (OpenSubtitles, Plex, Jellyfin) with the dialogue after a few minutes of playback. " +
                "While on, movie audio is decoded by the app, so Dolby / DTS isn't passed through to a soundbar or receiver. " +
                "You can always adjust timing by hand from the subtitle menu.",
            color = Palette.Faint,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun OpenSubtitlesAddon() {
    var key by remember { mutableStateOf(Store.osApiKey) }
    var user by remember { mutableStateOf(Store.osUser) }
    var pass by remember { mutableStateOf(Store.osPassword) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    SettingBlock(
        "Subtitle downloads · OpenSubtitles",
        "Finds subtitles for movies and episodes that have none. Create a free account at opensubtitles.com, " +
            "then add an API consumer in your profile to get an API key. Signing in is optional and allows more downloads per day.",
    ) {
        AddonStatus(Store.osApiKey.isNotBlank())
        Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("OpenSubtitles API key", key, { key = it })
            Field("Username (optional)", user, { user = it })
            Field("Password (optional)", pass, { pass = it }, password = true)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PillButton(if (busy) "Checking…" else "Save", {
                if (busy) return@PillButton
                if (key.isBlank()) {
                    Store.updateOpenSubtitles("", "", "")
                    OpenSubtitles.reset()
                    user = ""
                    pass = ""
                    message = "OpenSubtitles add-on turned off" to true
                    return@PillButton
                }
                busy = true
                scope.launch {
                    try {
                        OpenSubtitles.verify(key, user, pass)
                        Store.updateOpenSubtitles(key, user, pass)
                        message = (if (user.isBlank()) "Saved." else "Saved and signed in.") to true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        message = "OpenSubtitles said no (${e.message ?: "error"}). Check the key and login." to false
                    } finally {
                        busy = false
                    }
                }
            }, icon = Icons.Rounded.Check)
            Text("Fetch automatically when missing", color = Palette.Muted)
            Chip("On", Store.osAuto, onClick = { Store.updateOsAuto(true) })
            Chip("Off", !Store.osAuto, onClick = { Store.updateOsAuto(false) })
        }
        message?.let { (text, ok) ->
            Spacer(Modifier.height(8.dp))
            Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Automatic downloads only happen while “Show automatically” is on. To pick a file yourself, use the Subtitles button on a movie or show.",
            color = Palette.Faint,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private fun hostOf(url: String): String =
    runCatching { URI(normalizeServer(url)).host }.getOrNull() ?: url

@Composable
private fun SourceRow(p: Playlist, active: Boolean, nav: Nav) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (active) Palette.AccentSoft else Palette.Panel, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, style = MaterialTheme.typography.titleMedium)
                if (active) {
                    Spacer(Modifier.width(10.dp))
                    Text("ACTIVE", style = MaterialTheme.typography.labelMedium, color = Palette.Accent)
                }
            }
            Text("${p.type.label} · ${hostOf(p.url)}", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!active) {
                PillButton("Use", {
                    Store.setActive(p.id)
                    Repo.reload()
                }, icon = Icons.Rounded.Check)
            }
            PillButton("Edit", { nav.push(Route.EditPlaylist(p)) }, icon = Icons.Rounded.Edit)
            ConfirmButton("Delete", {
                Store.deletePlaylist(p.id)
                if (active) Repo.reload()
            }, icon = Icons.Rounded.Delete)
        }
    }
}

/** Add / edit a source. Also the first-run onboarding screen. */
@Composable
fun PlaylistEditor(existing: Playlist?, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    var type by remember { mutableStateOf(existing?.type ?: PlaylistType.XTREAM) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var url by remember { mutableStateOf(existing?.url ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember { mutableStateOf(existing?.password ?: "") }
    var epg by remember { mutableStateOf(existing?.epgUrl ?: "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // Plex link flow
    var plexCode by remember { mutableStateOf<String?>(null) }
    var plexStatus by remember { mutableStateOf<String?>(null) }
    var plexServers by remember { mutableStateOf<List<PlexServer>>(emptyList()) }
    var plexJob by remember { mutableStateOf<Job?>(null) }

    val scope = rememberCoroutineScope()
    if (onCancel != null) BackHandler(onBack = onCancel)
    DisposableEffect(Unit) { onDispose { plexJob?.cancel() } }

    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        runCatching { firstFocus.requestFocus() }
    }

    fun save(overrideUrl: String? = null, overrideToken: String? = null, overrideName: String? = null) {
        if (busy) return
        val rawUrl = (overrideUrl ?: url).trim()
        if (rawUrl.isEmpty() && type != PlaylistType.LOCAL) {
            error = if (type == PlaylistType.PLEX) "Link your Plex account or enter a server URL" else "Enter a URL"
            return
        }
        val token = (overrideToken ?: password).trim()
        val fallbackName = when (type) {
            PlaylistType.M3U -> "My playlist"
            PlaylistType.LOCAL -> "My files"
            else -> hostOf(rawUrl)
        }
        val p = Playlist(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = (overrideName ?: name).trim().ifEmpty { fallbackName },
            type = type,
            url = if (type == PlaylistType.M3U || type == PlaylistType.LOCAL) rawUrl else normalizeServer(rawUrl),
            username = username.trim(),
            password = token,
            epgUrl = epg.trim(),
        )
        when (type) {
            PlaylistType.XTREAM, PlaylistType.JELLYFIN ->
                if (p.username.isEmpty()) {
                    error = "Enter your username"
                    return
                }
            PlaylistType.PLEX ->
                if (p.password.isEmpty()) {
                    error = "Link your Plex account or enter a Plex token"
                    return
                }
            PlaylistType.M3U, PlaylistType.LOCAL -> Unit
        }
        if (type == PlaylistType.LOCAL && !LocalFiles.hasPermission()) {
            error = "Allow Slate to read your videos first"
            return
        }
        if (type == PlaylistType.XTREAM && p.password.isEmpty()) {
            error = "Enter your password"
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                when (p.type) {
                    PlaylistType.XTREAM -> XtreamApi(p).authenticate()
                    PlaylistType.JELLYFIN -> JellyfinApi(p).authenticate()
                    PlaylistType.PLEX -> PlexApi(p).authenticate()
                    PlaylistType.M3U, PlaylistType.LOCAL -> Unit
                }
                Store.savePlaylist(p)
                Store.setActive(p.id)
                Repo.reload()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Couldn't connect"
            } finally {
                busy = false
            }
        }
    }

    fun usePlexServer(server: PlexServer) {
        plexStatus = "Connecting to ${server.name}…"
        scope.launch {
            val uri = PlexApi.reachableUri(server)
            if (uri == null) {
                plexStatus = "Couldn't reach ${server.name}. Is it running and on the same network?"
                return@launch
            }
            url = uri
            password = server.token
            username = server.name
            if (name.isBlank()) name = server.name
            plexStatus = null
            save(overrideUrl = uri, overrideToken = server.token, overrideName = name.ifBlank { server.name })
        }
    }

    fun startPlexLink() {
        plexJob?.cancel()
        error = null
        plexServers = emptyList()
        plexStatus = "Requesting a code…"
        plexJob = scope.launch {
            try {
                val (pinId, code) = PlexApi.createPin()
                plexCode = code
                plexStatus = "Waiting for you to approve…"
                var token: String? = null
                val deadline = System.currentTimeMillis() + 10 * 60_000L
                while (token == null && System.currentTimeMillis() < deadline) {
                    delay(2500)
                    token = try {
                        PlexApi.checkPin(pinId)
                    } catch (e: com.tiptv.app.data.HttpException) {
                        // 4xx (other than "slow down") means the PIN is gone or rejected: stop polling.
                        if (e.code in 400..499 && e.code != 429) {
                            plexStatus = "Plex rejected the link code (HTTP ${e.code}). Try again."
                            plexCode = null
                            return@launch
                        }
                        null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null // network hiccup: keep waiting
                    }
                }
                if (token == null) {
                    plexStatus = "The code expired. Try again."
                    plexCode = null
                    return@launch
                }
                plexCode = null
                plexStatus = "Finding your servers…"
                val servers = PlexApi.servers(token)
                when {
                    servers.isEmpty() -> plexStatus = "No Plex Media Servers found on this account."
                    servers.size == 1 -> usePlexServer(servers[0])
                    else -> {
                        plexServers = servers
                        plexStatus = "Choose a server"
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                plexStatus = "Plex sign-in failed: ${e.message ?: "unknown error"}"
            }
        }
    }

    Row(Modifier.fillMaxSize().background(Palette.Bg)) {
        // Branding panel (TV only; phones are too narrow for a side panel)
        if (!MobileApp) Column(
            Modifier.width(300.dp).fillMaxHeight().background(Palette.Panel).padding(36.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Wordmark(44.sp)
            Spacer(Modifier.height(16.dp))
            Text("Live TV, movies and series from your IPTV provider, Plex or Jellyfin.", color = Palette.Muted)
            Spacer(Modifier.height(24.dp))
            Text(
                when (type) {
                    PlaylistType.XTREAM -> "Use the server address, username and password your provider gave you."
                    PlaylistType.M3U -> "Paste the M3U link from your provider. A TV guide (XMLTV) link is optional."
                    PlaylistType.JELLYFIN -> "Enter your Jellyfin server address, e.g. http://192.168.1.20:8096, and your Jellyfin login."
                    PlaylistType.PLEX -> "Choose “Link with plex.tv”, then enter the code at plex.tv/link on your phone or computer."
                    PlaylistType.LOCAL -> "Plug your SSD or USB drive into the TV, allow access, then pick the drive. Name files like “Movie Title (2019).mkv” and “Show Name S01E02.mkv”."
                },
                color = Palette.Faint,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        // Form
        Column(
            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(horizontal = if (MobileApp) 20.dp else 48.dp, vertical = if (MobileApp) 24.dp else 36.dp)
        ) {
            if (MobileApp) {
                Wordmark(32.sp)
                Spacer(Modifier.height(20.dp))
            }
            Text(if (existing == null) "Add a source" else "Edit source", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaylistType.entries.forEachIndexed { i, t ->
                    Chip(
                        t.label,
                        selected = type == t,
                        onClick = {
                            type = t
                            error = null
                        },
                        modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                    )
                }
            }
            Spacer(Modifier.height(20.dp))

            Column(Modifier.widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("Name (optional)", name, { name = it })
                when (type) {
                    PlaylistType.XTREAM -> {
                        Field("Server URL  (http://host:port)", url, { url = it }, keyboardType = KeyboardType.Uri)
                        Field("Username", username, { username = it })
                        Field("Password", password, { password = it }, password = true)
                        Field("TV guide URL (optional)", epg, { epg = it }, keyboardType = KeyboardType.Uri)
                    }
                    PlaylistType.M3U -> {
                        Field("M3U playlist URL", url, { url = it }, keyboardType = KeyboardType.Uri)
                        Field("TV guide / XMLTV URL (optional)", epg, { epg = it }, keyboardType = KeyboardType.Uri)
                    }
                    PlaylistType.JELLYFIN -> {
                        Field("Server URL  (http://192.168.x.x:8096)", url, { url = it }, keyboardType = KeyboardType.Uri)
                        Field("Username", username, { username = it })
                        Field("Password", password, { password = it }, password = true)
                    }
                    PlaylistType.PLEX -> {
                        PlexLinkBox(
                            code = plexCode,
                            status = plexStatus,
                            servers = plexServers,
                            onLink = { startPlexLink() },
                            onPick = { usePlexServer(it) },
                        )
                        Text("Or enter a server manually", color = Palette.Muted, style = MaterialTheme.typography.labelLarge)
                        Field("Server URL  (http://192.168.x.x:32400)", url, { url = it }, keyboardType = KeyboardType.Uri)
                        Field("Plex token", password, { password = it }, password = true)
                    }
                    PlaylistType.LOCAL -> LocalFilesBox(selected = url, onSelect = { url = it })
                }
            }

            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = Palette.Danger)
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton(if (busy) "Connecting…" else "Save & load", { save() }, icon = Icons.Rounded.Check, primary = true)
                if (onCancel != null) PillButton("Cancel", onCancel)
                if (busy) CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.dp, modifier = Modifier.width(24.dp).height(24.dp))
            }
        }
    }
}

@Composable
private fun PlexLinkBox(
    code: String?,
    status: String?,
    servers: List<PlexServer>,
    onLink: () -> Unit,
    onPick: (PlexServer) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().frosted(RoundedCornerShape(14.dp)).padding(18.dp)
    ) {
        if (code != null) {
            Text("Go to", color = Palette.Muted)
            Text("plex.tv/link", style = MaterialTheme.typography.titleLarge, color = Palette.Accent)
            Spacer(Modifier.height(8.dp))
            Text("and enter this code:", color = Palette.Muted)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.background(Palette.Card, RoundedCornerShape(10.dp)).padding(horizontal = 22.dp, vertical = 10.dp)) {
                Text(code, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = 8.sp)
            }
            Spacer(Modifier.height(10.dp))
        } else {
            PillButton("Link with plex.tv", onLink, icon = Icons.Rounded.Link, primary = true)
        }
        if (status != null) {
            Spacer(Modifier.height(8.dp))
            Text(status, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        if (servers.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                servers.take(5).forEach { s -> Chip(s.name, selected = false, onClick = { onPick(s) }) }
            }
        }
    }
}

@Composable
private fun CloudSyncSettings() {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var shownCode by remember { mutableStateOf<String?>(null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var working by remember { mutableStateOf(false) }
    val now by rememberNow()

    fun run(block: suspend () -> String) {
        if (working) return
        working = true
        scope.launch {
            try {
                message = block() to true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = (e.message ?: "Something went wrong") to false
            } finally {
                working = false
            }
        }
    }

    SettingBlock(
        "Sync devices",
        "Keeps sources, favorites, settings, subtitle choices and watch progress the same on your TV, phone and tablet. " +
            "Everything is encrypted on the device before it's uploaded to your Firebase project.",
    ) {
        if (!Cloud.configured) {
            AddonStatus(false, "NOT SET UP")
            Text(
                "This build has no Firebase project connected. See \"Cloud sync\" in the README to set one up.",
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            return@SettingBlock
        }
        // ---- Slate account: sign in on every device with the same email and password.
        if (CloudSync.account != null) {
            AddonStatus(true, "SIGNED IN")
            Text("Signed in as ${CloudSync.account}", style = MaterialTheme.typography.titleMedium)
            val status = when {
                CloudSync.busy -> "Syncing…"
                CloudSync.error != null -> "Last sync failed: ${CloudSync.error}"
                CloudSync.lastSync > 0 -> "Last synced ${ago(now - CloudSync.lastSync)}"
                else -> "Not synced yet"
            }
            Text(status, color = if (CloudSync.error != null) Palette.Danger else Palette.Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Sync now", { run { CloudSync.syncNow(throwErrors = true); "Synced." } }, icon = Icons.Rounded.Sync)
                ConfirmButton("Sign out", {
                    scope.launch { CloudSync.signOut() }
                    message = null
                })
            }
            // Changing the password keeps everything: the data belongs to the account, not the password.
            Spacer(Modifier.height(14.dp))
            FieldRow(field = {
                Field("New password (8+ characters)", password, { password = it }, Modifier.widthIn(max = 300.dp), password = true)
            }) {
                PillButton("Change password", {
                    run {
                        CloudSync.changePassword(password)
                        password = ""
                        "Password changed. Use the new one when signing in on other devices; nothing else changes."
                    }
                })
            }
            message?.let { (text, ok) ->
                Spacer(Modifier.height(8.dp))
                Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
            }
            return@SettingBlock
        }

        Text(
            if (CloudSync.groupId == null) "Sign in with a Slate account on each of your devices (TV, phone, tablet) to sync them."
            else "This device syncs with a pairing code. Sign in or create an account to use email and password instead.",
            color = Palette.Muted,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(10.dp))
        Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("Email", email, { email = it.trim() }, keyboardType = KeyboardType.Email)
            Field("Password (8+ characters)", password, { password = it }, password = true)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(if (working) "Working…" else "Sign in", {
                run {
                    CloudSync.signIn(email, password)
                    password = ""
                    "Signed in. This device now has your account's sources, settings and progress."
                }
            }, icon = Icons.Rounded.Link, primary = true)
            PillButton("Create account", {
                run {
                    CloudSync.createAccount(email, password)
                    password = ""
                    "Account created. Sign in with it on your other devices."
                }
            }, icon = Icons.Rounded.CloudUpload)
            PillButton("Forgot password", {
                run {
                    CloudSync.resetPassword(email)
                    "Check your email for a link to choose a new password."
                }
            })
        }
        message?.let { (text, ok) ->
            Spacer(Modifier.height(8.dp))
            Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(22.dp))
        Text("NO ACCOUNT: PAIRING CODES", style = MaterialTheme.typography.labelMedium, color = Palette.Faint)
        Spacer(Modifier.height(10.dp))

        if (CloudSync.groupId == null) {
            AddonStatus(false)
            PillButton(
                if (working) "Working…" else "Start syncing from this device",
                { run { CloudSync.createGroup(); "Sync is on. Use \"Show pairing code\" to add your other devices." } },
                icon = Icons.Rounded.CloudUpload,
                primary = true,
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "Already syncing on another device? Show a pairing code there and enter it here:",
                color = Palette.Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            FieldRow(field = {
                Field("Pairing code", code, { code = it.take(9) }, Modifier.widthIn(max = 240.dp))
            }) {
                PillButton(if (working) "Joining…" else "Join", {
                    run {
                        CloudSync.join(code)
                        code = ""
                        "Joined. This device now has your synced sources and settings."
                    }
                }, icon = Icons.Rounded.Link)
            }
        } else {
            AddonStatus(true)
            val status = when {
                CloudSync.busy -> "Syncing…"
                CloudSync.error != null -> "Last sync failed: ${CloudSync.error}"
                CloudSync.lastSync > 0 -> "Last synced ${ago(now - CloudSync.lastSync)}"
                else -> "Not synced yet"
            }
            Text(status, color = if (CloudSync.error != null) Palette.Danger else Palette.Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Sync now", { run { CloudSync.syncNow(throwErrors = true); "Synced." } }, icon = Icons.Rounded.Sync)
                PillButton("Show pairing code", {
                    run {
                        shownCode = CloudSync.pairingCode()
                        "Enter this code on your other device within 10 minutes."
                    }
                }, icon = Icons.Rounded.Link)
                ConfirmButton("Stop syncing here", {
                    CloudSync.leave()
                    shownCode = null
                    message = null
                })
            }
            shownCode?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, style = MaterialTheme.typography.displaySmall, letterSpacing = 4.sp, color = Palette.Text)
            }
        }
    }
}

private fun ago(ms: Long): String = when {
    ms < 60_000 -> "just now"
    ms < 3_600_000 -> "${ms / 60_000} min ago"
    ms < 86_400_000 -> "${ms / 3_600_000} h ago"
    else -> "${ms / 86_400_000} days ago"
}

@Composable
private fun UpdateCheck() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val r = Updater.available
        if (r == null) {
            PillButton(if (checking) "Checking…" else "Check for updates", {
                if (checking) return@PillButton
                checking = true
                scope.launch {
                    status = try {
                        if (Updater.check() == null) "You have the newest version." else null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "Couldn't check: ${e.message ?: "error"}"
                    } finally {
                        checking = false
                    }
                }
            }, icon = Icons.Rounded.Refresh)
        } else {
            val p = Updater.progress
            PillButton(
                if (p != null) "Downloading… ${(p * 100).toInt()}%" else "Install ${r.name}",
                { scope.launch { Updater.install(ctx, r) } },
                icon = Icons.Rounded.Check,
                primary = true,
            )
        }
        (Updater.message ?: status)?.let { Text(it, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Videos on a plugged-in drive (USB SSD / flash drive), shown at the top of Movies and Series. */
@Composable
private fun DriveSettings() {
    var granted by remember { mutableStateOf(LocalFiles.hasPermission()) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) {
        granted = it
        if (it) Repo.refreshDrive()
    }
    SettingBlock(
        "Your drive",
        "Plug an SSD or USB drive into the TV and a tab with its name appears next to My List, holding its movies and shows. " +
            "It disappears when the drive is unplugged. Files named like \"Show Name S01E02\" go under TV shows; everything else under Movies.",
    ) {
        if (!granted) {
            AddonStatus(false)
            PillButton("Allow access to videos", { ask.launch(LocalFiles.permission) }, icon = Icons.Rounded.Check, primary = true)
            return@SettingBlock
        }
        AddonStatus(Store.driveInLibrary)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Show its tab", color = Palette.Muted, modifier = Modifier.width(190.dp))
            Chip("On", Store.driveInLibrary, onClick = {
                Store.updateDrive(show = true)
                Repo.refreshDrive()
            })
            Chip("Off", !Store.driveInLibrary, onClick = {
                Store.updateDrive(show = false)
                Repo.refreshDrive()
            })
        }
        if (Store.driveInLibrary) {
            Spacer(Modifier.height(12.dp))
            val drives = remember { LocalFiles.drives() }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Which drive", color = Palette.Muted, modifier = Modifier.width(190.dp))
                Chip("Any plugged-in drive", Store.driveRoot.isBlank(), onClick = {
                    Store.updateDrive(root = "")
                    Repo.refreshDrive()
                })
                drives.forEach { d ->
                    Chip(d.name, Store.driveRoot == d.path, onClick = {
                        Store.updateDrive(root = d.path)
                        Repo.refreshDrive()
                    })
                }
            }
            val found = Repo.library?.movieCategories?.firstOrNull { it.id == "local-drive-movies" } != null ||
                Repo.library?.seriesCategories?.firstOrNull { it.id == "local-drive-series" } != null
            Spacer(Modifier.height(8.dp))
            Text(
                if (found) "Drive videos are in Movies and Series." else "No drive videos found yet. A newly plugged-in drive can take a minute to be indexed.",
                color = Palette.Faint,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** "My files" source setup: permission to read videos, then which drive to use. */
@Composable
private fun LocalFilesBox(selected: String, onSelect: (String) -> Unit) {
    var granted by remember { mutableStateOf(LocalFiles.hasPermission()) }
    val ask = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted = it }
    if (!granted) {
        Text("Slate needs permission to see the videos on this TV and on plugged-in drives.", color = Palette.Muted)
        PillButton("Allow access to videos", { ask.launch(LocalFiles.permission) }, icon = Icons.Rounded.Check, primary = true)
        return
    }
    val drives = remember { LocalFiles.drives() }
    Text("Where are your videos?", color = Palette.Muted, style = MaterialTheme.typography.labelLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Chip("All drives", selected.isBlank(), onClick = { onSelect("") })
        drives.forEach { d -> Chip(d.name, selected == d.path, onClick = { onSelect(d.path) }) }
    }
}

/** IMDb ratings through OMDb: replaces provider ratings under posters and on detail pages. */
@Composable
private fun ImdbAddon() {
    var key by remember { mutableStateOf(Store.omdbKey) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingBlock(
        "IMDb ratings · OMDb",
        "Shows IMDb ratings under posters and on movie and series pages (your provider's own ratings are not used). " +
            "Get a free key at omdbapi.com → API Key (the free plan allows 1,000 new titles a day; each title is looked up once " +
            "and remembered). Works best with the TMDB add-on on, which matches titles exactly.",
    ) {
        AddonStatus(Store.omdbKey.isNotBlank())
        FieldRow(field = {
            Field("OMDb API key", key, { key = it }, Modifier.widthIn(max = 420.dp))
        }) {
            PillButton(if (busy) "Checking…" else "Save", {
                if (busy) return@PillButton
                if (key.isBlank()) {
                    Store.updateOmdbKey("")
                    message = "IMDb ratings turned off" to true
                    return@PillButton
                }
                busy = true
                scope.launch {
                    try {
                        Imdb.verify(key)
                        Store.updateOmdbKey(key)
                        message = "Saved. Ratings appear as you browse." to true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        message = "OMDb said no (${e.message ?: "error"}). Check the key; new keys must be activated from the email OMDb sends." to false
                    } finally {
                        busy = false
                    }
                }
            }, icon = Icons.Rounded.Check)
        }
        message?.let { (text, ok) ->
            Spacer(Modifier.height(8.dp))
            Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** TheTVDB: episode titles, plots and thumbnails for shows; fills gaps for films. */
@Composable
private fun TvdbAddon() {
    var key by remember { mutableStateOf(Store.tvdbKey) }
    var pin by remember { mutableStateOf(Store.tvdbPin) }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingBlock(
        "Episodes & artwork · TheTVDB",
        "The reference for TV episode listings: fills in episode titles, descriptions and thumbnails, and adds " +
            "posters, backgrounds and descriptions TMDB doesn't have. Works with or without TMDB. Get an API key at " +
            "thetvdb.com → Dashboard → API keys. Some keys also need your subscriber PIN. (TVDB has no user ratings; " +
            "ratings come from the IMDb add-on.)",
    ) {
        AddonStatus(Store.tvdbKey.isNotBlank())
        Column(Modifier.widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Field("TVDB API key", key, { key = it })
            Field("Subscriber PIN (only if your key needs one)", pin, { pin = it })
        }
        Spacer(Modifier.height(12.dp))
        PillButton(if (busy) "Checking…" else "Save", {
            if (busy) return@PillButton
            if (key.isBlank()) {
                Store.updateTvdb("", "")
                com.tiptv.app.data.Tvdb.reset()
                Repo.clearDetailCache()
                message = "TheTVDB turned off" to true
                return@PillButton
            }
            busy = true
            scope.launch {
                try {
                    com.tiptv.app.data.Tvdb.verify(key, pin)
                    Store.updateTvdb(key, pin)
                    com.tiptv.app.data.Tvdb.reset()
                    Repo.clearDetailCache()
                    message = "Saved. Episode details fill in as you open shows." to true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    message = "TheTVDB said no (${e.message ?: "error"}). Check the key, and the PIN if your key needs one." to false
                } finally {
                    busy = false
                }
            }
        }, icon = Icons.Rounded.Check)
        message?.let { (text, ok) ->
            Spacer(Modifier.height(8.dp))
            Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * A text field with its buttons: side by side on a TV; on a phone the buttons go underneath the
 * field so they're never pushed off the screen.
 */
@Composable
private fun FieldRow(field: @Composable () -> Unit, buttons: @Composable RowScope.() -> Unit) {
    if (MobileApp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            field()
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = buttons,
            )
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            field()
            buttons()
        }
    }
}

/** Stremio add-ons: install by address, list, remove. Synced with the account. */
@Composable
private fun StremioAddonsBlock() {
    var url by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val addons = com.tiptv.app.data.Stremio.addons
    SettingBlock(
        "Stremio add-ons",
        "Add-ons add catalogs to Home, results to Search, and sources to play. Paste an add-on's address " +
            "(the link ending in manifest.json). Add-ons that offer ordinary web links work; torrent and debrid add-ons aren't supported.",
    ) {
        AddonStatus(addons.isNotEmpty(), if (addons.isEmpty()) "OFF" else "${addons.size} INSTALLED")
        addons.forEach { a ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(
                            a.version?.let { "v$it" },
                            "${a.catalogs.size} catalog${if (a.catalogs.size == 1) "" else "s"}",
                            if (a.resources.containsKey("stream")) "sources" else null,
                            if (a.searchCatalogs.isNotEmpty()) "search" else null,
                        ).joinToString("  ·  "),
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                ConfirmButton("Remove", { com.tiptv.app.data.Stremio.remove(a.url) })
            }
        }
        FieldRow(field = {
            Field("Add-on address (…/manifest.json)", url, { url = it.trim() }, Modifier.widthIn(max = 460.dp), keyboardType = KeyboardType.Uri)
        }) {
            PillButton(if (busy) "Installing…" else "Install", {
                if (busy || url.isBlank()) return@PillButton
                busy = true
                scope.launch {
                    try {
                        val a = com.tiptv.app.data.Stremio.install(url)
                        url = ""
                        message = "Installed ${a.name}." to true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        message = (e.message ?: "Couldn't install") to false
                    } finally {
                        busy = false
                    }
                }
            }, icon = Icons.Rounded.Add)
        }
        message?.let { (text, ok) ->
            Spacer(Modifier.height(8.dp))
            Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
