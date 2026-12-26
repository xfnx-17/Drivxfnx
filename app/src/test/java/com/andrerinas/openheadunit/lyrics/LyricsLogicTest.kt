package com.andrerinas.openheadunit.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsLogicTest {

    // --- LrcParser ---

    @Test fun parsesLinesSortedAndSkipsMetadata() {
        val lines = LrcParser.parse(
            """
            [ar:Feby Putri]
            [00:24.39] Tersesak beriring kabut
            [00:00.89] first
            [01:02.5][00:10.00] twice
            not a lyric line
            """.trimIndent()
        )
        assertEquals(listOf(890L, 10_000L, 24_390L, 62_500L), lines.map { it.timeMs })
        assertEquals(listOf("first", "twice", "Tersesak beriring kabut", "twice"), lines.map { it.text })
    }

    @Test fun keepsEmptyInstrumentalBreakLines() {
        val lines = LrcParser.parse("[00:05.00] sing\n[00:09.00]\n[00:12.000] again")
        // LRC.RED puts a time before every word and after the last one.
        assertEquals(listOf(LyricLine(13_940, "Tahun lalu, berjuta <3")),
            LrcParser.parse("[00:13.94]<00:13.94>Tahun <00:14.55>lalu, <00:15.37>berjuta <00:16.25><3 <00:17.86>"))
        assertEquals(listOf("sing", "", "again"), lines.map { it.text })
        assertEquals(12_000L, lines[2].timeMs)
    }

    @Test fun indexAtFindsCurrentLine() {
        val lines = listOf(LyricLine(1_000, "a"), LyricLine(5_000, "b"), LyricLine(9_000, "c"))
        assertEquals(-1, LrcParser.indexAt(lines, 500))
        assertEquals(0, LrcParser.indexAt(lines, 1_000))
        assertEquals(1, LrcParser.indexAt(lines, 8_999))
        assertEquals(2, LrcParser.indexAt(lines, 600_000))
        assertEquals(-1, LrcParser.indexAt(emptyList(), 1_000))
    }

    // --- LyricsMatchPolicy ---

    private fun c(id: Long, dur: Int?, synced: Boolean = true, plain: Boolean = true, album: String? = null, instrumental: Boolean = false) =
        LyricsCandidate(id, "Usik", "Feby Putri", album, dur, instrumental,
            if (synced) "[00:01.00] x" else null, if (plain) "x" else null)

    @Test fun rejectsWrongLengthVersions() {
        // The 180s and 5s entries are other edits of the 311s song.
        assertEquals(1L, LyricsMatchPolicy.pick(listOf(c(2, 180), c(1, 311), c(3, 5)), 311, null)?.id)
        assertNull(LyricsMatchPolicy.pick(listOf(c(2, 180)), 311, null))
    }

    @Test fun prefersSyncedThenAlbumThenClosestLength() {
        assertEquals(2L, LyricsMatchPolicy.pick(listOf(c(1, 311, synced = false), c(2, 313)), 311, null)?.id)
        assertEquals(2L, LyricsMatchPolicy.pick(listOf(c(1, 311, album = "Usik"), c(2, 312, album = "Riuh")), 311, "riuh")?.id)
        assertEquals(2L, LyricsMatchPolicy.pick(listOf(c(1, 313), c(2, 311)), 311, null)?.id)
    }

    @Test fun unknownLengthAcceptsAnyAndSkipsEmptyEntries() {
        assertEquals(1L, LyricsMatchPolicy.pick(listOf(c(1, 180)), null, null)?.id)
        assertNull(LyricsMatchPolicy.pick(listOf(c(1, 311, synced = false, plain = false)), 311, null))
        assertEquals(1L, LyricsMatchPolicy.pick(listOf(c(1, 311, synced = false, plain = false, instrumental = true)), 311, null)?.id)
    }

    // --- PlaybackClock ---

    @Test fun clockCountsForwardOnlyWhilePlaying() {
        val clock = PlaybackClock()
        clock.update(positionMs = 78_000, playing = true, now = 1_000)
        assertEquals(80_500L, clock.positionMs(now = 3_500))
        clock.setPlaying(false, now = 4_000)      // pause at 81.0s
        assertEquals(81_000L, clock.positionMs(now = 60_000))
        assertFalse(clock.isPlaying)
        clock.setPlaying(true, now = 100_000)     // resume
        assertEquals(82_000L, clock.positionMs(now = 101_000))
        clock.update(positionMs = 83_000, playing = true, now = 101_000) // phone correction wins
        assertEquals(83_000L, clock.positionMs(now = 101_000))
    }

    // --- LyricsTextFit.splitHalves ---

    @Test fun splitsAtSpaceNearestMiddle() {
        assertEquals("Perlahan menghantui" to "ke dalam mimpi", LyricsTextFit.splitHalves("Perlahan menghantui ke dalam mimpi"))
        assertEquals("abc" to "def", LyricsTextFit.splitHalves("abcdef"))
        assertEquals("a" to "b", LyricsTextFit.splitHalves(" a b "))
    }
}
