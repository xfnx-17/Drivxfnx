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
    @Volatile private var toldPasswordNeededFor: String? = null
    /** The iPhone is asked for its Wi-Fi once for each start: it may show a question, or hang up on it. */
    @Volatile private var askedForWifi = false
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
        askedForWifi = false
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
     * once. Without a saved password the iPhone is asked for it, see [WirelessIap2Runner].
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

    /** Drivxfnx: the iPhone gave the password of [ssid] itself. */
    private fun onPhonePassword(ssid: String, password: String) {
        com.andrerinas.openheadunit.App.provide(appContext).settings.carPlayWifiPasswords = wifiPasswords() + (ssid to password)
    }

    /** Drivxfnx: no way without the password of [ssid] worked, so the user is told, once for each network. */
    private fun onPasswordNeeded(ssid: String) {
        AppLog.w("CarPlayWireless: the iPhone did not start without the password of '$ssid'")
        if (toldPasswordNeededFor == ssid) return
        toldPasswordNeededFor = ssid
        Handler(Looper.getMainLooper()).post {
            ToastUtils.showToast(appContext, R.string.carplay_wifi_password_needed, Toast.LENGTH_LONG)
        }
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
            joined = wifi,
            mayAskForWifi = !askedForWifi,
            isLive = { isLive },
            clock = clock,
            onSong = ::onSong,
            onMetPhone = { metPhoneAtMs = clock() },
            onAskedForWifi = { askedForWifi = true },
            onPhonePassword = ::onPhonePassword,
            onPasswordNeeded = ::onPasswordNeeded,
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
            onRaiseScreen()
        }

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
     * Drivxfnx: with no password saved for the joined Wi-Fi, the iPhone is asked for it first. Without an answer CarPlay is
     * started without one, which can be enough for an iPhone that is on this Wi-Fi already.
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
        joined: WifiNetworkInfo,
        mayAskForWifi: Boolean,
        private val isLive: () -> Boolean,
        private val clock: () -> Long,
        private val onSong: (CarPlaySong?) -> Unit,
        private val onMetPhone: () -> Unit,
        private val onAskedForWifi: () -> Unit,
        private val onPhonePassword: (ssid: String, password: String) -> Unit,
        private val onPasswordNeeded: (ssid: String) -> Unit,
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
        private var wifi = joined
        private val withoutPassword = joined.passphrase.isNullOrEmpty()
        private val asksForWifi = withoutPassword && mayAskForWifi
        private var startWanted = false
        private var triesWithout = 0
        private var nextTryMs = 0L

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
                    if (startWanted) tryWithoutPassword()
                    flush()
                }
            } catch (e: IOException) {
                if (!stopped.get()) AppLog.w("CarPlayWireless: BT iAP2 ended (${e.message})")
            } catch (e: RuntimeException) {
                if (!stopped.get()) AppLog.w("CarPlayWireless: BT iAP2 failed (${e.javaClass.simpleName}: ${e.message})")
            } finally {
                runCatching { stream.close() }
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
                    if (asksForWifi) askPhoneWifi()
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
                Iap2Messages.PHONE_WIFI -> onPhoneWifi(Iap2Messages.phoneWifi(frame))
                Iap2Messages.REQUEST_WIFI_INFORMATION -> sendWifiInformation()
                Iap2Messages.PHONE_TRANSPORT_INFO -> {
                    val phoneBt = Iap2Messages.phoneBluetoothAddress(frame)
                    AppLog.i("CarPlayWireless: phone BT transport info ($phoneBt)")
                    if (wifiInfoSent < 2) {
                        wifiInfoSent++
                        sendWifiInformation()
                    }
                }
                Iap2Messages.CARPLAY_AVAILABILITY -> {
                    val wireless = runCatching { Iap2Messages.wirelessAvailable(frame) }.getOrNull()
                    AppLog.i("CarPlayWireless: CarPlay availability (wireless=$wireless)")
                    sendStartWirelessSession(force = true)
                }
                Iap2Messages.WIRELESS_CARPLAY_UPDATE -> {
                    val avail = runCatching { Iap2Messages.wirelessUpdateAvailable(frame) }.getOrNull()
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
            val asks = if (asksForWifi) listOf(Iap2Messages.ASK_PHONE_WIFI) else emptyList()
            val answers = if (asksForWifi) listOf(Iap2Messages.PHONE_WIFI) else emptyList()
            u16List(6, (WIRELESS_SENT + asks).filter { it !in omitted })
            u16List(7, (WIRELESS_RECEIVED + answers).filter { it !in omitted })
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

        private fun askPhoneWifi() {
            if (Iap2Messages.ASK_PHONE_WIFI in omitted || Iap2Messages.PHONE_WIFI in omitted) return
            AppLog.i("CarPlayWireless: no password saved for '${wifi.ssid}', asking the iPhone for it")
            onAskedForWifi()
            sendFrame(Iap2Csm.build(Iap2Messages.ASK_PHONE_WIFI))
            nextTryMs = clock() + PHONE_WIFI_WAIT_MS
        }

        /** An answer can also come late, as the iPhone's user is asked first. The password never goes to the log. */
        private fun onPhoneWifi(answer: Iap2Messages.PhoneWifi?) {
            val here = answer?.ssid == wifi.ssid
            val password = answer?.passphrase?.takeIf { here && answer.status == 0 && CarPlayWifiPasswordPolicy.isPossible(it) }
            AppLog.i("CarPlayWireless: the iPhone answered about its Wi-Fi (status=${answer?.status}, this one=$here, password=${password != null})")
            if (password == null) {
                if (triesWithout == 0) nextTryMs = 0L
                return
            }
            onPhonePassword(wifi.ssid, password)
            wifi = wifi.copy(passphrase = password)
            sendWifiInformation()
            if (startWanted && !isLive()) sendStartWirelessSession(force = true)
        }

        /** Starts CarPlay without the password: once with an empty one, once with none at all. Then the user is told. */
        private fun tryWithoutPassword() {
            if (isLive()) {
                startWanted = false
                triesWithout = 0
                return
            }
            if (!wifi.passphrase.isNullOrEmpty() || triesWithout > 2 || clock() < nextTryMs) return
            nextTryMs = clock() + TRY_WITHOUT_WAIT_MS
            when (triesWithout++) {
                0 -> sendStart("")
                1 -> sendStart(null)
                else -> onPasswordNeeded(wifi.ssid)
            }
        }

        private fun sendWifiInformation() {
            if (wifi.passphrase.isNullOrEmpty()) {
                AppLog.i("CarPlayWireless: WiFiInformation not sent, no password for '${wifi.ssid}'")
                return
            }
            AppLog.i("CarPlayWireless: sending WiFiInformation (ssid='${wifi.ssid}', ch=${wifi.channel})")
            sendFrame(Iap2Messages.wifiInformation(wifi.ssid, wifi.passphrase, wifi.channel))
        }

        private var lastStartSentMs = 0L

        private fun sendStartWirelessSession(force: Boolean = false) {
            if (withoutPassword) startWanted = true
            // The loop goes on from here, see tryWithoutPassword.
            if (wifi.passphrase.isNullOrEmpty()) return
            val now = clock()
            if (!force && startSent && now - lastStartSentMs < 2_000L) return
            startSent = true
            lastStartSentMs = now
            sendStart(wifi.passphrase)
        }

        private fun sendStart(password: String?) {
            onMetPhone()
            val msg = Iap2Messages.StartWirelessSession(
                addresses = wifi.addresses,
                port = airPlayPort,
                ssid = wifi.ssid,
                passphrase = password,
                deviceIdentifier = deviceIdMac,
                publicKey = publicKeyHex,
                sourceVersion = "320.17",
                channel = wifi.channel,
            )
            AppLog.i("CarPlayWireless: sending wireless StartSession (${wifi.addresses.joinToString(",")}:$airPlayPort, ssid='${wifi.ssid}', password=${password?.let { if (it.isEmpty()) "empty" else "yes" } ?: "none"})")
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
        const val PREFS_NAME = "carplay_wireless"
        const val KEY_BT_MAC = "generated_bt_mac"
        private const val KEY_MODULE_MAC = "module_bt_mac"
        private const val MODULE_WAIT_MS = 8_000L
        private const val BT_PACKET_BYTES = 2048
        private const val BT_PATIENCE_MS = 30_000L
        private const val PHONE_WIFI_WAIT_MS = 10_000L
        /** An iPhone that is on this Wi-Fi came within a second. */
        private const val TRY_WITHOUT_WAIT_MS = 8_000L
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
