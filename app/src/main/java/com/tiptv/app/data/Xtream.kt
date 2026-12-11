package com.tiptv.app.data

import android.util.Base64
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

/** Null-safe string read that treats JSON null, "" and "null" as missing. */
internal fun JSONObject.str(key: String): String? {
    val v = opt(key) ?: return null
    if (v == JSONObject.NULL) return null
    val s = v.toString().trim()
    return if (s.isEmpty() || s == "null") null else s
}

/** Xtream servers sometimes return an object keyed by index instead of an array. */
internal fun parseArray(text: String): JSONArray {
    val t = text.trim()
    if (t.isEmpty()) return JSONArray()
    return when (val v = JSONTokener(t).nextValue()) {
        is JSONArray -> v
        is JSONObject -> {
            val a = JSONArray()
            val keys = v.keys()
            while (keys.hasNext()) v.optJSONObject(keys.next())?.let { a.put(it) }
            a
        }
        else -> JSONArray()
    }
}

internal fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

/** Percent-encodes one URL path segment (spaces as %20, not "+"). */
internal fun encPath(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** Adds a scheme and strips any path the user pasted (player_api.php, get.php, …). */
fun normalizeServer(input: String): String {
    var s = input.trim()
    if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
    val cut = listOf("/player_api.php", "/get.php", "/xmltv.php", "/web/", "/web/index.html")
        .map { s.indexOf(it, ignoreCase = true) }
        .filter { it > 0 }
        .minOrNull()
    if (cut != null) s = s.substring(0, cut)
    return s.trimEnd('/')
}

class XtreamApi(private val p: Playlist) {
    private val base = normalizeServer(p.url)
    private val user = enc(p.username)
    private val pass = enc(p.password)

    private fun api(action: String?, extra: String = ""): String =
        "$base/player_api.php?username=$user&password=$pass" +
            (if (action != null) "&action=$action" else "") + extra

    val xmltvUrl: String get() = "$base/xmltv.php?username=$user&password=$pass"

    private fun liveUrl(id: String, ext: String) = "$base/live/${encPath(p.username)}/${encPath(p.password)}/$id.$ext"
    private fun movieUrl(id: String, ext: String) = "$base/movie/${encPath(p.username)}/${encPath(p.password)}/$id.$ext"
    private fun episodeUrl(id: String, ext: String) = "$base/series/${encPath(p.username)}/${encPath(p.password)}/$id.$ext"

    /** Signs in; returns the server's time zone if it reports one. */
    suspend fun authenticate(): String? {
        val text = Http.getString(api(null))
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            throw IllegalStateException("This doesn't look like an Xtream Codes server")
        }
        val info = obj.optJSONObject("user_info")
            ?: throw IllegalStateException("Unexpected response from server")
        if (info.optInt("auth", 0) != 1) throw IllegalStateException("Login failed – check username and password")
        val status = info.str("status")
        if (status != null && !status.equals("Active", ignoreCase = true)) {
            throw IllegalStateException("Account status: $status")
        }
        return obj.optJSONObject("server_info")?.str("timezone")
    }

    private fun categories(arr: JSONArray): List<Category> {
        val out = ArrayList<Category>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.str("category_id") ?: continue
            out += Category(id, o.str("category_name") ?: "Untitled")
        }
        return out
    }

    suspend fun load(liveExt: String, progress: (String) -> Unit): Library = coroutineScope {
        progress("Signing in…")
        val timeZone = authenticate()
        progress("Downloading channels, movies and series…")
        val lc = async { Http.getString(api("get_live_categories")) }
        val ls = async { Http.getString(api("get_live_streams")) }
        val vc = async { Http.getString(api("get_vod_categories")) }
        val vs = async { Http.getString(api("get_vod_streams")) }
        val sc = async { Http.getString(api("get_series_categories")) }
        val ss = async { Http.getString(api("get_series")) }

        val liveCats = categories(parseArray(lc.await()))
        progress("Processing channels…")
        val liveArr = parseArray(ls.await())
        val channels = ArrayList<Channel>(liveArr.length())
        for (i in 0 until liveArr.length()) {
            val o = liveArr.optJSONObject(i) ?: continue
            val id = o.str("stream_id") ?: continue
            channels += Channel(
                id = id,
                name = o.str("name") ?: "Channel $id",
                logo = o.str("stream_icon"),
                url = liveUrl(id, liveExt),
                categoryId = o.str("category_id") ?: "",
                epgId = o.str("epg_channel_id"),
                num = o.str("num")?.toIntOrNull() ?: (i + 1),
                catchupDays = if (o.str("tv_archive") == "1") (o.str("tv_archive_duration")?.toIntOrNull() ?: 1).coerceIn(1, 30) else 0,
            )
        }

        val movieCats = categories(parseArray(vc.await()))
        progress("Processing movies…")
        val vodArr = parseArray(vs.await())
        val movies = ArrayList<Movie>(vodArr.length())
        for (i in 0 until vodArr.length()) {
            val o = vodArr.optJSONObject(i) ?: continue
            val id = o.str("stream_id") ?: continue
            val name = o.str("name") ?: "Movie $id"
            movies += Movie(
                id = id,
                name = name,
                poster = o.str("stream_icon"),
                url = movieUrl(id, o.str("container_extension") ?: "mp4"),
                categoryId = o.str("category_id") ?: "",
                rating = o.str("rating")?.takeIf { it != "0" },
                added = o.str("added")?.toLongOrNull() ?: 0L,
                year = o.str("year") ?: yearFrom(name),
            )
        }

        val seriesCats = categories(parseArray(sc.await()))
        progress("Processing series…")
        val serArr = parseArray(ss.await())
        val series = ArrayList<Series>(serArr.length())
        for (i in 0 until serArr.length()) {
            val o = serArr.optJSONObject(i) ?: continue
            val id = o.str("series_id") ?: continue
            series += Series(
                id = id,
                name = o.str("name") ?: "Series $id",
                cover = o.str("cover"),
                categoryId = o.str("category_id") ?: "",
                plot = o.str("plot"),
                rating = o.str("rating")?.takeIf { it != "0" },
                added = o.str("last_modified")?.toLongOrNull() ?: 0L,
                genre = o.str("genre"),
                year = o.str("releaseDate")?.take(4) ?: o.str("release_date")?.take(4),
            )
        }

        Library(liveCats, channels, movieCats, movies, seriesCats, series, serverTimeZone = timeZone)
    }

    /** Timeshift (catch-up) URL for [streamId] starting at [startMs], [minutes] long. */
    fun timeshiftUrl(streamId: String, startMs: Long, minutes: Long, timeZone: String?): String {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US)
        timeZone?.let { fmt.timeZone = java.util.TimeZone.getTimeZone(it) }
        return "$base/timeshift/${encPath(p.username)}/${encPath(p.password)}/$minutes/${fmt.format(java.util.Date(startMs))}/$streamId.ts"
    }

    /** Full guide for one channel, including past shows (for catch-up). */
    suspend fun fullEpg(streamId: String): List<Program> {
        val o = JSONObject(Http.getString(api("get_simple_data_table", "&stream_id=$streamId")))
        val arr = o.optJSONArray("epg_listings") ?: return emptyList()
        val out = ArrayList<Program>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val start = e.str("start_timestamp")?.toLongOrNull() ?: continue
            val end = e.str("stop_timestamp")?.toLongOrNull() ?: continue
            out += Program(b64(e.str("title")) ?: "", start * 1000, end * 1000, b64(e.str("description")))
        }
        return out.distinctBy { it.start }.sortedBy { it.start }
    }

    suspend fun movieDetail(m: Movie): MovieDetail {
        val o = JSONObject(Http.getString(api("get_vod_info", "&vod_id=${m.id}")))
        val info = o.optJSONObject("info") ?: JSONObject()
        return MovieDetail(
            movie = m,
            backdrop = firstBackdrop(info),
            plot = info.str("plot") ?: info.str("description"),
            genre = info.str("genre"),
            cast = info.str("cast") ?: info.str("actors"),
            director = info.str("director"),
            duration = info.str("duration"),
            year = info.str("releasedate")?.take(4) ?: m.year,
            rating = info.str("rating")?.takeIf { it != "0" } ?: m.rating,
        )
    }

    suspend fun seriesDetail(s: Series): SeriesDetail {
        val o = JSONObject(Http.getString(api("get_series_info", "&series_id=${s.id}")))
        val info = o.optJSONObject("info") ?: JSONObject()
        val seasons = sortedMapOf<Int, MutableList<Episode>>()

        fun addEpisode(e: JSONObject, seasonHint: Int) {
            val id = e.str("id") ?: return
            val season = e.str("season")?.toIntOrNull() ?: seasonHint
            val num = e.str("episode_num")?.toIntOrNull() ?: 0
            val ei = e.optJSONObject("info")
            seasons.getOrPut(season) { mutableListOf() } += Episode(
                id = id,
                title = e.str("title") ?: "Episode $num",
                season = season,
                episode = num,
                url = episodeUrl(id, e.str("container_extension") ?: "mp4"),
                plot = ei?.str("plot"),
                image = ei?.str("movie_image"),
                durationSec = ei?.str("duration_secs")?.toIntOrNull() ?: 0,
            )
        }

        when (val eps = o.opt("episodes")) {
            is JSONObject -> {
                val keys = eps.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = eps.optJSONArray(k) ?: continue
                    for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { addEpisode(it, k.toIntOrNull() ?: 1) }
                }
            }
            is JSONArray -> for (i in 0 until eps.length()) {
                val inner = eps.optJSONArray(i)
                if (inner != null) {
                    for (j in 0 until inner.length()) inner.optJSONObject(j)?.let { addEpisode(it, i + 1) }
                } else {
                    eps.optJSONObject(i)?.let { addEpisode(it, 1) }
                }
            }
        }

        return SeriesDetail(
            series = s,
            backdrop = firstBackdrop(info) ?: s.backdrop,
            plot = info.str("plot") ?: s.plot,
            cast = info.str("cast"),
            genre = info.str("genre") ?: s.genre,
            seasons = seasons.mapValues { (_, list) -> list.sortedBy { it.episode } },
        )
    }

    suspend fun shortEpg(streamId: String): List<Program> {
        val o = JSONObject(Http.getString(api("get_short_epg", "&stream_id=$streamId&limit=8")))
        val arr = o.optJSONArray("epg_listings") ?: return emptyList()
        val out = ArrayList<Program>()
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val start = e.str("start_timestamp")?.toLongOrNull() ?: continue
            val end = e.str("stop_timestamp")?.toLongOrNull() ?: continue
            out += Program(b64(e.str("title")) ?: "", start * 1000, end * 1000, b64(e.str("description")))
        }
        return out.sortedBy { it.start }
    }

    private fun firstBackdrop(info: JSONObject): String? = when (val v = info.opt("backdrop_path")) {
        is JSONArray -> (0 until v.length()).map { v.optString(it) }.firstOrNull { it.isNotBlank() && it != "null" }
        is String -> v.takeIf { it.isNotBlank() && it != "null" }
        else -> null
    }

    private fun b64(s: String?): String? = s?.let {
        try {
            String(Base64.decode(it, Base64.DEFAULT), Charsets.UTF_8)
        } catch (e: Exception) {
            it
        }
    }

    companion object {
        private val yearRe = Regex("""\((19|20)\d{2}\)""")
        fun yearFrom(name: String): String? = yearRe.find(name)?.value?.trim('(', ')')
    }
}
