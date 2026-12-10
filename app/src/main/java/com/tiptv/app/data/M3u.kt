package com.tiptv.app.data

/** Parses M3U / M3U8 playlists and sorts entries into live channels, movies and series. */
object M3u {
    private val attrRe = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
    private val episodeRe = Regex("""^(.*?)[\s._\-|:]*[Ss](\d{1,2})\s*[Ee](\d{1,3})""")
    private val videoExt = Regex("""\.(mp4|mkv|avi|mov|wmv|m4v|flv|webm|mpg|mpeg)(\?.*)?$""", RegexOption.IGNORE_CASE)

    data class Entry(val title: String, val attrs: Map<String, String>, val group: String?, val url: String)

    /** Returns the EPG url from the header (if any) and all entries. */
    fun parse(text: String): Pair<String?, List<Entry>> {
        var epg: String? = null
        val out = ArrayList<Entry>()
        var title: String? = null
        var attrs: Map<String, String> = emptyMap()
        var group: String? = null
        // Catch-up settings in the header apply to every channel that doesn't set its own.
        var headerCatchup: Map<String, String> = emptyMap()

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXTM3U", ignoreCase = true) -> {
                    val a = attrsOf(line)
                    epg = (a["url-tvg"] ?: a["x-tvg-url"])?.split(',')?.firstOrNull()?.trim()?.ifEmpty { null }
                    headerCatchup = a.filterKeys { it.startsWith("catchup") || it == "timeshift" }
                }
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    attrs = if (headerCatchup.isEmpty()) attrsOf(line) else headerCatchup + attrsOf(line)
                    title = titleOf(line)
                    group = attrs["group-title"]
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> group = line.substringAfter(':').trim()
                line.startsWith("#") -> Unit
                else -> {
                    val name = title?.takeIf { it.isNotBlank() }
                        ?: attrs["tvg-name"]
                        ?: line.substringAfterLast('/').substringBefore('?')
                    out += Entry(name, attrs, group, line)
                    title = null
                    attrs = emptyMap()
                    group = null
                }
            }
        }
        return epg to out
    }

    private fun attrsOf(line: String): Map<String, String> =
        attrRe.findAll(line).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    /** Title = text after the first comma that is outside quotes. */
    private fun titleOf(line: String): String {
        var inQuote = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') inQuote = !inQuote
            else if (c == ',' && !inQuote) return line.substring(i + 1).trim()
        }
        return ""
    }

    private fun idOf(url: String): String = Integer.toHexString(url.hashCode()) + url.length.toString(36)

    fun toLibrary(entries: List<Entry>, epgUrl: String?): Library {
        val liveCats = LinkedHashMap<String, Category>()
        val movieCats = LinkedHashMap<String, Category>()
        val seriesCats = LinkedHashMap<String, Category>()
        val channels = ArrayList<Channel>()
        val movies = ArrayList<Movie>()
        val seriesMap = LinkedHashMap<String, Series>()
        val episodes = HashMap<String, MutableList<Episode>>()

        entries.forEachIndexed { index, e ->
            val group = e.group?.takeIf { it.isNotBlank() } ?: "Uncategorized"
            val catId = "g:$group"
            val logo = e.attrs["tvg-logo"]?.takeIf { it.isNotBlank() }
            val lower = e.url.lowercase()
            val se = episodeRe.find(e.title)
            val isSeries = lower.contains("/series/") || (se != null && videoExt.containsMatchIn(lower))
            val isMovie = !isSeries && (lower.contains("/movie/") || videoExt.containsMatchIn(lower))
            val id = idOf(e.url)

            when {
                isSeries -> {
                    seriesCats.getOrPut(catId) { Category(catId, group) }
                    val showName = se?.groupValues?.get(1)?.trim()?.trimEnd('-', ':', '|')?.trim()
                        ?.takeIf { it.isNotEmpty() } ?: e.title
                    val sid = "s:" + showName.lowercase()
                    seriesMap.getOrPut(sid) { Series(sid, showName, logo, catId, added = index.toLong()) }
                    val list = episodes.getOrPut(sid) { mutableListOf() }
                    list += Episode(
                        id = id,
                        title = e.title,
                        season = se?.groupValues?.get(2)?.toIntOrNull() ?: 1,
                        episode = se?.groupValues?.get(3)?.toIntOrNull() ?: (list.size + 1),
                        url = e.url,
                        image = logo,
                    )
                }
                isMovie -> {
                    movieCats.getOrPut(catId) { Category(catId, group) }
                    movies += Movie(
                        id = id, name = e.title, poster = logo, url = e.url, categoryId = catId,
                        added = index.toLong(), year = XtreamApi.yearFrom(e.title),
                    )
                }
                else -> {
                    liveCats.getOrPut(catId) { Category(catId, group) }
                    val catchupType = (e.attrs["catchup"] ?: e.attrs["catchup-type"])?.lowercase()?.takeIf { it.isNotBlank() }
                    val catchupDays = (e.attrs["catchup-days"] ?: e.attrs["timeshift"] ?: e.attrs["tvg-rec"])
                        ?.trim()?.toIntOrNull() ?: 0
                    val hasCatchup = catchupType != null && catchupType != "disabled" && catchupType != "vod"
                    channels += Channel(
                        id = id,
                        name = e.title,
                        logo = logo,
                        url = e.url,
                        categoryId = catId,
                        epgId = e.attrs["tvg-id"]?.takeIf { it.isNotBlank() } ?: e.attrs["tvg-name"],
                        num = e.attrs["tvg-chno"]?.toIntOrNull() ?: (channels.size + 1),
                        catchupDays = when {
                            hasCatchup -> catchupDays.takeIf { it > 0 }?.coerceAtMost(30) ?: 1
                            catchupDays > 0 && e.attrs["timeshift"] != null -> catchupDays.coerceAtMost(30)
                            else -> 0
                        },
                        catchupType = if (hasCatchup) catchupType else if (catchupDays > 0 && e.attrs["timeshift"] != null) "shift" else null,
                        catchupSource = e.attrs["catchup-source"]?.takeIf { it.isNotBlank() },
                    )
                }
            }
        }

        return Library(
            liveCategories = liveCats.values.toList(),
            channels = channels,
            movieCategories = movieCats.values.toList(),
            movies = movies,
            seriesCategories = seriesCats.values.toList(),
            series = seriesMap.values.toList(),
            m3uEpisodes = episodes,
            epgUrl = epgUrl,
        )
    }
}
