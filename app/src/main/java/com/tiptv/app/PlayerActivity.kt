package com.tiptv.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import com.tiptv.app.data.Http
import com.tiptv.app.data.MediaKind
import com.tiptv.app.data.Catchup
import com.tiptv.app.data.OpenSubtitles
import com.tiptv.app.data.PlayState
import com.tiptv.app.data.Program
import com.tiptv.app.ui.PlayerGuideOverlay
import com.tiptv.app.ui.TiptvTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import com.tiptv.app.data.Repo
import com.tiptv.app.data.Store
import com.tiptv.app.data.SubtitleQuery
import com.tiptv.app.data.VodItem
import com.tiptv.app.data.WatchEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormat
import java.util.Date

/**
 * Full-screen player.
 *  Live: ▲/▼ or CH+/CH− zap, digits jump to a channel number, OK shows info / controls.
 *  VOD:  standard transport controls, resume position, auto-plays the next episode.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {

    companion object {
        const val EXTRA_LIVE = "live"
        const val EXTRA_RESUME = "resume"
        private const val LOADING = "Loading…"
    }

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var infoBox: LinearLayout
    private lateinit var infoTitle: TextView
    private lateinit var infoSub: TextView
    private lateinit var infoEpg: TextView
    private lateinit var statusText: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var live = false
    private var retries = 0
    private var current: VodItem? = null
    private val numberBuffer = StringBuilder()

    private val hideInfo = Runnable { infoBox.visibility = View.GONE }
    private val hideStatus = Runnable { statusText.visibility = View.GONE }
    private val refreshInfo = Runnable { if (live && infoBox.visibility == View.VISIBLE) fillChannelInfo() }
    private val commitNumber = Runnable { jumpToNumber() }
    private val progressTick = object : Runnable {
        override fun run() {
            saveProgress()
            if (startReported) reportProgress(if (player.isPlaying) PlayState.PLAYING else PlayState.PAUSED)
            handler.postDelayed(this, 10_000)
        }
    }

    private val scope = MainScope()
    private lateinit var overlayView: ComposeView
    private var overlayOpen by mutableStateOf(false)
    /** The past show being played from catch-up, or null for the live stream. */
    private var catchupProgram: Program? = null
    private var itemJob: Job? = null
    private var startReported = false
    private var autoSubTried = false
    private var finished = false

    private val listener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                player.seekToDefaultPosition()
                player.prepare()
                return
            }
            if (live && retries < 6) {
                retries++
                status("Connection lost – retrying ($retries/6)…")
                handler.postDelayed({ reconnect() }, 2000L * retries)
            } else {
                status("Can't play this stream (${error.errorCodeName})")
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> {
                    retries = 0
                    if (statusText.text.toString() == LOADING) {
                        handler.removeCallbacks(hideStatus)
                        statusText.visibility = View.GONE
                    } else if (statusText.visibility == View.VISIBLE) {
                        handler.postDelayed(hideStatus, 2500)
                    }
                    if (!live && !startReported) {
                        startReported = true
                        reportProgress(PlayState.STARTED)
                    }
                }
                Player.STATE_ENDED -> when {
                    live && catchupProgram != null -> onCatchupEnded()
                    live -> reconnect()
                    else -> onVodEnded()
                }
                else -> Unit
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!live && startReported && player.playbackState == Player.STATE_READY) {
                reportProgress(if (isPlaying) PlayState.PLAYING else PlayState.PAUSED)
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (!live) maybeFetchSubtitles(tracks)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        live = intent.getBooleanExtra(EXTRA_LIVE, false)
        if ((live && Playback.channels.isEmpty()) || (!live && Playback.queue.isEmpty())) {
            finish()
            return
        }
        buildUi()
        buildPlayer()

        if (live) {
            val pending = Playback.pendingCatchup
            Playback.pendingCatchup = null
            if (pending != null) playCatchup(Playback.channelIndex, pending) else playChannel(Playback.channelIndex)
        } else {
            playQueueItem(Playback.queueIndex, resume = intent.getBooleanExtra(EXTRA_RESUME, true))
            handler.postDelayed(progressTick, 10_000)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    overlayOpen -> hideOverlay()
                    playerView.isControllerFullyVisible -> playerView.hideController()
                    else -> finish()
                }
            }
        })
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun label(sizeSp: Float, bold: Boolean, color: Int) = TextView(this).apply {
        textSize = sizeSp
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setShadowLayer(6f, 0f, 1f, Color.BLACK)
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            setControllerShowTimeoutMs(4000)
            setControllerAutoShow(!live)
            setShowSubtitleButton(true)
            if (live) {
                setShowFastForwardButton(false)
                setShowRewindButton(false)
                setShowNextButton(false)
                setShowPreviousButton(false)
            } else {
                setShowNextButton(Playback.queue.size > 1)
                setShowPreviousButton(Playback.queue.size > 1)
            }
            isFocusable = true
            isFocusableInTouchMode = true
            keepScreenOn = true
        }
        root.addView(playerView)
        applySubtitleStyle()

        infoBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(90), dp(56), dp(40))
            background = GradientDrawable(
                GradientDrawable.Orientation.BOTTOM_TOP,
                intArrayOf(0xF0000000.toInt(), 0x00000000),
            )
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM)
            visibility = View.GONE
        }
        infoTitle = label(28f, true, Color.WHITE)
        infoSub = label(15f, false, 0xFFB4B4C8.toInt()).apply { setPadding(0, dp(4), 0, 0) }
        infoEpg = label(17f, false, Color.WHITE).apply { setPadding(0, dp(12), 0, 0) }
        infoBox.addView(infoTitle)
        infoBox.addView(infoSub)
        infoBox.addView(infoEpg)
        root.addView(infoBox)

        statusText = label(18f, true, Color.WHITE).apply {
            setBackgroundColor(0xC0000000.toInt())
            setPadding(dp(20), dp(10), dp(20), dp(10))
            layoutParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                setMargins(dp(36), dp(36), dp(36), dp(36))
            }
            visibility = View.GONE
        }
        root.addView(statusText)

        overlayView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            visibility = View.GONE
            setContent {
                if (overlayOpen) {
                    TiptvTheme(transparent = true) {
                        PlayerGuideOverlay(
                            channels = Playback.channels,
                            currentIndex = Playback.channelIndex,
                            onPlay = { i ->
                                hideOverlay()
                                if (i != Playback.channelIndex || catchupProgram != null) playChannel(i)
                            },
                            onCatchup = { i, p ->
                                hideOverlay()
                                playCatchup(i, p)
                            },
                        )
                    }
                }
            }
        }
        root.addView(overlayView)

        setContentView(root)
        playerView.requestFocus()
    }

    // ------------------------------------------------------------------ overlay guide

    private fun showOverlay() {
        if (!live || Playback.channels.isEmpty()) return
        handler.removeCallbacks(hideInfo)
        infoBox.visibility = View.GONE
        playerView.hideController()
        overlayView.visibility = View.VISIBLE
        overlayOpen = true
    }

    private fun hideOverlay() {
        overlayOpen = false
        overlayView.visibility = View.GONE
        playerView.requestFocus()
    }

    private fun setSeekControls(seekable: Boolean) {
        playerView.setShowFastForwardButton(seekable)
        playerView.setShowRewindButton(seekable)
    }

    private fun buildPlayer() {
        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Store.userAgent)
        val dataSource = DefaultDataSource.Factory(this, http)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
            .setConstantBitrateSeekingEnabled(true)
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractors))
            .build()
        player.playWhenReady = true
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredTextLanguage(Store.subLang)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !Store.subtitlesOn)
            .build()
        player.addListener(listener)
        playerView.player = player
    }

    private fun mediaItem(
        url: String,
        title: String,
        art: String?,
        subtitles: List<MediaItem.SubtitleConfiguration> = emptyList(),
    ): MediaItem {
        val b = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtworkUri(art?.let { Uri.parse(it) })
                    .build()
            )
        if (url.contains("m3u8", ignoreCase = true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (subtitles.isNotEmpty()) b.setSubtitleConfigurations(subtitles)
        return b.build()
    }

    // ------------------------------------------------------------------ subtitles

    private fun subtitleConfig(url: String, mime: String, language: String?, label: String, preferred: Boolean) =
        MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
            .setMimeType(mime)
            .setLanguage(language)
            .setLabel(label)
            .setSelectionFlags(if (preferred) C.SELECTION_FLAG_DEFAULT else 0)
            .build()

    private fun applySubtitleStyle() {
        val sv = playerView.subtitleView ?: return
        val scale = floatArrayOf(0.8f, 1f, 1.3f, 1.6f)[Store.subSize.coerceIn(0, 3)]
        sv.setApplyEmbeddedStyles(false)
        sv.setApplyEmbeddedFontSizes(false)
        sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * scale)
        val (background, edge) = when (Store.subStyle) {
            "box" -> 0xB3000000.toInt() to CaptionStyleCompat.EDGE_TYPE_NONE
            "shadow" -> Color.TRANSPARENT to CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            else -> Color.TRANSPARENT to CaptionStyleCompat.EDGE_TYPE_OUTLINE
        }
        sv.setStyle(CaptionStyleCompat(Color.WHITE, background, Color.TRANSPARENT, edge, Color.BLACK, null))
    }

    /** Subtitles stored on Plex / Jellyfin, plus the OpenSubtitles file picked for this item. */
    private suspend fun externalSubtitles(item: VodItem): List<MediaItem.SubtitleConfiguration> {
        val out = ArrayList<MediaItem.SubtitleConfiguration>()
        Repo.serverSubtitles(item).forEach {
            out += subtitleConfig(it.url, it.mimeType, it.language, it.label, preferred = false)
        }
        Store.subtitleChoices[item.key]?.let { c ->
            val link = runCatching { withContext(Dispatchers.IO) { OpenSubtitles.downloadLink(c.fileId) } }.getOrNull()
            if (link != null) {
                out += subtitleConfig(link, MimeTypes.APPLICATION_SUBRIP, c.language, "OpenSubtitles · ${c.label}", preferred = true)
            } else {
                status("Couldn't download the chosen subtitles", 4000)
            }
        }
        return out
    }

    private fun sameLanguage(a: String?, b: String?): Boolean {
        val x = Util.normalizeLanguageCode(a ?: return false)?.substringBefore('-') ?: return false
        val y = Util.normalizeLanguageCode(b ?: return false)?.substringBefore('-') ?: return false
        return x.equals(y, ignoreCase = true)
    }

    /** If the video has no subtitles in the preferred language, fetch the best match from OpenSubtitles. */
    private fun maybeFetchSubtitles(tracks: Tracks) {
        val item = current ?: return
        if (autoSubTried || tracks.isEmpty) return
        if (!Store.subtitlesOn || !Store.osAuto || !OpenSubtitles.enabled) return
        if (Store.subtitleChoices.containsKey(item.key)) return
        autoSubTried = true
        val lang = Store.subLang
        val has = tracks.groups.any { g ->
            g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { i -> sameLanguage(g.getTrackFormat(i).language, lang) }
        }
        if (has) return
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    val tmdb = item.tmdbId ?: Repo.tmdbId(item.title, item.kind == MediaKind.EPISODE, item.year)
                    val query = SubtitleQuery(item.title, item.year, item.season, item.episode)
                    val best = OpenSubtitles.search(query, lang, tmdb).firstOrNull() ?: return@runCatching null
                    best to OpenSubtitles.downloadLink(best.fileId)
                }.getOrNull()
            }
            if (found == null || current !== item || finished) return@launch
            val (result, link) = found
            val existing = player.currentMediaItem?.localConfiguration?.subtitleConfigurations.orEmpty()
            val pos = player.currentPosition
            player.setMediaItem(
                mediaItem(
                    item.url, item.title, item.image,
                    existing + subtitleConfig(link, MimeTypes.APPLICATION_SUBRIP, result.language, "OpenSubtitles · ${result.release}", preferred = true),
                ),
                pos,
            )
            player.prepare()
            player.play()
            status("Subtitles added from OpenSubtitles", 3000)
        }
    }

    private fun reportProgress(state: PlayState) {
        if (live || !::player.isInitialized) return
        val item = current ?: return
        val dur = player.duration.let { if (it == C.TIME_UNSET || it < 0) 0L else it }
        Repo.report(item, player.currentPosition, dur, state)
    }

    // ------------------------------------------------------------------ live

    private fun playChannel(index: Int) {
        val list = Playback.channels
        if (list.isEmpty()) return
        val idx = ((index % list.size) + list.size) % list.size
        Playback.channelIndex = idx
        val ch = list[idx]
        retries = 0
        catchupProgram = null
        setSeekControls(false)
        playerView.setControllerAutoShow(false)
        handler.removeCallbacksAndMessages(null)
        player.setMediaItem(mediaItem(ch.url, ch.name, ch.logo))
        player.prepare()
        player.play()
        Store.addRecent(ch.id)
        Repo.requestShortEpg(ch)
        showChannelInfo()
    }

    /** Plays [p] on channel [index] from the provider's archive, with seeking. */
    private fun playCatchup(index: Int, p: Program) {
        val list = Playback.channels
        val ch = list.getOrNull(index) ?: return
        val url = Catchup.url(ch, p)
        if (url == null) {
            status("Catch-up isn't available for ${ch.name}", 3000)
            if (Playback.channelIndex != index || player.playbackState == Player.STATE_IDLE) playChannel(index)
            return
        }
        Playback.channelIndex = index
        retries = 0
        catchupProgram = p
        setSeekControls(true)
        handler.removeCallbacksAndMessages(null)
        player.setMediaItem(mediaItem(url, p.title.ifBlank { ch.name }, ch.logo))
        player.prepare()
        player.play()
        Store.addRecent(ch.id)
        showChannelInfo()
        handler.postDelayed({ if (catchupProgram === p) playerView.showController() }, 800)
    }

    /** Catch-up show finished: carry on with the next one, or go back to live. */
    private fun onCatchupEnded() {
        val ch = Playback.channels.getOrNull(Playback.channelIndex) ?: return
        val cur = catchupProgram ?: return
        val now = System.currentTimeMillis()
        val next = Repo.programs(ch).firstOrNull { it.start >= cur.end - 60_000L && it.start > cur.start }
        if (next != null && next.end <= now && Catchup.available(ch, next, now)) {
            playCatchup(Playback.channelIndex, next)
        } else {
            status("Back to live", 2500)
            playChannel(Playback.channelIndex)
        }
    }

    private fun reconnect() {
        if (!live) return
        val ch = Playback.channels.getOrNull(Playback.channelIndex) ?: return
        val p = catchupProgram
        if (p != null) {
            val url = Catchup.url(ch, p) ?: return
            val pos = player.currentPosition
            player.setMediaItem(mediaItem(url, p.title.ifBlank { ch.name }, ch.logo), pos)
        } else {
            player.setMediaItem(mediaItem(ch.url, ch.name, ch.logo))
        }
        player.prepare()
        player.play()
    }

    private fun showChannelInfo() {
        fillChannelInfo()
        infoBox.visibility = View.VISIBLE
        handler.removeCallbacks(hideInfo)
        handler.postDelayed(hideInfo, 5000)
        handler.removeCallbacks(refreshInfo)
        handler.postDelayed(refreshInfo, 1500)
    }

    private fun fillChannelInfo() {
        val ch = Playback.channels.getOrNull(Playback.channelIndex) ?: return
        val catchup = catchupProgram
        if (catchup != null) {
            val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
            infoTitle.text = catchup.title.ifBlank { ch.name }
            infoSub.text = "CATCH-UP   ·   ${ch.num}  ${ch.name}   ·   " +
                "${com.tiptv.app.ui.dayLabel(catchup.start)} ${fmt.format(Date(catchup.start))} – ${fmt.format(Date(catchup.end))}" +
                "   ·   ▲▼ back to live"
            infoEpg.text = catchup.desc ?: ""
            infoEpg.visibility = if (catchup.desc.isNullOrBlank()) View.GONE else View.VISIBLE
            return
        }
        val category = Repo.library?.liveCategories?.firstOrNull { it.id == ch.categoryId }?.name
        infoTitle.text = "${ch.num}   ${ch.name}"
        infoSub.text = listOfNotNull(
            category,
            "${Playback.channelIndex + 1} of ${Playback.channels.size}",
            "▲▼ change channel  ·  ◀ guide  ·  OK for controls",
        ).joinToString("   ·   ")
        val (cur, next) = Repo.nowNext(ch)
        val fmt = DateFormat.getTimeInstance(DateFormat.SHORT)
        val epgText = buildString {
            if (cur != null) append("NOW   ${fmt.format(Date(cur.start))} – ${fmt.format(Date(cur.end))}   ${cur.title}")
            if (next != null) {
                if (isNotEmpty()) append('\n')
                append("NEXT  ${fmt.format(Date(next.start))}   ${next.title}")
            }
        }
        infoEpg.text = epgText
        infoEpg.visibility = if (epgText.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun jumpToNumber() {
        val n = numberBuffer.toString().toIntOrNull()
        numberBuffer.setLength(0)
        if (n == null) return
        val list = Playback.channels
        val idx = list.indexOfFirst { it.num == n }.takeIf { it >= 0 }
            ?: (n - 1).takeIf { it in list.indices }
        if (idx != null) {
            statusText.visibility = View.GONE
            playChannel(idx)
        } else {
            status("No channel $n", 2000)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The overlay guide handles its own keys; Back is handled by the back callback.
        if (overlayOpen) return super.dispatchKeyEvent(event)
        if (live && !playerView.isControllerFullyVisible) {
            val down = event.action == KeyEvent.ACTION_DOWN
            val watchingCatchup = catchupProgram != null
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!watchingCatchup) {
                    if (down && event.repeatCount == 0) showOverlay()
                    return true
                }
                KeyEvent.KEYCODE_GUIDE -> {
                    if (down) showOverlay()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    // During catch-up the first press goes back to live on the same channel.
                    if (down) playChannel(if (watchingCatchup) Playback.channelIndex else Playback.channelIndex - 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    if (down) playChannel(if (watchingCatchup) Playback.channelIndex else Playback.channelIndex + 1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (!watchingCatchup) {
                    if (down && event.repeatCount == 0) {
                        if (infoBox.visibility == View.VISIBLE) {
                            infoBox.visibility = View.GONE
                            playerView.showController()
                        } else {
                            showChannelInfo()
                        }
                    }
                    return true
                }
                KeyEvent.KEYCODE_INFO -> {
                    if (down) showChannelInfo()
                    return true
                }
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> {
                    if (down) {
                        if (numberBuffer.length < 5) numberBuffer.append(event.keyCode - KeyEvent.KEYCODE_0)
                        status("Channel  $numberBuffer")
                        handler.removeCallbacks(commitNumber)
                        handler.postDelayed(commitNumber, 1500)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ------------------------------------------------------------------ VOD

    private fun playQueueItem(index: Int, resume: Boolean) {
        val item = Playback.queue.getOrNull(index)
        if (item == null) {
            finish()
            return
        }
        Playback.queueIndex = index
        current = item
        startReported = false
        autoSubTried = false
        val saved = if (resume) Store.watchEntry(item.key) else null
        val start = if (saved != null && Store.isResumable(saved)) saved.position else 0L

        // A subtitle picked for this item turns subtitles on for it even if they're off by default.
        val choice = Store.subtitleChoices[item.key]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredTextLanguage(choice?.language?.ifBlank { null } ?: Store.subLang)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !(Store.subtitlesOn || choice != null))
            .build()

        player.stop()
        status(LOADING)
        itemJob?.cancel()
        itemJob = scope.launch {
            val subs = withTimeoutOrNull(6_000) { externalSubtitles(item) } ?: emptyList()
            if (current !== item) return@launch
            player.setMediaItem(mediaItem(item.url, item.title, item.image, subs), start)
            player.prepare()
            player.play()
        }

        infoTitle.text = item.title
        infoSub.text = item.subtitle ?: ""
        infoEpg.visibility = View.GONE
        infoBox.visibility = View.VISIBLE
        handler.removeCallbacks(hideInfo)
        handler.postDelayed(hideInfo, 4000)
    }

    private fun saveProgress() {
        if (live || !::player.isInitialized) return
        val item = current ?: return
        val pos = player.currentPosition
        val dur = player.duration.let { if (it == C.TIME_UNSET || it < 0) 0L else it }
        if (pos < 5_000) return
        Store.saveWatch(
            WatchEntry(item.key, item.kind, item.title, item.subtitle, item.image, item.url, pos, dur, System.currentTimeMillis(), item.parentId)
        )
    }

    private fun onVodEnded() {
        current?.let { item ->
            val dur = player.duration.let { if (it == C.TIME_UNSET || it < 0) 0L else it }
            Store.saveWatch(
                WatchEntry(item.key, item.kind, item.title, item.subtitle, item.image, item.url, dur, dur, System.currentTimeMillis(), item.parentId)
            )
            Repo.report(item, dur, dur, PlayState.FINISHED)
        }
        val next = Playback.queueIndex + 1
        if (next < Playback.queue.size) {
            playQueueItem(next, resume = false)
        } else {
            finished = true
            finish()
        }
    }

    // ------------------------------------------------------------------ misc

    private fun status(message: String, autoHideMs: Long = 0) {
        statusText.text = message
        statusText.visibility = View.VISIBLE
        handler.removeCallbacks(hideStatus)
        if (autoHideMs > 0) handler.postDelayed(hideStatus, autoHideMs)
    }

    override fun onStart() {
        super.onStart()
        if (::player.isInitialized) {
            if (live && player.playbackState == Player.STATE_IDLE) reconnect()
            player.play()
        }
    }

    override fun onStop() {
        super.onStop()
        if (::player.isInitialized) {
            saveProgress()
            if (!finished && startReported) reportProgress(PlayState.STOPPED)
            if (live) player.stop() else player.pause()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        handler.removeCallbacksAndMessages(null)
        if (::player.isInitialized) {
            saveProgress()
            player.removeListener(listener)
            player.release()
        }
        super.onDestroy()
    }
}
