package com.tiptv.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface LoadState {
    data object Idle : LoadState
    data class Loading(val message: String) : LoadState
    data object Ready : LoadState
    data class Failed(val message: String) : LoadState
}

/** In-memory library for the active source, plus EPG. */
object Repo {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var library by mutableStateOf<Library?>(null); private set
    var state by mutableStateOf<LoadState>(LoadState.Idle); private set
    var epg by mutableStateOf<Map<String, List<Program>>>(emptyMap()); private set
    var epgStatus by mutableStateOf(""); private set

    /** Name of the plugged-in drive while its videos are loaded (it gets its own tab), else null. */
    val driveLabel: String?
        get() = library?.let { l ->
            l.movieCategories.firstOrNull { it.id == DRIVE_MOVIES }?.name
                ?: l.seriesCategories.firstOrNull { it.id == DRIVE_SERIES }?.name
        }
    val shortEpg = mutableStateMapOf<String, List<Program>>()

    private var server: MediaServerApi? = null
    /** The source's own library, before the plugged-in drive is added to it. */
    var baseLibrary: Library? = null
        private set
    private val movieDetails = HashMap<String, MovieDetail>()
    private val seriesDetails = HashMap<String, SeriesDetail>()
    private var loadJob: Job? = null
    private var loadGen = 0
    /** When a short-EPG request came back empty; retried after a while instead of never. */
    private val shortEpgEmptyAt = HashMap<String, Long>()
    private var epgJob: Job? = null

