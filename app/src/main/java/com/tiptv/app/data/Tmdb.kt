package com.tiptv.app.data

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** What TMDB knows about a title. Image fields are full URLs. */
data class TmdbInfo(
    val id: Int,
    val tv: Boolean,
    val title: String,
    val poster: String?,
    val backdrop: String?,
    val plot: String?,
    val year: String?,
    val rating: String?,
    val genres: String? = null,
    val cast: String? = null,
    val director: String? = null,
    val runtime: String? = null,
    val logo: String? = null,
    val people: List<CastMember> = emptyList(),
    val released: String? = null,
)

data class TmdbEpisode(val name: String?, val plot: String?, val still: String?)

/**
 * TMDB add-on: fills in missing posters, backdrops, episode thumbnails and descriptions.
 * Needs the user's own free TMDB API key (v3 key or v4 read-access token).
 */
object Tmdb {
    private const val API = "https://api.themoviedb.org/3"
    private const val IMG = "https://image.tmdb.org/t/p/"

    private val gate = Semaphore(4)
    private val searchCache = ConcurrentHashMap<String, Result<TmdbInfo?>>()
    private val detailCache = ConcurrentHashMap<String, TmdbInfo>()
    private val seasonCache = ConcurrentHashMap<String, Map<Int, TmdbEpisode>>()

    val enabled: Boolean get() = Store.tmdbKey.isNotBlank()

    fun clearCache() {
        searchCache.clear()
        detailCache.clear()
        seasonCache.clear()
    }

    private val language: String
        // Language only ("en" -> en-US): TMDB has few regional variants (e.g. en-KE), and asking for one
        // can come back without descriptions.
        get() = Locale.getDefault().language.ifBlank { "en" }.let { if (it == "en") "en-US" else it }

    private suspend fun get(path: String, params: String = "", key: String = Store.tmdbKey): JSONObject {
        val k = key.trim()
        val bearer = k.length > 40 // v4 read-access tokens are long JWTs; v3 keys are 32 chars
        val sep = if (path.contains('?')) "&" else "?"
        val url = buildString {
            append(API).append(path).append(sep).append("language=").append(language)
            if (params.isNotEmpty()) append('&').append(params)
            if (!bearer) append("&api_key=").append(enc(k))
        }
        val headers = if (bearer) mapOf("Authorization" to "Bearer $k", "Accept" to "application/json")
        else mapOf("Accept" to "application/json")
        return gate.withPermit { JSONObject(Http.getString(url, headers)) }
    }

    /** Throws with a readable message if [key] is not accepted by TMDB. */
    suspend fun verify(key: String) {
        get("/configuration", key = key)
    }

    private fun img(path: String?, size: String): String? =
        path?.takeIf { it.isNotBlank() && it != "null" }?.let { IMG + size + it }

    private fun rating(v: Double): String? =
        if (v.isNaN() || v <= 0.0) null else String.format(Locale.US, "%.1f", v)

    // ------------------------------------------------------------------ name cleanup

    // "EN - Title", "|EN| Title", "[4K] Title", "(FR) Title" – but not "WALL-E".
    private val leadingTag = Regex("""^\s*(\[[^\]]{1,12}]|\|[^|]{1,12}\||\([A-Z]{2,4}\)|[A-Z0-9]{2,5}\s*[-:|•]\s)\s*""")
    private val bracketed = Regex("""[\[(][^\])]*[\])]""")
    private val yearInBrackets = Regex("""[(\[]\s*((?:19|20)\d{2})\s*[)\]]""")
    private val yearAtEnd = Regex("""[\s-]+((?:19|20)\d{2})\s*$""")
    private val episodeRe = Regex("""(?i)\bS\d{1,2}\s*E\d{1,3}\b.*$""")
    private val junkRe = Regex(
        """(?i)\b(4k|uhd|fhd|hd|sd|hdr|hdr10|dv|2160p|1080p|720p|480p|hevc|h\.?26[45]|x26[45]|""" +
            """web-?dl|webrip|bluray|brrip|multi|vostfr|vf|vo|sub|subs|dubbed|dual|aac|ac3|imax)\b"""
    )
    private val spaces = Regex("""\s+""")

    /** Result of [cleanTitle]. [alt] is set when a trailing number may be part of the title ("Blade Runner 2049"). */
    data class CleanTitle(val name: String, val year: String?, val alt: String?)

