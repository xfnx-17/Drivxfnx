package com.andrerinas.openheadunit.connection.carplaynative

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class ChipOnlyI2cTransportTest {

    @Test fun everyAddressButTheAppleChipIsRefusedWithoutTouchingTheBus() {
        val t = ChipOnlyI2cTransport("/dev/i2c-1", chipAddress = 0x10)
        // Any address but the chip's is refused before a native call (the bus is fixed per transport).
        assertFalse(t.write(0x11, byteArrayOf(0x00)))
        assertNull(t.read(0x11, 1))
        assertFalse(t.write(0x50, byteArrayOf(0x02, 0x00)))
    }
}
