package com.tiptv.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiptv.app.BuildConfig
import com.tiptv.app.data.Cloud
import com.tiptv.app.data.CloudSync
import com.tiptv.app.data.Imdb
import com.tiptv.app.data.JellyfinApi
import com.tiptv.app.data.OpenSubtitles
import com.tiptv.app.data.PlexApi
import com.tiptv.app.data.Playlist
import com.tiptv.app.data.PlaylistType
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import com.tiptv.app.data.Tmdb
import com.tiptv.app.data.Tvdb
import com.tiptv.app.data.XtreamApi
import com.tiptv.app.data.normalizeServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.net.URI
import java.util.UUID

/** Runs [block] once at a time, showing its result or error as a message. */
private class Action {
    var working by mutableStateOf(false)
    var message by mutableStateOf<Pair<String, Boolean>?>(null)
}

@Composable
private fun rememberAction(): Pair<Action, (suspend () -> String?) -> Unit> {
    val a = remember { Action() }
    val scope = rememberCoroutineScope()
    val run: (suspend () -> String?) -> Unit = { block ->
        if (!a.working) {
            a.working = true
            a.message = null
            scope.launch {
                try {
                    block()?.let { a.message = it to true }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    a.message = (e.message ?: "Something went wrong") to false
                } finally {
                    a.working = false
                }
            }
        }
    }
    return a to run
}

@Composable
private fun Message(a: Action) {
    a.message?.let { (text, ok) ->
        Spacer(Modifier.height(8.dp))
        Text(text, color = if (ok) Palette.Muted else Palette.Danger, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Label(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = Palette.Accent, modifier = Modifier.padding(top = 18.dp))
}

@Composable
private fun Block(title: String, help: String, status: Boolean? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().widthIn(max = 980.dp).frosted(RoundedCornerShape(14.dp)).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, fill = false))
            if (status != null) {
                Spacer(Modifier.width(12.dp))
                Text(if (status) "ON" else "OFF", style = MaterialTheme.typography.labelMedium, color = if (status) Palette.Accent else Palette.Faint)
            }
        }
        Text(help, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
fun SettingsScreen(nav: Nav) {
    val lib = Repo.library
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = Gutter, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineMedium) }

        item { Label("Account & sync") }
        item { AccountBlock() }

        item { Label("Sources") }
        items(Store.playlists, key = { it.id }) { p -> SourceRow(p, p.id == Store.active?.id, nav) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton("Add source", { nav.push(Route.AddSource) }, icon = Icons.Rounded.Add, primary = true)
                PillButton("Reload current", { Repo.reload() }, icon = Icons.Rounded.Refresh)
            }
        }
        item { DriveBlock() }

        item { Label("Add-ons") }
        item { TmdbBlock() }
        item { TvdbBlock() }
        item { ImdbBlock() }
        item { OpenSubtitlesBlock() }
        item { StremioBlock() }

        item { Label("Playback") }
        item { PlaybackBlock() }

        item { Label("Data") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ConfirmButton("Clear watch history", { Store.clearWatch() })
                ConfirmButton("Clear My List", { Store.clearFavorites() })
            }
        }

        item { Label("About") }
        item {
            Column {
                Text("Slate for Windows ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
                if (lib != null) Text("${lib.channels.size} channels · ${lib.movies.size} movies · ${lib.series.size} series", color = Palette.Muted)
                if (Repo.epgStatus.isNotEmpty()) Text(Repo.epgStatus, color = Palette.Muted)
                Spacer(Modifier.height(10.dp))
                val (a, act) = rememberAction()
                PillButton(if (a.working) "Checking…" else "Check for updates", {
                    act {
                        val r = DesktopUpdater.check()
                        DesktopUpdater.dismissed = false
                        if (r == null) "You have the newest version." else "${r.name} is available."
                    }
                }, icon = Icons.Rounded.SystemUpdate)
                Message(a)
            }
        }
    }
}

private fun hostOf(url: String): String = runCatching { URI(normalizeServer(url)).host }.getOrNull() ?: url

