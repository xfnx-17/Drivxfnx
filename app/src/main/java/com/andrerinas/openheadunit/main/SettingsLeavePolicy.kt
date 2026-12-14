package com.andrerinas.openheadunit.main

/**
 * Drivxfnx: whether leaving Settings brings Android Auto back in front.
 *
 * Car report (v0.2.9): Settings raised the projection on every pause while connected. Sharing the
 * exported log (the share sheet, then Chrome) and the Home key both put Android Auto in front, so
 * the first Home press from there landed on Android Auto, not the dashboard. Only closing Settings
 * itself (Back, the toolbar arrow) returns to Android Auto now.
 */
object SettingsLeavePolicy {

    /**
     * @param finishing Settings is closing, not just covered.
     * @param userLeft Android said the user chose to leave (Home, or Settings started another app or the share sheet).
     */
    fun raisesProjection(
        connected: Boolean,
        finishing: Boolean,
        userLeft: Boolean,
        callActive: Boolean = false,
        raiseDuringCall: Boolean = true,
    ): Boolean = connected && ((finishing && !userLeft) || (callActive && raiseDuringCall))
}
