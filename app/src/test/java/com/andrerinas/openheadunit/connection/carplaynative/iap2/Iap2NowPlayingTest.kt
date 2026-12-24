package com.andrerinas.openheadunit.connection.carplaynative.iap2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Iap2NowPlayingTest {
    private val playing = Iap2NowPlaying()

    private fun update(now: Long = 0, item: (Iap2Body.() -> Unit)? = null, playback: (Iap2Body.() -> Unit)? = null) =
        playing.onUpdate(Iap2Csm.build(0x5001) { item?.let { group(0, it) }; playback?.let { group(1, it) } }, now)

    private fun first() = update(1_000, {
        string(1, "Sesi Potret"); u32(4, 243_000); string(6, "Album"); string(12, "e\u0144au"); u8(26, 128)
    }, { u8(0, 1); u32(1, 5_000); string(7, "Music") })

    @Test fun aFullUpdateGivesTheSong() {
        first()
        val song = playing.song(1_000)!!
        assertEquals(listOf("Sesi Potret", "e\u0144au", "Album", 243_000L, true), listOf(song.title, song.artist, song.album, song.durationMs, song.playing))
        assertEquals(5_000, song.positionAt(1_000))
        assertEquals(7_000, song.positionAt(3_000))
    }

    @Test fun playbackBeforeAnyTitleIsNoSongAndIsNotLost() {
        update(0, playback = { u8(0, 1); u32(1, 10_000) })
        assertNull(playing.song(0))
        update(2_000, item = { string(1, "A") })
        assertEquals(12_000, playing.song(2_000)!!.positionAt(2_000))
    }

    @Test fun aPauseWithoutAPositionStaysWhereTheSongIs() {
        first()
        update(11_000, playback = { u8(0, 2) })
        val song = playing.song(20_000)!!
        assertFalse(song.playing)
        assertEquals(15_000, song.positionAt(30_000))
        assertTrue("only the playback changed", song.sameTrack(playing.song(0)))
    }

    @Test fun theNextSongKeepsWhatTheIphoneDidNotRepeat() {
        first()
        playing.onArt(128, byteArrayOf(1))
        update(60_000, item = { string(1, "Next"); u8(26, 129) })
        val song = playing.song(60_000)!!
        assertEquals("Next" to "e\u0144au", song.title to song.artist)
        assertNull("not the old length", song.durationMs)
        assertNull("not the old cover", song.art)
        assertEquals(0, song.positionAt(60_000))
    }

    @Test fun theCoverMayComeBeforeOrAfterItsUpdate() {
        first()
        assertNull(playing.song(0)!!.art)
        playing.onArt(128, byteArrayOf(1))
        assertArrayEquals(byteArrayOf(1), playing.song(0)!!.art)
        playing.onArt(129, byteArrayOf(2))
        assertArrayEquals("still the old song", byteArrayOf(1), playing.song(0)!!.art)
        update(item = { string(1, "Next"); u8(26, 129) })
        assertArrayEquals(byteArrayOf(2), playing.song(0)!!.art)
    }

    @Test fun aMalformedUpdateChangesNothing() {
        first()
        for (bad in listOf(
            Iap2Csm.build(0x5001) { bytes(0, byteArrayOf(0, 9, 0)) },
            Iap2Csm.build(0x5001) { group(0) { string(1, "Bad"); bytes(4, ByteArray(9)) } },
        )) {
            assertTrue(runCatching { playing.onUpdate(bad, 0) }.exceptionOrNull() is Iap2FormatException)
            assertEquals("Sesi Potret", playing.song(0)!!.title)
        }
    }
}
