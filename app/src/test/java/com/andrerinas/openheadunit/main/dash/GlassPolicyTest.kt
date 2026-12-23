package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.GlassPolicy.Tier
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassPolicyTest {

    @Test fun byAndroidVersionOnly() {
        assertEquals(Tier.FALLBACK, GlassPolicy.tier(16))
        assertEquals(Tier.FALLBACK, GlassPolicy.tier(23))
        assertEquals(Tier.BASIC, GlassPolicy.tier(24))
        assertEquals(Tier.BASIC, GlassPolicy.tier(32))
        assertEquals(Tier.FULL, GlassPolicy.tier(33))
        assertEquals(Tier.FULL, GlassPolicy.tier(36))
    }
}
