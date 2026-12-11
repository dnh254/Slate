package com.tiptv.app.data

import kotlinx.coroutines.async
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.Collections
import java.util.Locale

/** A personal media server (Jellyfin / Plex) whose libraries map onto Movies and Series. */
interface MediaServerApi {
    suspend fun authenticate()
    suspend fun load(progress: (String) -> Unit): Library
    suspend fun seriesDetail(s: Series): SeriesDetail

    /** Watch progress found while loading (movies) or opening a show (episodes). Drained by Repo. */
    val serverProgress: MutableList<WatchEntry>

    /** Items the server says are in progress ("Continue watching" / "On deck"). */
    suspend fun resumeItems(): List<WatchEntry>

    /** Tells the server how far playback got, so other apps resume from the same place. */
    suspend fun report(itemId: String, positionMs: Long, durationMs: Long, state: PlayState)

    /** Subtitle files stored next to the video on the server. */
    suspend fun subtitles(itemId: String): List<ExternalSubtitle>

    /** Clears the watched mark and resume point on the server. */
    suspend fun unwatch(itemId: String)
}

private fun subtitleMime(codec: String?): String? = when (codec?.lowercase()) {
    "srt", "subrip" -> MimeTypesCompat.SUBRIP
    "vtt", "webvtt" -> MimeTypesCompat.VTT
    "ass", "ssa" -> MimeTypesCompat.SSA
    "ttml" -> MimeTypesCompat.TTML
    else -> null
}

/** Media3 MIME strings, kept here so the data layer doesn't depend on the player module. */
object MimeTypesCompat {
    const val SUBRIP = "application/x-subrip"
    const val VTT = "text/vtt"
    const val SSA = "text/x-ssa"
    const val TTML = "application/ttml+xml"
}

private fun JSONObject.arr(key: String): JSONArray = optJSONArray(key) ?: JSONArray()

private inline fun JSONArray.forEachObject(block: (JSONObject) -> Unit) {
    for (i in 0 until length()) optJSONObject(i)?.let(block)
}

private fun ratingText(v: Double): String? =
    if (v.isNaN() || v <= 0.0) null else String.format(Locale.US, "%.1f", v)

// --------------------------------------------------------------------------------------------
// Jellyfin
// --------------------------------------------------------------------------------------------

class JellyfinApi(private val p: Playlist) : MediaServerApi {
    private val base = normalizeServer(p.url)
    private var token: String? = null
    private var userId: String? = null
    private val authLock = kotlinx.coroutines.sync.Mutex()

    /** Signs in once even when several requests start at the same time. */
    private suspend fun ensureAuth() {
        if (token != null) return
        authLock.lock()
        try {
            if (token == null) authenticate()
        } finally {
            authLock.unlock()
        }
    }

    private fun headers(): Map<String, String> {
        val tokenPart = token?.let { ", Token=\"$it\"" } ?: ""
        return mapOf(
            "X-Emby-Authorization" to
                "MediaBrowser Client=\"Slate\", Device=\"Android TV\", DeviceId=\"${Store.deviceId}\", Version=\"1.0.0\"$tokenPart",
            "Accept" to "application/json",
        )
    }

    private suspend fun get(path: String): JSONObject = JSONObject(Http.getString(base + path, headers()))

    override suspend fun authenticate() {
        val body = JSONObject().put("Username", p.username).put("Pw", p.password).toString()
        val r = JSONObject(Http.postJson("$base/Users/AuthenticateByName", body, headers()))
        token = r.str("AccessToken") ?: throw IllegalStateException("Jellyfin login failed")
        userId = r.optJSONObject("User")?.str("Id") ?: throw IllegalStateException("Jellyfin returned no user")
    }

    private fun image(id: String, tag: String?, type: String, w: Int): String? =
        tag?.let { "$base/Items/$id/Images/$type?maxWidth=$w&quality=90&tag=$it" }

    private fun primary(o: JSONObject, id: String, w: Int) =
        image(id, o.optJSONObject("ImageTags")?.str("Primary"), "Primary", w)

    private fun backdrop(o: JSONObject, id: String): String? {
        val tags = o.optJSONArray("BackdropImageTags")
        val tag = if (tags != null && tags.length() > 0) tags.optString(0) else null
        return image(id, tag, "Backdrop/0", 1280)
    }

