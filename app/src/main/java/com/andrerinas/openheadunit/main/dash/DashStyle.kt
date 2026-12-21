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

    /** Liquid-glass chrome (rail, top pills, phone bar, sheet): tint, 1 px border, top highlight. */
    fun glass(context: Context, p: DashTokens.Palette, radiusDp: Int, strong: Boolean = false): Drawable {
        val r = dp(context, radiusDp.toFloat())
        val fill = GradientDrawable().apply {
            cornerRadius = r
            setColor(if (strong) p.glassStrong else p.glassTint)
            setStroke(maxOf(1, dp(context, 1f).toInt()), p.glassBorder)
        }
        // Android 10 has no backdrop blur for views; the tint, border and this specular line carry
        // the glass look. The line stays inside the straight part of the top edge.
        val highlight = GradientDrawable().apply { setColor(p.glassSpecular) }
        return LayerDrawable(arrayOf(fill, highlight)).apply {
            val inset = r.toInt()
            setLayerInset(1, inset, dp(context, 1f).toInt(), inset, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                setLayerHeight(1, maxOf(1, dp(context, 1f).toInt()))
                setLayerGravity(1, android.view.Gravity.TOP)
            }
        }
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
            addState(intArrayOf(), GradientDrawable().apply { setColor(0) })
        }
        view.foreground = view.foreground?.let { LayerDrawable(arrayOf(it, ring)) } ?: ring
    }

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

    /** Clips [v] (and its children) to rounded corners of [radiusDp]. */
    fun clipToRounded(v: android.view.View, radiusDp: Int) {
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
