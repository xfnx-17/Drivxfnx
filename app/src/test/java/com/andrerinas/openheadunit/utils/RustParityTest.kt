package com.andrerinas.openheadunit.utils

import com.andrerinas.openheadunit.main.dash.BackdropPixels
import org.junit.Assert.assertArrayEquals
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

    @Test fun aPictureThatDoesNotFitIsRefused() {
        val c = Array(3) { FloatArray(4) }
        assertNull(RustCore.enlarge(c, 3, 2, 4, 4, 1))
        assertNull(RustCore.enlarge(c, 0, 0, 4, 4, 1))
        assertNull(RustCore.enlarge(c, -2, -2, 4, 4, 1))
        assertNull(RustCore.enlarge(c, 2, 2, 0, 4, 1))
        assertNull(RustCore.enlarge(c, 2, 2, 4, 4, -1))
    }
}
