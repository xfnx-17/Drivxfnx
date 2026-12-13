package com.andrerinas.openheadunit.main.dash

import android.content.Context
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.utils.AppLog

/** Drivxfnx: "Pause wireless", so this unit's Wi-Fi can be used normally (updates) and back. */
object WirelessPause {

    fun isPaused(context: Context): Boolean = App.provide(context).settings.wirelessPaused

    fun set(context: Context, paused: Boolean) {
        val settings = App.provide(context).settings
        if (settings.wirelessPaused == paused) return
        settings.wirelessPaused = paused
        AppLog.i("WirelessPause: wireless ${if (paused) "paused" else "resumed"} by the user")
        AapService.applyWirelessSettings(context,
            startWireless = !paused && settings.wifiConnectionMode != WifiLauncherMode.MANUAL && settings.showsWifi())
    }
}
