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
import androidx.core.widget.TextViewCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.lyrics.LrcParser
import com.andrerinas.openheadunit.lyrics.LyricsRepository
import com.andrerinas.openheadunit.lyrics.LyricsState
import com.andrerinas.openheadunit.utils.Settings

/**
 * Now-playing card: album-colour wash, art, title, artist, controls on the left; source label,
 * three lyric lines and the progress bar on the right.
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

    private val wash = ImageView(context)
    private val art = ImageView(context)
    private val artBox = FrameLayout(context)
    private val title = TextView(context)
    private val artist = TextView(context)
    private val prevBtn = FrameLayout(context)
    private val playBtn = FrameLayout(context)
    private val nextBtn = FrameLayout(context)
    private val playIcon = ImageView(context)
    private val source = TextView(context)
    private val lyricPrev = TextView(context)
    private val lyricNow = TextView(context)
    private val lyricNext = TextView(context)
    private val note = TextView(context)
    private val emptyTitle = TextView(context)
    private val emptyBody = TextView(context)
    private val lyricBox = LinearLayout(context)
    private val emptyBox = LinearLayout(context)
    private val scrub = Scrubber(context)
    private val timeNow = TextView(context)
    private val timeLeft = TextView(context)

    private var song: NowPlayingRepository.Song? = null
    private var shownArt: Bitmap? = null
    private var connected = false

    init {
        background = GradientDrawable().apply { cornerRadius = dp(m.radiusCard).toFloat(); setColor(p.heroBase) }
        clipToRounded(this, m.radiusCard)

        // Album colour wash: the art shrunk to a few pixels and stretched back is a cheap blur.
        wash.scaleType = ImageView.ScaleType.CENTER_CROP
        wash.alpha = p.washAlpha
        addView(wash, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(View(context).apply { setBackgroundColor(p.washScrim) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(View(context).apply { setBackgroundColor(DashTokens.rgba(0, 0, 0, 0.24)) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(m.heroPad), dp(m.heroPad), dp(m.heroPad), dp(m.heroPad))
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        row.addView(buildLeft(), LinearLayout.LayoutParams(dp(m.leftW), LinearLayout.LayoutParams.MATCH_PARENT))
        row.addView(buildRight(), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = dp(m.colGap) })
        render()
    }

    // ---------------------------------------------------------------- build

    private fun buildLeft(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        artBox.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(p.grouped) }
        clipToRounded(artBox, 18)
        art.scaleType = ImageView.ScaleType.CENTER_CROP
        artBox.addView(art, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        artBox.isClickable = true
        artBox.setOnClickListener { if (connected) onOpen() }
        addView(artBox, LinearLayout.LayoutParams(dp(m.art), dp(m.art)))

        DashStyle.text(title, T.title, m.title, p.label)
        oneLine(title); title.gravity = Gravity.CENTER
        addView(title, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(if (m === DashTokens.Regular) 24 else 16) })
        DashStyle.text(artist, T.artist, m.artist, p.label2)
        oneLine(artist); artist.gravity = Gravity.CENTER
        addView(artist, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })

        val controls = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        softButton(prevBtn, R.drawable.ic_dash_skip_previous_fill, R.string.dash_prev) { key(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        softButton(nextBtn, R.drawable.ic_dash_skip_next_fill, R.string.dash_next) { key(KeyEvent.KEYCODE_MEDIA_NEXT) }
        playBtn.background = DashStyle.pill(context, p.accent)
        playBtn.isClickable = true
        playBtn.setOnClickListener { key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        playBtn.addView(playIcon, LayoutParams(dp(m.playIcon), dp(m.playIcon)).apply { gravity = Gravity.CENTER })
        val gap = dp(if (m === DashTokens.Regular) 12 else 8)
        controls.addView(prevBtn, LinearLayout.LayoutParams(dp(m.button), dp(m.button)))
        controls.addView(playBtn, LinearLayout.LayoutParams(dp(m.play), dp(m.play)).apply { leftMargin = gap; rightMargin = gap })
        controls.addView(nextBtn, LinearLayout.LayoutParams(dp(m.button), dp(m.button)))
        addView(controls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(if (m === DashTokens.Regular) 24 else 16) })
    }

    private fun buildRight(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        DashStyle.text(source, T.captionStrong, 15, p.label2)
        oneLine(source)
        addView(source)

        lyricBox.orientation = LinearLayout.VERTICAL
        lyricBox.gravity = Gravity.CENTER_VERTICAL
        DashStyle.text(lyricPrev, T.lyricContext, m.lyricCtx, p.label2, m.lyricCtxLineHeight)
        DashStyle.text(lyricNow, T.lyric, m.lyric, p.label)
        DashStyle.text(lyricNext, T.lyricContext, m.lyricCtx, p.label2, m.lyricCtxLineHeight)
        oneLine(lyricPrev); oneLine(lyricNext)
        lyricNow.maxLines = 3
        // Long lines shrink rather than cut: largest size that fits three lines.
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(lyricNow, 16, m.lyric, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        val g = dp(m.lyricGap)
        lyricBox.addView(lyricPrev, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        lyricBox.addView(lyricNow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, lyricMaxH()).apply { topMargin = g; bottomMargin = g })
        lyricBox.addView(lyricNext, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        lyricNow.gravity = Gravity.CENTER_VERTICAL

        emptyBox.orientation = LinearLayout.VERTICAL
        emptyBox.gravity = Gravity.CENTER
        DashStyle.text(note, T.body, 40, p.label3)
        note.text = "♪"
        DashStyle.text(emptyTitle, T.lyric, m.lyric, p.label)
        DashStyle.text(emptyBody, T.body, m.body, p.label2)
        emptyTitle.gravity = Gravity.CENTER; emptyBody.gravity = Gravity.CENTER
        emptyTitle.maxLines = 2; emptyBody.maxLines = 3
        emptyBox.addView(note)
        emptyBox.addView(emptyTitle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        emptyBox.addView(emptyBody, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        val middle = FrameLayout(context)
        middle.addView(lyricBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER_VERTICAL })
        middle.addView(emptyBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.CENTER })
        middle.clipChildren = true
        middle.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (b - t != ob - ot) post { fitMiddle(b - t) } }
        addView(middle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        addView(scrub, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(16)).apply { topMargin = dp(if (m === DashTokens.Regular) 20 else 12) })
        val times = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        DashStyle.text(timeNow, T.scrubTime, 15, p.label2)
        DashStyle.text(timeLeft, T.scrubTime, 15, p.label2)
        times.addView(timeNow, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        times.addView(timeLeft)
        addView(times, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
    }

    // ---------------------------------------------------------------- data

    fun setSong(s: NowPlayingRepository.Song?, isConnected: Boolean) {
        song = s
        connected = isConnected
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
            showEmpty(null, context.getString(R.string.dash_connect_to_play))
        } else {
            title.text = s.title
            artist.text = s.artist
            setArt(s.art)
            source.setText(if (s.live) R.string.dash_source_phone else R.string.dash_source_last)
            if (!s.live) showEmpty(null, context.getString(R.string.dash_connect_to_play))
        }
        val live = s?.live == true && connected
        playIcon.setImageDrawable(tinted(if (s?.playing == true) R.drawable.ic_dash_pause_fill else R.drawable.ic_dash_play_arrow_fill, DashTokens.hex(0x000000)))
        playBtn.contentDescription = context.getString(if (s?.playing == true) R.string.dash_pause else R.string.dash_play)
        listOf(prevBtn, playBtn, nextBtn).forEach { it.isEnabled = live; it.alpha = if (live) 1f else 0.4f }
        source.alpha = if (s?.playing == false && s.live) 0.6f else 1f
        tick()
    }

    private fun renderLyrics(posMs: Long) {
        if (settings.lyricsMode == Settings.LYRICS_MODE_OFF) {
            showEmpty(null, null)
            return
        }
        when (val st = LyricsRepository.state.value) {
            is LyricsState.Found -> if (st.isSynced) {
                val lines = st.lines
                val idx = LrcParser.indexAt(lines, posMs - settings.lyricsOffsetMs)
                fun at(i: Int) = lines.getOrNull(i)?.text.orEmpty()
                setIfChanged(lyricPrev, at(idx - 1))
                setIfChanged(lyricNow, at(idx).ifBlank { "♪" })
                setIfChanged(lyricNext, at(idx + 1))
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

    /** Three lines of the current lyric at full size. */
    private fun lyricMaxH() = sp(m.lyric * 1.18f * 3) + dp(4)

    /**
     * Short screens: the current lyric gets the room the context lines leave (it shrinks to fit),
     * the context lines go first when even that is too little, and the empty-state note hides.
     */
    private fun fitMiddle(h: Int) {
        if (h <= 0) return
        val ctx = sp(m.lyricCtxLineHeight.toFloat())
        val g = dp(m.lyricGap)
        val withCtx = h - 2 * ctx - 2 * g
        val showCtx = withCtx >= sp(m.lyric * 1.18f)
        lyricPrev.visibility = if (showCtx) VISIBLE else GONE
        lyricNext.visibility = if (showCtx) VISIBLE else GONE
        val lp = lyricNow.layoutParams as LinearLayout.LayoutParams
        lp.height = minOf(lyricMaxH(), if (showCtx) withCtx else h)
        lp.topMargin = if (showCtx) g else 0
        lp.bottomMargin = if (showCtx) g else 0
        lyricNow.layoutParams = lp
        note.visibility = if (h >= sp(40f) + dp(8) + sp(m.lyric * 1.18f) + sp(m.body * 1.35f * 2)) VISIBLE else GONE
    }

    private fun showEmpty(head: String?, body: String?) {
        lyricBox.visibility = GONE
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
            wash.setImageDrawable(null)
        } else {
            art.setImageBitmap(bmp)
            art.scaleType = ImageView.ScaleType.CENTER_CROP
            wash.setImageBitmap(Bitmap.createScaledBitmap(bmp, 6, 6, true))
        }
    }

    // ---------------------------------------------------------------- layout

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // Art is the first thing to give up height on short screens.
        val h = MeasureSpec.getSize(heightMeasureSpec)
        if (h > 0) {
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
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    // ---------------------------------------------------------------- helpers

    private fun key(code: Int) {
        if (!connected) return
        val comm = App.provide(context).commManager
        val t = SystemClock.uptimeMillis()
        comm.sendKey(code, true, t, "dashboard")
        comm.sendKey(code, false, t, "dashboard")
    }

    private fun softButton(box: FrameLayout, iconRes: Int, label: Int, onClick: () -> Unit) {
        box.background = DashStyle.pill(context, p.buttonBg, p.buttonBorder, 1f)
        box.isClickable = true
        box.contentDescription = context.getString(label)
        box.setOnClickListener { onClick() }
        box.addView(ImageView(context).apply { setImageDrawable(tinted(iconRes, p.label)) },
            LayoutParams(dp(m.controlIcon), dp(m.controlIcon)).apply { gravity = Gravity.CENTER })
    }

    private fun oneLine(v: TextView) { v.maxLines = 1; v.ellipsize = TextUtils.TruncateAt.END }
    private fun setIfChanged(v: TextView, s: String) { if (v.text.toString() != s) v.text = s }
    private fun format(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }
    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
    private fun sp(v: Float) = DashStyle.sp(context, v).toInt()
    private fun tinted(res: Int, color: Int): Drawable? = ContextCompat.getDrawable(context, res)?.mutate()?.let {
        DrawableCompat.wrap(it).mutate().also { w -> DrawableCompat.setTint(w, color) }
    }

    private fun clipToRounded(v: View, radiusDp: Int) {
        val r = dp(radiusDp).toFloat()
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        v.clipToOutline = true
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
            canvas.drawRoundRect(left, cy - h / 2, right, cy + h / 2, h / 2, h / 2, paint)
            paint.color = p.accent
            canvas.drawRoundRect(left, cy - h / 2, x, cy + h / 2, h / 2, h / 2, paint)
            paint.color = DashTokens.hex(0xFFFFFF)
            paint.setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), DashTokens.rgba(0, 0, 0, 0.4))
            canvas.drawCircle(x, cy, knob, paint)
            paint.clearShadowLayer()
        }
    }
}
