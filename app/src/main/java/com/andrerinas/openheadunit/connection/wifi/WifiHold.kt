package com.andrerinas.openheadunit.connection.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: keeps this unit on its joined Wi-Fi. Without a request of our own Android leaves the Wi-Fi 30 s after it got a network
 * it likes better, such as the hotspot of an iPhone on the cable, and does not join it again while that one is there.
 */
object WifiHold {
    private var running = false
    private var paused = false
    private var hold: ConnectivityManager.NetworkCallback? = null

    /** The service starts or stops. */
    @Synchronized fun serviceRuns(context: Context, runs: Boolean) { running = runs; apply(context) }

    /** Native mode brings up this unit's own Wi-Fi Direct group, which wants the radio for itself, or is done with it. */
    @Synchronized fun pause(context: Context, pause: Boolean) { paused = pause; apply(context) }

    private fun apply(context: Context) {
        val wanted = running && !paused
        if (wanted == (hold != null) || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        try {
            if (wanted) {
                val callback = ConnectivityManager.NetworkCallback()
                cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback)
                hold = callback
            } else {
                hold?.let { cm.unregisterNetworkCallback(it) }
                hold = null
            }
            AppLog.i("WifiHold: ${if (wanted) "asked Android to stay on the Wi-Fi" else "released"}")
        } catch (e: RuntimeException) { // Android 6.0 refuses the request.
            hold = null
            AppLog.w("WifiHold: Android refused (${e.javaClass.simpleName})")
        }
    }
}
