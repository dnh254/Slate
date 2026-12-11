package com.tiptv.app.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File

/**
 * "My files" source: videos on the device and on drives plugged into it (USB SSD, flash
 * drive, SD card), read from Android's media index. Files named like "Show S02E05" or
 * "Show 2x05" become series episodes; everything else is a movie. Artwork and descriptions
 * come from the TMDB add-on.
 */
object LocalFiles {
    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** The permission needed to read videos on this Android version. */
    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, permission) == PackageManager.PERMISSION_GRANTED

    data class Drive(val name: String, val path: String, val removable: Boolean)

    /** Storage the device can see: internal storage plus any plugged-in drives. */
    fun drives(): List<Drive> {
        val sm = app.getSystemService(StorageManager::class.java) ?: return emptyList()
        return sm.storageVolumes.mapNotNull { v ->
            val dir = if (Build.VERSION.SDK_INT >= 30) v.directory else null
            val path = dir?.absolutePath ?: return@mapNotNull null
            Drive(v.getDescription(app) ?: path, path, v.isRemovable)
        }
    }

    private val episodeRe = Regex("""(?i)(?:^|[\s._\-\[(])S(\d{1,2})[\s._\-]*E(\d{1,3})(?:[\s._\-]*E\d{1,3})?""")
    private val crossRe = Regex("""(?i)(?:^|[\s._\-])(\d{1,2})x(\d{2,3})(?:\D|$)""")
    private val seasonFolder = Regex("""(?i)^(season|series|saison|staffel|temporada)\s*\d+$|^s\d{1,2}$""")

    private fun tidy(s: String) = s.replace('.', ' ').replace('_', ' ').replace(Regex("""\s+"""), " ").trim().trim('-', ' ')

    /**
     * Reads the media index. [root] limits it to one drive or folder (an absolute path);
     * blank means everything, or only plugged-in drives when [removableOnly].
     */
    fun load(root: String, progress: (String) -> Unit, removableOnly: Boolean = false): Library {
        if (!hasPermission()) throw IllegalStateException("Slate needs permission to read your videos. Edit this source and allow access.")
        progress("Looking for videos…")
        val volumes = if (Build.VERSION.SDK_INT >= 29) MediaStore.getExternalVolumeNames(app).toList() else listOf("external")
        val wantedRoot = root.trim().trimEnd('/')
        val removableRoots = if (removableOnly && wantedRoot.isEmpty()) drives().filter { it.removable }.map { it.path.trimEnd('/') + "/" } else emptyList()
        if (removableOnly && wantedRoot.isEmpty() && removableRoots.isEmpty()) throw IllegalStateException("No drive plugged in")

        val movies = ArrayList<Movie>()
        val seriesByKey = LinkedHashMap<String, Series>()
        val episodes = HashMap<String, MutableList<Episode>>()
        val movieCats = LinkedHashMap<String, Category>()

        @Suppress("DEPRECATION")
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DATE_ADDED,
        )
        for (vol in volumes) {
            val base = MediaStore.Video.Media.getContentUri(vol)
            val cursor = runCatching { app.contentResolver.query(base, projection, null, null, null) }.getOrNull() ?: continue
            cursor.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                @Suppress("DEPRECATION")
                val iPath = c.getColumnIndex(MediaStore.Video.Media.DATA)
                val iDur = c.getColumnIndex(MediaStore.Video.Media.DURATION)
                val iAdded = c.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                while (c.moveToNext()) {
                    val path = if (iPath >= 0) c.getString(iPath).orEmpty() else ""
                    if (wantedRoot.isNotEmpty() && !path.startsWith("$wantedRoot/")) continue
                    if (removableRoots.isNotEmpty() && removableRoots.none { path.startsWith(it) }) continue
                    val id = c.getLong(iId)
                    val file = c.getString(iName) ?: File(path).name
                    val url = ContentUris.withAppendedId(base, id).toString()
                    val added = if (iAdded >= 0) c.getLong(iAdded) * 1000 else 0L
                    val durSec = if (iDur >= 0) (c.getLong(iDur) / 1000).toInt() else 0
                    val stem = file.substringBeforeLast('.')
                    // Id from the path inside the drive (not Android's index number, which changes when the
                    // drive is re-indexed), so progress and favorites stick, also across devices.
                    val rel = path.removePrefix("/storage/").substringAfter('/').ifBlank { file }
                    val fileId = "local:" + stableId(rel)
                    val parent = File(path).parentFile
                    val folder = parent?.name.orEmpty()

                    val ep = episodeRe.find(stem) ?: crossRe.find(stem)
                    if (ep != null) {
                        val season = ep.groupValues[1].toInt()
                        val number = ep.groupValues[2].toInt()
                        // Show name: text before the episode tag, else the folder (skipping "Season 2" folders).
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
                            durationSec = durSec,
                        )
                    } else {
                        // Generic file names ("movie.mkv") take the folder's name instead.
                        val raw = tidy(stem).let { if (it.length < 3 || it.equals("movie", true) || it.equals("video", true)) tidy(folder) else it }
                        val clean = Tmdb.cleanTitle(raw)
                        val catId = "local-c:" + (parent?.absolutePath ?: "")
                        movieCats.getOrPut(catId) { Category(catId, folder.ifBlank { "Videos" }) }
                        movies += Movie(
                            id = fileId,
                            name = clean.name,
                            poster = null,
                            url = url,
                            categoryId = catId,
                            added = added,
                            year = clean.year,
                        )
                    }
                }
            }
        }
        if (movies.isEmpty() && seriesByKey.isEmpty()) {
            throw IllegalStateException(
                "No videos found" + (if (wantedRoot.isNotEmpty()) " in $wantedRoot" else "") +
                    ". If the drive was just plugged in, give Android a minute to index it, then reload."
            )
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
