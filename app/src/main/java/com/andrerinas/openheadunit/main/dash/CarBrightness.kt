package com.andrerinas.openheadunit.main.dash

import android.os.Handler
import android.os.Looper
import android.os.Message
import com.andrerinas.openheadunit.connection.carkey.topway.TopwayChannel
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: the car's own screen brightness on Topway units, the level its own quick settings show.
 * It is not Android's brightness. The car keeps one level for day and one for night.
 */
class CarBrightness(
    private val channel: TopwayChannel = TopwayChannel("DrivxfnxBrightness"),
    private val onChange: () -> Unit,
) {

    /** What the car reported, levels 0 to [MAX]. */
    data class State(val night: Boolean, val day: Int, val dark: Int) {
        val level get() = if (night) dark else day
        fun with(level: Int) = if (night) copy(dark = level) else copy(day = level)
    }

    /** Null until the car answers, and on every other unit. */
    var state: State? = null
        private set

    /** The car was asked and may still answer: its level is not known, and Android's is not the right one. */
    var waiting = false
        private set

    /** A level was just sent. Until the car settles, its reports may be about an earlier step. */
    private var settling = false

    private val giveUp = Runnable { waiting = false; onChange() }
    private val settled = Runnable { settling = false; channel.write(WHAT, ASK) }

    private val handler: Handler = object : Handler(Looper.getMainLooper()) {
        override fun handleMessage(msg: Message) {
            if (!channel.isOpen) return
            val read = parse(msg.what, msg.arg1, msg.arg2) ?: return
            if (settling && read.night == state?.night) return
            handler.removeCallbacks(giveUp)
            waiting = false
            if (read == state) return
            if (state == null) AppLog.i("Dashboard: the car's own brightness is ${read.level} of $MAX, night ${read.night}")
            state = read
            onChange()
        }
    }

    /** Listens, and asks for the level now. */
    fun start() {
        if (channel.isOpen || !channel.isSupported) return
        if (!channel.open(shortArrayOf(WHAT.toShort()), handler)) return
        if (!channel.write(WHAT, ASK)) return
        waiting = true
        handler.postDelayed(giveUp, ANSWER_MS)
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        channel.close()
        state = null
        waiting = false
        settling = false
    }

    /** Sets the level in use now, day or night. */
    fun set(level: Int) {
        val now = state ?: return
        val want = level.coerceIn(0, MAX)
        if (want == now.level) return
        if (!channel.write(WHAT, if (now.night) 1 else 0, want)) return
        state = now.with(want)
        settling = true
        handler.removeCallbacks(settled)
        handler.postDelayed(settled, SETTLE_MS)
    }

    companion object {
        const val MAX = 10
        const val WHAT = 0x0204
        const val ASK = 0xFF
        const val ANSWER_MS = 1500L
        const val SETTLE_MS = 500L

        /** arg1 is 1 at night; arg2 holds the day level in its low byte and the night level in the next. */
        fun parse(what: Int, arg1: Int, arg2: Int): State? {
            if (what != WHAT) return null
            val day = arg2 and 0xFF
            val dark = (arg2 shr 8) and 0xFF
            return if (day > MAX || dark > MAX) null else State(arg1 == 1, day, dark)
        }
    }
}
