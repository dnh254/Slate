package com.tiptv.app

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.tiptv.app.data.Library
import org.json.JSONArray
import org.json.JSONObject
import com.tiptv.app.data.Channel
import com.tiptv.app.data.Episode
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Program
import com.tiptv.app.data.Series
import com.tiptv.app.data.Store
import com.tiptv.app.data.VodItem
import com.tiptv.app.data.WatchEntry

/** Hands a play queue to [PlayerActivity] (lists can be too large for Intent extras). */
object Playback {
    var channels: List<Channel> = emptyList()
    var channelIndex = 0
        set(v) {
            field = v
            prefs?.edit()?.putInt("channelIndex", v)?.apply()
        }
    var queue: List<VodItem> = emptyList()
    var queueIndex = 0
        set(v) {
            field = v
            prefs?.edit()?.putInt("queueIndex", v)?.apply()
        }

    // What's playing is also kept on disk, so if Android closes the app in the background the
    // player can pick up again when it's recreated instead of closing.
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    }

    private fun saveLive() {
        prefs?.edit()
            ?.putString("mode", "live")
            ?.putString("source", Store.active?.id)
            ?.putString("channels", channels.joinToString("\n") { it.id })
            ?.putInt("channelIndex", channelIndex)
            ?.apply()
    }

    private fun saveVod() {
        val a = JSONArray()
        queue.forEach { v ->
            a.put(
                JSONObject().put("key", v.key).put("kind", v.kind.name).put("title", v.title)
                    .put("subtitle", v.subtitle).put("image", v.image).put("url", v.url).put("parentId", v.parentId)
                    .put("year", v.year).put("season", v.season).put("episode", v.episode).put("tmdbId", v.tmdbId)
            )
        }
        prefs?.edit()?.putString("mode", "vod")?.putString("queue", a.toString())?.putInt("queueIndex", queueIndex)?.apply()
    }

    /** True when a live session was saved for the current source (it needs the library to restore). */
    fun hasSavedLive(): Boolean = prefs?.getString("mode", null) == "live" && prefs?.getString("source", null) == Store.active?.id

    /** Rebuilds the channel list of the saved live session from [lib]. */
    fun restoreLive(lib: Library): Boolean {
        val p = prefs ?: return false
        val ids = p.getString("channels", "").orEmpty().split('\n').filter { it.isNotBlank() }
        val list = ids.mapNotNull { lib.channelMap[it] }
        if (list.isEmpty()) return false
        channels = list
        channelIndex = p.getInt("channelIndex", 0).coerceIn(0, list.lastIndex)
        return true
    }

    /** Restores the saved movie / episode queue. */
    fun restoreVod(): Boolean {
        val p = prefs ?: return false
        if (p.getString("mode", null) != "vod") return false
        val a = runCatching { JSONArray(p.getString("queue", "[]")) }.getOrNull() ?: return false
        val items = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                VodItem(
                    key = o.getString("key"),
                    kind = MediaKind.valueOf(o.getString("kind")),
                    title = o.optString("title"),
                    subtitle = o.optString("subtitle").takeIf { o.has("subtitle") && !o.isNull("subtitle") },
                    image = o.optString("image").takeIf { o.has("image") && !o.isNull("image") },
                    url = o.optString("url"),
                    parentId = o.optString("parentId").takeIf { o.has("parentId") && !o.isNull("parentId") },
                    year = o.optString("year").takeIf { o.has("year") && !o.isNull("year") },
                    season = if (o.has("season") && !o.isNull("season")) o.optInt("season") else null,
                    episode = if (o.has("episode") && !o.isNull("episode")) o.optInt("episode") else null,
                    tmdbId = if (o.has("tmdbId") && !o.isNull("tmdbId")) o.optInt("tmdbId") else null,
                )
            }.getOrNull()
        }
        if (items.isEmpty()) return false
        queue = items
        queueIndex = p.getInt("queueIndex", 0).coerceIn(0, items.lastIndex)
        return true
    }

    /** Catch-up show to start with instead of the live stream (consumed by the player). */
    var pendingCatchup: Program? = null

    fun playChannels(context: Context, list: List<Channel>, index: Int, catchup: Program? = null) {
        if (list.isEmpty()) return
        channels = list
        channelIndex = index.coerceIn(0, list.lastIndex)
        pendingCatchup = catchup
        saveLive()
        context.startActivity(
            Intent(context, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true)
        )
    }

    fun playVod(context: Context, items: List<VodItem>, index: Int = 0, resume: Boolean = true) {
        if (items.isEmpty()) return
        queue = items
        queueIndex = index.coerceIn(0, items.lastIndex)
        saveVod()
        context.startActivity(
            Intent(context, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_LIVE, false)
                .putExtra(PlayerActivity.EXTRA_RESUME, resume)
        )
    }

    fun movieItem(m: Movie, tmdbId: Int? = null, backdrop: String? = null) = VodItem(
        key = Store.key(MediaKind.MOVIE, m.id),
        kind = MediaKind.MOVIE,
        title = m.name,
        subtitle = m.year,
        image = m.backdrop ?: backdrop ?: m.poster,
        url = m.url,
        parentId = null,
        year = m.year,
        tmdbId = tmdbId,
    )

    fun episodeItem(s: Series, e: Episode, tmdbId: Int? = null) = VodItem(
        key = Store.key(MediaKind.EPISODE, e.id),
        kind = MediaKind.EPISODE,
        title = s.name,
        subtitle = "S${e.season} E${e.episode} · ${e.title}",
        image = e.image ?: s.backdrop ?: s.cover,
        url = e.url,
        parentId = s.id,
        year = s.year,
        season = e.season,
        episode = e.episode,
        tmdbId = tmdbId,
    )

    private val seasonEpisode = Regex("""^S(\d+)\s*E(\d+)""")

    fun entryItem(w: WatchEntry): VodItem {
        val m = if (w.kind == MediaKind.EPISODE) w.subtitle?.let { seasonEpisode.find(it) } else null
        return VodItem(
            w.key, w.kind, w.title, w.subtitle, w.image, w.url, w.parentId,
            year = if (w.kind == MediaKind.MOVIE) w.subtitle?.takeIf { it.length == 4 && it.all(Char::isDigit) } else null,
            season = m?.groupValues?.get(1)?.toIntOrNull(),
            episode = m?.groupValues?.get(2)?.toIntOrNull(),
        )
    }
}
