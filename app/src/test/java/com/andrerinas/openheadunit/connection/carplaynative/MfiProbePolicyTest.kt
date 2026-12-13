package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.connection.carplaynative.MfiProbePolicy.Answer
import com.andrerinas.openheadunit.connection.carplaynative.MfiProbePolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MfiProbePolicyTest {

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    @Test fun appleSignatureIsRecognised() {
        assertTrue(MfiProbePolicy.looksApple(bytes(0x05, 0x01, 0x02, 0x00)))
        assertTrue(MfiProbePolicy.looksApple(bytes(0x07, 0x01, 0x03, 0x00)))
        assertFalse(MfiProbePolicy.looksApple(bytes(0xff, 0xff, 0xff, 0xff)))
        assertFalse(MfiProbePolicy.looksApple(bytes(0x05)))
    }

    @Test fun verdicts() {
        assertEquals(Verdict.NO_BUSES, MfiProbePolicy.verdict(0, emptyList()))
        assertEquals(Verdict.APPLE_CHIP, MfiProbePolicy.verdict(1, listOf(
            Answer("/dev/i2c-0", 0x10, null, 6), Answer("/dev/i2c-0", 0x11, bytes(0x07, 1, 3, 0), 0))))
        assertEquals(Verdict.UNKNOWN_DEVICE, MfiProbePolicy.verdict(1, listOf(
            Answer("/dev/i2c-0", 0x10, bytes(0x12, 0x34, 0x56), 0))))
        assertEquals(Verdict.NO_ACCESS, MfiProbePolicy.verdict(2, listOf(
            Answer("/dev/i2c-0", 0x10, null, 13), Answer("/dev/i2c-1", 0x10, null, 1))))
        assertEquals(Verdict.NO_CHIP, MfiProbePolicy.verdict(1, listOf(
            Answer("/dev/i2c-0", 0x10, null, 6), Answer("/dev/i2c-0", 0x11, null, 121))))
    }

    @Test fun describeNamesTheError() {
        assertTrue(MfiProbePolicy.describe(Answer("/dev/i2c-0", 0x10, null, 6)).contains("ENXIO"))
        assertTrue(MfiProbePolicy.describe(Answer("/dev/i2c-0", 0x11, bytes(0x07, 1, 3), 0)).contains("Apple MFi"))
    }
}
