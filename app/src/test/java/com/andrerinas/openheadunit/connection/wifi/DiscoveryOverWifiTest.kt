package com.andrerinas.openheadunit.connection.wifi

import android.content.Context
import android.content.ContextWrapper
import android.net.ConnectivityManager
import android.net.DhcpInfo
import android.net.LinkAddress
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import com.andrerinas.openheadunit.utils.NetworkAddresses
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.mockito.kotlin.any
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetAddress
import java.net.Socket

/** An iPhone on the cable brings a network that Android prefers. The search for the Android phone must go over the Wi-Fi all the same. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class DiscoveryOverWifiTest {

    private val wifi = mock(Network::class.java)
    private val iphone = mock(Network::class.java)
    private val cm = mock(ConnectivityManager::class.java)
    private val wifiManager = mock(WifiManager::class.java)
    private val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = when (name) {
            Context.CONNECTIVITY_SERVICE -> cm
            Context.WIFI_SERVICE -> wifiManager
            else -> super.getSystemService(name)
        }
    }

    private fun joined(address: String, prefix: Int) {
        network(iphone, NetworkCapabilities.TRANSPORT_ETHERNET, "172.20.10.13", 28)
        network(wifi, NetworkCapabilities.TRANSPORT_WIFI, address, prefix)
        `when`(cm.allNetworks).thenReturn(arrayOf(iphone, wifi))
        `when`(cm.activeNetwork).thenReturn(iphone)
    }

    private fun network(which: Network, transport: Int, address: String, prefix: Int) {
        val caps = mock(NetworkCapabilities::class.java)
        `when`(caps.hasTransport(transport)).thenReturn(true)
        val own = mock(LinkAddress::class.java)
        `when`(own.address).thenReturn(InetAddress.getByName(address))
        `when`(own.prefixLength).thenReturn(prefix)
        val link = mock(LinkProperties::class.java)
        `when`(link.linkAddresses).thenReturn(listOf(own))
        `when`(cm.getNetworkCapabilities(which)).thenReturn(caps)
        `when`(cm.getLinkProperties(which)).thenReturn(link)
    }

    private fun bind(ip: String) = Socket().use { NetworkAddresses.station(context)?.bind(it, ip) }

    @Test fun `a phone on the Wi-Fi is called over the Wi-Fi`() {
        joined("10.62.226.98", 24)
        bind("10.62.226.250")
        verify(wifi).bindSocket(any<Socket>())
    }

    @Test fun `addresses outside the Wi-Fi are left to Android`() {
        joined("10.62.226.98", 24)
        // This unit itself, its own Wi-Fi Direct group, the iPhone, the next subnet.
        for (ip in listOf("127.0.0.1", "192.168.49.1", "172.20.10.1", "10.62.227.250")) bind(ip)
        verify(wifi, never()).bindSocket(any<Socket>())
        joined("192.168.0.20", 28)
        bind("192.168.0.40")
        verify(wifi, never()).bindSocket(any<Socket>())
    }

    @Test fun `a network that was just lost does not end the search`() {
        joined("10.62.226.98", 24)
        doThrow(IOException("no such network")).`when`(wifi).bindSocket(any<Socket>())
        bind("10.62.226.250")
    }

    @Test fun `the search asks the phone over the Wi-Fi`() {
        joined("127.0.0.2", 8)
        `when`(wifiManager.dhcpInfo).thenReturn(DhcpInfo().apply { gateway = 0x0100007f }) // 127.0.0.1
        val search = NetworkDiscovery(context, object : NetworkDiscovery.Listener {
            override fun onServiceFound(ip: String, port: Int, socket: Socket?) { socket?.close() }
            override fun onScanFinished(wasOneShot: Boolean) = Unit
        })
        search.startScan(oneShot = true)
        try {
            verify(wifi, timeout(5_000).atLeastOnce()).bindSocket(any<Socket>())
        } finally {
            search.stop()
        }
    }
}
