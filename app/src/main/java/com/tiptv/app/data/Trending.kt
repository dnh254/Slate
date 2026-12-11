package com.tiptv.app.data

/**
 * Home rows from TMDB lists, limited to titles that exist in the current library and kept in
 * TMDB's order: this week's trending movies / shows, and the all-time top rated ones.
 * Needs the TMDB add-on; without it every list is empty and Home skips these rows.
 */
object Trending {
    data class Result(
        val movies: List<Movie>,
        val series: List<Series>,
        val topMovies: List<Movie>,
        val topSeries: List<Series>,
    )

    private var cachedFor: Library? = null
    private var cached: Result? = null

    private fun norm(s: String): String =
        Tmdb.cleanTitle(s).name.lowercase().filter { it.isLetterOrDigit() }

    /**
     * Lists for Home. Matched against the source's own library ([Repo.baseLibrary], without the
     * plugged-in drive) and cached per source load, so plugging a drive in or out doesn't redo it.
     */
    suspend fun load(shown: Library): Result {
        val lib = Repo.baseLibrary ?: shown
        if (cachedFor === lib) cached?.let { return it }
        val out = if (Tmdb.enabled) fromTmdb(lib) else Result(emptyList(), emptyList(), emptyList(), emptyList())
        cachedFor = lib
        cached = out
        return out
    }

    private suspend fun fromTmdb(lib: Library): Result {
        val movieIndex = lib.movies.groupBy { norm(it.name) }
        val seriesIndex = lib.series.groupBy { norm(it.name) }
        fun <T> pick(candidates: List<T>?, year: String?, yearOf: (T) -> String?): T? =
            candidates?.firstOrNull { year != null && yearOf(it)?.take(4) == year } ?: candidates?.firstOrNull()

        fun matchMovies(list: List<TmdbInfo>) =
            list.mapNotNull { t -> pick(movieIndex[norm(t.title)], t.year) { it.year } }.distinctBy { it.id }.take(30)
        fun matchSeries(list: List<TmdbInfo>) =
            list.mapNotNull { t -> pick(seriesIndex[norm(t.title)], t.year) { it.year } }.distinctBy { it.id }.take(30)

        return Result(
            movies = matchMovies(Tmdb.trending(tv = false)),
            series = matchSeries(Tmdb.trending(tv = true)),
            topMovies = matchMovies(Tmdb.topRated(tv = false)),
            topSeries = matchSeries(Tmdb.topRated(tv = true)),
        )
    }
}
