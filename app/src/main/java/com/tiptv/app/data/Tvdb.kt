package com.tiptv.app.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** What TheTVDB knows about a show or film. Image fields are full URLs. */
data class TvdbInfo(
    val id: String,
    val tv: Boolean,
    val title: String,
    val poster: String?,
    val backdrop: String?,
    val plot: String?,
    val year: String?,
    val genres: String? = null,
)

/** One episode from TheTVDB's default (aired) order. */
data class TvdbEpisode(val season: Int, val number: Int, val name: String?, val plot: String?, val still: String?)

/**
 * TheTVDB add-on (API v4): the reference for TV episode listings, plus titles, plots and artwork
 * for shows and films. Needs a TVDB API key; a subscriber PIN only if the key requires one.
 * Every call is cached and never throws to callers (null / empty on failure).
 */
object Tvdb {
    private const val API = "https://api4.thetvdb.com/v4"

    private val authLock = Mutex()
    @Volatile private var token: String? = null
    private val searchCache = ConcurrentHashMap<String, Result<TvdbInfo?>>()
    private val detailCache = ConcurrentHashMap<String, TvdbInfo>()
    private val episodeCache = ConcurrentHashMap<String, List<TvdbEpisode>>()

    val enabled: Boolean get() = Store.tvdbKey.isNotBlank()

    fun reset() {
        token = null
        searchCache.clear()
        detailCache.clear()
        episodeCache.clear()
    }

    private val lang: String get() = "eng"

    private suspend fun login(key: String = Store.tvdbKey, pin: String = Store.tvdbPin): String {
        val body = JSONObject().put("apikey", key.trim())
        if (pin.isNotBlank()) body.put("pin", pin.trim())
        val o = JSONObject(Http.postJson("$API/login", body.toString()))
        return o.optJSONObject("data")?.optString("token")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("TVDB login failed")
    }

    private suspend fun auth(): String = token ?: authLock.withLock { token ?: login().also { token = it } }

    private suspend fun get(path: String): JSONObject {
        val headers = { t: String -> mapOf("Authorization" to "Bearer $t", "Accept" to "application/json") }
        return try {
            JSONObject(Http.getString(API + path, headers(auth())))
        } catch (e: HttpException) {
            if (e.code != 401) throw e
            token = null // expired: sign in again once
            JSONObject(Http.getString(API + path, headers(auth())))
        }
    }

    /** Throws with a readable message if TVDB rejects [key] / [pin]. */
    suspend fun verify(key: String, pin: String) {
        login(key, pin)
    }

    private fun JSONObject.s(k: String): String? = optString(k).takeIf { has(k) && !isNull(k) && it.isNotBlank() && it != "null" }

    /** Best match for a title. [tv] = true for shows, false for films. */
    suspend fun find(rawName: String, tv: Boolean, yearHint: String? = null): TvdbInfo? {
        if (!enabled) return null
        val clean = Tmdb.cleanTitle(rawName)
        val year = yearHint?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) } ?: clean.year
        val cacheKey = "$tv|${clean.name.lowercase()}|$year"
        searchCache[cacheKey]?.let { return it.getOrNull() }
        val result = runCatching {
            suspend fun search(withYear: Boolean): List<JSONObject> {
                val q = "query=${enc(clean.name)}&type=${if (tv) "series" else "movie"}&limit=10" +
                    (if (withYear && year != null) "&year=$year" else "")
                val arr = get("/search?$q").optJSONArray("data") ?: JSONArray()
                return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            }
            val hits = search(withYear = year != null).ifEmpty { if (year != null) search(withYear = false) else emptyList() }
            val o = hits.firstOrNull { year != null && it.s("year") == year } ?: hits.firstOrNull() ?: return@runCatching null
            val translatedName = o.optJSONObject("translations")?.s(lang)
            val translatedPlot = o.optJSONObject("overviews")?.s(lang)
            TvdbInfo(
                id = o.s("tvdb_id") ?: o.s("id")?.substringAfter('-') ?: return@runCatching null,
                tv = tv,
                title = translatedName ?: o.s("name") ?: clean.name,
                poster = o.s("image_url") ?: o.s("thumbnail"),
                backdrop = null,
                plot = translatedPlot ?: o.s("overview"),
                year = o.s("year"),
            )
        }
        if (result.isSuccess) searchCache[cacheKey] = result
        return result.getOrNull()
    }

    /** Adds backdrop, genres and the English plot to a [find] result. */
    suspend fun details(info: TvdbInfo): TvdbInfo {
        val key = "${info.tv}|${info.id}"
        detailCache[key]?.let { return it }
        val kind = if (info.tv) "series" else "movies"
        val d = runCatching {
            val o = get("/$kind/${info.id}/extended?meta=translations").optJSONObject("data") ?: return@runCatching info
            // Artwork type 3 = show background, 15 = movie background.
            val arts = o.optJSONArray("artworks") ?: JSONArray()
            val backdrop = (0 until arts.length()).mapNotNull { arts.optJSONObject(it) }
                .filter { it.optInt("type") == 3 || it.optInt("type") == 15 }
                .maxByOrNull { it.optDouble("score", 0.0) }?.s("image")
            val genres = o.optJSONArray("genres")?.let { g ->
                (0 until g.length()).mapNotNull { g.optJSONObject(it)?.s("name") }.take(3).joinToString(", ")
            }?.ifEmpty { null }
            val plot = o.optJSONObject("translations")?.optJSONArray("overviewTranslations")?.let { t ->
                (0 until t.length()).mapNotNull { t.optJSONObject(it) }.firstOrNull { it.s("language") == lang }?.s("overview")
            }
            info.copy(
                backdrop = backdrop ?: info.backdrop,
                genres = genres,
                plot = plot ?: info.plot,
                poster = info.poster ?: o.s("image"),
            )
        }.getOrDefault(info)
        detailCache[key] = d
        return d
    }

    /** All episodes of a show in aired order, with English titles / plots where TVDB has them. */
    suspend fun episodes(seriesId: String): List<TvdbEpisode> {
        episodeCache[seriesId]?.let { return it }
        val out = ArrayList<TvdbEpisode>()
        val ok = runCatching {
            var page = 0
            while (page < 10) {
                val o = get("/series/$seriesId/episodes/default/$lang?page=$page")
                val eps = o.optJSONObject("data")?.optJSONArray("episodes") ?: break
                for (i in 0 until eps.length()) {
                    val e = eps.optJSONObject(i) ?: continue
                    out += TvdbEpisode(
                        season = e.optInt("seasonNumber"),
                        number = e.optInt("number"),
                        name = e.s("name"),
                        plot = e.s("overview"),
                        still = e.s("image"),
                    )
                }
                if (o.optJSONObject("links")?.s("next") == null) break
                page++
            }
        }.isSuccess
        if (ok) episodeCache[seriesId] = out
        return out
    }
}
