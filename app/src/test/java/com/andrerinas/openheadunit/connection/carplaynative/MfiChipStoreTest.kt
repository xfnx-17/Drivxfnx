package com.andrerinas.openheadunit.connection.carplaynative

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class MfiChipStoreTest {

    private class FakeSigner : CarPlaySigner {
        override fun protocolMajor() = 3
        override fun certificate() = byteArrayOf(1)
        override fun sign(challenge: ByteArray) = challenge.reversedArray()
    }

    @Test
    fun `a stored chip is read back on the same unit only`() {
        val stored = MfiChipStore.encode(MfiChipStore.Location("/dev/i2c-1", 0x10), "unit@a")
        val back = MfiChipStore.decode(stored, "unit@a")
        assertNotNull(back)
        assertEquals("/dev/i2c-1", back!!.bus)
        assertEquals(0x10, back.address)
        assertNull("settings restored on another unit", MfiChipStore.decode(stored, "unit@b"))
    }

    @Test
    fun `nothing stored or a damaged value is no chip`() {
        for (bad in listOf("", "x", "/dev/i2c-1@16", "/dev/mem@16@u", "/dev/i2c-1@80@u", "/dev/i2c-1@zz@u")) {
            assertNull(bad, MfiChipStore.decode(bad, "u"))
        }
    }

    @Test
    fun `the signer opens once, at its first use`() {
        var opens = 0
        val signer = ExclusiveSigner({ opens++; FakeSigner() }, { it(); true }, {})
        assertEquals("building it touches nothing", 0, opens)
        assertEquals(3, signer.protocolMajor())
        assertArrayEquals(byteArrayOf(2, 1), signer.sign(byteArrayOf(1, 2)))
        assertEquals(1, opens)
    }

    @Test
    fun `it waits while the chip is in use, then signs`() {
        var busy = 3
        var sleeps = 0
        val signer = ExclusiveSigner({ FakeSigner() }, { block -> if (busy-- > 0) false else { block(); true } }, { sleeps++ })
        assertArrayEquals(byteArrayOf(1), signer.certificate())
        assertEquals(3, sleeps)
    }

    @Test
    fun `a chip that stays busy is a signer failure`() {
        val signer = ExclusiveSigner({ FakeSigner() }, { false }, {})
        assertThrows(SignerException::class.java) { signer.certificate() }
    }

    @Test
    fun `a failed open is tried again at the next use`() {
        var opens = 0
        val signer = ExclusiveSigner({ if (opens++ == 0) throw SignerException("asleep") else FakeSigner() }, { it(); true }, {})
        assertThrows(SignerException::class.java) { signer.certificate() }
        assertArrayEquals(byteArrayOf(1), signer.certificate())
    }
}
