package com.andrerinas.openheadunit.connection.carplaynative.wireless

import android.content.Context
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import android.os.SystemClock
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.carplaynative.BoxGate
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeManager
import com.andrerinas.openheadunit.connection.carplaynative.airplay.AirPlayStorage
import com.andrerinas.openheadunit.connection.carplaynative.airplay.FakeAirPlayPhone
import com.andrerinas.openheadunit.connection.carplaynative.airplay.LogCapture
import com.andrerinas.openheadunit.connection.carplaynative.airplay.RecordingAudioSink
import com.andrerinas.openheadunit.connection.carplaynative.airplay.RecordingVideoSink
import com.andrerinas.openheadunit.connection.carplaynative.airplay.StubSigner
import com.andrerinas.openheadunit.connection.carplaynative.airplay.awaitTrue
import com.andrerinas.openheadunit.connection.carplaynative.iap2.CarPlaySong
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2Csm
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2Frame
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2Link
import com.andrerinas.openheadunit.connection.carplaynative.usb.BlockingDuplexByteStream
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtMessages
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBluetoothAdapter
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** A start waits for Wi-Fi and for the Bluetooth module. Whatever happens meanwhile, one start is left: one server, one link. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class CarPlayWirelessStartTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private var passwords: Map<String, String>
        get() = App.provide(context).settings.carPlayWifiPasswords
        set(value) { App.provide(context).settings.carPlayWifiPasswords = value }
    private val before = Thread.getAllStackTraces().keys.toSet()
    private val pool = Executors.newCachedThreadPool()
    private val log = LogCapture()
    private val links = CopyOnWriteArrayList<CarPlayModuleLink>()
    private val phones = CopyOnWriteArrayList<FakeAirPlayPhone>()
    /** How far the manager's clock runs ahead, so that a wait of seconds is over soon. */
    private val ahead = AtomicLong()
    private fun now() = SystemClock.elapsedRealtime() + ahead.get()
    @Volatile private var androidAuto = false
    private val wifi = CarPlayWirelessManager.WifiNetworkInfo(
        ipv4 = InetAddress.getByName("127.0.0.1") as Inet4Address, addresses = listOf("127.0.0.1"), ssid = "Car", passphrase = "secret-1", channel = 36,
    )
    private val manager = CarPlayWirelessManager(
        context = context, video = RecordingVideoSink(), audio = RecordingAudioSink(),
        gate = object : BoxGate {
            override fun begin(owner: String, aaSessionLive: Boolean) = true
            override fun end() = Unit
        },
        aaSessionLive = { androidAuto }, displaySize = { 1280 to 720 }, densityDpi = { 160 }, onRaiseScreen = {}, clock = ::now,
    ).also {
        // With a password saved, no own network is opened.
        passwords = mapOf("Car" to "secret-1")
        it.findSigner = { StubSigner() }
        it.findWifi = { wifi }
        it.makeModuleLink = { null }
    }

    @After fun tearDown() {
        phones.forEach { it.close() }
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

    @Test fun `a network that is joined after the last look still starts it`() {
        val looks = AtomicInteger()
        manager.findWifi = { if (looks.incrementAndGet() <= 15) null else wifi }
        assertTrue(manager.start())
        assertOneIsLeft()
    }

    /** Whether an iPhone the car does not know gets saved as known. The server takes no phone from this device itself, so over its network address. */
    private fun newPhonePairs(): Boolean {
        val folder = File(context.noBackupFilesDir, "carplay/airplay")
        val saved = { folder.listFiles().orEmpty().sortedBy { it.name }.map { it.readBytes().toList() } }
        val port = log.lines.last { it.contains("AirPlay listening on port") }.substringAfter("on port ").substringBefore(' ').toInt()
        val here = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.first { it is Inet4Address && !it.isLoopbackAddress }
        val identity = AirPlayStorage(folder).identity()
        val before = saved()
        val phone = FakeAirPlayPhone(here, port).also { phones.add(it) }
        runCatching { phone.pair(identity) }
        return saved() != before
    }

    /** Runs [then] at the moment the manager logs [line]. */
    private fun whenLogged(line: String, then: () -> Unit) {
        AppLog.LOGGER = object : AppLog.Logger {
            override fun println(priority: Int, tag: String, msg: String) {
                log.println(priority, tag, msg)
                if (msg.contains(line)) then()
            }
        }
    }

    @Test fun `a new phone may not pair before it came over Bluetooth, also not while the start goes on`() {
        var paired: Boolean? = null
        whenLogged("AirPlay listening on port") { paired = newPhonePairs() }
        assertTrue(manager.start())
        assertEquals(false, paired)
        assertFalse(newPhonePairs())
    }

    @Test fun `a new phone may not pair while the manager stops`() {
        ShadowBluetoothAdapter.setIsBluetoothSupported(false)
        assertTrue(manager.start())
        assertTrue("without any Bluetooth a phone cannot come over it first", newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        var paired: Boolean? = null
        whenLogged("session ended") { paired = newPhonePairs() }
        manager.close()
        assertEquals(false, paired)
    }

    @Test fun `a new session does not begin with the last one's song`() {
        ShadowBluetoothAdapter.setIsBluetoothSupported(false)
        assertTrue(manager.start())
        assertTrue(newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        manager.onSong(CarPlaySong(title = "Old", artist = "A", album = null, durationMs = null, art = null, playing = true, positionMs = 0, atMs = 0))
        assertEquals("Old", manager.nowPlaying.value?.title)
        manager.stopSession("the phone left")
        assertTrue(newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        assertEquals(null, manager.nowPlaying.value?.title)
    }

    /** The iPhone's end over the car's Bluetooth. */
    private class PhoneStream : BlockingDuplexByteStream {
        @Volatile var sent = 0
        @Volatile var closed = false
        override fun send(data: ByteArray) { sent += data.size }
        override fun recv(maxBytes: Int, timeoutMillis: Long): ByteArray? { Thread.sleep(20); return null }
        override fun close() { closed = true }
    }

    private fun iPhoneComes() = PhoneStream().also { links.last().onPhone!!(it) }

    @Test fun `an iPhone is not asked while the Wi-Fi's name is hidden`() {
        manager.makeModuleLink = { link(answers = true) }
        var joined = wifi.copy(ssid = "", passphrase = null)
        manager.findWifi = { joined }
        assertTrue(manager.start())
        val refused = iPhoneComes()
        assertTrue(refused.closed)
        assertEquals(0, refused.sent)

        joined = wifi
        val asked = iPhoneComes()
        assertTrue(awaitTrue { asked.sent > 0 })
        assertFalse(asked.closed)
    }

    /** An iPhone that talks iAP2 over the car's Bluetooth and offers wireless CarPlay. */
    private inner class TalkingPhone : BlockingDuplexByteStream {
        val got = CopyOnWriteArrayList<Iap2Frame>()
        /** The clock's step at each read. The server drops a phone that is silent for ten real seconds, so a long wait needs big steps. */
        @Volatile var stepMs = 100L
        @Volatile var gone = false
        /** It offers CarPlay in two messages, and each is answered with a start. */
        val offered = 2
        private val link = Iap2Link().also { it.start(false, now()) }
        private val framer = Iap2Csm.Framer()
        private var identified = false

        private fun say(frame: Iap2Frame) = link.send(Iap2Link.CONTROL_SESSION_ID, frame.encode(), now())

        @Synchronized override fun send(data: ByteArray) {
            link.feed(data, now())
            if (!identified && link.state == Iap2Link.State.Normal) { identified = true; say(Iap2Csm.build(0x1D00)) }
            while (true) {
                val event = link.pollEvent() ?: break
                if (event is Iap2Link.Event.Control) for (frame in framer.offer(event.bytes)) {
                    got += frame
                    if (frame.messageId == 0x1D01) offer.forEach { say(it) }
                }
            }
        }

        override fun recv(maxBytes: Int, timeoutMillis: Long): ByteArray? {
            Thread.sleep(1)
            ahead.addAndGet(stepMs)
            if (gone) return ByteArray(0)
            return synchronized(this) { link.advanceTime(now()); link.takeOutput().takeIf { it.isNotEmpty() } }
        }

        override fun close() = Unit

        @Synchronized fun offersAgain() = offer.forEach { say(it) }
        @Synchronized fun saysNotAvailable() = say(Iap2Csm.build(0x4E0D) { u8(0, 0) })
        @Synchronized fun asksForTheWifi() = say(Iap2Csm.build(0x5702))

        fun ids() = got.map { it.messageId }
        fun starts(): List<String> = got.filter { it.messageId == 0x4301 }.map { start ->
            val params = Iap2Csm.parseParams(start.first(1)!!)
            fun param(id: Int) = params.firstOrNull { it.id == id }?.payload
            assertEquals("Home", Iap2Csm.readString(param(0)!!))
            assertEquals("an iPhone that is told \"open\" does not come", 2, Iap2Csm.readU8(param(4)!!))
            Iap2Csm.readString(param(1)!!)
        }
    }

    private val offer = listOf(
        Iap2Csm.build(0x1D02), Iap2Csm.build(0x4E0D) { u8(0, 1) }, Iap2Csm.build(0x4E0E) { string(0, "02:00:00:00:00:01") },
        Iap2Csm.build(0x4300) { group(1) { u8(0, 1) } },
    )

    /** The iPhone comes while the unit is on the Wi-Fi "Home", for which [saved] is the password. */
    private fun comesAtHome(saved: String? = null, address: String? = null): TalkingPhone {
        passwords = saved?.let { mapOf("Home" to it) } ?: emptyMap()
        manager.makeModuleLink = { link(answers = true) }
        val here = address?.let { InetAddress.getByName(it) as Inet4Address } ?: wifi.ipv4
        manager.findWifi = { wifi.copy(ipv4 = here, ssid = "Home", passphrase = passwords["Home"]) }
        assertTrue(manager.start())
        return TalkingPhone().also { links.last().onPhone!!(it) }
    }

    @Test fun `without a saved password CarPlay starts at once, and the iPhone is not sent to a network it cannot join`() {
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().isNotEmpty() })
        assertEquals("", phone.starts().first())
        assertFalse("the iPhone was told a Wi-Fi without its password", 0x5703 in phone.ids())
        assertEquals("the user was told although the iPhone still had time", 0, log.count("did not come"))
    }

    @Test fun `an iPhone that does not come has not joined the Wi-Fi, and the user is told once`() {
        comesAtHome()
        assertTrue(awaitTrue(30_000) { log.count("did not come") == 1 })
        links.last().onPhone!!(TalkingPhone())
        assertTrue("the box is not there for the home screen", awaitTrue(30_000) { log.count("did not come") == 2 && CarPlayWirelessManager.passwordWanted.value == "Home" })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals(context.getString(R.string.carplay_wifi_password_needed, "Home"), ShadowToast.getTextOfLatestToast())
    }

    @Test fun `the password is asked for only after the iPhone stayed away, and once`() {
        val phone = comesAtHome()
        phone.stepMs = 1
        assertTrue(awaitTrue(20_000) { phone.starts().size == phone.offered })
        phone.asksForTheWifi()
        assertTrue(awaitTrue(8_000) { log.count("asks for the Wi-Fi") == 1 })
        assertEquals("an iPhone asks at every connection, also when it comes", null, CarPlayWirelessManager.passwordWanted.value)
        phone.stepMs = 100
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
        CarPlayWirelessManager.stopAskingForPassword()
        val calls = phone.starts().size
        assertTrue(awaitTrue(30_000) { phone.starts().size > calls + 2 })
        assertEquals("asked again after the user said no", null, CarPlayWirelessManager.passwordWanted.value)
    }

    @Test fun `no message covers the box that the home screen shows`() {
        val home = CoroutineScope(Dispatchers.Unconfined).launch { CarPlayWirelessManager.passwordWanted.collect {} }
        comesAtHome()
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
        assertTrue(awaitTrue { log.count("did not come") == 1 })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, ShadowToast.shownToastCount())
        home.cancel()
    }

    @Test fun `the password is no longer asked for once the iPhone came`() {
        ShadowBluetoothAdapter.setIsBluetoothSupported(false)
        comesAtHome()
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
        assertTrue(newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        assertTrue(awaitTrue { CarPlayWirelessManager.passwordWanted.value == null })
    }

    @Test fun `the password is asked for only while the iPhone that needs it is there`() {
        val phone = comesAtHome()
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
        phone.gone = true
        assertTrue("asked although the iPhone left", awaitTrue { CarPlayWirelessManager.passwordWanted.value == null })
    }

    @Test fun `a short try to reach an Android phone does not put the question off`() {
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().size == phone.offered })
        val called = now()
        androidAuto = true
        assertTrue(awaitTrue { now() - called > 5_000 })
        androidAuto = false
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
        assertTrue("asked only after ${now() - called} ms", now() - called < 70_000)
    }

    @Test fun `a question that went away without an answer comes again`() {
        comesAtHome()
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
        manager.close()
        assertTrue(awaitTrue { CarPlayWirelessManager.passwordWanted.value == null })
        assertTrue(manager.start())
        links.last().onPhone!!(TalkingPhone())
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
    }

    @Test fun `a password typed into the box reaches the iPhone, and a wrong one is told`() {
        comesAtHome()
        assertTrue(awaitTrue(30_000) { CarPlayWirelessManager.passwordWanted.value == "Home" })
        passwords = passwords + ("Home" to "typed pass 1")
        assertTrue(manager.startAgain())
        val phone = TalkingPhone().also { links.last().onPhone!!(it) }
        assertTrue(awaitTrue(20_000) { phone.starts().isNotEmpty() })
        assertTrue(phone.starts().all { it == "typed pass 1" })
        assertTrue("kept quiet", awaitTrue(30_000) { log.count("did not come") == 2 })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(context.getString(R.string.carplay_iphone_not_joined, "Home"), ShadowToast.getTextOfLatestToast())
    }

    @Test fun `an iPhone that joins the Wi-Fi only after the message is called again, and nobody new gets in by that`() {
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().size == phone.offered })
        val met = now()
        assertTrue("not called again", awaitTrue(30_000) { phone.starts().size >= phone.offered + 2 })
        assertTrue(awaitTrue(60_000) { now() - met > 6 * 60_000 })
        val calls = phone.starts().size
        assertTrue("the calls ended", awaitTrue(30_000) { phone.starts().size > calls })
        assertFalse("each call opened the door for a new phone again", newPhonePairs())
    }

    @Test fun `an iPhone that did not come is left alone while Android Auto runs, and called again after it`() {
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().size == phone.offered })
        androidAuto = true
        val since = now()
        assertTrue(awaitTrue(30_000) { now() - since > 100_000 })
        assertEquals(phone.offered, phone.starts().size)
        assertEquals(0, log.count("did not come"))
        androidAuto = false
        assertTrue("never called again", awaitTrue(30_000) { phone.starts().size > phone.offered })
    }

    @Test fun `an iPhone that speaks to us while a phone has the screen is called only after that`() {
        androidAuto = true
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { 0x5000 in phone.ids() })
        val since = now()
        assertTrue(awaitTrue(30_000) { now() - since > 100_000 })
        assertEquals("called, which ends CarPlay over the cable", 0, phone.starts().size)
        androidAuto = false
        assertTrue("never called", awaitTrue(30_000) { phone.starts().isNotEmpty() })
        assertEquals("the user was told that it stayed away, although nobody had called it", 0, log.count("did not come"))
    }

    @Test fun `a saved password that does not bring the iPhone is not kept quiet`() {
        comesAtHome(saved = "wrong pass")
        assertTrue(awaitTrue(30_000) { log.count("did not come") == 1 })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("asked for a password that is there", null, CarPlayWirelessManager.passwordWanted.value)
        assertEquals(context.getString(R.string.carplay_iphone_not_joined, "Home"), ShadowToast.getTextOfLatestToast())
    }

    @Test fun `on the iPhone's own hotspot the user is sent to another Wi-Fi`() {
        comesAtHome(address = "172.20.10.14")
        assertTrue(awaitTrue(30_000) { log.count("did not come") == 1 })
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(context.getString(R.string.carplay_iphone_own_hotspot), ShadowToast.getTextOfLatestToast())
        assertEquals("no password helps there", null, CarPlayWirelessManager.passwordWanted.value)
    }

    @Test fun `an iPhone that came is not sent to the Wi-Fi settings`() {
        ShadowBluetoothAdapter.setIsBluetoothSupported(false)
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().isNotEmpty() })
        assertTrue(newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        val since = now()
        phone.stepMs = 1_000
        assertTrue(awaitTrue(8_000) { now() - since > 60_000 })
        assertTrue("CarPlay ended during the test", manager.isLive)
        assertEquals("called although it is here", phone.offered, phone.starts().size)
        assertEquals(0, log.count("did not come"))
    }

    @Test fun `an iPhone that offers CarPlay again while it runs is not called, and called again after it`() {
        ShadowBluetoothAdapter.setIsBluetoothSupported(false)
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().size == phone.offered })
        assertTrue(newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        phone.offersAgain()
        assertTrue(awaitTrue(8_000) { log.count("CarPlay availability") == 2 })
        val since = now()
        assertTrue(awaitTrue(8_000) { now() - since > 5_000 })
        assertTrue("CarPlay ended during the test", manager.isLive)
        assertEquals("called, which ends the CarPlay that runs", phone.offered, phone.starts().size)
        manager.stopSession("the phone left")
        val again = TalkingPhone().also { links.last().onPhone!!(it) }
        assertTrue("never called again", awaitTrue(20_000) { again.starts().isNotEmpty() })
    }

    @Test fun `a new iPhone may pair when it speaks up again long after the first talk`() {
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().size == phone.offered })
        val met = now()
        assertTrue(awaitTrue(60_000) { now() - met > 6 * 60_000 })
        phone.stepMs = 1
        phone.saysNotAvailable()
        assertTrue(awaitTrue(8_000) { log.count("available=false") == 1 })
        assertTrue("turned away, although it had just spoken", newPhonePairs())
    }

    @Test fun `an iPhone that asks for the Wi-Fi is not told one without its password`() {
        val phone = comesAtHome()
        assertTrue(awaitTrue(20_000) { phone.starts().size == phone.offered })
        phone.asksForTheWifi()
        assertTrue(awaitTrue(8_000) { log.count("asks for the Wi-Fi") == 1 })
        val since = now()
        assertTrue(awaitTrue(8_000) { now() - since > 2_000 })
        assertFalse(0x5703 in phone.ids())
    }

    @Test fun `with a saved password the iPhone gets it, and never lands in the log`() {
        val phone = comesAtHome(saved = "home pass 1")
        assertTrue(awaitTrue { phone.starts().isNotEmpty() })
        assertTrue(phone.starts().all { it == "home pass 1" })
        val told = phone.got.first { it.messageId == 0x5703 }
        assertEquals("Home", Iap2Csm.readString(told.first(1)!!))
        assertEquals("home pass 1", Iap2Csm.readString(told.first(2)!!))
        assertEquals("a password in the log", 0, log.count("home pass 1"))
    }

    @Test fun `the iPhone gets the password of the Wi-Fi that is joined, not of another one`() {
        passwords = mapOf("Home" to "home pass 1", "Phone" to "hotspot pass 2")
        fun join(name: String?) = shadowOf(context.getSystemService(Context.WIFI_SERVICE) as WifiManager).setConnectionInfo(
            WifiInfo.Builder().also { b -> name?.let { b.setSsid(it.toByteArray()) } }.build())
        join("Home")
        assertEquals("home pass 1", manager.joinedWifiPassword())
        join("Phone")
        assertEquals("hotspot pass 2", manager.joinedWifiPassword())
        join("Cafe")
        assertEquals(null, manager.joinedWifiPassword())
        join(null)
        assertEquals("a hidden name", null, manager.joinedWifiPassword())
    }

    /** Wi-Fi Direct with a network that is up. Returns how often it was asked for. */
    private fun ownNetwork(): AtomicInteger {
        val asked = AtomicInteger()
        val group = mock<WifiP2pGroup>()
        whenever(group.networkName).thenReturn("DIRECT-car")
        whenever(group.passphrase).thenReturn("own pass 1")
        val direct = mock<WifiP2pManager>()
        val channel = mock<WifiP2pManager.Channel>()
        whenever(direct.initialize(any(), any(), anyOrNull())).thenAnswer { asked.incrementAndGet(); channel }
        whenever(direct.requestGroupInfo(any(), any())).thenAnswer { (it.arguments[1] as WifiP2pManager.GroupInfoListener).onGroupInfoAvailable(group) }
        shadowOf(RuntimeEnvironment.getApplication()).setSystemService(Context.WIFI_P2P_SERVICE, direct)
        return asked
    }

    @Test fun `with a password saved for any Wi-Fi no own network opens, also before one is joined`() {
        val asked = ownNetwork()
        passwords = mapOf("Home" to "home pass 1")
        manager.findWifi = { wifi.copy(ssid = "Cafe", passphrase = null) }
        assertTrue(manager.start())
        assertEquals(0, asked.get())
        manager.close()

        passwords = emptyMap()
        assertTrue(manager.start())
        assertEquals("without any password the unit opens its own", 1, asked.get())
    }

    private fun starts() = log.count("AirPlay listening on port")

    private fun assertStartedAgain(times: Int) {
        assertTrue("starts: ${starts()}", awaitTrue { starts() == times && manager.isListening })
        assertTrue(awaitTrue { alive("carplay-mdns") == 1 && alive("carplay-airplay-accept") == 1 })
    }

    @Test fun `a Wi-Fi that comes back is announced on again, also with the same address`() {
        assertTrue(manager.start())
        // Android names the network that is already joined once more when the app begins to listen.
        manager.onNetworkJoined()
        assertEquals(1, starts())

        manager.onWifiLost()
        var joined: CarPlayWirelessManager.WifiNetworkInfo? = null
        manager.findWifi = { joined }
        manager.onNetworkJoined()
        assertEquals("mobile data came up, no Wi-Fi yet", 1, starts())
        joined = wifi
        manager.onNetworkJoined()
        assertStartedAgain(2)
        manager.onNetworkJoined()
        assertEquals(2, starts())
    }

    @Test fun `a Wi-Fi joined after mobile data takes its place`() {
        val here = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.first { it is Inet4Address && !it.isLoopbackAddress }
        var joined = wifi.copy(ipv4 = here as Inet4Address, ssid = "", passphrase = null)
        manager.findWifi = { joined }
        assertTrue(manager.start())
        joined = wifi
        manager.onNetworkJoined()
        assertStartedAgain(2)
    }

    @Test fun `CarPlay goes on over a short Wi-Fi loss, and is announced again once it ends`() {
        ShadowBluetoothAdapter.setIsBluetoothSupported(false)
        assertTrue(manager.start())
        assertTrue(newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        manager.onWifiLost()
        manager.onNetworkJoined()
        assertTrue(manager.isLive)
        assertEquals(1, starts())
        manager.stopSession("the phone is gone")
        assertStartedAgain(2)
    }

    @Test fun `CarPlay that the user left stays off when the Wi-Fi comes back`() {
        ShadowBluetoothAdapter.setIsBluetoothSupported(false)
        assertTrue(manager.start())
        assertTrue(newPhonePairs())
        assertTrue(awaitTrue { manager.isLive })
        manager.onWifiLost()
        manager.stopSession(CarPlayNativeManager.USER_EXIT)
        manager.onNetworkJoined()
        Thread.sleep(300)
        assertFalse(manager.isListening)
        assertEquals(1, starts())
    }

    @Test fun `the unit's own network does not close when another Wi-Fi goes and comes`() {
        ownNetwork()
        passwords = emptyMap()
        assertTrue(manager.start())
        manager.onWifiLost()
        manager.onNetworkJoined()
        assertEquals(1, starts())
    }
}
