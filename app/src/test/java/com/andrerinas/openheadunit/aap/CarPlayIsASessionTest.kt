package com.andrerinas.openheadunit.aap

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Looper
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayLive
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeManager
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeSession.Phase
import com.andrerinas.openheadunit.connection.carplaynative.MfiChipStore
import com.andrerinas.openheadunit.connection.carplaynative.wireless.CarPlayWirelessManager
import com.andrerinas.openheadunit.connection.wifi.WifiHold
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherManager
import com.andrerinas.openheadunit.connection.wifi.WifiLauncherMode
import com.andrerinas.openheadunit.connection.wifi.direct.StationStandDown
import com.andrerinas.openheadunit.media.YouTubeHandoff
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.SettingsRestoreHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.after
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doReturn
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.timeout
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Parts written for Android Auto must not take a running CarPlay for "nothing is connected". */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class CarPlayIsASessionTest {

    private val app: Context = RuntimeEnvironment.getApplication()
    private val launcher = mock(WifiLauncherManager::class.java)
    private val wireless = mock(CarPlayWirelessManager::class.java)
    private val service = mock(AapService::class.java, CALLS_REAL_METHODS).also { made ->
        doReturn(app).`when`(made).applicationContext
        // Mockito skips the constructor, so the fields these paths read are put in by hand.
        set(made, "wifiLauncherManager", launcher)
        set(made, "serviceScope", CoroutineScope(Dispatchers.IO))
        set(made, "carPlayNativeLazy", lazyOf<CarPlayNativeManager?>(null))
        set(made, "carPlayWirelessLazy", lazyOf<CarPlayWirelessManager?>(wireless))
        set(made, "hctWppOwnerDelegate", lazy<com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.hct.HctWppOwner> { error("not used here") })
    }
    private val instance = AapService::class.java.getDeclaredField("instance").apply { isAccessible = true }
    private val watching = YouTubeHandoff::class.java.getDeclaredField("context").apply { isAccessible = true }

    private fun set(on: AapService, name: String, value: Any) =
        AapService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(on, value)

    private fun carPlay(phase: Phase?) {
        `when`(wireless.isLive).thenReturn(phase != null)
        `when`(wireless.phase).thenReturn(MutableStateFlow(phase ?: Phase.Idle))
    }

    @Before fun setUp() { instance.set(null, service) }

    @After fun tearDown() {
        instance.set(null, null)
        watching.set(YouTubeHandoff, null)
    }

    @Test fun `the settings screen leaves the network alone while CarPlay runs or connects`() {
        for (phase in listOf(Phase.Streaming, Phase.AirPlay)) {
            carPlay(phase)
            service.onSettingsScreenChanged(inForeground = true)
        }
        verify(launcher, never()).stop()
        carPlay(null)
        service.onSettingsScreenChanged(inForeground = true)
        verify(launcher).stop()
    }

    private fun search(mode: WifiLauncherMode, running: Boolean) {
        App.provide(app).settings.wifiConnectionMode = mode
        `when`(launcher.activeMode).thenReturn(mode)
        `when`(launcher.activeIsStarted).thenReturn(running)
        doAnswer { `when`(launcher.activeIsStarted).thenReturn(false) }.`when`(launcher).stop()
    }

    private fun visitSettings() {
        service.onSettingsScreenChanged(inForeground = true)
        service.onSettingsScreenChanged(inForeground = false)
    }

    @Test fun `the search for an Android phone goes on after a look at the settings`() {
        carPlay(null)
        search(WifiLauncherMode.AUTO, running = true)
        visitSettings()
        visitSettings() // Opened again at once, before the search is back.
        verify(launcher, timeout(5_000)).setActiveFromSettings(true, true, false)
    }

    @Test fun `a look at the settings starts no search that was not running, and none in Native mode`() {
        carPlay(null)
        search(WifiLauncherMode.AUTO, running = false)
        visitSettings()
        search(WifiLauncherMode.NATIVE, running = true)
        visitSettings()
        verify(launcher, after(2_500).never()).setActiveFromSettings(true, true, false)
    }

    @Test fun `the unit asks Android to stay on its Wi-Fi as long as the service runs`() {
        // An iPhone on the cable brings a network of its own. Android then left the Wi-Fi after 30 s, and Android Auto with it.
        val cm = mock(ConnectivityManager::class.java)
        doReturn(cm).`when`(service).getSystemService(Context.CONNECTIVITY_SERVICE)
        fun call(name: String) = AapService::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(service)
        call("registerNetworkMonitor")
        val request = ArgumentCaptor.forClass(NetworkRequest::class.java)
        val hold = ArgumentCaptor.forClass(ConnectivityManager.NetworkCallback::class.java)
        verify(cm).requestNetwork(request.capture() ?: NetworkRequest.Builder().build(), hold.capture() ?: ConnectivityManager.NetworkCallback())
        assertTrue(request.value.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
        assertFalse("a hotspot without internet counts too", request.value.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
        call("unregisterNetworkMonitor")
        verify(cm).unregisterNetworkCallback(hold.value)
    }

    @Test fun `a unit that refuses the request for the Wi-Fi still starts`() {
        val cm = mock(ConnectivityManager::class.java)
        doReturn(cm).`when`(service).getSystemService(Context.CONNECTIVITY_SERVICE)
        `when`(cm.requestNetwork(any(NetworkRequest::class.java) ?: NetworkRequest.Builder().build(),
            any(ConnectivityManager.NetworkCallback::class.java) ?: ConnectivityManager.NetworkCallback())).thenThrow(SecurityException("Android 6.0"))
        for (name in listOf("registerNetworkMonitor", "unregisterNetworkMonitor"))
            AapService::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(service)
    }

    @Test fun `a unit that hosts its own Wi-Fi Direct group is not kept on another Wi-Fi meanwhile`() {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun requests() = shadowOf(cm).networkCallbacks.size
        val before = requests()
        WifiHold.serviceRuns(app, true)
        try {
            assertEquals(before + 1, requests())
            StationStandDown.standDown(app)
            assertEquals(before, requests())
            StationStandDown.restore(app)
            assertEquals("the group is gone", before + 1, requests())
        } finally {
            WifiHold.serviceRuns(app, false)
        }
        assertEquals(before, requests())
        StationStandDown.standDown(app)
        StationStandDown.restore(app)
        assertEquals("the service is gone", before, requests())
    }

    @Test fun `CarPlay over the cable takes the screen, so nobody calls the iPhone over Bluetooth meanwhile`() {
        val wired = mock(CarPlayNativeManager::class.java)
        set(service, "carPlayNativeLazy", lazyOf<CarPlayNativeManager?>(wired))
        assertFalse(service.screenTaken())
        `when`(wired.isLive).thenReturn(true)
        assertTrue(service.screenTaken())
    }

    @Test fun `CarPlay that the user stopped on the cable does not come back over Wi-Fi`() {
        val wired = mock(CarPlayNativeManager::class.java)
        `when`(wired.isLive).thenReturn(true)
        set(service, "carPlayNativeLazy", lazyOf<CarPlayNativeManager?>(wired))
        CarPlayLive.stopByUser()
        // First Wi-Fi: once the cable is free, the iPhone would be called over Bluetooth.
        inOrder(wireless, wired).apply {
            verify(wireless).stopSession(CarPlayNativeManager.USER_EXIT)
            verify(wired).stop(CarPlayNativeManager.USER_EXIT)
        }
    }

    /** The unit's own Apple chip is known, and wireless CarPlay with it is [on]. */
    private fun wirelessCarPlay(on: Boolean) {
        App.provide(app).settings.apply { carPlayNativeEnabled = true; carPlayWirelessChip = on }
        MfiChipStore.save(app, MfiChipStore.Location("/dev/i2c-1", 0x10))
    }

    @Test fun `after the user stopped CarPlay the phone bar listens for the iPhone again`() {
        wirelessCarPlay(on = true)
        service.listenForIPhone()
        verify(wireless, timeout(5_000)).start()
    }

    @Test fun `a tap on the phone bar while an iPhone is awaited does not cut off its talk`() {
        wirelessCarPlay(on = true)
        `when`(wireless.isListening).thenReturn(true)
        service.listenForIPhone()
        Thread.sleep(300)
        verify(wireless, never()).start()
    }

    @Test fun `without wireless CarPlay nobody listens for an iPhone`() {
        wirelessCarPlay(on = false)
        service.listenForIPhone()
        Thread.sleep(300)
        verify(wireless, never()).start()
    }

    /** Runs what is posted to the main thread until [done], for five seconds at most. */
    private fun awaitOnMain(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    /** Restores a backup while the service runs, as on the first screen of a new installation. */
    private fun restoreBackup(change: () -> Unit) {
        val settings = App.provide(app).settings
        val before = SettingsRestoreHandler.capture(app, settings)
        change()
        SettingsRestoreHandler.apply(app, settings, before, emptySet())
    }

    @Test fun `a restored backup with CarPlay on listens for the iPhone without a restart`() {
        restoreBackup {
            wirelessCarPlay(on = true)
            App.provide(app).settings.projectionPlatform = Settings.ProjectionPlatform.BOTH
        }
        verify(wireless, timeout(5_000)).start()
    }

    @Test fun `a restored backup without CarPlay ends the wait for the iPhone`() {
        restoreBackup { wirelessCarPlay(on = false) }
        verify(wireless, timeout(5_000)).close()
        verify(wireless, never()).start()
    }

    @Test fun `CarPlay is stopped off the main thread, and before Android Auto takes the network again`() {
        // The last goodbye to the iPhone needs the network, and closing may remove the Wi-Fi Direct group both share.
        val order = CopyOnWriteArrayList<String>()
        doAnswer { order.add("CarPlay closed, on main=${Looper.myLooper() == Looper.getMainLooper()}") }.`when`(wireless).close()
        doAnswer { order.add("Android Auto") }.`when`(launcher).setActiveFromSettings(anyBoolean(), anyBoolean(), anyBoolean())
        App.provide(app).settings.connectionModes = setOf(Settings.ConnectionMode.WIFI)
        search(WifiLauncherMode.AUTO, running = true)
        restoreBackup {
            wirelessCarPlay(on = false)
            App.provide(app).settings.externalBtZbtTransport = !App.provide(app).settings.externalBtZbtTransport
        }
        awaitOnMain { order.size == 2 }
        assertEquals(listOf("CarPlay closed, on main=false", "Android Auto"), order.toList())
    }

    @Test fun `a service that ended while CarPlay was being stopped is not started again`() {
        val closed = CountDownLatch(1)
        doAnswer { instance.set(null, null); closed.countDown() }.`when`(wireless).close()
        App.provide(app).settings.connectionModes = setOf(Settings.ConnectionMode.WIFI)
        restoreBackup {
            wirelessCarPlay(on = false)
            App.provide(app).settings.externalBtZbtTransport = !App.provide(app).settings.externalBtZbtTransport
        }
        assertTrue(closed.await(5, TimeUnit.SECONDS))
        val end = System.currentTimeMillis() + 500
        awaitOnMain { System.currentTimeMillis() > end }
        assertNull(shadowOf(app as Application).nextStartedService)
    }

    @Test fun `a restored backup starts no wait for an iPhone beside Android Auto`() {
        @Suppress("UNCHECKED_CAST")
        val state = CommManager::class.java.getDeclaredField("_connectionState").apply { isAccessible = true }
            .get(App.provide(app).commManager) as MutableStateFlow<CommManager.ConnectionState>
        for (busy in listOf(CommManager.ConnectionState.Connecting, CommManager.ConnectionState.TransportStarted)) {
            state.value = busy
            restoreBackup {
                wirelessCarPlay(on = true)
                App.provide(app).settings.projectionPlatform = Settings.ProjectionPlatform.BOTH
            }
        }
        verify(wireless, after(500).never()).start()
        state.value = CommManager.ConnectionState.Disconnected()
        restoreBackup { }
        verify(wireless, timeout(5_000)).start()
    }

    @Test fun `a failed Android Auto try does not end the watch that pauses the iPhone`() {
        val failedTry = CommManager.ConnectionState.Disconnected(settingsRetryOwner = mock(CommManager.ConnectionState.Disconnected::class.java).also {
            `when`(it.acceptsSettingsRestart(org.mockito.kotlin.any())).thenReturn(true)
        })
        val ended = AapService::class.java.getDeclaredMethod("onDisconnected", CommManager.ConnectionState.Disconnected::class.java).apply { isAccessible = true }
        watching.set(YouTubeHandoff, app)
        carPlay(Phase.Streaming)
        assertEquals(CarPlayLive.State.CONNECTED, CarPlayLive.state())
        ended.invoke(service, failedTry)
        assertNotNull("nothing pauses the iPhone any more", watching.get(YouTubeHandoff))
        carPlay(null)
        ended.invoke(service, failedTry)
        assertNull(watching.get(YouTubeHandoff))
    }
}