    /** Strips provider prefixes, quality tags and the year from an IPTV title. */
    fun cleanTitle(raw: String): CleanTitle {
        var s = raw.replace('_', ' ')
        repeat(2) { s = s.replace(leadingTag, "") }
        s = s.replace(episodeRe, "")
        s = s.replace(junkRe, " ")
        var year = yearInBrackets.findAll(s).lastOrNull()?.groupValues?.get(1)
        s = s.replace(bracketed, " ").replace(spaces, " ").trim().trim('-', ':', '|', '•', ' ')
        var alt: String? = null
        if (year == null) {
            yearAtEnd.find(s)?.let { m ->
                val stripped = s.substring(0, m.range.first).trim()
                if (stripped.isNotEmpty()) {
                    year = m.groupValues[1]
                    alt = s
                    s = stripped
                }
            }
        }
        return CleanTitle(s.ifBlank { raw.trim() }, year, alt)
    }

    // ------------------------------------------------------------------ lookups

    private fun parseResult(o: JSONObject, tvHint: Boolean?): TmdbInfo? {
        val tv = when (o.str("media_type")) {
            "tv" -> true
            "movie" -> false
            null -> tvHint ?: false
            else -> return null // person etc.
        }
        val date = o.str(if (tv) "first_air_date" else "release_date")
        return TmdbInfo(
            id = o.optInt("id"),
            tv = tv,
            title = o.str(if (tv) "name" else "title") ?: "",
            poster = img(o.str("poster_path"), "w342"),
            backdrop = img(o.str("backdrop_path"), "w1280"),
            plot = o.str("overview"),
            year = date?.take(4),
            rating = rating(o.optDouble("vote_average")),
        )
    }