    private fun genres(o: JSONObject): String? {
        val g = o.optJSONArray("Genres") ?: return null
        return (0 until g.length()).map { g.optString(it) }.filter { it.isNotBlank() }.take(3)
            .joinToString(", ").ifEmpty { null }
    }

    private fun added(o: JSONObject): Long =
        o.str("DateCreated")?.let { runCatching { Instant.parse(it).epochSecond }.getOrNull() } ?: 0L

    private fun stream(id: String) = "$base/Videos/$id/stream?static=true&api_key=$token"

    override val serverProgress: MutableList<WatchEntry> = Collections.synchronizedList(ArrayList())

    /** Progress stored on the server for item [o], as a local watch entry. */
    private fun progressEntry(
        o: JSONObject, kind: MediaKind, id: String, title: String, subtitle: String?, image: String?, parentId: String?,
    ): WatchEntry? {
        val ud = o.optJSONObject("UserData") ?: return null
        val updated = ud.str("LastPlayedDate")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: return null
        val dur = (o.str("RunTimeTicks")?.toLongOrNull() ?: 0L) / 10_000L
        val pos = (ud.str("PlaybackPositionTicks")?.toLongOrNull() ?: 0L) / 10_000L
        val position = when {
            pos > 0 -> pos
            ud.optBoolean("Played") -> if (dur > 0) dur else 1L
            else -> return null
        }
        return WatchEntry(Store.key(kind, id), kind, title, subtitle, image, stream(id), position, dur, updated, parentId)
    }

    private fun episodeLabel(o: JSONObject): String {
        val season = o.str("ParentIndexNumber")?.toIntOrNull() ?: 1
        val num = o.str("IndexNumber")?.toIntOrNull() ?: 0
        return "S$season E$num · ${o.str("Name") ?: "Episode $num"}"
    }

    private suspend fun post(path: String, body: JSONObject) {
        Http.postJson(base + path, body.toString(), headers())
    }

    override suspend fun resumeItems(): List<WatchEntry> {
        ensureAuth()
        val items = get(
            "/Users/$userId/Items/Resume?Limit=40&MediaTypes=Video&EnableUserData=true" +
                "&EnableImageTypes=Primary,Backdrop,Thumb&ImageTypeLimit=1"
        ).arr("Items")
        val out = ArrayList<WatchEntry>()
        items.forEachObject { o ->
            val id = o.str("Id") ?: return@forEachObject
            val e = when (o.str("Type")) {
                "Movie" -> progressEntry(
                    o, MediaKind.MOVIE, id, o.str("Name") ?: "Untitled", o.str("ProductionYear"),
                    backdrop(o, id) ?: primary(o, id, 400), null,
                )
                "Episode" -> {
                    val seriesId = o.str("SeriesId")
                    progressEntry(
                        o, MediaKind.EPISODE, id, o.str("SeriesName") ?: "Series", episodeLabel(o),
                        primary(o, id, 480) ?: seriesId?.let { "$base/Items/$it/Images/Backdrop/0?maxWidth=1280" },
                        seriesId,
                    )
                }
                else -> null
            }
            if (e != null) out += e
        }
        return out
    }

    override suspend fun report(itemId: String, positionMs: Long, durationMs: Long, state: PlayState) {
        ensureAuth()
        val body = JSONObject()
            .put("ItemId", itemId)
            .put("PositionTicks", positionMs * 10_000L)
            .put("CanSeek", true)
            .put("PlayMethod", "DirectPlay")
            .put("IsPaused", state == PlayState.PAUSED)
        when (state) {
            PlayState.STARTED -> post("/Sessions/Playing", body)
            PlayState.PLAYING, PlayState.PAUSED ->
                post("/Sessions/Playing/Progress", body.put("EventName", if (state == PlayState.PAUSED) "pause" else "timeupdate"))
            PlayState.STOPPED -> post("/Sessions/Playing/Stopped", body)
            PlayState.FINISHED -> {
                post("/Sessions/Playing/Stopped", body.put("PositionTicks", durationMs * 10_000L))
                post("/Users/$userId/PlayedItems/$itemId", JSONObject())
            }
        }
    }

    override suspend fun unwatch(itemId: String) {
        ensureAuth()
        Http.delete("$base/Users/$userId/PlayedItems/$itemId", headers())
    }

