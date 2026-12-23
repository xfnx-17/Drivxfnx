package com.andrerinas.openheadunit.connection.airplaymirror

/**
 * Drivxfnx: "Video only when parked", from GPS speed. There is no handbrake signal, so an unknown
 * speed counts as driving. Two thresholds and a wait keep GPS noise and a red light from flickering
 * the picture. Pure; not thread-safe.
 */
class ParkedGate(private val onlyWhenParked: Boolean) {

    /** CHECKING: no speed yet, or not still for long enough. */
    enum class Verdict { SHOW, DRIVING, CHECKING }

    private var lastFixMs: Long? = null
    private var slowSinceMs: Long? = null
    private var parked = false

    /** A GPS fix; [speedKmh] is null when the fix carries no speed, which says nothing. */
    fun onFix(speedKmh: Float?, nowMs: Long) {
        if (speedKmh == null) return
        // Fixes that resume after a gap prove nothing about the gap.
        if (isStale(nowMs)) { parked = false; slowSinceMs = null }
        lastFixMs = nowMs
        when {
            speedKmh >= DRIVING_KMH -> { parked = false; slowSinceMs = null }
            speedKmh <= STOPPED_KMH -> {
                val since = slowSinceMs ?: nowMs.also { slowSinceMs = it }
                if (nowMs - since >= SETTLE_MS) parked = true
            }
            // Between the two: keep the verdict, but a crawl is not a stop.
            else -> slowSinceMs = null
        }
    }

    fun verdict(nowMs: Long): Verdict = when {
        !onlyWhenParked -> Verdict.SHOW
        lastFixMs == null || isStale(nowMs) -> Verdict.CHECKING
        parked -> Verdict.SHOW
        slowSinceMs != null -> Verdict.CHECKING
        else -> Verdict.DRIVING
    }

    private fun isStale(nowMs: Long) = lastFixMs?.let { nowMs - it > STALE_MS } ?: true

    companion object {
        const val DRIVING_KMH = 5f
        const val STOPPED_KMH = 2f
        const val SETTLE_MS = 5_000L
        const val STALE_MS = 10_000L
    }
}
