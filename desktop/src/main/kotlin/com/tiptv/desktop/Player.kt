package com.tiptv.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import com.sun.jna.NativeLibrary
import com.tiptv.app.data.Channel
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.PlayState
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import com.tiptv.app.data.VodItem
import com.tiptv.app.data.WatchEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.TrackDescription
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.CallbackVideoSurface
import uk.co.caprica.vlcj.player.embedded.videosurface.VideoSurfaceAdapters
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.io.File
import java.nio.ByteBuffer
import javax.swing.SwingUtilities

/** VLC's engine, from the copy bundled with the app (or an installed VLC as a fallback). */
object Vlc {
    private var factory: MediaPlayerFactory? = null
    var error: String? = null
        private set

    @Synchronized
    fun factory(): MediaPlayerFactory? {
        factory?.let { return it }
        if (error != null) return null
        return try {
            val bundled = System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") }?.takeIf { File(it, "libvlc.dll").exists() }
            if (bundled != null) {
                NativeLibrary.addSearchPath("libvlc", bundled.absolutePath)
                NativeLibrary.addSearchPath("libvlccore", bundled.absolutePath)
            }
            MediaPlayerFactory("--quiet", "--no-video-title-show", "--avcodec-hw=any").also { factory = it }
        } catch (t: Throwable) {
            error = "The video engine couldn't start (${t.message ?: t.javaClass.simpleName})."
            null
        }
    }

    fun release() {
        runCatching { factory?.release() }
        factory = null
    }
}

/** Draws VLC's decoded frames into a Compose image (so controls can sit on top of the video). */
private class FrameSink(private val onFrame: (ImageBitmap) -> Unit) {
    private var info: ImageInfo? = null
    private var bytes: ByteArray? = null
    private val bitmap = Bitmap()
    private var width = 0
    private var height = 0

    val formatCallback = object : BufferFormatCallback {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat {
            width = sourceWidth
            height = sourceHeight
            return RV32BufferFormat(sourceWidth, sourceHeight)
        }

        override fun allocatedBuffers(buffers: Array<ByteBuffer>) {
            bytes = ByteArray(buffers[0].limit())
            info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        }
    }

    val renderCallback = object : RenderCallback {
        override fun display(mediaPlayer: MediaPlayer, nativeBuffers: Array<ByteBuffer>, bufferFormat: BufferFormat) {
            val b = bytes ?: return
            val i = info ?: return
            val buf = nativeBuffers[0]
            buf.rewind()
            buf.get(b, 0, minOf(b.size, buf.remaining()))
            buf.rewind()
            SwingUtilities.invokeLater {
                bitmap.installPixels(i, b, bufferFormat.width * 4)
                onFrame(bitmap.asComposeImageBitmap())
            }
        }
    }
}