    override suspend fun subtitles(itemId: String): List<ExternalSubtitle> {
        ensureAuth()
        val item = get("/Users/$userId/Items/$itemId?Fields=MediaSources,MediaStreams")
        val source = item.optJSONArray("MediaSources")?.optJSONObject(0) ?: return emptyList()
        val sourceId = source.str("Id") ?: itemId
        val out = ArrayList<ExternalSubtitle>()
        source.optJSONArray("MediaStreams")?.forEachObject { s ->
            if (s.str("Type") != "Subtitle" || !s.optBoolean("IsExternal")) return@forEachObject
            if (s.has("IsTextSubtitleStream") && !s.optBoolean("IsTextSubtitleStream")) return@forEachObject
            val index = s.str("Index") ?: return@forEachObject
            out += ExternalSubtitle(
                url = "$base/Videos/$itemId/$sourceId/Subtitles/$index/Stream.srt?api_key=$token",
                language = s.str("Language"),
                label = s.str("DisplayTitle") ?: s.str("Title") ?: s.str("Language") ?: "Subtitle",
                mimeType = MimeTypesCompat.SUBRIP,
            )
        }
        return out
    }

    override suspend fun load(progress: (String) -> Unit): Library {
        progress("Signing in to Jellyfin…")
        authenticate()
        val uid = userId!!
        progress("Reading libraries…")
        val views = get("/Users/$uid/Views").arr("Items")

        val movieCats = ArrayList<Category>()
        val seriesCats = ArrayList<Category>()
        val movies = ArrayList<Movie>()
        val series = ArrayList<Series>()
        val fields = "&Recursive=true&Fields=Overview,Genres,DateCreated&EnableUserData=true&EnableImageTypes=Primary,Backdrop" +
            "&ImageTypeLimit=1&SortBy=DateCreated&SortOrder=Descending"

        val viewList = ArrayList<JSONObject>()
        views.forEachObject { viewList += it }
        for (v in viewList) {
            val viewId = v.str("Id") ?: continue
            val name = v.str("Name") ?: "Library"
            val type = v.str("CollectionType")
            val wantMovies = type == null || type == "movies" || type == "homevideos" || type == "mixed"
            val wantShows = type == null || type == "tvshows" || type == "mixed"
            val catId = "lib:$viewId"

            if (wantMovies) {
                progress("Loading $name…")
                val items = get("/Users/$uid/Items?ParentId=$viewId&IncludeItemTypes=Movie$fields").arr("Items")
                if (items.length() > 0) movieCats += Category(catId, name)
                items.forEachObject { o ->
                    val id = o.str("Id") ?: return@forEachObject
                    val m = Movie(
                        id = id,
                        name = o.str("Name") ?: "Untitled",
                        poster = primary(o, id, 400),
                        url = stream(id),
                        categoryId = catId,
                        rating = ratingText(o.optDouble("CommunityRating")),
                        added = added(o),
                        year = o.str("ProductionYear"),
                        plot = o.str("Overview"),
                        backdrop = backdrop(o, id),
                        genre = genres(o),
                    )
                    movies += m
                    progressEntry(o, MediaKind.MOVIE, id, m.name, m.year, m.backdrop ?: m.poster, null)
                        ?.let { serverProgress += it }
                }
            }
            if (wantShows) {
                progress("Loading $name…")
                val items = get("/Users/$uid/Items?ParentId=$viewId&IncludeItemTypes=Series$fields").arr("Items")
                if (items.length() > 0) seriesCats += Category(catId, name)
                items.forEachObject { o ->
                    val id = o.str("Id") ?: return@forEachObject
                    series += Series(
                        id = id,
                        name = o.str("Name") ?: "Untitled",
                        cover = primary(o, id, 400),
                        categoryId = catId,
                        plot = o.str("Overview"),
                        rating = ratingText(o.optDouble("CommunityRating")),
                        added = added(o),
                        genre = genres(o),
                        year = o.str("ProductionYear"),
                        backdrop = backdrop(o, id),
                    )
                }
            }
        }
        return Library(emptyList(), emptyList(), movieCats, movies, seriesCats, series)
    }

