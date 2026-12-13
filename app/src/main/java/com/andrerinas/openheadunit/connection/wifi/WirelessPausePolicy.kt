package com.andrerinas.openheadunit.connection.wifi

/**
 * Drivxfnx: "Pause wireless" lasts until the next reboot, never across one.
 *
 * A reboot is recognised by Android's boot counter (API 24+), or else by the time since boot going
 * backwards. Wall-clock time is not used: head units boot at 1970 and jump when the clock syncs.
 * Pure, so every case is a unit test.
 */
object WirelessPausePolicy {

    /** [bootCount] is null where Android doesn't count boots. */
    data class Mark(val bootCount: Int?, val elapsedMs: Long)

    fun stillPaused(pausedAt: Mark, now: Mark): Boolean = when {
        pausedAt.bootCount != null && now.bootCount != null -> pausedAt.bootCount == now.bootCount
        else -> now.elapsedMs >= pausedAt.elapsedMs
    }
}
