package com.andrerinas.openheadunit.lyrics

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drivxfnx lyrics strip: a pill over the Android Auto picture with a show/hide button at its
 * right end.
 *
 * - Full-screen but not clickable itself, so touches outside the pill and button fall
 *   through to Android Auto. The pill and button are clickable, so their touches stay here.
 * - The pill has a fixed width (its zone), so the button never moves. When lyrics are
 *   hidden only the button remains, in the same place.
 * - Zones are fractions of the Android Auto picture ([videoBounds]), so they scale.
 * - Text is never ellipsized: see [LyricsTextFit].
 * - A line with word times fills up as it is sung: see [WordFill].
 * - Drag the pill or button to move it anywhere on the picture; the spot is saved
 *   ([Settings.lyricsDrag]) and kept inside the picture. Picking a position in Settings resets it.
 */
@SuppressLint("ViewConstructor")
class LyricsStripView(
    context: Context,
    /** Fills the Android Auto picture's bounds in this view's coordinates; false = use the whole view. */
    private val videoBounds: (Rect) -> Boolean,
) : ViewGroup(context) {

    /** Zone as fractions of the picture: horizontal span, and distance from the top (or bottom). */
    private data class Zone(val left: Float, val right: Float, val y: Float, val fromBottom: Boolean)

    private val settings: Settings = App.provide(context).settings
    private val density = resources.displayMetrics.density
    private val buttonSize = (40 * density).toInt()
    private val inset = (8 * density).toInt()
    private val padH = (14 * density).toInt()
    private val padV = (10 * density).toInt()

    private val currentText = CurrentLine(context).also { lyricText(it, Color.WHITE) }
    private val nextText = lyricText(TextView(context), DIM)
    /** LRC.RED asks to be named wherever its lyrics are shown. No link here: a stray tap would leave Android Auto. */
    private val credit = lyricText(TextView(context), 0xCCFFFFFF.toInt()).apply {
        setText(R.string.lyrics_credit_lrcred)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, CREDIT_SP)
        setPadding(0, (4 * density).toInt(), 0, 0)
    }

    private val pill = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = GradientDrawable().apply {
            setColor(0xD9000000.toInt())
            cornerRadius = 20 * density
        }
        // Clickable so a tap on the lyrics never reaches Android Auto underneath.
        isClickable = true
        // While a status or failure is shown and no network reaches the internet, a tap opens
        // Wi-Fi settings, to join the phone's hotspot.
        setOnClickListener {
            if (showingStatus && LyricsRepository.noInternet(context)) {
                LyricsNetworks.openWifiSettings(context)
            }
        }
        isFocusable = false
        addView(currentText)
        addView(nextText)
        addView(credit)
        visibility = GONE
    }

    private val toggle = ImageButton(context).apply {
        setImageResource(R.drawable.ic_drivxfnx_lyrics)
        contentDescription = context.getString(R.string.lyrics_toggle)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xB3000000.toInt())
        }
        scaleType = android.widget.ImageView.ScaleType.CENTER
        isFocusable = false
        setOnClickListener {
            visibleSetting = !visibleSetting
            settings.lyricsVisible = visibleSetting
            AppLog.i("Lyrics: strip ${if (visibleSetting) "shown" else "hidden"} by button")
            render()
        }
        // Long-press: show what the lyrics lookup is doing (no logcat in a car), and retry a
        // failed or empty lookup.
        setOnLongClickListener {
            val retried = LyricsRepository.retry()
            statusUntil = SystemClock.elapsedRealtime() + STATUS_MS
            AppLog.i("Lyrics: status shown by long-press" + if (retried) ", retrying lookup" else "")
            shownKey = null
            render()
            true
        }
    }

    private val fit = LyricsTextFit(
        bold = Typeface.DEFAULT_BOLD,
        spToPx = { sp -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics) },
    )

    private var mode = Settings.LYRICS_MODE_CURRENT
    private var position = Settings.LYRICS_POSITION_MEDIA_CARD
    private var offsetMs = 0
    private var visibleSetting = true
    /** Dragged spot (pill left, top) as fractions of the picture, or null for the preset zone. */
    private var drag: Pair<Float, Float>? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var startLeft = 0
    private var startTop = 0
    private var dragging = false

    private var scope: CoroutineScope? = null
    private var lastState: LyricsState = LyricsState.Idle
    private var messageUntil = 0L
    private var statusUntil = 0L
    /** The pill shows a status/failure text (not lyrics) right now. */
    private var showingStatus = false
    private var shownKey: String? = null
    private var textWidthPx = 0
    private val videoRect = Rect()

    init {
        addView(pill)
        addView(toggle)
        // Not clickable: empty areas pass touches on to the next view (Android Auto's touch layer).
        isClickable = false
        isFocusable = false
        reloadSettings()
    }

    /** Re-read the lyrics settings (call when returning from the Settings screen). */
    fun reloadSettings() {
        mode = settings.lyricsMode
        position = settings.lyricsPosition
        offsetMs = settings.lyricsOffsetMs
        visibleSetting = settings.lyricsVisible
        drag = parseDrag(settings.lyricsDrag)
        shownKey = null
        requestLayout()
        render()
    }

    /** For Android < 4.4, where the activity sends touches to Android Auto before views see them. */
    fun consumesTouchAt(x: Float, y: Float): Boolean {
        if (visibility != VISIBLE) return false
        return listOf(pill, toggle).any { v ->
            v.visibility == VISIBLE && x >= v.left && x < v.right && y >= v.top && y < v.bottom
        }
    }

    // A touch on the pill or button that moves past the touch slop becomes a drag: the child's
    // tap/long-press is cancelled and the strip follows the finger. Touches elsewhere never get
    // here as a drag, because no child takes their ACTION_DOWN.
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y
                startLeft = pill.left
                startTop = if (pill.visibility == VISIBLE) pill.top else toggle.top - inset
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!dragging &&
                (Math.abs(ev.x - downX) > touchSlop || Math.abs(ev.y - downY) > touchSlop)) {
                dragging = true
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return false
        val pic = picture(width, height)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                drag = toFractions(pic, startLeft + (ev.x - downX).toInt(), startTop + (ev.y - downY).toInt())
                requestLayout()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                drag?.let { (x, y) ->
                    settings.lyricsDrag = "$x,$y"
                    AppLog.i("Lyrics: strip dragged to left=%.3f top=%.3f of the picture".format(x, y))
                }
            }
        }
        return true
    }

    /** Pill top-left in px to clamped fractions of [pic], so the whole pill and button stay on it. */
    private fun toFractions(pic: Rect, left: Int, top: Int): Pair<Float, Float> {
        val maxLeft = (pic.right - pill.measuredWidth).coerceAtLeast(pic.left)
        val maxTop = (pic.bottom - maxOf(pill.measuredHeight, buttonSize + 2 * inset)).coerceAtLeast(pic.top)
        val l = left.coerceIn(pic.left, maxLeft)
        val t = top.coerceIn(pic.top, maxTop)
        return (l - pic.left).toFloat() / pic.width().coerceAtLeast(1) to
            (t - pic.top).toFloat() / pic.height().coerceAtLeast(1)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        s.launch {
            LyricsRepository.state.collect { state ->
                if (state != lastState) onNewState(state)
                lastState = state
                render()
            }
        }
        s.launch {
            while (isActive) {
                delay(TICK_MS)
                render()
            }
        }
    }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        scope = null
        super.onDetachedFromWindow()
    }

    private fun onNewState(state: LyricsState) {
        val showsMessage = state is LyricsState.NotFound || state is LyricsState.Instrumental ||
            state is LyricsState.Failed || state is LyricsState.NoTitle ||
            (state is LyricsState.Found && !state.isSynced)
        messageUntil = if (showsMessage) SystemClock.elapsedRealtime() + MESSAGE_MS else 0L
    }

    /** What the pill should say right now (current, optional next), or null to hide it. */
    private fun content(): Pair<LyricLine, String?>? {
        val now = SystemClock.elapsedRealtime()
        return when (val state = lastState) {
            is LyricsState.Found -> {
                if (!state.isSynced) message(now, R.string.lyrics_plain_only) else syncedContent(state)
            }
            is LyricsState.NotFound -> message(now, R.string.lyrics_no_lyrics)
            is LyricsState.Instrumental -> message(now, R.string.lyrics_instrumental)
            // Failures say why (no internet, clock, TLS...), so the driver can act on it.
            is LyricsState.Failed, is LyricsState.NoTitle ->
                if (now < messageUntil) LyricLine(0, LyricsRepository.statusWithNetwork(context, state)) to null else null
            is LyricsState.Loading, LyricsState.Idle -> null
        }
    }

    private fun lyricsMs() = LyricsRepository.positionMs() - offsetMs

    private fun syncedContent(state: LyricsState.Found): Pair<LyricLine, String?> {
        val pos = lyricsMs()
        val lines = state.lines
        val idx = LrcParser.indexAt(lines, pos)
        val line = lines.getOrNull(idx)?.takeIf { it.text.isNotBlank() } ?: return LyricLine(0, NOTE) to nextOf(lines, idx)

        // Last resort for a line too long even at the minimum size: show its halves in turn.
        val tooLong = textWidthPx > 0 && fit.fit(line.text, textWidthPx, MAX_LINES, START_SP, MIN_SP) == null
        val shown = if (!tooLong) line
            else LyricsTextFit.sungHalf(line, endMs = lines.getOrNull(idx + 1)?.timeMs ?: (line.timeMs + 6_000), posMs = pos)
        return shown to nextOf(lines, idx)
    }

    private fun nextOf(lines: List<LyricLine>, idx: Int): String? =
        if (mode == Settings.LYRICS_MODE_TWO_LINES) lines.drop(idx + 1).firstOrNull { it.text.isNotBlank() }?.text else null

    private fun message(now: Long, res: Int): Pair<LyricLine, String?>? =
        if (now < messageUntil) LyricLine(0, context.getString(res)) to null else null

    private fun render() {
        if (mode == Settings.LYRICS_MODE_OFF) {
            visibility = GONE
            return
        }
        visibility = VISIBLE
        toggle.alpha = if (visibleSetting) 1f else 0.55f

        val statusAsked = SystemClock.elapsedRealtime() < statusUntil
        val c = if (statusAsked) {
            LyricLine(0, LyricsRepository.statusWithNetwork(context, lastState)) to null
        } else if (visibleSetting) content() else null
        showingStatus = statusAsked ||
            (c != null && (lastState is LyricsState.Failed || lastState is LyricsState.NoTitle))
        currentText.fill.show(c?.first)
        val fromLrcRed = !statusAsked && c != null && (lastState as? LyricsState.Found)?.source == LyricsSource.LRC_RED
        val key = c?.let { "${it.first.text}\u0000${it.second}\u0000$textWidthPx\u0000$fromLrcRed" }
        if (key == shownKey) return
        shownKey = key
        if (c == null) {
            pill.visibility = GONE
        } else {
            applyText(currentText, c.first.text, MAX_LINES, START_SP, MIN_SP)
            credit.visibility = if (fromLrcRed) VISIBLE else GONE
            val next = c.second
            if (next.isNullOrBlank()) {
                nextText.visibility = GONE
            } else {
                // The next line is only a preview: two lines at most, its first half if longer.
                val nextShown = if (textWidthPx > 0 && fit.fit(next, textWidthPx, 2, NEXT_START_SP, NEXT_MIN_SP) == null)
                    LyricsTextFit.splitHalves(next).first else next
                applyText(nextText, nextShown, 2, NEXT_START_SP, NEXT_MIN_SP)
                nextText.visibility = VISIBLE
            }
            pill.visibility = VISIBLE
            AppLog.d("Lyrics: showing '${c.first.text}' at ${currentText.textSize / resources.displayMetrics.scaledDensity}sp" +
                (next?.let { " / next '$it'" } ?: ""))
        }
        requestLayout()
    }

    /** Largest size from [startSp] down to [minSp] that fits in [maxLines]; [minSp] otherwise. */
    private fun applyText(view: TextView, text: String, maxLines: Int, startSp: Float, minSp: Float) {
        val sp = if (textWidthPx > 0) fit.fit(text, textWidthPx, maxLines, startSp, minSp) ?: minSp else startSp
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        view.text = text
    }

    private fun zone(): Zone = when (position) {
        Settings.LYRICS_POSITION_TOP_CENTER -> Zone(0.30f, 0.70f, 0.03f, fromBottom = false)
        Settings.LYRICS_POSITION_BOTTOM_CENTER -> Zone(0.30f, 0.70f, 0.04f, fromBottom = true)
        // Inside the Spotify/media card on the left of Android Auto's split screen
        // (card spans ~1%..31% of the width): below its logo row, with a margin each side.
        else -> Zone(0.025f, 0.295f, 0.12f, fromBottom = false)
    }

    private fun picture(w: Int, h: Int): Rect {
        if (!videoBounds(videoRect) || videoRect.isEmpty) videoRect.set(0, 0, w, h)
        return videoRect
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val pic = picture(w, h)
        val z = zone()
        val zoneW = ((z.right - z.left) * pic.width()).toInt()
        // Text column: the pill minus its padding and the button at its right end.
        val newTextWidth = (zoneW - 2 * padH - buttonSize - inset).coerceAtLeast(buttonSize)
        if (newTextWidth != textWidthPx) {
            textWidthPx = newTextWidth
            shownKey = null
            post { render() }
        }
        pill.setPadding(padH, padV, padH + buttonSize + inset, padV)
        pill.measure(MeasureSpec.makeMeasureSpec(zoneW, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.AT_MOST))
        toggle.measure(MeasureSpec.makeMeasureSpec(buttonSize, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(buttonSize, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val pic = picture(r - l, b - t)
        val z = zone()
        var zoneLeft = pic.left + (z.left * pic.width()).toInt()
        var zoneRight = pic.left + (z.right * pic.width()).toInt()
        var anchor = if (z.fromBottom) pic.bottom - (z.y * pic.height()).toInt() else pic.top + (z.y * pic.height()).toInt()
        drag?.let { (fx, fy) ->
            // Dragged: anchored at the top, same width as the preset; re-clamped in case the
            // picture or the pill's height changed since.
            val zoneW = zoneRight - zoneLeft
            val (cx, cy) = toFractions(pic, pic.left + (fx * pic.width()).toInt(), pic.top + (fy * pic.height()).toInt())
            zoneLeft = pic.left + (cx * pic.width()).toInt()
            zoneRight = zoneLeft + zoneW
            val ph = pill.measuredHeight
            val pillTop = pic.top + (cy * pic.height()).toInt()
            pill.layout(zoneLeft, pillTop, zoneRight, pillTop + ph)
            val btnLeft = zoneRight - inset - buttonSize
            toggle.layout(btnLeft, pillTop + inset, btnLeft + buttonSize, pillTop + inset + buttonSize)
            return
        }

        val ph = pill.measuredHeight
        val pillTop = if (z.fromBottom) anchor - ph else anchor
        pill.layout(zoneLeft, pillTop, zoneRight, pillTop + ph)

        // The button sits at the pill's right end, against the anchored edge, so it stays put
        // whether the pill shows one line, three, or nothing.
        val btnLeft = zoneRight - inset - buttonSize
        val btnTop = if (z.fromBottom) anchor - inset - buttonSize else anchor + inset
        toggle.layout(btnLeft, btnTop, btnLeft + buttonSize, btnTop + buttonSize)
    }

    private fun parseDrag(s: String): Pair<Float, Float>? {
        val parts = s.split(',')
        if (parts.size != 2) return null
        val x = parts[0].toFloatOrNull() ?: return null
        val y = parts[1].toFloatOrNull() ?: return null
        return if (x in 0f..1f && y in 0f..1f) x to y else null
    }

    /** The current line. The text view lays it out; [fill] draws it when it has word times. */
    private inner class CurrentLine(context: Context) : AppCompatTextView(context) {
        val fill = WordFill(this, Color.WHITE, DIM) { lyricsMs() }

        override fun onDraw(canvas: Canvas) {
            val text = layout ?: return super.onDraw(canvas)
            canvas.save()
            canvas.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat())
            val filled = fill.draw(canvas, text)
            canvas.restore()
            if (!filled) super.onDraw(canvas)
        }
    }

    private fun lyricText(view: TextView, color: Int) = view.apply {
        setTextColor(color)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER_HORIZONTAL
        // Never ellipsize: LyricsTextFit picks a size (or a half) that fits.
        maxLines = Int.MAX_VALUE
        ellipsize = null
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED
            hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
        }
        setShadowLayer(4f, 0f, 1f, Color.BLACK)
        includeFontPadding = false
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private companion object {
        const val TICK_MS = 100L
        const val MESSAGE_MS = 4_000L
        const val STATUS_MS = 5_000L
        const val NOTE = "♪"
        const val MAX_LINES = 3
        const val START_SP = 30f
        const val MIN_SP = 20f
        const val NEXT_START_SP = 22f
        const val NEXT_MIN_SP = 16f
        const val CREDIT_SP = 14f
        /** What is not sung yet. */
        val DIM = 0x99FFFFFF.toInt()
    }
}
