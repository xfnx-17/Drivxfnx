package com.andrerinas.openheadunit.main.dash

import android.content.Context
import android.graphics.Canvas
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.widget.TextView

/**
 * Drivxfnx: the current lyric line with a karaoke fill. The whole line is drawn dim and the sung
 * part bright, left to right and line by line. The text takes the largest size from [maxSp] down
 * to [minSp] that fits [maxLines] lines in the view, so it stays as large as the space allows.
 */
class KaraokeLine(
    context: Context,
    style: TextView,
    private val maxSp: Int,
    private val minSp: Int,
    private val maxLines: Int,
    private val bright: Int,
    private val dim: Int,
) : View(context) {

    private val paint = TextPaint(style.paint).apply { isAntiAlias = true }
    private var layout: Layout? = null
    private var text: String = ""

    /** 0..1: how much of the line has been sung. */
    var fraction = 0f
        set(v) {
            val c = v.coerceIn(0f, 1f)
            if (c != field) { field = c; invalidate() }
        }

    fun setText(t: String) {
        if (t == text) return
        text = t
        fraction = 0f
        relayout()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        relayout()
    }

    private fun relayout() {
        val w = width - paddingLeft - paddingRight
        val h = height - paddingTop - paddingBottom
        if (w <= 0 || h <= 0 || text.isEmpty()) { layout = null; return }
        var sp = maxSp
        while (true) {
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp.toFloat(), resources.displayMetrics)
            @Suppress("DEPRECATION")
            val l = StaticLayout(text, paint, w, Layout.Alignment.ALIGN_NORMAL, 1.05f, 0f, false)
            if ((l.lineCount <= maxLines && l.height <= h) || sp <= minSp) { layout = l; return }
            sp--
        }
    }

    override fun onDraw(canvas: Canvas) {
        val l = layout ?: return
        val top = paddingTop + ((height - paddingTop - paddingBottom - l.height) / 2f).coerceAtLeast(0f)
        canvas.save()
        canvas.translate(paddingLeft.toFloat(), top)
        paint.color = dim
        l.draw(canvas)
        val sung = KaraokeTiming.sungChars(text.length, fraction)
        if (sung > 0) {
            paint.color = bright
            for (i in 0 until l.lineCount) {
                val start = l.getLineStart(i)
                val end = l.getLineEnd(i)
                if (sung <= start) break
                val rtl = l.getParagraphDirection(i) == Layout.DIR_RIGHT_TO_LEFT
                val (from, to) = KaraokeTiming.fillSpan(
                    lineLeft = l.getLineLeft(i), lineRight = l.getLineRight(i),
                    sungX = if (sung >= end) null else l.getPrimaryHorizontal(sung), rtl = rtl)
                canvas.save()
                canvas.clipRect(from, l.getLineTop(i).toFloat(), to, l.getLineBottom(i).toFloat())
                l.draw(canvas)
                canvas.restore()
            }
        }
        canvas.restore()
    }
}

/** Pure timing for [KaraokeLine]. */
object KaraokeTiming {

    /** A line without a next one is filled over this long. */
    const val LAST_LINE_MS = 4_000L

    /** How much of the line starting at [startMs] has been sung at [posMs]; the next starts at [nextMs]. */
    fun fraction(posMs: Long, startMs: Long, nextMs: Long?): Float {
        val end = nextMs?.takeIf { it > startMs } ?: (startMs + LAST_LINE_MS)
        return ((posMs - startMs).toFloat() / (end - startMs)).coerceIn(0f, 1f)
    }

    fun sungChars(length: Int, fraction: Float): Int = Math.round(length * fraction.coerceIn(0f, 1f))

    /**
     * The horizontal span of a line to draw bright. [sungX] is where the sung part ends on this
     * line, or null when the whole line is sung. Left-to-right lines fill from the left edge,
     * right-to-left lines (Arabic, Hebrew) from the right edge.
     */
    fun fillSpan(lineLeft: Float, lineRight: Float, sungX: Float?, rtl: Boolean): Pair<Float, Float> = when {
        sungX == null -> lineLeft to lineRight
        rtl -> sungX to lineRight
        else -> lineLeft to sungX
    }
}
