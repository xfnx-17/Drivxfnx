package com.andrerinas.openheadunit.lyrics

/** A word or syllable of a line: its letters [from] until [to], sung from [beginMs] to [endMs]. */
data class LyricWord(val beginMs: Long, val endMs: Long, val from: Int, val to: Int)

/** One time-stamped lyric line. [timeMs] is when the line starts in the song. [words] is empty when only that is known. */
data class LyricLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList()) {

    /** How many letters have been sung at [posMs]; 4.5 is halfway through the fifth. All of them without word times. */
    fun sungAt(posMs: Long): Float {
        var sung = 0f
        for (w in words) {
            if (posMs < w.beginMs) continue
            val part = if (posMs >= w.endMs) 1f else (posMs - w.beginMs).toFloat() / (w.endMs - w.beginMs)
            sung = maxOf(sung, w.from + (w.to - w.from) * part)
        }
        // A full stop after the last word has no time of its own.
        return if (sung >= (words.lastOrNull()?.to ?: 0)) text.length.toFloat() else sung
    }
}

/**
 * Parses LRC ("synced lyrics") text such as:
 *
 *     [00:24.39] Tersesak beriring kabut
 *     [01:02.00][02:10.50] a line sung twice
 *
 * Metadata tags like [ar:Artist] and word times like <00:24.39> are skipped. Lines come back sorted by time.
 */
object LrcParser {
    private val TIME_TAG = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val WORD_TAG = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    fun parse(lrc: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (raw in lrc.lineSequence()) {
            val line = raw.trim()
            var rest = line
            val times = ArrayList<Long>()
            while (true) {
                val m = TIME_TAG.matchAt(rest, 0) ?: break
                val (min, sec, frac) = m.destructured
                val fracMs = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                times += min.toLong() * 60_000 + sec.toLong() * 1_000 + fracMs
                rest = rest.substring(m.range.last + 1)
            }
            if (times.isEmpty()) continue
            val text = rest.replace(WORD_TAG, "").trim()
            for (t in times) out += LyricLine(t, text)
        }
        out.sortBy { it.timeMs }
        return out
    }

    /** Index of the line playing at [positionMs], or -1 before the first line. */
    fun indexAt(lines: List<LyricLine>, positionMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }
}
