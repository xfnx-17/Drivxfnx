package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.aap.NightOverlayState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Turn-by-turn guidance from Android Auto for the dashboard's turn card. Published by
 * AapNavigationHelper with each navigation update; null when no route is active.
 */
object DashNavigation {

    data class Nav(
        val maneuver: String,
        val distanceMeters: Int?,
        val road: String?,
        val icon: NightOverlayState.NavigationIcon?,
        val remainingMeters: Int?,
        val remainingSeconds: Long?,
        /** Arrival time as the phone sent it (already formatted), or null. */
        val eta: String?,
        /** Distance when this manoeuvre was first announced, for the progress bar. */
        val startMeters: Int?,
    )

    private val mutable = MutableStateFlow<Nav?>(null)
    val nav: StateFlow<Nav?> = mutable.asStateFlow()

    fun publish(next: Nav?) {
        if (next == null) {
            mutable.value = null
            return
        }
        val old = mutable.value
        val sameManeuver = old != null && old.maneuver == next.maneuver && old.road == next.road && old.icon == next.icon
        val start = if (sameManeuver) maxOf(old!!.startMeters ?: 0, next.distanceMeters ?: 0) else next.distanceMeters
        mutable.value = next.copy(startMeters = start)
    }

    /** 0..1 of the way to the manoeuvre, or null when unknown. */
    fun progress(nav: Nav): Float? {
        val start = nav.startMeters ?: return null
        val now = nav.distanceMeters ?: return null
        if (start <= 0) return null
        return (1f - now.toFloat() / start).coerceIn(0f, 1f)
    }
}