/** One playback session: VOD queue or live channel list. */
private class Session(val request: PlayRequest) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var frame by mutableStateOf<ImageBitmap?>(null)
    var playing by mutableStateOf(false)
    var buffering by mutableStateOf(true)
    var time by mutableLongStateOf(0L)
    var length by mutableLongStateOf(0L)
    var error by mutableStateOf<String?>(null)
    var volume by mutableIntStateOf(100)
    var muted by mutableStateOf(false)
    var audioTracks by mutableStateOf<List<TrackDescription>>(emptyList())
    var subTracks by mutableStateOf<List<TrackDescription>>(emptyList())
    var audioTrack by mutableIntStateOf(-1)
    var subTrack by mutableIntStateOf(-1)
    var index by mutableIntStateOf(
        when (request) {
            is PlayRequest.Vod -> request.index
            is PlayRequest.Live -> request.index
        }
    )
    private var resumeFirst = (request as? PlayRequest.Vod)?.resume ?: false
    val live = request is PlayRequest.Live

    private val sink = FrameSink { frame = it }
    val player: EmbeddedMediaPlayer? = Vlc.factory()?.mediaPlayers()?.newEmbeddedMediaPlayer()

    val item: VodItem? get() = (request as? PlayRequest.Vod)?.items?.getOrNull(index)
    val channel: Channel? get() = (request as? PlayRequest.Live)?.channels?.getOrNull(index)

    init {
        val mp = player
        if (mp == null) {
            error = Vlc.error ?: "The video engine isn't available."
        } else {
            mp.videoSurface().set(CallbackVideoSurface(sink.formatCallback, sink.renderCallback, true, VideoSurfaceAdapters.getVideoSurfaceAdapter()))
            mp.events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                override fun playing(mediaPlayer: MediaPlayer) = ui {
                    playing = true
                    buffering = false
                    refreshTracks()
                    item?.let { Repo.report(it, time, length, PlayState.PLAYING) }
                }

                override fun paused(mediaPlayer: MediaPlayer) = ui {
                    playing = false
                    item?.let { Repo.report(it, time, length, PlayState.PAUSED) }
                }

                override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) = ui { time = newTime }
                override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) = ui { length = newLength }
                override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) = ui { buffering = newCache < 100f }
                override fun finished(mediaPlayer: MediaPlayer) = ui { onFinished() }
                override fun error(mediaPlayer: MediaPlayer) = ui {
                    error = if (live) "This channel isn't playing right now." else "This video couldn't be played."
                }
            })
            start()
            scope.launch {
                while (isActive) {
                    delay(10_000)
                    saveProgress()
                }
            }
        }
    }

    private fun ui(block: () -> Unit) = SwingUtilities.invokeLater(block)

    fun start() {
        val mp = player ?: return
        error = null
        buffering = true
        time = 0
        length = 0
        frame = null
        val ua = ":http-user-agent=${Store.userAgent}"
        if (live) {
            val ch = channel ?: return
            Store.addRecent(ch.id)
            Thread { mp.media().play(ch.url, ua, ":network-caching=2000") }.start()
        } else {
            val it = item ?: return
            val resumeAt = if (resumeFirst) Store.watch[it.key]?.takeIf { w -> Store.isResumable(w) }?.position ?: 0L else 0L
            resumeFirst = true // later queue items resume too
            scope.launch {
                val url = runCatching { Repo.streamUrl(it) }.getOrDefault(it.url)
                val opts = buildList {
                    add(ua)
                    add(":network-caching=1500")
                    if (resumeAt > 5_000) add(":start-time=${resumeAt / 1000}")
                }.toTypedArray()
                Thread { mp.media().play(url, *opts) }.start()
                Repo.report(it, resumeAt, 0, PlayState.STARTED)
            }
        }
    }

    fun refreshTracks() {
        val mp = player ?: return
        Thread {
            val a = runCatching { mp.audio().trackDescriptions() }.getOrDefault(emptyList())
            val s = runCatching { mp.subpictures().trackDescriptions() }.getOrDefault(emptyList())
            val at = runCatching { mp.audio().track() }.getOrDefault(-1)
            val stk = runCatching { mp.subpictures().track() }.getOrDefault(-1)
            ui {
                audioTracks = a
                subTracks = s
                audioTrack = at
                subTrack = stk
            }
        }.start()
    }

    fun togglePlay() {
        val mp = player ?: return
        if (live && !playing) start() else Thread { mp.controls().pause() }.start()
    }

    fun seekBy(ms: Long) {
        if (live) return
        val mp = player ?: return
        val target = (time + ms).coerceIn(0, if (length > 0) length - 1000 else Long.MAX_VALUE)
        time = target
        Thread { mp.controls().setTime(target) }.start()
    }

    fun seekTo(fraction: Float) {
        if (live || length <= 0) return
        seekBy((fraction * length).toLong() - time)
    }

    fun changeVolume(v: Int) {
        volume = v.coerceIn(0, 150)
        muted = false
        player?.let { mp -> Thread { mp.audio().setVolume(volume); mp.audio().isMute = false }.start() }
    }

    fun toggleMute() {
        muted = !muted
        player?.let { mp -> Thread { mp.audio().isMute = muted }.start() }
    }

    fun setAudio(id: Int) {
        audioTrack = id
        player?.let { mp -> Thread { mp.audio().setTrack(id) }.start() }
    }

    fun setSubtitle(id: Int) {
        subTrack = id
        player?.let { mp -> Thread { mp.subpictures().setTrack(id) }.start() }
    }

    val hasNext: Boolean get() = when (request) {
        is PlayRequest.Vod -> index < request.items.lastIndex
        is PlayRequest.Live -> request.channels.size > 1
    }

    fun next() {
        saveProgress()
        when (request) {
            is PlayRequest.Vod -> if (index < request.items.lastIndex) index++ else return
            is PlayRequest.Live -> index = (index + 1) % request.channels.size
        }
        start()
    }

    fun previousChannel() {
        val r = request as? PlayRequest.Live ?: return
        index = (index - 1 + r.channels.size) % r.channels.size
        start()
    }

    private fun onFinished() {
        playing = false
        if (live) {
            error = "The stream ended."
            return
        }
        item?.let {
            val dur = if (length > 0) length else time
            Store.saveWatch(WatchEntry(it.key, it.kind, it.title, it.subtitle, it.image, it.url, dur, dur, System.currentTimeMillis(), it.parentId))
            Repo.report(it, dur, dur, PlayState.FINISHED)
        }
        if (hasNext) next() else Playback.close()
    }

    fun saveProgress() {
        val it = item ?: return
        if (time < 5_000) return
        Store.saveWatch(WatchEntry(it.key, it.kind, it.title, it.subtitle, it.image, it.url, time, length, System.currentTimeMillis(), it.parentId))
    }

    fun release() {
        saveProgress()
        item?.let { Repo.report(it, time, length, PlayState.STOPPED) }
        scope.cancel()
        val mp = player ?: return
        Thread {
            runCatching { mp.controls().stop() }
            runCatching { mp.release() }
        }.start()
    }
}

