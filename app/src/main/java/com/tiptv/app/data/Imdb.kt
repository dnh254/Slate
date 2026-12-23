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
    /**
     * key -> "7.8" (a rating), or "!<time>|t" / "!<time>|n" for "no rating found" at that time,
     * matched through TMDB (t) or by name (n). Misses are retried later (see [fresh]).
     */
    private val cache = ConcurrentHashMap<String, String>()
    private val gate = Semaphore(3)
    /** OMDb's daily quota was used up: pause lookups until this time. */
    @Volatile private var pausedUntil = 0L

    private const val DAY = 86_400_000L

    val enabled: Boolean get() = Store.omdbKey.isNotBlank()

    fun init(context: Context) {
        prefs = context.getSharedPreferences("imdb_ratings", Context.MODE_PRIVATE)
        prefs.all.forEach { (k, v) -> if (v is String) cache[k] = v }
    }

    private fun key(title: String, year: String?, tv: Boolean): String {
        val clean = Tmdb.cleanTitle(title)
        return (if (tv) "t|" else "m|") + clean.name.lowercase() + "|" + (year?.take(4) ?: clean.year ?: "")
    }

    /**
     * A cached value that's still good: the rating, "" for a recent miss, or null to look it up
     * again. Misses expire (a week via TMDB, two days by name), a name-only miss is retried as soon
     * as TMDB is on, and old-style misses ("") from earlier versions are retried once.
     */
    private fun fresh(v: String?): String? {
        if (v == null || v.isEmpty()) return null
        if (!v.startsWith("!")) return v
        val at = v.substring(1).substringBefore('|').toLongOrNull() ?: return null
        val viaTmdb = v.endsWith("|t")
        if (!viaTmdb && Tmdb.enabled) return null
        return if (System.currentTimeMillis() - at < (if (viaTmdb) 7 else 2) * DAY) "" else null
    }

    /** Rating already known on this device (no network). */
    fun cached(title: String, year: String?, tv: Boolean): String? =
        if (!enabled) null else fresh(cache[key(title, year, tv)])?.ifEmpty { null }

    /** IMDb rating ("7.8") for a title, or null when unknown / the add-on is off. Never throws. */
    suspend fun rating(title: String, year: String?, tv: Boolean): String? {
        if (!enabled || System.currentTimeMillis() < pausedUntil) return null
        val k = key(title, year, tv)
        fresh(cache[k])?.let { return it.ifEmpty { null } }
        return gate.withPermit {
            fresh(cache[k])?.let { return@withPermit it.ifEmpty { null } }
            val (r, viaTmdb) = runCatching { lookup(title, year, tv) }.getOrElse { return@withPermit null } // not cached: retry later
            val v = r ?: "!${System.currentTimeMillis()}|${if (viaTmdb) "t" else "n"}"
            cache[k] = v
            prefs.edit().putString(k, v).apply()
            r
        }
    }

    /** The rating (or null if OMDb has none) and whether the title was matched exactly through TMDB. */
    private suspend fun lookup(title: String, year: String?, tv: Boolean): Pair<String?, Boolean> {
        val clean = Tmdb.cleanTitle(title)
        val y = year?.take(4)?.takeIf { it.length == 4 } ?: clean.year
        val imdbId = if (Tmdb.enabled) Tmdb.find(title, tv, y)?.let { Tmdb.imdbId(it) } else null
        if (imdbId != null) return query("i=$imdbId") to true
        fun byName(withYear: Boolean) = buildString {
            append("t=").append(URLEncoder.encode(clean.name, "UTF-8"))
            append("&type=").append(if (tv) "series" else "movie")
            if (withYear && y != null) append("&y=").append(y)
        }
        // Providers' years are often a year off from IMDb's: try without the year too.
        val r = query(byName(true)) ?: if (y != null) query(byName(false)) else null
        return r to false
    }

    private suspend fun query(q: String): String? {
        val o = get("$API?apikey=${URLEncoder.encode(Store.omdbKey.trim(), "UTF-8")}&$q")
        if (o.optString("Response") != "True") {
            val err = o.optString("Error")
            if (err.contains("limit", ignoreCase = true)) {
                pausedUntil = System.currentTimeMillis() + 60 * 60_000L // daily quota used up: try again in an hour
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
        pausedUntil = 0L
    }

    fun clearCache() {
        cache.clear()
        prefs.edit().clear().apply()
        pausedUntil = 0L
    }
}
