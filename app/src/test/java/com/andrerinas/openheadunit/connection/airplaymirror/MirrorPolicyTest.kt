package com.andrerinas.openheadunit.connection.airplaymirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorPolicyTest {

    @Test fun onlyBuildsAndUnitsWithTheLibraryHaveIt() {
        assertTrue(MirrorPolicy.available(true, 29, listOf("arm64-v8a", "armeabi-v7a")))
        assertTrue(MirrorPolicy.available(true, 24, listOf("armeabi-v7a")))
        assertFalse(MirrorPolicy.available(false, 29, listOf("arm64-v8a")))
        assertFalse(MirrorPolicy.available(true, 23, listOf("arm64-v8a")))
        assertFalse(MirrorPolicy.available(true, 29, listOf("x86")))
    }

    @Test fun androidAutoAndCarPlayAlwaysWin() {
        fun run(on: Boolean = true, aa: Boolean = false, carPlay: Boolean = false) =
            MirrorPolicy.shouldRun(available = true, enabled = on, androidAutoLive = aa, carPlayActive = carPlay)
        assertTrue(run())
        assertFalse(run(on = false))
        assertFalse(run(aa = true))
        assertFalse(run(carPlay = true))
        assertFalse(MirrorPolicy.shouldRun(available = false, enabled = true, androidAutoLive = false, carPlayActive = false))
    }

    @Test fun volumeFollowsTheIPhone() {
        assertEquals(1f, MirrorPolicy.gain(0f), 0.001f)
        assertEquals(0.1f, MirrorPolicy.gain(-20f), 0.001f)
        assertEquals(0f, MirrorPolicy.gain(-144f), 0f)
        assertEquals(1f, MirrorPolicy.gain(6f), 0.001f)
    }

    @Test fun asksForTheDisplaysShapeUpTo1080p() {
        assertEquals(1024 to 600, MirrorPolicy.askedSize(1024, 600))
        assertEquals(1920 to 1080, MirrorPolicy.askedSize(3840, 2160))
        assertEquals(1920 to 720, MirrorPolicy.askedSize(1920, 720))
        assertEquals(1080 to 1920, MirrorPolicy.askedSize(1440, 2560))
        assertEquals(1280 to 720, MirrorPolicy.askedSize(1281, 721))
    }

    @Test fun parameterSetsEndWhereThePictureStarts() {
        val sets = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 3, 0, 0, 0, 1, 0x68, 9)
        val key = byteArrayOf(0, 0, 0, 1, 0x65, 5, 6, 7)
        assertArrayEquals(sets, MirrorPolicy.parameterSets(sets + key))
        assertArrayEquals(sets, MirrorPolicy.parameterSets(sets))
        assertNull(MirrorPolicy.parameterSets(key))
        assertNull(MirrorPolicy.parameterSets(byteArrayOf(0, 0, 1)))
    }

    @Test fun silenceEndsASession() {
        assertFalse(MirrorPolicy.isSilent(1_000, 1_000 + MirrorPolicy.SILENT_MS))
        assertTrue(MirrorPolicy.isSilent(1_000, 1_001 + MirrorPolicy.SILENT_MS))
    }

    @Test fun soundTypes() {
        assertArrayEquals(byteArrayOf(0xF8.toByte(), 0xE8.toByte(), 0x50, 0), MirrorAudio.config(8, 480))
        assertArrayEquals(byteArrayOf(0x12, 0x10), MirrorAudio.config(4, 1024))
        assertNull(MirrorAudio.config(2, 352))
    }
}