    /**
     * Best TMDB match for [rawName]. [tv] = true for series, false for movies, null if unknown.
     * Returns null when nothing matches or the add-on is off. Never throws.
     */
    suspend fun find(rawName: String, tv: Boolean?, yearHint: String? = null): TmdbInfo? {
        if (!enabled) return null
        val clean = cleanTitle(rawName)
        val name = clean.name
        val year = yearHint?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) } ?: clean.year
        val cacheKey = "${tv}|${name.lowercase()}|$year"
        searchCache[cacheKey]?.let { return it.getOrNull() }
        val result = runCatching {
            suspend fun search(query: String, withYear: Boolean): List<TmdbInfo> {
                val q = "query=${enc(query)}&include_adult=false"
                val y = if (withYear) year else null
                val o = when (tv) {
                    true -> get("/search/tv", q + (y?.let { "&first_air_date_year=$it" } ?: ""))
                    false -> get("/search/movie", q + (y?.let { "&year=$it" } ?: ""))
                    null -> get("/search/multi", q)
                }
                val arr = o.optJSONArray("results") ?: return emptyList()
                return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseResult(it, tv) } }
            }

            val first = search(name, withYear = year != null)
            first.firstOrNull { year != null && it.year == year }
                ?: clean.alt?.let { search(it, withYear = false).firstOrNull() }
                ?: first.firstOrNull()
                // Years can differ by one between providers and TMDB; retry without the filter.
                ?: if (year != null) search(name, withYear = false).firstOrNull() else null
        }
        // Don't cache network failures so a later attempt can succeed.
        if (result.isSuccess) searchCache[cacheKey] = result
        return result.getOrNull()
    }

    private val topCache = ConcurrentHashMap<Boolean, List<TmdbInfo>>()
    private val imdbIds = ConcurrentHashMap<String, String>()

    /** TMDB's all-time top rated movies ([tv] = false) or shows. Never throws. */
    suspend fun topRated(tv: Boolean): List<TmdbInfo> {
        if (!enabled) return emptyList()
        topCache[tv]?.let { return it }
        val out = ArrayList<TmdbInfo>()
        for (page in 1..5) {
            val o = runCatching { get("/${if (tv) "tv" else "movie"}/top_rated", "page=$page") }.getOrNull() ?: break
            val arr = o.optJSONArray("results") ?: break
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { parseResult(it, tv) }?.let { out += it }
        }
        if (out.isNotEmpty()) topCache[tv] = out
        return out
    }

    /** IMDb id ("tt0111161") for a TMDB match, or null. Never throws. */
    suspend fun imdbId(info: TmdbInfo): String? {
        val key = "${info.tv}|${info.id}"
        imdbIds[key]?.let { return it.ifEmpty { null } }
        val id = runCatching {
            get("/${if (info.tv) "tv" else "movie"}/${info.id}/external_ids").str("imdb_id")
        }.getOrElse { return null }
        imdbIds[key] = id.orEmpty()
        return id
    }

    private val trendingCache = ConcurrentHashMap<Boolean, List<TmdbInfo>>()

    /** This week's trending movies ([tv] = false) or shows (true) on TMDB, most popular first. Never throws. */
    suspend fun trending(tv: Boolean): List<TmdbInfo> {
        if (!enabled) return emptyList()
        trendingCache[tv]?.let { return it }
        val out = ArrayList<TmdbInfo>()
        for (page in 1..3) {
            val o = runCatching { get("/trending/${if (tv) "tv" else "movie"}/week", "page=$page") }.getOrNull() ?: break
            val arr = o.optJSONArray("results") ?: break
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { parseResult(it, tv) }?.let { out += it }
        }
        if (out.isNotEmpty()) trendingCache[tv] = out
        return out
    }

    /** Full details (genres, cast, director, runtime) for a match from [find]. Never throws. */
    suspend fun details(info: TmdbInfo): TmdbInfo {
        val key = "${info.tv}|${info.id}"
        detailCache[key]?.let { return it }
        return runCatching {
            val lang = Locale.getDefault().language
            val o = get(
                if (info.tv) "/tv/${info.id}" else "/movie/${info.id}",
                "append_to_response=credits,images&include_image_language=$lang,en,null",
            )
            // Title logo: the user's language first, then English, then language-neutral.
            val logo = o.optJSONObject("images")?.optJSONArray("logos")?.let { arr ->
                val logos = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                (logos.firstOrNull { it.str("iso_639_1") == lang }
                    ?: logos.firstOrNull { it.str("iso_639_1") == "en" }
                    ?: logos.firstOrNull())?.str("file_path")
            }?.let { img(it, "w500") }
            val people = o.optJSONObject("credits")?.optJSONArray("cast")?.let { c ->
                (0 until minOf(c.length(), 16)).mapNotNull { c.optJSONObject(it) }.mapNotNull { p ->
                    val name = p.str("name") ?: return@mapNotNull null
                    CastMember(name, p.str("character"), img(p.str("profile_path"), "w185"))
                }
            }.orEmpty()
            val genres = o.optJSONArray("genres")?.let { g ->
                (0 until g.length()).mapNotNull { g.optJSONObject(it)?.str("name") }.take(3).joinToString(", ")
            }?.ifEmpty { null }
            val credits = o.optJSONObject("credits")
            val cast = credits?.optJSONArray("cast")?.let { c ->
                (0 until minOf(c.length(), 6)).mapNotNull { c.optJSONObject(it)?.str("name") }.joinToString(", ")
            }?.ifEmpty { null }
            val director = credits?.optJSONArray("crew")?.let { c ->
                (0 until c.length()).mapNotNull { c.optJSONObject(it) }
                    .filter { it.str("job") == "Director" }.mapNotNull { it.str("name") }.take(2).joinToString(", ")
            }?.ifEmpty { null }
            val minutes = if (info.tv) {
                o.optJSONArray("episode_run_time")?.optInt(0) ?: 0
            } else o.optInt("runtime")
            info.copy(
                poster = img(o.str("poster_path"), "w342") ?: info.poster,
                backdrop = img(o.str("backdrop_path"), "w1280") ?: info.backdrop,
                plot = o.str("overview") ?: info.plot,
                rating = rating(o.optDouble("vote_average")) ?: info.rating,
                genres = genres,
                cast = cast,
                director = director,
                runtime = if (minutes > 0) "${minutes / 60}h ${minutes % 60}m".removePrefix("0h ") else null,
                logo = logo,
                people = people,
                released = o.str(if (info.tv) "first_air_date" else "release_date"),
            ).also { detailCache[key] = it }
        }.getOrDefault(info)
    }

    /** Episode titles, descriptions and thumbnails for one season. Empty on failure. */
    suspend fun season(tvId: Int, season: Int): Map<Int, TmdbEpisode> {
        val key = "$tvId|$season"
        seasonCache[key]?.let { return it }
        return runCatching {
            val arr = get("/tv/$tvId/season/$season").optJSONArray("episodes")
            val out = HashMap<Int, TmdbEpisode>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val e = arr.optJSONObject(i) ?: continue
                    out[e.optInt("episode_number")] = TmdbEpisode(e.str("name"), e.str("overview"), img(e.str("still_path"), "w300"))
                }
            }
            out.also { seasonCache[key] = it }
        }.getOrDefault(emptyMap())
    }

    /** Poster for a card that has none. Never throws. */
    suspend fun posterFor(title: String, tv: Boolean?): String? = find(title, tv)?.poster
}