/** Keys the player handles while it's open (set by [PlayerScreen], read by the window). */
object PlayerKeys {
    var handler: ((KeyEvent) -> Boolean)? = null
}

private val SeekRed = Color(0xFFE50914)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(request: PlayRequest, window: WindowState) {
    val s = remember(request) { Session(request) }
    DisposableEffect(s) {
        onDispose {
            s.release()
            PlayerKeys.handler = null
            if (window.placement == WindowPlacement.Fullscreen) window.placement = WindowPlacement.Floating
        }
    }
    var controls by remember { mutableStateOf(true) }
    var lastMove by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lastMove, s.playing) {
        controls = true
        if (s.playing) {
            delay(3500)
            controls = false
        }
    }
    fun poke() {
        lastMove = System.currentTimeMillis()
    }
    fun toggleFullscreen() {
        window.placement = if (window.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
    }

    PlayerKeys.handler = handler@{ e ->
        if (e.type != KeyEventType.KeyDown) return@handler false
        poke()
        when (e.key) {
            Key.Spacebar, Key.K, Key.MediaPlayPause -> s.togglePlay()
            Key.DirectionLeft -> if (s.live) s.previousChannel() else s.seekBy(-10_000)
            Key.DirectionRight -> if (s.live) s.next() else s.seekBy(10_000)
            Key.DirectionUp -> if (s.live) s.previousChannel() else s.changeVolume(s.volume + 10)
            Key.DirectionDown -> if (s.live) s.next() else s.changeVolume(s.volume - 10)
            Key.PageUp -> s.previousChannel()
            Key.PageDown, Key.N -> if (s.hasNext) s.next()
            Key.F, Key.Enter -> toggleFullscreen()
            Key.M -> s.toggleMute()
            Key.Escape -> if (window.placement == WindowPlacement.Fullscreen) window.placement = WindowPlacement.Floating else Playback.close()
            Key.Backspace -> Playback.close()
            else -> return@handler false
        }
        true
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .onPointerEvent(PointerEventType.Move) { poke() }
            .pointerInput(s) {
                detectTapGestures(
                    onDoubleTap = { toggleFullscreen() },
                    onTap = {
                        poke()
                        s.togglePlay()
                    },
                )
            }
    ) {
        s.frame?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        if (s.buffering && s.error == null) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(48.dp).align(Alignment.Center))
        }
        s.error?.let {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(it, color = Palette.Text, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton("Try again", { s.start() }, primary = true)
                    if (s.live && s.hasNext) PillButton("Next channel", { s.next() })
                    PillButton("Close", { Playback.close() })
                }
            }
        }
        AnimatedVisibility(controls || !s.playing, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Controls(s, window.placement == WindowPlacement.Fullscreen, ::toggleFullscreen)
        }
    }
}

