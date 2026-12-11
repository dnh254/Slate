package com.tiptv.app.data

/**
 * "Trending" for Home: this week's TMDB trending titles that exist in the current library,
 * in TMDB's order. Without the TMDB add-on, falls back to the library's highest-rated titles.
 */
object Trending {
    data class Result(val movies: List<Movie>, val series: List<Series>, val fromTmdb: Boolean)

    private var cachedFor: Library? = null
    private var cached: Result? = null

    private fun norm(s: String): String =
        Tmdb.cleanTitle(s).name.lowercase().filter { it.isLetterOrDigit() }

    suspend fun load(lib: Library): Result {
        if (cachedFor === lib) cached?.let { return it }
        val result = if (Tmdb.enabled) fromTmdb(lib) else null
        val out = result?.takeIf { it.movies.isNotEmpty() || it.series.isNotEmpty() } ?: fallback(lib)
        cachedFor = lib
        cached = out
        return out
    }

    private suspend fun fromTmdb(lib: Library): Result {
        val movieIndex = lib.movies.groupBy { norm(it.name) }
        val seriesIndex = lib.series.groupBy { norm(it.name) }
        fun <T> pick(candidates: List<T>?, year: String?, yearOf: (T) -> String?): T? =
            candidates?.firstOrNull { year != null && yearOf(it)?.take(4) == year } ?: candidates?.firstOrNull()

        val movies = Tmdb.trending(tv = false).mapNotNull { t ->
            pick(movieIndex[norm(t.title)], t.year) { it.year }
        }.distinctBy { it.id }.take(30)
        val series = Tmdb.trending(tv = true).mapNotNull { t ->
            pick(seriesIndex[norm(t.title)], t.year) { it.year }
        }.distinctBy { it.id }.take(30)
        return Result(movies, series, fromTmdb = true)
    }

    private fun fallback(lib: Library): Result {
        fun score(r: String?) = r?.toDoubleOrNull() ?: 0.0
        return Result(
            movies = lib.movies.filter { score(it.rating) > 0 }.sortedByDescending { score(it.rating) }.take(30),
            series = lib.series.filter { score(it.rating) > 0 }.sortedByDescending { score(it.rating) }.take(30),
            fromTmdb = false,
        )
    }
}
