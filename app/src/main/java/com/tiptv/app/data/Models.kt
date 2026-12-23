package com.tiptv.app.data

enum class PlaylistType(val label: String) {
    XTREAM("Xtream Codes"),
    M3U("M3U playlist"),
    JELLYFIN("Jellyfin"),
    PLEX("Plex"),
    LOCAL("My files"),
}

/**
 * A content source. Field meaning depends on [type]:
 *  - XTREAM:   url = server, username/password = line credentials
 *  - M3U:      url = playlist URL
 *  - JELLYFIN: url = server, username/password = Jellyfin login
 *  - PLEX:     url = server, password = X-Plex-Token, username = server name (display only)
 */
data class Playlist(
    val id: String,
    val name: String,
    val type: PlaylistType,
    val url: String,
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
)

data class Category(val id: String, val name: String)

data class Channel(
    val id: String,
    val name: String,
    val logo: String?,
    val url: String,
    val categoryId: String,
    val epgId: String?,
    val num: Int,
    /** Days of catch-up (archive) the provider keeps for this channel; 0 = none. */
    val catchupDays: Int = 0,
    /** M3U catch-up mode ("default", "append", "shift", "flussonic", "xc"), null for Xtream. */
    val catchupType: String? = null,
    /** M3U catch-up URL template, if the playlist gives one. */
    val catchupSource: String? = null,
)

data class Movie(
    val id: String,
    val name: String,
    val poster: String?,
    val url: String,
    val categoryId: String,
    val rating: String? = null,
    val added: Long = 0,
    val year: String? = null,
    val plot: String? = null,
    val backdrop: String? = null,
    val genre: String? = null,
)

data class Series(
    val id: String,
    val name: String,
    val cover: String?,
    val categoryId: String,
    val plot: String? = null,
    val rating: String? = null,
    val added: Long = 0,
    val genre: String? = null,
    val year: String? = null,
    val backdrop: String? = null,
)

data class Episode(
    val id: String,
    val title: String,
    val season: Int,
    val episode: Int,
    val url: String,
    val plot: String? = null,
    val image: String? = null,
    val durationSec: Int = 0,
)

data class MovieDetail(
    val movie: Movie,
    val backdrop: String?,
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val duration: String?,
    val year: String?,
    val rating: String?,
    val poster: String? = null,
    /** TMDB id when the TMDB add-on found a match (used for subtitle search). */
    val tmdbId: Int? = null,
    /** Title logo image (transparent PNG), from TMDB. */
    val logo: String? = null,
    val people: List<CastMember> = emptyList(),
    /** Full release date, e.g. "2026-10-19". */
    val released: String? = null,
)

/** Someone in the cast, with their character and a photo when known. */
data class CastMember(val name: String, val role: String?, val photo: String?)

data class SeriesDetail(
    val series: Series,
    val backdrop: String?,
    val plot: String?,
    val cast: String?,
    val genre: String?,
    /** Season number -> episodes, in season order. */
    val seasons: Map<Int, List<Episode>>,
    val poster: String? = null,
    val year: String? = null,
    val rating: String? = null,
    val tmdbId: Int? = null,
    val logo: String? = null,
    val people: List<CastMember> = emptyList(),
    val released: String? = null,
    val runtime: String? = null,
)

data class Program(val title: String, val start: Long, val end: Long, val desc: String?)

/** Everything loaded from the active source. Plain class: identity equality keeps Compose keys cheap. */
class Library(
    val liveCategories: List<Category>,
    val channels: List<Channel>,
    val movieCategories: List<Category>,
    val movies: List<Movie>,
    val seriesCategories: List<Category>,
    val series: List<Series>,
    val m3uEpisodes: Map<String, List<Episode>> = emptyMap(),
    val epgUrl: String? = null,
    /** Xtream server's time zone (catch-up URLs use the server's local time). */
    val serverTimeZone: String? = null,
) {
    /** Longest catch-up window of any channel, in days (0 if none has catch-up). */
    val maxCatchupDays: Int by lazy { channels.maxOfOrNull { it.catchupDays } ?: 0 }
    val channelMap: Map<String, Channel> by lazy { channels.associateBy { it.id } }
    val movieMap: Map<String, Movie> by lazy { movies.associateBy { it.id } }
    val seriesMap: Map<String, Series> by lazy { series.associateBy { it.id } }
    val channelsByCategory: Map<String, List<Channel>> by lazy { channels.groupBy { it.categoryId } }
    val moviesByCategory: Map<String, List<Movie>> by lazy { movies.groupBy { it.categoryId } }
    val seriesByCategory: Map<String, List<Series>> by lazy { series.groupBy { it.categoryId } }
    val latestMovies: List<Movie> by lazy { movies.sortedByDescending { it.added } }
    val latestSeries: List<Series> by lazy { series.sortedByDescending { it.added } }
}

enum class MediaKind { LIVE, MOVIE, SERIES, EPISODE }

data class WatchEntry(
    val key: String,
    val kind: MediaKind,
    val title: String,
    val subtitle: String?,
    val image: String?,
    val url: String,
    val position: Long,
    val duration: Long,
    val updated: Long,
    val parentId: String? = null,
)

data class VodItem(
    val key: String,
    val kind: MediaKind,
    val title: String,
    val subtitle: String?,
    val image: String?,
    val url: String,
    val parentId: String?,
    val year: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val tmdbId: Int? = null,
)

/** A subtitle file served by Plex / Jellyfin next to the video (not embedded in it). */
data class ExternalSubtitle(val url: String, val language: String?, val label: String, val mimeType: String)

/** Playback state reported to Plex / Jellyfin. */
enum class PlayState { STARTED, PLAYING, PAUSED, STOPPED, FINISHED }

/** Categories holding a plugged-in drive's videos: shown in their own tab, not in Movies / Series. */
const val DRIVE_MOVIES = "local-drive-movies"
const val DRIVE_SERIES = "local-drive-series"

/** True for a category that belongs to the plugged-in drive. */
fun isDriveCategory(id: String) = id == DRIVE_MOVIES || id == DRIVE_SERIES
