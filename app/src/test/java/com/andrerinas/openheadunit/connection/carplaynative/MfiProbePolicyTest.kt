package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.connection.carplaynative.MfiProbePolicy.Answer
import com.andrerinas.openheadunit.connection.carplaynative.MfiProbePolicy.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MfiProbePolicyTest {

    private fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }

    /** EACCES 13, EPERM 1 (OsConstants is not available on the JVM). */
    private val access: (Int) -> Boolean = { it == 13 || it == 1 }
    private fun verdict(buses: Int, vararg a: Answer) = MfiProbePolicy.verdict(buses, a.toList(), access)

    @Test fun appleSignatureIsRecognised() {
        assertTrue(MfiProbePolicy.looksApple(bytes(0x05, 0x01, 0x02, 0x00)))
        assertTrue(MfiProbePolicy.looksApple(bytes(0x07, 0x01, 0x03, 0x00)))
        assertFalse(MfiProbePolicy.looksApple(bytes(0xff, 0xff, 0xff, 0xff)))
        assertFalse(MfiProbePolicy.looksApple(bytes(0x05)))
    }

    @Test fun verdicts() {
        assertEquals(Verdict.NO_BUSES, verdict(0))
        assertEquals(Verdict.APPLE_CHIP, verdict(1,
            Answer("/dev/i2c-0", 0x10, null, 6), Answer("/dev/i2c-0", 0x11, bytes(0x07, 1, 3, 0), 0)))
        assertEquals(Verdict.UNKNOWN_DEVICE, verdict(1, Answer("/dev/i2c-0", 0x10, bytes(0x12, 0x34, 0x56), 0)))
        assertEquals(Verdict.NO_CHIP, verdict(1, Answer("/dev/i2c-0", 0x10, null, 6), Answer("/dev/i2c-0", 0x11, null, 121)))
    }

    @Test fun anyBusThatCannotBeOpenedMeansNoAccessNotNoChip() {
        assertEquals(Verdict.NO_ACCESS, verdict(2,
            Answer("/dev/i2c-0", 0x10, null, 6), Answer("/dev/i2c-1", 0x10, null, 13)))
    }

    @Test fun aDriverOwnedAddressIsNotReadAndReportedAsOwned() {
        val owned = Answer("/dev/i2c-1", 0x11, null, 0, owner = "mfi_cp")
        assertEquals(Verdict.OWNED_BY_DRIVER, verdict(2, Answer("/dev/i2c-0", 0x10, null, 6), owned))
        assertTrue(MfiProbePolicy.describe(owned, errnoName = { "" }).contains("owned by kernel driver 'mfi_cp'"))
    }

    @Test fun describeShowsTheBytes() {
        assertTrue(MfiProbePolicy.describe(Answer("/dev/i2c-0", 0x11, bytes(0x07, 1, 3), 0), errnoName = { "" }).contains("Apple MFi"))
        assertTrue(MfiProbePolicy.describe(Answer("/dev/i2c-0", 0x10, null, 6), errnoName = { "ENXIO" }).contains("errno 6"))
    }

    @Test fun whenDriverOwnershipCannotBeSeenNothingIsReadAndItIsReportedAsOwned() {
        val unknown = Answer("/dev/i2c-0", 0x10, null, 0, owner = MfiProbePolicy.OWNER_UNKNOWN)
        assertEquals(Verdict.OWNERSHIP_HIDDEN, verdict(1, unknown))
        assertTrue(MfiProbePolicy.describe(unknown, errnoName = { "" }).contains("not read"))
    }

    @Test fun accessCountsAreByBus() {
        val answers = listOf(
            Answer("/dev/i2c-0", 0x10, null, 13), Answer("/dev/i2c-0", 0x11, null, 13),
            Answer("/dev/i2c-1", 0x10, null, 6), Answer("/dev/i2c-1", 0x11, null, 6))
        assertEquals(1 to 2, MfiProbePolicy.accessCounts(answers, access))
    }

    @Test fun ownershipFailsClosedPerDevice() {
        val devices = setOf("1-0010", "1-0011")
        // No kernel device there: safe to read.
        assertEquals(null, MfiProbePolicy.ownerOf("0-0010", devices) { emptySet() })
        // Listed and its folder can't be read: not read.
        assertEquals(MfiProbePolicy.OWNER_UNKNOWN, MfiProbePolicy.ownerOf("1-0010", devices) { null })
        // A driver is bound: not read.
        assertTrue(MfiProbePolicy.ownerOf("1-0011", devices) { setOf("driver", "name") }!!.startsWith("bound"))
        // Listed, readable, no driver: safe to read.
        assertEquals(null, MfiProbePolicy.ownerOf("1-0011", devices) { setOf("name", "uevent") })
    }
}
