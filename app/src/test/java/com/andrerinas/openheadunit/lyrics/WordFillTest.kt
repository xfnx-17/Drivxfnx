package com.andrerinas.openheadunit.lyrics

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WordFillTest {

    private val line = LyricLine(1_000, "Hello you.", listOf(LyricWord(1_000, 2_000, 0, 5), LyricWord(3_000, 3_500, 6, 9)))

    @Test fun aWordFillsWhileItIsSungAndWaitsForTheNext() {
        assertEquals(0f, line.sungAt(500), 0.01f)
        assertEquals(2.5f, line.sungAt(1_500), 0.01f)
        assertEquals(5f, line.sungAt(2_900), 0.01f)
        assertEquals(7.5f, line.sungAt(3_250), 0.01f)
    }

    @Test fun theFullStopFillsWithTheLastWord() {
        assertEquals(10f, line.sungAt(3_500), 0.01f)
    }

    @Test fun aLineWithoutWordTimesIsSungAtOnce() {
        assertEquals(4f, LyricLine(9_000, "la la".take(4)).sungAt(0), 0.01f)
    }

    /** The left and the right half of a picture of [text] with [sung] of its letters sung: which are bright? */
    private fun brightHalves(text: String, sung: Long): Pair<Boolean, Boolean> {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = 40f }
        val w = Math.ceil(Layout.getDesiredWidth(text, paint).toDouble()).toInt()
        @Suppress("DEPRECATION")
        val layout = StaticLayout(text, paint, w, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
        val fill = WordFill(View(RuntimeEnvironment.getApplication()), Color.WHITE, Color.BLUE) { sung }
        fill.show(LyricLine(0, text, listOf(LyricWord(0, text.length.toLong(), 0, text.length))))
        val picture = Bitmap.createBitmap(w, layout.height, Bitmap.Config.ARGB_8888)
        assertTrue(fill.draw(Canvas(picture), layout))
        fun bright(from: Int, to: Int) = (from until to).any { x -> (0 until picture.height).any { y -> Color.red(picture.getPixel(x, y)) > 200 } }
        return bright(0, w * 4 / 10) to bright(w * 6 / 10, w)
    }

    @Test fun aSmallStepBackDoesNotDimTheWordsAgainButASeekDoes() {
        val text = "mmmmmmmmmm"
        val paint = TextPaint().apply { textSize = 40f }
        @Suppress("DEPRECATION")
        val layout = StaticLayout(text, paint, 1_000, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)
        var at = 0L
        val fill = WordFill(View(RuntimeEnvironment.getApplication()), Color.WHITE, Color.BLUE) { at }
        fill.show(LyricLine(0, text, listOf(LyricWord(0, 10_000, 0, 10))))
        fun brightUntil(ms: Long): Int {
            at = ms
            val picture = Bitmap.createBitmap(1_000, layout.height, Bitmap.Config.ARGB_8888)
            fill.draw(Canvas(picture), layout)
            return (999 downTo 0).firstOrNull { x -> (0 until picture.height).any { y -> Color.red(picture.getPixel(x, y)) > 200 } } ?: -1
        }
        val before = brightUntil(5_900)
        assertEquals("the phone says 5", before, brightUntil(5_000))
        assertTrue("and it goes on", brightUntil(6_500) > before)
        assertTrue("a seek", brightUntil(2_000) < before)
    }

    @Test fun leftToRightFillsFromTheLeft() {
        assertEquals(false to false, brightHalves("mmmmmmmmmm", 0))
        assertEquals(true to false, brightHalves("mmmmmmmmmm", 5))
        assertEquals(true to true, brightHalves("mmmmmmmmmm", 10))
    }

    @Test fun rightToLeftFillsFromTheRight() {
        val text = "\u05E9".repeat(10)
        assertEquals(false to true, brightHalves(text, 5))
        assertEquals(true to true, brightHalves(text, 10))
    }

    @Test fun aLineWithoutWordTimesIsDrawnByTheView() {
        val fill = WordFill(View(RuntimeEnvironment.getApplication()), Color.WHITE, Color.BLUE) { 0 }
        fill.show(LyricLine(0, "la"))
        @Suppress("DEPRECATION")
        assertFalse(fill.draw(Canvas(), StaticLayout("la", TextPaint(), 100, Layout.Alignment.ALIGN_NORMAL, 1f, 0f, false)))
    }

    // --- a line too long for the strip ---

    @Test fun eachHalfKeepsTheTimesOfItsWords() {
        val long = LyricLine(0, "one two three", listOf(
            LyricWord(0, 1_000, 0, 3), LyricWord(1_000, 2_000, 4, 7), LyricWord(5_000, 6_000, 8, 13)))
        val first = LyricsTextFit.sungHalf(long, endMs = 8_000, posMs = 4_900)
        assertEquals("one two", first.text)
        assertEquals(listOf(0 to 3, 4 to 7), first.words.map { it.from to it.to })
        val second = LyricsTextFit.sungHalf(long, endMs = 8_000, posMs = 5_000)
        assertEquals("three", second.text)
        assertEquals(listOf(LyricWord(5_000, 6_000, 0, 5)), second.words)
    }

    @Test fun halvesWithoutWordTimesChangeHalfway() {
        val long = LyricLine(2_000, "one two three")
        assertEquals("one two", LyricsTextFit.sungHalf(long, endMs = 6_000, posMs = 3_999).text)
        assertEquals("three", LyricsTextFit.sungHalf(long, endMs = 6_000, posMs = 4_000).text)
    }
}
