package com.tiptv.app.data

import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** One subtitle file found on OpenSubtitles. */
data class SubtitleResult(
    val fileId: Long,
    val language: String,
    val release: String,
    val downloads: Int,
    val hearingImpaired: Boolean,
    val machineTranslated: Boolean,
)

/** What to search OpenSubtitles for. */
data class SubtitleQuery(
    val title: String,
    val year: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
)

/**
 * OpenSubtitles.com add-on (REST API v1). Needs the user's own API key; logging in is optional
 * but raises the daily download limit.
 */
object OpenSubtitles {
    private const val API = "https://api.opensubtitles.com/api/v1"
    private const val UA = "Slate v1.0"

    private var token: String? = null
    private var tokenFor: String? = null
    /** fileId -> (download link, when fetched). OpenSubtitles links stop working after a few hours. */
    private val links = ConcurrentHashMap<Long, Pair<String, Long>>()
    private const val LINK_TTL_MS = 2 * 3_600_000L

    val enabled: Boolean get() = Store.osApiKey.isNotBlank()

    fun reset() {
        token = null
        tokenFor = null
        links.clear()
    }

    private fun headers(key: String = Store.osApiKey, auth: Boolean = true): Map<String, String> {
        val m = linkedMapOf(
            "Api-Key" to key.trim(),
            "User-Agent" to UA,
            "Accept" to "application/json",
        )
        if (auth) token?.let { m["Authorization"] = "Bearer $it" }
        return m
    }

    /** Logs in when a username is set. Returns the account's remaining-downloads message, if any. */
    private suspend fun ensureLogin(key: String = Store.osApiKey, user: String = Store.osUser, pass: String = Store.osPassword) {
        if (user.isBlank()) {
            token = null
            return
        }
        val id = "$key|$user|$pass"
        if (token != null && tokenFor == id) return
        val body = JSONObject().put("username", user).put("password", pass).toString()
        val r = JSONObject(Http.postJson("$API/login", body, headers(key, auth = false)))
        token = r.str("token") ?: throw IOException("OpenSubtitles login failed")
        tokenFor = id
    }

    /** Checks the API key (and login, if given). Throws with a readable message on failure. */
    suspend fun verify(key: String, user: String, pass: String) {
        token = null
        tokenFor = null
        if (user.isNotBlank()) {
            ensureLogin(key, user, pass)
        } else {
            Http.getString("$API/infos/formats", headers(key, auth = false))
        }
    }

    /** Searches in [languages] (comma-separated ISO 639-1 codes, or blank for all). Best matches first. */
    suspend fun search(q: SubtitleQuery, languages: String, tmdbId: Int? = null): List<SubtitleResult> {
        // OpenSubtitles asks for parameters in alphabetical order, lower case.
        val params = sortedMapOf<String, String>()
        val clean = Tmdb.cleanTitle(q.title)
        val title = clean.name.lowercase()
        val year = q.year ?: clean.year
        if (languages.isNotBlank()) params["languages"] = languages.lowercase().replace(" ", "")
        if (q.season != null && q.episode != null) {
            params["season_number"] = q.season.toString()
            params["episode_number"] = q.episode.toString()
            if (tmdbId != null) params["parent_tmdb_id"] = tmdbId.toString() else params["query"] = title
            params["type"] = "episode"
        } else {
            if (tmdbId != null) params["tmdb_id"] = tmdbId.toString() else params["query"] = title
            year?.let { params["year"] = it }
            params["type"] = "movie"
        }
        val url = "$API/subtitles?" + params.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
        val data = JSONObject(Http.getString(url, headers(auth = false))).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<SubtitleResult>()
        for (i in 0 until data.length()) {
            val a = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
            val file = a.optJSONArray("files")?.optJSONObject(0) ?: continue
            val fileId = file.optLong("file_id")
            if (fileId <= 0) continue
            out += SubtitleResult(
                fileId = fileId,
                language = a.str("language") ?: "",
                release = a.str("release") ?: file.str("file_name") ?: "Subtitle",
                downloads = a.optInt("download_count"),
                hearingImpaired = a.optBoolean("hearing_impaired"),
                machineTranslated = a.optBoolean("machine_translated") || a.optBoolean("ai_translated"),
            )
        }
        return out.sortedWith(compareBy<SubtitleResult>({ it.machineTranslated }, { it.hearingImpaired }).thenByDescending { it.downloads })
    }

    /** Temporary download URL (.srt) for [fileId]. Counts against the account's daily quota. */
    suspend fun downloadLink(fileId: Long): String {
        links[fileId]?.let { (link, at) -> if (System.currentTimeMillis() - at < LINK_TTL_MS) return link }
        ensureLogin()
        val body = JSONObject().put("file_id", fileId).put("sub_format", "srt").toString()
        val r = JSONObject(Http.postJson("$API/download", body, headers()))
        val link = r.str("link") ?: throw IOException(r.str("message") ?: "OpenSubtitles download limit reached")
        links[fileId] = link to System.currentTimeMillis()
        return link
    }
}
