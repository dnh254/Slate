package com.tiptv.app.data

import android.content.Context
import java.io.File

/**
 * Windows version of "My files" / "Your drive": videos in a folder or on a drive (USB SSD, flash
 * drive, any disk). Same naming rules and ids as on Android: files named like "Show S02E05" or
 * "Show 2x05" become episodes, everything else is a movie, and ids come from the path inside the
 * drive, so progress on a drive's files carries over between the TV and the PC.
 */
object LocalFiles {
    fun init(context: Context) = Unit

    val permission: String = ""

    fun hasPermission(): Boolean = true

    data class Drive(val name: String, val path: String, val removable: Boolean)

    /** Drives Windows can see. Anything that isn't the system drive counts as "plugged in". */
    fun drives(): List<Drive> {
        val system = (System.getenv("SystemDrive") ?: "C:").trimEnd('\\', '/').uppercase()
        val fsv = runCatching { javax.swing.filechooser.FileSystemView.getFileSystemView() }.getOrNull()
        return File.listRoots().orEmpty().filter { it.exists() }.map { r ->
            val path = r.absolutePath
            val name = runCatching { fsv?.getSystemDisplayName(r) }.getOrNull()?.ifBlank { null } ?: path
            Drive(name, path, !path.uppercase().startsWith(system))
        }
    }

    private val videoExt = setOf("mkv", "mp4", "m4v", "avi", "mov", "wmv", "ts", "m2ts", "mpg", "mpeg", "webm", "flv", "3gp", "ogv", "vob")
    private val skipDirs = setOf("\$recycle.bin", "system volume information", "windows", "program files", "program files (x86)", "programdata", "appdata")

    private val episodeRe = Regex("""(?i)(?:^|[\s._\-\[(])S(\d{1,2})[\s._\-]*E(\d{1,3})(?:[\s._\-]*E\d{1,3})?""")
    private val crossRe = Regex("""(?i)(?:^|[\s._\-])(\d{1,2})x(\d{2,3})(?:\D|$)""")
    private val seasonFolder = Regex("""(?i)^(season|series|saison|staffel|temporada)\s*\d+$|^s\d{1,2}$""")

    private fun tidy(s: String) = s.replace('.', ' ').replace('_', ' ').replace(Regex("""\s+"""), " ").trim().trim('-', ' ')

    private fun walk(dir: File, out: MutableList<File>, depth: Int) {
        if (depth > 8 || out.size > 50_000) return
        val list = dir.listFiles() ?: return
        for (f in list) {
            if (f.isHidden) continue
            if (f.isDirectory) {
                if (f.name.lowercase() !in skipDirs) walk(f, out, depth + 1)
            } else if (f.extension.lowercase() in videoExt && f.length() > 1_000_000) {
                out += f
            }
        }
    }

