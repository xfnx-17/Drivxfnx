package com.andrerinas.openheadunit.main.dash

import android.os.SystemClock
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtDaemonReachability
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
    const val KEEP_MS = 3 * 60_000L

    /** [state], and when it stops counting because nothing confirmed it. */
    private class Known(val state: State, val untilMs: Long = Long.MAX_VALUE)

    @Volatile
    private var known = Known(State.NONE)
    val state: State get() = known.let { if (SystemClock.elapsedRealtime() < it.untilMs) it.state else State.UNKNOWN }
    private var clearAtMs = 0L
    private var lastAnswer: ZbtPhoneLink.Answer? = null
    private var silentInARow = 0
    private const val SILENT_LIMIT = 3

    /**
     * The state after [answer], with [last] the state before it and [ageMs] since a clear answer.
     * Where only the firmware hints at a module ([certain] false), it has to answer once to count.
     */
    fun next(answer: ZbtPhoneLink.Answer, last: State, ageMs: Long, certain: Boolean): State = when {
        answer == ZbtPhoneLink.Answer.PHONE -> State.PHONE
        answer == ZbtPhoneLink.Answer.NO_PHONE -> State.NO_PHONE
        last == State.NONE && !certain -> State.NONE
        last != State.NONE && ageMs < KEEP_MS -> last
        else -> State.UNKNOWN
    }

    /** When to ask again. A silent daemon has another client, so it is left alone for longer. */
    fun askAgainMs(answer: ZbtPhoneLink.Answer?, state: State, silentInARow: Int): Long = when (answer) {
        // Never heard from a module here after several tries, so it is probably another program's port.
        ZbtPhoneLink.Answer.SILENT -> if (state == State.NONE && silentInARow >= SILENT_LIMIT) ZbtDaemonReachability.RECHECK_AFTER_MS else 2 * 60_000L
        ZbtPhoneLink.Answer.REFUSED, null -> 60_000L
        else -> 30_000L
    }

    /** Asks the module, if this unit shows signs of one. Blocking: off the main thread. Returns the wait until the next ask. */
    @Synchronized
    fun poll(keepGoing: () -> Boolean): Long {
        val found = ZbtDiscovery.snapshot()
        val evidence = found.decision.evidence
        val certain = !found.decision.requiresIdentity || found.reachable == true
        // The route discovery just found that what listens there does not greet like this daemon.
        val rejected = !certain && ZbtDaemonReachability.foreignListener()
        // A module that is still being asked is not a module that is off.
        if (evidence != null && certain && state == State.NONE) known = Known(State.UNKNOWN)
        val answer = if (evidence == null || rejected) null else ZbtPhoneLink.read(keepGoing = keepGoing)
        if (!keepGoing()) return 0L
        val now = SystemClock.elapsedRealtime()
        val clear = answer == ZbtPhoneLink.Answer.PHONE || answer == ZbtPhoneLink.Answer.NO_PHONE
        if (clear) clearAtMs = now
        val next = if (evidence == null) State.NONE else next(answer ?: ZbtPhoneLink.Answer.SILENT, state, now - clearAtMs, certain)
        val kept = !clear && (next == State.PHONE || next == State.NO_PHONE)
        known = if (kept) Known(next, clearAtMs + KEEP_MS) else Known(next)
        if (answer != lastAnswer) {
            lastAnswer = answer
            AppLog.i("Bluetooth icon: vendor module ($evidence) ${if (answer == null) "not asked" else "answered $answer"}, state $state")
        }
        silentInARow = if (answer == ZbtPhoneLink.Answer.SILENT) silentInARow + 1 else 0
        return askAgainMs(answer, state, silentInARow)
    }
}