    fun reload() {
        loadJob?.cancel()
        epgJob?.cancel()
        library = null
        baseLibrary = null
        server = null
        epg = emptyMap()
        epgStatus = ""
        shortEpg.clear()
        shortEpgEmptyAt.clear()
        movieDetails.clear()
        seriesDetails.clear()

        val p = Store.active
        if (p == null) {
            state = LoadState.Idle
            return
        }
        state = LoadState.Loading("Connecting…")
        val gen = ++loadGen
        loadJob = scope.launch {
            try {
                val base = withContext(Dispatchers.IO) {
                    // Progress text only from the load that's still current (not one that was replaced).
                    fetch(p) { msg -> scope.launch { if (gen == loadGen && state is LoadState.Loading) state = LoadState.Loading(msg) } }
                }
                val lib = withContext(Dispatchers.IO) { withDriveFor(base, p) }
                baseLibrary = base
                library = lib
                state = LoadState.Ready
                loadEpg(p, lib)
                syncServerProgress()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                state = LoadState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Adds videos from a plugged-in drive (Settings → Your drive) as a category at the top of Movies and Series. */
    private fun withDriveFor(base: Library, p: Playlist): Library {
        if (p.type == PlaylistType.LOCAL || !Store.driveInLibrary || !LocalFiles.hasPermission()) return base
        val root = Store.driveRoot
        val drive = runCatching { LocalFiles.load(root, {}, removableOnly = root.isBlank()) }.getOrNull() ?: return base
        val drives = LocalFiles.drives()
        val label = drives.firstOrNull { root.isNotBlank() && it.path == root }?.name
            ?: drives.filter { it.removable }.singleOrNull()?.name
            ?: "My drive"
        return base.withDrive(drive, label)
    }

    /** A drive was plugged in or removed (or the drive settings changed): update Movies and Series. */
    fun refreshDrive() {
        val base = baseLibrary ?: return
        val p = Store.active ?: return
        scope.launch {
            val lib = withContext(Dispatchers.IO) { withDriveFor(base, p) }
            if (baseLibrary === base) library = lib
        }
    }

    private suspend fun fetch(p: Playlist, progress: (String) -> Unit): Library = when (p.type) {
        PlaylistType.XTREAM -> XtreamApi(p).load(Store.liveFormat, progress)
        PlaylistType.M3U -> {
            progress("Downloading playlist…")
            val text = Http.getString(p.url.trim(), http = Http.bulkClient)
            progress("Reading playlist…")
            val (epgUrl, entries) = M3u.parse(text)
            if (entries.isEmpty()) throw IllegalStateException("The playlist is empty or is not an M3U file")
            M3u.toLibrary(entries, epgUrl)
        }
        PlaylistType.JELLYFIN -> JellyfinApi(p).also { server = it }.load(progress)
        PlaylistType.PLEX -> PlexApi(p).also { server = it }.load(progress)
        PlaylistType.LOCAL -> LocalFiles.load(p.url, progress)
    }

    private fun loadEpg(p: Playlist, lib: Library) {
        if (lib.channels.isEmpty()) return
        val url = p.epgUrl.trim().ifBlank { null }
            ?: if (p.type == PlaylistType.XTREAM) XtreamApi(p).xmltvUrl else lib.epgUrl
        if (url.isNullOrBlank()) {
            epgStatus = "No TV guide source"
            return
        }
        val wanted = lib.channels.mapNotNullTo(HashSet()) { it.epgId?.lowercase() }
        if (wanted.isEmpty()) {
            epgStatus = "Channels have no guide ids"
            return
        }
        // Keep past shows for catch-up channels (up to 7 days) so they can be replayed from the guide.
        val now0 = System.currentTimeMillis()
        val archive = HashMap<String, Long>()
        lib.channels.forEach { ch ->
            val id = ch.epgId?.lowercase() ?: return@forEach
            if (ch.catchupDays > 0) {
                val from = now0 - minOf(ch.catchupDays, 7) * 24 * 3_600_000L
                archive[id] = minOf(archive[id] ?: Long.MAX_VALUE, from)
            }
        }
        epgJob = scope.launch {
            epgStatus = "Loading TV guide…"
            try {
                val now = System.currentTimeMillis()
                val map = Http.withStream(url, Http.bulkClient) {
                    Xmltv.parse(it, wanted, now - 3 * 3_600_000L, now + 36 * 3_600_000L, archive)
                }
                epg = map
                epgStatus = "TV guide loaded for ${map.size} channels"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                epgStatus = "TV guide failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun programs(ch: Channel): List<Program> {
        val id = ch.epgId?.lowercase()
        val full = if (id != null) epg[id] else null
        val extra = shortEpg[ch.id]
        return when {
            full.isNullOrEmpty() -> extra ?: emptyList()
            extra.isNullOrEmpty() -> full
            // Xtream full table adds past shows the XMLTV guide didn't have.
            else -> (extra.filter { it.end <= full.first().start } + full)
        }
    }

    fun nowNext(ch: Channel, now: Long = System.currentTimeMillis()): Pair<Program?, Program?> {
        val list = programs(ch)
        val i = list.indexOfFirst { it.end > now }
        if (i < 0) return null to null
        val cur = list[i].takeIf { it.start <= now }
        val next = if (cur != null) list.getOrNull(i + 1) else list[i]
        return cur to next
    }

    /**
     * Xtream fallback when the XMLTV guide has nothing for this channel. Catch-up channels get
     * the full table (past shows included), others the short "now and next" list.
     */
    fun requestShortEpg(ch: Channel) {
        val p = Store.active ?: return
        if (p.type != PlaylistType.XTREAM) return
        if (shortEpg.containsKey(ch.id)) {
            val emptyAt = shortEpgEmptyAt[ch.id]
            val stale = shortEpg[ch.id].isNullOrEmpty() && emptyAt != null && System.currentTimeMillis() - emptyAt > 5 * 60_000L
            if (!stale) return
        }
        val id = ch.epgId?.lowercase()
        val full = if (id != null) epg[id] else null
        val now = System.currentTimeMillis()
        if (full != null && (ch.catchupDays == 0 || full.firstOrNull()?.let { it.start < now - 3_600_000L } == true)) return
        if (epgJob?.isActive == true && id != null) return // wait for the XMLTV guide first
        shortEpg[ch.id] = emptyList()
        shortEpgEmptyAt[ch.id] = System.currentTimeMillis()
        scope.launch {
            try {
                val api = XtreamApi(p)
                shortEpg[ch.id] = if (ch.catchupDays > 0) {
                    api.fullEpg(ch.id).ifEmpty { api.shortEpg(ch.id) }
                } else {
                    api.shortEpg(ch.id)
                }
            } catch (e: Throwable) {
                // keep the empty marker so we don't hammer the server
            }
        }
    }

    suspend fun movieDetail(m: Movie): MovieDetail {
        movieDetails[m.id]?.let { return it }
        val p = Store.active
        val base = if (p != null && p.type == PlaylistType.XTREAM && !m.id.startsWith("local:")) {
            runCatching { XtreamApi(p).movieDetail(m) }.getOrNull()
        } else null
        val d = enrichMovie(base ?: MovieDetail(m, m.backdrop, m.plot, m.genre, null, null, null, m.year, m.rating))
        movieDetails[m.id] = d
        return d
    }

    suspend fun seriesDetail(s: Series): SeriesDetail {
        seriesDetails[s.id]?.let { return it }
        val p = Store.active
        val srv = server
        val local = s.id.startsWith("local-s:")
        val base = when {
            !local && p != null && p.type == PlaylistType.XTREAM -> XtreamApi(p).seriesDetail(s)
            !local && srv != null -> srv.seriesDetail(s).also { drainProgress(srv) }
            else -> {
                val eps = library?.m3uEpisodes?.get(s.id).orEmpty()
                val seasons = eps.groupBy { it.season }.toSortedMap().mapValues { (_, l) -> l.sortedBy { it.episode } }
                SeriesDetail(s, s.backdrop, s.plot, null, s.genre, seasons)
            }
        }
        val d = enrichSeries(base)
        seriesDetails[s.id] = d
        return d
    }

    /**
     * Stream link for [item], looked up in the current source when playback starts. Saved
     * progress doesn't keep links (they can hold tokens / passwords), so this is the source of truth;
     * [VodItem.url] is only a fallback.
     */
    suspend fun streamUrl(item: VodItem): String {
        val lib = library ?: return item.url
        val pid = Store.active?.id ?: return item.url
        if (!item.key.startsWith("$pid|")) return item.url
        val id = Store.idOf(item.key)
        return when (item.kind) {
            MediaKind.MOVIE -> lib.movieMap[id]?.url ?: item.url
            MediaKind.EPISODE -> {
                val s = item.parentId?.let { lib.seriesMap[it] } ?: return item.url
                runCatching { seriesDetail(s) }.getOrNull()
                    ?.seasons?.values?.flatten()?.firstOrNull { it.id == id }?.url ?: item.url
            }
            else -> item.url
        }
    }

    /** Forget cached details, e.g. after the TMDB add-on is switched on or off. */
    fun clearDetailCache() {
        movieDetails.clear()
        seriesDetails.clear()
        Tmdb.clearCache()
    }

    // ------------------------------------------------------------------ TMDB add-on

    private fun String?.blankToNull(): String? = if (isNullOrBlank()) null else this

    /** TMDB first for films; TheTVDB fills whatever is still missing. */
    private suspend fun enrichMovie(d0: MovieDetail): MovieDetail {
        var d = d0
        if (Tmdb.enabled) d = tmdbMovie(d)
        val gaps = d.plot.isNullOrBlank() || d.backdrop.isNullOrBlank() || d.genre.isNullOrBlank() ||
            (d.movie.poster.isNullOrBlank() && d.poster.isNullOrBlank())
        if (Tvdb.enabled && gaps) {
            val hit = Tvdb.find(d.movie.name, tv = false, yearHint = d.year ?: d.movie.year)
            if (hit != null) {
                val t = Tvdb.details(hit)
                d = d.copy(
                    backdrop = d.backdrop.blankToNull() ?: t.backdrop,
                    plot = d.plot.blankToNull() ?: t.plot,
                    genre = d.genre.blankToNull() ?: t.genres,
                    year = d.year.blankToNull() ?: t.year,
                    poster = d.poster.blankToNull() ?: d.movie.poster.blankToNull() ?: t.poster,
                )
            }
        }
        return d
    }

    /**
     * Shows: TheTVDB first (it's the reference for episode listings: titles, plots, thumbnails),
     * then TMDB for logos, cast and anything still missing.
     */
    private suspend fun enrichSeries(d0: SeriesDetail): SeriesDetail {
        var d = d0
        if (Tvdb.enabled) d = tvdbSeries(d)
        if (Tmdb.enabled) d = tmdbSeries(d)
        return d
    }

    private suspend fun tvdbSeries(d: SeriesDetail): SeriesDetail {
        val s = d.series
        val hit = Tvdb.find(s.name, tv = true, yearHint = s.year) ?: return d
        val t = Tvdb.details(hit)
        val byNumber = Tvdb.episodes(t.id).associateBy { it.season to it.number }
        fun needsArt(e: Episode) = e.image.isNullOrBlank() || e.image == s.backdrop || e.image == s.cover
        fun generic(title: String) = title.isBlank() || title.matches(Regex("""(?i)(episode\s*)?\d+|.*\bS\d+\s*E\d+\b.*"""))
        val seasons = LinkedHashMap<Int, List<Episode>>()
        d.seasons.forEach { (n, eps) ->
            seasons[n] = eps.map { e ->
                val te = byNumber[e.season to e.episode] ?: return@map e
                e.copy(
                    image = if (needsArt(e)) te.still ?: e.image else e.image,
                    plot = e.plot.blankToNull() ?: te.plot,
                    title = if (generic(e.title)) te.name ?: e.title else e.title,
                )
            }
        }
        return d.copy(
            backdrop = d.backdrop.blankToNull() ?: t.backdrop,
            plot = d.plot.blankToNull() ?: t.plot,
            genre = d.genre.blankToNull() ?: t.genres,
            seasons = seasons,
            poster = d.poster.blankToNull() ?: s.cover.blankToNull() ?: t.poster,
            year = d.year.blankToNull() ?: s.year.blankToNull() ?: t.year,
        )
    }

    private suspend fun tmdbMovie(d: MovieDetail): MovieDetail {
        if (!Tmdb.enabled) return d
        val m = d.movie
        val hit = Tmdb.find(m.name, tv = false, yearHint = d.year ?: m.year) ?: return d
        // Always fetch details (cached): title logo and cast photos come from there.
        val t = Tmdb.details(hit)
        return d.copy(
            backdrop = d.backdrop.blankToNull() ?: t.backdrop,
            plot = d.plot.blankToNull() ?: t.plot,
            genre = d.genre.blankToNull() ?: t.genres,
            cast = d.cast.blankToNull() ?: t.cast,
            director = d.director.blankToNull() ?: t.director,
            duration = d.duration.blankToNull() ?: t.runtime,
            year = d.year.blankToNull() ?: t.year,
            rating = d.rating.blankToNull() ?: t.rating,
            poster = m.poster.blankToNull() ?: t.poster,
            tmdbId = t.id,
            logo = t.logo,
            people = t.people,
            released = t.released,
        )
    }

    private suspend fun tmdbSeries(d: SeriesDetail): SeriesDetail {
        if (!Tmdb.enabled) return d
        val s = d.series
        val hit = Tmdb.find(s.name, tv = true, yearHint = s.year) ?: return d
        val t = Tmdb.details(hit)

        fun needsArt(e: Episode) = e.image.isNullOrBlank() || e.image == s.backdrop || e.image == s.cover
        val seasons = coroutineScope {
            d.seasons.map { (n, eps) ->
                async {
                    if (eps.none { needsArt(it) || it.plot.isNullOrBlank() }) return@async n to eps
                    val info = Tmdb.season(t.id, n)
                    if (info.isEmpty()) return@async n to eps
                    n to eps.map { e ->
                        val te = info[e.episode] ?: return@map e
                        e.copy(
                            image = if (needsArt(e)) te.still ?: e.image else e.image,
                            plot = e.plot.blankToNull() ?: te.plot,
                            title = if (e.title.isBlank() || e.title.matches(Regex("""(?i)(episode\s*)?\d+|.*\bS\d+\s*E\d+\b.*"""))) te.name ?: e.title else e.title,
                        )
                    }
                }
            }.awaitAll().toMap(LinkedHashMap())
        }
        return d.copy(
            backdrop = d.backdrop.blankToNull() ?: t.backdrop,
            plot = d.plot.blankToNull() ?: t.plot,
            cast = d.cast.blankToNull() ?: t.cast,
            genre = d.genre.blankToNull() ?: t.genres,
            seasons = seasons,
            poster = s.cover.blankToNull() ?: t.poster,
            year = s.year.blankToNull() ?: t.year,
            rating = s.rating.blankToNull() ?: t.rating,
            tmdbId = t.id,
            logo = t.logo,
            people = t.people,
            released = t.released,
            runtime = t.runtime,
        )
    }

    // ------------------------------------------------------------------ watched

    /** Marks [item] as watched here, and on Plex / Jellyfin when progress sync is on. */
    fun markWatched(item: VodItem) {
        val old = Store.watchEntry(item.key)
        val dur = old?.duration?.takeIf { it > 0 } ?: 1L
        Store.saveWatch(
            WatchEntry(item.key, item.kind, item.title, item.subtitle, item.image, item.url, dur, dur, System.currentTimeMillis(), item.parentId)
        )
        report(item, dur, dur, PlayState.FINISHED)
    }

    fun markUnwatched(item: VodItem) {
        Store.removeWatch(item.key)
        if (Store.idOf(item.key).startsWith("local")) return
        val srv = server ?: return
        if (!Store.syncProgress) return
        val pid = Store.active?.id ?: return
        if (!item.key.startsWith("$pid|")) return
        scope.launch(Dispatchers.IO) { runCatching { srv.unwatch(Store.idOf(item.key)) } }
    }

    /** TMDB id for subtitle search; null if the add-on is off or nothing matched. */
    suspend fun tmdbId(title: String, tv: Boolean, year: String?): Int? = Tmdb.find(title, tv, year)?.id

    // ------------------------------------------------------------------ Plex / Jellyfin progress

    private fun drainProgress(srv: MediaServerApi) {
        if (!Store.syncProgress) {
            synchronized(srv.serverProgress) { srv.serverProgress.clear() }
            return
        }
        val list = synchronized(srv.serverProgress) { srv.serverProgress.toList().also { srv.serverProgress.clear() } }
        if (list.isNotEmpty()) scope.launch { Store.mergeServerWatch(list) }
    }

    private fun syncServerProgress() {
        val srv = server ?: return
        drainProgress(srv)
        if (!Store.syncProgress) return
        scope.launch {
            val resume = runCatching { withContext(Dispatchers.IO) { srv.resumeItems() } }.getOrNull()
            if (resume != null && srv === server) Store.mergeServerWatch(resume)
        }
    }

    /** Sends playback progress for [item] to Plex / Jellyfin. Fire-and-forget. */
    fun report(item: VodItem, positionMs: Long, durationMs: Long, state: PlayState) {
        val srv = server ?: return
        if (!Store.syncProgress) return
        val pid = Store.active?.id ?: return
        if (!item.key.startsWith("$pid|")) return
        val id = Store.idOf(item.key)
        if (id.startsWith("local")) return // files on the drive aren't on the server
        scope.launch(Dispatchers.IO) { runCatching { srv.report(id, positionMs, durationMs, state) } }
    }

    /** Subtitle files the server keeps next to [item]. Empty for IPTV sources. */
    suspend fun serverSubtitles(item: VodItem): List<ExternalSubtitle> {
        val srv = server ?: return emptyList()
        val pid = Store.active?.id ?: return emptyList()
        if (!item.key.startsWith("$pid|")) return emptyList()
        if (Store.idOf(item.key).startsWith("local")) return emptyList()
        return runCatching { withContext(Dispatchers.IO) { srv.subtitles(Store.idOf(item.key)) } }.getOrDefault(emptyList())
    }
}