@Composable
private fun SourceRow(p: Playlist, active: Boolean, nav: Nav) {
    Row(
        Modifier.fillMaxWidth().widthIn(max = 980.dp).frosted(RoundedCornerShape(12.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name + if (active) "   ·   in use" else "", style = MaterialTheme.typography.titleMedium)
            Text(p.type.label + if (p.type != PlaylistType.LOCAL) "  ·  ${hostOf(p.url)}" else "", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!active) PillButton("Use", {
                Store.setActive(p.id)
                Repo.reload()
            }, icon = Icons.Rounded.Check)
            PillButton("Edit", { nav.push(Route.EditSource(p)) }, icon = Icons.Rounded.Edit)
            ConfirmButton("Delete", {
                val wasActive = active
                Store.deletePlaylist(p.id)
                if (wasActive) Repo.reload()
            }, icon = Icons.Rounded.Delete)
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
private fun AccountBlock() {
    if (!Cloud.configured) {
        Block("Slate account", "This build has no cloud sync project connected.") {}
        return
    }
    val (a, act) = rememberAction()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val now by rememberNow()
    Block(
        "Slate account",
        "One account for your TV, phone, tablet and PC: sources, settings, My List and watch progress follow you. Everything is encrypted before it's uploaded.",
        status = CloudSync.account != null,
    ) {
        if (CloudSync.account != null) {
            Text("Signed in as ${CloudSync.account}", style = MaterialTheme.typography.titleMedium)
            val status = when {
                CloudSync.busy -> "Syncing…"
                CloudSync.error != null -> "Last sync failed: ${CloudSync.error}"
                CloudSync.lastSync > 0 -> "Last synced ${ago(now - CloudSync.lastSync)}"
                else -> "Not synced yet"
            }
            Text(status, color = if (CloudSync.error != null) Palette.Danger else Palette.Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PillButton("Sync now", { act { CloudSync.syncNow(throwErrors = true); "Synced." } }, icon = Icons.Rounded.Sync)
                TextInput("New password (8+ characters)", password, { password = it }, Modifier.width(300.dp), password = true)
                PillButton("Change password", { act { CloudSync.changePassword(password); password = ""; "Password changed." } })
                ConfirmButton("Sign out", { act { CloudSync.signOut(); null } })
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextInput("Email", email, { email = it.trim() }, Modifier.width(280.dp), keyboardType = KeyboardType.Email)
                TextInput("Password", password, { password = it }, Modifier.width(240.dp), password = true)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (a.working) "Working…" else "Sign in", { act { CloudSync.signIn(email, password); password = ""; "Signed in." } }, icon = Icons.Rounded.Link, primary = true)
                PillButton("Create account", { act { CloudSync.createAccount(email, password); password = ""; "Account created." } }, icon = Icons.Rounded.CloudUpload)
                PillButton("Forgot password", { act { CloudSync.resetPassword(email); "Check your email for a reset link." } })
            }
        }
        Message(a)
    }
}

@Composable
private fun DriveBlock() {
    Block(
        "Your videos (folder or drive)",
        "Videos from a folder or drive get their own tab next to My List. On a USB drive, the tab appears when it's plugged in and disappears when it's removed. Name files like \"Movie Title (2019).mkv\" and \"Show Name S01E02.mkv\".",
        status = Store.driveInLibrary && Store.driveRoot.isNotBlank(),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Store.driveRoot.ifBlank { "No folder chosen" }, color = Palette.Muted, modifier = Modifier.weight(1f, fill = false))
            PillButton("Choose folder", {
                chooseFolder()?.let {
                    Store.updateDrive(show = true, root = it)
                    Repo.refreshDrive()
                }
            }, icon = Icons.Rounded.Folder)
            if (Store.driveRoot.isNotBlank()) {
                PillButton(if (Store.driveInLibrary) "Hide" else "Show", {
                    Store.updateDrive(show = !Store.driveInLibrary)
                    Repo.reload()
                })
            }
        }
    }
}

/** Windows folder picker. */
fun chooseFolder(): String? {
    val chooser = javax.swing.JFileChooser().apply {
        fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
        dialogTitle = "Choose a folder or drive"
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile?.absolutePath else null
}

/** A key field with Save / Turn off, verified before it's saved. */
@Composable
private fun KeyBlock(
    title: String,
    help: String,
    on: Boolean,
    label: String,
    initial: String,
    verify: suspend (String) -> Unit,
    save: (String) -> Unit,
) {
    var key by remember { mutableStateOf(initial) }
    val (a, act) = rememberAction()
    Block(title, help, status = on) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextInput(label, key, { key = it.trim() }, Modifier.width(460.dp))
            PillButton(if (a.working) "Checking…" else "Save", {
                act {
                    if (key.isBlank()) {
                        save("")
                        "Turned off."
                    } else {
                        verify(key)
                        save(key)
                        "Saved."
                    }
                }
            }, icon = Icons.Rounded.Check)
            if (on) ConfirmButton("Turn off", {
                key = ""
                save("")
            })
        }
        Message(a)
    }
}

