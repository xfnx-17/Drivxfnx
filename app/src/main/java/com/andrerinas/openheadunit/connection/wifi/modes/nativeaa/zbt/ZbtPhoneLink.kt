package com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt

import android.os.SystemClock
import java.net.Socket

/**
 * Drivxfnx: asks the vendor Bluetooth daemon whether a phone is connected to its module, for the
 * dashboard's Bluetooth icon.
 *
 * Read-only. It never sends RequestInit or RequestReconn, which act on the module: it reads the
 * link state the daemon sends to every new client, and only if that does not come asks for it once
 * with LinkInfoRequest. A phone counts when it is linked or connected for calls.
 * The daemon serves one client at a time, so the socket is closed as soon as the answer is in. It registers as a diagnostic observer, so a Native AA carrier or the route
 * discovery takes the slot back at once, and it leaves the route caches alone.
 */
object ZbtPhoneLink {

    enum class Answer {
        PHONE, NO_PHONE,
        /** It accepted the connection and said nothing about a phone: probably serving another client. */
        SILENT,
        /** Nothing accepted the connection. */
        REFUSED,
        /** Drivxfnx itself is using the daemon. */
        BUSY,
    }

    private const val BUDGET_MS = 6_000L
    private const val MAX_FRAMES = 32
    /** After "no phone linked", how long the hands-free report that normally follows may take. */
    private const val HANDS_FREE_WAIT_MS = 500
    private const val GIVE_WAY_TRIES = 50
    private const val GIVE_WAY_SLEEP_MS = 20L

    // What the Native AA carrier heard on its open connection, null until it has. Beside that
    // connection this must not open another.
    @Volatile private var carrierLinked: Boolean? = null
    @Volatile private var carrierHandsFree: Boolean? = null

    fun onCarrierOpened() {
        carrierLinked = null
        carrierHandsFree = null
    }

    /** A null says nothing about that kind of connection. */
    fun onCarrierReport(linked: Boolean? = null, handsFree: Boolean? = null) {
        linked?.let {
            // The phone left: an earlier hands-free report may be about that same phone.
            if (!it && carrierLinked == true) carrierHandsFree = null
            carrierLinked = it
        }
        handsFree?.let { carrierHandsFree = it }
    }

    /** Drivxfnx: what the wireless CarPlay link hears while it holds the daemon's one slot; null when it does not. */
    @Volatile private var carPlayLinked: Boolean? = null

    fun onCarPlayReport(linked: Boolean?) {
        carPlayLinked = linked
    }

    private fun carrierAnswer(): Answer = when {
        !ZbtDaemonReachability.carrierLive() -> Answer.BUSY
        carrierLinked == true || carrierHandsFree == true -> Answer.PHONE
        carrierLinked == false -> Answer.NO_PHONE
        else -> Answer.BUSY
    }

    /** The read in progress, so [giveWay] can end it. */
    @Volatile private var reading: ZbtChannelOpening? = null

    /** Ends a read in progress, for a check the user started. True once its slot is free; false when none was running. */
    fun giveWay(): Boolean {
        val current = reading ?: return false
        current.close()
        repeat(GIVE_WAY_TRIES) {
            if (reading !== current) return true
            Thread.sleep(GIVE_WAY_SLEEP_MS)
        }
        return reading !== current
    }

    /** Blocking, up to [BUDGET_MS] and a socket timeout: call it off the main thread. */
    fun read(
        keepGoing: () -> Boolean = { true },
        socketFactory: () -> Socket = { Socket() },
    ): Answer {
        val opening = try {
            ZbtDaemonReachability.observerOpening(keepGoing, diagnostic = true)
        } catch (_: ZbtChannelOpening.ObserverBusy) {
            return when (carPlayLinked) { true -> Answer.PHONE; false -> Answer.NO_PHONE; null -> Answer.BUSY }
        } ?: return carrierAnswer()
        reading = opening
        try {
            var linked: Boolean? = null
            var handsFree: Boolean? = null
            val socket = socketFactory()
            val channel = ZbtByteChannel.open(
                onControlFrame = { msgId, body ->
                    val fields = ZbtMessages.parse(body)
                    if (msgId == ZbtMessages.HFP_LINK_INFO) fields?.int(2)?.let { handsFree = it == 1 }
                    else ZbtAttemptPolicy.readPresence(msgId, fields)?.let { linked = it.connected }
                },
                bufferRfcommData = false,
                opening = opening,
                socketFactory = { socket },
                initialize = false,
            )
            try {
                val deadline = SystemClock.elapsedRealtime() + BUDGET_MS
                var asked = false
                repeat(MAX_FRAMES) {
                    val pump = channel.pumpOnce(deadline) { !opening.wasCancelled() }
                    if (linked == true || handsFree == true) return Answer.PHONE
                    if (opening.wasCancelled()) return Answer.BUSY
                    if (linked == false) {
                        if (handsFree == false || pump != ZbtByteChannel.Pump.FRAME) return Answer.NO_PHONE
                        socket.soTimeout = HANDS_FREE_WAIT_MS
                    }
                    when (pump) {
                        ZbtByteChannel.Pump.FRAME -> Unit
                        ZbtByteChannel.Pump.QUIET -> {
                            // Only a daemon that greeted us is ours to ask; a silent one has another client.
                            if (asked || channel.moduleMac == null) return Answer.SILENT
                            asked = true
                            opening.admitCommand()
                            channel.requestLinkInfo()
                        }
                        ZbtByteChannel.Pump.EXPIRED, ZbtByteChannel.Pump.ENDED -> return Answer.SILENT
                    }
                }
                return Answer.SILENT
            } finally {
                channel.close()
            }
        } catch (_: ZbtChannelOpening.Cancelled) {
            return Answer.BUSY
        } catch (e: ZbtByteChannel.NotConnected) {
            return if (e.verdict == ZbtReachabilityPolicy.Verdict.NOTHING_LISTENING) Answer.REFUSED else Answer.SILENT
        } catch (_: Exception) {
            return Answer.SILENT
        } finally {
            opening.close()
            ZbtDaemonReachability.releaseObserver(opening)
            reading = null
        }
    }
}
