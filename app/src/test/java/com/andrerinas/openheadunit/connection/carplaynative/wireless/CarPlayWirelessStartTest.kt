package com.andrerinas.openheadunit.connection.carplaynative.wireless

import android.content.Context
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.connection.carplaynative.BoxGate
import com.andrerinas.openheadunit.connection.carplaynative.airplay.LogCapture
import com.andrerinas.openheadunit.connection.carplaynative.airplay.RecordingAudioSink
import com.andrerinas.openheadunit.connection.carplaynative.airplay.RecordingVideoSink
import com.andrerinas.openheadunit.connection.carplaynative.airplay.StubSigner
import com.andrerinas.openheadunit.connection.carplaynative.airplay.awaitTrue
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtMessages
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A start waits for Wi-Fi and for the Bluetooth module. Whatever happens meanwhile, one start is left: one server, one link. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class CarPlayWirelessStartTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val before = Thread.getAllStackTraces().keys.toSet()
    private val pool = Executors.newCachedThreadPool()
    private val log = LogCapture()
    private val links = CopyOnWriteArrayList<CarPlayModuleLink>()
    private val wifi = CarPlayWirelessManager.WifiNetworkInfo(
        ipv4 = InetAddress.getByName("127.0.0.1") as Inet4Address, addresses = listOf("127.0.0.1"), ssid = "Car", passphrase = "secret-1", channel = 36,
    )
    private val manager = CarPlayWirelessManager(
        context = context, video = RecordingVideoSink(), audio = RecordingAudioSink(),
        gate = object : BoxGate {
            override fun begin(owner: String, aaSessionLive: Boolean) = true
            override fun end() = Unit
        },
        aaSessionLive = { false }, displaySize = { 1280 to 720 }, densityDpi = { 160 }, onRaiseScreen = {},
    ).also {
        // With a password typed in, no own network is opened.
        App.provide(context).settings.carPlayWifiPassword = "secret-1"
        it.findSigner = { StubSigner() }
        it.findWifi = { wifi }
        it.makeModuleLink = { null }
    }

    @After fun tearDown() {
        manager.close()
        pool.shutdownNow()
        log.close()
    }

    private fun alive(name: String) = Thread.getAllStackTraces().keys.count { it.isAlive && it !in before && it.name.startsWith(name) }

    private fun startInBackground() = pool.submit(Callable { manager.start() })

    /** A link to a module that says its address at once, or never. */
    private fun link(answers: Boolean) = CarPlayModuleLink(isBusy = { false }, openChannel = { _, control, _ ->
        if (answers) control(ZbtMessages.INIT_INFO, byteArrayOf(0x22, 12) + "021122AABBCC".toByteArray())
        throw IOException("no module in a test")
    }).also { links.add(it) }

    private fun assertOneIsLeft() {
        assertTrue(manager.isListening)
        assertEquals("servers opened", 1, log.count("AirPlay listening on port"))
        assertEquals(1, alive("carplay-airplay-accept"))
        assertEquals(1, alive("carplay-mdns"))
        manager.close()
        assertTrue(awaitTrue { alive("carplay-airplay-accept") + alive("carplay-mdns") + alive("carplay-module") == 0 })
        assertFalse(manager.isListening)
    }

    @Test fun `a start stopped while it waits for Wi-Fi opens nothing, and the next one runs alone`() {
        val asked = AtomicInteger()
        val goOn = CountDownLatch(1)
        manager.findWifi = { if (asked.incrementAndGet() == 1) goOn.await(10, TimeUnit.SECONDS); wifi }
        val first = startInBackground()
        assertTrue(awaitTrue { asked.get() == 1 })
        manager.close()
        assertFalse(manager.isListening)
        val second = startInBackground()
        Thread.sleep(200)
        goOn.countDown()
        assertFalse("the stopped start went on", first.get(10, TimeUnit.SECONDS))
        assertTrue(second.get(10, TimeUnit.SECONDS))
        assertOneIsLeft()
    }

    @Test fun `a start stopped while the Bluetooth module is silent leaves one link, also where the module answered before`() {
        manager.makeModuleLink = { link(answers = true) }
        assertTrue(manager.start())
        assertEquals("02:11:22:AA:BB:CC", context.getSharedPreferences(CarPlayWirelessManager.PREFS_NAME, Context.MODE_PRIVATE).getString("module_bt_mac", null))
        manager.close()
        log.lines.clear()
        manager.makeModuleLink = { link(answers = links.size == 2) }
        val first = startInBackground()
        assertTrue(awaitTrue { links.size == 2 && alive("carplay-module") > 0 })
        manager.close()
        val second = startInBackground()
        assertFalse("the stopped start went on", first.get(5, TimeUnit.SECONDS))
        assertTrue(second.get(5, TimeUnit.SECONDS))
        assertEquals(3, links.size)
        assertTrue("links left: ${alive("carplay-module")}", awaitTrue { alive("carplay-module") == 1 })
        assertOneIsLeft()
    }

    @Test fun `a second start while one runs opens nothing new`() {
        assertTrue(manager.start())
        assertTrue(manager.start())
        assertOneIsLeft()
    }
}