    /** [root]: a folder or drive; blank means every plugged-in (non-system) drive when [removableOnly]. */
    fun load(root: String, progress: (String) -> Unit, removableOnly: Boolean = false): Library {
        progress("Looking for videos…")
        val wanted = root.trim()
        val roots: List<File> = when {
            wanted.isNotEmpty() -> listOf(File(wanted))
            else -> drives().filter { !removableOnly || it.removable }.map { File(it.path) }
        }
        // On a PC only a chosen folder is scanned (never every disk).
        if (wanted.isEmpty() && removableOnly) throw IllegalStateException("No folder chosen")
        if (roots.isEmpty()) throw IllegalStateException("No drive plugged in")

        val files = ArrayList<File>()
        roots.forEach { walk(it, files, 0) }

        val movies = ArrayList<Movie>()
        val seriesByKey = LinkedHashMap<String, Series>()
        val episodes = HashMap<String, MutableList<Episode>>()
        val movieCats = LinkedHashMap<String, Category>()

        for (f in files) {
            val path = f.absolutePath
            val stem = f.nameWithoutExtension
            // Path inside the drive ("Movies/Film (2019).mkv"), like Android's, so ids match across devices.
            val rel = path.substringAfter(":").replace('\\', '/').trimStart('/').ifBlank { f.name }
            val fileId = "local:" + stableId(rel)
            val url = f.toURI().toString()
            val added = f.lastModified()
            val parent = f.parentFile
            val folder = parent?.name.orEmpty()

            val ep = episodeRe.find(stem) ?: crossRe.find(stem)
            if (ep != null) {
                val season = ep.groupValues[1].toInt()
                val number = ep.groupValues[2].toInt()
                var show = tidy(stem.substring(0, ep.range.first))
                if (show.isBlank()) {
                    show = if (seasonFolder.matches(folder.trim())) parent?.parentFile?.name.orEmpty() else folder
                    show = tidy(show)
                }
                if (show.isBlank()) show = "Unknown show"
                val clean = Tmdb.cleanTitle(show)
                val key = "local-s:" + clean.name.lowercase().filter { it.isLetterOrDigit() }
                val s = seriesByKey.getOrPut(key) {
                    Series(id = key, name = clean.name, cover = null, categoryId = "local-shows", added = added, year = clean.year)
                }
                if (added > s.added) seriesByKey[key] = s.copy(added = added)
                val after = tidy(stem.substring(ep.range.last + 1)).let { Tmdb.cleanTitle(it).name }
                episodes.getOrPut(key) { ArrayList() } += Episode(
                    id = fileId,
                    title = after.takeIf { it.isNotBlank() && it != stem } ?: "Episode $number",
                    season = season,
                    episode = number,
                    url = url,
                )
            } else {
                val raw = tidy(stem).let { if (it.length < 3 || it.equals("movie", true) || it.equals("video", true)) tidy(folder) else it }
                val clean = Tmdb.cleanTitle(raw)
                val catId = "local-c:" + (parent?.absolutePath ?: "")
                movieCats.getOrPut(catId) { Category(catId, folder.ifBlank { "Videos" }) }
                movies += Movie(id = fileId, name = clean.name, poster = null, url = url, categoryId = catId, added = added, year = clean.year)
            }
        }
        if (movies.isEmpty() && seriesByKey.isEmpty()) {
            throw IllegalStateException("No videos found" + (if (wanted.isNotEmpty()) " in $wanted" else ""))
        }
        progress("Found ${movies.size} movies and ${seriesByKey.size} shows")
        return Library(
            liveCategories = emptyList(),
            channels = emptyList(),
            movieCategories = movieCats.values.sortedBy { it.name.lowercase() },
            movies = movies.sortedBy { it.name.lowercase() },
            seriesCategories = if (seriesByKey.isEmpty()) emptyList() else listOf(Category("local-shows", "TV shows")),
            series = seriesByKey.values.sortedBy { it.name.lowercase() },
            m3uEpisodes = episodes.mapValues { (_, l) -> l.sortedWith(compareBy({ it.season }, { it.episode })) },
        )
    }
}

/** Puts the drive's movies and shows into [base] as their own category at the top of Movies and Series. */
fun Library.withDrive(drive: Library, label: String): Library {
    val movieCat = Category("local-drive-movies", label)
    val seriesCat = Category("local-drive-series", label)
    val movies = drive.movies.map { it.copy(categoryId = movieCat.id) }
    val series = drive.series.map { it.copy(categoryId = seriesCat.id) }
    if (movies.isEmpty() && series.isEmpty()) return this
    return Library(
        liveCategories = liveCategories,
        channels = channels,
        movieCategories = (if (movies.isEmpty()) emptyList() else listOf(movieCat)) + movieCategories,
        movies = movies + this.movies,
        seriesCategories = (if (series.isEmpty()) emptyList() else listOf(seriesCat)) + seriesCategories,
        series = series + this.series,
        m3uEpisodes = m3uEpisodes + drive.m3uEpisodes,
        epgUrl = epgUrl,
        serverTimeZone = serverTimeZone,
    )
}
