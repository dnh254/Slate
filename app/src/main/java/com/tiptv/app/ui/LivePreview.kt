package com.tiptv.app.ui

import android.content.Context
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tiptv.app.data.Channel
import com.tiptv.app.data.Http
import com.tiptv.app.data.Store

/**
 * Small live player for the Live TV screen: plays whichever channel is highlighted.
 * Stops whenever the screen is paused (e.g. the full player opens), so only one stream
 * is ever open — many IPTV providers allow just one connection.
 */
@OptIn(UnstableApi::class)
class LivePreview(private val context: Context) {
    /** Created on first use and fully released when stopped, so the stream connection is closed. */
    var player by mutableStateOf<ExoPlayer?>(null); private set

    var channel by mutableStateOf<Channel?>(null); private set
    var ready by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    private var paused: Channel? = null

    private fun ensurePlayer(): ExoPlayer = player ?: run {
        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Store.userAgent)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http), extractors))
            .build()
            .apply {
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setMaxVideoSize(1280, 720) // a small window doesn't need the full-quality variant
                    .build()
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY) ready = true
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        failed = true
                        ready = false
                    }
                })
            }
            .also { player = it }
    }

    fun play(ch: Channel) {
        val p = ensurePlayer()
        if (channel?.id == ch.id && p.playbackState != Player.STATE_IDLE) return
        channel = ch
        ready = false
        failed = false
        val b = MediaItem.Builder().setUri(ch.url)
        if (ch.url.contains("m3u8", ignoreCase = true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        p.setMediaItem(b.build())
        p.prepare()
        p.play()
    }

    /**
     * Releases the player before the full player opens. release() waits for the playback thread
     * to shut down, which closes the stream connection — so a one-connection IPTV account is free
     * again by the time the full player asks for the same channel.
     */
    fun stop() {
        player?.release()
        player = null
        channel = null
        ready = false
    }

    fun pause() {
        paused = channel
        stop()
    }

    fun resume() {
        paused?.let { play(it) }
        paused = null
    }

    fun release() {
        stop()
    }
}

@Composable
fun rememberLivePreview(): LivePreview {
    val ctx = LocalContext.current
    val preview = remember { LivePreview(ctx) }
    @Suppress("DEPRECATION")
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_PAUSE -> preview.pause()
                Lifecycle.Event.ON_RESUME -> preview.resume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            preview.release()
        }
    }
    return preview
}

/** 16:9 video window showing [preview], with the channel logo until the picture starts. */
@OptIn(UnstableApi::class)
@Composable
fun LivePreviewWindow(preview: LivePreview, ch: Channel?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    player = preview.player
                }
            },
            // The player is recreated after each stop, so keep the view pointed at the current one.
            update = { view -> if (view.player !== preview.player) view.player = preview.player },
            modifier = Modifier.fillMaxSize(),
        )
        if (!preview.ready) {
            Box(Modifier.fillMaxSize().background(Palette.Card), contentAlignment = Alignment.Center) {
                if (ch != null) {
                    Img(ch.logo, ch.name, Modifier.fillMaxSize().padding(22.dp), contentScale = ContentScale.Fit, background = Color.Transparent)
                }
                when {
                    preview.failed -> Text(
                        "Preview unavailable",
                        color = Palette.Muted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
                    )
                    preview.channel != null -> CircularProgressIndicator(
                        color = Palette.Text,
                        strokeWidth = 2.dp,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(18.dp),
                    )
                }
            }
        } else {
            Column(Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Box(Modifier.background(Palette.Live, RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                    Text("LIVE", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
