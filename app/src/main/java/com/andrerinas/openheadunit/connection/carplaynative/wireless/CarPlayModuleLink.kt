package com.andrerinas.openheadunit.connection.carplaynative.wireless

import android.os.SystemClock
import com.andrerinas.openheadunit.connection.carplaynative.iap2.Iap2LinkFrame
import com.andrerinas.openheadunit.connection.carplaynative.usb.BlockingDuplexByteStream
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtByteChannel
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtChannelOpening
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtDaemonReachability
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtMessages
import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtPhoneLink
import com.andrerinas.openheadunit.utils.AppLog
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Drivxfnx: iAP2 over the car's own Bluetooth module, for units where Android Bluetooth opens no socket. The vendor
 * daemon dials the iPhone itself and says so in its link report; the bytes then pass through [ZbtByteChannel].
 *
 * The daemon serves one client. This one registers as an observer, so an Android Auto carrier takes the slot at once.
 */
class CarPlayModuleLink(
    private val isBusy: () -> Boolean,
    private val retryMs: Long = RETRY_MS,
    private val settleMs: Long = SETTLE_MS,
    private val openChannel: (ZbtChannelOpening, (Int, ByteArray) -> Unit, (ByteArray) -> Unit) -> ZbtByteChannel = { opening, control, rfcomm ->
        ZbtByteChannel.open(
            enableType = ENABLE_TYPE_CARPLAY, onControlFrame = control, onRfcommData = rfcomm,
            bufferRfcommData = false, opening = opening,
        )
    },
) : Closeable {

    private val running = AtomicBoolean(true)
    private val named = CountDownLatch(1)
    @Volatile private var opening: ZbtChannelOpening? = null
    @Volatile private var stream: ModuleStream? = null
    @Volatile private var nextTryAt = 0L
    @Volatile private var retryAsked = false

    /** Takes a stream to a connected iPhone. Until it is set, no iAP2 byte is sent. */
    @Volatile var onPhone: ((BlockingDuplexByteStream) -> Unit)? = null

    /** The module's own Bluetooth address, which is the one the iPhone knows this car by. */
    @Volatile var moduleMac: ByteArray? = null
        private set

    fun start() {
        Thread({ run() }, "carplay-module").apply { isDaemon = true; start() }
    }

    /** Null when the module does not answer in time, or once this link is closed. */
    fun awaitMac(timeoutMs: Long): ByteArray? {
        named.await(timeoutMs, TimeUnit.MILLISECONDS)
        return moduleMac
    }

    /** Tries the connected iPhone again now, not after the wait. Once: a link that then drops by itself waits again. */
    fun retryNow() {
        // The caller has just closed the link, but only [serve] notices that and starts the wait.
        retryAsked = stream != null
        nextTryAt = 0L
    }

    private fun run() {
        var lastProblem: String? = null
        while (running.get()) {
            val problem = try {
                serve()
            } catch (_: ZbtChannelOpening.ObserverBusy) {
                "in use by another check"
            } catch (_: ZbtChannelOpening.Cancelled) {
                "given up to Android Auto"
            } catch (e: IOException) {
                e.message ?: e.javaClass.simpleName
            }
            if (running.get() && problem != lastProblem) AppLog.i("CarPlayWireless: Bluetooth module: $problem")
            lastProblem = problem
            pause(REOPEN_MS)
        }
    }

    /** One connection to the daemon, until it ends. Returns why it ended. */
    private fun serve(): String {
        val open = ZbtDaemonReachability.observerOpening({ running.get() }, diagnostic = true) ?: return "in use by Android Auto"
        opening = open
        var linked = false
        var settledAt = 0L
        try {
            val channel = openChannel(
                open,
                { id, body ->
                    moduleAddress(id, body)?.let { moduleMac = it; named.countDown() }
                    phoneConnected(id, body)?.let { ZbtPhoneLink.onCarPlayReport(it) }
                    iPhoneLinked(id, body)?.let { now ->
                        if (now != linked) {
                            AppLog.i("CarPlayWireless: Bluetooth module: iPhone ${if (now) "connected" else "not connected"}")
                            nextTryAt = 0L
                            settledAt = SystemClock.elapsedRealtime() + settleMs
                        }
                        linked = now
                    }
                },
                { bytes -> stream?.offer(bytes) },
            )
            channel.use {
                var nextPoll = SystemClock.elapsedRealtime() + POLL_MS
                while (running.get() && !open.wasCancelled()) {
                    val now = SystemClock.elapsedRealtime()
                    if (channel.pumpOnce(now + TURN_MS) { !open.wasCancelled() } == ZbtByteChannel.Pump.ENDED) break
                    if (!linked) endStream()
                    val current = stream
                    if (current?.isClosed == true) {
                        stream = null
                        nextTryAt = if (retryAsked) 0L else SystemClock.elapsedRealtime() + retryMs
                        retryAsked = false
                    }
                    val take = onPhone
                    if (linked && stream == null && take != null && !isBusy() &&
                        SystemClock.elapsedRealtime() >= maxOf(nextTryAt, settledAt)
                    ) {
                        take(ModuleStream(channel).also { stream = it })
                    }
                    if (SystemClock.elapsedRealtime() >= nextPoll) {
                        nextPoll = SystemClock.elapsedRealtime() + POLL_MS
                        channel.requestLinkInfo()
                    }
                }
                return if (open.wasCancelled()) "given up to Android Auto" else channel.closeReason ?: "closed"
            }
        } finally {
            endStream()
            ZbtPhoneLink.onCarPlayReport(null)
            open.close()
            ZbtDaemonReachability.releaseObserver(open)
            opening = null
        }
    }

    private fun endStream() {
        stream?.end()
        stream = null
    }

    private fun pause(ms: Long) {
        val until = SystemClock.elapsedRealtime() + ms
        while (running.get() && SystemClock.elapsedRealtime() < until) Thread.sleep(PAUSE_SLICE_MS)
    }

    override fun close() {
        running.set(false)
        named.countDown()
        opening?.close()
        endStream()
    }

    /** One iAP2 link. Bytes before the iPhone's marker belong to an older link and are dropped. */
    private class ModuleStream(private val channel: ZbtByteChannel) : BlockingDuplexByteStream {
        private val received = LinkedBlockingQueue<ByteArray>()
        private val closed = AtomicBoolean(false)
        private val sync = MarkerSync()
        val isClosed: Boolean get() = closed.get()

        fun offer(bytes: ByteArray) {
            if (closed.get()) return
            val wasSynced = sync.synced
            val kept = sync.feed(bytes)
            if (!wasSynced && sync.synced) AppLog.i("CarPlayWireless: iPhone answered iAP2 over the Bluetooth module")
            if (kept.isNotEmpty()) received.put(kept)
        }

        /** The far side is gone: a reader sees the end of the stream. */
        fun end() {
            closed.set(true)
            received.offer(ByteArray(0))
        }

        override fun send(data: ByteArray) {
            if (closed.get()) throw IOException("the Bluetooth module's link closed")
            channel.sendRfcomm(data)
        }

        override fun recv(maxBytes: Int, timeoutMillis: Long): ByteArray? =
            if (closed.get()) ByteArray(0) else received.poll(timeoutMillis.coerceAtLeast(1L), TimeUnit.MILLISECONDS)

        override fun close() = end()
    }

    /** Passes everything from the first iAP2 marker on. Pure; one thread. */
    internal class MarkerSync {
        private var held = ByteArray(0)
        @Volatile var synced = false
            private set

        fun feed(bytes: ByteArray): ByteArray {
            if (synced) return bytes
            val marker = Iap2LinkFrame.DETECT_MARKER
            val all = ByteArrayOutputStream().apply { write(held); write(bytes) }.toByteArray()
            val at = (0..all.size - marker.size).firstOrNull { from -> marker.indices.all { all[from + it] == marker[it] } }
            if (at == null) {
                held = all.copyOfRange((all.size - marker.size + 1).coerceAtLeast(0), all.size)
                return ByteArray(0)
            }
            synced = true
            held = ByteArray(0)
            return all.copyOfRange(at, all.size)
        }
    }

    companion object {
        const val ENABLE_TYPE_CARPLAY = 1
        private const val PHONE_TYPE_IPHONE = 0
        private const val RETRY_MS = 15_000L

        /**
         * The car's Bluetooth app opens its music link about three seconds after the iPhone connects. An iPhone plays
         * to the newest output, so CarPlay has to come after that link or its music stays on Bluetooth, unheard.
         */
        private const val SETTLE_MS = 6_000L
        private const val REOPEN_MS = 3_000L
        private const val POLL_MS = 10_000L
        private const val TURN_MS = 1_000L
        private const val PAUSE_SLICE_MS = 100L

        /** Whether the daemon's channel to a phone is open, or null when this message does not say. */
        internal fun phoneConnected(msgId: Int, body: ByteArray): Boolean? {
            if (msgId != ZbtMessages.LINK_INFO && msgId != ZbtMessages.LINK_INFO2) return null
            return when (ZbtMessages.parse(body)?.int(3)) { 1 -> true; 0 -> false; else -> null }
        }

        /** Whether that phone is an iPhone. A connected phone of no stated type says nothing. */
        internal fun iPhoneLinked(msgId: Int, body: ByteArray): Boolean? {
            val connected = phoneConnected(msgId, body) ?: return null
            if (!connected) return false
            return ZbtMessages.parse(body)?.int(2)?.let { it == PHONE_TYPE_IPHONE }
        }

        /** The module's address from its greeting, written `021122AABBCC`. */
        internal fun moduleAddress(msgId: Int, body: ByteArray): ByteArray? {
            if (msgId != ZbtMessages.INIT_INFO) return null
            val text = ZbtMessages.parse(body)?.string(4)?.replace(":", "") ?: return null
            if (text.length != 12) return null
            return CarPlayWirelessManager.parseMac(text.chunked(2).joinToString(":"))?.takeIf { mac -> mac.any { it.toInt() != 0 } }
        }
    }
}
