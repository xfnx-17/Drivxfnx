package com.andrerinas.openheadunit.lyrics

import com.andrerinas.openheadunit.lyrics.LyricsSource.LRCLIB
import com.andrerinas.openheadunit.lyrics.LyricsSource.LRC_RED
import com.andrerinas.openheadunit.utils.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class LyricsLookupTest {

    private val track = TrackInfo("Song", "Artist", null, 200)
    private val none = LyricsState.NotFound(track)
    private fun synced(s: LyricsSource) = LyricsState.Found(track, listOf(LyricLine(0, "la")), null, s, "1")
    private val plain = LyricsState.Found(track, emptyList(), "la", LRCLIB, "1")

    private val asked = ArrayList<LyricsSource>()
    private var answers: Map<LyricsSource, () -> LyricsState> = emptyMap()
    private fun lookup(vararg order: LyricsSource, lrclib: () -> LyricsState = { none }, red: () -> LyricsState = { none }): LyricsLookup {
        answers = mapOf(LRCLIB to lrclib, LRC_RED to red)
        return LyricsLookup(track, order.toList()) { asked += it; answers.getValue(it)() }
    }

    @Test fun theSettingDecidesWhoIsAskedAndInWhichOrder() {
        assertEquals(listOf(LRCLIB, LRC_RED), LyricsSource.order(Settings.LYRICS_SOURCES_LRCLIB_FIRST, lrcRed = true))
        assertEquals(listOf(LRC_RED, LRCLIB), LyricsSource.order(Settings.LYRICS_SOURCES_LRC_RED_FIRST, lrcRed = true))
        assertEquals(listOf(LRCLIB), LyricsSource.order(Settings.LYRICS_SOURCES_LRCLIB_ONLY, lrcRed = true))
        assertEquals(listOf(LRCLIB), LyricsSource.order(Settings.LYRICS_SOURCES_LRC_RED_FIRST, lrcRed = false))
    }

    @Test fun theSecondIsNotAskedWhenTheFirstHasSyncedLyrics() {
        val l = lookup(LRCLIB, LRC_RED, lrclib = { synced(LRCLIB) })
        assertEquals(synced(LRCLIB), l.run())
        assertEquals(listOf(LRCLIB), asked)
        assertTrue(l.complete)
    }

    @Test fun syncedLyricsOfTheSecondBeatPlainOnesOfTheFirst() {
        assertEquals(synced(LRC_RED), lookup(LRCLIB, LRC_RED, lrclib = { plain }, red = { synced(LRC_RED) }).run())
        assertEquals(plain, lookup(LRC_RED, LRCLIB, lrclib = { plain }).run())
    }

    @Test fun theSecondHelpsOutWhenTheFirstDoesNotAnswer() {
        assertEquals(synced(LRC_RED), lookup(LRCLIB, LRC_RED, lrclib = { throw SocketTimeoutException() }, red = { synced(LRC_RED) }).run())
    }

    @Test fun aRepeatedLookupAsksOnlyWhoHasNotAnswered() {
        val l = lookup(LRCLIB, LRC_RED, lrclib = { throw SocketTimeoutException() })
        assertThrows(SocketTimeoutException::class.java) { l.run() }
        assertFalse(l.complete)
        answers = answers + (LRCLIB to { synced(LRCLIB) })
        assertEquals(synced(LRCLIB), l.run())
        assertEquals(listOf(LRCLIB, LRC_RED, LRCLIB), asked)
    }

    @Test fun lrcRedIsNotAskedAgainAfterItRefused() {
        val l = lookup(LRCLIB, LRC_RED, lrclib = { throw SocketTimeoutException() }, red = { throw LyricsHttpException(429) })
        repeat(3) { assertThrows(SocketTimeoutException::class.java) { l.run() } }
        assertEquals(1, asked.count { it == LRC_RED })
    }

    @Test fun lrcRedIsAskedAgainWhenItWasNeverReached() {
        val l = lookup(LRCLIB, LRC_RED, lrclib = { throw UnknownHostException() }, red = { throw UnknownHostException() })
        repeat(3) { assertThrows(UnknownHostException::class.java) { l.run() } }
        answers = mapOf(LRCLIB to { none }, LRC_RED to { synced(LRC_RED) })
        assertEquals(synced(LRC_RED), l.run())
    }

    @Test fun aLostRequestToLrcRedAloneIsTriedAgain() {
        val l = lookup(LRCLIB, LRC_RED, red = { throw SocketTimeoutException() })
        assertThrows(SocketTimeoutException::class.java) { l.run() }
        answers = answers + (LRC_RED to { synced(LRC_RED) })
        assertEquals(synced(LRC_RED), l.run())
        assertEquals("LRCLIB had answered", listOf(LRCLIB, LRC_RED, LRC_RED), asked)
        asked.clear()
        val silent = lookup(LRCLIB, LRC_RED, red = { throw SocketTimeoutException() })
        assertThrows(SocketTimeoutException::class.java) { silent.run() }
        repeat(3) { assertEquals(none, silent.run()) }
        assertEquals("only once more", 2, asked.count { it == LRC_RED })
        val tooLong = lookup(LRCLIB, LRC_RED, red = { throw IllegalStateException("answer too long") })
        assertEquals(none, tooLong.run())
        assertEquals("plain lyrics are shown at once", plain,
            lookup(LRCLIB, LRC_RED, lrclib = { plain }, red = { throw SocketTimeoutException() }).run())
    }

    /** An error of LRC.RED alone neither hides LRCLIB's answer nor makes it final. */
    @Test fun aResultWithoutLrcRedIsShownButNotKept() {
        val l = lookup(LRCLIB, LRC_RED, red = { throw LyricsHttpException(429) })
        assertEquals(none, l.run())
        assertFalse(l.complete)
    }

    // --- too many requests ---

    @Test fun tooManyRequestsPausesLongerEachTime() {
        val p = RequestPause()
        assertTrue(p.isOver(0))
        p.start(0, null)
        assertFalse(p.isOver(59_999))
        assertTrue(p.isOver(60_000))
        p.start(60_000, null)
        assertFalse(p.isOver(179_999))
        assertTrue(p.isOver(180_000))
        p.answered()
        p.start(200_000, null)
        assertTrue(p.isOver(260_000))
    }

    @Test fun theServiceMayAskForALongerPause() {
        val p = RequestPause()
        p.start(0, 600)
        assertFalse(p.isOver(599_999))
        assertTrue(p.isOver(600_000))
        repeat(20) { p.start(1_000_000, 5) }
        assertFalse(p.isOver(1_000_000 + 3_599_999))
        assertTrue(p.isOver(1_000_000 + 3_600_000))
    }
}
