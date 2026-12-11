package com.tiptv.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.OpenSubtitles
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import com.tiptv.app.data.SubtitleQuery
import com.tiptv.app.data.SubtitleResult
import com.tiptv.app.data.VodItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.Locale

private fun languageName(code: String): String =
    if (code.isBlank()) "All languages"
    else Locale(code).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { it.titlecase() }.ifBlank { code }

/** Pick an OpenSubtitles file for one movie or episode. The player loads it next time it plays. */
@Composable
fun SubtitleScreen(item: VodItem, nav: Nav) {
    var lang by remember { mutableStateOf(Store.subLang) }
    var results by remember { mutableStateOf<List<SubtitleResult>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val choice = Store.subtitleChoices[item.key]

    LaunchedEffect(lang) {
        results = null
        error = null
        try {
            val tmdb = item.tmdbId ?: Repo.tmdbId(item.title, item.kind == MediaKind.EPISODE, item.year)
            results = OpenSubtitles.search(SubtitleQuery(item.title, item.year, item.season, item.episode), lang, tmdb)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = "Search failed: ${e.message ?: "unknown error"}"
        }
    }

    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { firstFocus.requestFocus() }
    }

    val languages = listOf(Store.subLang, "en", "").distinct()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = Gutter, vertical = if (MobileApp) 16.dp else 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column {
                Text("Subtitles", style = MaterialTheme.typography.headlineMedium)
                Text(
                    listOfNotNull(item.title, item.subtitle).joinToString("  ·  "),
                    color = Palette.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    languages.forEachIndexed { i, code ->
                        Chip(
                            languageName(code),
                            selected = lang == code,
                            onClick = { lang = code },
                            modifier = if (i == 0) Modifier.focusRequester(firstFocus) else Modifier,
                        )
                    }
                }
            }
        }
        if (choice != null) {
            item {
                Row(
                    Modifier.padding(top = 10.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Using: ${choice.label} (${choice.language.uppercase()})",
                        color = Palette.Accent,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PillButton("Don't use", { Store.setSubtitleChoice(item.key, null) }, icon = Icons.Rounded.Close)
                }
            }
        }
        item { Spacer(Modifier.height(6.dp)) }
        val list = results
        when {
            error != null -> item { Text(error ?: "", color = Palette.Danger) }
            list == null -> item {
                CircularProgressIndicator(color = Palette.Accent, strokeWidth = 2.dp, modifier = Modifier.width(28.dp).height(28.dp))
            }
            list.isEmpty() -> item { Text("Nothing found in ${languageName(lang).lowercase()}.", color = Palette.Muted) }
            else -> items(list.distinctBy { it.fileId }.take(60), key = { it.fileId }) { r ->
                SubtitleRow(r, selected = choice?.fileId == r.fileId) {
                    Store.setSubtitleChoice(item.key, Store.SubtitleChoice(r.fileId, r.release, r.language))
                    nav.back()
                }
            }
        }
    }
}

@Composable
private fun SubtitleRow(r: SubtitleResult, selected: Boolean, onClick: () -> Unit) {
    FocusCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(64.dp),
        shape = RoundedCornerShape(10.dp),
        focusScale = 1.01f,
        background = if (selected) Palette.AccentSoft else Palette.Card,
        focusedBackground = Palette.Text,
        showRing = false,
    ) { focused ->
        val main = if (focused) Color.Black else Palette.Text
        val sub = if (focused) Color.DarkGray else Palette.Muted
        Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(r.language.uppercase(), color = main, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(52.dp))
            Column(Modifier.weight(1f)) {
                Text(r.release, color = main, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(
                    listOfNotNull(
                        "${r.downloads} downloads",
                        if (r.hearingImpaired) "Hearing impaired" else null,
                        if (r.machineTranslated) "Machine translated" else null,
                    ).joinToString("  ·  "),
                    color = sub,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
