package com.tiptv.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** Persistent settings, sources, favorites and watch progress (observable from Compose). */
object Store {
    const val DEFAULT_UA = "Slate/1.0 (Linux; Android TV)"
    private const val MAX_WATCH = 400
    private const val MAX_RECENT = 40

    private lateinit var prefs: SharedPreferences

    var playlists by mutableStateOf<List<Playlist>>(emptyList()); private set
    var activeId by mutableStateOf<String?>(null); private set
    var favorites by mutableStateOf<Set<String>>(emptySet()); private set
    var watch by mutableStateOf<Map<String, WatchEntry>>(emptyMap()); private set
    var recent by mutableStateOf<List<String>>(emptyList()); private set
    var liveFormat by mutableStateOf("ts"); private set
    var userAgent by mutableStateOf(DEFAULT_UA); private set
    var deviceId: String = ""; private set

    // ---- add-ons ----
    /** TMDB API key (v3) or read-access token (v4). Blank = add-on off. */
    var tmdbKey by mutableStateOf(""); private set
    /** Send / read watch progress to and from Plex and Jellyfin. */
    var syncProgress by mutableStateOf(true); private set
    /** Turn on subtitles in [subLang] automatically. */
    var subtitlesOn by mutableStateOf(false); private set
    /** Preferred subtitle language, ISO 639-1 (e.g. "en"). */
    var subLang by mutableStateOf("en"); private set
    /** 0 small, 1 normal, 2 large, 3 extra large. */
    var subSize by mutableStateOf(1); private set
    /** "outline", "shadow" or "box". */
    var subStyle by mutableStateOf("outline"); private set
    var osApiKey by mutableStateOf(""); private set
    var osUser by mutableStateOf(""); private set
    var osPassword by mutableStateOf(""); private set
    /** Fetch subtitles from OpenSubtitles when a video has none in [subLang]. */
    var osAuto by mutableStateOf(true); private set
    /** Watch key -> OpenSubtitles file the user picked for it. */
    var subtitleChoices by mutableStateOf<Map<String, SubtitleChoice>>(emptyMap()); private set

    data class SubtitleChoice(val fileId: Long, val label: String, val language: String)

    /** Line downloaded subtitles up with the dialogue automatically. */
    var autoSyncSubs by mutableStateOf(true); private set
    /** OMDb API key for IMDb ratings. Blank = add-on off. */
    var omdbKey by mutableStateOf(""); private set
    /** TheTVDB API key (and subscriber PIN if the key needs one). Blank = add-on off. */
    var tvdbKey by mutableStateOf(""); private set
    var tvdbPin by mutableStateOf(""); private set
    /** Show videos from a plugged-in drive in Movies and Series. */
    var driveInLibrary by mutableStateOf(true); private set
    /** Drive / folder to read (absolute path); blank = any plugged-in drive. */
    var driveRoot by mutableStateOf(""); private set
    /** Installed Stremio add-ons: JSON array of {"url", "manifest"} (see [Stremio]). */
    var stremioAddons by mutableStateOf("[]"); private set
    /** Add-on titles saved to My List (JSON array of items, so they can be shown without the add-on). */
    var stremioList by mutableStateOf("[]"); private set
    /** "watch key|subtitle id" -> timing that was found or set for it. */
    private var subTimings: Map<String, SavedTiming> = emptyMap()

    data class SavedTiming(val offsetMs: Long, val scale: Double, val manual: Boolean)

    val active: Playlist? get() = playlists.firstOrNull { it.id == activeId } ?: playlists.firstOrNull()
    private val prefix: String get() = (active?.id ?: "none") + "|"

