package com.andrerinas.openheadunit.lyrics

import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/**
 * Picks a text size for a lyric line so it is never cut off:
 * start large, wrap up to N lines at word boundaries, and shrink step by step down to a
 * minimum. When even the minimum needs more lines, [fit] returns null and the caller
 * shows the line in two halves ([splitHalves]).
 */
class LyricsTextFit(
    private val bold: Typeface,
    private val spToPx: (Float) -> Float,
) {
    private val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { typeface = bold }

    /** Largest sp in [startSp] down to [minSp] (1 sp steps) that fits in [maxLines], or null. */
    fun fit(text: String, widthPx: Int, maxLines: Int, startSp: Float, minSp: Float): Float? {
        var sp = startSp
        while (sp >= minSp - 0.01f) {
            if (lineCount(text, widthPx, sp) <= maxLines && !hasBrokenWord(text, widthPx, sp)) return sp
            sp -= STEP_SP
        }
        return null
    }

    private fun lineCount(text: String, widthPx: Int, sp: Float): Int = layout(text, widthPx, sp).lineCount

    /** A single word wider than the column would be broken mid-word: treat as "doesn't fit". */
    private fun hasBrokenWord(text: String, widthPx: Int, sp: Float): Boolean {
        paint.textSize = spToPx(sp)
        return text.split(' ').any { it.isNotEmpty() && paint.measureText(it) > widthPx }
    }

    private fun layout(text: String, widthPx: Int, sp: Float): StaticLayout {
        paint.textSize = spToPx(sp)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            StaticLayout.Builder.obtain(text, 0, text.length, paint, widthPx)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
                .build()
        } else {
            @Suppress("DEPRECATION")
            StaticLayout(text, paint, widthPx, Layout.Alignment.ALIGN_CENTER, 1f, 0f, false)
        }
    }

    companion object {
        private const val STEP_SP = 1f

        /** Splits at the space nearest the middle (or the middle itself if there is none). */
        fun splitHalves(text: String): Pair<String, String> {
            val t = text.trim()
            val mid = t.length / 2
            var best = -1
            for (i in t.indices) {
                if (t[i] == ' ' && (best < 0 || Math.abs(i - mid) < Math.abs(best - mid))) best = i
            }
            if (best <= 0) return t.substring(0, mid) to t.substring(mid)
            return t.substring(0, best).trim() to t.substring(best + 1).trim()
        }

        /** The half of [line] that is sung at [posMs]. Without word times they change halfway to the next line, at [endMs]. */
        fun sungHalf(line: LyricLine, endMs: Long, posMs: Long): LyricLine {
            val (first, second) = splitHalves(line.text)
            val cut = line.text.length - second.length
            val turnMs = line.words.firstOrNull { it.from >= cut }?.beginMs ?: (line.timeMs + (endMs - line.timeMs) / 2)
            return if (posMs < turnMs) LyricLine(line.timeMs, first,
                line.words.filter { it.from < first.length }.map { it.copy(to = minOf(it.to, first.length)) })
            else LyricLine(turnMs, second,
                line.words.filter { it.to > cut }.map { it.copy(from = maxOf(it.from - cut, 0), to = it.to - cut) })
        }
    }
}
