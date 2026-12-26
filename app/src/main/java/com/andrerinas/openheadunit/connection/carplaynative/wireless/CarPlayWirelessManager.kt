package com.andrerinas.openheadunit.connection.carplaynative.wireless

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.ConnectedPhone
import com.andrerinas.openheadunit.connection.carplaybox.BoxAudioSink
import com.andrerinas.openheadunit.connection.carplaybox.BoxVideoSink
import com.andrerinas.openheadunit.connection.carplaynative.BoxGate
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeWiring
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeInfo
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeManager
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeProduct
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeSession.Phase
import com.andrerinas.openheadunit.connection.carplaynative.CarPlaySigner
import com.andrerinas.openheadunit.connection.carplaynative.SignerException
import com.andrerinas.openheadunit.connection.carplaynative.airplay.AirPlayServer
import com.andrerinas.openheadunit.connection.carplaynative.airplay.AirPlayStorage
import com.andrerinas.openheadunit.connection.carplaynative.airplay.AirPlayTouchReport
import com.andrerinas.openheadunit.connection.carplaynative.iap2.CarPlaySong
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2Csm
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2FormatException
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2Frame
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2Link
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2Messages
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2SongFeed
import com.andrerinas.openheadunit.connection.carplaynative.usb.BlockingDuplexByteStream
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.DeviceStatus
import com.andrerinas.openheadunit.utils.ToastUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native Wireless CarPlay controller:
 * - Listens for Bluetooth RFCOMM iAP2 from a paired iPhone ([CarPlayBluetoothIap2]), or takes it from the car's own
 *   Bluetooth module ([CarPlayModuleLink])
 * - Runs iAP2 MFi auth, wireless identification, Wi-Fi info (0x5703), and wireless StartSession (0x4301)
 * - Advertises `_airplay._tcp.local` via [CarPlayMdnsResponder] on the active Wi-Fi/AP interface
 * - Serves AirPlay video/audio/touch over normal Android TCP/UDP sockets ([AirPlayServer]) on port 7000
 */
