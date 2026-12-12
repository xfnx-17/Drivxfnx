package com.andrerinas.openheadunit.lyrics

/**
 * Which network a lyrics request should use.
 *
 * In Native wireless the head unit's WiFi is busy hosting Android Auto and has no internet; the
 * internet comes from elsewhere, typically the phone's Bluetooth tethering (PAN). Android may still
 * route an app's traffic to a network without internet, so requests are bound to a network that
 * Android has checked really reaches the internet (VALIDATED).
 */
object LyricsNetworkPolicy {

    enum class Transport { BLUETOOTH, CELLULAR, ETHERNET, WIFI, VPN, OTHER }

    /** One network as ConnectivityManager reports it. [handle] is the platform Network. */
    data class Candidate(
        val handle: Any?,
        val transport: Transport,
        val hasInternet: Boolean,
        val validated: Boolean,
        val isDefault: Boolean,
    ) {
        val usable get() = hasInternet && validated
    }

    /** Preference when the default network can't reach the internet. */
    private val order = listOf(Transport.BLUETOOTH, Transport.CELLULAR, Transport.ETHERNET, Transport.WIFI, Transport.VPN, Transport.OTHER)

    /** The network to use, or null when none is known to reach the internet. */
    fun pick(candidates: List<Candidate>): Candidate? {
        val usable = candidates.filter { it.usable }
        return usable.firstOrNull { it.isDefault }
            ?: usable.minByOrNull { order.indexOf(it.transport) }
    }

    /** A Bluetooth network that is up but not (yet) checked to reach the internet. */
    fun bluetoothWithoutInternet(candidates: List<Candidate>): Boolean =
        candidates.any { it.transport == Transport.BLUETOOTH && !it.usable }
}