    override suspend fun seriesDetail(s: Series): SeriesDetail {
        ensureAuth()
        val items = get(
            "/Shows/${s.id}/Episodes?UserId=$userId&Fields=Overview&EnableUserData=true&EnableImageTypes=Primary&ImageTypeLimit=1"
        ).arr("Items")
        val seasons = sortedMapOf<Int, MutableList<Episode>>()
        items.forEachObject { o ->
            val id = o.str("Id") ?: return@forEachObject
            val season = o.str("ParentIndexNumber")?.toIntOrNull() ?: 1
            val num = o.str("IndexNumber")?.toIntOrNull() ?: 0
            val ep = Episode(
                id = id,
                title = o.str("Name") ?: "Episode $num",
                season = season,
                episode = num,
                url = stream(id),
                plot = o.str("Overview"),
                image = primary(o, id, 480) ?: s.backdrop,
                durationSec = ((o.str("RunTimeTicks")?.toLongOrNull() ?: 0L) / 10_000_000L).toInt(),
            )
            seasons.getOrPut(season) { mutableListOf() } += ep
            progressEntry(o, MediaKind.EPISODE, id, s.name, "S$season E$num · ${ep.title}", ep.image ?: s.cover, s.id)
                ?.let { serverProgress += it }
        }
        return SeriesDetail(s, s.backdrop, s.plot, null, s.genre, seasons.mapValues { (_, l) -> l.sortedBy { it.episode } })
    }
}

// --------------------------------------------------------------------------------------------
// Plex
// --------------------------------------------------------------------------------------------

data class PlexServer(val name: String, val token: String, val uris: List<String>)

class PlexApi(private val p: Playlist) : MediaServerApi {
    private val base = normalizeServer(p.url)
    private val token = p.password

    private suspend fun get(path: String): JSONObject =
        JSONObject(Http.getString(base + path, headers(token))).optJSONObject("MediaContainer") ?: JSONObject()

    private fun img(path: String?, w: Int, h: Int): String? = path?.let {
        "$base/photo/:/transcode?width=$w&height=$h&minSize=1&upscale=1&url=${enc(it)}&X-Plex-Token=$token"
    }

    private fun direct(path: String?): String? = path?.let {
        base + it + (if (it.contains('?')) "&" else "?") + "X-Plex-Token=$token"
    }

    private fun partKey(o: JSONObject): String? =
        o.optJSONArray("Media")?.optJSONObject(0)?.optJSONArray("Part")?.optJSONObject(0)?.str("key")

    private fun genres(o: JSONObject): String? {
        val g = o.optJSONArray("Genre") ?: return null
        return (0 until g.length()).mapNotNull { g.optJSONObject(it)?.str("tag") }.take(3)
            .joinToString(", ").ifEmpty { null }
    }

    private fun rating(o: JSONObject): String? =
        ratingText(o.optDouble("audienceRating")) ?: ratingText(o.optDouble("rating"))

    override suspend fun authenticate() {
        get("/library/sections")
    }

    override val serverProgress: MutableList<WatchEntry> = Collections.synchronizedList(ArrayList())

    private fun progressEntry(
        o: JSONObject, kind: MediaKind, id: String, title: String, subtitle: String?, image: String?, url: String, parentId: String?,
    ): WatchEntry? {
        val updated = o.str("lastViewedAt")?.toLongOrNull()?.times(1000L) ?: return null
        val dur = o.str("duration")?.toLongOrNull() ?: 0L
        val offset = o.str("viewOffset")?.toLongOrNull() ?: 0L
        val position = when {
            offset > 0 -> offset
            (o.str("viewCount")?.toIntOrNull() ?: 0) > 0 -> if (dur > 0) dur else 1L
            else -> return null
        }
        return WatchEntry(Store.key(kind, id), kind, title, subtitle, image, url, position, dur, updated, parentId)
    }

    override suspend fun resumeItems(): List<WatchEntry> {
        val items = runCatching { get("/library/onDeck").arr("Metadata") }.getOrNull()
            ?: get("/hubs/continueWatching/items").arr("Metadata")
        val out = ArrayList<WatchEntry>()
        items.forEachObject { o ->
            // On Deck also lists the next unstarted episode; only keep things actually in progress.
            if ((o.str("viewOffset")?.toLongOrNull() ?: 0L) <= 0L) return@forEachObject
            val id = o.str("ratingKey") ?: return@forEachObject
            val url = direct(partKey(o)) ?: return@forEachObject
            val e = when (o.str("type")) {
                "movie" -> progressEntry(
                    o, MediaKind.MOVIE, id, o.str("title") ?: "Untitled", o.str("year"),
                    img(o.str("art"), 1280, 720) ?: img(o.str("thumb"), 300, 450), url, null,
                )
                "episode" -> {
                    val season = o.str("parentIndex")?.toIntOrNull() ?: 1
                    val num = o.str("index")?.toIntOrNull() ?: 0
                    progressEntry(
                        o, MediaKind.EPISODE, id, o.str("grandparentTitle") ?: "Series",
                        "S$season E$num · ${o.str("title") ?: "Episode $num"}",
                        img(o.str("thumb"), 480, 270) ?: img(o.str("grandparentArt"), 1280, 720), url,
                        o.str("grandparentRatingKey"),
                    )
                }
                else -> null
            }
            if (e != null) out += e
        }
        return out
    }

