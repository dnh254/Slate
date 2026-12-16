package com.tiptv.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tiptv.app.BuildConfig
import com.tiptv.app.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import kotlin.system.exitProcess

/**
 * Self-update from GitHub Releases: finds Slate-Windows.msi in the newest release, downloads it
 * and runs the installer, which upgrades Slate in place (per-user install, no admin needed).
 */
object DesktopUpdater {
    private const val REPO = "dnh254/Slate"
    private const val ASSET = "Slate-Windows.msi"

    data class Release(val versionCode: Int, val name: String, val url: String, val notes: String)

    var available by mutableStateOf<Release?>(null); private set
    var progress by mutableStateOf<Float?>(null); private set
    var message by mutableStateOf<String?>(null); private set
    var dismissed by mutableStateOf(false)

    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json").header("User-Agent", "Slate-updater").build()
        val o = Http.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return@withContext null
            JSONObject(r.body?.string().orEmpty())
        }
        val tag = o.optString("tag_name")
        val code = tag.substringAfterLast('.').filter { it.isDigit() }.toIntOrNull() ?: return@withContext null
        var url: String? = null
        val assets = o.optJSONArray("assets")
        if (assets != null) for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            if (a.optString("name") == ASSET) url = a.optString("browser_download_url")
        }
        val notes = o.optString("body").lines().filterNot { it.startsWith("Co-Authored-By", true) }.joinToString("\n").trim()
        val rel = if (code > BuildConfig.VERSION_CODE && url != null) Release(code, o.optString("name").ifBlank { tag }, url, notes) else null
        withContext(Dispatchers.Main) { available = rel }
        rel
    }

    suspend fun install(r: Release) {
        if (progress != null) return
        message = null
        progress = 0f
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = File(AppDirs.cache, "updates").apply { mkdirs() }
                val out = File(dir, "Slate-${r.versionCode}.msi")
                val tmp = File(dir, "Slate-${r.versionCode}.msi.tmp")
                Http.bulkClient.newCall(Request.Builder().url(r.url).header("User-Agent", "Slate-updater").build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw java.io.IOException("Empty download")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        tmp.outputStream().use { output ->
                            val buf = ByteArray(256 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) withContext(Dispatchers.Main) { progress = done.toFloat() / total }
                            }
                        }
                    }
                }
                out.delete()
                if (!tmp.renameTo(out)) throw java.io.IOException("Couldn't save the update")
                out
            }
            // The installer closes Slate's window when it replaces the files; quit first so nothing is locked.
            ProcessBuilder("msiexec", "/i", file.absolutePath, "/passive").start()
            DesktopPrefs.flush()
            exitProcess(0)
        } catch (e: Exception) {
            message = "Update failed: ${e.message ?: "unknown error"}"
            progress = null
        }
    }
}

/** Frosted card in the corner when an update is out: what's new, Install and Later. */
@Composable
fun UpdateBanner(modifier: Modifier) {
    val r = DesktopUpdater.available ?: return
    if (DesktopUpdater.dismissed) return
    val scope = rememberCoroutineScope()
    Column(modifier.width(380.dp).frosted(RoundedCornerShape(18.dp), strong = true).padding(18.dp)) {
        Text("Update available", style = MaterialTheme.typography.titleMedium)
        Text("${r.name}  ·  you have ${BuildConfig.VERSION_NAME}", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
        if (r.notes.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(r.notes, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()))
        }
        DesktopUpdater.progress?.let { p ->
            Spacer(Modifier.height(10.dp))
            ProgressLine(p, Modifier.fillMaxWidth())
            Text("Downloading… ${(p * 100).toInt()}%", color = Palette.Muted, style = MaterialTheme.typography.labelSmall)
        }
        DesktopUpdater.message?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = Palette.Danger, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(if (DesktopUpdater.progress != null) "Downloading…" else "Install", { scope.launch { DesktopUpdater.install(r) } }, icon = Icons.Rounded.SystemUpdate, primary = true)
            PillButton("Later", { DesktopUpdater.dismissed = true })
        }
    }
}
