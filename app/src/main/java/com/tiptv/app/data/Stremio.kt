package com.tiptv.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** Watch / My List keys for things that come from Stremio add-ons ("stremio|MOVIE|tt0111161"). */
const val STREMIO_PREFIX = "stremio|"

data class StremioCatalog(val addonUrl: String, val addonName: String, val type: String, val id: String, val name: String, val searchable: Boolean)

data class StremioAddon(
    /** Base URL (without /manifest.json). */
    val url: String,
    val id: String,
    val name: String,
    val description: String?,
    val logo: String?,
    val version: String?,
    /** Browsable catalogs (ones that need no required extra). */
    val catalogs: List<StremioCatalog>,
    val searchCatalogs: List<StremioCatalog>,
    /** resource name -> (types, id prefixes or null for any). */
    val resources: Map<String, Pair<Set<String>, List<String>?>>,
) {
    fun handles(resource: String, type: String, id: String): Boolean {
        val (types, prefixes) = resources[resource] ?: return false
        if (types.isNotEmpty() && type !in types) return false
        return prefixes == null || prefixes.any { id.startsWith(it) }
    }
}

/** A title from an add-on catalog. [type] is Stremio's ("movie", "series", "tv", …). */
data class StremioItem(
    val addonUrl: String,
    val type: String,
    val id: String,
    val name: String,
    val poster: String?,
    val background: String?,
    val logo: String?,
    val description: String?,
    val year: String?,
    val imdbRating: String?,
    val genres: String?,
) {
    val isSeries: Boolean get() = type == "series"
    val watchKey: String get() = STREMIO_PREFIX + (if (isSeries) "SERIES" else "MOVIE") + "|" + id
}

data class StremioVideo(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val thumbnail: String?,
    val overview: String?,
    val released: String?,
) {
    val watchKey: String get() = STREMIO_PREFIX + "EPISODE|" + id
}

data class StremioMeta(
    val item: StremioItem,
    val videos: List<StremioVideo>,
    val cast: String?,
    val director: String?,
    val runtime: String?,
)

/** A playable link offered by an add-on. */
data class StremioStream(val addonName: String, val name: String, val title: String, val url: String)

/**
 * Stremio add-on support (the open add-on protocol: manifest, catalog, meta, stream). Add-ons are
 * installed by URL and synced with the account. Only ordinary web links (HTTP / HLS / MP4 / MKV)
 * are played; torrent and debrid add-ons and links aren't supported.
 */
object Stremio {
    private val catalogCache = ConcurrentHashMap<String, Pair<Long, List<StremioItem>>>()
    private val metaCache = ConcurrentHashMap<String, StremioMeta>()

    // ---------------------------------------------------------------- installed add-ons

    private var parsedFrom: String? = null
    private var parsed: List<StremioAddon> = emptyList()

    /** Installed add-ons, from the synced list (manifests are stored with it, so this works offline). */
    val addons: List<StremioAddon>
        @Synchronized get() {
            val json = Store.stremioAddons
            if (json != parsedFrom) {
                parsed = runCatching {
                    val a = JSONArray(json)
                    (0 until a.length()).mapNotNull { i ->
                        val o = a.optJSONObject(i) ?: return@mapNotNull null
                        runCatching { parseManifest(o.getString("url"), o.getJSONObject("manifest")) }.getOrNull()
                    }
                }.getOrDefault(emptyList())
                parsedFrom = json
            }
            return parsed
        }

    val enabled: Boolean get() = addons.isNotEmpty()

    /** "stremio://host/x/manifest.json" or "https://host/x/manifest.json" -> "https://host/x". */
    fun baseUrl(input: String): String {
        var s = input.trim()
        if (s.startsWith("stremio://", true)) s = "https://" + s.substring("stremio://".length)
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "https://$s"
        s = s.substringBefore('?').trimEnd('/')
        if (s.endsWith("/manifest.json", true)) s = s.dropLast("/manifest.json".length)
        return s.trimEnd('/')
    }

    // Torrent and debrid add-ons (and anything describing itself that way) can't be installed.
    private val blocked = listOf(
        "torrent", "debrid", "torbox", "torrentio", "comet", "mediafusion", "knightcrawler", "jackett",
        "annatar", "peerflix", "orion", "stremthru", "zilean", "prowlarr", "magnet", "premiumize", "alldebrid",
    )

