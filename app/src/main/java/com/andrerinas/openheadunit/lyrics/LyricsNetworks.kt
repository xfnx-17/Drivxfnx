package com.andrerinas.openheadunit.lyrics

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.lyrics.LyricsNetworkPolicy.Candidate
import com.andrerinas.openheadunit.lyrics.LyricsNetworkPolicy.Transport
import com.andrerinas.openheadunit.utils.AppLog

/** Platform side of [LyricsNetworkPolicy]: reads ConnectivityManager and Bluetooth. */
object LyricsNetworks {
    private const val TAG = "Lyrics"

    /** Hidden BluetoothProfile.PAN constant (5); getProfileProxy accepts it on all versions. */
    private const val PROFILE_PAN = 5

    /** Every network Android knows, as candidates. Empty below Android 5 (no per-network API). */
    @Suppress("DEPRECATION")
    fun snapshot(context: Context): List<Candidate> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return emptyList()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return emptyList()
        val default = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) cm.activeNetwork else null
        return try {
            cm.allNetworks.mapNotNull { n ->
                val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
                Candidate(
                    handle = n,
                    transport = transportOf(caps),
                    hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                    validated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                    else caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                    isDefault = n == default,
                )
            }
        } catch (e: Exception) {
            AppLog.w("$TAG: could not list networks: ${e.message}")
            emptyList()
        }
    }

    /** The network lyrics requests should be bound to, or null (then the system default is used). */
    fun pick(context: Context): Pair<Network, Transport>? {
        val c = LyricsNetworkPolicy.pick(snapshot(context)) ?: return null
        return (c.handle as? Network ?: return null) to c.transport
    }

    fun describe(list: List<Candidate>): String =
        if (list.isEmpty()) "none" else list.joinToString { c ->
            c.transport.name.lowercase() + (if (c.isDefault) "*" else "") +
                (if (c.hasInternet) "+internet" else "") + (if (c.validated) "+validated" else "")
        }

    fun label(context: Context, t: Transport): String = context.getString(when (t) {
        Transport.BLUETOOTH -> R.string.lyrics_net_bluetooth
        Transport.CELLULAR -> R.string.lyrics_net_cellular
        Transport.ETHERNET -> R.string.lyrics_net_ethernet
        Transport.WIFI -> R.string.lyrics_net_wifi
        Transport.VPN -> R.string.lyrics_net_vpn
        Transport.OTHER -> R.string.lyrics_net_other
    })

    private fun transportOf(caps: NetworkCapabilities): Transport = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> Transport.BLUETOOTH
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
        else -> Transport.OTHER
    }

    /**
     * Opens this unit's Bluetooth settings, where the paired phone's "Internet access" switch is
     * (Android has no public link to one device's page). False if the unit has no such screen.
     */
    fun openBluetoothSettings(context: Context): Boolean = try {
        context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        AppLog.i("$TAG: opened Bluetooth settings for 'Internet access'")
        true
    } catch (e: ActivityNotFoundException) {
        AppLog.w("$TAG: this unit has no Bluetooth settings screen to open")
        false
    } catch (e: SecurityException) {
        AppLog.w("$TAG: Bluetooth settings could not be opened: ${e.message}")
        false
    }

    /**
     * Writes to the log whether this unit's Android Bluetooth stack can do PAN (Bluetooth
     * tethering) at all, and what is connected. Many head units run car Bluetooth on a separate
     * module (ZLink, FYT...) that Android's own Bluetooth knows nothing about.
     */
    @Suppress("DEPRECATION", "MissingPermission")
    fun logPanSupport(context: Context) {
        try {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter == null) {
                AppLog.i("$TAG: Bluetooth PAN check: this unit's Android has no Bluetooth adapter, so tethering over Bluetooth can't work here")
                return
            }
            val bonded = try { adapter.bondedDevices?.map { it.name ?: it.address } } catch (e: SecurityException) { null }
            AppLog.i("$TAG: Bluetooth PAN check: adapter ${if (adapter.isEnabled) "on" else "OFF"}, " +
                "name='${try { adapter.name } catch (e: SecurityException) { "?" }}', " +
                "paired=${bonded ?: "unknown (no permission)"}")
            val asked = adapter.getProfileProxy(context.applicationContext, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    val connected = try { proxy.connectedDevices.map { it.name ?: it.address } } catch (e: Exception) { null }
                    AppLog.i("$TAG: Bluetooth PAN check: PAN profile is supported; tethering connections now: " +
                        (connected ?: "unknown (no permission)"))
                    adapter.closeProfileProxy(PROFILE_PAN, proxy)
                }
                override fun onServiceDisconnected(profile: Int) = Unit
            }, PROFILE_PAN)
            if (!asked) AppLog.i("$TAG: Bluetooth PAN check: PAN profile NOT supported by this unit's Android Bluetooth stack")
        } catch (e: Exception) {
            AppLog.w("$TAG: Bluetooth PAN check failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
