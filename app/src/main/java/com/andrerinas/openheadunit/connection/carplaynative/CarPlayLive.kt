package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.carplaynative.airplay.CarPlayHidInput
import com.andrerinas.openheadunit.input.MediaKeyRoutingPolicy
import com.andrerinas.openheadunit.input.ProjectionKeyPolicy
import com.andrerinas.openheadunit.utils.AppLog

/** Drivxfnx: the native CarPlay session, by cable or wireless, as the home screen needs it. Starts nothing. */
object CarPlayLive {
    enum class State { NONE, CONNECTING, CONNECTED }

    /** Pure: [live] falls before the phase ends, so both count. */
    fun state(live: Boolean, phase: CarPlayNativeSession.Phase?): State = when {
        !live -> State.NONE
        phase?.secured == true -> State.CONNECTED
        else -> State.CONNECTING
    }

    fun state(): State {
        val service = AapService.instance ?: return State.NONE
        val wired = service.carPlayNativeManagerIfMade
        if (wired?.isLive == true) return state(true, wired.phase.value)
        val wireless = service.carPlayWirelessManagerIfMade
        return state(wireless?.isLive == true, wireless?.phase?.value)
    }

    /** Pure: whether a car button pressed outside the CarPlay screen belongs to the iPhone. */
    fun takesCarKey(state: State, keyCode: Int, routing: MediaKeyRoutingPolicy.Mode, btMediaLink: Boolean?): Boolean =
        state == State.CONNECTED && ProjectionKeyPolicy.isMediaKey(keyCode) &&
            MediaKeyRoutingPolicy.shouldForward(routing, true, btMediaLink)

    /** The user ends CarPlay, however the iPhone came. Wi-Fi goes first: once the cable is free, the iPhone would be called over Bluetooth. */
    fun stopByUser() {
        val service = AapService.instance ?: return
        service.carPlayWirelessManagerIfMade?.stopSession(CarPlayNativeManager.USER_EXIT)
        service.carPlayNativeManagerIfMade?.stop(CarPlayNativeManager.USER_EXIT)
    }

    /** Presses and releases a media key on the iPhone. From Drivxfnx itself, not a car key, so the media key routing setting does not apply. */
    fun tapKey(keyCode: Int): Boolean {
        val service = AapService.instance ?: return false
        val wired = service.carPlayNativeManagerIfMade?.takeIf { it.isLive }
        val wireless = service.carPlayWirelessManagerIfMade
        val sent = listOf(true, false).all { down ->
            val report = CarPlayHidInput.reportForKey(keyCode, down) ?: return false
            if (wired != null) wired.sendHidReport(report.uid, report.bytes) else wireless?.sendHidReport(report.uid, report.bytes) == true
        }
        AppLog.i("CarPlayNative: media key $keyCode ${if (sent) "sent" else "not sent"}")
        return sent
    }
}
