package com.andrerinas.openheadunit.utils

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlin.coroutines.resume

/**
 * Drivxfnx: writes what this unit's WiFi is doing right now into the log, so a log exported
 * while another app (e.g. ZLink) runs wireless Android Auto shows which network it created:
 * WiFi Direct group (name, band, owner, clients) or hotspot, and the interfaces with addresses.
 * The passphrase itself is never logged, only whether one exists and its length.
 */
object WifiSnapshot {
    private const val TAG = "WifiSnapshot"

    suspend fun log(context: Context) {
        try {
            AppLog.i("$TAG: interfaces: ${interfaces()}")
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifi != null) {
                AppLog.i("$TAG: WiFi ${if (wifi.isWifiEnabled) "on" else "off"}, hotspot ${apState(wifi)}, " +
                    "5 GHz ${if (Build.VERSION.SDK_INT >= 21) wifi.is5GHzBandSupported else "unknown"}, " +
                    "station ${station(wifi)}")
            }
            val group = withTimeoutOrNull(2_000) { p2pGroup(context) }
            AppLog.i("$TAG: WiFi Direct group: ${group ?: "none reported (or no permission/timeout)"}")
        } catch (e: Exception) {
            AppLog.w("$TAG: snapshot failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun interfaces(): String = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .joinToString { nif ->
                val v4 = nif.inetAddresses.toList().filterIsInstance<Inet4Address>().joinToString("/") { it.hostAddress ?: "?" }
                "${nif.name}(${v4.ifEmpty { "no IPv4" }})"
            }.ifEmpty { "none up" }
    } catch (e: Exception) { "unreadable: ${e.message}" }

    /** Hidden WifiManager.getWifiApState(): 13 = enabled, 11 = disabled. */
    private fun apState(wifi: WifiManager): String = try {
        when (wifi.javaClass.getMethod("getWifiApState").invoke(wifi) as Int) {
            13 -> "ON"; 12 -> "enabling"; 11 -> "off"; 10 -> "disabling"; 14 -> "failed"; else -> "unknown"
        }
    } catch (e: Exception) { "unknown" }

    /** The joined network's frequency; Android tells it from version 5 on. */
    fun frequencyMhz(info: WifiInfo): Int? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) info.frequency else null

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun station(wifi: WifiManager): String = try {
        val info = wifi.connectionInfo
        if (info == null || info.networkId == -1) "not connected"
        else "connected ssid=${info.ssid} ${frequencyMhz(info) ?: "?"} MHz"
    } catch (e: Exception) { "unknown" }

    @SuppressLint("MissingPermission")
    private suspend fun p2pGroup(context: Context): String? = suspendCancellableCoroutine { cont ->
        val p2p = context.applicationContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        if (p2p == null) { cont.resume("WiFi Direct not available"); return@suspendCancellableCoroutine }
        try {
            val channel = p2p.initialize(context.applicationContext, Looper.getMainLooper(), null)
            p2p.requestGroupInfo(channel) { g ->
                val text = g?.let {
                    val freq = if (Build.VERSION.SDK_INT >= 29) " ${it.frequency} MHz" else ""
                    val pass = it.passphrase
                    "name='${it.networkName}'$freq owner=${if (it.isGroupOwner) "this unit" else it.owner?.deviceName} " +
                        "interface=${it.`interface`} clients=${it.clientList.size} " +
                        "passphrase=${if (pass.isNullOrEmpty()) "not visible to this app" else "${pass.length} chars"}"
                }
                if (cont.isActive) cont.resume(text)
            }
        } catch (e: SecurityException) {
            if (cont.isActive) cont.resume("no permission (${e.message})")
        }
    }
}
