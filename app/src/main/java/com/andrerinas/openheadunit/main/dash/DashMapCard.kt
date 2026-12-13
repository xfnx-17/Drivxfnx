package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.TextView
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.HomeWidgetHostView
import com.andrerinas.openheadunit.main.HomeWidgets

/**
 * Drivxfnx: the home's map card, hosting a Google Maps app widget (e.g. Traffic) the user bound,
 * filled to the card and told its size. Taps belong to the widget (it opens Google Maps); a long
 * press calls [onLongPress] (change or remove it). A Parked / speed chip sits in the corner.
 */
@SuppressLint("ViewConstructor")
class DashMapCard(
    context: Context,
    private val p: DashTokens.Palette,
    private val m: DashTokens.Metrics,
    val appWidgetId: Int,
    widget: AppWidgetHostView,
    onLongPress: () -> Unit,
) : FrameLayout(context) {

    private val widgetView = widget
    private val chip = TextView(context)

    init {
        background = GradientDrawable().apply { cornerRadius = dp(m.radiusCard).toFloat(); setColor(p.heroBase) }
        val r = dp(m.radiusCard).toFloat()
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        clipToOutline = true

        (widgetView.parent as? android.view.ViewGroup)?.removeView(widgetView)
        widgetView.setPadding(0, 0, 0, 0)
        (widgetView as? HomeWidgetHostView)?.onLongPress = onLongPress
        addView(widgetView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        DashStyle.text(chip, DashTokens.Type.captionStrong, 15, p.label)
        chip.background = DashStyle.glass(context, p, 999, strong = true)
        chip.setPadding(dp(14), dp(6), dp(14), dp(6))
        addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END; topMargin = dp(16); rightMargin = dp(16)
        })
        setDrive(DriveRepository.drive.value)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) HomeWidgets.tellSize(widgetView, w, h)
    }

    fun setDrive(d: DriveRepository.Drive) {
        chip.text = when {
            d.moving && d.speedKmh != null -> context.getString(R.string.dash_kmh_value, d.speedKmh)
            else -> context.getString(R.string.dash_parked_chip)
        }
    }

    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
}