    override suspend fun report(itemId: String, positionMs: Long, durationMs: Long, state: PlayState) {
        val plexState = when (state) {
            PlayState.STARTED, PlayState.PLAYING -> "playing"
            PlayState.PAUSED -> "paused"
            PlayState.STOPPED, PlayState.FINISHED -> "stopped"
        }
        val time = if (state == PlayState.FINISHED) durationMs else positionMs
        Http.getString(
            "$base/:/timeline?ratingKey=$itemId&key=${enc("/library/metadata/$itemId")}&state=$plexState" +
                "&time=$time&duration=$durationMs&identifier=com.plexapp.plugins.library",
            headers(token),
        )
        if (state == PlayState.FINISHED) {
            Http.getString("$base/:/scrobble?key=$itemId&identifier=com.plexapp.plugins.library", headers(token))
        }
    }

    override suspend fun unwatch(itemId: String) {
        Http.getString("$base/:/unscrobble?key=$itemId&identifier=com.plexapp.plugins.library", headers(token))
    }

    override suspend fun subtitles(itemId: String): List<ExternalSubtitle> {
        val meta = get("/library/metadata/$itemId").arr("Metadata").optJSONObject(0) ?: return emptyList()
        val streams = meta.optJSONArray("Media")?.optJSONObject(0)?.optJSONArray("Part")?.optJSONObject(0)
            ?.optJSONArray("Stream") ?: return emptyList()
        val out = ArrayList<ExternalSubtitle>()
        streams.forEachObject { s ->
            // streamType 3 = subtitle; a "key" means it's a separate file rather than embedded.
            if (s.optInt("streamType") != 3) return@forEachObject
            val key = s.str("key") ?: return@forEachObject
            val mime = subtitleMime(s.str("codec")) ?: return@forEachObject
            out += ExternalSubtitle(
                url = direct(key) ?: return@forEachObject,
                language = s.str("languageCode") ?: s.str("languageTag"),
                label = s.str("displayTitle") ?: s.str("language") ?: "Subtitle",
                mimeType = mime,
            )
        }
        return out
    }

    override suspend fun load(progress: (String) -> Unit): Library {
        progress("Connecting to Plex…")
        val sections = get("/library/sections").arr("Directory")
        val movieCats = ArrayList<Category>()
        val seriesCats = ArrayList<Category>()
        val movies = ArrayList<Movie>()
        val series = ArrayList<Series>()

        val list = ArrayList<JSONObject>()
        sections.forEachObject { list += it }
        for (sec in list) {
            val key = sec.str("key") ?: continue
            val title = sec.str("title") ?: "Library"
            val type = sec.str("type")
            if (type != "movie" && type != "show") continue
            progress("Loading $title…")
            val catId = "lib:$key"
            val items = get("/library/sections/$key/all").arr("Metadata")
            if (type == "movie") {
                if (items.length() > 0) movieCats += Category(catId, title)
                items.forEachObject { o ->
                    val id = o.str("ratingKey") ?: return@forEachObject
                    val url = direct(partKey(o)) ?: return@forEachObject
                    val m = Movie(
                        id = id,
                        name = o.str("title") ?: "Untitled",
                        poster = img(o.str("thumb"), 300, 450),
                        url = url,
                        categoryId = catId,
                        rating = rating(o),
                        added = o.str("addedAt")?.toLongOrNull() ?: 0L,
                        year = o.str("year"),
                        plot = o.str("summary"),
                        backdrop = img(o.str("art"), 1280, 720),
                        genre = genres(o),
                    )
                    movies += m
                    progressEntry(o, MediaKind.MOVIE, id, m.name, m.year, m.backdrop ?: m.poster, url, null)
                        ?.let { serverProgress += it }
                }
            } else {
                if (items.length() > 0) seriesCats += Category(catId, title)
                items.forEachObject { o ->
                    val id = o.str("ratingKey") ?: return@forEachObject
                    series += Series(
                        id = id,
                        name = o.str("title") ?: "Untitled",
                        cover = img(o.str("thumb"), 300, 450),
                        categoryId = catId,
                        plot = o.str("summary"),
                        rating = rating(o),
                        added = o.str("addedAt")?.toLongOrNull() ?: 0L,
                        genre = genres(o),
                        year = o.str("year"),
                        backdrop = img(o.str("art"), 1280, 720),
                    )
                }
            }
        }
        return Library(emptyList(), emptyList(), movieCats, movies, seriesCats, series)
    }

