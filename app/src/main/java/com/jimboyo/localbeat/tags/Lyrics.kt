package com.jimboyo.localbeat.tags

/**
 * A song's lyrics, from its `LYRICS` tag (LRC text when synced, else plain; written by
 * LocalBeat Studio from LRCLIB, LocalBeatStudio `docs/adr/0002-lyrics.md`) or from the
 * music server's `getLyricsBySongId`. Synced lyrics have a start time on every line.
 */
class Lyrics(val lines: List<Line>) {
    data class Line(val startMs: Long?, val text: String)

    /** Every line has a time: the line being sung can be followed. */
    val synced: Boolean = lines.isNotEmpty() && lines.all { it.startMs != null }

    /** The line being sung at [positionMs] (the last one started), or -1 before the first. */
    fun currentLine(positionMs: Long): Int {
        if (!synced) return -1
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].startMs!! <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    companion object {
        private val TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val OFFSET = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
        /** `[ar:…]`, `[ti:…]`, `[length:…]`… : LRC's header lines, not lyrics. */
        private val HEADER = Regex("""^\[[a-zA-Z#]+:.*]$""")

        private fun startsWithTime(s: String) = TIME.find(s)?.range?.first == 0

        /**
         * Parses a `LYRICS` tag. Synced when its lines start with `[mm:ss.xx]` (a line with
         * several times is sung at each); else plain text, one line per line. Null if empty.
         */
        fun parse(text: String?): Lyrics? {
            if (text.isNullOrBlank()) return null
            val raw = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            val timed = raw.count { startsWithTime(it.trimStart()) }
            val content = raw.count { it.isNotBlank() && !HEADER.matches(it.trim()) }
            if (content == 0) return null
            if (timed > 0 && timed * 2 >= content) {
                var offset = 0L
                val lines = ArrayList<Line>()
                for (l in raw) {
                    val t = l.trim()
                    OFFSET.find(t)?.let { offset = it.groupValues[1].toLong(); continue }
                    var rest = t
                    val starts = ArrayList<Long>()
                    while (true) {
                        val m = TIME.find(rest)?.takeIf { it.range.first == 0 } ?: break
                        val (mm, ss, frac) = m.destructured
                        val ms = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.toLong() }
                        starts += mm.toLong() * 60_000 + ss.toLong() * 1000 + ms
                        rest = rest.substring(m.range.last + 1)
                    }
                    // LRC's offset: positive = the lyrics come sooner.
                    starts.forEach { lines += Line((it - offset).coerceAtLeast(0), rest.trim()) }
                }
                if (lines.isEmpty()) return null
                lines.sortBy { it.startMs }
                return Lyrics(lines)
            }
            val lines = raw.map { Line(null, it.trimEnd()) }.dropWhile { it.text.isBlank() }.dropLastWhile { it.text.isBlank() }
            return if (lines.isEmpty()) null else Lyrics(lines)
        }
    }
}
