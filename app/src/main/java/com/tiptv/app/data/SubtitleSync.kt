package com.tiptv.app.data

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** One subtitle line, times in the subtitle file's own clock. */
data class SubCue(val startMs: Long, val endMs: Long, val text: String)

/** Subtitle timing correction: shown at video time `t * scale + offsetMs` for file time `t`. */
data class SubTiming(val offsetMs: Long = 0, val scale: Double = 1.0) {
    fun toFile(videoMs: Long): Long = ((videoMs - offsetMs) / scale).toLong()
    val isIdentity: Boolean get() = offsetMs == 0L && scale == 1.0
}

/** Parses SubRip, WebVTT and SSA/ASS text into sorted cues. Formatting is kept as simple HTML (<i>, <b>, <u>). */
object SubtitleParser {

    fun parse(raw: String, mime: String?): List<SubCue> {
        val text = raw.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        val cues = when {
            mime == MimeTypesCompat.SSA || text.contains("[Events]", ignoreCase = true) -> parseAss(text)
            else -> parseSrtOrVtt(text)
        }
        return cues.filter { it.endMs > it.startMs && it.text.isNotBlank() }.sortedBy { it.startMs }
    }

    private val arrow = Regex("""([\d:.,]+)\s*-->\s*([\d:.,]+)""")

    /** "01:02:03,456", "02:03.456" or "1:02:03.45" -> ms. */
    private fun clock(s: String): Long? {
        val parts = s.trim().replace(',', '.').split(':')
        if (parts.isEmpty() || parts.size > 3) return null
        val secs = parts.last().toDoubleOrNull() ?: return null
        var ms = (secs * 1000).toLong()
        var mult = 60_000L
        for (i in parts.size - 2 downTo 0) {
            ms += (parts[i].toLongOrNull() ?: return null) * mult
            mult *= 60
        }
        return ms
    }

    private fun parseSrtOrVtt(text: String): List<SubCue> {
        val out = ArrayList<SubCue>()
        val lines = text.split('\n')
        var i = 0
        while (i < lines.size) {
            val m = arrow.find(lines[i])
            if (m == null) {
                i++
                continue
            }
            val start = clock(m.groupValues[1])
            val end = clock(m.groupValues[2])
            i++
            val body = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank() && arrow.find(lines[i]) == null) {
                if (body.isNotEmpty()) body.append('\n')
                body.append(lines[i].trim())
                i++
            }
            if (start != null && end != null) out += SubCue(start, end, cleanHtml(body.toString()))
        }
        return out
    }

    private val tag = Regex("""<(/?)([a-zA-Z]+)[^>]*>""")

    /** Keeps <i>, <b>, <u>; drops <font>, VTT voice/class tags and anything else. */
    private fun cleanHtml(s: String): String = tag.replace(s) { m ->
        when (m.groupValues[2].lowercase()) {
            "i", "b", "u" -> "<${m.groupValues[1]}${m.groupValues[2].lowercase()}>"
            else -> ""
        }
    }.replace(Regex("""\{\\[^}]*\}"""), "")

    private val assDrawing = Regex("""\{[^}]*\\p[1-9][^}]*\}.*?(\{[^}]*\\p0[^}]*\}|$)""")

    private fun parseAss(text: String): List<SubCue> {
        val out = ArrayList<SubCue>()
        var format: List<String>? = null
        var inEvents = false
        for (line in text.split('\n')) {
            val t = line.trim()
            if (t.startsWith("[")) {
                inEvents = t.equals("[Events]", ignoreCase = true)
                continue
            }
            if (!inEvents) continue
            if (t.startsWith("Format:", ignoreCase = true)) {
                format = t.substringAfter(':').split(',').map { it.trim().lowercase() }
                continue
            }
            if (!t.startsWith("Dialogue:", ignoreCase = true)) continue
            val f = format ?: listOf("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text")
            val fields = t.substringAfter(':').split(',', limit = f.size)
            if (fields.size < f.size) continue
            val start = clock(fields[f.indexOf("start").takeIf { it >= 0 } ?: continue]) ?: continue
            val end = clock(fields[f.indexOf("end").takeIf { it >= 0 } ?: continue]) ?: continue
            var body = fields[f.indexOf("text").takeIf { it >= 0 } ?: continue]
            // Italic override tags become <i>; everything else in {...} is dropped.
            // Vector drawings ({\p1} ... {\p0}) are shapes, not text: drop them entirely.
            body = body.replace(assDrawing, "")
            body = body.replace("{\\i1}", "<i>").replace("{\\i0}", "</i>")
                .replace(Regex("""\{[^}]*\}"""), "")
                .replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
                .trim()
            out += SubCue(start, end, body)
        }
        return out
    }
}

/**
 * Speech activity of the audio actually played, in 10 ms frames of media time.
 * Written from the playback thread, read (as a snapshot) by the solver.
 */
class SpeechTrack {
    companion object {
        const val FRAME_MS = 10L
        private const val MAX_FRAMES = 4 * 3600 * 100 // four hours
    }

    private var data = FloatArray(0)
    private var known = 0

    @Synchronized
    fun put(frame: Long, value: Float) {
        if (frame < 0 || frame >= MAX_FRAMES) return
        val i = frame.toInt()
        if (i >= data.size) {
            val grown = FloatArray(min(MAX_FRAMES, max(i + 1, data.size * 2).coerceAtLeast(60_000)))
            grown.fill(Float.NaN)
            data.copyInto(grown)
            data = grown
        }
        if (data[i].isNaN()) known++
        data[i] = value
    }