@Composable
private fun TmdbBlock() = KeyBlock(
    "Artwork & descriptions · TMDB",
    "Posters, backdrops, title logos, plots, cast and trending lists from The Movie Database. Free key at themoviedb.org → Settings → API.",
    Tmdb.enabled, "TMDB API key or read access token", Store.tmdbKey,
    verify = { Tmdb.verify(it) },
    save = {
        Store.updateTmdbKey(it)
        Repo.clearDetailCache()
    },
)

@Composable
private fun ImdbBlock() = KeyBlock(
    "IMDb ratings · OMDb",
    "IMDb ratings under posters and on detail pages. Free key at omdbapi.com (activate it from the email).",
    Imdb.enabled, "OMDb API key", Store.omdbKey,
    verify = { Imdb.verify(it) },
    save = { Store.updateOmdbKey(it) },
)

@Composable
private fun TvdbBlock() {
    var key by remember { mutableStateOf(Store.tvdbKey) }
    var pin by remember { mutableStateOf(Store.tvdbPin) }
    val (a, act) = rememberAction()
    Block("Episodes & artwork · TheTVDB", "Episode titles, descriptions and thumbnails for shows. Key from thetvdb.com (some keys also need a subscriber PIN).", status = Tvdb.enabled) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextInput("TheTVDB API key", key, { key = it.trim() }, Modifier.width(360.dp))
            TextInput("PIN (optional)", pin, { pin = it.trim() }, Modifier.width(180.dp))
            PillButton(if (a.working) "Checking…" else "Save", {
                act {
                    if (key.isNotBlank()) Tvdb.verify(key, pin)
                    Store.updateTvdb(key, pin)
                    Repo.clearDetailCache()
                    if (key.isBlank()) "Turned off." else "Saved."
                }
            }, icon = Icons.Rounded.Check)
        }
        Message(a)
    }
}

@Composable
private fun OpenSubtitlesBlock() {
    var key by remember { mutableStateOf(Store.osApiKey) }
    var user by remember { mutableStateOf(Store.osUser) }
    var pass by remember { mutableStateOf(Store.osPassword) }
    val (a, act) = rememberAction()
    Block("Subtitle downloads · OpenSubtitles", "Your OpenSubtitles key (shared with your other devices). Signing in is optional and raises the daily download limit.", status = OpenSubtitles.enabled) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextInput("API key", key, { key = it.trim() }, Modifier.width(300.dp))
            TextInput("Username", user, { user = it.trim() }, Modifier.width(200.dp))
            TextInput("Password", pass, { pass = it }, Modifier.width(200.dp), password = true)
            PillButton(if (a.working) "Checking…" else "Save", {
                act {
                    if (key.isNotBlank()) OpenSubtitles.verify(key, user, pass)
                    Store.updateOpenSubtitles(key, user, pass)
                    if (key.isBlank()) "Turned off." else "Saved."
                }
            }, icon = Icons.Rounded.Check)
        }
        Message(a)
    }
}

@Composable
private fun PlaybackBlock() {
    var ua by remember { mutableStateOf(Store.userAgent) }
    Block("Streams", "Live stream format applies to Xtream sources. The user agent is sent to your provider; leave it unless told otherwise.") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("MPEG-TS", Store.liveFormat == "ts", {
                if (Store.liveFormat != "ts") {
                    Store.updateLiveFormat("ts")
                    if (Store.active?.type == PlaylistType.XTREAM) Repo.reload()
                }
            })
            Chip("HLS (m3u8)", Store.liveFormat == "m3u8", {
                if (Store.liveFormat != "m3u8") {
                    Store.updateLiveFormat("m3u8")
                    if (Store.active?.type == PlaylistType.XTREAM) Repo.reload()
                }
            })
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextInput("User agent", ua, { ua = it }, Modifier.width(460.dp))
            PillButton("Save", { Store.updateUserAgent(ua) }, icon = Icons.Rounded.Check)
        }
    }
}

// ------------------------------------------------------------------ source editor

