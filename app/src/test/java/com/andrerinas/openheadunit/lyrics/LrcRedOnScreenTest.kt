package com.andrerinas.openheadunit.lyrics

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.dash.DashTokens
import com.andrerinas.openheadunit.main.dash.NowPlayingCard
import com.andrerinas.openheadunit.main.dash.NowPlayingRepository
import com.andrerinas.openheadunit.utils.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** LRC.RED may be used only where it is named: the credit is on the song card and the strip whenever its lyrics are. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LrcRedOnScreenTest {

    private val activity = Robolectric.buildActivity(Activity::class.java)
        .also { it.get().setTheme(R.style.AppTheme) }.setup().get()
    private val track = TrackInfo("Song", "Artist", null, 200)
    private val line = LyricLine(0, "Tersesak beriring kabut", listOf(
        LyricWord(0, 1_000, 0, 8), LyricWord(1_000, 2_000, 9, 17), LyricWord(2_000, 3_000, 18, 23)))
    private val next = LyricLine(4_000, "the next line")
    private fun found(source: LyricsSource) = LyricsState.Found(track, listOf(line, next), null, source, "1")

    private fun lyrics(state: LyricsState) {
        @Suppress("UNCHECKED_CAST")
        (LyricsRepository::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(LyricsRepository) as MutableStateFlow<LyricsState>).value = state
        settle()
    }

    /** The song stands at [ms], as the lyrics count it. */
    private fun at(ms: Long) = LyricsRepository.onPlayback(ms + App.provide(activity).settings.lyricsOffsetMs, isPlaying = false)
    private fun settle() = repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
    @After fun forget() = LyricsRepository.reset()

    private fun <V : View> show(view: V, w: Int, h: Int): V {
        activity.setContentView(view, FrameLayout.LayoutParams(w, h))
        settle()
        return view
    }

    private fun views(root: View): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    private fun credit(root: View) = views(root).filterIsInstance<TextView>()
        .firstOrNull { it.text.toString() == activity.getString(R.string.lyrics_credit_lrcred) && it.isShown && it.width > 0 }

    private fun assertWhole(credit: TextView?) {
        assertNotNull(credit)
        val text = credit!!.layout
        assertEquals(1, text.lineCount)
        assertEquals(0, text.getEllipsisCount(0))
        assertTrue("cut at the side", text.getLineWidth(0) <= credit.width)
    }

    private fun picture(view: View): IntArray {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap).apply { drawColor(Color.DKGRAY) })
        return IntArray(view.width * view.height).also { bitmap.getPixels(it, 0, view.width, 0, 0, view.width, view.height) }
    }

    private fun card(w: Int, h: Int, m: DashTokens.Metrics): NowPlayingCard {
        val card = show(NowPlayingCard(activity, DashTokens.Day, m) {}, w, h)
        card.setSong(NowPlayingRepository.Song("Song", "Artist", null, null, 200, playing = true, live = true), isConnected = true)
        settle()
        return card
    }

    private fun checkCard(card: NowPlayingCard) {
        at(1_500)
        lyrics(found(LyricsSource.LRC_RED))
        card.tick(); settle()
        assertWhole(credit(card))
        val halfway = picture(card)
        at(2_900); card.tick(); settle()
        assertFalse("the line does not fill up", halfway.contentEquals(picture(card)))
        lyrics(found(LyricsSource.LRCLIB))
        card.tick()
        assertEquals(null, credit(card))
        lyrics(found(LyricsSource.LRC_RED))
        card.tick()
        assertNotEquals(null, credit(card))
        lyrics(LyricsState.NotFound(track))
        card.tick()
        assertEquals(null, credit(card))
    }

    @Test fun wideCard() = checkCard(card(1120, 500, DashTokens.Regular))
    @Test fun smallScreen() = checkCard(card(860, 380, DashTokens.Compact))
    @Test fun halfCard() = checkCard(card(548, 500, DashTokens.Regular))
    @Test @Config(qualifiers = "de") fun halfCardGerman() = checkCard(card(420, 380, DashTokens.Compact))

    @Test fun theCreditGoesWithTheSong() {
        val card = card(1120, 500, DashTokens.Regular)
        lyrics(found(LyricsSource.LRC_RED))
        card.tick(); settle()
        assertNotNull(credit(card))
        card.setSong(NowPlayingRepository.Song("Song", "Artist", null, null, 200, playing = false, live = false), isConnected = false)
        assertEquals(null, credit(card))
    }

    /** The smallest screen, both lines, and a line that needs all the room. */
    @Test @Config(qualifiers = "w1024dp-h600dp-land-mdpi") fun fullStripOnASmallScreen() {
        App.provide(activity).settings.lyricsMode = Settings.LYRICS_MODE_TWO_LINES
        val long = "Dan bila nanti kau tak lagi di sini aku akan tetap menunggu di tempat yang sama seperti dulu"
        for (position in listOf(Settings.LYRICS_POSITION_MEDIA_CARD, Settings.LYRICS_POSITION_TOP_CENTER, Settings.LYRICS_POSITION_BOTTOM_CENTER)) {
            App.provide(activity).settings.lyricsPosition = position
            val strip = show(LyricsStripView(activity) { false }, 1024, 600)
            at(1_500)
            lyrics(LyricsState.Found(track, listOf(LyricLine(0, long, listOf(LyricWord(0, 3_000, 0, long.length))), LyricLine(4_000, long)),
                null, LyricsSource.LRC_RED, "1"))
            val credit = credit(strip)
            assertWhole(credit)
            val at = android.graphics.Rect(0, 0, credit!!.width, credit.height)
            strip.offsetDescendantRectToMyCoords(credit, at)
            assertTrue("$position: $at", at.top >= 0 && at.bottom <= 600 && at.left >= 0 && at.right <= 1024)
            val pill = credit.parent as ViewGroup
            assertTrue("$position: cut by the pill", credit.bottom <= pill.height - pill.paddingBottom)
        }
    }

    @Test fun strip() {
        val strip = show(LyricsStripView(activity) { false }, 1280, 720)
        at(1_500)
        lyrics(found(LyricsSource.LRC_RED))
        assertWhole(credit(strip))
        val halfway = picture(strip)
        at(2_900); settle()
        assertFalse("the line does not fill up", halfway.contentEquals(picture(strip)))
        lyrics(found(LyricsSource.LRCLIB))
        assertEquals(null, credit(strip))
    }
}
