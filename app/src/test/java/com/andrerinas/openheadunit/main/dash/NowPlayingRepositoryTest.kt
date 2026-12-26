package com.andrerinas.openheadunit.main.dash

import android.content.Context
import android.graphics.Bitmap
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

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

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun aCoverThatCannotBeOpenedLeavesTheOldOne() {
        val png = java.io.ByteArrayOutputStream().also {
            Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val first = art("Three", png)
        assertNotNull(first)
        assertSame(first, art("Three", byteArrayOf(1, 2, 3)))
        assertSame("and the good one is still known", first, art("Three", png))
        assertNull("another song", art("Four", byteArrayOf(1, 2, 3)))
    }
}
