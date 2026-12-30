package com.cinetrail.tv.util

/** One timed subtitle line (after tag cleanup) used by the in-player subtitle overlay. */
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

private val TIME_LINE = Regex("""^\s*(\d{1,2}):(\d{2}):(\d{2})[.,](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[.,](\d{1,3})""")
private val SHORT_TIME_LINE = Regex("""^\s*(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(\d{1,2}):(\d{2})[.,](\d{1,3})""")
private val HTML_TAG = Regex("""<[^>]+>""")
// Note: Android's ICU regex engine is strict about a bare closing brace, so it must be escaped.
private val ASS_TAG = Regex("""\{\\[^}]*\}""")

/**
 * Parses normalized SRT and WebVTT subtitle files into timed cues. Keeps multi-line text,
 * strips styling/position tags and ignores malformed blocks instead of failing the whole file.
 */
fun parseSubtitleCues(content: String, vtt: Boolean = false): List<SubtitleCue> {
    val cues = ArrayList<SubtitleCue>()
    val lines = content.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val startEnd = parseTimeLine(line)
        if (startEnd == null) {
            i++
            continue
        }
        val (startMs, endMs) = startEnd
        i++
        val textLines = ArrayList<String>()
        while (i < lines.size) {
            val current = lines[i]
            if (current.isBlank() || parseTimeLine(current) != null) break
            val cleaned = cleanCueText(current)
            if (cleaned.isNotBlank()) textLines.add(cleaned)
            i++
        }
        if (textLines.isNotEmpty() && endMs > startMs) {
            cues.add(SubtitleCue(startMs, endMs, textLines.joinToString("\n")))
        }
    }
    if (cues.size > 1 && cues.any { it.startMs > cues.last().startMs }) {
        cues.sortBy { it.startMs }
    }
    return cues
}

private fun parseTimeLine(line: String): Pair<Long, Long>? {
    TIME_LINE.find(line)?.let { m ->
        val g = m.groupValues
        val start = hmsToMs(g[1], g[2], g[3], g[4])
        val end = hmsToMs(g[5], g[6], g[7], g[8])
        return start to end
    }
    SHORT_TIME_LINE.find(line)?.let { m ->
        val g = m.groupValues
        val start = msToMs(g[1], g[2], g[3])
        val end = msToMs(g[4], g[5], g[6])
        return start to end
    }
    return null
}

private fun hmsToMs(h: String, m: String, s: String, frac: String): Long {
    val ms = frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
    return ((h.toLongOrNull() ?: 0L) * 3600L + (m.toLongOrNull() ?: 0L) * 60L + (s.toLongOrNull() ?: 0L)) * 1000L + ms
}

private fun msToMs(m: String, s: String, frac: String): Long {
    val ms = frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
    return ((m.toLongOrNull() ?: 0L) * 60L + (s.toLongOrNull() ?: 0L)) * 1000L + ms
}

private fun cleanCueText(raw: String): String {
    return raw.replace(ASS_TAG, "").replace(HTML_TAG, "").trim()
}
