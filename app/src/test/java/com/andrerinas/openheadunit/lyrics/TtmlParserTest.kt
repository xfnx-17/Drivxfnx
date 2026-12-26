package com.andrerinas.openheadunit.lyrics

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class TtmlParserTest {

    private fun ttml(body: String, head: String = "") = """<?xml version="1.0" encoding="UTF-8"?>
        <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:lrc="http://lrc.red/lyric-ttml-internal" lrc:timing="Word">
        <head><metadata>$head</metadata></head><body><div lrc:songPart="Verse">$body</div></body></tt>"""

    @Test fun syllablesOfOneWordStandTogetherAndWordsKeepTheirTimes() {
        val line = TtmlParser.parse(ttml(
            """<p begin="24.39" end="27.1"><span begin="24.39" end="24.8">Ter</span><span begin="24.8" end="25.2">sesak</span> <span begin="25.3" end="26">kabut</span></p>"""
        )).single()
        assertEquals("Tersesak kabut", line.text)
        assertEquals(24_390L, line.timeMs)
        assertEquals(listOf(
            LyricWord(24_390, 24_800, 0, 3), LyricWord(24_800, 25_200, 3, 8), LyricWord(25_300, 26_000, 9, 14)), line.words)
    }

    @Test fun aSpaceInsideTheSpanAlsoEndsTheWord() {
        val line = TtmlParser.parse(ttml("""<p begin="1s" end="3s"><span begin="1s" end="2s">Hello </span><span begin="2s" end="3s">you</span>.</p>""")).single()
        assertEquals("Hello you.", line.text)
        assertEquals(listOf(0 to 5, 6 to 9), line.words.map { it.from to it.to })
    }

    @Test fun backgroundVocalsAndTranslationsAreLeftOut() {
        val lines = TtmlParser.parse(ttml(
            """<p begin="1" end="4"><span begin="1" end="2">I know</span> <span ttm:role="x-bg" begin="2" end="3"><span begin="2" end="3">(ooh)</span></span></p>
               <p begin="5" end="6"><span ttm:role="x-bg"><span begin="5" end="6">(aah)</span></span></p>""",
            head = """<translations><translation><text for="L1">Aku tahu</text></translation></translations>"""))
        assertEquals(listOf("I know", "(aah)"), lines.map { it.text })
    }

    @Test fun linesWithoutWordTimesHaveNoWords() {
        val lines = TtmlParser.parse(ttml("""<p begin="0:09.5" end="0:12">second &amp; last</p><p begin="1000ms" end="4s">Don&#39;t stop</p>"""))
        assertEquals(listOf("Don't stop", "second & last"), lines.map { it.text })
        assertEquals(listOf(1_000L, 9_500L), lines.map { it.timeMs })
        assertTrue(lines.all { it.words.isEmpty() })
    }

    @Test fun aLineInTwoWritingDirectionsHasNoWordTimes() {
        fun words(text: String) = TtmlParser.parse(ttml("""<p begin="1" end="4"><span begin="1" end="2">$text</span></p>""")).single().words.size
        assertEquals(0, words("\u05E9\u05DC\u05D5\u05DD my love"))
        assertEquals(1, words("\u05E9\u05DC\u05D5\u05DD!"))
        assertEquals(1, words("my love, 2 of us!"))
    }

    @Test fun aLineWithoutItsOwnTimeStartsWithItsFirstWord() {
        assertEquals(7_000L, TtmlParser.parse(ttml("""<p><span begin="7" end="8">Go</span></p>""")).single().timeMs)
    }

    @Test fun aSongWithoutTimesHasNoLines() {
        assertEquals(emptyList<LyricLine>(), TtmlParser.parse(ttml("<p>No times here</p><p> </p>")))
    }

    @Test fun brokenTextIsRefused() {
        assertThrows(Exception::class.java) { TtmlParser.parse("<html>Too busy") }
        assertThrows(Exception::class.java) { TtmlParser.parse(ttml("""<p begin="1"><span>Open</p>""")) }
        assertThrows(Exception::class.java) { TtmlParser.parse("<!DOCTYPE tt [<!ENTITY a \"aaaa\">]>" + ttml("""<p begin="1">&a;</p>""").substringAfter("?>")) }
        assertThrows(Exception::class.java) { TtmlParser.parse("<other/>") }
        assertThrows(Exception::class.java) { TtmlParser.parse(ttml("""<p begin="1">half</p><p begin="2">a""").substringBefore("</div>")) }
    }

    @Test fun deepNestingDoesNotCrash() {
        val deep = 20_000
        assertEquals("x", TtmlParser.parse(ttml("""<p begin="1">""" + "<span>".repeat(deep) + "x" + "</span>".repeat(deep) + "</p>")).single().text)
    }

    @Test fun times() {
        assertEquals(3_723_004L, TtmlParser.timeMs("1:02:03.004"))
        assertEquals(62_345L, TtmlParser.timeMs("62.345s"))
        assertEquals(90_000L, TtmlParser.timeMs("1.5m"))
        assertNull(TtmlParser.timeMs(null))
        assertNull(TtmlParser.timeMs(""))
        assertNull(TtmlParser.timeMs("-5"))
        assertNull(TtmlParser.timeMs("soon"))
    }
}
