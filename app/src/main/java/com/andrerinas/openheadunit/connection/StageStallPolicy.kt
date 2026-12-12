package com.andrerinas.openheadunit.connection

import androidx.annotation.StringRes
import com.andrerinas.openheadunit.R

/**
 * Drivxfnx: when a bring-up step has taken so long that the user should be told why, and what
 * to try. Steps that are normal to wait on (waiting for the phone, looking for it) never stall.
 *
 * This only explains; it does not cancel the attempt; the launchers keep their own retries.
 */
object StageStallPolicy {

    /** How long a step may last before it counts as stuck, or null if waiting there is normal. */
    fun limitMs(stage: ConnectionStage?): Long? = when (stage) {
        ConnectionStage.CREATING_NETWORK -> 45_000L
        ConnectionStage.USB_SWITCHING -> 30_000L
        ConnectionStage.WAKING_PHONE -> 30_000L
        ConnectionStage.PHONE_ANSWERED -> 30_000L
        ConnectionStage.SENDING_CREDENTIALS -> 30_000L
        ConnectionStage.PHONE_JOINING -> 45_000L
        ConnectionStage.CONNECTING -> 30_000L
        ConnectionStage.SECURING -> 30_000L
        ConnectionStage.STARTING_PROJECTION -> 45_000L
        else -> null
    }

    fun isStalled(stage: ConnectionStage?, sinceMs: Long, nowMs: Long): Boolean {
        val limit = limitMs(stage) ?: return false
        return nowMs - sinceMs >= limit
    }

    /** What to try when [stage] is stuck. */
    @StringRes
    fun hint(stage: ConnectionStage): Int = when (stage) {
        ConnectionStage.CREATING_NETWORK -> R.string.stall_hint_creating_network
        ConnectionStage.USB_SWITCHING -> R.string.stall_hint_usb_switching
        ConnectionStage.WAKING_PHONE -> R.string.stall_hint_waking_phone
        ConnectionStage.PHONE_ANSWERED, ConnectionStage.SENDING_CREDENTIALS -> R.string.stall_hint_phone_answered
        ConnectionStage.PHONE_JOINING -> R.string.stall_hint_phone_joining
        ConnectionStage.CONNECTING, ConnectionStage.SECURING, ConnectionStage.STARTING_PROJECTION ->
            R.string.stall_hint_connecting
        else -> R.string.stall_hint_generic
    }

    /** The log line for display: drops the "[thread] Class.method | " prefix and caps the length. */
    fun shortProblem(raw: String, maxChars: Int = 200): String {
        val text = raw.substringAfter(" | ", raw).trim()
        return if (text.length <= maxChars) text else text.take(maxChars - 1).trimEnd() + "…"
    }
}
