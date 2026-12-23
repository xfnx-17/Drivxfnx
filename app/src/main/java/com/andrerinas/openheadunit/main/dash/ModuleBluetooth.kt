package com.andrerinas.openheadunit.main.dash

import android.os.SystemClock
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtDiscovery
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtPhoneLink
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: the car's own Bluetooth module (vendor daemon), as the dashboard's Bluetooth icon needs
 * it. The rules are pure functions; [poll] is the thin part that asks.
 */
object ModuleBluetooth {

    enum class State {
        /** This unit has no such module. */
        NONE,
        PHONE, NO_PHONE,
        /** There is a module, but it has not said whether a phone is connected. */
        UNKNOWN,
    }

    /** How long the last clear answer stands in for an unclear one. */
    const val KEEP_MS = 2 * 60_000L

    @Volatile
    var state = State.NONE
        private set
    private var clearAtMs = 0L
    private var lastAnswer: ZbtPhoneLink.Answer? = null

    /** The state after [answer], with [last] the state before it and [ageMs] since a clear answer. */
    fun next(answer: ZbtPhoneLink.Answer, last: State, ageMs: Long): State = when (answer) {
        ZbtPhoneLink.Answer.PHONE -> State.PHONE
        ZbtPhoneLink.Answer.NO_PHONE -> State.NO_PHONE
        else -> if (last != State.NONE && ageMs < KEEP_MS) last else State.UNKNOWN
    }

    /** When to ask again. A silent daemon has another client, so it is left alone for longer. */
    fun askAgainMs(answer: ZbtPhoneLink.Answer?): Long = when (answer) {
        ZbtPhoneLink.Answer.SILENT -> 5 * 60_000L
        ZbtPhoneLink.Answer.REFUSED, null -> 60_000L
        else -> 30_000L
    }

    /** Asks the module, if this unit shows signs of one. Blocking: off the main thread. Returns the wait until the next ask. */
    @Synchronized
    fun poll(keepGoing: () -> Boolean): Long {
        val evidence = ZbtDiscovery.snapshot().decision.evidence
        val answer = if (evidence == null) null else ZbtPhoneLink.read(keepGoing = keepGoing)
        if (!keepGoing()) return 0L
        val now = SystemClock.elapsedRealtime()
        state = if (answer == null) State.NONE else next(answer, state, now - clearAtMs)
        if (answer == ZbtPhoneLink.Answer.PHONE || answer == ZbtPhoneLink.Answer.NO_PHONE) clearAtMs = now
        if (answer != lastAnswer) {
            lastAnswer = answer
            AppLog.i("Bluetooth icon: vendor module ($evidence) answered $answer, state $state")
        }
        return askAgainMs(answer)
    }
}
