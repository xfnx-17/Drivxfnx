package com.andrerinas.openheadunit.main.dash

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.widget.TextView

/**
 * Drivxfnx: the current lyric line. A new line comes in dim and brightens as a whole. The text takes
 * the largest size from [maxSp] down to [minSp] that fits [maxLines] lines in the view, so it stays
 * as large as the space allows.
 */
class CurrentLyric(
    context: Context,
    style: TextView,
    private val maxSp: Int,
    private val minSp: Int,
    private val maxLines: Int,
    private val bright: Int,
    private val dim: Int,
) : View(context) {

    private val paint = TextPaint(style.paint).apply { isAntiAlias = true; color = bright }
    private var layout: Layout? = null
    private var text: String = ""
    private var brighten: ValueAnimator? = null

    fun setText(t: String) {
        if (t == text) return
        text = t
        relayout()
        brighten?.cancel()
        brighten = null
        paint.color = bright
        if (DashStyle.animationsEnabled(context)) {
            brighten = ValueAnimator.ofObject(ArgbEvaluator(), dim, bright).apply {
                duration = BRIGHTEN_MS
                addUpdateListener { paint.color = it.animatedValue as Int; invalidate() }
                start()
            }
        }
        invalidate()
    }

    override fun onDetachedFromWindow() {
        brighten?.end()
        super.onDetachedFromWindow()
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
        l.draw(canvas)
        canvas.restore()
    }

    private companion object { const val BRIGHTEN_MS = 300L }
}
