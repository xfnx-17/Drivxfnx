package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayLive
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.lyrics.LrcParser
import com.andrerinas.openheadunit.lyrics.LyricsRepository
import com.andrerinas.openheadunit.lyrics.LyricLine
import com.andrerinas.openheadunit.lyrics.LyricsNetworks
import com.andrerinas.openheadunit.lyrics.LyricsSource
import com.andrerinas.openheadunit.lyrics.LyricsState
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings

/**
 * Now-playing card, without a background of its own (the dashboard puts glass behind it): art, title, artist and controls, the current lyric line
 * with the next line under it, and the progress bar.
 *
 * Wide (the full middle row): art/title/controls on the left, lyrics and progress on the right.
 * Narrow (half the row, beside the map): stacked, so the lyrics keep the full card width.
 *
 * Without a phone it shows the saved last song, paused, with "connect your phone". Art hides
 * itself when the card is too short for it (small screens).
 */
@SuppressLint("ViewConstructor")
class NowPlayingCard(
    context: Context,
    private val p: DashTokens.Palette,
    private val m: DashTokens.Metrics,
    private val onOpen: () -> Unit,
) : FrameLayout(context) {

    private val T = DashTokens.Type
    private val settings: Settings = App.provide(context).settings

    private val art = ImageView(context)
    private val artBox = object : FrameLayout(context) {
        private val round = android.graphics.Path()
        // Android rounds views on the screen only, and [GlassHost.picture] needs the corners too.
        override fun draw(canvas: Canvas) {
            if (canvas.isHardwareAccelerated) return super.draw(canvas)
            val r = dp(18).toFloat()
            round.reset()
            round.addRoundRect(android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), r, r, android.graphics.Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(round)
            super.draw(canvas)
            canvas.restoreToCount(save)
        }
    }
    private val title = TextView(context)
    private val artist = TextView(context)
    private val prevBtn = FrameLayout(context)
    private val playBtn = FrameLayout(context)
    private val nextBtn = FrameLayout(context)
    private val playIcon = ImageView(context)
    private val source = TextView(context)
    /** Names LRC.RED while its lyrics are shown. Beside [source] and never cut: showing it is their condition. */
    private val credit = TextView(context)
    private val sourceRow = LinearLayout(context)
    private val lyricNow = CurrentLyric(context,
        TextView(context).also { DashStyle.text(it, DashTokens.Type.lyric, m.lyric, p.label) },
        maxSp = m.lyric + 4, minSp = 18, maxLines = 3, bright = p.label, dim = p.label3,
        positionMs = { lyricsMs(LyricsRepository.positionMs()) })
    private val lyricNext = TextView(context)
    private val controls = LinearLayout(context)
    private val middle = FrameLayout(context)
    private val times = LinearLayout(context)
    private val content = FrameLayout(context)
    /** Null until the first layout; then whether the stacked (half-width) layout is in use. */
    private var stacked: Boolean? = null
    private val note = TextView(context)
    private val emptyTitle = TextView(context)
    private val emptyBody = TextView(context)
    private val lyricBox = LinearLayout(context)
    private val emptyBox = LinearLayout(context)
    private val scrub = Scrubber(context)
    private val timeNow = TextView(context)
    private val timeLeft = TextView(context)

    private var song: NowPlayingRepository.Song? = null
    private var carPlay = false
    private var shownArt: Bitmap? = null
    private var connected = false

    /** Beside an app window: a tap anywhere but the buttons. Null when the card has the row to itself. */
    var onCardTap: (() -> Unit)? = null
        set(value) {
            field = value
            setOnClickListener(value?.let { tap -> OnClickListener { tap() } })
            isClickable = value != null
        }

    init {
        DashStyle.clipToRounded(this, m.radiusCard)
        DashStyle.touchOnly(this)
        content.setPadding(dp(m.heroPad), dp(m.heroPad), dp(m.heroPad), dp(m.heroPad))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        buildParts()
        arrange(stacked = false)
        render()
    }

    /** Below this width the card stacks (half of the middle row beside the map). */
    private fun stackBelowPx() = dp(720)

    private fun detach(v: View) { (v.parent as? android.view.ViewGroup)?.removeView(v) }

    /** Puts the parts into the wide or the stacked layout. */
    private fun arrange(stacked: Boolean) {
        if (this.stacked == stacked) return
        this.stacked = stacked
        listOf(artBox, title, artist, controls, sourceRow, middle, scrub, times).forEach { detach(it) }
        content.removeAllViews()
        val mp = LinearLayout.LayoutParams.MATCH_PARENT
        val wc = LinearLayout.LayoutParams.WRAP_CONTENT
        title.gravity = if (stacked) Gravity.START else Gravity.CENTER
        artist.gravity = title.gravity
        if (!stacked) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val left = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            left.addView(artBox, LinearLayout.LayoutParams(dp(m.art), dp(m.art)))
            left.addView(title, LinearLayout.LayoutParams(mp, wc).apply { topMargin = dp(if (m === DashTokens.Regular) 24 else 16) })
            left.addView(artist, LinearLayout.LayoutParams(mp, wc).apply { topMargin = dp(2) })
            left.addView(controls, LinearLayout.LayoutParams(wc, wc).apply { topMargin = dp(if (m === DashTokens.Regular) 24 else 16) })
            val right = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            right.addView(sourceRow)
            right.addView(middle, LinearLayout.LayoutParams(mp, 0, 1f))
            right.addView(scrub, LinearLayout.LayoutParams(mp, dp(16)).apply { topMargin = dp(if (m === DashTokens.Regular) 20 else 12) })
            right.addView(times, LinearLayout.LayoutParams(mp, wc).apply { topMargin = dp(4) })
            row.addView(left, LinearLayout.LayoutParams(dp(m.leftW), mp))
            row.addView(right, LinearLayout.LayoutParams(0, mp, 1f).apply { leftMargin = dp(m.colGap) })
            content.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        } else {
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val small = dp(if (m === DashTokens.Regular) 88 else 64)
            head.addView(artBox, LinearLayout.LayoutParams(small, small))
            val names = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            names.addView(sourceRow)
            names.addView(title, LinearLayout.LayoutParams(mp, wc).apply { topMargin = dp(2) })
            names.addView(artist, LinearLayout.LayoutParams(mp, wc))
            head.addView(names, LinearLayout.LayoutParams(0, wc, 1f).apply { leftMargin = dp(16) })
            col.addView(head, LinearLayout.LayoutParams(mp, wc))
            col.addView(middle, LinearLayout.LayoutParams(mp, 0, 1f).apply { topMargin = dp(8); bottomMargin = dp(8) })
            col.addView(scrub, LinearLayout.LayoutParams(mp, dp(16)))
            col.addView(times, LinearLayout.LayoutParams(mp, wc))
            col.addView(controls, LinearLayout.LayoutParams(wc, wc).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
            content.addView(col, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        artBox.visibility = VISIBLE
        requestLayout()
    }

    // ---------------------------------------------------------------- build

    private fun buildParts() {
        artBox.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0); setStroke(dp(1), p.label3) } // seen without a cover
        DashStyle.clipToRounded(artBox, 18)
        art.scaleType = ImageView.ScaleType.CENTER_CROP
        artBox.addView(art, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        artBox.isClickable = true
        artBox.setOnClickListener { onCardTap?.invoke() ?: run { if (connected) onOpen() } }
        DashStyle.touchOnly(artBox)

        DashStyle.text(title, T.title, m.title, p.label)
        oneLine(title)
        DashStyle.text(artist, T.artist, m.artist, p.glassLabel2)
        oneLine(artist)

        controls.orientation = LinearLayout.HORIZONTAL
        controls.gravity = Gravity.CENTER_VERTICAL
        softButton(prevBtn, R.drawable.ic_dash_skip_previous_fill, R.string.dash_prev) { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        softButton(nextBtn, R.drawable.ic_dash_skip_next_fill, R.string.dash_next) { key(KeyEvent.KEYCODE_MEDIA_NEXT) }
        playBtn.background = DashStyle.pill(context, p.accent)
        playBtn.isClickable = true
        playBtn.setOnClickListener { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        DashStyle.focusable(playBtn, p, 999)
        playBtn.addView(playIcon, LayoutParams(dp(m.playIcon), dp(m.playIcon)).apply { gravity = Gravity.CENTER })
        val gap = dp(if (m === DashTokens.Regular) 12 else 8)
        controls.addView(prevBtn, LinearLayout.LayoutParams(dp(m.button), dp(m.button)))
        controls.addView(playBtn, LinearLayout.LayoutParams(dp(m.play), dp(m.play)).apply { leftMargin = gap; rightMargin = gap })
        controls.addView(nextBtn, LinearLayout.LayoutParams(dp(m.button), dp(m.button)))

        DashStyle.text(source, T.captionStrong, 15, p.glassLabel2)
        oneLine(source)
        DashStyle.text(credit, T.captionStrong, 15, p.glassLabel2)
        credit.setText(R.string.lyrics_credit_lrcred)
        credit.paintFlags = credit.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        credit.maxLines = 1
        credit.visibility = GONE
        credit.setOnClickListener { LyricsNetworks.openLrcRed(context) }
        // The knob passes it: About names LRC.RED with the same link.
        credit.isFocusable = false
        sourceRow.addView(source, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        sourceRow.addView(credit, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })

        lyricBox.orientation = LinearLayout.VERTICAL
        lyricBox.gravity = Gravity.CENTER_VERTICAL
        DashStyle.text(lyricNext, T.lyricContext, m.lyricCtx, p.glassLabel2, m.lyricCtxLineHeight)
        oneLine(lyricNext)
        lyricBox.addView(lyricNow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, lyricMaxH()))
        lyricBox.addView(lyricNext, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(m.lyricGap) })

        emptyBox.orientation = LinearLayout.VERTICAL
        emptyBox.gravity = Gravity.CENTER
        DashStyle.text(note, T.body, 40, p.label3)
        note.text = "♪"
        DashStyle.text(emptyTitle, T.lyric, m.lyric, p.label)
        DashStyle.text(emptyBody, T.body, m.body, p.glassLabel2)
        emptyTitle.gravity = Gravity.CENTER; emptyBody.gravity = Gravity.CENTER
        emptyTitle.maxLines = 2; emptyBody.maxLines = 3
        emptyBox.addView(note)
        emptyBox.addView(emptyTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        emptyBox.addView(emptyBody, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        middle.addView(lyricBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_VERTICAL })
        middle.addView(emptyBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER })
        middle.clipChildren = true
        middle.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (b - t != ob - ot) post { fitMiddle(b - t) } }

        times.orientation = LinearLayout.HORIZONTAL
        DashStyle.text(timeNow, T.scrubTime, 15, p.glassLabel2)
        DashStyle.text(timeLeft, T.scrubTime, 15, p.glassLabel2)
        times.addView(timeNow, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        times.addView(timeLeft)
    }

    // ---------------------------------------------------------------- data

    /** [isCarPlay]: the connected phone is an iPhone on CarPlay. */
    fun setSong(s: NowPlayingRepository.Song?, isConnected: Boolean, isCarPlay: Boolean = false) {
        song = s
        connected = isConnected
        carPlay = isCarPlay
        render()
    }

    /** Lyrics line and progress; call a few times a second. */
    fun tick() {
        val s = song
        if (s == null || !s.live) {
            scrub.fraction = 0f
            timeNow.text = format(0)
            timeLeft.text = s?.durationSec?.let { "−" + format(it * 1000L) } ?: ""
            return
        }
        val pos = LyricsRepository.positionMs().coerceAtLeast(0)
        val dur = (s.durationSec ?: 0) * 1000L
        scrub.fraction = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
        timeNow.text = format(pos)
        timeLeft.text = if (dur > 0) "−" + format((dur - pos).coerceAtLeast(0)) else ""
        renderLyrics(pos)
    }

    private fun render() {
        val s = song
        if (s == null) {
            title.setText(R.string.dash_nothing_playing)
            artist.setText(R.string.dash_nothing_playing_sub)
            setArt(null)
            source.text = ""
            showEmpty(null, waitingText())
        } else {
            title.text = s.title
            artist.text = s.artist
            setArt(s.art)
            source.setText(if (s.live) R.string.dash_source_phone else R.string.dash_source_last)
            if (!s.live) showEmpty(null, waitingText())
        }
        // An iPhone may name no song yet; its play button starts one.
        val live = connected && (s?.live == true || carPlay)
        playIcon.setImageDrawable(tinted(if (s?.playing == true) R.drawable.ic_dash_pause_fill else R.drawable.ic_dash_play_arrow_fill, DashTokens.hex(0x000000)))
        playBtn.contentDescription = context.getString(if (s?.playing == true) R.string.dash_pause else R.string.dash_play)
        listOf(prevBtn, playBtn, nextBtn).forEach { it.isEnabled = live; it.alpha = if (live) 1f else 0.4f }
        source.alpha = if (s?.playing == false && s.live) 0.6f else 1f
        tick()
    }

    private fun waitingText() = context.getString(if (carPlay) R.string.dash_carplay_play else R.string.dash_connect_to_play)

    /** The place in the lyrics for a place in the song, moved by the Lyrics timing setting. */
    private fun lyricsMs(songMs: Long) = songMs - settings.lyricsOffsetMs

    private fun renderLyrics(posMs: Long) {
        if (settings.lyricsMode == Settings.LYRICS_MODE_OFF) {
            showEmpty(null, null)
            return
        }
        when (val st = LyricsRepository.state.value) {
            is LyricsState.Found -> if (st.isSynced) {
                val lines = st.lines
                val idx = LrcParser.indexAt(lines, lyricsMs(posMs))
                lyricNow.show(lines.getOrNull(idx)?.takeIf { it.text.isNotBlank() } ?: LyricLine(0, "♪"))
                setIfChanged(lyricNext, lines.getOrNull(idx + 1)?.text.orEmpty())
                credit.visibility = if (st.source == LyricsSource.LRC_RED) VISIBLE else GONE
                lyricBox.visibility = VISIBLE
                emptyBox.visibility = GONE
            } else {
                showEmpty(context.getString(R.string.dash_lyrics_unsynced), null)
            }
            is LyricsState.Loading -> showEmpty(null, context.getString(R.string.dash_lyrics_looking))
            is LyricsState.Instrumental, is LyricsState.NotFound, is LyricsState.NoTitle ->
                showEmpty(context.getString(R.string.dash_no_lyrics), context.getString(R.string.dash_no_lyrics_sub))
            is LyricsState.Failed -> showEmpty(context.getString(R.string.dash_no_lyrics), LyricsRepository.statusWithNetwork(context, st))
            LyricsState.Idle -> showEmpty(null, null)
        }
    }

    /** Three lines of the current lyric at the largest size. */
    private fun lyricMaxH() = sp((m.lyric + 4) * 1.2f * 3) + dp(4)

    /**
     * The current line gets the room the next line leaves (it shrinks to fit); the next line goes
     * first when even that is too little, and the empty-state note hides.
     */
    private fun fitMiddle(h: Int) {
        if (h <= 0) return
        val next = sp(m.lyricCtxLineHeight.toFloat()) + dp(m.lyricGap)
        val showNext = h - next >= sp(m.lyric * 1.2f)
        lyricNext.visibility = if (showNext) VISIBLE else GONE
        val lp = lyricNow.layoutParams as LinearLayout.LayoutParams
        lp.height = minOf(lyricMaxH(), if (showNext) h - next else h)
        lyricNow.layoutParams = lp
        note.visibility = if (h >= sp(40f) + dp(8) + sp(m.lyric * 1.18f) + sp(m.body * 1.35f * 2)) VISIBLE else GONE
    }

    private fun showEmpty(head: String?, body: String?) {
        lyricBox.visibility = GONE
        credit.visibility = GONE
        emptyBox.visibility = VISIBLE
        setIfChanged(emptyTitle, head.orEmpty())
        emptyTitle.visibility = if (head == null) GONE else VISIBLE
        setIfChanged(emptyBody, body.orEmpty())
        emptyBody.visibility = if (body == null) GONE else VISIBLE
    }

    private fun setArt(bmp: Bitmap?) {
        if (bmp === shownArt && art.drawable != null || (bmp == null && shownArt == null && art.drawable != null)) return
        shownArt = bmp
        if (bmp == null) {
            art.setImageDrawable(tinted(R.drawable.ic_dash_music_note, p.label3))
            art.scaleType = ImageView.ScaleType.CENTER
        } else {
            art.setImageBitmap(bmp)
            art.scaleType = ImageView.ScaleType.CENTER_CROP
        }
    }

    // ---------------------------------------------------------------- layout

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Here and not after the layout, so that no frame shows the old arrangement in the new size.
        val w = MeasureSpec.getSize(widthMeasureSpec)
        // Only for a final width: taking the buttons out for a trial one cancels the tap that is on them.
        if (w > 0 && MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) arrange(stacked = w < stackBelowPx())
        // Art is the first thing to give up height on short screens.
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (h > 0 && stacked == false) {
            val inner = h - 2 * dp(m.heroPad)
            val gaps = dp(if (m === DashTokens.Regular) 48 else 32) + dp(2)
            val text = sp(m.title * 1.2f) + sp(m.artist * 1.3f)
            val size = (inner - gaps - text - dp(m.play)).coerceAtMost(dp(m.art))
            val lp = artBox.layoutParams as LinearLayout.LayoutParams
            val show = size >= dp(72)
            artBox.visibility = if (show) VISIBLE else GONE
            if (show && lp.width != size) { lp.width = size; lp.height = size; artBox.layoutParams = lp }
            (title.layoutParams as LinearLayout.LayoutParams).topMargin = if (show) dp(if (m === DashTokens.Regular) 24 else 16) else 0
        }
        if (h > 0 && stacked == true) fitStacked(h)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    /** Stacked (half width) on a short card: see [StackedFit]. */
    private fun fitStacked(h: Int) {
        val artMax = dp(if (m === DashTokens.Regular) 88 else 64)
        val names = sp(15 * 1.4f) + dp(2) + sp(m.title * 1.2f) + sp(m.artist * 1.3f)
        val plan = StackedFit.plan(
            innerPx = h - 2 * dp(m.heroPad),
            artMaxPx = artMax,
            namesPx = names,
            fixedPx = dp(16) + dp(m.play) + dp(8) + dp(16),
            timesPx = sp(15 * 1.4f),
            oneLinePx = sp(18 * 1.25f),
            nextLinePx = sp(m.lyricCtxLineHeight.toFloat()) + dp(m.lyricGap),
        )
        val lp = artBox.layoutParams as LinearLayout.LayoutParams
        artBox.visibility = if (plan.artPx > 0) VISIBLE else GONE
        if (plan.artPx > 0 && lp.width != plan.artPx) { lp.width = plan.artPx; lp.height = plan.artPx; artBox.layoutParams = lp }
        times.visibility = if (plan.showTimes) VISIBLE else GONE
    }

    // ---------------------------------------------------------------- helpers

    private fun key(code: Int) {
        AppLog.i("NowPlayingCard: button $code tapped (connected=$connected, carPlay=$carPlay)")
        if (!connected) return
        if (carPlay) {
            CarPlayLive.tapKey(code)
            return
        }
        val comm = App.provide(context).commManager
        val t = SystemClock.uptimeMillis()
        comm.sendKey(code, true, t, "dashboard")
        comm.sendKey(code, false, t, "dashboard")
    }

    private fun softButton(box: FrameLayout, iconRes: Int, label: Int, onClick: () -> Unit) {
        box.background = DashStyle.pill(context, 0, p.label3)
        box.isClickable = true
        box.contentDescription = context.getString(label)
        box.setOnClickListener { onClick() }
        DashStyle.focusable(box, p, 999)
        box.addView(ImageView(context).apply { setImageDrawable(tinted(iconRes, p.label)) },
            LayoutParams(dp(m.controlIcon), dp(m.controlIcon)).apply { gravity = Gravity.CENTER })
    }

    private fun oneLine(v: TextView) { v.maxLines = 1; v.ellipsize = TextUtils.TruncateAt.END }
    private fun setIfChanged(v: TextView, s: String) { if (v.text.toString() != s) v.text = s }
    private fun format(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
    private fun sp(v: Float) = DashStyle.sp(context, v).toInt()
    private fun tinted(res: Int, color: Int) = DashStyle.tinted(context, res, color)

    /**
     * Pure fit for the stacked card on short screens. Gives way in this order: the album art
     * shrinks to the title block's height, the next lyric line goes (fitMiddle hides it once the
     * room is gone), then the time row. The current lyric line and the controls always stay.
     */
    object StackedFit {
        data class Plan(val artPx: Int, val showTimes: Boolean)

        fun plan(innerPx: Int, artMaxPx: Int, namesPx: Int, fixedPx: Int, timesPx: Int, oneLinePx: Int, nextLinePx: Int): Plan {
            fun lyricRoom(art: Int, times: Boolean) = innerPx - maxOf(art, namesPx) - fixedPx - (if (times) timesPx else 0)
            if (lyricRoom(artMaxPx, true) >= oneLinePx + nextLinePx) return Plan(artMaxPx, true)
            val small = minOf(artMaxPx, namesPx)
            if (lyricRoom(small, true) >= oneLinePx) return Plan(small, true)
            return Plan(small, showTimes = false)
        }
    }

    /** Progress bar: track, accent fill and a white knob. Display only. */
    private inner class Scrubber(context: Context) : View(context) {
        var fraction = 0f
            set(value) { if (field != value) { field = value; invalidate() } }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(canvas: Canvas) {
            val h = dp(6).toFloat()
            val knob = dp(8).toFloat()
            val cy = height / 2f
            val left = knob
            val right = width - knob
            val x = left + (right - left) * fraction
            paint.color = p.track
            DashStyle.drawBar(canvas, left, right, cy, h, paint)
            paint.color = p.accent
            DashStyle.drawBar(canvas, left, x, cy, h, paint)
            paint.color = DashTokens.hex(0xFFFFFF)
            paint.setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), DashTokens.rgba(0, 0, 0, 0.4))
            canvas.drawCircle(x, cy, knob, paint)
            paint.clearShadowLayer()
        }
    }
}
