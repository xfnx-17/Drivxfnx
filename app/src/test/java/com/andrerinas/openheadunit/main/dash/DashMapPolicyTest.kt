package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.dash.DashMapPolicy.Layout
import org.junit.Assert.assertEquals
import org.junit.Test

class DashMapPolicyTest {

    private fun layout(
        sdk: Int = 29, maps: Boolean = true, gms: Boolean = true, key: Boolean = true,
        online: Boolean = true, loaded: Boolean = false,
    ) = DashMapPolicy.layout(sdk, maps, gms, key, online, loaded)

    @Test fun everythingThereSplits() = assertEquals(Layout.SPLIT, layout())

    @Test fun anyMissingPieceGivesTheSongTheFullRow() {
        assertEquals(Layout.FULL, layout(maps = false))
        assertEquals(Layout.FULL, layout(gms = false))
        assertEquals(Layout.FULL, layout(key = false))
        assertEquals(Layout.FULL, layout(sdk = 19))
    }

    @Test fun offlineKeepsACachedMapOrSaysItNeedsInternet() {
        assertEquals(Layout.SPLIT, layout(online = false, loaded = true))
        assertEquals(Layout.FULL_NEEDS_INTERNET, layout(online = false, loaded = false))
    }

    @Test fun offlineWithoutPrerequisitesIsPlainFull() {
        assertEquals(Layout.FULL, layout(key = false, online = false))
    }
}
