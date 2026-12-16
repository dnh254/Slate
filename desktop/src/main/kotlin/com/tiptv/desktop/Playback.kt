package com.tiptv.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tiptv.app.data.Channel
import com.tiptv.app.data.Episode
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Movie
import com.tiptv.app.data.Series
import com.tiptv.app.data.Store
import com.tiptv.app.data.VodItem
import com.tiptv.app.data.WatchEntry

/** What the player should play: a queue of movies/episodes, or a list of channels to zap through. */
sealed interface PlayRequest {
    data class Vod(val items: List<VodItem>, val index: Int, val resume: Boolean) : PlayRequest
    data class Live(val channels: List<Channel>, val index: Int) : PlayRequest
}

/** Opens and closes the player (it covers the whole window while playing). */
object Playback {
    var request by mutableStateOf<PlayRequest?>(null)
        private set

    fun playVod(items: List<VodItem>, index: Int = 0, resume: Boolean = true) {
        if (items.isEmpty()) return
        request = PlayRequest.Vod(items, index.coerceIn(0, items.lastIndex), resume)
    }

    fun playChannels(list: List<Channel>, index: Int) {
        if (list.isEmpty()) return
        request = PlayRequest.Live(list, index.coerceIn(0, list.lastIndex))
    }

    fun close() {
        request = null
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
