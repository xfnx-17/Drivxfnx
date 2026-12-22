package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.andrerinas.openheadunit.utils.AppLog
import com.example.liquidglass.GlassMaterial
import com.example.liquidglass.LiquidGlassView

/**
 * Drivxfnx: the only place that makes glass, and the only file that uses the LiquidGlass library.
 *
 * Glass is drawn by a view behind the content, never around it: the library's view answers every
 * touch itself, and content that changes often must not make the glass draw again. Never put glass,
 * or a white fill, on other glass: that only adds up to gray.
 *
 * It is drawn once and kept, until what is behind it, its size or its place changes.
 */
object Glass {

    private var known: GlassPolicy.Tier? = null

    fun tier(context: Context): GlassPolicy.Tier = known
        ?: GlassPolicy.tier(Build.VERSION.SDK_INT).also {
            known = it
            val installed = context.applicationInfo?.nativeLibraryDir?.substringAfterLast('/')
            @Suppress("DEPRECATION") val device = if (Build.VERSION.SDK_INT >= 21) Build.SUPPORTED_ABIS.joinToString() else Build.CPU_ABI
            AppLog.i("Dashboard: glass is $it (API ${Build.VERSION.SDK_INT}, device $device, installed as $installed)")
        }

    /**
     * [content] on glass that shows [source], a view behind it that does not contain it. Lay out,
     * show and hide the returned view; clicks, focus and descriptions stay on [content].
     */
    fun wrap(content: View, p: DashTokens.Palette, radiusDp: Int, source: View): GlassHost {
        val context = content.context
        return GlassHost(context, lens(context, p, radiusDp, source) ?: View(context).apply { background = plain(context, p, radiusDp) }, content)
    }

    /** As above, over the plain [backdrop] colour of its screen. */
    fun wrap(content: View, p: DashTokens.Palette, radiusDp: Int, backdrop: Int): GlassHost {
        val context = content.context
        val underlay = lens(context, p, radiusDp, null)?.let { glass ->
            // Without a source the glass shows its parent, so its parent is a box of that colour.
            FrameLayout(context).apply {
                setBackgroundColor(backdrop)
                addView(glass, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        } ?: View(context).apply { background = plain(context, p, radiusDp) }
        return GlassHost(context, underlay, content)
    }

    /** The plain look: a tint, and a border that catches the light at two corners. */
    fun plain(context: Context, p: DashTokens.Palette, radiusDp: Int): Drawable =
        PlainGlass(p.glassFill, DashStyle.dp(context, radiusDp.toFloat()), DashStyle.dp(context, DashTokens.Lens.EDGE_DP))

    /** The library's glass, or null where only the plain look is allowed. */
    private fun lens(context: Context, p: DashTokens.Palette, radiusDp: Int, source: View?): View? {
        if (tier(context) != GlassPolicy.Tier.FULL) return null
        return try {
            Library.create(context, p, radiusDp, source)
        } catch (e: LinkageError) {
            AppLog.e("Dashboard: the glass library did not load, using plain glass", e)
            known = GlassPolicy.Tier.FALLBACK
            null
        }
    }
}

/** [content] with its glass behind it, always exactly the content's size. */
@SuppressLint("ViewConstructor")
class GlassHost(context: Context, private val underlay: View, private val content: View) : ViewGroup(context) {

    init {
        underlay.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(underlay)
        addView(content)
    }

    /** Draws the glass again, after what lies behind it changed. */
    fun redrawGlass() {
        underlay.invalidate()
        (underlay as? ViewGroup)?.getChildAt(0)?.invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        content.measure(widthSpec, heightSpec)
        setMeasuredDimension(content.measuredWidth, content.measuredHeight)
        underlay.measure(
            MeasureSpec.makeMeasureSpec(content.measuredWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(content.measuredHeight, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        underlay.layout(0, 0, r - l, b - t)
        content.layout(0, 0, r - l, b - t)
        // Moved, so there is another part of the picture behind it.
        if (changed) redrawGlass()
    }

    override fun shouldDelayChildPressedState() = false
}

private class PlainGlass(fill: Int, private val radius: Float, private val edge: Float) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = edge }
    private val shape = RectF()

    override fun onBoundsChange(bounds: Rect) {
        edgePaint.shader = LinearGradient(
            bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
            DashTokens.Lens.EDGE_COLORS, null, Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        shape.set(bounds)
        val r = minOf(radius, shape.width() / 2, shape.height() / 2)
        canvas.drawRoundRect(shape, r, r, fillPaint)
        shape.inset(edge / 2, edge / 2)
        canvas.drawRoundRect(shape, r - edge / 2, r - edge / 2, edgePaint)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Kept apart so that [Glass] itself never makes Android load a library class. */
private object Library {

    fun create(context: Context, p: DashTokens.Palette, radiusDp: Int, source: View?): View {
        fun px(dp: Float) = DashStyle.dp(context, dp)
        return Lens(context, Glass.plain(context, p, radiusDp), source as? BackdropView).apply {
            material = GlassMaterial.REGULAR
            glassTint = p.glassFill
            cornerRadius = px(radiusDp.toFloat())
            blurAmount = DashTokens.Lens.BLUR
            saturation = DashTokens.Lens.SATURATION
            bevelWidth = px(DashTokens.Lens.BEVEL_DP)
            refractionHeight = px(DashTokens.Lens.REFRACTION_DP)
            edgeSoftness = px(DashTokens.Lens.SOFTNESS_DP)
            dispersionStrength = DashTokens.Lens.DISPERSION
            enableEdgeHighlight = true
            edgeHighlightOpacity = DashTokens.Lens.HIGHLIGHT
            edgeHighlightBorderWidth = px(DashTokens.Lens.EDGE_DP)
            enableAdaptiveTint = false
            enableSensorHighlight = false
            enablePressEffect = false
            collectFrameStats = false
            // Also redraws the glass when anything in the window scrolls, so it stays true over a still backdrop.
            source?.let { backdropSource = it }
        }
    }
}

/** The library's view as pure decoration: touches pass through it. */
@SuppressLint("ViewConstructor")
private class Lens(context: Context, private val plain: Drawable, private val backdrop: BackdropView?) : LiquidGlassView(context) {

    private var broken = false

    override fun onAttachedToWindow() { super.onAttachedToWindow(); backdrop?.watchers?.add(this) }

    override fun onDetachedFromWindow() { backdrop?.watchers?.remove(this); super.onDetachedFromWindow() }

    override fun dispatchTouchEvent(ev: MotionEvent) = false

    override fun draw(canvas: Canvas) {
        // In software, or if its shader fails, the library runs its CPU version, which needs ARM code.
        if (broken || !canvas.isHardwareAccelerated) return drawPlain(canvas)
        val save = canvas.save()
        try {
            super.draw(canvas)
        } catch (e: LinkageError) {
            AppLog.e("Dashboard: the glass library failed, using plain glass", e)
            broken = true
            canvas.restoreToCount(save)
            drawPlain(canvas)
        }
    }

    private fun drawPlain(canvas: Canvas) {
        plain.setBounds(0, 0, width, height)
        plain.draw(canvas)
    }
}
