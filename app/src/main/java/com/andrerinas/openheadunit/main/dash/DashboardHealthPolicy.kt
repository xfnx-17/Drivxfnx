package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: when the home must build its dashboard again.
 *
 * Car report (v0.2.8): after Home the screen showed only the top band, the rail, now-playing card and
 * Android Auto bar gone. A fresh dashboard on every Home press, and on any resume that finds the
 * dashboard detached, moved, or not filling the home, always puts the whole dashboard back.
 */
object DashboardHealthPolicy {

    /** What the home sees when it is about to show the dashboard. */
    data class Seen(
        val wanted: Boolean,
        val exists: Boolean,
        val inContainer: Boolean,
        val dashboardHeight: Int,
        val containerHeight: Int,
        val classicVisible: Boolean,
    )

    enum class Action { NONE, BUILD, REBUILD, REMOVE }

    fun onHomePressed(seen: Seen): Action = when {
        !seen.wanted -> if (seen.exists) Action.REMOVE else Action.NONE
        // Home always gets a fresh dashboard: nothing left from another screen or a resize can stick.
        seen.exists -> Action.REBUILD
        else -> Action.BUILD
    }

    fun onResume(seen: Seen): Action = when {
        !seen.wanted -> if (seen.exists) Action.REMOVE else Action.NONE
        !seen.exists -> Action.BUILD
        !broken(seen) -> Action.NONE
        else -> Action.REBUILD
    }

    /** Laid out (height > 0) but shorter than the home, detached, or the classic home showing over it. */
    fun broken(seen: Seen): Boolean =
        !seen.inContainer || seen.classicVisible ||
            (seen.dashboardHeight > 0 && seen.containerHeight > 0 && seen.dashboardHeight < seen.containerHeight)
}