class CarPlayWirelessManager(
    private val context: Context,
    private val video: BoxVideoSink,
    private val audio: BoxAudioSink,
    private val gate: BoxGate,
    /** Android Auto runs, or CarPlay over the cable. */
    private val aaSessionLive: () -> Boolean,
    private val displaySize: () -> Pair<Int, Int>,
    private val densityDpi: () -> Int,
    private val onRaiseScreen: () -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val options: () -> com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeOptions = {
        com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeOptions()
    },
) : Closeable {

    private val appContext = context.applicationContext
    private val storage = AirPlayStorage(
        File(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) appContext.noBackupFilesDir else appContext.filesDir,
            "carplay/airplay",
        ),
    )
    private val product = CarPlayNativeProduct("Open Headunit", "OpenHeadunit1,1", "Open Headunit", BuildConfig.VERSION_NAME, "1.0")

    private val running = AtomicBoolean(false)
    private val sessionLock = Any()

    /** One start at a time, so the clean-up of a start that was stopped cannot hit what the next one opens. A start blocks for seconds: [stopAll] must not take this. */
    private val startLock = Any()

    /** Guards [running], [run] and the parts a start leaves for [stopAll]. Nothing under it blocks. */
    private val runLock = Any()

    /** Moves on with every stop, so a start that still waits sees that it is no longer wanted. */
    @Volatile private var run = 0

    private val phaseFlow = MutableStateFlow<Phase>(Phase.Idle)
    val phase: StateFlow<Phase> = phaseFlow.asStateFlow()

    private val endsFlow = MutableStateFlow(0)
    val ends: StateFlow<Int> = endsFlow.asStateFlow()

    private val hostUiRequestsFlow = MutableStateFlow(0)
    /** Incremented when the user taps the OEM "Return to Car" icon inside CarPlay (`requestUI`). */
    val hostUiRequests: StateFlow<Int> = hostUiRequestsFlow.asStateFlow()

    private val videoSizeFlow = MutableStateFlow<Pair<Int, Int>?>(null)
    val videoSize: StateFlow<Pair<Int, Int>?> = videoSizeFlow.asStateFlow()

    private val nowPlayingFlow = MutableStateFlow<CarPlaySong?>(null)

    /** Drivxfnx: what the iPhone plays, null without a session or before the iPhone names a song. */
    val nowPlaying: StateFlow<CarPlaySong?> = nowPlayingFlow.asStateFlow()
    private var latestSong: CarPlaySong? = null

    /** Drivxfnx: when an iPhone last spoke to us over Bluetooth about CarPlay, see [CarPlayPairingPolicy]. */
    @Volatile private var metPhoneAtMs: Long? = null

    /** Drivxfnx: a start gave up because no Wi-Fi was joined yet. */
    @Volatile private var waitingForWifi = false

    /** Drivxfnx: the address this run announces itself on, null while it still looks for one. */
    @Volatile private var announcedOn: Inet4Address? = null

    /** Drivxfnx: the Wi-Fi went away since. What was opened on it stays dead, also when it comes back with the same address. */
    @Volatile private var wifiLost = false

    @Volatile var isLive: Boolean = false
        private set

    val isListening: Boolean get() = running.get()

    @Volatile var hasRealBluetoothMac: Boolean = true
        private set

    private var server: AirPlayServer? = null
    private var mdns: CarPlayMdnsResponder? = null
    private var bluetooth: CarPlayBluetoothIap2? = null
    @Volatile private var module: CarPlayModuleLink? = null
    @Volatile private var lastRefusal: String? = null
    /** The network, and the password it had, that the user was told about. Forgotten when a question ends without an answer. */
    @Volatile private var toldToJoin: Pair<String, String?>? = null
    /** The same for the short message, which does not come again with every new Bluetooth connection. */
    @Volatile private var messageFor: Pair<String, String?>? = null
    @Volatile private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile private var p2pManager: WifiP2pManager? = null
    @Volatile private var p2pChannel: WifiP2pManager.Channel? = null
    @Volatile private var hotspotSsid: String? = null
    @Volatile private var hotspotPassphrase: String? = null
    private var activeIap2Runner: WirelessIap2Runner? = null
    private var airPlayPort: Int = 7000
    private var sessionActive = false
    @Volatile private var promptHeld: Boolean = false
    @Volatile private var holdUntilMs: Long = 0L
    @Volatile private var targetPhoneMac: String? = null
    @Volatile private var targetPhoneUntilMs: Long = 0L

    /** Where a start gets its parts from; a test puts its own here. */
    internal var findSigner: () -> CarPlaySigner? = { CarPlayNativeWiring.signer(appContext) }
    internal var findWifi: () -> WifiNetworkInfo? = { resolveWifiNetwork() }
    internal var makeModuleLink: () -> CarPlayModuleLink? = {
        if (com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtDiscovery.snapshot().decision.evidence == null) null
        else CarPlayModuleLink(isBusy = { isLive || aaSessionLive() || isDeferred() })
    }

    private fun isDeferred(): Boolean =
        com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.DriverPlatformPolicy.shouldDeferCarPlay(
            promptHeld = promptHeld,
            nowMs = clock(),
            holdUntilMs = holdUntilMs,
        )

    /** Pauses background CarPlay probing while the driver selection dialog is on screen. */
    fun setPromptHold(held: Boolean) {
        promptHeld = held
        if (held) {
            AppLog.i("CarPlayWireless: background probe held (driver selection prompt visible)")
        }
    }

    /** Defers background CarPlay probing/AirPlay for [durationMs] (e.g. after AA pick or Cancel). */
    fun deferBackground(durationMs: Long) {
        val until = clock() + durationMs.coerceAtLeast(0L)
        if (until > holdUntilMs) holdUntilMs = until
        endTalk()
        AppLog.i("CarPlayWireless: background probe deferred for ${durationMs}ms")
    }

    /**
     * Explicitly connects to a chosen iPhone [mac] from the driver selector: clears any hold,
     * ensures the wireless listener is started, and immediately dials the phone over BT iAP2.
     */
    @SuppressLint("MissingPermission")
    fun connectToPhone(mac: String): Boolean {
        promptHeld = false
        holdUntilMs = 0L
        targetPhoneMac = mac
        targetPhoneUntilMs = clock() + com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.NativeDriverSelectionPolicy.CHOSEN_EXCLUSIVE_MS
        if (!running.get()) {
            if (!start()) return false
        } else {
            ensureWifiDirectApReady()
            nudgeReconnect()
        }
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return true
        val bt = bluetooth ?: return true
        Thread({
            val dev = runCatching {
                adapter.bondedDevices.orEmpty().firstOrNull { it.address.equals(mac, ignoreCase = true) }
            }.getOrNull()
            if (dev != null && running.get() && !isLive && !aaSessionLive() && !isDeferred()) {
                AppLog.i("CarPlayWireless: explicit BT iAP2 dial to ${dev.name ?: dev.address}")
                if (bt.connectTo(dev)) {
                    recordKnownPhone(appContext, dev.address)
                }
            }
        }, "carplay-bt-explicit").apply { isDaemon = true; start() }
        return true
    }

    /** Blocks for up to 13 seconds, so never on the main thread. False when it cannot start, or was stopped meanwhile. */
    fun start(): Boolean {
        val mine = synchronized(runLock) { if (running.compareAndSet(false, true)) run else null }
        if (mine == null) {
            if (!isLive && !aaSessionLive()) nudgeReconnect()
            return true
        }
        val started = synchronized(startLock) { start(mine) }
        // A network joined after the last look but before [waitingForWifi] was set was told to nobody, so look once more.
        return started || waitingForWifi && findWifi() != null && start()
    }

    /** Drivxfnx: for a password that changed: it decides what the iPhone is told. A running CarPlay stays. Blocks as [start] does. */
    fun startAgain(): Boolean {
        if (!isLive) close()
        return start()
    }

    private fun wanted(mine: Int) = run == mine

    /** Leaves [part] for [stopAll]. False, with [part] closed, when the start it belongs to was stopped meanwhile. */
    private fun keep(mine: Int, part: Closeable, store: () -> Unit): Boolean {
        val kept = synchronized(runLock) { wanted(mine).also { if (it) store() } }
        if (!kept) runCatching { part.close() }
        return kept
    }

    /** Ends a start that did not get through, without touching a newer one. */
    private fun giveUp(mine: Int, noWifi: Boolean = false): Boolean {
        stopLocalHotspot()
        releaseMulticastLock()
        val stopped = synchronized(runLock) {
            if (wanted(mine)) {
                waitingForWifi = noWifi
                running.set(false)
            }
            !wanted(mine)
        }
        if (stopped) AppLog.i("CarPlayWireless: stopped while it was starting")
        return false
    }

    private fun start(mine: Int): Boolean {
        val signer = findSigner()
        if (signer == null) {
            AppLog.i("CarPlayWireless: not started (no MFi identity configured)")
            return giveUp(mine)
        }
        announcedOn = null
        wifiLost = false
        // Drivxfnx: with a password saved for any network, the iPhone meets us on the joined one and no own network is opened.
        // Not only for the one joined now: after ignition none is yet.
        if (wifiPasswords().isEmpty()) startLocalHotspotIfSupported() else stopLocalHotspot()
        val wifi = waitForWifiNetwork(mine)
        if (!wanted(mine)) return giveUp(mine)
        if (wifi == null) {
            AppLog.w("CarPlayWireless: not started (no active Wi-Fi/AP IPv4 address)")
            return giveUp(mine, noWifi = true)
        }
        waitingForWifi = false
        announcedOn = wifi.ipv4
        val moduleMac = startModuleLink(mine)
        if (!wanted(mine)) return giveUp(mine)
        val (btMacBytes, hasRealBtMac) = moduleMac?.let { it to true } ?: resolveBluetoothMac()
        hasRealBluetoothMac = hasRealBtMac
        val macText = formatMac(btMacBytes)
        val identity = storage.identity()
        val publicKeyHex = hex(identity.publicKey)
        val (width, height) = displaySize()

        return try {
            val wildcard = InetAddress.getByName("0.0.0.0")
            val adapter = BluetoothAdapter.getDefaultAdapter()
            val hasBluetooth = module != null || adapter != null
            val airPlay = AirPlayServer(
                bindAddress = wildcard,
                info = CarPlayNativeInfo.config(product, macText, width, height, densityDpi(), options(), wireless = true),
                identity = identity,
                pairings = storage.pairings(),
                signer = signer,
                video = video,
                audio = audio,
                listener = WirelessAirPlayEvents(mine),
                elapsed = clock,
                acceptsPeer = { peer -> !peer.isLoopbackAddress },
                verifiedOnly = true,
                allowsPairing = { wanted(mine) && allowsNewPhone(hasBluetooth) },
            )
            airPlayPort = airPlay.start()
            if (!keep(mine, airPlay) { server = airPlay }) return giveUp(mine)
            AppLog.i("CarPlayWireless: AirPlay listening on port $airPlayPort (wifi=${wifi.ipv4.hostAddress}, ssid='${wifi.ssid}', wpa=${wifi.passphrase != null}, ch=${wifi.channel}, id=$macText, realBtMac=$hasRealBtMac)")

            acquireMulticastLock()
            val responder = CarPlayMdnsResponder(
                config = CarPlayMdnsResponder.Config(
                    displayName = product.name,
                    deviceIdMac = macText,
                    model = product.modelIdentifier,
                    pairingId = identity.pairingId,
                    publicKeyHex = publicKeyHex,
                    airPlayPort = airPlayPort,
                ),
                bindAddress = wifi.ipv4,
                onPhoneService = { svc ->
                    AppLog.i("CarPlayWireless: discovered iPhone mDNS service ${svc.instanceName} at ${svc.address.hostAddress}:${svc.port}")
                },
            )
            responder.start()
            if (!keep(mine, responder) { mdns = responder }) return giveUp(mine)

            val link = module
            if (link != null) {
                link.onPhone = { stream ->
                    onModuleIap2Connected(stream, signer, btMacBytes, macText, identity.pairingId, publicKeyHex)
                }
            } else if (adapter != null) {
                val bt = CarPlayBluetoothIap2(
                    adapter = adapter,
                    isBusy = { isLive || aaSessionLive() || isDeferred() },
                    onIap2Connected = { device, stream ->
                        onBluetoothIap2Connected(device, stream, signer, btMacBytes, hasRealBtMac, macText, identity.pairingId, publicKeyHex)
                    },
                )
                if (!keep(mine, bt) { bluetooth = bt }) return giveUp(mine)
                startBondedProbe(mine, adapter, bt)
            } else {
                AppLog.w("CarPlayWireless: no Bluetooth adapter available; mDNS/AirPlay only")
            }
            wanted(mine) || giveUp(mine)
        } catch (e: Exception) {
            AppLog.e("CarPlayWireless: start failed (${e.javaClass.simpleName}: ${e.message})", e)
            if (!wanted(mine)) return giveUp(mine)
            stopRun(mine)
            false
        }
    }

    /**
     * Drivxfnx: a network was joined, which after ignition can be long after the first start gave up. A run that announces
     * itself on another one, or on this one from before it was lost, starts anew. A live session stays, and [stopSession]
     * looks again when it ends. Blocking.
     */
    fun onNetworkJoined() {
        if (waitingForWifi) {
            AppLog.i("CarPlayWireless: Wi-Fi joined, starting now")
            start()
            return
        }
        val before = announcedOn ?: return
        // Without a name it is mobile data, or a network the iPhone cannot be sent to. The address can come later than the network.
        val now = waitForWifiNetwork(run) { it.ssid.isNotEmpty() } ?: return
        if (!wifiLost && now.ipv4 == before) return
        // The unit's own network does not go with the joined one.
        val mine = synchronized(runLock) { run.takeIf { running.get() && !isLive && hotspotSsid.isNullOrEmpty() } } ?: return
        AppLog.i("CarPlayWireless: the Wi-Fi is new, starting again on it")
        if (stopRun(mine)) start()
    }

    fun onWifiLost() {
        wifiLost = true
    }

    private fun allowsNewPhone(hasBluetooth: Boolean): Boolean {
        val allowed = CarPlayPairingPolicy.allowsNewPhone(isLive, hasBluetooth, metPhoneAtMs, clock())
        if (!allowed) AppLog.w("CarPlayWireless: a new phone may not pair now (CarPlay runs, or no iPhone came over Bluetooth)")
        return allowed
    }

    /** The song goes out only while CarPlay is up, so the home card never shows one without it. */
    internal fun onSong(song: CarPlaySong?) = synchronized(sessionLock) {
        latestSong = song
        if (isLive) nowPlayingFlow.value = song
    }

    fun onSurfaceReady(width: Int, height: Int) {
        AppLog.i("CarPlayWireless: surface ready ${width}x$height")
        server?.requestKeyframe("new surface")
    }

    fun sendTouch(contacts: List<AirPlayTouchReport.Contact>): Boolean {
        val size = videoSizeFlow.value ?: return false
        return server?.sendTouch(contacts, size.first, size.second) == true
    }

    fun sendHidReport(uid: Long, report: ByteArray): Boolean =
        server?.sendHidReport(uid, report) == true

    /** Ends the current active wireless CarPlay projection session without stopping the background listener. */
    fun stopSession(reason: String) {
        val wasActive: Boolean
        synchronized(sessionLock) {
            wasActive = sessionActive
            sessionActive = false
            isLive = false
            nowPlayingFlow.value = null
        }
        if (wasActive) {
            AppLog.i("CarPlayWireless: session ended ($reason)")
            runCatching { server?.disconnectCurrent(reason) }
            endTalk()
            runCatching { video.unhookKeyframeRequests() }
            runCatching { video.stop("CarPlay wireless ended") }
            runCatching { audio.close() }
            runCatching { gate.end() }
            videoSizeFlow.value = null
            phaseFlow.value = Phase.Idle
            endsFlow.value = endsFlow.value + 1
            mdns?.resetDiscovery()
        }
        if (reason == CarPlayNativeManager.USER_EXIT) {
            // Fully disconnect on user exit: close AirPlay, Bluetooth iAP2, mDNS, and the P2P AP
            // so the iPhone does not auto-reconnect 2 seconds later and can rejoin normal Wi-Fi.
            // Tapping "Start Wireless CarPlay" on the Home screen calls start() again cleanly.
            close()
        } else if (wasActive) {
            Thread({ onNetworkJoined() }, "carplay-wifi-again").apply { isDaemon = true; start() }
        }
    }

    fun stopAll() {
        stopRun(null)
    }

    /** With [only], stops nothing and returns false when that start is over already. */
    private fun stopRun(only: Int?): Boolean {
        val airPlay: AirPlayServer?
        val parts: List<Closeable>
        synchronized(runLock) {
            if (only != null && !wanted(only)) return false
            run++
            running.set(false)
            waitingForWifi = false
            announcedOn = null
            // Taken all at once: a start right after this one leaves its own parts here while these still close.
            airPlay = server
            parts = listOfNotNull(bluetooth, module, mdns, server)
            bluetooth = null
            module = null
            mdns = null
            server = null
        }
        releaseMulticastLock()
        // The iPhone's stream ends before the sound and the picture close, and before its network goes.
        runCatching { airPlay?.disconnectCurrent("wireless manager stopped") }
        stopSession("wireless manager stopped")
        endTalk()
        parts.forEach { runCatching { it.close() } }
        // A start that already runs uses the same own network again.
        synchronized(runLock) { if (!running.get()) stopLocalHotspot() }
        return true
    }

    /** Clears any stale BT iAP2 handoff and refreshes mDNS discovery so an idle iPhone reconnects. */
    fun nudgeReconnect() {
        AppLog.i("CarPlayWireless: nudging idle reconnect")
        endTalk()
        module?.retryNow()
        mdns?.resetDiscovery()
    }

    private fun wifiPasswords(): Map<String, String> =
        com.andrerinas.openheadunit.App.provide(appContext).settings.carPlayWifiPasswords

    internal fun joinedWifiPassword(): String? = DeviceStatus.joinedWifiName(appContext)?.let { wifiPasswords()[it] }

    /**
     * Drivxfnx: the network the iPhone can be sent to, or null. Without a name nothing is sent. The reason goes to the log
     * once. A saved password is not needed, see [WirelessIap2Runner].
     */
    private fun networkForPhone(): WifiNetworkInfo? {
        val wifi = findWifi()
        val refusal = when {
            wifi == null -> "no active Wi-Fi"
            wifi.ssid.isEmpty() -> "the Wi-Fi's name is hidden (is the location on and allowed?)"
            else -> null
        }
        if (refusal != null && refusal != lastRefusal) AppLog.w("CarPlayWireless: iPhone not asked: $refusal")
        lastRefusal = refusal
        return wifi.takeIf { refusal == null }
    }

    /**
     * Drivxfnx: the iPhone was asked and did not come, so it is not on [wifi], or it was paired anew: then it comes only
     * after it was told the password (car, 2026-12-26). The user is told once for each network and password, but not for this
     * unit's own Wi-Fi Direct, whose password the app knows. Returns whether to call the iPhone again now.
     */
    private fun onNotJoined(wifi: WifiNetworkInfo): Boolean {
        if (wifi.ssid == hotspotSsid) return false
        val ownHotspot = wifi.ipv4.hostAddress.orEmpty().startsWith(IPHONE_HOTSPOT_SUBNET)
        val told = wifi.ssid to wifi.passphrase
        if (toldToJoin == told) return !ownHotspot
        toldToJoin = told
        val known = !wifi.passphrase.isNullOrEmpty()
        AppLog.w("CarPlayWireless: the iPhone did not come to '${wifi.ssid}' (password saved=$known)")
        val ask = !known && !ownHotspot
        if (ask) {
            // Asked before the value is set: the home screen that is in front shows its box, and needs no message over it.
            val shown = passwordWantedFlow.subscriptionCount.value > 0
            passwordWantedFlow.value = wifi.ssid
            if (shown) return true
        }
        if (messageFor == told) return !ownHotspot
        messageFor = told
        val text = when {
            ownHotspot -> R.string.carplay_iphone_own_hotspot
            ask -> R.string.carplay_wifi_password_needed
            else -> R.string.carplay_iphone_not_joined
        }
        Handler(Looper.getMainLooper()).post {
            ToastUtils.showToast(appContext, appContext.getString(text, wifi.ssid), Toast.LENGTH_LONG)
        }
        return !ownHotspot
    }

    /** The iPhone that needs the password is no longer waited for. Without an answer until then, the user may be asked again. */
    private fun takeQuestionBack() {
        if (passwordWantedFlow.value != null) toldToJoin = null
        stopAskingForPassword()
    }

    /** Starts the link over the car's own Bluetooth module and returns the module's address; null where none answers. */
    private fun startModuleLink(mine: Int): ByteArray? {
        val link = makeModuleLink() ?: return null
        // Before the wait, so a stop ends the wait too.
        if (!keep(mine, link) { module = link }) return null
        link.start()
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val answer = link.awaitMac(MODULE_WAIT_MS)
        if (!wanted(mine)) return null
        // After ignition the module can answer later than this; a unit where it once did keeps to it.
        val mac = answer?.also { prefs.edit().putString(KEY_MODULE_MAC, formatMac(it)).apply() }
            ?: parseMac(prefs.getString(KEY_MODULE_MAC, null))
        if (mac == null) {
            AppLog.i("CarPlayWireless: the Bluetooth module did not answer; using Android Bluetooth")
            synchronized(runLock) { if (module === link) module = null }
            link.close()
        }
        return mac
    }

    /** The iPhone is on the car's own Bluetooth. */
    private fun onModuleIap2Connected(
        stream: BlockingDuplexByteStream,
        signer: CarPlaySigner,
        btMacBytes: ByteArray,
        macText: String,
        pairingId: String,
        publicKeyHex: String,
    ) {
        val wifi = networkForPhone()
        if (wifi == null) {
            stream.close()
            return
        }
        endTalk()
        talkTo(stream, signer, btMacBytes, macText, pairingId, publicKeyHex, wifi)
    }

    /** Ends the talk with an iPhone over Bluetooth. Its song goes with it: the next session can be another phone's. */
    private fun endTalk() {
        activeIap2Runner?.stop()
        activeIap2Runner = null
        synchronized(sessionLock) { latestSong = null }
    }

    /** Starts the talk with an iPhone over [stream], whichever Bluetooth brought it. */
    private fun talkTo(
        stream: BlockingDuplexByteStream,
        signer: CarPlaySigner,
        btMacBytes: ByteArray,
        macText: String,
        pairingId: String,
        publicKeyHex: String,
        wifi: WifiNetworkInfo,
    ) {
        val runner = WirelessIap2Runner(
            stream = stream,
            signer = signer,
            product = product,
            serialNumber = pairingId,
            btMacBytes = btMacBytes,
            includeBluetoothComponent = true,
            deviceIdMac = macText,
            publicKeyHex = publicKeyHex,
            airPlayPort = airPlayPort,
            wifi = wifi,
            isLive = { isLive },
            // A call ends the CarPlay that runs, over the cable and over Wi-Fi (car, 2026-12-25).
            mayCall = { !isLive && !aaSessionLive() && !isDeferred() },
            clock = clock,
            onSong = ::onSong,
            onMetPhone = { metPhoneAtMs = clock() },
            onNotJoined = ::onNotJoined,
            onWaitOver = ::takeQuestionBack,
        )
        activeIap2Runner = runner
        runner.start()
    }

    override fun close() = stopAll()

    @SuppressLint("MissingPermission")
    private fun onBluetoothIap2Connected(
        device: BluetoothDevice,
        stream: BlockingDuplexByteStream,
        signer: CarPlaySigner,
        btMacBytes: ByteArray,
        hasRealBtMac: Boolean,
        macText: String,
        pairingId: String,
        publicKeyHex: String,
    ) {
        endTalk()
        if (aaSessionLive() || isDeferred()) {
            AppLog.i("CarPlayWireless: BT iAP2 from ${device.address} ignored (AA active or CarPlay deferred)")
            runCatching { stream.close() }
            return
        }
        recordKnownPhone(appContext, device.address)
        val wifi = networkForPhone()
        if (wifi == null) {
            runCatching { stream.close() }
            return
        }
        talkTo(stream, signer, btMacBytes, macText, pairingId, publicKeyHex, wifi)
    }

    /** What the server of start [mine] reports. After that start was stopped it changes nothing any more. */
    private inner class WirelessAirPlayEvents(private val mine: Int) : AirPlayServer.Listener {
        override fun onControlConnectionAccepted(peer: String): Boolean {
            synchronized(sessionLock) {
                if (!wanted(mine)) return false
                if (sessionActive) return true
                if (aaSessionLive() || isDeferred() || !gate.begin("wireless $peer", aaSessionLive())) {
                    AppLog.w("CarPlayWireless: AirPlay connection from $peer refused (AA active or deferred)")
                    endTalk()
                    return false
                }
                sessionActive = true
                video.hookKeyframeRequests { reason -> server?.requestKeyframe(reason) }
                audio.open()
                isLive = true
                nowPlayingFlow.value = latestSong
                phaseFlow.value = Phase.AirPlay
            }
            return true
        }

        override fun onControlConnection(peer: String) {
            AppLog.i("CarPlayWireless: AirPlay control connection from $peer")
            ConnectedPhone.iphone = null
            onRaiseScreen()
        }

        override fun onPhoneName(name: String) { ConnectedPhone.iphone = name }

        override fun onVideoSize(width: Int, height: Int) {
            videoSizeFlow.value = width to height
        }

        override fun onStreaming() {
            AppLog.i("CarPlayWireless: streaming live!")
            phaseFlow.value = Phase.Streaming
        }

        override fun onRequestUi() {
            hostUiRequestsFlow.value = hostUiRequestsFlow.value + 1
        }

        override fun onEnded(reason: String) {
            if (wanted(mine)) stopSession(reason)
        }

        override fun onEndedBeforeSetup(reason: String) {
            if (wanted(mine)) stopSession(reason)
        }
    }

    internal data class WifiNetworkInfo(
        val ipv4: Inet4Address,
        val addresses: List<String>,
        /** Empty when Android hides it, or when this is not a joined Wi-Fi. */
        val ssid: String,
        val passphrase: String?,
        val channel: Int,
    )

    /**
     * Re-creates the Wi-Fi Direct AP if the P2P group was torn down externally (for example when
     * the Settings screen stopped the wireless stack) while [CarPlayWirelessManager] stayed armed.
     */
    private fun ensureWifiDirectApReady() {
        val current = findWifi()
        if (wifiPasswords().isNotEmpty() || current != null && !current.passphrase.isNullOrEmpty()) return
        val mine = run
        AppLog.i("CarPlayWireless: Wi-Fi Direct AP missing (current ssid='${current?.ssid ?: "none"}', wpa=${current?.passphrase != null}); recreating group before dialing")
        hotspotSsid = null
        hotspotPassphrase = null
        startLocalHotspotIfSupported()
        waitForWifiNetwork(mine)
        if (!wanted(mine)) stopLocalHotspot()
    }

    @SuppressLint("MissingPermission")
    private fun startLocalHotspotIfSupported() {
        hotspotSsid = null
        hotspotPassphrase = null
        val mgr = appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager ?: return
        val ch = mgr.initialize(appContext, Looper.getMainLooper(), null) ?: return
        p2pManager = mgr
        p2pChannel = ch

        val latch = java.util.concurrent.CountDownLatch(1)
        fun readGroup() {
            mgr.requestGroupInfo(ch) { group ->
                if (group != null && !group.networkName.isNullOrEmpty()) {
                    hotspotSsid = group.networkName
                    hotspotPassphrase = group.passphrase
                    AppLog.i("CarPlayWireless: Wi-Fi Direct AP ready (ssid='${hotspotSsid}', hasPass=${!hotspotPassphrase.isNullOrEmpty()})")
                }
                latch.countDown()
            }
        }
        try {
            // Check if a P2P group already exists, otherwise create a fresh Group Owner AP.
            mgr.requestGroupInfo(ch) { existing ->
                if (existing != null && !existing.networkName.isNullOrEmpty()) {
                    hotspotSsid = existing.networkName
                    hotspotPassphrase = existing.passphrase
                    AppLog.i("CarPlayWireless: reusing Wi-Fi Direct AP (ssid='${hotspotSsid}')")
                    latch.countDown()
                } else {
                    mgr.createGroup(
                        ch,
                        object : WifiP2pManager.ActionListener {
                            override fun onSuccess() {
                                Thread({
                                    repeat(12) {
                                        if (!hotspotSsid.isNullOrEmpty()) return@Thread
                                        try { Thread.sleep(250) } catch (_: InterruptedException) { return@Thread }
                                        mgr.requestGroupInfo(ch) { g ->
                                            if (g != null && !g.networkName.isNullOrEmpty()) {
                                                hotspotSsid = g.networkName
                                                hotspotPassphrase = g.passphrase
                                                AppLog.i("CarPlayWireless: Wi-Fi Direct AP created (ssid='${hotspotSsid}', hasPass=${!hotspotPassphrase.isNullOrEmpty()})")
                                                latch.countDown()
                                            }
                                        }
                                    }
                                    latch.countDown()
                                }, "carplay-p2p-wait").apply { isDaemon = true; start() }
                            }

                            override fun onFailure(reason: Int) {
                                AppLog.w("CarPlayWireless: Wi-Fi Direct createGroup failed (reason=$reason); checking existing group")
                                readGroup()
                            }
                        },
                    )
                }
            }
            latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Exception) {
            AppLog.w("CarPlayWireless: Wi-Fi Direct unavailable (${e.javaClass.simpleName}: ${e.message})")
        }
        // Again: a stop during the wait forgot them, and the group may have come up after it.
        p2pManager = mgr
        p2pChannel = ch
    }

    private fun stopLocalHotspot() {
        val mgr = p2pManager
        val ch = p2pChannel
        p2pManager = null
        p2pChannel = null
        if (mgr != null && ch != null) {
            runCatching { mgr.removeGroup(ch, null) }
        }
        hotspotSsid = null
        hotspotPassphrase = null
    }

    private fun waitForWifiNetwork(mine: Int, fits: (WifiNetworkInfo) -> Boolean = { true }): WifiNetworkInfo? {
        repeat(15) {
            if (!wanted(mine)) return null
            findWifi()?.takeIf(fits)?.let { return it }
            try { Thread.sleep(300) } catch (_: InterruptedException) { return null }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun resolveWifiNetwork(): WifiNetworkInfo? {
        val ifaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }.getOrNull() ?: return null
        val apSsid = hotspotSsid
        val apPass = hotspotPassphrase
        val candidates = ifaces.filter { iface ->
            runCatching { iface.isUp && !iface.isLoopback && !iface.isVirtual }.getOrDefault(false)
        }.sortedByDescending { iface ->
            val name = iface.name.lowercase(Locale.ROOT)
            when {
                !apSsid.isNullOrEmpty() && name.startsWith("p2p") -> 5
                name.startsWith("ap") || name.startsWith("swlan") -> 4
                name.startsWith("wlan") -> 3
                name.startsWith("p2p") -> 2
                else -> 1
            }
        }
        for (iface in candidates) {
            val addrs = iface.inetAddresses.toList()
            val v4 = addrs.filterIsInstance<Inet4Address>().firstOrNull { !it.isLoopbackAddress } ?: continue
            val v6 = addrs.filterIsInstance<Inet6Address>()
                .filter { !it.isLoopbackAddress && !it.isMulticastAddress }
                .mapNotNull { it.hostAddress?.substringBefore('%') }
            val allAddrs = buildList {
                v4.hostAddress?.let(::add)
                addAll(v6)
            }
            if (!apSsid.isNullOrEmpty() && iface.name.lowercase(Locale.ROOT).startsWith("p2p")) {
                val ipv4Only = listOfNotNull(v4.hostAddress)
                return WifiNetworkInfo(v4, ipv4Only, apSsid, passphrase = apPass, channel = 36)
            }
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val info = runCatching { wifiManager?.connectionInfo }.getOrNull()
            val joined = iface.name.lowercase(Locale.ROOT).startsWith("wlan")
            val channel = frequencyToChannel(info?.frequency ?: 5180)
            return WifiNetworkInfo(
                v4, allAddrs, ssid = if (joined) DeviceStatus.joinedWifiName(appContext).orEmpty() else "",
                passphrase = if (joined) joinedWifiPassword() else null, channel = channel,
            )
        }
        return null
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun resolveBluetoothMac(): Pair<ByteArray, Boolean> {
        val configured = runCatching { com.andrerinas.openheadunit.App.provide(appContext).settings.bluetoothAddress }.getOrNull()
        parseMac(configured)?.takeIf { !it.contentEquals(FAKE_BT_MAC) }?.let { return it to true }

        val helperMac = runCatching {
            com.andrerinas.openheadunit.utils.BluetoothHelper.getBluetoothMacAddress(appContext)
        }.getOrNull()
        parseMac(helperMac)?.takeIf { !it.contentEquals(FAKE_BT_MAC) }?.let { return it to true }

        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_BT_MAC, null)
        parseMac(saved)?.let { return it to false }

        val generated = ByteArray(6)
        SecureRandom().nextBytes(generated)
        generated[0] = ((generated[0].toInt() and 0xFC) or 0x02).toByte()
        prefs.edit().putString(KEY_BT_MAC, formatMac(generated)).apply()
        return generated to false
    }

    @SuppressLint("MissingPermission")
    private fun startBondedProbe(mine: Int, adapter: BluetoothAdapter, bt: CarPlayBluetoothIap2) {
        Thread({
            while (wanted(mine)) {
                if (!isLive && !aaSessionLive() && !isDeferred() && !bt.isIap2Connected && runCatching { adapter.isEnabled }.getOrDefault(false) && networkForPhone() != null) {
                    bt.registerServices()
                    val exclusiveTarget = targetPhoneMac?.takeIf { clock() < targetPhoneUntilMs }
                    val lastPhone = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LAST_PHONE_BT, null)
                    val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
                        .let { all ->
                            if (exclusiveTarget != null) all.filter { it.address.equals(exclusiveTarget, ignoreCase = true) }
                            else all
                        }
                        .sortedByDescending { dev ->
                            val uuids = runCatching { dev.uuids }.getOrNull().orEmpty().map { it.toString() }
                            CarPlayBluetoothIap2.dialOrder(uuids, dev.address.equals(lastPhone, ignoreCase = true))
                        }
                    for (dev in bonded) {
                        if (!wanted(mine) || isLive || aaSessionLive() || isDeferred() || bt.isIap2Connected) break
                        if (bt.connectTo(dev)) {
                            recordKnownPhone(appContext, dev.address)
                            break
                        }
                    }
                }
                try {
                    Thread.sleep(6_000L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "carplay-bt-probe").apply { isDaemon = true; start() }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val lock = wifiManager.createMulticastLock("openhu-carplay-mdns")
            lock.setReferenceCounted(false)
            lock.acquire()
            multicastLock = lock
        }
    }

    private fun releaseMulticastLock() {
        runCatching { multicastLock?.takeIf { it.isHeld }?.release() }
        multicastLock = null
    }

    /**
     * Drives iAP2 over a Bluetooth RFCOMM stream for Wireless CarPlay:
     * MFi Auth + Identification (Bluetooth + VehicleInfo + CarPlay components) + WiFiInformation (0x5703) + StartSession (0x4301).
     *
     * Drivxfnx: with no password saved for the joined Wi-Fi, CarPlay is started without one. An iPhone that is on this Wi-Fi
     * already does not need it (car, 2026-12-25), but one that was paired anew does, see [onNotJoined].
     */
    private class WirelessIap2Runner(
        private val stream: BlockingDuplexByteStream,
        private val signer: CarPlaySigner,
        private val product: CarPlayNativeProduct,
        private val serialNumber: String,
        private val btMacBytes: ByteArray,
        private val includeBluetoothComponent: Boolean,
        private val deviceIdMac: String,
        private val publicKeyHex: String,
        private val airPlayPort: Int,
        private val wifi: WifiNetworkInfo,
        private val isLive: () -> Boolean,
        private val mayCall: () -> Boolean,
        private val clock: () -> Long,
        private val onSong: (CarPlaySong?) -> Unit,
        private val onMetPhone: () -> Unit,
        private val onNotJoined: (WifiNetworkInfo) -> Boolean,
        private val onWaitOver: () -> Unit,
    ) {
        // Drivxfnx: Bluetooth can fall to a few KB a second and stop for seconds. Small packets let the ACKs through between
        // the pieces of a cover, and a phone that really left ends the stream itself.
        private val link = Iap2Link(Iap2Link.Config(maxPacketLen = BT_PACKET_BYTES, patienceMs = BT_PATIENCE_MS))
        private val songs = Iap2SongFeed(link, clock) { if (!stopped.get()) onSong(it) }
        private val framer = Iap2Csm.Framer()
        private val stopped = AtomicBoolean(false)
        private var thread: Thread? = null
        private var omitted: Set<Int> = emptySet()
        private var retriedIdentify = false
        private var wifiInfoSent = 0
        private var startSent = false
        private var awaitedSinceMs = 0L
        /** False while another phone has the screen: an iPhone that nobody called did not stay away. */
        private var called = false

        fun start() {
            thread = Thread({ run() }, "carplay-bt-iap2-ctrl").apply { isDaemon = true; start() }
        }

        fun stop() {
            if (!stopped.compareAndSet(false, true)) return
            runCatching { stream.close() }
            thread?.interrupt()
        }

        private fun run() {
            try {
                // On Bluetooth RFCOMM, send the detect marker and negotiate as accessory.
                link.start(initiateNegotiate = true, clock())
                flush()
                while (!stopped.get()) {
                    val chunk = stream.recv(4096, 250L)
                    if (stopped.get()) break
                    val now = clock()
                    when {
                        chunk == null -> Unit
                        chunk.isEmpty() -> { link.feedEof(); break }
                        else -> link.feed(chunk, now)
                    }
                    link.advanceTime(now)
                    drain()
                    if (awaitedSinceMs != 0L) checkArrival(now)
                    flush()
                }
            } catch (e: IOException) {
                if (!stopped.get()) AppLog.w("CarPlayWireless: BT iAP2 ended (${e.message})")
            } catch (e: RuntimeException) {
                if (!stopped.get()) AppLog.w("CarPlayWireless: BT iAP2 failed (${e.javaClass.simpleName}: ${e.message})")
            } finally {
                runCatching { stream.close() }
                // Also after a stop: only this thread asks, so nothing it asked for is left behind.
                onWaitOver()
                // Nothing keeps the song true without this link. A stopped runner may already have a successor.
                if (!stopped.get()) onSong(null)
            }
        }

        private fun drain() {
            while (true) {
                val event = link.pollEvent() ?: return
                when (event) {
                    is Iap2Link.Event.Control -> {
                        val frames = try { framer.offer(event.bytes) } catch (e: Iap2FormatException) {
                            AppLog.w("CarPlayWireless: iAP2 framing error (${e.message})")
                            stop()
                            return
                        }
                        for (frame in frames) onFrame(frame)
                    }
                    is Iap2Link.Event.FileTransfer -> songs.onFile(event.bytes)
                    is Iap2Link.Event.Dead -> {
                        AppLog.i("CarPlayWireless: BT iAP2 link closed (${event.error?.text ?: "eof"})")
                        // CarPlay itself can go on, and the card must not keep a song that is over.
                        if (!stopped.get()) onSong(null)
                        stop()
                        return
                    }
                }
            }
        }

        private fun onFrame(frame: Iap2Frame) {
            when (frame.messageId) {
                Iap2Messages.REQUEST_CERTIFICATE -> {
                    val cert = try { signer.certificate() } catch (e: SignerException) {
                        AppLog.w("CarPlayWireless: MFi cert failed (${e.message})")
                        stop()
                        return
                    }
                    sendFrame(Iap2Messages.certificate(cert))
                }
                Iap2Messages.REQUEST_CHALLENGE -> {
                    val challenge = Iap2Messages.challenge(frame) ?: return
                    val sig = try { signer.sign(challenge) } catch (e: SignerException) {
                        AppLog.w("CarPlayWireless: MFi sign failed (${e.message})")
                        stop()
                        return
                    }
                    sendFrame(Iap2Messages.response(sig))
                }
                Iap2Messages.AUTHENTICATION_SUCCEEDED -> AppLog.i("CarPlayWireless: BT iAP2 authentication succeeded")
                Iap2Messages.AUTHENTICATION_FAILED -> {
                    AppLog.w("CarPlayWireless: BT iAP2 authentication failed")
                    stop()
                }
                Iap2Messages.START_IDENTIFICATION -> sendFrame(buildWirelessIdentification())
                Iap2Messages.IDENTIFICATION_ACCEPTED -> {
                    AppLog.i("CarPlayWireless: BT iAP2 identification accepted")
                    onMetPhone()
                    if (Iap2Messages.START_NOW_PLAYING !in omitted) sendFrame(Iap2Messages.startNowPlaying())
                }
                Iap2Messages.NOW_PLAYING_UPDATE -> songs.onUpdate(frame)
                Iap2Messages.IDENTIFICATION_REJECTED -> {
                    val rej = runCatching { Iap2Messages.rejection(frame) }.getOrNull()
                    if (!retriedIdentify && rej != null && rej.messageIds.isNotEmpty() && rej.otherParams.isEmpty()) {
                        retriedIdentify = true
                        omitted = rej.messageIds
                        AppLog.i("CarPlayWireless: retrying BT identification without ${omitted.joinToString(",") { Iap2Messages.hexId(it) }}")
                        sendFrame(buildWirelessIdentification())
                    } else {
                        AppLog.w("CarPlayWireless: BT iAP2 identification rejected")
                    }
                }
                Iap2Messages.REQUEST_WIFI_INFORMATION -> sendWifiInformation(asked = true)
                Iap2Messages.PHONE_TRANSPORT_INFO -> {
                    val phoneBt = Iap2Messages.phoneBluetoothAddress(frame)
                    AppLog.i("CarPlayWireless: phone BT transport info ($phoneBt)")
                    if (wifiInfoSent < 2) {
                        wifiInfoSent++
                        sendWifiInformation(asked = false)
                    }
                }
                Iap2Messages.CARPLAY_AVAILABILITY -> {
                    val wireless = runCatching { Iap2Messages.wirelessAvailable(frame) }.getOrNull()
                    AppLog.i("CarPlayWireless: CarPlay availability (wireless=$wireless)")
                    sendStartWirelessSession(force = true)
                }
                Iap2Messages.WIRELESS_CARPLAY_UPDATE -> {
                    val avail = runCatching { Iap2Messages.wirelessUpdateAvailable(frame) }.getOrNull()
                    // Also "not available": an iPhone said that and came 0.1 s later, minutes after its last word (car, 2026-12-25).
                    onMetPhone()
                    AppLog.i("CarPlayWireless: WirelessCarPlayUpdate available=$avail")
                    if (avail == true) sendStartWirelessSession(force = false)
                }
                else -> AppLog.i("CarPlayWireless: BT iAP2 message ${Iap2Messages.hexId(frame.messageId)}")
            }
        }

        private fun buildWirelessIdentification(): Iap2Frame = Iap2Csm.build(Iap2Messages.IDENTIFICATION_INFORMATION) {
            string(0, product.name)
            string(1, product.modelIdentifier)
            string(2, product.manufacturer)
            string(3, serialNumber)
            string(4, product.firmwareVersion)
            string(5, product.hardwareVersion)
            u16List(6, WIRELESS_SENT.filter { it !in omitted })
            u16List(7, WIRELESS_RECEIVED.filter { it !in omitted })
            u8(8, 0)
            u16(9, 0)
            string(12, "en")
            string(13, "en")
            if (includeBluetoothComponent) {
                group(17) {
                    u16(0, 0xF0F1)
                    string(1, "Bluetooth")
                    void(2)
                    bytes(3, btMacBytes)
                }
            }
            group(20) {
                u16(0, 0xF0F2)
                string(1, "VehicleInfo")
                u8(2, 0)
                bytes(3, btMacBytes)
                string(6, product.name)
            }
            group(24) {
                u16(0, 0xF0F0)
                string(1, "CarPlay")
                void(2)
                void(4)
            }
        }

        private fun checkArrival(now: Long) {
            if (isLive()) {
                awaitedSinceMs = 0L
                onWaitOver()
                return
            }
            if (now - awaitedSinceMs < ARRIVAL_WAIT_MS) return
            awaitedSinceMs = now
            // Not looked at in between: Android Auto's search tries to connect for a moment again and again.
            if (!mayCall()) called = false
            // An iPhone that joins the Wi-Fi after its call has run out comes only when it is called again (car, 2026-12-25).
            if (!called || onNotJoined(wifi)) callPhone()
        }

        private fun sendWifiInformation(asked: Boolean) {
            val password = wifi.passphrase
            if (password.isNullOrEmpty()) {
                // An empty one does not bring an iPhone that was paired anew (car, 2026-12-26), so nothing is sent.
                if (asked) AppLog.i("CarPlayWireless: the iPhone asks for the Wi-Fi, and no password is saved for '${wifi.ssid}'")
                return
            }
            AppLog.i("CarPlayWireless: sending WiFiInformation (ssid='${wifi.ssid}', ch=${wifi.channel}, asked=$asked)")
            sendFrame(Iap2Messages.wifiInformation(wifi.ssid, password, wifi.channel))
        }

        private var lastStartSentMs = 0L

        private fun sendStartWirelessSession(force: Boolean = false) {
            val now = clock()
            if (!force && startSent && now - lastStartSentMs < 2_000L) return
            startSent = true
            lastStartSentMs = now
            onMetPhone()
            callPhone()
        }

        /** Only the phone's own word counts as meeting it. Calling it again must not let a new phone pair for longer. */
        private fun callPhone() {
            // Set also when it may not be called now: [checkArrival] then calls it later.
            awaitedSinceMs = clock()
            if (!mayCall()) return
            called = true
            val msg = Iap2Messages.StartWirelessSession(
                addresses = wifi.addresses,
                port = airPlayPort,
                ssid = wifi.ssid,
                passphrase = wifi.passphrase,
                deviceIdentifier = deviceIdMac,
                publicKey = publicKeyHex,
                sourceVersion = "320.17",
                channel = wifi.channel,
            )
            AppLog.i("CarPlayWireless: sending wireless StartSession (${wifi.addresses.joinToString(",")}:$airPlayPort, ssid='${wifi.ssid}', password=${!wifi.passphrase.isNullOrEmpty()})")
            sendFrame(msg.frame())
        }

        private fun sendFrame(frame: Iap2Frame) {
            link.send(Iap2Link.CONTROL_SESSION_ID, frame.encode(), clock())
        }

        private fun flush() {
            val out = link.takeOutput()
            if (out.isNotEmpty()) stream.send(out)
        }
    }

    companion object {
        internal val passwordWantedFlow = MutableStateFlow<String?>(null)

        /**
         * Drivxfnx: the Wi-Fi whose password the home screen asks for, or null. An iPhone that was called did not come there, and
         * no password is saved for it.
         */
        val passwordWanted: StateFlow<String?> = passwordWantedFlow.asStateFlow()

        /** The user closed the box, with a password or without one. */
        fun stopAskingForPassword() {
            passwordWantedFlow.value = null
        }

        const val PREFS_NAME = "carplay_wireless"
        const val KEY_BT_MAC = "generated_bt_mac"
        private const val KEY_MODULE_MAC = "module_bt_mac"
        private const val MODULE_WAIT_MS = 8_000L
        private const val BT_PACKET_BYTES = 2048
        private const val BT_PATIENCE_MS = 30_000L
        /** An iPhone that is on this Wi-Fi comes within a second. The rest is for one that still joins it. */
        private const val ARRIVAL_WAIT_MS = 40_000L
        /** Every iPhone hands out addresses from here in its Personal Hotspot. CarPlay did not start over it (car, 2026-12-25). */
        private const val IPHONE_HOTSPOT_SUBNET = "172.20.10."
        const val KEY_LAST_PHONE_BT = "last_phone_bt"
        const val KEY_PROVEN_PHONES = "proven_carplay_phones"
        val FAKE_BT_MAC = byteArrayOf(0x02, 0x00, 0x00, 0x00, 0x00, 0x00)

        fun lastPhoneMac(context: Context): String? =
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_PHONE_BT, null)

        fun knownPhoneMacs(context: Context): Set<String> {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val set = prefs.getStringSet(KEY_PROVEN_PHONES, emptySet()).orEmpty().toMutableSet()
            prefs.getString(KEY_LAST_PHONE_BT, null)?.takeIf { it.isNotBlank() }?.let { set.add(it) }
            return set
        }

        fun recordKnownPhone(context: Context, mac: String) {
            if (mac.isBlank()) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val updated = prefs.getStringSet(KEY_PROVEN_PHONES, emptySet()).orEmpty().toMutableSet()
            updated.add(mac)
            prefs.edit()
                .putString(KEY_LAST_PHONE_BT, mac)
                .putStringSet(KEY_PROVEN_PHONES, updated)
                .apply()
        }

        val WIRELESS_SENT = listOf(
            Iap2Messages.START_NOW_PLAYING, Iap2Messages.STOP_NOW_PLAYING,
            Iap2Messages.START_COMMUNICATIONS, Iap2Messages.STOP_COMMUNICATIONS,
            Iap2Messages.START_CALL_STATE, Iap2Messages.STOP_CALL_STATE,
            Iap2Messages.START_HID, Iap2Messages.ACCESSORY_HID_REPORT, Iap2Messages.STOP_HID,
            Iap2Messages.CARPLAY_START_SESSION,
            Iap2Messages.WIFI_INFORMATION,
        )

        val WIRELESS_RECEIVED = listOf(
            Iap2Messages.NOW_PLAYING_UPDATE,
            Iap2Messages.COMMUNICATIONS_UPDATE,
            Iap2Messages.CALL_STATE_UPDATE,
            Iap2Messages.DEVICE_HID_REPORT,
            Iap2Messages.CARPLAY_AVAILABILITY,
            Iap2Messages.WIRELESS_CARPLAY_UPDATE,
            Iap2Messages.PHONE_TRANSPORT_INFO,
            Iap2Messages.REQUEST_WIFI_INFORMATION,
        )

        fun formatMac(mac: ByteArray): String =
            mac.joinToString(":") { "%02X".format(Locale.US, it.toInt() and 0xff) }

        fun parseMac(text: String?): ByteArray? {
            if (text.isNullOrBlank()) return null
            val parts = text.trim().split(':', '-')
            if (parts.size != 6) return null
            return try {
                ByteArray(6) { parts[it].toInt(16).toByte() }
            } catch (_: NumberFormatException) {
                null
            }
        }

        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xff) }

        fun frequencyToChannel(freqMhz: Int): Int = when {
            freqMhz in 2412..2472 -> (freqMhz - 2407) / 5
            freqMhz == 2484 -> 14
            freqMhz in 5170..5825 -> (freqMhz - 5000) / 5
            else -> 36
        }
    }
}
