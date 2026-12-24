package com.andrerinas.openheadunit.connection.carplaynative.iap2

import org.junit.Assert.assertEquals
import org.junit.Test

class Iap2SongFeedTest {

    private val songs = ArrayList<CarPlaySong?>()
    private val feed = Iap2SongFeed(Iap2Link(), { 0L }) { songs += it }

    private fun update(title: String) = Iap2Csm.build(Iap2Messages.NOW_PLAYING_UPDATE) {
        group(0) { string(1, title); string(12, "Artist") }
        group(1) { u8(0, 1) }
    }

    @Test fun `each update is published, and one that cannot be read is skipped`() {
        feed.onUpdate(update("First"))
        feed.onUpdate(Iap2Csm.build(Iap2Messages.NOW_PLAYING_UPDATE) { bytes(0, byteArrayOf(0, 9, 0)) })
        feed.onUpdate(update("Second"))
        assertEquals(listOf("First", "Second"), songs.map { it?.title })
        assertEquals(true, songs.last()?.playing)
    }
}
