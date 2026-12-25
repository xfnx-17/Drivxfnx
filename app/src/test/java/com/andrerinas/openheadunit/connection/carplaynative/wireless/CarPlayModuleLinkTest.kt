package com.andrerinas.openheadunit.connection.carplaynative.wireless

import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2LinkFrame
import com.andrerinas.openheadunit.connection.carplaynative.usb.BlockingDuplexByteStream
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtByteChannel
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtDaemonReachability
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtFraming
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtMessages
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtPhoneLink
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [28])
class CarPlayModuleLinkTest {

    private val marker = Iap2LinkFrame.DETECT_MARKER
    private val toApp = PipedOutputStream()
    private val fromApp = ByteArrayOutputStream()
    private val streams = LinkedBlockingQueue<BlockingDuplexByteStream>()
    private var link: CarPlayModuleLink? = null

    @After fun tearDown() { link?.close(); runCatching { toApp.close() } }

    private fun linkInfo(type: Int, connected: Int) =
        ZbtMessages.varintField(1, 260) + ZbtMessages.varintField(2, type) + ZbtMessages.varintField(3, connected)

    private fun initInfo(mac: String) = byteArrayOf(0x22, mac.length.toByte()) + mac.toByteArray()

    private fun say(id: Int, body: ByteArray) { toApp.write(ZbtFraming.encodeFrame(body, id)); toApp.flush() }

    private fun startLink(settleMs: Long = 0L, retryMs: Long = 0L): CarPlayModuleLink {
        val source = PipedInputStream(toApp, 65536)
        return CarPlayModuleLink(isBusy = { false }, retryMs = retryMs, settleMs = settleMs, openChannel = { _, control, rfcomm ->
            ZbtByteChannel(source = source, sink = fromApp, onControlFrame = control, onRfcommData = rfcomm, onClose = null, bufferRfcommData = false)
        }).also { it.onPhone = { stream -> streams.put(stream) }; link = it; it.start() }
    }

    private fun nextStream() = streams.poll(5, TimeUnit.SECONDS)

    @Test fun `only an open channel to an iPhone counts`() {
        assertEquals(true, CarPlayModuleLink.iPhoneLinked(ZbtMessages.LINK_INFO, linkInfo(0, 1)))
        assertEquals(false, CarPlayModuleLink.iPhoneLinked(ZbtMessages.LINK_INFO, linkInfo(2, 1)))
        assertEquals(false, CarPlayModuleLink.iPhoneLinked(ZbtMessages.LINK_INFO, linkInfo(0, 0)))
        assertNull(CarPlayModuleLink.iPhoneLinked(ZbtMessages.LINK_INFO, ZbtMessages.varintField(3, 1)))
        assertNull(CarPlayModuleLink.iPhoneLinked(ZbtMessages.INIT_INFO, linkInfo(0, 1)))
    }

    @Test fun `the module's address is read from its greeting`() {
        assertEquals("02:11:22:AA:BB:CC", CarPlayWirelessManager.formatMac(CarPlayModuleLink.moduleAddress(ZbtMessages.INIT_INFO, initInfo("021122AABBCC"))!!))
        assertNull(CarPlayModuleLink.moduleAddress(ZbtMessages.INIT_INFO, initInfo("000000000000")))
        assertNull(CarPlayModuleLink.moduleAddress(ZbtMessages.INIT_INFO, initInfo("18")))
    }

    @Test fun `bytes of an older link are dropped, also when the marker comes in two parts`() {
        val sync = CarPlayModuleLink.MarkerSync()
        assertEquals(0, sync.feed(byteArrayOf(0xFF.toByte(), 0x5A, 0, 23)).size)
        assertEquals(0, sync.feed(byteArrayOf(9) + marker.copyOfRange(0, 3)).size)
        assertArrayEquals(marker + byteArrayOf(7), sync.feed(marker.copyOfRange(3, 6) + byteArrayOf(7)))
        assertArrayEquals(byteArrayOf(8), sync.feed(byteArrayOf(8)))
    }

    @Test fun `an iPhone gets one stream, and a new one after it leaves and returns`() {
        val link = startLink()
        say(ZbtMessages.INIT_INFO, initInfo("021122AABBCC"))
        assertNotNull(link.awaitMac(5_000))
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        val first = nextStream()!!
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        assertNull(first.recv(100, 50))
        say(ZbtMessages.RFCOMM_DATA, byteArrayOf(1, 2, 3))
        say(ZbtMessages.RFCOMM_DATA, marker)
        assertArrayEquals(marker, first.recv(100, 5_000))
        first.send(byteArrayOf(5))
        assertTrue(fromApp.size() > 0)
        assertNull(streams.poll())
        say(ZbtMessages.LINK_INFO, linkInfo(0, 0))
        assertEquals(0, first.recv(100, 5_000)!!.size)
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        assertNotNull(nextStream())
    }

    @Test fun `a new iPhone waits for the car's own music link, also when asked to hurry`() {
        val link = startLink(settleMs = 6_000)
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        link.retryNow()
        assertNull(streams.poll(500, TimeUnit.MILLISECONDS))
        // The test clock stands still until it is moved.
        ShadowSystemClock.advanceBy(Duration.ofMillis(5_900))
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        assertNull(streams.poll(500, TimeUnit.MILLISECONDS))
        ShadowSystemClock.advanceBy(Duration.ofMillis(200))
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        assertNotNull(nextStream())
    }

    @Test fun `asked to hurry it tries a dropped iPhone at once, but only that one time`() {
        val link = startLink(retryMs = 15_000)
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        nextStream()!!.close()
        link.retryNow()
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        val second = nextStream()
        assertNotNull("the wait of 15 s was not skipped", second)
        second.close()
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        assertNull(streams.poll(500, TimeUnit.MILLISECONDS))
        ShadowSystemClock.advanceBy(Duration.ofMillis(15_000))
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        assertNotNull(nextStream())
    }

    @Test fun `closing ends the wait for the module's address`() {
        val link = startLink()
        val waited = java.util.concurrent.Executors.newSingleThreadExecutor().submit<ByteArray?> { link.awaitMac(60_000) }
        Thread.sleep(100)
        link.close()
        assertNull(waited.get(2, TimeUnit.SECONDS))
    }

    @Test fun `an Android phone gets no stream, and Android Auto takes the slot`() {
        startLink()
        say(ZbtMessages.LINK_INFO, linkInfo(2, 1))
        assertNull(streams.poll(500, TimeUnit.MILLISECONDS))
        assertEquals(ZbtPhoneLink.Answer.PHONE, ZbtPhoneLink.read())
        say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
        val stream = nextStream()!!
        val claim = ZbtDaemonReachability.claimCarrier()
        try {
            say(ZbtMessages.LINK_INFO, linkInfo(0, 1))
            assertEquals(0, stream.recv(100, 5_000)!!.size)
            assertFalse(ZbtDaemonReachability.carrierLive())
        } finally {
            claim.close()
        }
    }
}