@Composable
private fun Controls(s: Session, fullscreen: Boolean, toggleFullscreen: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        // Top: back and title.
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))).padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButtonGlass(Icons.AutoMirrored.Rounded.ArrowBack, "Back", { Playback.close() })
            Spacer(Modifier.width(16.dp))
            Column {
                val title = if (s.live) s.channel?.name.orEmpty() else s.item?.title.orEmpty()
                Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = if (s.live) s.channel?.let { Repo.nowNext(it).first?.title } else s.item?.subtitle
                if (!sub.isNullOrBlank()) Text(sub, color = Palette.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
        }
        // Bottom: seek bar and buttons.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(start = 28.dp, end = 28.dp, top = 40.dp, bottom = 20.dp)
        ) {
            if (!s.live) {
                var dragging by remember { mutableStateOf(false) }
                var dragValue by remember { mutableFloatStateOf(0f) }
                val fraction = if (s.length > 0) (s.time.toFloat() / s.length).coerceIn(0f, 1f) else 0f
                Slider(
                    value = if (dragging) dragValue else fraction,
                    onValueChange = {
                        dragging = true
                        dragValue = it
                    },
                    onValueChangeFinished = {
                        s.seekTo(dragValue)
                        dragging = false
                    },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = SeekRed, inactiveTrackColor = Color(0x55FFFFFF)),
                    modifier = Modifier.fillMaxWidth().height(28.dp),
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(formatClock(if (dragging) (dragValue * s.length).toLong() else s.time), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    if (s.length > 0) Text("-" + formatClock(s.length - s.time), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.background(Palette.Live, androidx.compose.foundation.shape.RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("LIVE", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("↑ ↓ change channel", color = Palette.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButtonGlass(if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (s.playing) "Pause" else "Play", { s.togglePlay() }, size = 48.dp)
                if (!s.live) {
                    IconButtonGlass(Icons.Rounded.Replay10, "Back 10 s", { s.seekBy(-10_000) })
                    IconButtonGlass(Icons.Rounded.Forward10, "Forward 10 s", { s.seekBy(10_000) })
                    if (s.hasNext) IconButtonGlass(Icons.Rounded.SkipNext, "Next episode", { s.next() })
                } else {
                    IconButtonGlass(Icons.Rounded.KeyboardArrowUp, "Previous channel", { s.previousChannel() })
                    IconButtonGlass(Icons.Rounded.KeyboardArrowDown, "Next channel", { s.next() })
                }
                IconButtonGlass(if (s.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp, "Mute", { s.toggleMute() })
                Slider(
                    value = s.volume / 150f,
                    onValueChange = { s.changeVolume((it * 150).toInt()) },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x55FFFFFF)),
                    modifier = Modifier.widthIn(max = 140.dp).width(140.dp),
                )
                Spacer(Modifier.weight(1f))
                TrackMenu(Icons.Rounded.Audiotrack, "Audio", s.audioTracks, s.audioTrack, { s.setAudio(it) }, { s.refreshTracks() })
                TrackMenu(Icons.Rounded.ClosedCaption, "Subtitles", s.subTracks, s.subTrack, { s.setSubtitle(it) }, { s.refreshTracks() })
                IconButtonGlass(if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen, "Full screen", toggleFullscreen)
            }
        }
    }
}

@Composable
private fun TrackMenu(
    icon: ImageVector,
    label: String,
    tracks: List<TrackDescription>,
    current: Int,
    onPick: (Int) -> Unit,
    onOpen: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButtonGlass(icon, label, {
            onOpen()
            open = true
        }, active = label == "Subtitles" && current >= 0)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Palette.Accent, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            if (tracks.isEmpty()) {
                DropdownMenuItem(text = { Text("None in this video", color = Palette.Muted) }, onClick = { open = false })
            }
            tracks.forEach { t ->
                DropdownMenuItem(
                    text = { Text((if (t.id() == current) "✓  " else "     ") + t.description()) },
                    onClick = {
                        onPick(t.id())
                        open = false
                    },
                )
            }
        }
    }
}
