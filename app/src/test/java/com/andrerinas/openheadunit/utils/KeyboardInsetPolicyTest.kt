package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardInsetPolicyTest {
    @Test
    fun `an adjustPan window (Settings) never pads, so a closed keyboard cannot leave the list squeezed`() {
        assertFalse(KeyboardInsetPolicy.padsForKeyboard(adjustPan = true))
    }

    @Test
    fun `an adjustResize window (setup wizard) keeps the keyboard padding`() {
        assertTrue(KeyboardInsetPolicy.padsForKeyboard(adjustPan = false))
    }
}
