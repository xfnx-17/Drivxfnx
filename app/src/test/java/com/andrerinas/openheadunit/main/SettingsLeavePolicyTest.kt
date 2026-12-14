package com.andrerinas.openheadunit.main

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLeavePolicyTest {

    @Test
    fun `Back from Settings while connected returns to Android Auto`() {
        assertTrue(SettingsLeavePolicy.raisesProjection(connected = true, finishing = true, userLeft = false))
    }

    @Test
    fun `Home from Settings lands on the dashboard, not Android Auto`() {
        assertFalse(SettingsLeavePolicy.raisesProjection(connected = true, finishing = true, userLeft = true))
    }

    @Test
    fun `sharing the log or opening another app never raises Android Auto`() {
        assertFalse(SettingsLeavePolicy.raisesProjection(connected = true, finishing = false, userLeft = true))
        assertFalse(SettingsLeavePolicy.raisesProjection(connected = true, finishing = false, userLeft = false))
    }

    @Test
    fun `a real call covering Settings brings Android Auto back, unless the call setting is off`() {
        assertTrue(SettingsLeavePolicy.raisesProjection(connected = true, finishing = false, userLeft = false, callActive = true))
        assertFalse(SettingsLeavePolicy.raisesProjection(connected = true, finishing = false, userLeft = false, callActive = true, raiseDuringCall = false))
    }

    @Test
    fun `nothing to raise without a connection`() {
        assertFalse(SettingsLeavePolicy.raisesProjection(connected = false, finishing = true, userLeft = false))
    }
}
