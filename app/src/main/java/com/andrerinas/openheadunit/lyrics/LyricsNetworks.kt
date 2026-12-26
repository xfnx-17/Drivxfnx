package com.andrerinas.openheadunit.lyrics

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.annotation.RequiresApi
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.lyrics.LyricsNetworkPolicy.Candidate
import com.andrerinas.openheadunit.lyrics.LyricsNetworkPolicy.Transport
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.DeviceStatus

/** Platform side of [LyricsNetworkPolicy]: reads ConnectivityManager. */
object LyricsNetworks {
    private const val TAG = "Lyrics"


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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return null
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

    @RequiresApi(Build.VERSION_CODES.LOLLIPOP)
    private fun transportOf(caps: NetworkCapabilities): Transport = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> Transport.VPN
        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> Transport.BLUETOOTH
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Transport.CELLULAR
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Transport.ETHERNET
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Transport.WIFI
        else -> Transport.OTHER
    }

    /** LRCLIB, Open-Meteo and OpenStreetMap ask every app to name itself. No unit or person is named. LRC.RED asks for more: [LrcRedClient.USER_AGENT]. */
    const val USER_AGENT = "Drivxfnx/${BuildConfig.VERSION_NAME}"

    /** Opens [url] over [network] when given, else over the system default. */
    fun open(url: java.net.URL, network: Network?, userAgent: String = USER_AGENT): java.net.HttpURLConnection =
        ((if (network != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) network.openConnection(url)
        else url.openConnection()) as java.net.HttpURLConnection).apply { setRequestProperty("User-Agent", userAgent) }

    /** The link back that LRC.RED asks for wherever its lyrics are shown. */
    fun openLrcRed(context: Context) {
        try {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(LrcRedClient.SITE))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            AppLog.w("$TAG: no browser for ${LrcRedClient.SITE}: ${e.message}")
        }
    }

    /** Opens this unit's Wi-Fi settings, to join the phone's hotspot. False if the unit has no such screen. */
    fun openWifiSettings(context: Context): Boolean =
        DeviceStatus.openSettings(context, android.provider.Settings.ACTION_WIFI_SETTINGS)
            .also { if (it) AppLog.i("$TAG: opened Wi-Fi settings to join the phone's hotspot") }
}
