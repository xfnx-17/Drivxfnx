package com.andrerinas.openheadunit.lyrics

/**
 * Smooth song position between the phone's updates.
 *
 * Android Auto reports the position in whole seconds, and not every second. While the song
 * plays, this counts forward from the last report using the device clock; while paused it
 * holds still. [now] is milliseconds from a monotonic clock (SystemClock.elapsedRealtime()).
 */
class PlaybackClock {
    private var basePositionMs = 0L
    private var baseNowMs = 0L
    var isPlaying = false
        private set

    fun update(positionMs: Long, playing: Boolean, now: Long) {
        basePositionMs = positionMs
        baseNowMs = now
        isPlaying = playing
    }

    /** Playing state changed without a new position (e.g. pause): freeze or resume from here. */
    fun setPlaying(playing: Boolean, now: Long) {
        if (playing == isPlaying) return
        basePositionMs = positionMs(now)
        baseNowMs = now
        isPlaying = playing
    }

    fun positionMs(now: Long): Long =
        if (isPlaying) basePositionMs + (now - baseNowMs).coerceAtLeast(0) else basePositionMs

    fun reset() {
        basePositionMs = 0
        baseNowMs = 0
        isPlaying = false
    }
}