    fun init(context: Context) {
        prefs = context.getSharedPreferences("tiptv", Context.MODE_PRIVATE)
        playlists = readArray("playlists").mapNotNull { runCatching { playlistFrom(it) }.getOrNull() }
        activeId = prefs.getString("active", null)
        favorites = prefs.getStringSet("favorites", null)?.toSet() ?: emptySet()
        watch = readArray("watch").mapNotNull { runCatching { watchFrom(it) }.getOrNull() }.associateBy { it.key }
        // Older versions saved full links (with logins) in progress: clear them out once.
        if (watch.values.any { it.url.isNotEmpty() && withoutSecrets(it).url.isEmpty() }) {
            watch = watch.mapValues { withoutSecrets(it.value) }
            persistWatch()
        }
        recent = (prefs.getString("recent", "") ?: "").split('\n').filter { it.isNotBlank() }
        liveFormat = prefs.getString("liveFormat", "ts") ?: "ts"
        userAgent = prefs.getString("userAgent", DEFAULT_UA) ?: DEFAULT_UA
        deviceId = prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString("deviceId", it).apply()
        }
        tmdbKey = prefs.getString("tmdbKey", "") ?: ""
        syncProgress = prefs.getBoolean("syncProgress", true)
        subtitlesOn = prefs.getBoolean("subtitlesOn", false)
        subLang = prefs.getString("subLang", null) ?: Locale.getDefault().language.ifBlank { "en" }
        subSize = prefs.getInt("subSize", 1).coerceIn(0, 3)
        subStyle = prefs.getString("subStyle", "outline") ?: "outline"
        osApiKey = prefs.getString("osApiKey", "") ?: ""
        osUser = prefs.getString("osUser", "") ?: ""
        osPassword = prefs.getString("osPassword", "") ?: ""
        osAuto = prefs.getBoolean("osAuto", true)
        subtitleChoices = runCatching {
            val o = JSONObject(prefs.getString("subChoices", "{}") ?: "{}")
            o.keys().asSequence().mapNotNull { k ->
                val c = o.optJSONObject(k) ?: return@mapNotNull null
                k to SubtitleChoice(c.optLong("fileId"), c.optString("label"), c.optString("language"))
            }.toMap()
        }.getOrDefault(emptyMap())
        autoSyncSubs = prefs.getBoolean("autoSyncSubs", true)
        omdbKey = prefs.getString("omdbKey", "") ?: ""
        tvdbKey = prefs.getString("tvdbKey", "") ?: ""
        tvdbPin = prefs.getString("tvdbPin", "") ?: ""
        driveInLibrary = prefs.getBoolean("driveInLibrary", true)
        driveRoot = prefs.getString("driveRoot", "") ?: ""
        stremioAddons = prefs.getString("stremioAddons", "[]") ?: "[]"
        stremioList = prefs.getString("stremioList", "[]") ?: "[]"
        subTimings = runCatching {
            val o = JSONObject(prefs.getString("subTimings", "{}") ?: "{}")
            o.keys().asSequence().mapNotNull { k ->
                val t = o.optJSONObject(k) ?: return@mapNotNull null
                k to SavedTiming(t.optLong("offset"), t.optDouble("scale", 1.0), t.optBoolean("manual"))
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    // ---- sources ----

    fun savePlaylist(p: Playlist) {
        playlists = if (playlists.any { it.id == p.id }) playlists.map { if (it.id == p.id) p else it } else playlists + p
        persistPlaylists()
    }

    fun deletePlaylist(id: String) {
        playlists = playlists.filterNot { it.id == id }
        if (activeId == id) setActive(playlists.firstOrNull()?.id)
        persistPlaylists()
    }

    fun setActive(id: String?) {
        activeId = id
        prefs.edit().putString("active", id).apply()
    }

    // ---- favorites ----

    fun key(kind: MediaKind, id: String) = "$prefix${kind.name}|$id"

    fun isFavorite(kind: MediaKind, id: String) = key(kind, id) in favorites

    fun toggleFavorite(kind: MediaKind, id: String) {
        val k = key(kind, id)
        favorites = if (k in favorites) favorites - k else favorites + k
        prefs.edit().putStringSet("favorites", HashSet(favorites)).apply()
    }

    fun clearFavorites() {
        val p = prefix
        favorites = favorites.filterNot { it.startsWith(p) }.toSet()
        prefs.edit().putStringSet("favorites", HashSet(favorites)).apply()
    }

    // ---- watch progress ----

    fun watchEntry(key: String): WatchEntry? = watch[key]

    /**
     * Links from Xtream, Plex and Jellyfin contain the login (password / token), so they aren't kept
     * in saved (and cloud-synced) progress; the player looks the link up again when it starts.
     */
    private fun withoutSecrets(e: WatchEntry): WatchEntry = if (!e.key.startsWith(prefix)) e else when (active?.type) {
        PlaylistType.XTREAM, PlaylistType.PLEX, PlaylistType.JELLYFIN -> if (e.url.isEmpty()) e else e.copy(url = "")
        else -> e
    }

    fun saveWatch(e: WatchEntry) {
        val m = LinkedHashMap(watch)
        m[e.key] = withoutSecrets(e)
        watch = if (m.size > MAX_WATCH) {
            m.values.sortedByDescending { it.updated }.take(MAX_WATCH).associateBy { it.key }
        } else m
        persistWatch()
    }

    /**
     * Forgets the progress for [key]. Kept as an empty entry (not deleted) so that cloud sync
     * passes the removal on to other devices instead of bringing the old progress back.
     */
    fun removeWatch(key: String) {
        val e = watch[key] ?: return
        watch = watch + (key to e.copy(position = 0, duration = 0, updated = System.currentTimeMillis()))
        persistWatch()
    }

    /** Played to (nearly) the end. */
    fun isWatched(e: WatchEntry?): Boolean =
        e != null && e.position > 0 && e.duration > 0 && e.position >= e.duration * 0.94

    fun clearWatch() {
        val p = prefix
        val now = System.currentTimeMillis()
        // Emptied rather than deleted, so the clear also reaches synced devices.
        watch = watch.mapValues { (k, e) -> if (k.startsWith(p)) e.copy(position = 0, duration = 0, updated = now) else e }
        persistWatch()
    }

    /** Movies/episodes of the active source that were started but not finished, newest first. */
    fun continueWatching(): List<WatchEntry> {
        val p = prefix
        return watch.values.filter {
            (it.key.startsWith(p) || it.key.startsWith(STREMIO_PREFIX)) &&
                (it.kind == MediaKind.MOVIE || it.kind == MediaKind.EPISODE) &&
                isResumable(it)
        }.sortedByDescending { it.updated }
    }

    fun isResumable(e: WatchEntry?): Boolean =
        e != null && e.position > 20_000 && (e.duration <= 0 || e.position < e.duration * 0.94)

    /** The source's own id for a watch / favorite key ("pid|KIND|id" -> "id"). */
    fun idOf(key: String): String = key.substringAfter('|').substringAfter('|')

    /**
     * Merges progress read from Plex / Jellyfin. A server entry wins when it is newer than the
     * local one; local artwork is kept if the server has none.
     */
    fun mergeServerWatch(entries: List<WatchEntry>) {
        if (entries.isEmpty()) return
        val m = LinkedHashMap(watch)
        var changed = false
        for (e in entries) {
            val local = m[e.key]
            if (local == null || e.updated > local.updated + 5_000) {
                m[e.key] = withoutSecrets(if (local != null && e.image == null) e.copy(image = local.image) else e)
                changed = true
            }
        }
        if (!changed) return
        watch = if (m.size > MAX_WATCH) m.values.sortedByDescending { it.updated }.take(MAX_WATCH).associateBy { it.key } else m
        persistWatch()
    }

    // ---- recent channels ----

    fun addRecent(channelId: String) {
        val k = prefix + channelId
        recent = (listOf(k) + recent.filter { it != k }).take(MAX_RECENT * 4)
        prefs.edit().putString("recent", recent.joinToString("\n")).apply()
    }

    fun recentIds(): List<String> {
        val p = prefix
        return recent.filter { it.startsWith(p) }.map { it.removePrefix(p) }.take(MAX_RECENT)
    }

    // ---- settings ----

    fun updateLiveFormat(value: String) {
        liveFormat = value
        prefs.edit().putString("liveFormat", value).apply()
    }

    fun updateUserAgent(value: String) {
        userAgent = value.ifBlank { DEFAULT_UA }
        prefs.edit().putString("userAgent", userAgent).apply()
    }

    fun updateTmdbKey(value: String) {
        tmdbKey = value.trim()
        prefs.edit().putString("tmdbKey", tmdbKey).apply()
    }

    fun updateSyncProgress(value: Boolean) {
        syncProgress = value
        prefs.edit().putBoolean("syncProgress", value).apply()
    }

    fun updateSubtitles(on: Boolean = subtitlesOn, lang: String = subLang, size: Int = subSize, style: String = subStyle) {
        subtitlesOn = on
        subLang = lang.trim().lowercase().ifBlank { "en" }
        subSize = size.coerceIn(0, 3)
        subStyle = style
        prefs.edit()
            .putBoolean("subtitlesOn", subtitlesOn).putString("subLang", subLang)
            .putInt("subSize", subSize).putString("subStyle", subStyle)
            .apply()
    }

    fun updateOpenSubtitles(apiKey: String, user: String, password: String) {
        osApiKey = apiKey.trim()
        osUser = user.trim()
        osPassword = password
        prefs.edit().putString("osApiKey", osApiKey).putString("osUser", osUser).putString("osPassword", osPassword).apply()
    }

    fun updateOsAuto(value: Boolean) {
        osAuto = value
        prefs.edit().putBoolean("osAuto", value).apply()
    }

    fun setSubtitleChoice(key: String, choice: SubtitleChoice?) {
        // Remove first so an updated pick moves to the newest end (and survives the 300-entry trim).
        subtitleChoices = if (choice == null) subtitleChoices - key else (subtitleChoices - key) + (key to choice)
        val o = JSONObject()
        // Keep the newest 300 picks.
        subtitleChoices.entries.toList().takeLast(300).forEach { (k, c) ->
            o.put(k, JSONObject().put("fileId", c.fileId).put("label", c.label).put("language", c.language))
        }
        prefs.edit().putString("subChoices", o.toString()).apply()
    }

    fun updateAutoSyncSubs(value: Boolean) {
        autoSyncSubs = value
        prefs.edit().putBoolean("autoSyncSubs", value).apply()
    }

    fun updateTvdb(key: String, pin: String) {
        tvdbKey = key.trim()
        tvdbPin = pin.trim()
        prefs.edit().putString("tvdbKey", tvdbKey).putString("tvdbPin", tvdbPin).apply()
    }

    fun updateOmdbKey(value: String) {
        omdbKey = value.trim()
        prefs.edit().putString("omdbKey", omdbKey).apply()
    }

    fun updateDrive(show: Boolean = driveInLibrary, root: String = driveRoot) {
        driveInLibrary = show
        driveRoot = root
        prefs.edit().putBoolean("driveInLibrary", show).putString("driveRoot", root).apply()
    }

    fun updateStremioList(json: String) {
        stremioList = json
        prefs.edit().putString("stremioList", json).apply()
    }

    fun updateStremioAddons(json: String) {
        stremioAddons = json
        prefs.edit().putString("stremioAddons", json).apply()
    }

    /** My List for things that aren't from the active source (Stremio add-ons), by full key. */
    fun isFavoriteKey(key: String) = key in favorites

    fun toggleFavoriteKey(key: String) {
        favorites = if (key in favorites) favorites - key else favorites + key
        prefs.edit().putStringSet("favorites", HashSet(favorites)).apply()
    }

    fun subTiming(key: String): SavedTiming? = subTimings[key]

    fun setSubTiming(key: String, timing: SavedTiming?) {
        subTimings = if (timing == null) subTimings - key else (subTimings - key) + (key to timing)
        val o = JSONObject()
        // Keep the newest 500.
        subTimings.entries.toList().takeLast(500).forEach { (k, t) ->
            o.put(k, JSONObject().put("offset", t.offsetMs).put("scale", t.scale).put("manual", t.manual))
        }
        prefs.edit().putString("subTimings", o.toString()).apply()
    }

    // ---- serialization ----

    private fun readArray(key: String): List<JSONObject> {
        val a = runCatching { JSONArray(prefs.getString(key, "[]") ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
    }

    private fun persistPlaylists() {
        val a = JSONArray()
        playlists.forEach { p ->
            a.put(
                JSONObject()
                    .put("id", p.id).put("name", p.name).put("type", p.type.name)
                    .put("url", p.url).put("username", p.username).put("password", p.password)
                    .put("epgUrl", p.epgUrl)
            )
        }
        prefs.edit().putString("playlists", a.toString()).apply()
    }

    private fun playlistFrom(o: JSONObject) = Playlist(
        id = o.getString("id"),
        name = o.optString("name"),
        type = PlaylistType.valueOf(o.optString("type", "M3U")),
        url = o.optString("url"),
        username = o.optString("username"),
        password = o.optString("password"),
        epgUrl = o.optString("epgUrl"),
    )

    private fun persistWatch() {
        val a = JSONArray()
        watch.values.forEach { e ->
            a.put(
                JSONObject()
                    .put("key", e.key).put("kind", e.kind.name).put("title", e.title)
                    .put("subtitle", e.subtitle ?: "").put("image", e.image ?: "").put("url", e.url)
                    .put("position", e.position).put("duration", e.duration).put("updated", e.updated)
                    .put("parentId", e.parentId ?: "")
            )
        }
        prefs.edit().putString("watch", a.toString()).apply()
    }

    private fun watchFrom(o: JSONObject) = WatchEntry(
        key = o.getString("key"),
        kind = MediaKind.valueOf(o.getString("kind")),
        title = o.optString("title"),
        subtitle = o.optString("subtitle").ifEmpty { null },
        image = o.optString("image").ifEmpty { null },
        url = o.optString("url"),
        position = o.optLong("position"),
        duration = o.optLong("duration"),
        updated = o.optLong("updated"),
        parentId = o.optString("parentId").ifEmpty { null },
    )
}
