package com.andrerinas.openheadunit.utils

import com.andrerinas.openheadunit.decoder.audio.MixerDuckingEnvelope
import com.andrerinas.openheadunit.decoder.audio.MixerSoftClipper
import com.andrerinas.openheadunit.main.dash.BackdropPixels
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.Random

/**
 * Rust and Kotlin give the same result, bit for bit. Runs only with `-PrustParity --tests '*RustParityTest'`, which
 * builds the library for this computer; everywhere else the tests use Kotlin's sums, as a unit without the library does.
 */
class RustParityTest {
    private val random = Random(20261226)

    @Before fun theLibraryIsThere() {
        assumeTrue("needs -PrustParity", System.getProperty("rustParity") != null)
        assertTrue("the library does not load", RustCore.ready)
    }

    @Test fun picture() {
        for ((w, h, outW, outH) in listOf(listOf(64, 36, 160, 90), listOf(64, 37, 128, 75), listOf(38, 64, 75, 128),
            listOf(1, 1, 5, 3), listOf(8, 64, 1, 1), listOf(64, 36, 3, 2))) for (radius in listOf(1, 2, 9)) {
            val p = BackdropPixels.Planes(w, h)
            for (c in p.c) for (i in c.indices) c[i] = random.nextFloat() * 255f
            assertArrayEquals("$w x $h to $outW x $outH, $radius", BackdropPixels.enlarge(p, outW, outH, radius),
                RustCore.enlarge(p.c, w, h, outW, outH, radius))
        }
    }

    /** Many blocks one after another, with prompts and second channels coming and going in the middle of the fades. */
    @Test fun sound() {
        for (duck in listOf(false, true)) {
            val kotlin = MixerDuckingEnvelope() to MixerSoftClipper()
            val rust = MixerDuckingEnvelope() to MixerSoftClipper()
            repeat(3_000) { block ->
                if (random.nextInt(9) == 0) { val on = random.nextBoolean(); kotlin.first.setSpeechActive(on); rust.first.setSpeechActive(on) }
                if (random.nextInt(9) == 0) { val on = random.nextBoolean(); kotlin.second.setEnabled(on); rust.second.setEnabled(on) }
                // Now and then far too loud, up to where the sum of two Ints runs over.
                val loudest = listOf(20_000, 100_000, Int.MAX_VALUE)[random.nextInt(3)]
                val mix = IntArray(960) { random.nextInt(loudest) - loudest / 2 }
                val music = if (duck) IntArray(960) { random.nextInt(loudest) - loudest / 2 } else null
                val fades = FloatArray(8)
                rust.first.save(fades, 0); rust.second.save(fades, 4)
                val out = ShortArray(960)
                assertTrue(RustCore.finishMix(mix, music, fades, out))
                rust.first.load(fades, 0); rust.second.load(fades, 4)
                var gain = 1f
                val expected = ShortArray(960) { i ->
                    if (i % 2 == 0) { if (duck) gain = kotlin.first.nextGain(); kotlin.second.advance() }
                    kotlin.second.process(mix[i] + if (music != null) (music[i] * gain).toInt() else 0)
                }
                assertArrayEquals("ducking $duck, block $block", expected, out)
            }
        }
    }

    @Test fun soundAddedToTheMix() {
        for (gain in listOf(1f, 0.4f, 1.5f, 1e9f, 0f)) {
            val before = IntArray(960) { random.nextInt() }
            val sound = ShortArray(960) { random.nextInt().toShort() }
            val mix = before.copyOf()
            assertTrue(RustCore.mixIn(mix, sound, gain))
            assertArrayEquals("gain $gain", IntArray(960) { before[it] + (sound[it] * gain).toInt() }, mix)
        }
    }

    @Test fun soundThatDoesNotFitIsRefusedAndChangesNothing() {
        val mix = IntArray(8) { it }
        val fades = FloatArray(8) { 1f }
        val out = ShortArray(8)
        assertFalse(RustCore.mixIn(mix, ShortArray(7), 1f))
        assertFalse(RustCore.finishMix(mix, IntArray(7), fades, out))
        assertFalse(RustCore.finishMix(mix, null, FloatArray(7), out))
        assertFalse(RustCore.finishMix(mix, null, fades, ShortArray(7)))
        assertArrayEquals(IntArray(8) { it }, mix)
        assertTrue(fades.all { it == 1f } && out.all { it == 0.toShort() })
    }

    @Test fun aPictureThatDoesNotFitIsRefused() {
        val c = Array(3) { FloatArray(4) }
        assertNull(RustCore.enlarge(c, 3, 2, 4, 4, 1))
        assertNull(RustCore.enlarge(c, 0, 0, 4, 4, 1))
        assertNull(RustCore.enlarge(c, -2, -2, 4, 4, 1))
        assertNull(RustCore.enlarge(c, 2, 2, 0, 4, 1))
        assertNull(RustCore.enlarge(c, 2, 2, 4, 4, -1))
    }
}