@Composable
fun SourceEditor(existing: Playlist?, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    var type by remember { mutableStateOf(existing?.type ?: PlaylistType.XTREAM) }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var url by remember { mutableStateOf(existing?.url ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var password by remember { mutableStateOf(existing?.password ?: "") }
    var epg by remember { mutableStateOf(existing?.epgUrl ?: "") }
    val (a, act) = rememberAction()

    fun save() = act {
        val rawUrl = url.trim()
        if (rawUrl.isEmpty()) throw IllegalArgumentException(if (type == PlaylistType.LOCAL) "Choose a folder" else "Enter a URL")
        val p = Playlist(
            id = existing?.id ?: UUID.randomUUID().toString(),
            name = name.trim().ifEmpty {
                when (type) {
                    PlaylistType.M3U -> "My playlist"
                    PlaylistType.LOCAL -> "My files"
                    else -> hostOf(rawUrl)
                }
            },
            type = type,
            url = if (type == PlaylistType.M3U || type == PlaylistType.LOCAL) rawUrl else normalizeServer(rawUrl),
            username = username.trim(),
            password = password.trim(),
            epgUrl = epg.trim(),
        )
        when (type) {
            PlaylistType.XTREAM -> {
                if (p.username.isEmpty()) throw IllegalArgumentException("Enter your username")
                if (p.password.isEmpty()) throw IllegalArgumentException("Enter your password")
                XtreamApi(p).authenticate()
            }
            PlaylistType.JELLYFIN -> {
                if (p.username.isEmpty()) throw IllegalArgumentException("Enter your username")
                JellyfinApi(p).authenticate()
            }
            PlaylistType.PLEX -> {
                if (p.password.isEmpty()) throw IllegalArgumentException("Enter your Plex token")
                PlexApi(p).authenticate()
            }
            PlaylistType.M3U, PlaylistType.LOCAL -> Unit
        }
        Store.savePlaylist(p)
        Store.setActive(p.id)
        Repo.reload()
        onDone()
        null
    }

    Row(Modifier.fillMaxSize().background(Palette.Bg)) {
        Column(Modifier.width(340.dp).fillMaxSize().background(Palette.Panel).padding(40.dp), verticalArrangement = Arrangement.Center) {
            Wordmark(48.sp)
            Spacer(Modifier.height(16.dp))
            Text("Live TV, movies and series from your IPTV provider, Plex, Jellyfin or your own files.", color = Palette.Muted)
            Spacer(Modifier.height(24.dp))
            Text(
                when (type) {
                    PlaylistType.XTREAM -> "Use the server address, username and password your provider gave you."
                    PlaylistType.M3U -> "Paste the M3U link from your provider. A TV guide (XMLTV) link is optional."
                    PlaylistType.JELLYFIN -> "Enter your Jellyfin server address, e.g. http://192.168.1.20:8096, and your Jellyfin login."
                    PlaylistType.PLEX -> "Enter your Plex server address and an X-Plex-Token. (Linking with plex.tv is on the TV and phone apps.)"
                    PlaylistType.LOCAL -> "Pick a folder or drive. Name files like \"Movie Title (2019).mkv\" and \"Show Name S01E02.mkv\"."
                },
                color = Palette.Faint,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Column(Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 56.dp, vertical = 40.dp)) {
            Text(if (existing == null) "Add a source" else "Edit source", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(18.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaylistType.entries.forEach { t -> Chip(t.label, type == t, { type = t }) }
            }
            Spacer(Modifier.height(20.dp))
            Column(Modifier.widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TextInput("Name (optional)", name, { name = it }, Modifier.fillMaxWidth())
                when (type) {
                    PlaylistType.XTREAM -> {
                        TextInput("Server URL  (http://host:port)", url, { url = it }, Modifier.fillMaxWidth(), keyboardType = KeyboardType.Uri)
                        TextInput("Username", username, { username = it }, Modifier.fillMaxWidth())
                        TextInput("Password", password, { password = it }, Modifier.fillMaxWidth(), password = true)
                    }
                    PlaylistType.M3U -> {
                        TextInput("Playlist URL", url, { url = it }, Modifier.fillMaxWidth(), keyboardType = KeyboardType.Uri)
                        TextInput("TV guide (XMLTV) URL, optional", epg, { epg = it }, Modifier.fillMaxWidth(), keyboardType = KeyboardType.Uri)
                    }
                    PlaylistType.JELLYFIN -> {
                        TextInput("Server URL", url, { url = it }, Modifier.fillMaxWidth(), keyboardType = KeyboardType.Uri)
                        TextInput("Username", username, { username = it }, Modifier.fillMaxWidth())
                        TextInput("Password", password, { password = it }, Modifier.fillMaxWidth(), password = true)
                    }
                    PlaylistType.PLEX -> {
                        TextInput("Server URL  (http://host:32400)", url, { url = it }, Modifier.fillMaxWidth(), keyboardType = KeyboardType.Uri)
                        TextInput("X-Plex-Token", password, { password = it }, Modifier.fillMaxWidth(), password = true)
                    }
                    PlaylistType.LOCAL -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(url.ifBlank { "No folder chosen" }, color = Palette.Muted, modifier = Modifier.weight(1f, fill = false))
                            PillButton("Choose folder", { chooseFolder()?.let { url = it } }, icon = Icons.Rounded.Folder)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PillButton(if (a.working) "Connecting…" else "Save", { save() }, icon = Icons.Rounded.Check, primary = true)
                if (onCancel != null) PillButton("Cancel", onCancel)
            }
            Message(a)
        }
    }
}

// ------------------------------------------------------------------ sign-in

/** First screen on a new PC: sign in to (or create) a Slate account. */
@Composable
fun AccountScreen() {
    var creating by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val (a, act) = rememberAction()
    Box(Modifier.fillMaxSize().background(Palette.Bg), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Wordmark(48.sp)
            Spacer(Modifier.height(28.dp))
            Text(if (creating) "Create your Slate account" else "Sign in to Slate", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "One account for your TV, phone, tablet and PC. Your sources, settings, My List and watch progress follow you.",
                color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(22.dp))
            TextInput("Email", email, { email = it.trim() }, Modifier.fillMaxWidth(), keyboardType = KeyboardType.Email)
            Spacer(Modifier.height(12.dp))
            TextInput(if (creating) "Choose a password (8+ characters)" else "Password", password, { password = it }, Modifier.fillMaxWidth(), password = true)
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (creating) {
                    PillButton(if (a.working) "Creating…" else "Create account", { act { CloudSync.createAccount(email, password); null } }, primary = true)
                    PillButton("I have an account", { creating = false })
                } else {
                    PillButton(if (a.working) "Signing in…" else "Sign in", { act { CloudSync.signIn(email, password); null } }, primary = true)
                    PillButton("Create account", { creating = true })
                }
            }
            if (!creating) {
                Spacer(Modifier.height(10.dp))
                PillButton("Forgot password", { act { CloudSync.resetPassword(email); "Check your email for a reset link." } })
            }
            Message(a)
            Spacer(Modifier.height(30.dp))
            PillButton("Continue without an account", { CloudSync.skipAccount() })
        }
    }
}

@Composable
private fun StremioBlock() {
    var url by remember { mutableStateOf("") }
    val (a, act) = rememberAction()
    val addons = com.tiptv.app.data.Stremio.addons
    Block(
        "Stremio add-ons",
        "Add-ons add catalogs to Home, results to Search, and sources to play. Paste an add-on's address (the link ending in manifest.json). " +
            "Add-ons that offer ordinary web links work; torrent and debrid add-ons aren't supported.",
        status = addons.isNotEmpty(),
    ) {
        addons.forEach { ad ->
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(ad.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(
                            ad.version?.let { "v$it" },
                            "${ad.catalogs.size} catalog${if (ad.catalogs.size == 1) "" else "s"}",
                            if (ad.resources.containsKey("stream")) "sources" else null,
                            if (ad.searchCatalogs.isNotEmpty()) "search" else null,
                        ).joinToString("  ·  "),
                        color = Palette.Muted, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                ConfirmButton("Remove", { com.tiptv.app.data.Stremio.remove(ad.url) }, icon = Icons.Rounded.Delete)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            TextInput("Add-on address (…/manifest.json)", url, { url = it.trim() }, Modifier.width(520.dp), keyboardType = KeyboardType.Uri)
            PillButton(if (a.working) "Installing…" else "Install", {
                act {
                    val added = com.tiptv.app.data.Stremio.install(url)
                    url = ""
                    "Installed ${added.name}."
                }
            }, icon = Icons.Rounded.Add)
        }
        Message(a)
    }
}
