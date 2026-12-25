package com.andrerinas.openheadunit.main.dash

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.util.TypedValue
import android.widget.TextView
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import androidx.core.widget.TextViewCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.HomeThemePolicy

/** Applies [DashTokens] to views. */
object DashStyle {

    /**
     * The font file for a family and weight. Resolved per file (not through the family XML) so
     * 500 and 600 weights also work below Android 9, where Typeface weights aren't selectable.
     */
    @FontRes
    fun fontFile(@FontRes family: Int, weight: Int): Int = when (family) {
        R.font.inter_display -> if (weight >= 700) R.font.inter_display_bold else R.font.inter_display_semibold
        else -> when {
            weight >= 700 -> R.font.inter_bold
            weight >= 600 -> R.font.inter_semibold
            weight >= 500 -> R.font.inter_medium
            else -> R.font.inter_regular
        }
    }

    private val typefaces = HashMap<Int, Typeface?>()

    fun typeface(context: Context, @FontRes family: Int, weight: Int): Typeface? {
        val file = fontFile(family, weight)
        return typefaces.getOrPut(file) {
            try { ResourcesCompat.getFont(context, file) } catch (e: Exception) { null }
        }
    }

    /** Font, size (sp), colour, line height, tracking and tabular numerals in one call. */
    fun text(view: TextView, style: DashTokens.TextStyle, sizeSp: Int, color: Int, lineHeightSp: Int = 0) {
        val ctx = view.context
        typeface(ctx, style.font, style.weight)?.let { view.typeface = it }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp.toFloat())
        view.setTextColor(color)
        view.includeFontPadding = false
        val lh = when {
            lineHeightSp > 0 -> lineHeightSp.toFloat()
            style.lineHeight > 0f -> sizeSp * style.lineHeight
            else -> 0f
        }
        if (lh > 0f) {
            TextViewCompat.setLineHeight(view, sp(ctx, lh).toInt())
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            view.letterSpacing = style.letterSpacingEm
            view.fontFeatureSettings = if (style.tabular) "tnum" else null
        }
    }

    /** Whether the dashboard and All apps wear their night look: the same rule as the classic home. */
    fun isNight(context: Context): Boolean {
        val settings = com.andrerinas.openheadunit.App.provide(context).settings
        val dark = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        return HomeThemePolicy.resolve(settings.appTheme, settings.useExtremeDarkMode, dark) != HomeThemePolicy.Mode.DAY
    }

    /** Solid content card (now playing base, speed, turn, up next). */
    fun card(context: Context, p: DashTokens.Palette, radiusDp: Int = 28): Drawable = GradientDrawable().apply {
        cornerRadius = dp(context, radiusDp.toFloat())
        setColor(p.card)
    }

    /** Full-pill control (buttons, chips). [stroke] 0 = none. */
    fun pill(context: Context, fill: Int, stroke: Int = 0, strokeDp: Float = 1.5f): Drawable = GradientDrawable().apply {
        cornerRadius = 9_999f
        setColor(fill)
        if (stroke != 0) setStroke(maxOf(1, dp(context, strokeDp).toInt()), stroke)
    }

    fun dp(context: Context, v: Float) = v * context.resources.displayMetrics.density

    /** Makes [view] reachable by keys (rotary, D-pad) and draws a 3 dp ring in the label colour while it has focus. */
    fun focusable(view: android.view.View, p: DashTokens.Palette, radiusDp: Int) {
        view.isFocusable = true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val ring = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                cornerRadius = dp(view.context, radiusDp.toFloat())
                setColor(0)
                setStroke(dp(view.context, 3f).toInt(), p.label)
            })
        }
        view.foreground = view.foreground?.let { LayerDrawable(arrayOf(it, ring)) } ?: ring
    }

    /** A shortcut for the finger: a button nearby does the same, so keys and screen readers go past this one. */
    fun touchOnly(view: android.view.View) {
        view.isFocusable = false
        view.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** How Home, quick settings and All apps change places (res/anim/dash_open and dash_close say the same). */
    const val OPEN_MS = 300L
    /** The song card giving way to an app, and taking its room back. */
    const val SPLIT_MS = 700L
    const val UNSPLIT_MS = 600L
    const val CLOSE_MS = 220L
    const val AWAY_SCALE = 0.96f
    /** What leaves is gone this soon, and what comes waits this long, so their texts do not mix. */
    const val LEAVE_MS = 130L
    const val WAIT_MS = 80L
    fun ease() = android.view.animation.DecelerateInterpolator(2f)

    /**
     * The unit's animator scale: switched off in the developer options, or by a reduced motion
     * setting on the units that have one. Then motion is skipped.
     */
    @Suppress("DEPRECATION")
    fun animationsEnabled(context: Context): Boolean = try {
        val scale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
            android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        } else {
            android.provider.Settings.System.getFloat(context.contentResolver, android.provider.Settings.System.ANIMATOR_DURATION_SCALE, 1f)
        }
        scale > 0f
    } catch (e: Exception) {
        true
    }

    /** Lifts [v] by [elevationDp] with a shadow, from Android 5 on. */
    fun elevate(v: android.view.View, elevationDp: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) v.elevation = dp(v.context, elevationDp.toFloat())
    }

    private val barShape = android.graphics.RectF()

    /** A bar with round ends, [thickness] high around [cy]. For onDraw, so on the main thread only. */
    fun drawBar(canvas: android.graphics.Canvas, left: Float, right: Float, cy: Float, thickness: Float, paint: android.graphics.Paint) {
        barShape.set(left, cy - thickness / 2, right, cy + thickness / 2)
        canvas.drawRoundRect(barShape, thickness / 2, thickness / 2, paint)
    }

    /** Clips [v] (and its children) to rounded corners of [radiusDp]; below Android 5 they stay square. */
    fun clipToRounded(v: android.view.View, radiusDp: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val r = dp(v.context, radiusDp.toFloat())
        v.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: android.view.View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        v.clipToOutline = true
    }

    /** A drawable resource tinted [color]; its own mutated copy. */
    fun tinted(context: Context, res: Int, color: Int): Drawable? =
        androidx.core.content.ContextCompat.getDrawable(context, res)?.mutate()?.let { tint(it, color) }

    /** [d] tinted [color]. */
    fun tint(d: Drawable, color: Int): Drawable =
        androidx.core.graphics.drawable.DrawableCompat.wrap(d).mutate()
            .also { w -> androidx.core.graphics.drawable.DrawableCompat.setTint(w, color) }
    fun sp(context: Context, v: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, context.resources.displayMetrics)
}
