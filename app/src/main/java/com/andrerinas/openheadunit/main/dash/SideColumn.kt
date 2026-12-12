package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.NightOverlayDistance
import com.andrerinas.openheadunit.aap.NightOverlayState.NavigationIcon

/**
 * Right-hand column: the speed card on top; below it the next-turn card while Android Auto
 * navigates, otherwise this drive's time and distance. On a short screen only one card fits:
 * the turn card while navigating, else the speed card.
 */
@SuppressLint("ViewConstructor")
class SideColumn(
    context: Context,
    private val p: DashTokens.Palette,
    private val m: DashTokens.Metrics,
    private val onOpen: () -> Unit,
) : LinearLayout(context) {

    private val T = DashTokens.Type
    private val regular = m === DashTokens.Regular

    // speed card
    private val speedCard = card()
    private val chip = LinearLayout(context)
    private val chipDot = View(context)
    private val chipP = TextView(context)
    private val chipText = TextView(context)
    private val gauge = Gauge(context)
    private val speedValue = TextView(context)
    private val statA = TextView(context)
    private val statB = TextView(context)

    // turn card
    private val turnCard = card()
    private val turnIcon = ImageView(context)
    private val turnDist = TextView(context)
    private val turnUnit = TextView(context)
    private val turnBar = Bar(context)
    private val turnHead = TextView(context)
    private val turnRoad = TextView(context)
    private val turnEta = TextView(context)

    // trip card
    private val tripCard = card()
    private val tripTime = TextView(context)
    private val tripDist = TextView(context)

    private var nav: DashNavigation.Nav? = null
    private var drive = DriveRepository.Drive(null, false, 0L, 0.0)
    private var single = false

    init {
        orientation = VERTICAL
        buildSpeed()
        buildTurn()
        buildTrip()
        addView(speedCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(turnCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(m.gap) })
        addView(tripCard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(m.gap) })
        render()
    }

    // ---------------------------------------------------------------- build

    private fun card(): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        background = DashStyle.card(context, p, 24)
        val pad = dp(m.cardPad)
        setPadding(pad, pad, pad, pad)
    }

    private fun header(text: Int): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).also { DashStyle.text(it, T.captionStrong, 15, p.label2); it.setText(text) },
            LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        minimumHeight = dp(28)
    }

    private fun buildSpeed() {
        val head = header(R.string.dash_speed)
        chip.orientation = HORIZONTAL
        chip.gravity = Gravity.CENTER_VERTICAL
        chip.background = DashStyle.pill(context, p.grouped)
        chip.setPadding(dp(10), 0, dp(10), 0)
        chipDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.green) }
        chip.addView(chipDot, LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(6) })
        DashStyle.text(chipP, T.title, 13, p.label); chipP.text = "P"
        chip.addView(chipP, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        DashStyle.text(chipText, T.captionStrong, 13, p.label)
        chip.addView(chipText)
        head.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)))
        speedCard.addView(head)

        val body = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val gaugeBox = FrameLayout(context)
        gaugeBox.addView(gauge, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val center = LinearLayout(context).apply { orientation = VERTICAL; gravity = Gravity.CENTER }
        DashStyle.text(speedValue, T.speed, m.speed, p.label)
        speedValue.gravity = Gravity.CENTER
        center.addView(speedValue, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        center.addView(TextView(context).also { DashStyle.text(it, T.captionStrong, 13, p.label2); it.setText(R.string.dash_kmh); it.gravity = Gravity.CENTER },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        gaugeBox.addView(center, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        val g = dp(if (regular) 136 else 104)
        body.addView(gaugeBox, LayoutParams(g, g))
        val stats = LinearLayout(context).apply { orientation = VERTICAL }
        stats.addView(stat(R.string.dash_time_left, statA))
        stats.addView(View(context).apply { setBackgroundColor(p.separator) },
            LayoutParams(LayoutParams.MATCH_PARENT, maxOf(1, dp(1))).apply { topMargin = dp(if (regular) 10 else 8); bottomMargin = dp(if (regular) 10 else 8) })
        stats.addView(stat(R.string.dash_distance_left, statB))
        body.addView(stats, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(if (regular) 16 else 12) })
        speedCard.addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun stat(label: Int, value: TextView): View = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(TextView(context).also { DashStyle.text(it, T.artist, 13, p.label2); it.setText(label); oneLine(it) })
        DashStyle.text(value, T.stat, m.stat, p.label)
        oneLine(value)
        addView(value, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
    }

    private fun buildTurn() {
        turnCard.isClickable = true
        turnCard.setOnClickListener { onOpen() }
        val top = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tile = FrameLayout(context).apply {
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(p.blue) }
        }
        tile.addView(turnIcon, FrameLayout.LayoutParams(dp(m.turnTile * 3 / 5), dp(m.turnTile * 3 / 5)).apply { gravity = Gravity.CENTER })
        top.addView(tile, LayoutParams(dp(m.turnTile), dp(m.turnTile)))
        DashStyle.text(turnDist, T.distance, m.distance, p.label)
        DashStyle.text(turnUnit, T.captionStrong, 17, p.label2)
        top.addView(turnDist, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(14) })
        top.addView(turnUnit, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(4) })
        turnCard.addView(top)
        turnCard.addView(turnBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(4)).apply { topMargin = dp(12) })
        DashStyle.text(turnHead, T.head, m.head, p.label)
        turnHead.maxLines = 2; turnHead.ellipsize = TextUtils.TruncateAt.END
        turnCard.addView(turnHead, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        DashStyle.text(turnRoad, T.artist, 15, p.label2)
        oneLine(turnRoad)
        turnCard.addView(turnRoad)
        turnCard.addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        turnCard.addView(View(context).apply { setBackgroundColor(p.separator) }, LayoutParams(LayoutParams.MATCH_PARENT, maxOf(1, dp(1))))
        DashStyle.text(turnEta, T.scrubTime, 15, p.label2)
        oneLine(turnEta)
        turnCard.addView(turnEta, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
    }

    private fun buildTrip() {
        tripCard.addView(header(R.string.dash_this_drive))
        tripCard.addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        tripCard.addView(stat(R.string.dash_trip_time, tripTime))
        tripCard.addView(View(context).apply { setBackgroundColor(p.separator) },
            LayoutParams(LayoutParams.MATCH_PARENT, maxOf(1, dp(1))).apply { topMargin = dp(10); bottomMargin = dp(10) })
        tripCard.addView(stat(R.string.dash_trip_distance, tripDist))
        tripCard.addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    // ---------------------------------------------------------------- data

    fun setNav(n: DashNavigation.Nav?) { nav = n; render() }
    fun setDrive(d: DriveRepository.Drive) { drive = d; render() }

    private fun render() {
        val n = nav
        // speed
        val kmh = drive.speedKmh
        speedValue.text = kmh?.toString() ?: "—"
        gauge.value = (kmh ?: 0) / 200f
        when {
            kmh == null -> { chipDot.visibility = GONE; chipP.visibility = GONE; chipText.setText(R.string.dash_no_gps); chipText.setTextColor(p.label3) }
            drive.moving -> { chipDot.visibility = VISIBLE; chipP.visibility = GONE; chipText.setText(R.string.dash_gps); chipText.setTextColor(p.label) }
            else -> { chipDot.visibility = GONE; chipP.visibility = VISIBLE; chipText.setText(R.string.dash_parked); chipText.setTextColor(p.label) }
        }
        statA.text = n?.remainingSeconds?.let(::duration) ?: "—"
        statB.text = n?.remainingMeters?.let { NightOverlayDistance.format(context, it) } ?: "—"
        statA.setTextColor(if (n?.remainingSeconds != null) p.label else p.label3)
        statB.setTextColor(if (n?.remainingMeters != null) p.label else p.label3)

        // turn
        if (n != null) {
            turnIcon.setImageDrawable(tinted(iconFor(n.icon), DashTokens.hex(0xFFFFFF)))
            val d = n.distanceMeters?.let { NightOverlayDistance.format(context, it) }
            val split = d?.lastIndexOf(' ') ?: -1
            turnDist.text = if (d == null) "" else if (split > 0) d.substring(0, split) else d
            turnUnit.text = if (d != null && split > 0) d.substring(split + 1) else ""
            turnBar.fraction = DashNavigation.progress(n)
            turnHead.text = n.maneuver
            turnRoad.text = n.road.orEmpty()
            turnRoad.visibility = if (n.road.isNullOrBlank()) GONE else VISIBLE
            val arrive = n.eta ?: n.remainingSeconds?.let {
                android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(System.currentTimeMillis() + it * 1000))
            }
            val left = n.remainingMeters?.let { NightOverlayDistance.format(context, it) }
            turnEta.text = when {
                arrive != null && left != null -> context.getString(R.string.dash_arrive, arrive, left)
                arrive != null -> context.getString(R.string.dash_arrive_only, arrive)
                else -> left.orEmpty()
            }
        }
        // trip
        tripTime.text = if (drive.tripMs > 0) duration(drive.tripMs / 1000) else "—"
        tripDist.text = if (drive.tripMeters >= 1) NightOverlayDistance.format(context, drive.tripMeters.toInt()) else "—"
        tripTime.setTextColor(if (drive.tripMs > 0) p.label else p.label3)
        tripDist.setTextColor(if (drive.tripMeters >= 1) p.label else p.label3)

        applyVisibility()
    }

    private fun applyVisibility() {
        val navOn = nav != null
        if (single) {
            speedCard.visibility = if (navOn) GONE else VISIBLE
            turnCard.visibility = if (navOn) VISIBLE else GONE
            tripCard.visibility = GONE
            (turnCard.layoutParams as LayoutParams).topMargin = 0
        } else {
            speedCard.visibility = VISIBLE
            turnCard.visibility = if (navOn) VISIBLE else GONE
            tripCard.visibility = if (navOn) GONE else VISIBLE
            (turnCard.layoutParams as LayoutParams).topMargin = dp(m.gap)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = MeasureSpec.getSize(heightMeasureSpec)
        // Two cards need room for the gauge plus header and padding each.
        val need = 2 * (dp(if (regular) 136 else 104) + dp(28) + 2 * dp(m.cardPad)) + dp(m.gap)
        val one = h in 1 until need
        if (one != single) { single = one; applyVisibility() }
        // In one short card the gauge shrinks to the room left under the header.
        val room = h - dp(28) - 2 * dp(m.cardPad)
        val g = minOf(dp(if (regular) 136 else 104), room).coerceAtLeast(dp(48))
        val gaugeBox = gauge.parent as View
        if (gaugeBox.layoutParams.width != g) { gaugeBox.layoutParams.width = g; gaugeBox.layoutParams.height = g }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    // ---------------------------------------------------------------- helpers

    private fun iconFor(icon: NavigationIcon?): Int = when (icon) {
        NavigationIcon.DEPART -> R.drawable.ic_nav_depart
        NavigationIcon.STRAIGHT, null -> R.drawable.ic_nav_straight
        NavigationIcon.TURN_SLIGHT_LEFT -> R.drawable.ic_nav_turn_slight_left
        NavigationIcon.TURN_LEFT -> R.drawable.ic_nav_turn_left
        NavigationIcon.TURN_SHARP_LEFT -> R.drawable.ic_nav_turn_sharp_left
        NavigationIcon.U_TURN_LEFT -> R.drawable.ic_nav_u_turn_left
        NavigationIcon.RAMP_LEFT -> R.drawable.ic_nav_ramp_left
        NavigationIcon.FORK_LEFT -> R.drawable.ic_nav_fork_left
        NavigationIcon.MERGE -> R.drawable.ic_nav_merge
        NavigationIcon.ROUNDABOUT -> R.drawable.ic_nav_roundabout
        NavigationIcon.TURN_SLIGHT_RIGHT -> R.drawable.ic_nav_turn_slight_right
        NavigationIcon.TURN_RIGHT -> R.drawable.ic_nav_turn_right
        NavigationIcon.TURN_SHARP_RIGHT -> R.drawable.ic_nav_turn_sharp_right
        NavigationIcon.U_TURN_RIGHT -> R.drawable.ic_nav_u_turn_right
        NavigationIcon.RAMP_RIGHT -> R.drawable.ic_nav_ramp_right
        NavigationIcon.FORK_RIGHT -> R.drawable.ic_nav_fork_right
        NavigationIcon.FERRY_BOAT -> R.drawable.ic_nav_ferry_boat
        NavigationIcon.FERRY_TRAIN -> R.drawable.ic_nav_ferry_train
        NavigationIcon.DESTINATION -> R.drawable.ic_nav_destination
    }

    private fun duration(totalSec: Long): String {
        val min = totalSec / 60
        return "%d:%02d".format(min / 60, min % 60)
    }

    private fun oneLine(v: TextView) { v.maxLines = 1; v.ellipsize = TextUtils.TruncateAt.END }
    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
    private fun tinted(res: Int, color: Int): Drawable? = ContextCompat.getDrawable(context, res)?.mutate()?.let {
        DrawableCompat.wrap(it).mutate().also { w -> DrawableCompat.setTint(w, color) }
    }

    /** 270° speed arc (0–200 km/h) with eleven ticks, from the design's 120×120 drawing. */
    private inner class Gauge(context: Context) : View(context) {
        var value = 0f
            set(v) { val c = v.coerceIn(0f, 1f); if (c != field) { field = c; invalidate() } }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
        private val oval = RectF()

        override fun onDraw(canvas: Canvas) {
            val s = minOf(width, height) / 120f
            canvas.save()
            canvas.translate((width - 120 * s) / 2, (height - 120 * s) / 2)
            canvas.scale(s, s)
            oval.set(10f, 10f, 110f, 110f)
            paint.strokeWidth = 8f
            paint.color = p.track
            canvas.drawArc(oval, 135f, 270f, false, paint)
            if (value > 0f) {
                paint.color = p.accent
                canvas.drawArc(oval, 135f, 270f * value, false, paint)
            }
            paint.strokeWidth = 1.5f
            paint.color = p.label3
            for (i in 0..10) {
                val a = Math.toRadians((135 + i * 27).toDouble())
                val r1 = 38f
                val r2 = if (i % 5 == 0) 33f else 35f
                canvas.drawLine(60 + r1 * Math.cos(a).toFloat(), 60 + r1 * Math.sin(a).toFloat(),
                    60 + r2 * Math.cos(a).toFloat(), 60 + r2 * Math.sin(a).toFloat(), paint)
            }
            canvas.restore()
        }
    }

    /** Thin progress bar to the next manoeuvre; hidden when the start distance is unknown. */
    private inner class Bar(context: Context) : View(context) {
        var fraction: Float? = null
            set(v) { field = v; visibility = if (v == null) INVISIBLE else VISIBLE; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val r = height / 2f
            paint.color = p.track
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
            paint.color = p.blue
            canvas.drawRoundRect(0f, 0f, width * (fraction ?: 0f), height.toFloat(), r, r, paint)
        }
    }
}
