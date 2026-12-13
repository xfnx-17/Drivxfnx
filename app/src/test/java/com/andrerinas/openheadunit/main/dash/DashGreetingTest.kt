package com.andrerinas.openheadunit.main.dash

import org.junit.Assert.assertEquals
import org.junit.Test

class DashGreetingTest {
    @Test fun greetingByLocalHour() {
        assertEquals(3, DashboardView.greetingFor(4))
        assertEquals(3, DashboardView.greetingFor(3))
        assertEquals(3, DashboardView.greetingFor(0))
        assertEquals(3, DashboardView.greetingFor(22))
        assertEquals(2, DashboardView.greetingFor(21))
        assertEquals(0, DashboardView.greetingFor(5))
        assertEquals(0, DashboardView.greetingFor(11))
        assertEquals(1, DashboardView.greetingFor(12))
        assertEquals(1, DashboardView.greetingFor(17))
        assertEquals(2, DashboardView.greetingFor(18))
    }
}
