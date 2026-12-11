package com.tiptv.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.tiptv.app.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Checks the GitHub releases for a newer build and installs it. Android always asks the
 * person to confirm the install; the first time it also asks to allow Slate to install apps.
 */
object Updater {
    private const val REPO = "dnh254/Slate"

    data class Release(val versionCode: Int, val name: String, val apkUrl: String, val notes: String?)

    var available by mutableStateOf<Release?>(null); private set
    /** Download progress 0..1 while downloading, otherwise null. */
    var progress by mutableStateOf<Float?>(null); private set
    var message by mutableStateOf<String?>(null); private set
    /** The person chose "Later" for this version. */
    var dismissed by mutableStateOf(false)

    /** Looks for a newer release. Returns it, or null when this is the newest. */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Slate-updater")
            .build()
        val o = Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("GitHub returned HTTP ${r.code}")
            JSONObject(r.body?.string().orEmpty())
        }
        val tag = o.optString("tag_name") // "v1.0.42": the last number is the build number
        val code = tag.substringAfterLast('.').filter { it.isDigit() }.toIntOrNull() ?: return@withContext null
        val assets = o.optJSONArray("assets")
        // Prefer the asset named exactly Slate.apk; any other .apk only as a fallback.
        var url: String? = null
        var anyApk: String? = null
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name")
                if (name == "Slate.apk") url = a.optString("browser_download_url")
                else if (name.endsWith(".apk", ignoreCase = true)) anyApk = a.optString("browser_download_url")
            }
        }
        if (url == null) url = anyApk
        val release = if (code > BuildConfig.VERSION_CODE && url != null) {
            Release(code, o.optString("name").ifBlank { tag }, url, o.optString("body").ifBlank { null })
        } else null
        withContext(Dispatchers.Main) { available = release }
        release
    }

    /** Downloads [r] and opens Android's installer for it. */
    suspend fun install(context: Context, r: Release) {
        if (progress != null) return
        message = null
        if (!context.packageManager.canRequestPackageInstalls()) {
            message = "Allow Slate to install updates (\"Install unknown apps\"), then choose Update again."
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: ActivityNotFoundException) {
                message = "Turn on Slate under Settings → Apps → Security & restrictions → Unknown sources, then choose Update again."
            }
            return
        }
        progress = 0f
        try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            // Download to a .tmp file and rename only when complete, so a cut-off download can never
            // be handed to the installer.
            val file = File(dir, "Slate-${r.versionCode}.apk")
            val tmp = File(dir, "Slate-${r.versionCode}.apk.tmp")
            withContext(Dispatchers.IO) {
                Http.client.newCall(Request.Builder().url(r.apkUrl).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code})")
                    val body = resp.body ?: throw IOException("Empty download")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        tmp.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastShown = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0 && done - lastShown > total / 50) {
                                    lastShown = done
                                    val f = done.toFloat() / total
                                    withContext(Dispatchers.Main) { progress = f }
                                }
                            }
                        }
                    }
                }
            }
            if (!tmp.renameTo(file)) throw IOException("Couldn't save the download")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            message = "Update failed: ${e.message ?: "unknown error"}"
        } finally {
            progress = null
        }
    }
}
