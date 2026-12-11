package com.tiptv.app.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * IMDb ratings add-on, through OMDb (omdbapi.com, free key with 1,000 lookups a day).
 * The title is matched to its IMDb id through TMDB when that add-on is on (exact), otherwise
 * by name and year. Results are kept on the device, so each title is looked up only once.
 */
object Imdb {
    private const val API = "https://www.omdbapi.com/"
    private lateinit var prefs: SharedPreferences
    private val cache = ConcurrentHashMap<String, String>() // key -> "7.8", or "" for "no rating"
    private val gate = Semaphore(3)
    @Volatile private var limited = false

    val enabled: Boolean get() = Store.omdbKey.isNotBlank()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("imdb_ratings", Context.MODE_PRIVATE)
        prefs.all.forEach { (k, v) -> if (v is String) cache[k] = v }
    }

    private fun key(title: String, year: String?, tv: Boolean): String {
        val clean = Tmdb.cleanTitle(title)
        return (if (tv) "t|" else "m|") + clean.name.lowercase() + "|" + (year?.take(4) ?: clean.year ?: "")
    }

    /** Rating already known on this device (no network). */
    fun cached(title: String, year: String?, tv: Boolean): String? =
        if (!enabled) null else cache[key(title, year, tv)]?.ifEmpty { null }

    /** IMDb rating ("7.8") for a title, or null when unknown / the add-on is off. Never throws. */
    suspend fun rating(title: String, year: String?, tv: Boolean): String? {
        if (!enabled || limited) return null
        val k = key(title, year, tv)
        cache[k]?.let { return it.ifEmpty { null } }
        return gate.withPermit {
            cache[k]?.let { return@withPermit it.ifEmpty { null } }
            val r = runCatching { lookup(title, year, tv) }.getOrElse { return@withPermit null } // not cached: retry later
            cache[k] = r.orEmpty()
            prefs.edit().putString(k, r.orEmpty()).apply()
            r
        }
    }

    private suspend fun lookup(title: String, year: String?, tv: Boolean): String? {
        val clean = Tmdb.cleanTitle(title)
        val y = year?.take(4)?.takeIf { it.length == 4 } ?: clean.year
        val imdbId = if (Tmdb.enabled) Tmdb.find(title, tv, y)?.let { Tmdb.imdbId(it) } else null
        val q = if (imdbId != null) "i=$imdbId" else buildString {
            append("t=").append(URLEncoder.encode(clean.name, "UTF-8"))
            append("&type=").append(if (tv) "series" else "movie")
            if (y != null) append("&y=").append(y)
        }
        val o = get("$API?apikey=${URLEncoder.encode(Store.omdbKey.trim(), "UTF-8")}&$q")
        if (o.optString("Response") != "True") {
            val err = o.optString("Error")
            if (err.contains("limit", ignoreCase = true)) {
                limited = true // daily quota used up: stop until the app restarts
                throw IOException(err)
            }
            if (err.contains("API key", ignoreCase = true)) throw IOException(err)
            return null // genuinely not found
        }
        return o.optString("imdbRating").takeIf { it.isNotBlank() && it != "N/A" }
    }

    private suspend fun get(url: String): JSONObject = withContext(Dispatchers.IO) {
        JSONObject(Http.getString(url))
    }

    /** Throws with a readable message if OMDb rejects [key]. */
    suspend fun verify(key: String) {
        val o = get("$API?apikey=${URLEncoder.encode(key.trim(), "UTF-8")}&i=tt0111161")
        if (o.optString("Response") != "True") throw IOException(o.optString("Error").ifBlank { "Key not accepted" })
        limited = false
    }

    fun clearCache() {
        cache.clear()
        prefs.edit().clear().apply()
        limited = false
    }
}
