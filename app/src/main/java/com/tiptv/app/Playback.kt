package com.tiptv.app

import android.content.Context
import android.content.Intent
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
    var queue: List<VodItem> = emptyList()
    var queueIndex = 0

    /** Catch-up show to start with instead of the live stream (consumed by the player). */
    var pendingCatchup: Program? = null

    fun playChannels(context: Context, list: List<Channel>, index: Int, catchup: Program? = null) {
        if (list.isEmpty()) return
        channels = list
        channelIndex = index.coerceIn(0, list.lastIndex)
        pendingCatchup = catchup
        context.startActivity(
            Intent(context, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_LIVE, true)
        )
    }

    fun playVod(context: Context, items: List<VodItem>, index: Int = 0, resume: Boolean = true) {
        if (items.isEmpty()) return
        queue = items
        queueIndex = index.coerceIn(0, items.lastIndex)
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