    override suspend fun seriesDetail(s: Series): SeriesDetail {
        val items = get("/library/metadata/${s.id}/allLeaves").arr("Metadata")
        val seasons = sortedMapOf<Int, MutableList<Episode>>()
        items.forEachObject { o ->
            val id = o.str("ratingKey") ?: return@forEachObject
            val url = direct(partKey(o)) ?: return@forEachObject
            val season = o.str("parentIndex")?.toIntOrNull() ?: 1
            val num = o.str("index")?.toIntOrNull() ?: 0
            val ep = Episode(
                id = id,
                title = o.str("title") ?: "Episode $num",
                season = season,
                episode = num,
                url = url,
                plot = o.str("summary"),
                image = img(o.str("thumb"), 480, 270) ?: s.backdrop,
                durationSec = ((o.str("duration")?.toLongOrNull() ?: 0L) / 1000L).toInt(),
            )
            seasons.getOrPut(season) { mutableListOf() } += ep
            progressEntry(o, MediaKind.EPISODE, id, s.name, "S$season E$num · ${ep.title}", ep.image ?: s.cover, url, s.id)
                ?.let { serverProgress += it }
        }
        return SeriesDetail(s, s.backdrop, s.plot, null, s.genre, seasons.mapValues { (_, l) -> l.sortedBy { it.episode } })
    }

    companion object {
        fun headers(token: String?): Map<String, String> {
            val m = linkedMapOf(
                "Accept" to "application/json",
                "X-Plex-Product" to "Slate",
                "X-Plex-Version" to "1.0.0",
                "X-Plex-Client-Identifier" to Store.deviceId,
                "X-Plex-Platform" to "Android",
                "X-Plex-Device" to "Android TV",
                "X-Plex-Device-Name" to "Slate",
            )
            if (!token.isNullOrBlank()) m["X-Plex-Token"] = token
            return m
        }

        /** Starts the plex.tv/link flow. Returns (pinId, code to show the user). */
        suspend fun createPin(): Pair<Long, String> {
            val o = JSONObject(Http.postJson("https://plex.tv/api/v2/pins?strong=false", "{}", headers(null)))
            return o.getLong("id") to o.getString("code")
        }

        /** Returns the account token once the user has entered the code at plex.tv/link. */
        suspend fun checkPin(id: Long): String? =
            JSONObject(Http.getString("https://plex.tv/api/v2/pins/$id", headers(null))).str("authToken")

        suspend fun servers(userToken: String): List<PlexServer> {
            val arr = JSONArray(
                Http.getString("https://plex.tv/api/v2/resources?includeHttps=1&includeRelay=1", headers(userToken))
            )
            val out = ArrayList<PlexServer>()
            arr.forEachObject { r ->
                if (r.str("provides")?.contains("server") != true) return@forEachObject
                val conns = ArrayList<Triple<String, Boolean, Boolean>>()
                r.optJSONArray("connections")?.forEachObject { c ->
                    val uri = c.str("uri") ?: return@forEachObject
                    conns += Triple(uri, c.optBoolean("local"), c.optBoolean("relay"))
                }
                // Local first, then remote, relays last.
                val ordered = conns.sortedWith(compareBy({ it.third }, { !it.second })).map { it.first }
                out += PlexServer(r.str("name") ?: "Plex server", r.str("accessToken") ?: userToken, ordered)
            }
            return out
        }

        /** First connection address of [server] that answers. */
        /** Tries all of the server's addresses at once; returns the first in preference order that answers. */
        suspend fun reachableUri(server: PlexServer): String? = kotlinx.coroutines.coroutineScope {
            val probes = server.uris.map { uri ->
                async {
                    runCatching { Http.getString("$uri/identity", headers(server.token), Http.probeClient) }.isSuccess
                }
            }
            val winner = server.uris.zip(probes).firstOrNull { it.second.await() }?.first
            probes.forEach { it.cancel() }
            winner
        }
    }
}