    /** Seconds of audio heard so far. */
    @get:Synchronized
    val knownSeconds: Int get() = (known * FRAME_MS / 1000).toInt()

    @Synchronized
    fun snapshot(): FloatArray = data.copyOf()

    @Synchronized
    fun clear() {
        data = FloatArray(0)
        known = 0
    }
}

/**
 * Finds the subtitle offset (and frame-rate scale) that best lines subtitle lines up with
 * the moments of speech in the audio. The score for a candidate timing is how much louder
 * (in the speech band) the audio is inside subtitle lines than outside them.
 */
object SubtitleSyncSolver {

    data class Result(val timing: SubTiming, val confidence: Double, val heardSeconds: Int)

    private const val SEARCH_MS = 60_000L
    private const val COARSE_MS = 100L
    private const val FINE_MS = 10L
    private const val MIN_CONFIDENCE = 5.0

    /** Common frame-rate mix-ups: 23.976 / 24 / 25 fps. */
    private val SCALES = doubleArrayOf(
        1.0,
        25.0 / 23.976, 23.976 / 25.0,
        25.0 / 24.0, 24.0 / 25.0,
        24.0 / 23.976, 23.976 / 24.0,
    )

    fun solve(cues: List<SubCue>, energy: FloatArray): Result? {
        if (cues.size < 10) return null
        val n = energy.size
        // Normalise the energy robustly (median / MAD) over the frames we heard.
        val heard = energy.filter { !it.isNaN() }
        if (heard.size < 60 * 100) return null
        val sorted = heard.sorted()
        val median = sorted[sorted.size / 2]
        val mad = heard.map { abs(it - median) }.sorted()[heard.size / 2].coerceAtLeast(0.5f)
        val pa = DoubleArray(n + 1)
        val pm = IntArray(n + 1)
        for (k in 0 until n) {
            val e = energy[k]
            if (e.isNaN()) {
                pa[k + 1] = pa[k]
                pm[k + 1] = pm[k]
            } else {
                val z = ((e - median) / (1.4826f * mad)).coerceIn(-2.5f, 2.5f)
                pa[k + 1] = pa[k] + z
                pm[k + 1] = pm[k] + 1
            }
        }
        val totalA = pa[n]
        val totalM = pm[n]
        val intervals = merge(cues)

        fun score(scale: Double, d: Long): Double {
            var a = 0.0
            var m = 0
            for (iv in intervals) {
                val lo = ceil((iv.first * scale + d) / SpeechTrack.FRAME_MS).toLong().coerceIn(0, n.toLong()).toInt()
                val hi = ((iv.second * scale + d) / SpeechTrack.FRAME_MS).toLong().coerceIn(0, n.toLong()).toInt()
                if (hi <= lo) continue
                a += pa[hi] - pa[lo]
                m += pm[hi] - pm[lo]
            }
            val outM = totalM - m
            if (m < 2_000 || outM < 2_000) return Double.NEGATIVE_INFINITY
            return a / m - (totalA - a) / outM
        }

        var best: Result? = null
        var bestScore = Double.NEGATIVE_INFINITY
        var unscaledConfidence = 0.0
        for (scale in SCALES) {
            val steps = ((2 * SEARCH_MS) / COARSE_MS).toInt() + 1
            val coarse = DoubleArray(steps) { i -> score(scale, -SEARCH_MS + i * COARSE_MS) }
            var bi = -1
            for (i in coarse.indices) if (coarse[i].isFinite() && (bi < 0 || coarse[i] > coarse[bi])) bi = i
            if (bi < 0) continue

            // Confidence: how far the peak stands above the rest, and above the next-best peak.
            val far = coarse.indices.filter { abs(it - bi) * COARSE_MS > 1_500 && coarse[it].isFinite() }.map { coarse[it] }
            if (far.size < 50) continue
            val mean = far.average()
            val sd = sqrt(far.sumOf { (it - mean) * (it - mean) } / far.size).coerceAtLeast(1e-6)
            val second = far.max()
            val z = (coarse[bi] - mean) / sd
            val margin = (coarse[bi] - second) / sd
            val confidence = if (margin < 1.0) 0.0 else z

            // Refine around the coarse peak.
            val center = -SEARCH_MS + bi * COARSE_MS
            var fd = center
            var fs = coarse[bi]
            var d = center - 2 * COARSE_MS
            while (d <= center + 2 * COARSE_MS) {
                val s = score(scale, d)
                if (s > fs) {
                    fs = s
                    fd = d
                }
                d += FINE_MS
            }

            if (scale == 1.0) unscaledConfidence = confidence
            // A frame-rate change has to beat the plain offset clearly before we believe it.
            val needed = if (scale == 1.0) MIN_CONFIDENCE else max(MIN_CONFIDENCE, unscaledConfidence + 1.5)
            if (confidence >= needed && fs > bestScore) {
                bestScore = fs
                best = Result(SubTiming(fd, scale), confidence, totalM / 100)
            }
        }
        return best
    }

    /** Sorted, non-overlapping [start, end) spans covered by subtitle lines. */
    private fun merge(cues: List<SubCue>): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (c in cues.sortedBy { it.startMs }) {
            val last = out.lastOrNull()
            if (last != null && c.startMs <= last.second) {
                out[out.size - 1] = last.first to max(last.second, c.endMs)
            } else {
                out += c.startMs to c.endMs
            }
        }
        return out
    }
}
