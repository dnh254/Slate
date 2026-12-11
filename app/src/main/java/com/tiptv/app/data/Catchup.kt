package com.tiptv.app.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Builds catch-up (archive / timeshift) URLs for past programmes. */
object Catchup {
    private const val DAY = 24 * 3_600_000L

    /** True if [p] has finished or started, and is still inside the channel's archive window. */
    fun available(ch: Channel, p: Program, now: Long = System.currentTimeMillis()): Boolean =
        ch.catchupDays > 0 && p.start < now && p.start >= now - ch.catchupDays * DAY && canBuild(ch)

    private fun canBuild(ch: Channel): Boolean {
        val pl = Store.active ?: return false
        if (pl.type == PlaylistType.XTREAM) return true
        return when (ch.catchupType) {
            "xc" -> xcParts(ch.url) != null
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> true
            "shift", "append" -> true
            "default" -> !ch.catchupSource.isNullOrBlank()
            null -> false
            else -> !ch.catchupSource.isNullOrBlank()
        }
    }

    /** URL that plays [p] from its start, or null if this channel can't do it. */
    fun url(ch: Channel, p: Program, now: Long = System.currentTimeMillis()): String? {
        val pl = Store.active ?: return null
        val minutes = ((p.end - p.start) / 60_000L).coerceAtLeast(1)
        if (pl.type == PlaylistType.XTREAM) {
            return XtreamApi(pl).timeshiftUrl(ch.id, p.start, minutes, Repo.library?.serverTimeZone)
        }
        return when (ch.catchupType) {
            "xc" -> xcParts(ch.url)?.let { (host, user, pass, id) ->
                val fmt = SimpleDateFormat("yyyy-MM-dd:HH-mm", Locale.US)
                Repo.library?.serverTimeZone?.let { fmt.timeZone = TimeZone.getTimeZone(it) }
                "$host/timeshift/$user/$pass/$minutes/${fmt.format(Date(p.start))}/$id.ts"
            }
            "flussonic", "flussonic-hls", "flussonic-ts", "fs" -> flussonic(ch.url, p)
            "shift" -> expand(append(ch.url, ch.catchupSource ?: "utc={utc}&lutc={lutc}"), p, now)
            "append" -> expand(append(ch.url, ch.catchupSource ?: return null), p, now)
            else -> ch.catchupSource?.let { expand(it, p, now) }
        }
    }

    private fun append(url: String, template: String): String {
        val t = template.trimStart('?', '&')
        if (template.startsWith("http", ignoreCase = true)) return template
        return url + (if (url.contains('?')) "&" else "?") + t
    }

    private data class XcParts(val host: String, val user: String, val pass: String, val id: String)

    private val xcRe = Regex("""^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(?:\.\w+)?$""", RegexOption.IGNORE_CASE)

    private fun xcParts(url: String): XcParts? =
        xcRe.find(url.substringBefore('?'))?.groupValues?.let { XcParts(it[1], it[2], it[3], it[4]) }

    /** Flussonic: /channel/index.m3u8 -> /channel/index-<start>-<duration>.m3u8, /channel/mpegts -> /channel/timeshift_abs-<start>.ts */
    private fun flussonic(url: String, p: Program): String? {
        val start = p.start / 1000
        val dur = (p.end - p.start) / 1000
        val base = url.substringBefore('?')
        val query = url.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        val slash = base.lastIndexOf('/')
        if (slash < 0) return null
        val dir = base.substring(0, slash)
        val file = base.substring(slash + 1)
        return when {
            file.endsWith(".m3u8") -> "$dir/${file.removeSuffix(".m3u8")}-$start-$dur.m3u8$query"
            file == "mpegts" -> "$dir/timeshift_abs-$start.ts$query"
            else -> "$base/index-$start-$dur.m3u8$query"
        }
    }

    private val formatToken = Regex("""\{(utc|start|end|utcend|lutc|now|timestamp|duration|offset)(?::([^}]*))?}""")
    private val dollarToken = Regex("""\$\{(start|end|timestamp|duration|offset)}""")

    /** Fills a catch-up template: {utc}, {start}, {end}, {lutc}, {duration}, {offset}, {Y}{m}{d}{H}{M}{S}, ${start}… */
    /** Catch-up URLs use the provider's local time (Xtream reports its zone); otherwise this device's. */
    private fun serverZone(): TimeZone =
        Repo.library?.serverTimeZone?.takeIf { it.isNotBlank() }?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault()

    fun expand(template: String, p: Program, now: Long): String {
        val startS = p.start / 1000
        val endS = p.end / 1000
        val nowS = now / 1000
        val durS = endS - startS
        val offS = nowS - startS
        val cal = java.util.Calendar.getInstance(serverZone()).apply { timeInMillis = p.start }
        fun two(v: Int) = v.toString().padStart(2, '0')

        var s = dollarToken.replace(template) { m ->
            when (m.groupValues[1]) {
                "start" -> startS.toString()
                "end" -> endS.toString()
                "timestamp" -> nowS.toString()
                "duration" -> durS.toString()
                else -> offS.toString()
            }
        }
        s = formatToken.replace(s) { m ->
            val name = m.groupValues[1]
            val arg = m.groupValues[2]
            val seconds = when (name) {
                "utc", "start" -> startS
                "end", "utcend" -> endS
                "lutc", "now", "timestamp" -> nowS
                "duration" -> durS
                else -> offS
            }
            when {
                arg.isEmpty() -> seconds.toString()
                name == "duration" || name == "offset" -> (seconds / (arg.toLongOrNull()?.takeIf { it > 0 } ?: 1)).toString()
                else -> formatDate(
                    seconds * 1000, arg,
                    if (name.startsWith("utc") || name == "lutc") TimeZone.getTimeZone("UTC") else serverZone(),
                )
            }
        }
        return s
            .replace("{Y}", cal.get(java.util.Calendar.YEAR).toString())
            .replace("{m}", two(cal.get(java.util.Calendar.MONTH) + 1))
            .replace("{d}", two(cal.get(java.util.Calendar.DAY_OF_MONTH)))
            .replace("{H}", two(cal.get(java.util.Calendar.HOUR_OF_DAY)))
            .replace("{M}", two(cal.get(java.util.Calendar.MINUTE)))
            .replace("{S}", two(cal.get(java.util.Calendar.SECOND)))
    }

    /** {utc:Y-m-d H:M:S}-style formats: letters Y m d H M S are replaced, anything else is kept. */
    private fun formatDate(ms: Long, pattern: String, zone: TimeZone): String {
        val cal = java.util.Calendar.getInstance(zone).apply { timeInMillis = ms }
        val sb = StringBuilder()
        for (c in pattern) {
            sb.append(
                when (c) {
                    'Y' -> cal.get(java.util.Calendar.YEAR).toString()
                    'm' -> (cal.get(java.util.Calendar.MONTH) + 1).toString().padStart(2, '0')
                    'd' -> cal.get(java.util.Calendar.DAY_OF_MONTH).toString().padStart(2, '0')
                    'H' -> cal.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')
                    'M' -> cal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')
                    'S' -> cal.get(java.util.Calendar.SECOND).toString().padStart(2, '0')
                    else -> c.toString()
                }
            )
        }
        return sb.toString()
    }
}
