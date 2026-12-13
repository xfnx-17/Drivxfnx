package com.andrerinas.openheadunit.main

import com.andrerinas.openheadunit.main.AppDrawerListPolicy.Row
import com.andrerinas.openheadunit.main.AppDrawerTabsPolicy.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDrawerListPolicyTest {

    private fun app(label: String, pkg: String = label.lowercase()) = AppDrawerItem(label, pkg, "$pkg.Main")
    private fun shortcut(label: String, of: AppDrawerItem) =
        AppDrawerItem(label, of.packageName, of.activityName, shortcutId = "$label-id", appLabel = of.label)

    private val maps = app("Maps")
    private val music = app("Music")
    private val settings = app("Settings")
    private val items = listOf(maps, shortcut("Home", maps), shortcut("Work", maps), music, shortcut("Search", music), settings)

    private fun labels(rows: List<Row>) = rows.map {
        when (it) {
            is Row.Tile -> it.item.label
            is Row.Header -> "[${it.title}]"
            is Row.HiddenToggle -> "toggle ${it.count} ${it.showing}"
        }
    }

    @Test
    fun `apps tab lists only apps, in the given order`() {
        assertEquals(listOf("Maps", "Music", "Settings"), labels(AppDrawerListPolicy.rows(Tab.APPS, items, "", emptySet(), false)))
    }

    @Test
    fun `shortcuts are grouped under their app's name`() {
        assertEquals(
            listOf("[Maps]", "Home", "Work", "[Music]", "Search"),
            labels(AppDrawerListPolicy.rows(Tab.SHORTCUTS, items, "", emptySet(), false)),
        )
    }

    @Test
    fun `search matches labels case-insensitively, and a shortcut by its app's name`() {
        assertEquals(listOf("Music"), labels(AppDrawerListPolicy.rows(Tab.APPS, items, " mus", emptySet(), false)))
        assertEquals(listOf("[Maps]", "Home", "Work"), labels(AppDrawerListPolicy.rows(Tab.SHORTCUTS, items, "maps", emptySet(), false)))
    }

    @Test
    fun `hidden apps and their shortcuts leave the drawer, with a toggle to show them`() {
        val hidden = setOf(AppDrawerListPolicy.hideKey(settings), AppDrawerListPolicy.hideKey(maps))
        assertEquals(listOf("Music", "toggle 2 false"), labels(AppDrawerListPolicy.rows(Tab.APPS, items, "", hidden, false)))
        assertEquals(listOf("[Music]", "Search"), labels(AppDrawerListPolicy.rows(Tab.SHORTCUTS, items, "", hidden, false)))
        val shown = AppDrawerListPolicy.rows(Tab.APPS, items, "", hidden, true)
        assertEquals(listOf("Maps", "Music", "Settings", "toggle 2 true"), labels(shown))
        assertTrue((shown[0] as Row.Tile).hidden)
        assertFalse((shown[1] as Row.Tile).hidden)
    }

    @Test
    fun `no hidden-apps toggle while searching`() {
        val hidden = setOf(AppDrawerListPolicy.hideKey(settings))
        assertEquals(listOf("Music"), labels(AppDrawerListPolicy.rows(Tab.APPS, items, "mu", hidden, false)))
    }

    @Test
    fun `letter index points at the first tile of each letter, # first`() {
        val rows = AppDrawerListPolicy.rows(Tab.APPS, listOf(app("4x4"), app("Maps"), app("music"), app("Zoom")), "", emptySet(), false)
        assertEquals(mapOf('#' to 0, 'M' to 1, 'Z' to 3), AppDrawerListPolicy.letterIndex(rows))
        assertEquals(listOf('#', 'M', 'Z'), AppDrawerListPolicy.letterIndex(rows).keys.toList())
    }

    @Test
    fun `columns fit 1280 and 1024 wide screens`() {
        assertEquals(9, AppDrawerListPolicy.columns(1280 - 48 - 32))
        assertEquals(7, AppDrawerListPolicy.columns(1024 - 48 - 32))
        assertEquals(3, AppDrawerListPolicy.columns(200))
    }

    @Test
    fun `letter strip only on a long unfiltered apps list`() {
        assertTrue(AppDrawerListPolicy.showsLetterStrip(Tab.APPS, "", 40, 9))
        assertFalse(AppDrawerListPolicy.showsLetterStrip(Tab.APPS, "a", 40, 9))
        assertFalse(AppDrawerListPolicy.showsLetterStrip(Tab.SHORTCUTS, "", 40, 9))
        assertFalse(AppDrawerListPolicy.showsLetterStrip(Tab.APPS, "", 20, 9))
    }

    @Test
    fun `uninstall only for user apps, never this app`() {
        assertTrue(AppDrawerListPolicy.canUninstall(isSystem = false, isOwnApp = false))
        assertFalse(AppDrawerListPolicy.canUninstall(isSystem = true, isOwnApp = false))
        assertFalse(AppDrawerListPolicy.canUninstall(isSystem = false, isOwnApp = true))
    }
}
