package com.andrerinas.openheadunit.main

/**
 * Drivxfnx: what the redesigned drawer grid shows. Search, apps hidden from the drawer, shortcuts
 * grouped under their app's name, the A-Z jump strip and the column count.
 *
 * Pure, so the rules are unit tests rather than taps on a head unit.
 */
object AppDrawerListPolicy {

    /** One row of the grid: an app or shortcut tile, a group header (full width), or the hidden-apps toggle. */
    sealed class Row {
        data class Tile(val item: AppDrawerItem, val hidden: Boolean) : Row()
        data class Header(val title: String) : Row()
        data class HiddenToggle(val count: Int, val showing: Boolean) : Row()
    }

    /** The key a hidden app is stored under: one launcher activity of one package. */
    fun hideKey(item: AppDrawerItem): String = "${item.packageName}/${item.activityName}"

    /**
     * The grid for [tab]. Apps stay in the order given (alphabetical from the query); shortcuts are
     * grouped by their app with its name as a header. A query matches the label, or for a shortcut
     * also its app's name. Hidden apps, and their shortcuts, are left out unless [showHidden].
     */
    fun rows(
        tab: AppDrawerTabsPolicy.Tab,
        items: List<AppDrawerItem>,
        query: String,
        hidden: Set<String>,
        showHidden: Boolean,
    ): List<Row> {
        val q = query.trim()
        val forTab = AppDrawerTabsPolicy.itemsFor(tab, items)
        val hiddenCount = items.count { it.shortcutId == null && hideKey(it) in hidden }
        val kept = forTab.filter { showHidden || hideKey(it) !in hidden }
            .filter { q.isEmpty() || it.label.contains(q, ignoreCase = true) || (it.appLabel?.contains(q, ignoreCase = true) == true) }
        val rows = mutableListOf<Row>()
        if (tab == AppDrawerTabsPolicy.Tab.SHORTCUTS && AppDrawerTabsPolicy.tabsShown(items)) {
            for ((app, group) in kept.groupBy { it.appLabel ?: it.packageName }) {
                rows += Row.Header(app)
                group.forEach { rows += Row.Tile(it, hideKey(it) in hidden) }
            }
        } else {
            kept.forEach { rows += Row.Tile(it, hideKey(it) in hidden) }
        }
        // The way back to hidden apps: only on the apps list, not while searching.
        if (hiddenCount > 0 && q.isEmpty() && tab == AppDrawerTabsPolicy.Tab.APPS) rows += Row.HiddenToggle(hiddenCount, showHidden)
        return rows
    }

    /** The letter an app is filed under in the A-Z strip: A-Z, or # for anything else. */
    fun letterOf(label: String): Char {
        val c = label.trim().firstOrNull()?.uppercaseChar() ?: return '#'
        return if (c in 'A'..'Z') c else '#'
    }

    /** First row index for each letter present, in A-Z order with # first. Headers and toggles are skipped. */
    fun letterIndex(rows: List<Row>): Map<Char, Int> {
        val out = linkedMapOf<Char, Int>()
        rows.forEachIndexed { i, row ->
            if (row is Row.Tile) out.getOrPut(letterOf(row.item.label)) { i }
        }
        return out.toSortedMap(compareBy { if (it == '#') ' ' else it })
    }

    /** The jump strip only helps on a long, unfiltered apps list. */
    fun showsLetterStrip(tab: AppDrawerTabsPolicy.Tab, query: String, tiles: Int, columns: Int): Boolean =
        tab == AppDrawerTabsPolicy.Tab.APPS && query.isBlank() && tiles > columns * 3

    /** Minimum tile width: about 9 columns at 1280 dp wide, 7 at 1024 dp. */
    const val TILE_MIN_DP = 128

    fun columns(availableWidthDp: Int): Int = (availableWidthDp / TILE_MIN_DP).coerceIn(3, 10)

    /** Only apps the user installed: system apps cannot be removed, and this app stays. */
    fun canUninstall(isSystem: Boolean, isOwnApp: Boolean): Boolean = !isOwnApp && !isSystem
}
