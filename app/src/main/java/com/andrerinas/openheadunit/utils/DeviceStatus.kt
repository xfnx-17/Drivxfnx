package com.andrerinas.openheadunit.utils

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.andrerinas.openheadunit.connection.wifi.DhcpGatewayFormat
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.LocalHotspotPolicy
import java.nio.ByteOrder

/**
 * Drivxfnx: the radio states the dashboard, its quick settings and the lyrics hint read, in one
 * place. Each call can be an IPC round trip: call from a background thread where it repeats.
 */
object DeviceStatus {

    fun wifiEnabled(context: Context): Boolean = try {
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true
    } catch (e: Exception) { false }

    /** Null when this unit's Android has no Bluetooth adapter. */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun bluetoothEnabled(): Boolean? = try {
        BluetoothAdapter.getDefaultAdapter()?.let { it.isEnabled }
    } catch (e: Exception) { false }

    /** This unit is on a Wi-Fi network (the phone's hotspot, normally). */
    @Suppress("DEPRECATION")
    fun wifiJoined(context: Context): Boolean = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            cm?.allNetworks?.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true } == true
        else cm?.getNetworkInfo(ConnectivityManager.TYPE_WIFI)?.isConnected == true
    } catch (e: Exception) { false }

    /** The exact name of the Wi-Fi network this unit has joined, or null: none, or Android hides it (location off or not allowed). */
    @Suppress("DEPRECATION")
    fun joinedWifiName(context: Context): String? = try {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        LocalHotspotPolicy.cleanSsid(wifi?.connectionInfo?.ssid)?.takeUnless { it.isEmpty() || it == "<unknown ssid>" || it == "0x" }
    } catch (e: Exception) { null }

    /**
     * The name of the Wi-Fi network this unit is on, when the phone at [phoneIp] is the one providing
     * it, else null. Android tells the name only with the location allowed and on.
     */
    @Suppress("DEPRECATION")
    fun phoneHotspotName(context: Context, phoneIp: String): String? = try {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val gateway = wifi?.dhcpInfo?.let { DhcpGatewayFormat.toDottedQuad(it.gateway, ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN) }
        if (gateway == phoneIp) wifi.connectionInfo?.ssid else null
    } catch (e: Exception) { null }

    /** The head unit maker's own Bluetooth app, or null. Lists the installed apps: off the main thread. */
    fun makerBluetoothApp(context: Context): BluetoothAppPolicy.App? {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0 }
            .map { BluetoothAppPolicy.App(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.activityInfo.name) }
        return BluetoothAppPolicy.pick(apps)
    }

    /** Opens [app]'s own screen. False (and logged) if it will not start. */
    fun openApp(context: Context, app: BluetoothAppPolicy.App): Boolean = try {
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setClassName(app.packageName, app.activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        AppLog.w("DeviceStatus: cannot open ${app.packageName}/${app.activity}: ${e.message}")
        false
    }

    /** Opens a system settings screen. False (and logged) if this unit doesn't have it. */
    fun openSettings(context: Context, action: String): Boolean = try {
        context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        AppLog.w("DeviceStatus: cannot open $action: ${e.message}")
        false
    }
}
