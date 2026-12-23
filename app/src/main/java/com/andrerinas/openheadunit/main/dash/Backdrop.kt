package com.andrerinas.openheadunit.main.dash

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * Drivxfnx: the one picture behind Home, quick settings and All apps: the colours of the playing
 * song's cover, darkened, or soft spots of colour without one. Made off the main thread, once per
 * song, and shared by every [BackdropView]; let go when the last one leaves the screen for good.
 */
object Backdrop {

    private data class Key(val song: Any?, val hasArt: Boolean, val night: Boolean, val w: Int, val h: Int)

    private val lock = Mutex()
    private var key: Key? = null
    private var made: Bitmap? = null
    private var views = 0

    /** What tells one picture from the next: metadata for the same song comes in several times. */
    fun songKey(s: NowPlayingRepository.Song?): Any? = s?.let { listOf(it.title, it.artist, it.album, it.art != null) }

    /** The picture for [song] at a quarter of a [w] x [h] window: it is only soft colour. */
    suspend fun get(song: NowPlayingRepository.Song?, night: Boolean, w: Int, h: Int): Bitmap? = withContext(Dispatchers.Default) {
        lock.withLock {
            val art = song?.art
            val want = Key(if (art != null) songKey(song) else null, art != null, night, w, h)
            made?.takeIf { key == want } ?: make(art, night, max(1, w / 4), max(1, h / 4))?.also { key = want; made = it }
        }
    }

    private fun make(art: Bitmap?, night: Boolean, w: Int, h: Int): Bitmap? = try {
        val start = SystemClock.elapsedRealtime()
        val grid = BackdropPixels.GRID
        val gw = if (w >= h) grid else max(8, grid * w / h)
        val gh = if (w >= h) max(8, grid * h / w) else grid
        val planes = art?.let { BackdropPixels.fromCover(shrink(it, gw, gh), gw, gh) } ?: BackdropPixels.spots(gw, gh)
        val px = BackdropPixels.finish(planes, night, w, h)
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).also {
            AppLog.i("Dashboard: backdrop ${w}x$h from ${if (art != null) "the cover" else "spots"} in ${SystemClock.elapsedRealtime() - start} ms")
        }
    } catch (e: RuntimeException) {
        AppLog.w("Dashboard: no backdrop: ${e.message}")
        null
    } catch (e: OutOfMemoryError) {
        AppLog.w("Dashboard: no memory for the backdrop")
        null
    }

    /** The middle of [art] in the window's proportions, as [w] x [h] pixels. */
    private fun shrink(art: Bitmap, w: Int, h: Int): IntArray {
        var b = art
        // Halving first: one big step would only look at a few of the pixels.
        while (b.width > 2 * BackdropPixels.GRID && b.height > 2 * BackdropPixels.GRID) b = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
        val scale = max(w / b.width.toFloat(), h / b.height.toFloat())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, centered(b, w, h, scale), Paint(Paint.FILTER_BITMAP_FLAG))
        return IntArray(w * h).also { out.getPixels(it, 0, w, 0, 0, w, h) }
    }

    fun centered(b: Bitmap, w: Int, h: Int, scale: Float) = Matrix().apply {
        setScale(scale, scale)
        postTranslate((w - b.width * scale) / 2f, (h - b.height * scale) / 2f)
    }

    fun enter() { views++ }

    fun leave() {
        if (--views > 0) return
        key = null
        made = null
    }
}

/**
 * Shows [Backdrop] and fades to the next song's. Glass that looks through it is redrawn with it.
 * Works only while its window is on screen, so not under Android Auto.
 */
@SuppressLint("ViewConstructor")
class BackdropView(context: Context, private val night: Boolean) : View(context) {

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var old: Bitmap? = null
    private var now: Bitmap? = null
    private var mix = 1f
    private var fade: ValueAnimator? = null
    private var scope: CoroutineScope? = null
    private var shown = false
    /** The glass over this view. */
    val watchers = LinkedHashSet<View>()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); Backdrop.enter() }

    override fun onDetachedFromWindow() {
        stop()
        old = null
        now = null
        Backdrop.leave()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        shown = visibility == VISIBLE
        if (shown) start() else stop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        stop()
        if (shown) start()
    }

    private fun start() {
        if (scope != null || width < 2 || height < 2) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        s.launch {
            NowPlayingRepository.song.distinctUntilChangedBy(Backdrop::songKey).collectLatest { song ->
                // A new song's cover comes just after its name: don't flash the spots meanwhile.
                if (song?.art == null && now != null) delay(ART_WAIT_MS)
                Backdrop.get(song, night, width, height)?.let(::show)
            }
        }
    }

    private fun stop() {
        scope?.cancel()
        scope = null
        fade?.end()
    }

    private fun show(next: Bitmap) {
        if (next === now) return
        fade?.end()
        old = now
        now = next
        if (old == null || !DashStyle.animationsEnabled(context)) { settle(); return }
        fade = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_MS
            addUpdateListener { mix = it.animatedValue as Float; redraw() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { fade = null; settle() }
            })
            start()
        }
    }

    private fun settle() { mix = 1f; old = null; redraw() }

    private fun redraw() {
        invalidate()
        watchers.forEach { it.invalidate() }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(DashTokens.palette(night).bg)
        old?.let { paint.alpha = 255; draw(canvas, it) }
        now?.let { paint.alpha = (mix * 255).toInt(); draw(canvas, it) }
    }

    private fun draw(canvas: Canvas, b: Bitmap) =
        canvas.drawBitmap(b, Backdrop.centered(b, width, height, max(width / b.width.toFloat(), height / b.height.toFloat())), paint)

    private companion object {
        const val FADE_MS = 600L
        const val ART_WAIT_MS = 1_500L
    }
}
