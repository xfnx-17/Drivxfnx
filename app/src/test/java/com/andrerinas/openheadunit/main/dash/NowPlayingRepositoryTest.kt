package com.andrerinas.openheadunit.main.dash

import android.content.Context
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NowPlayingRepositoryTest {

    private val context = RuntimeEnvironment.getApplication() as Context
    private fun art(title: String, bytes: ByteArray?) =
        NowPlayingRepository.run { onMetadata(context, title, "Artist", null, bytes, null); song.value?.art }

    @Test fun theSameCoverIsOpenedOnlyOnce() {
        val first = art("One", byteArrayOf(1, 2, 3))
        assertNotNull(first)
        assertSame("again with the same cover", first, art("One", byteArrayOf(1, 2, 3)))
        assertSame("again without one", first, art("One", null))
        assertNotSame("a new cover", first, art("One", byteArrayOf(4, 5, 6)))
        assertNull("another song without one", art("Two", null))
        assertNotNull("its cover comes later", art("Two", byteArrayOf(4, 5, 6)))
    }
}
