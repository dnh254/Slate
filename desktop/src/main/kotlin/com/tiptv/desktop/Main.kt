package com.tiptv.desktop

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.tiptv.app.data.Cloud
import com.tiptv.app.data.CloudSync
import com.tiptv.app.data.Imdb
import com.tiptv.app.data.LocalFiles
import com.tiptv.app.data.Store
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Dimension

fun main() {
    val ctx = Context()
    Store.init(ctx)
    LocalFiles.init(ctx)
    Imdb.init(ctx)
    Cloud.init(ctx)
    CloudSync.init(ctx)

    application {
        val winState = rememberWindowState(width = 1440.dp, height = 880.dp, position = WindowPosition(Alignment.Center))
        Window(
            onCloseRequest = {
                // One last sync so the other devices get this PC's progress.
                runBlocking { withTimeoutOrNull(5_000) { runCatching { CloudSync.syncNow() } } }
                DesktopPrefs.flush()
                Vlc.release()
                exitApplication()
            },
            state = winState,
            title = "Slate",
            icon = painterResource("slate.png"),
            onKeyEvent = { e ->
                if (PlayerKeys.handler?.invoke(e) == true) return@Window true
                if (e.type == KeyEventType.KeyDown && (e.key == Key.Escape || (e.isAltPressed && e.key == Key.DirectionLeft))) {
                    BackKey.handler?.invoke() ?: false
                } else {
                    false
                }
            },
        ) {
            LaunchedEffect(Unit) {
                this@Window.window.minimumSize = Dimension(1024, 640)
                CloudSync.onForeground()
            }
            SlateTheme {
                Box(Modifier.fillMaxSize()) {
                    Root()
                    Playback.request?.let { PlayerScreen(it, winState) }
                }
            }
        }
    }
}
