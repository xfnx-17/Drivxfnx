package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.ViewCompat
import com.andrerinas.openheadunit.utils.AppLog
import com.example.liquidglass.GlassMaterial
import com.example.liquidglass.LiquidGlassView

/**
 * Drivxfnx: the only place that makes glass, and the only file that uses the LiquidGlass library.
 *
 * Glass is drawn by a view behind the content, never around it: the library's view answers every
 * touch itself, and by default would blur the content's own text into the glass.
 *
 * It is drawn once and kept. Nothing here redraws on its own, so a hidden Home, or one under the
 * Android Auto screen, costs nothing.
 */
object Glass {

    private var known: GlassPolicy.Tier? = null

    fun tier(context: Context): GlassPolicy.Tier = known
        ?: GlassPolicy.tier(Build.VERSION.SDK_INT, context.applicationInfo?.nativeLibraryDir).also {
            known = it
            AppLog.i("Dashboard: glass is $it (API ${Build.VERSION.SDK_INT}, ${context.applicationInfo?.nativeLibraryDir})")
        }

    /**
     * [content] on glass, over the plain [backdrop] colour of its screen. Lay out, show and hide the
     * returned view; clicks, focus and descriptions stay on [content].
     */
    fun wrap(content: View, p: DashTokens.Palette, radiusDp: Int, backdrop: Int): GlassHost {
        val context = content.context
        val underlay = library(context, p, radiusDp)?.let { glass ->
            // The glass blurs its parent, so its parent is a box of the screen's own colour.
            FrameLayout(context).apply {
                setBackgroundColor(backdrop)
                addView(glass, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        } ?: View(context).apply { background = fallback(context, p, radiusDp) }
        return GlassHost(context, underlay, content)
    }

    /**
     * [content] on glass that shows [source], a view behind it that does not contain it. [plain] is the
     * fill of the plain look. Call [GlassHost.redrawGlass] when [source] changes.
     */
    fun wrapOver(content: View, p: DashTokens.Palette, radiusDp: Int, source: View, plain: Int = p.glassFill): GlassHost {
        val context = content.context
        val underlay = library(context, p, radiusDp, plain)?.let { glass ->
            // Not the library's backdropSource: that redraws the glass on every scroll in the window.
            FrameLayout(context).apply {
                ViewCompat.setBackground(this, SliceOf(source, this))
                addView(glass, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
        } ?: View(context).apply { background = fallback(context, p, radiusDp, plain) }
        return GlassHost(context, underlay, content)
    }

    /** The plain look: a tint and a thin border. */
    fun fallback(context: Context, p: DashTokens.Palette, radiusDp: Int, fill: Int = p.glassFill): Drawable = GradientDrawable().apply {
        cornerRadius = DashStyle.dp(context, radiusDp.toFloat())
        setColor(fill)
        setStroke(maxOf(1, DashStyle.dp(context, 1f).toInt()), p.glassEdge)
    }

    /** The library's glass, or null where only the plain look is allowed. */
    private fun library(context: Context, p: DashTokens.Palette, radiusDp: Int, plain: Int = p.glassFill): View? {
        val tier = tier(context)
        if (tier == GlassPolicy.Tier.FALLBACK) return null
        return try {
            LibraryGlass.create(context, p, radiusDp, tier, plain)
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

    /** False takes the glass out, which frees what it holds; true puts it back. */
    fun keepGlass(keep: Boolean) {
        if (keep == (underlay.parent != null)) return
        if (keep) addView(underlay, 0) else removeView(underlay)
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

/** The part of [source] that lies behind [box]. */
private class SliceOf(private val source: View, private val box: View) : Drawable() {
    private val from = IntArray(2)
    private val at = IntArray(2)

    override fun draw(canvas: Canvas) {
        source.getLocationInWindow(from)
        box.getLocationInWindow(at)
        val save = canvas.save()
        canvas.clipRect(bounds)
        canvas.translate((from[0] - at[0]).toFloat(), (from[1] - at[1]).toFloat())
        source.draw(canvas)
        canvas.restoreToCount(save)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Kept apart so that [Glass] itself never makes Android load a library class. */
private object LibraryGlass {

    fun create(context: Context, p: DashTokens.Palette, radiusDp: Int, tier: GlassPolicy.Tier, plain: Int): View {
        fun px(dp: Float) = DashStyle.dp(context, dp)
        val basic = tier == GlassPolicy.Tier.BASIC
        return UnderlayGlass(context, Glass.fallback(context, p, radiusDp, plain)).apply {
            material = GlassMaterial.REGULAR
            glassTint = if (basic) p.glassFillBasic else p.glassFill
            cornerRadius = px(radiusDp.toFloat())
            blurAmount = DashTokens.Lens.BLUR
            bevelWidth = px(DashTokens.Lens.BEVEL_DP)
            refractionHeight = px(DashTokens.Lens.REFRACTION_DP)
            edgeSoftness = px(DashTokens.Lens.SOFTNESS_DP)
            dispersionStrength = DashTokens.Lens.DISPERSION
            edgeHighlightOpacity = DashTokens.Lens.HIGHLIGHT
            enableAdaptiveTint = false
            enableSensorHighlight = false
            enablePressEffect = false
            collectFrameStats = false
            // Colour fringes: invisible here on the blur version, but worked out on the CPU.
            if (basic) enableChromaticAberration = false
        }
    }
}

/** The library's view as pure decoration: touches pass through it. */
@SuppressLint("ViewConstructor")
private class UnderlayGlass(context: Context, private val plain: Drawable) : LiquidGlassView(context) {

    private var broken = false

    override fun dispatchTouchEvent(ev: MotionEvent) = false

    override fun draw(canvas: Canvas) {
        // The copy of Home for the quick settings is drawn in software, where the library would
        // run its whole CPU version for every pill.
        if (broken || !canvas.isHardwareAccelerated) return drawPlain(canvas)
        val save = canvas.save()
        try {
            super.draw(canvas)
        } catch (e: LinkageError) {
            // Its native code loads on the first draw; Home must survive that failing.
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
