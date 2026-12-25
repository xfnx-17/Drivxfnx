package com.andrerinas.openheadunit.connection.carplaynative.wireless

import com.andrerinas.openheadunit.connection.carplaynative.wireless.CarPlayWifiPasswordPolicy.isPossible
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPlayWifiPasswordPolicyTest {
    @Test fun `a Wi-Fi password has 8 to 63 letters, digits and signs`() {
        listOf("", "1234", "1234567", "a".repeat(64), "p\u00e4ssword", "line\nbreak").forEach { assertFalse(it, isPossible(it)) }
        listOf("12345678", "a b~c d!", "a".repeat(63)).forEach { assertTrue(it, isPossible(it)) }
    }
}
