package com.tiptv.app.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

/** Streaming XMLTV parser that keeps only the channels and time window we need. */
object Xmltv {
    private val withZone = ThreadLocal.withInitial { SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US) }
    private val noZone = ThreadLocal.withInitial { SimpleDateFormat("yyyyMMddHHmmss", Locale.US) }

    fun parseTime(value: String?): Long? {
        val t = value?.trim() ?: return null
        if (t.length < 14) return null
        return try {
            if (t.length > 14) withZone.get()!!.parse(t)?.time else noZone.get()!!.parse(t)?.time
        } catch (e: Exception) {
            try {
                noZone.get()!!.parse(t.substring(0, 14))?.time
            } catch (e2: Exception) {
                null
            }
        }
    }

    /**
     * [wanted] must contain lower-cased channel ids. [archiveFrom] gives an earlier start time for
     * channels with catch-up, so their past shows are kept.
     */
    fun parse(
        input: InputStream,
        wanted: Set<String>,
        from: Long,
        to: Long,
        archiveFrom: Map<String, Long> = emptyMap(),
    ): Map<String, List<Program>> {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        val out = HashMap<String, MutableList<Program>>()
        var inProgramme = false
        var channel = ""
        var start = 0L
        var end = 0L
        var title: String? = null
        var desc: String? = null

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "programme" -> {
                        val ch = parser.getAttributeValue(null, "channel")?.lowercase()
                        inProgramme = false
                        if (ch != null && ch in wanted) {
                            val s = parseTime(parser.getAttributeValue(null, "start"))
                            val e = parseTime(parser.getAttributeValue(null, "stop"))
                            if (s != null && e != null && e > (archiveFrom[ch] ?: from) && s < to) {
                                inProgramme = true
                                channel = ch
                                start = s
                                end = e
                                title = null
                                desc = null
                            }
                        }
                    }
                    "title" -> if (inProgramme && title == null) title = parser.nextText()
                    "desc" -> if (inProgramme && desc == null) desc = parser.nextText()
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "programme") {
                if (inProgramme) {
                    out.getOrPut(channel) { mutableListOf() } += Program(title ?: "", start, end, desc)
                }
                inProgramme = false
            }
            event = parser.next()
        }
        // Sort, and drop duplicates some guides list twice.
        return out.mapValues { (_, list) -> list.sortedBy { it.start }.distinctBy { it.start } }
    }
}
