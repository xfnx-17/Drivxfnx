package com.andrerinas.openheadunit.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FavoriteAppsPolicyTest {

    private val empty: List<FavoriteTarget> = List(FavoriteAppsPolicy.SLOT_COUNT) { FavoriteTarget.Empty }

    /** Drivxfnx stores [FavoriteAppsPolicy.SLOT_COUNT] slots; the cases below are written for the first few. */
    private fun padded(vararg first: FavoriteTarget): List<FavoriteTarget> =
        first.toList() + List(FavoriteAppsPolicy.SLOT_COUNT - first.size) { FavoriteTarget.Empty }

    private fun app(name: String) = FavoriteTarget.App(name)

    private fun shortcut(packageName: String, id: String) = FavoriteTarget.Shortcut(packageName, id)

    @Test
    fun `nothing stored decodes to empty slots`() {
        assertEquals(empty, FavoriteAppsPolicy.decode(""))
    }

    @Test
    fun `a short or overlong value still decodes to the slot count`() {
        assertEquals(
            padded(app("a"), app("b")),
            FavoriteAppsPolicy.decode("a,b")
        )
        assertEquals(
            listOf(app("a"), app("b"), app("c"), app("d"), app("e"), app("f"), app("g"), app("h")),
            FavoriteAppsPolicy.decode("a,b,c,d,e,f,g,h,i")
        )
    }

    @Test
    fun `a shortcut decodes to its app and id`() {
        assertEquals(
            padded(shortcut("maps", "navigate")),
            FavoriteAppsPolicy.decode("maps|navigate")
        )
    }

    @Test
    fun `an id that contains the separator keeps the rest of it`() {
        assertEquals(
            listOf(shortcut("maps", "a|b")),
            FavoriteAppsPolicy.decode("maps|a|b").take(1)
        )
    }

    @Test
    fun `a separator with nothing on one side is a package name, which resolves to nothing`() {
        assertEquals(app("|"), FavoriteAppsPolicy.decode("|").first())
        assertEquals(app("maps|"), FavoriteAppsPolicy.decode("maps|").first())
    }

    @Test
    fun `encode and decode keep empty slots, apps and shortcuts in place`() {
        val slots = padded(
            FavoriteTarget.Empty,
            app("maps"),
            shortcut("music", "shuffle"),
            FavoriteTarget.Empty
        )
        assertEquals(slots, FavoriteAppsPolicy.decode(FavoriteAppsPolicy.encode(slots)))
    }

    @Test
    fun `placing a favorite already in another slot moves it`() {
        val slots = listOf(app("maps"), app("music"), FavoriteTarget.Empty, FavoriteTarget.Empty)
        assertEquals(
            listOf(FavoriteTarget.Empty, app("music"), app("maps"), FavoriteTarget.Empty),
            FavoriteAppsPolicy.place(slots, 2, app("maps"))
        )
    }

    @Test
    fun `placing a shortcut of an app that is already a favorite keeps both`() {
        val slots = listOf(app("maps"), FavoriteTarget.Empty, FavoriteTarget.Empty, FavoriteTarget.Empty)
        assertEquals(
            listOf(app("maps"), shortcut("maps", "navigate"), FavoriteTarget.Empty, FavoriteTarget.Empty),
            FavoriteAppsPolicy.place(slots, 1, shortcut("maps", "navigate"))
        )
    }

    @Test
    fun `adding fills the first free slot`() {
        val slots = listOf(app("maps"), FavoriteTarget.Empty, FavoriteTarget.Empty, app("music"))
        assertEquals(
            listOf(app("maps"), shortcut("radio", "scan"), FavoriteTarget.Empty, app("music")),
            FavoriteAppsPolicy.add(slots, shortcut("radio", "scan"))
        )
    }

    @Test
    fun `adding a favorite that is already there changes nothing`() {
        val slots = listOf(app("maps"), FavoriteTarget.Empty, FavoriteTarget.Empty, FavoriteTarget.Empty)
        assertEquals(slots, FavoriteAppsPolicy.add(slots, app("maps")))
    }

    @Test
    fun `adding to a full row is refused`() {
        assertNull(FavoriteAppsPolicy.add(listOf(app("a"), app("b"), app("c"), app("d")), app("e")))
    }

    @Test
    fun `removing empties only that slot`() {
        assertEquals(
            listOf(app("a"), FavoriteTarget.Empty, app("c"), app("d")),
            FavoriteAppsPolicy.remove(listOf(app("a"), app("b"), app("c"), app("d")), 1)
        )
    }

    @Test
    fun `a shortcut id with a comma keeps every slot in place`() {
        // The reviewer's case: the slot after it used to move from 2 to 3.
        val slots = padded(shortcut("contacts", "shortcut,add-contact"), app("maps"), FavoriteTarget.Empty, app("music"))
        assertEquals(slots, FavoriteAppsPolicy.decode(FavoriteAppsPolicy.encode(slots)))
    }

    @Test
    fun `a percent sign and an escape lookalike in an id survive the round trip`() {
        val slots = padded(shortcut("a", "50%"), shortcut("b", "%2C"), shortcut("c", "%25,%"), FavoriteTarget.Empty)
        assertEquals(slots, FavoriteAppsPolicy.decode(FavoriteAppsPolicy.encode(slots)))
    }

    @Test
    fun `a value stored before escaping still decodes the same`() {
        assertEquals(shortcut("maps", "navigate-home"), FavoriteAppsPolicy.decode("maps|navigate-home").first())
    }

    @Test
    fun `shortcuts that cannot be read keep the slot`() {
        assertEquals(
            FavoriteAppsPolicy.SlotState.UNAVAILABLE,
            FavoriteAppsPolicy.shortcutState(appInstalled = true, shortcutIds = null, shortcutId = "navigate")
        )
    }

    @Test
    fun `only a readable list without the shortcut frees the slot`() {
        assertEquals(
            FavoriteAppsPolicy.SlotState.GONE,
            FavoriteAppsPolicy.shortcutState(appInstalled = true, shortcutIds = emptyList(), shortcutId = "navigate")
        )
        assertEquals(
            FavoriteAppsPolicy.SlotState.SHOWN,
            FavoriteAppsPolicy.shortcutState(appInstalled = true, shortcutIds = listOf("navigate"), shortcutId = "navigate")
        )
    }

    @Test
    fun `an uninstalled app frees its shortcut even when shortcuts cannot be read`() {
        assertEquals(
            FavoriteAppsPolicy.SlotState.GONE,
            FavoriteAppsPolicy.shortcutState(appInstalled = false, shortcutIds = null, shortcutId = "navigate")
        )
    }

    @Test
    fun moveShiftsTheOthers() {
        val slots = listOf(app("a"), app("b"), app("c"), FavoriteTarget.Empty)
        assertEquals(listOf(app("b"), app("c"), app("a"), FavoriteTarget.Empty), FavoriteAppsPolicy.move(slots, 0, 2))
        assertEquals(listOf(app("c"), app("a"), app("b"), FavoriteTarget.Empty), FavoriteAppsPolicy.move(slots, 2, 0))
    }

    @Test
    fun moveOutOfRangeChangesNothing() {
        val slots = listOf(app("a"), app("b"), FavoriteTarget.Empty, FavoriteTarget.Empty)
        assertEquals(slots, FavoriteAppsPolicy.move(slots, 1, 7))
        assertEquals(slots, FavoriteAppsPolicy.move(slots, 1, 1))
    }

    @Test
    fun `adding on the classic home never fills a slot it does not show`() {
        val classicFull = padded(app("a"), app("b"), app("c"), app("d"))
        assertEquals(null, FavoriteAppsPolicy.add(classicFull, app("x"), FavoriteAppsPolicy.CLASSIC_SLOTS))
        // The dashboard rail shows all slots, so there it goes into slot 5.
        assertEquals(app("x"), FavoriteAppsPolicy.add(classicFull, app("x"))!![4])
    }

    @Test
    fun `a favorite in a hidden slot moves into a visible one on the classic home`() {
        val slots = padded(app("a"), FavoriteTarget.Empty, app("c"), app("d"), app("e"), app("x"))
        val updated = FavoriteAppsPolicy.add(slots, app("x"), FavoriteAppsPolicy.CLASSIC_SLOTS)!!
        assertEquals(app("x"), updated[1])
        assertEquals(FavoriteTarget.Empty, updated[5])
    }

    @Test
    fun `a favorite in a hidden slot with the visible ones full says full`() {
        val slots = padded(app("a"), app("b"), app("c"), app("d"), app("x"))
        assertEquals(null, FavoriteAppsPolicy.add(slots, app("x"), FavoriteAppsPolicy.CLASSIC_SLOTS))
    }
}
