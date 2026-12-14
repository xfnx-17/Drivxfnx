package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardInsetPolicyTest {
    @Test
    fun `Android 10 head units never pad for the keyboard, so a closed keyboard cannot leave the list squeezed`() {
        assertFalse(KeyboardInsetPolicy.padsForKeyboard(29))
        assertFalse(KeyboardInsetPolicy.padsForKeyboard(21))
    }

    @Test
    fun `Android 11 and later use the real keyboard inset`() {
        assertTrue(KeyboardInsetPolicy.padsForKeyboard(30))
        assertTrue(KeyboardInsetPolicy.padsForKeyboard(34))
    }
}