    private fun looksBlocked(vararg texts: String?): Boolean =
        texts.filterNotNull().any { t -> blocked.any { t.contains(it, ignoreCase = true) } }

    /** Fetches and installs the add-on at [input]. Throws with a readable message. */
    suspend fun install(input: String): StremioAddon {
        val base = baseUrl(input)
        val manifest = try {
            JSONObject(Http.getString("$base/manifest.json"))
        } catch (e: Exception) {
            throw IOException("Couldn't read an add-on at that address (${e.message ?: "no answer"}).")
        }
        val addon = parseManifest(base, manifest)
        if (looksBlocked(base, addon.id, addon.name, addon.description)) {
            throw IOException("Slate doesn't support torrent or debrid add-ons.")
        }
        if (addon.catalogs.isEmpty() && addon.searchCatalogs.isEmpty() && addon.resources.isEmpty()) {
            throw IOException("That add-on doesn't offer anything Slate can show.")
        }
        val list = JSONArray(Store.stremioAddons).let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }
            .filter { baseUrl(it.optString("url")) != base }
        val out = JSONArray()
        list.forEach { out.put(it) }
        out.put(JSONObject().put("url", base).put("manifest", manifest))
        Store.updateStremioAddons(out.toString())
        return addon
    }

    fun remove(url: String) {
        val base = baseUrl(url)
        val a = JSONArray(Store.stremioAddons)
        val out = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (baseUrl(o.optString("url")) != base) out.put(o)
        }
        Store.updateStremioAddons(out.toString())
        catalogCache.clear()
    }

    private fun strings(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).ifBlank { null } }

    private fun parseManifest(base: String, m: JSONObject): StremioAddon {
        val name = m.optString("name").ifBlank { base.substringAfter("://").substringBefore('/') }
        val types = strings(m.optJSONArray("types")).toSet()
        val prefixes = m.optJSONArray("idPrefixes")?.let { strings(it) }
        val resources = HashMap<String, Pair<Set<String>, List<String>?>>()
        m.optJSONArray("resources")?.let { arr ->
            for (i in 0 until arr.length()) {
                when (val r = arr.opt(i)) {
                    is String -> resources[r] = types to prefixes
                    is JSONObject -> {
                        val rn = r.optString("name").ifBlank { null } ?: continue
                        val rt = r.optJSONArray("types")?.let { strings(it).toSet() } ?: types
                        val rp = r.optJSONArray("idPrefixes")?.let { strings(it) } ?: prefixes
                        resources[rn] = rt to rp
                    }
                }
            }
        }
        val catalogs = ArrayList<StremioCatalog>()
        val search = ArrayList<StremioCatalog>()
        m.optJSONArray("catalogs")?.let { arr ->
            for (i in 0 until arr.length()) {
                val c = arr.optJSONObject(i) ?: continue
                val type = c.optString("type")
                val id = c.optString("id")
                if (type.isBlank() || id.isBlank()) continue
                val extras = c.optJSONArray("extra")?.let { e -> (0 until e.length()).mapNotNull { e.optJSONObject(it) } }.orEmpty()
                val required = extras.filter { it.optBoolean("isRequired") }.map { it.optString("name") } +
                    strings(c.optJSONArray("extraRequired"))
                val searchable = extras.any { it.optString("name") == "search" } || "search" in strings(c.optJSONArray("extraSupported"))
                val cat = StremioCatalog(base, name, type, id, c.optString("name").ifBlank { id }, searchable)
                if (required.isEmpty()) catalogs += cat
                if (searchable && required.all { it == "search" }) search += cat
            }
        }
        return StremioAddon(
            url = base,
            id = m.optString("id"),
            name = name,
            description = m.optString("description").ifBlank { null },
            logo = m.optString("logo").ifBlank { null },
            version = m.optString("version").ifBlank { null },
            catalogs = catalogs,
            searchCatalogs = search,
            resources = resources,
        )
    }

    // ---------------------------------------------------------------- catalogs & search

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun item(addonUrl: String, o: JSONObject, fallbackType: String): StremioItem? {
        val id = o.optString("id").ifBlank { return null }
        val name = o.optString("name").ifBlank { return null }
        val year = o.optString("releaseInfo").ifBlank { null }?.take(4)?.takeIf { it.all(Char::isDigit) }
            ?: o.optString("year").ifBlank { null }?.take(4)
        return StremioItem(
            addonUrl = addonUrl,
            type = o.optString("type").ifBlank { fallbackType },
            id = id,
            name = name,
            poster = o.optString("poster").ifBlank { null },
            background = o.optString("background").ifBlank { null },
            logo = o.optString("logo").ifBlank { null },
            description = o.optString("description").ifBlank { null },
            year = year,
            imdbRating = o.optString("imdbRating").ifBlank { null }?.takeIf { it != "0" && it != "N/A" },
            genres = strings(o.optJSONArray("genres") ?: o.optJSONArray("genre")).take(3).joinToString(", ").ifBlank { null },
        )
    }

    /** One catalog's titles (cached for half an hour). Empty on failure. */
    suspend fun catalog(c: StremioCatalog): List<StremioItem> {
        val key = "${c.addonUrl}|${c.type}|${c.id}"
        catalogCache[key]?.let { (at, list) -> if (System.currentTimeMillis() - at < 30 * 60_000L) return list }
        val list = runCatching {
            val o = JSONObject(Http.getString("${c.addonUrl}/catalog/${enc(c.type)}/${enc(c.id)}.json"))
            val metas = o.optJSONArray("metas") ?: JSONArray()
            (0 until metas.length()).mapNotNull { metas.optJSONObject(it)?.let { m -> item(c.addonUrl, m, c.type) } }
        }.getOrElse { return emptyList() }
        catalogCache[key] = System.currentTimeMillis() to list
        return list
    }

    /** Catalogs to show as rows / categories: movies and series ones (channels etc. are skipped). */
    fun browseCatalogs(): List<StremioCatalog> =
        addons.flatMap { it.catalogs }.filter { it.type == "movie" || it.type == "series" }

    /** Searches every add-on that supports search. */
    suspend fun search(query: String): List<StremioItem> = coroutineScope {
        val q = query.trim()
        if (q.length < 2) return@coroutineScope emptyList()
        addons.flatMap { it.searchCatalogs }.filter { it.type == "movie" || it.type == "series" }.map { c ->
            async(Dispatchers.IO) {
                runCatching {
                    val o = JSONObject(Http.getString("${c.addonUrl}/catalog/${enc(c.type)}/${enc(c.id)}/search=${enc(q)}.json"))
                    val metas = o.optJSONArray("metas") ?: JSONArray()
                    (0 until metas.length()).mapNotNull { metas.optJSONObject(it)?.let { m -> item(c.addonUrl, m, c.type) } }
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten().distinctBy { "${it.type}|${it.id}" }
    }

    // ---------------------------------------------------------------- details & streams

    /** Full details (episodes for series) from the first add-on that has them; falls back to [item]. */
    suspend fun meta(item: StremioItem): StremioMeta {
        val key = "${item.type}|${item.id}"
        metaCache[key]?.let { return it }
        val sources = addons.filter { it.handles("meta", item.type, item.id) }
            .sortedByDescending { it.url == item.addonUrl }
        for (a in sources) {
            val m = runCatching {
                val o = JSONObject(Http.getString("${a.url}/meta/${enc(item.type)}/${enc(item.id)}.json")).optJSONObject("meta")
                    ?: return@runCatching null
                val it2 = item(a.url, o, item.type) ?: return@runCatching null
                val merged = it2.copy(
                    addonUrl = item.addonUrl,
                    poster = it2.poster ?: item.poster,
                    background = it2.background ?: item.background,
                    logo = it2.logo ?: item.logo,
                    description = it2.description ?: item.description,
                    year = it2.year ?: item.year,
                    imdbRating = it2.imdbRating ?: item.imdbRating,
                    genres = it2.genres ?: item.genres,
                )
                val vids = o.optJSONArray("videos")?.let { v ->
                    (0 until v.length()).mapNotNull { v.optJSONObject(it) }.mapNotNull { x ->
                        val vid = x.optString("id").ifBlank { return@mapNotNull null }
                        StremioVideo(
                            id = vid,
                            title = x.optString("title").ifBlank { x.optString("name") }.ifBlank { "Episode ${x.optInt("episode")}" },
                            season = x.optInt("season"),
                            episode = x.optInt("episode", x.optInt("number")),
                            thumbnail = x.optString("thumbnail").ifBlank { null },
                            overview = x.optString("overview").ifBlank { x.optString("description") }.ifBlank { null },
                            released = x.optString("released").ifBlank { null },
                        )
                    }
                }.orEmpty().sortedWith(compareBy({ if (it.season == 0) 9999 else it.season }, { it.episode }))
                StremioMeta(
                    item = merged,
                    videos = vids,
                    cast = strings(o.optJSONArray("cast")).take(6).joinToString(", ").ifBlank { null },
                    director = strings(o.optJSONArray("director")).take(2).joinToString(", ").ifBlank { null },
                    runtime = o.optString("runtime").ifBlank { null },
                )
            }.getOrNull()
            if (m != null) {
                metaCache[key] = m
                return m
            }
        }
        return StremioMeta(item, emptyList(), null, null, null)
    }

    // Links that go through torrent / debrid services aren't played.
    private val blockedHosts = listOf(
        "real-debrid", "realdebrid", "alldebrid", "premiumize", "debrid-link", "debridlink", "torbox", "offcloud",
        "easydebrid", "torrentio", "comet", "mediafusion", "stremthru", "put.io",
    )

    private fun playable(o: JSONObject): Boolean {
        if (o.has("infoHash") || o.has("fileIdx") && !o.has("url")) return false
        val url = o.optString("url")
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        if (blockedHosts.any { url.contains(it, ignoreCase = true) }) return false
        val hints = o.optJSONObject("behaviorHints")
        if (hints?.optString("bingeGroup")?.let { g -> blocked.any { g.contains(it, true) } } == true) return false
        return true
    }

    /**
     * Playable links for a movie ([videoId] = its id) or an episode ([videoId] = the episode's id),
     * from every installed add-on that offers streams for it.
     */
    suspend fun streams(type: String, videoId: String): List<StremioStream> = coroutineScope {
        addons.filter { it.handles("stream", type, videoId) && !looksBlocked(it.url, it.id, it.name) }.map { a ->
            async(Dispatchers.IO) {
                runCatching {
                    val o = JSONObject(Http.getString("${a.url}/stream/${enc(type)}/${enc(videoId)}.json"))
                    val arr = o.optJSONArray("streams") ?: JSONArray()
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.filter(::playable).map { s ->
                        StremioStream(
                            addonName = a.name,
                            name = s.optString("name").ifBlank { a.name }.replace('\n', ' '),
                            title = s.optString("title").ifBlank { s.optString("description") }.replace("\n", " · "),
                            url = s.getString("url"),
                        )
                    }
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }

    // ---------------------------------------------------------------- My List

    private fun toJson(s: StremioItem) = JSONObject()
        .put("addon", s.addonUrl).put("type", s.type).put("id", s.id).put("name", s.name)
        .put("poster", s.poster).put("background", s.background).put("logo", s.logo)
        .put("description", s.description).put("year", s.year).put("imdbRating", s.imdbRating).put("genres", s.genres)

    private fun fromJson(o: JSONObject): StremioItem? {
        val id = o.optString("id").ifBlank { return null }
        fun s(k: String) = o.optString(k).ifBlank { null }?.takeIf { it != "null" }
        return StremioItem(
            o.optString("addon"), o.optString("type").ifBlank { "movie" }, id, o.optString("name").ifBlank { id },
            s("poster"), s("background"), s("logo"), s("description"), s("year"), s("imdbRating"), s("genres"),
        )
    }

    /** Add-on titles in My List, newest first. */
    fun saved(): List<StremioItem> = runCatching {
        val a = JSONArray(Store.stremioList)
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::fromJson) }
            .filter { Store.isFavoriteKey(it.watchKey) }
    }.getOrDefault(emptyList())

    fun isSaved(s: StremioItem) = Store.isFavoriteKey(s.watchKey)

    fun toggleSaved(s: StremioItem) {
        val list = runCatching { JSONArray(Store.stremioList) }.getOrDefault(JSONArray())
        val out = JSONArray()
        val adding = !isSaved(s)
        if (adding) out.put(toJson(s))
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            if (o.optString("id") != s.id || o.optString("type") != s.type) out.put(o)
        }
        Store.updateStremioList(out.toString())
        Store.toggleFavoriteKey(s.watchKey)
    }

    /** A [VodItem]-ready subtitle for an episode: "S1 E2 · Title". */
    fun episodeLabel(v: StremioVideo): String = "S${v.season} E${v.episode} · ${v.title}"

    suspend fun prefetch(item: StremioItem) = withContext(Dispatchers.IO) { runCatching { meta(item) } }
}
