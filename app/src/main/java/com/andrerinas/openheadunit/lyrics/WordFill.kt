package com.andrerinas.openheadunit.lyrics

import android.graphics.Canvas
import android.text.Layout
import android.view.View

/**
 * Drivxfnx: the current lyric line of [view] filling up word by word: all of it [dim], the sung part
 * [bright]. Only for lines with word times. The text is drawn whole and cut at the sung place, because
 * colouring single letters would tear Arabic, Hindi or Thai apart.
 */
class WordFill(
    private val view: View,
    private val bright: Int,
    private val dim: Int,
    /** The song's position in the lyrics, asked again for every frame. */
    private val positionMs: () -> Long,
) {
    private var line: LyricLine? = null
    private var drawn = -1f
    private var lastMs = 0L

    /** Call a few times a second with the line on screen, or null when it is not a lyric. */
    fun show(current: LyricLine?) {
        line = current?.takeIf { it.words.isNotEmpty() }
        if ((line?.sungAt(steadyMs()) ?: drawn) != drawn) view.invalidate()
    }

    /** The phone tells whole seconds, so the position can step back a little: the fill then waits instead of going back. */
    private fun steadyMs(): Long {
        val now = positionMs()
        if (now !in lastMs - STEP_BACK_MS until lastMs) lastMs = now
        return lastMs
    }

    /** Draws [layout] when the line has word times, else false. Goes on by itself while a word is sung. */
    fun draw(canvas: Canvas, layout: Layout): Boolean {
        val sung = line?.sungAt(steadyMs()) ?: return false
        if (sung != drawn) view.postInvalidateDelayed(FRAME_MS)
        drawn = sung
        val paint = layout.paint
        paint.color = dim
        layout.draw(canvas)
        paint.color = bright
        for (i in 0 until layout.lineCount) {
            if (sung <= layout.getLineStart(i)) break
            val rtl = layout.getParagraphDirection(i) == Layout.DIR_RIGHT_TO_LEFT
            val x = if (sung >= layout.getLineEnd(i)) null else edge(layout, i, sung, rtl)
            canvas.save()
            canvas.clipRect(
                if (rtl) x ?: 0f else 0f, layout.getLineTop(i).toFloat(),
                if (rtl) layout.width.toFloat() else x ?: layout.width.toFloat(), layout.getLineBottom(i).toFloat())
            layout.draw(canvas)
            canvas.restore()
        }
        return true
    }

    /** Where the sung part of line [i] ends, also between two letters. */
    private fun edge(layout: Layout, i: Int, sung: Float, rtl: Boolean): Float {
        val at = sung.toInt()
        val from = layout.getPrimaryHorizontal(at)
        val to = when {
            at + 1 < layout.getLineEnd(i) -> layout.getPrimaryHorizontal(at + 1)
            rtl -> layout.getLineLeft(i)
            else -> layout.getLineRight(i)
        }
        return from + (to - from) * (sung - at)
    }

    private companion object {
        const val FRAME_MS = 40L
        const val STEP_BACK_MS = 1_000L
    }
}
