package com.tiptv.app

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.tiptv.app.data.SpeechTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

/**
 * Audio sink that listens to the decoded audio on its way to the speakers and records how much
 * speech-band energy each 10 ms of media time has. Used to line subtitles up with dialogue.
 * Passes everything through untouched.
 */
@OptIn(UnstableApi::class)
class SyncAudioSink(delegate: AudioSink, private val track: SpeechTrack) : ForwardingAudioSink(delegate) {

    /** Record speech energy (set from the main thread). */
    @Volatile var enabled = false

    /** Renderer clock minus media clock in µs, measured by the player; unknown until then. */
    @Volatile var timeOffsetUs = UNKNOWN

    /** False while compressed audio is passed through to the TV/soundbar: nothing to listen to. */
    @Volatile var hearsPcm = false
        private set

    private var encoding = C.ENCODING_INVALID
    private var channels = 0
    private var sampleRate = 0
    private var lastPts = Long.MIN_VALUE
    private var expectedNextUs = Long.MIN_VALUE

    // Band-pass (≈300–3400 Hz) biquad, so music bass and hiss count for less than voices.
    private var b0 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var x1 = 0.0
    private var x2 = 0.0
    private var y1 = 0.0
    private var y2 = 0.0

    private var frame = Long.MIN_VALUE
    private var sumSq = 0.0
    private var count = 0

    private val posLock = Any()
    private var lastPosUs = Long.MIN_VALUE
    private var lastPosAt = 0L

    companion object {
        const val UNKNOWN = Long.MIN_VALUE
    }

    /** Last renderer-clock position the sink reported, and when (elapsedRealtime ms). */
    fun lastPosition(): Pair<Long, Long>? = synchronized(posLock) {
        if (lastPosUs == Long.MIN_VALUE) null else lastPosUs to lastPosAt
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        hearsPcm = inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW
        encoding = inputFormat.pcmEncoding
        channels = inputFormat.channelCount
        sampleRate = inputFormat.sampleRate
        if (sampleRate > 0) {
            val w0 = 2 * Math.PI * 1000.0 / sampleRate
            val alpha = sin(w0) / (2 * 0.55)
            val a0 = 1 + alpha
            b0 = alpha / a0
            b2 = -alpha / a0
            a1 = -2 * cos(w0) / a0
            a2 = (1 - alpha) / a0
        }
        resetAnalysis()
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // The same buffer is offered again until fully written; only look at it the first time.
        if (enabled && hearsPcm && presentationTimeUs != lastPts) {
            lastPts = presentationTimeUs
            val offset = timeOffsetUs
            if (offset != UNKNOWN) runCatching { analyze(buffer, presentationTimeUs - offset) }
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val p = super.getCurrentPositionUs(sourceEnded)
        if (p != AudioSink.CURRENT_POSITION_NOT_SET) {
            synchronized(posLock) {
                lastPosUs = p
                lastPosAt = SystemClock.elapsedRealtime()
            }
        }
        return p
    }

    override fun flush() {
        resetAnalysis()
        super.flush()
    }

    override fun reset() {
        resetAnalysis()
        synchronized(posLock) {
            lastPosUs = Long.MIN_VALUE // the next clock reading starts fresh
            lastPosAt = 0L
        }
        super.reset()
    }

    private fun resetAnalysis() {
        lastPts = Long.MIN_VALUE
        expectedNextUs = Long.MIN_VALUE
        x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        frame = Long.MIN_VALUE
        sumSq = 0.0
        count = 0
    }

    private fun analyze(buffer: ByteBuffer, mediaUs: Long) {
        val bytes = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        if (channels <= 0 || sampleRate <= 0) return
        val b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val frameBytes = bytes * channels
        val frames = b.remaining() / frameBytes
        if (frames == 0) return
        if (expectedNextUs != Long.MIN_VALUE && abs(mediaUs - expectedNextUs) > 50_000) {
            // Jumped (seek / gap): start a fresh frame and filter state.
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
            frame = Long.MIN_VALUE
            sumSq = 0.0
            count = 0
        }
        // 5.1 / 7.1: dialogue lives in the centre channel (index 2). Otherwise mix L+R.
        val center = channels >= 6
        val start = b.position()
        for (i in 0 until frames) {
            val base = start + i * frameBytes
            val x = when {
                center -> sample(b, base + 2 * bytes)
                channels >= 2 -> (sample(b, base) + sample(b, base + bytes)) * 0.5
                else -> sample(b, base)
            }
            val y = b0 * x + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x
            y2 = y1; y1 = y
            val f = (mediaUs + i * 1_000_000L / sampleRate) / (SpeechTrack.FRAME_MS * 1000)
            if (f != frame) {
                flushFrame()
                frame = f
            }
            sumSq += y * y
            count++
        }
        expectedNextUs = mediaUs + frames * 1_000_000L / sampleRate
    }

    private fun flushFrame() {
        if (frame != Long.MIN_VALUE && count >= sampleRate / 200) {
            track.put(frame, (10 * log10(sumSq / count + 1e-10)).toFloat())
        }
        sumSq = 0.0
        count = 0
    }

    private fun sample(b: ByteBuffer, i: Int): Double = when (encoding) {
        C.ENCODING_PCM_16BIT -> b.getShort(i) / 32768.0
        C.ENCODING_PCM_FLOAT -> b.getFloat(i).toDouble()
        C.ENCODING_PCM_32BIT -> b.getInt(i) / 2147483648.0
        C.ENCODING_PCM_24BIT -> {
            val v = (b.get(i).toInt() and 0xFF) or ((b.get(i + 1).toInt() and 0xFF) shl 8) or (b.get(i + 2).toInt() shl 16)
            v / 8388608.0
        }
        else -> 0.0
    }
}

/**
 * Renderers factory whose audio goes through a [SyncAudioSink]. With [decodeAudio] the audio is
 * always decoded in the app (no Dolby/DTS passthrough), so the sink can hear it.
 */
@OptIn(UnstableApi::class)
class SyncRenderersFactory(
    context: Context,
    private val decodeAudio: Boolean,
    private val track: SpeechTrack,
) : DefaultRenderersFactory(context) {

    var sink: SyncAudioSink? = null
        private set

    @Suppress("DEPRECATION")
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink? {
        val builder = if (decodeAudio) {
            DefaultAudioSink.Builder().setAudioCapabilities(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
        } else {
            DefaultAudioSink.Builder(context)
        }
        val base = builder
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .build()
        return SyncAudioSink(base, track).also { sink = it }
    }
}
