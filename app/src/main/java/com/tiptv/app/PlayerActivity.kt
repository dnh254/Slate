package com.tiptv.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Html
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
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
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
import com.tiptv.app.data.MimeTypesCompat
import com.tiptv.app.data.OpenSubtitles
import com.tiptv.app.data.PlayState
import com.tiptv.app.data.Program
import com.tiptv.app.data.SpeechTrack
import com.tiptv.app.data.SubCue
import com.tiptv.app.data.SubTiming
import com.tiptv.app.data.SubtitleParser
import com.tiptv.app.data.SubtitleSyncSolver
import com.tiptv.app.data.Tmdb
import com.tiptv.app.ui.PlayerGuideOverlay
import com.tiptv.app.ui.SubOption
import com.tiptv.app.ui.SubPanelState
import com.tiptv.app.ui.SubtitlePanel
import com.tiptv.app.ui.TiptvTheme
import com.tiptv.app.ui.TvCanvas
import com.tiptv.app.ui.VodControls
import com.tiptv.app.ui.VodUi
import com.tiptv.app.ui.formatOffset
import com.tiptv.app.ui.isTouchDevice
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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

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
    private var urlJob: Job? = null
    /** Stream link of the current movie / episode, as looked up when it started. */
    private var currentUrl = ""
    private var startReported = false
    private var autoSubTried = false
    private var finished = false

    // ---- downloaded subtitles, drawn by us so their timing can be shifted on the fly
    private class ExtSub(val id: String, val label: String, val language: String?, val cues: List<SubCue>)

    private lateinit var extSubView: SubtitleView
    private lateinit var panelView: ComposeView

    // ---- movie / episode controls
    private lateinit var vodView: ComposeView
    private var controlsVisible by mutableStateOf(false)
    private var vodUi by mutableStateOf<VodUi?>(null)
    /** TMDB title logo for the current movie / show, when the TMDB add-on is on. */
    private var itemLogo: String? = null
    private val hideControlsRunnable = Runnable { hideControls() }
    private val vodUiTick = object : Runnable {
        override fun run() {
            if (!controlsVisible) return
            updateVodUi()
            handler.postDelayed(this, 500)
        }
    }
    private var panelOpen by mutableStateOf(false)
    private var panelState by mutableStateOf<SubPanelState?>(null)
    private var extSubs: List<ExtSub> = emptyList()
    /** Subtitle files only the player itself can show; loaded on request from the menu. */
    private var fallbackSubs: List<MediaItem.SubtitleConfiguration> = emptyList()
    private var activeExt: ExtSub? = null
    private var shownCues: List<SubCue> = emptyList()
    private var extLoaded = false
    private var tracksSeen = false
    private var subsDecided = false

    // ---- auto-sync
    private val speech = SpeechTrack()
    private var renderers: SyncRenderersFactory? = null
    private val syncSink: SyncAudioSink? get() = renderers?.sink
    /** Decode Dolby / DTS in the app (no passthrough) so the sync can hear it. */
    private var decodeAudio = false
    private var timing = SubTiming()
    private var manualTiming = false
    private var syncStatus = ""
    private var lastSync: SubtitleSyncSolver.Result? = null
    private var nextSolveAt = 90
    private var solving = false
    private val offsetEstimates = ArrayList<Long>()
    private var offsetMismatch = 0

    private val subTick = object : Runnable {
        override fun run() {
            drawExtCues()
            if (activeExt != null) handler.postDelayed(this, 50)
        }
    }
    private val syncTick = object : Runnable {
        override fun run() {
            measureAudioOffset()
            maybeSolve()
            handler.postDelayed(this, 1000)
        }
    }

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
            if (!live && controlsVisible) {
                updateVodUi()
                scheduleHideControls()
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (live || tracks.isEmpty) return
            if (checkAudioSupport(tracks)) return
            tracksSeen = true
            autoChooseSubtitles()
            refreshPanel()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        live = intent.getBooleanExtra(EXTRA_LIVE, false)
        // Recreated after Android closed the app in the background: bring back what was playing.
        if (!live && Playback.queue.isEmpty()) Playback.restoreVod()
        val restoreLive = live && Playback.channels.isEmpty()
        if ((restoreLive && !Playback.hasSavedLive()) || (!live && Playback.queue.isEmpty())) {
            finish()
            return
        }
        decodeAudio = !live && Store.autoSyncSubs
        buildUi()
        buildPlayer()

        if (restoreLive) {
            // Channels come from the library, which has to load again first.
            status(LOADING)
            scope.launch {
                if (Repo.state is com.tiptv.app.data.LoadState.Idle) Repo.reload()
                val lib = withTimeoutOrNull(90_000) {
                    while (Repo.library == null && Repo.state !is com.tiptv.app.data.LoadState.Failed) kotlinx.coroutines.delay(250)
                    Repo.library
                }
                if (lib == null || !Playback.restoreLive(lib)) {
                    finish()
                    return@launch
                }
                playChannel(Playback.channelIndex)
            }
        } else if (live) {
            val pending = Playback.pendingCatchup
            Playback.pendingCatchup = null
            if (pending != null) playCatchup(Playback.channelIndex, pending) else playChannel(Playback.channelIndex)
        } else {
            playQueueItem(Playback.queueIndex, resume = intent.getBooleanExtra(EXTRA_RESUME, true))
            handler.postDelayed(progressTick, 10_000)
            handler.postDelayed(syncTick, 1000)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    overlayOpen -> hideOverlay()
                    panelOpen -> hidePanel()
                    controlsVisible -> hideControls()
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
            setControllerAutoShow(false)
            setShowSubtitleButton(true)
            setShowFastForwardButton(false)
            setShowRewindButton(false)
            setShowNextButton(false)
            setShowPreviousButton(false)
            // Movies and episodes use Slate's own controls (VodControls) instead.
            useController = live
            isFocusable = true
            isFocusableInTouchMode = true
            keepScreenOn = true
        }
        root.addView(playerView)
        extSubView = SubtitleView(this).apply {
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        }
        root.addView(extSubView)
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
                if (overlayOpen) TvCanvas {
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

        vodView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            visibility = View.GONE
            setContent {
                val ui = vodUi
                if (controlsVisible && ui != null) TvCanvas {
                    TiptvTheme(transparent = true) {
                        VodControls(
                            ui = ui,
                            onSeekBy = { seekBy(it) },
                            onSeekTo = { seekTo(it) },
                            onPlayPause = ::togglePlay,
                            onNext = ::playNext,
                            onTracks = {
                                hideControls()
                                showPanel()
                            },
                            onSpeed = ::cycleSpeed,
                            onBackgroundTap = ::hideControls,
                        )
                    }
                }
            }
        }
        root.addView(vodView)
        // Touch screens: tapping the video shows the movie / episode controls.
        root.setOnClickListener { if (!live && !panelOpen) showControls() }

        panelView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
            visibility = View.GONE
            setContent {
                val s = panelState
                if (panelOpen && s != null) TvCanvas {
                    TiptvTheme(transparent = true) {
                        SubtitlePanel(
                            state = s,
                            onSelect = ::onPanelSelect,
                            onNudge = ::nudgeTiming,
                            onAutoSync = ::restartAutoSync,
                            onResetTiming = ::resetTiming,
                            onSelectAudio = ::onAudioSelect,
                        )
                    }
                }
            }
        }
        root.addView(panelView)

        // Phones and tablets have no remote: put the remote-only actions on buttons that
        // appear together with the player controls.
        if (live && isTouchDevice(this)) {
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START).apply {
                    setMargins(dp(16), dp(16), dp(16), dp(16))
                }
                visibility = View.GONE
            }
            fun button(text: String, onClick: () -> Unit) = label(15f, true, Color.WHITE).apply {
                this.text = text
                background = GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat()
                    setColor(0xB3000000.toInt())
                }
                setPadding(dp(16), dp(9), dp(16), dp(9))
                layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(10) }
                setOnClickListener { onClick() }
            }
            bar.addView(button("Guide") { showOverlay() })
            bar.addView(button("▲ Channel") {
                playChannel(if (catchupProgram != null) Playback.channelIndex else Playback.channelIndex - 1)
            })
            bar.addView(button("▼ Channel") {
                playChannel(if (catchupProgram != null) Playback.channelIndex else Playback.channelIndex + 1)
            })
            root.addView(bar)
            playerView.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                bar.visibility = if (overlayOpen || panelOpen) View.GONE else v
            })
        }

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
        val factory = SyncRenderersFactory(this, decodeAudio, speech)
        factory.setEnableDecoderFallback(true)
        renderers = factory
        player = ExoPlayer.Builder(this, factory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, extractors))
            .build()
        // Even with passthrough allowed, AAC/MP3 audio is decoded in the app and can be listened to.
        factory.sink?.enabled = !live && Store.autoSyncSubs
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
        val scale = floatArrayOf(0.8f, 1f, 1.3f, 1.6f)[Store.subSize.coerceIn(0, 3)]
        val (background, edge) = when (Store.subStyle) {
            "box" -> 0xB3000000.toInt() to CaptionStyleCompat.EDGE_TYPE_NONE
            "shadow" -> Color.TRANSPARENT to CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            else -> Color.TRANSPARENT to CaptionStyleCompat.EDGE_TYPE_OUTLINE
        }
        listOfNotNull(playerView.subtitleView, extSubView).forEach { sv ->
            sv.setApplyEmbeddedStyles(false)
            sv.setApplyEmbeddedFontSizes(false)
            sv.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * scale)
            sv.setStyle(CaptionStyleCompat(Color.WHITE, background, Color.TRANSPARENT, edge, Color.BLACK, null))
        }
    }

    /**
     * Downloads the OpenSubtitles file picked for this item and the subtitle files on Plex / Jellyfin.
     * Files we can read are drawn by us (so their timing can be fixed); anything else goes to the player.
     */
    private suspend fun loadExternalSubtitles(item: VodItem): Pair<List<ExtSub>, List<MediaItem.SubtitleConfiguration>> {
        val parsed = ArrayList<ExtSub>()
        val fallback = ArrayList<MediaItem.SubtitleConfiguration>()
        Store.subtitleChoices[item.key]?.let { c ->
            val cues = runCatching {
                withContext(Dispatchers.IO) {
                    SubtitleParser.parse(Http.getString(OpenSubtitles.downloadLink(c.fileId)), MimeTypesCompat.SUBRIP)
                }
            }.getOrNull()
            if (!cues.isNullOrEmpty()) {
                parsed += ExtSub("os:${c.fileId}", "OpenSubtitles · ${c.label}", c.language, cues)
            } else {
                status("Couldn't download the chosen subtitles", 4000)
            }
        }
        val server = runCatching { Repo.serverSubtitles(item) }.getOrDefault(emptyList())
        for (s in server) {
            val cues = if (s.mimeType == MimeTypesCompat.TTML) null else runCatching {
                withContext(Dispatchers.IO) { SubtitleParser.parse(Http.getString(s.url), s.mimeType) }
            }.getOrNull()
            if (!cues.isNullOrEmpty()) {
                parsed += ExtSub("srv:${s.label}|${s.language}", s.label, s.language, cues)
            } else {
                fallback += subtitleConfig(s.url, s.mimeType, s.language, s.label, preferred = false)
            }
        }
        return parsed to fallback
    }

    private fun sameLanguage(a: String?, b: String?): Boolean {
        val x = Util.normalizeLanguageCode(a ?: return false)?.substringBefore('-') ?: return false
        val y = Util.normalizeLanguageCode(b ?: return false)?.substringBefore('-') ?: return false
        return x.equals(y, ignoreCase = true)
    }

    private fun languageName(code: String?): String? =
        code?.takeIf { it.isNotBlank() && it != "und" }?.let { Locale(it).getDisplayLanguage(Locale.getDefault()).ifBlank { it } }

    /**
     * Once both the video's own tracks and the downloaded files are known, pick what to show:
     * the file picked for this item, else an embedded track in the preferred language,
     * else a downloaded file in that language, else fetch one from OpenSubtitles.
     */
    private fun autoChooseSubtitles() {
        if (subsDecided || !extLoaded || !tracksSeen) return
        val item = current ?: return
        subsDecided = true
        Store.subtitleChoices[item.key]?.let { c ->
            extSubs.firstOrNull { it.id == "os:${c.fileId}" }?.let {
                activateExt(it)
                return
            }
        }
        if (!Store.subtitlesOn) return
        val lang = Store.subLang
        val embedded = player.currentTracks.groups.any { g ->
            g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { i -> g.isTrackSupported(i) && sameLanguage(g.getTrackFormat(i).language, lang) }
        }
        if (embedded) return // the player has already picked it
        extSubs.firstOrNull { sameLanguage(it.language, lang) }?.let {
            activateExt(it)
            return
        }
        maybeFetchSubtitles(item)
    }

    /** No subtitles in the preferred language: fetch the best match from OpenSubtitles. */
    private fun maybeFetchSubtitles(item: VodItem) {
        if (autoSubTried || !Store.osAuto || !OpenSubtitles.enabled) return
        autoSubTried = true
        val lang = Store.subLang
        scope.launch {
            val found = withContext(Dispatchers.IO) {
                runCatching {
                    val tmdb = item.tmdbId ?: Repo.tmdbId(item.title, item.kind == MediaKind.EPISODE, item.year)
                    val query = SubtitleQuery(item.title, item.year, item.season, item.episode)
                    val best = OpenSubtitles.search(query, lang, tmdb).firstOrNull() ?: return@runCatching null
                    val cues = SubtitleParser.parse(Http.getString(OpenSubtitles.downloadLink(best.fileId)), MimeTypesCompat.SUBRIP)
                    if (cues.isEmpty()) null else ExtSub("os:${best.fileId}", "OpenSubtitles · ${best.release}", best.language, cues)
                }.getOrNull()
            }
            if (found == null || current !== item || finished) return@launch
            extSubs = extSubs + found
            if (activeExt == null) {
                activateExt(found)
                status("Subtitles added from OpenSubtitles", 3000)
            }
            refreshPanel()
        }
    }

    private fun timingKey(sub: ExtSub) = "${current?.key}|${sub.id}"

    /** Shows a downloaded subtitle file (drawn by us) instead of the video's own tracks. */
    private fun activateExt(sub: ExtSub) {
        activeExt = sub
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        val saved = Store.subTiming(timingKey(sub))
        lastSync = null
        if (saved != null) {
            timing = SubTiming(saved.offsetMs, saved.scale)
            manualTiming = true // don't second-guess a timing that was already found or set
            syncStatus = if (saved.manual) "Timing set by hand" else "Synced earlier: ${formatOffset(saved.offsetMs)}"
        } else {
            timing = SubTiming()
            manualTiming = false
            nextSolveAt = 90
            syncStatus = idleSyncStatus()
        }
        shownCues = emptyList()
        handler.removeCallbacks(subTick)
        handler.post(subTick)
    }

    private fun deactivateExt() {
        activeExt = null
        handler.removeCallbacks(subTick)
        shownCues = emptyList()
        if (::extSubView.isInitialized) extSubView.setCues(emptyList())
    }

    private fun idleSyncStatus(): String = when {
        !Store.autoSyncSubs -> "Auto-sync is off (Settings → Subtitles). Use ◀ ▶ above."
        else -> "Auto-sync is listening to the dialogue – usually ready after 2–3 minutes."
    }

    /** Draws the downloaded subtitle lines for the current position, shifted by [timing]. */
    private fun drawExtCues() {
        val sub = activeExt ?: return
        val t = timing.toFile(player.currentPosition)
        val cues = sub.cues
        // Last line that started at or before t, then look back for overlapping lines.
        var lo = 0
        var hi = cues.size - 1
        var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= t) {
                last = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        val now = ArrayList<SubCue>(2)
        var i = last
        while (i >= 0 && i > last - 10) {
            if (cues[i].endMs > t) now.add(0, cues[i])
            i--
        }
        if (now == shownCues) return
        shownCues = now
        extSubView.setCues(now.map { c ->
            @Suppress("DEPRECATION")
            val text = Html.fromHtml(c.text.replace("\n", "<br>"), Html.FROM_HTML_MODE_LEGACY)
            Cue.Builder().setText(text).build()
        })
    }

    // ------------------------------------------------------------------ auto-sync

    /**
     * Works out how the audio sink's clock relates to the video's position, so the sink can file
     * what it hears under the right media time. Checked every second; it only changes with a new video.
     */
    private fun measureAudioOffset() {
        val sink = syncSink ?: return
        if (live || !player.isPlaying) return
        val (posUs, at) = sink.lastPosition() ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - at > 200) return
        val est = posUs + ((now - at) * 1000 * player.playbackParameters.speed).toLong() - player.currentPosition * 1000
        offsetEstimates += est
        if (offsetEstimates.size > 5) offsetEstimates.removeAt(0)
        if (offsetEstimates.size < 3) return
        val median = offsetEstimates.sorted()[offsetEstimates.size / 2]
        val known = sink.timeOffsetUs
        if (known == SyncAudioSink.UNKNOWN) {
            if (offsetEstimates.all { abs(it - median) < 40_000 }) sink.timeOffsetUs = median
        } else if (abs(median - known) > 250_000) {
            if (++offsetMismatch >= 3) {
                sink.timeOffsetUs = median
                offsetMismatch = 0
            }
        } else {
            offsetMismatch = 0
        }
    }

    private fun maybeSolve() {
        val sub = activeExt ?: return
        if (!Store.autoSyncSubs || manualTiming || solving) return
        val sink = syncSink ?: return
        if (!player.isPlaying) return
        if (!sink.hearsPcm) {
            setSyncStatus("This audio goes straight to your TV/soundbar, so auto-sync can't hear it. Use ◀ ▶ above.")
            return
        }
        val heard = speech.knownSeconds
        if (heard > 1_500 && lastSync != null) return // 25 minutes heard: good enough
        if (heard < max(nextSolveAt, 60)) {
            if (lastSync == null && heard > 0) {
                setSyncStatus("Listening to the dialogue… ${heard}s heard. Usually ready after 2–3 minutes.")
            }
            return
        }
        solving = true
        val cues = sub.cues
        val energy = speech.snapshot()
        scope.launch {
            val r = withContext(Dispatchers.Default) { runCatching { SubtitleSyncSolver.solve(cues, energy) }.getOrNull() }
            solving = false
            if (activeExt !== sub || manualTiming) return@launch
            if (r == null) {
                nextSolveAt = heard + 60
                if (lastSync == null) setSyncStatus("No clear match yet after ${heard / 60} min – still listening. Use ◀ ▶ if needed.")
                return@launch
            }
            nextSolveAt = max(heard * 2, heard + 180)
            val prev = lastSync
            lastSync = r
            val moved = abs(r.timing.offsetMs - timing.offsetMs)
            if (prev == null || ((moved > 80 || r.timing.scale != timing.scale) && r.confidence >= prev.confidence * 0.8)) {
                val big = prev == null || moved > 300 || r.timing.scale != timing.scale
                timing = r.timing
                Store.setSubTiming(timingKey(sub), Store.SavedTiming(timing.offsetMs, timing.scale, manual = false))
                if (big) status("Subtitles synced (${formatOffset(timing.offsetMs)})", 3000)
            }
            setSyncStatus(
                "Synced automatically: ${formatOffset(timing.offsetMs)}" +
                    (if (timing.scale != 1.0) ", speed corrected" else "") +
                    " · checks again as you watch"
            )
        }
    }

    private fun setSyncStatus(text: String) {
        if (syncStatus == text) return
        syncStatus = text
        refreshPanel()
    }

    private fun nudgeTiming(deltaMs: Long) {
        val sub = activeExt ?: return
        timing = timing.copy(offsetMs = (timing.offsetMs + deltaMs).coerceIn(-600_000, 600_000))
        manualTiming = true
        Store.setSubTiming(timingKey(sub), Store.SavedTiming(timing.offsetMs, timing.scale, manual = true))
        syncStatus = "Timing set by hand"
        refreshPanel()
    }

    private fun restartAutoSync() {
        val sub = activeExt ?: return
        Store.setSubTiming(timingKey(sub), null)
        manualTiming = false
        lastSync = null
        nextSolveAt = 0
        syncStatus = if (Store.autoSyncSubs) "Matching to the dialogue…" else idleSyncStatus()
        refreshPanel()
        maybeSolve()
    }

    private fun resetTiming() {
        val sub = activeExt ?: return
        timing = SubTiming()
        manualTiming = true
        Store.setSubTiming(timingKey(sub), Store.SavedTiming(0, 1.0, manual = true))
        syncStatus = "Original timing"
        refreshPanel()
    }

    /**
     * Audio formats this TV couldn't decode in the app (e.g. some DTS / TrueHD), remembered per
     * format so they go straight to the TV's own decoder next time, while other formats still get
     * in-app decoding (needed for subtitle auto-sync).
     */
    private val audioPrefs by lazy { getSharedPreferences("audio_fallback", MODE_PRIVATE) }
    private fun passthroughMimes(): Set<String> = audioPrefs.getStringSet("mimes", emptySet()).orEmpty()
    /** In-app decoding was switched off for the current video because of its audio format. */
    private var fellBack = false

    /** Returns true if it rebuilt the player for the current tracks. */
    private fun checkAudioSupport(tracks: Tracks): Boolean {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.isEmpty()) return false
        val mimes = audio.flatMap { g -> (0 until g.length).mapNotNull { g.getTrackFormat(it).sampleMimeType } }.toSet()
        val known = passthroughMimes()
        if (decodeAudio && (audio.none { it.isSupported } || (mimes.isNotEmpty() && mimes.all { it in known }))) {
            // In-app decoding can't play this audio: remember the format and use the TV's decoder.
            audioPrefs.edit().putStringSet("mimes", known + mimes).apply()
            decodeAudio = false
            fellBack = true
            handler.post { rebuildPlayer(note = true) } // not from inside the player's own callback
            return true
        }
        if (!decodeAudio && fellBack && Store.autoSyncSubs && mimes.isNotEmpty() && mimes.none { it in known }) {
            // A later video has a format that decodes fine in the app: switch back for auto-sync.
            decodeAudio = true
            fellBack = false
            handler.post { rebuildPlayer(note = false) }
            return true
        }
        return false
    }

    private fun rebuildPlayer(note: Boolean) {
        if (finished || isDestroyed) return
        val params = player.trackSelectionParameters
        val item = player.currentMediaItem
        val pos = player.currentPosition
        player.removeListener(listener)
        player.release()
        buildPlayer()
        player.trackSelectionParameters = params
        if (item != null) {
            player.setMediaItem(item, pos)
            player.prepare()
            player.play()
        }
        speech.clear()
        offsetEstimates.clear()
        // Downloaded subtitles are drawn by us: keep them running on the new player.
        if (activeExt != null) {
            handler.removeCallbacks(subTick)
            handler.post(subTick)
        }
        if (note) status("This audio is played by your TV's own decoder – subtitle auto-sync is off for it", 5000)
    }

    // ------------------------------------------------------------------ movie / episode controls

    private fun showControls() {
        if (live || panelOpen) return
        handler.removeCallbacks(hideInfo)
        infoBox.visibility = View.GONE
        updateVodUi()
        vodView.visibility = View.VISIBLE
        if (!controlsVisible) {
            controlsVisible = true
            vodView.requestFocus()
            handler.removeCallbacks(vodUiTick)
            handler.postDelayed(vodUiTick, 500)
        }
        scheduleHideControls()
    }

    private fun hideControls() {
        handler.removeCallbacks(hideControlsRunnable)
        handler.removeCallbacks(vodUiTick)
        if (!controlsVisible) return
        controlsVisible = false
        vodView.visibility = View.GONE
        playerView.requestFocus()
    }

    /** Controls hide after a few seconds without a key press — but stay up while paused. */
    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControlsRunnable)
        if (controlsVisible && player.playWhenReady) handler.postDelayed(hideControlsRunnable, 5000)
    }

    private fun updateVodUi() {
        val item = current ?: return
        val dur = player.duration.let { if (it == C.TIME_UNSET || it < 0) 0L else it }
        val next = Playback.queue.getOrNull(Playback.queueIndex + 1)
        vodUi = VodUi(
            title = item.title,
            subtitle = item.subtitle,
            positionMs = player.currentPosition,
            durationMs = dur,
            bufferedMs = player.bufferedPosition,
            playing = player.playWhenReady,
            speed = player.playbackParameters.speed,
            nextLabel = next?.let { it.subtitle?.ifBlank { null } ?: it.title },
            logo = itemLogo,
        )
    }

    private fun seekBy(deltaMs: Long) {
        val dur = player.duration.let { if (it == C.TIME_UNSET || it < 0) Long.MAX_VALUE else it }
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, dur))
        updateVodUi()
        scheduleHideControls()
    }

    private fun seekTo(ms: Long) {
        player.seekTo(ms.coerceAtLeast(0))
        updateVodUi()
        scheduleHideControls()
    }

    private fun togglePlay() {
        if (player.playWhenReady) player.pause() else player.play()
        updateVodUi()
        scheduleHideControls()
    }

    private fun playNext() {
        if (Playback.queueIndex + 1 >= Playback.queue.size) return
        saveProgress()
        if (startReported) reportProgress(PlayState.STOPPED)
        hideControls()
        playQueueItem(Playback.queueIndex + 1, resume = true)
    }

    private fun cycleSpeed() {
        val speeds = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.75f)
        val i = speeds.indexOfFirst { it == player.playbackParameters.speed }
        player.setPlaybackSpeed(speeds[(i + 1) % speeds.size])
        updateVodUi()
        scheduleHideControls()
    }

    private fun onAudioSelect(id: String) {
        val (gi, ti) = id.split(':').map { it.toInt() }
        val g = player.currentTracks.groups.getOrNull(gi) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti))
            .build()
        hidePanel()
    }

    private fun audioDescription(f: androidx.media3.common.Format): String? = listOfNotNull(
        when (f.channelCount) {
            1 -> "Mono"
            2 -> "Stereo"
            6 -> "5.1"
            8 -> "7.1"
            else -> null
        },
        when (f.sampleMimeType) {
            MimeTypes.AUDIO_AC3 -> "Dolby Digital"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus"
            MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            MimeTypes.AUDIO_AAC -> "AAC"
            else -> null
        },
    ).joinToString(" · ").ifBlank { null }

    // ------------------------------------------------------------------ subtitle menu

    private fun showPanel() {
        if (live) return
        handler.removeCallbacks(hideInfo)
        infoBox.visibility = View.GONE
        playerView.hideController()
        panelState = buildPanelState()
        panelView.visibility = View.VISIBLE
        panelOpen = true
    }

    private fun hidePanel() {
        panelOpen = false
        panelView.visibility = View.GONE
        playerView.requestFocus()
    }

    private fun refreshPanel() {
        if (panelOpen) panelState = buildPanelState()
    }

    private fun buildPanelState(): SubPanelState {
        val options = arrayListOf(SubOption("off", "Off"))
        var selected = "off"
        val textOn = C.TRACK_TYPE_TEXT !in player.trackSelectionParameters.disabledTrackTypes
        player.currentTracks.groups.forEachIndexed { gi, g ->
            if (g.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                val f = g.getTrackFormat(ti)
                val lang = languageName(f.language)
                val id = "emb:$gi:$ti"
                options += SubOption(id, f.label ?: lang ?: "Track ${options.size}", listOfNotNull("In the video", lang.takeIf { f.label != null }).joinToString(" · "))
                if (activeExt == null && textOn && g.isTrackSelected(ti)) selected = id
            }
        }
        extSubs.forEach { s ->
            options += SubOption(s.id, s.label, listOfNotNull("Downloaded", languageName(s.language)).joinToString(" · "))
            if (activeExt === s) selected = s.id
        }
        fallbackSubs.forEachIndexed { i, c ->
            options += SubOption("fb:$i", c.label ?: "Subtitle file", listOfNotNull("Server file", languageName(c.language), "restarts the stream briefly").joinToString(" · "))
        }
        val audio = ArrayList<SubOption>()
        var selectedAudio: String? = null
        player.currentTracks.groups.forEachIndexed { gi, g ->
            if (g.type != C.TRACK_TYPE_AUDIO) return@forEachIndexed
            for (ti in 0 until g.length) {
                if (!g.isTrackSupported(ti)) continue
                val f = g.getTrackFormat(ti)
                val id = "$gi:$ti"
                audio += SubOption(id, f.label ?: languageName(f.language) ?: "Track ${audio.size + 1}", audioDescription(f))
                if (g.isTrackSelected(ti)) selectedAudio = id
            }
        }
        return SubPanelState(
            options, selected, activeExt != null, timing, syncStatus.ifBlank { idleSyncStatus() },
            audioOptions = audio,
            selectedAudio = selectedAudio,
        )
    }

    private fun onPanelSelect(id: String) {
        when {
            id == "off" -> {
                deactivateExt()
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
                hidePanel()
            }
            id.startsWith("emb:") -> {
                val (gi, ti) = id.removePrefix("emb:").split(':').map { it.toInt() }
                val g = player.currentTracks.groups.getOrNull(gi) ?: return
                deactivateExt()
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, ti))
                    .build()
                hidePanel()
            }
            id.startsWith("fb:") -> {
                val c = fallbackSubs.getOrNull(id.removePrefix("fb:").toInt()) ?: return
                val item = current ?: return
                deactivateExt()
                // Only now, because the person asked for it: reload the stream with this file.
                val pos = player.currentPosition
                val chosen = c.buildUpon().setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(c.language)
                    .build()
                player.setMediaItem(mediaItem(currentUrl.ifBlank { item.url }, item.title, item.image, listOf(chosen)), pos)
                player.prepare()
                player.play()
                hidePanel()
            }
            else -> {
                val sub = extSubs.firstOrNull { it.id == id } ?: return
                if (activeExt !== sub) activateExt(sub)
                refreshPanel() // stay open so the timing can be adjusted
            }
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
        if (overlayOpen || panelOpen) return super.dispatchKeyEvent(event)
        if (!live) {
            val down = event.action == KeyEvent.ACTION_DOWN
            val first = down && event.repeatCount == 0
            when (event.keyCode) {
                KeyEvent.KEYCODE_CAPTIONS, KeyEvent.KEYCODE_MENU -> {
                    if (first) {
                        hideControls()
                        showPanel()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    if (first) {
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PLAY -> player.play()
                            KeyEvent.KEYCODE_MEDIA_PAUSE -> player.pause()
                            else -> togglePlay()
                        }
                        showControls()
                    }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                    if (down) { seekBy(30_000); showControls() }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_REWIND -> {
                    if (down) { seekBy(-30_000); showControls() }
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    if (first) playNext()
                    return true
                }
            }
            if (controlsVisible) {
                // The controls handle their own keys; any key keeps them up a bit longer.
                if (down) scheduleHideControls()
                return super.dispatchKeyEvent(event)
            }
            val step = when {
                event.repeatCount >= 12 -> 60_000L
                event.repeatCount >= 4 -> 30_000L
                else -> 10_000L
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (first) showPanel()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (down) { seekBy(-step); showControls() }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (down) { seekBy(step); showControls() }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (first) { togglePlay(); showControls() }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_INFO -> {
                    if (first) showControls()
                    return true
                }
            }
        }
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

        // Fresh subtitle and sync state for this video.
        deactivateExt()
        extSubs = emptyList()
        fallbackSubs = emptyList()
        extLoaded = false
        tracksSeen = false
        subsDecided = false
        timing = SubTiming()
        manualTiming = false
        lastSync = null
        syncStatus = ""
        nextSolveAt = 90
        speech.clear()
        offsetEstimates.clear()
        offsetMismatch = 0
        syncSink?.timeOffsetUs = SyncAudioSink.UNKNOWN

        // A subtitle file picked for this item is drawn by us; otherwise the player shows an
        // embedded track in the preferred language when subtitles are on.
        val choice = Store.subtitleChoices[item.key]
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredTextLanguage(Store.subLang)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !Store.subtitlesOn || choice != null)
            .build()

        player.stop()
        status(LOADING)
        currentUrl = ""
        // The stream link is looked up from the source now (it can contain tokens or passwords
        // that change, so it isn't taken from saved progress).
        urlJob?.cancel()
        urlJob = scope.launch {
            val url = Repo.streamUrl(item)
            if (current !== item) return@launch
            if (url.isBlank()) {
                status("Can't find this title in your source any more", 6000)
                return@launch
            }
            currentUrl = url
            player.setMediaItem(mediaItem(url, item.title, item.image), start)
            player.prepare()
            player.play()
        }

        // Title logo for the controls (same show → keep the one we have).
        if (Playback.queue.getOrNull(index - 1)?.title != item.title || index == 0) itemLogo = null
        if (itemLogo == null && Tmdb.enabled) {
            scope.launch {
                val logo = runCatching {
                    withContext(Dispatchers.IO) {
                        Tmdb.find(item.title, item.kind == MediaKind.EPISODE, item.year)?.let { Tmdb.details(it).logo }
                    }
                }.getOrNull()
                if (current === item && logo != null) {
                    itemLogo = logo
                    if (controlsVisible) updateVodUi()
                }
            }
        }

        itemJob?.cancel()
        itemJob = scope.launch {
            val (parsed, fallback) = withTimeoutOrNull(20_000) { loadExternalSubtitles(item) }
                ?: (emptyList<ExtSub>() to emptyList())
            if (current !== item) return@launch
            extSubs = parsed
            // Formats we can't draw ourselves (e.g. TTML) are offered in the subtitle menu and only loaded
            // if picked -- adding them now would restart the stream mid-playback.
            fallbackSubs = fallback
            extLoaded = true
            autoChooseSubtitles()
            refreshPanel()
        }

        infoTitle.text = item.title
        infoSub.text = item.subtitle ?: ""
        infoEpg.text = "OK  controls   ·   ◀ ▶  skip 10 s   ·   ▼  audio & subtitles"
        infoEpg.visibility = View.VISIBLE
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
