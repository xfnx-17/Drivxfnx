package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.GlassPolicy.Tier
import org.junit.Assert.assertEquals
import org.junit.Test

class GlassPolicyTest {

    private val arm64 = "/data/app/~~x==/com.xfnx.drivxfnx-y==/lib/arm64"

    @Test fun armByAndroidVersion() {
        assertEquals(Tier.FALLBACK, GlassPolicy.tier(23, arm64))
        assertEquals(Tier.BASIC, GlassPolicy.tier(24, arm64))
        assertEquals(Tier.BASIC, GlassPolicy.tier(32, arm64))
        assertEquals(Tier.FULL, GlassPolicy.tier(33, arm64))
    }

    @Test fun thirtyTwoBitArmCounts() {
        assertEquals(Tier.BASIC, GlassPolicy.tier(29, "/data/app/com.xfnx.drivxfnx-1/lib/arm"))
        assertEquals(Tier.FULL, GlassPolicy.tier(34, "/data/app/com.xfnx.drivxfnx-1/lib/arm/"))
    }

    @Test fun anythingElseIsPlain() {
        for (dir in listOf("/data/app/a/lib/x86", "/data/app/a/lib/x86_64", "/data/app/arm64/lib/x86_64", "", null)) {
            assertEquals("$dir", Tier.FALLBACK, GlassPolicy.tier(36, dir))
        }
    }
}
