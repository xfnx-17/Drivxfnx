package com.andrerinas.openheadunit.aap

import android.content.Context
import android.net.wifi.WifiManager
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.WifiSnapshot
import java.util.concurrent.Executors

/**
 * Drivxfnx: catches an audio stall in the log as it happens. Car report (v0.2.9, Headunit Server
 * over the phone's hotspot): audio lagged now and then, while the periodic reports looked healthy.
 * A gap of [GAP_MS] or more between two audio packets logs the gap with the WiFi link at that
 * moment: signal (RSSI), link speed and band. Rate-limited so a bad patch cannot flood the log.
 */
object AudioStallLog {

    const val GAP_MS = 250L
    const val MIN_INTERVAL_MS = 5_000L
    /** Longer than this is a paused stream (the phone stopped sending), not a stall. */
    const val PAUSE_MS = 10_000L

    private val lastArrivalMs = HashMap<Int, Long>()
    private var lastLoggedMs = Long.MIN_VALUE / 2
    private var suppressed = 0
    // WifiManager is a binder call: off the audio thread.
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "AudioStallLog").apply { isDaemon = true } }

    /** Pure: log this gap now? */
    fun shouldLog(gapMs: Long, nowMs: Long, lastLoggedMs: Long): Boolean =
        gapMs in GAP_MS until PAUSE_MS && nowMs - lastLoggedMs >= MIN_INTERVAL_MS

    /** Pure: the WiFi band of a frequency in MHz. */
    fun band(frequencyMhz: Int): String = when (frequencyMhz) {
        in 2400..2500 -> "2.4 GHz"
        in 4900..5900 -> "5 GHz"
        in 5925..7125 -> "6 GHz"
        else -> "unknown band"
    }

    /** Called for every audio packet, on the transport thread. */
    @Synchronized
    fun onPacket(context: Context, channelName: String, channel: Int, nowMs: Long) {
        val previous = lastArrivalMs.put(channel, nowMs) ?: return
        val gap = nowMs - previous
        if (!shouldLog(gap, nowMs, lastLoggedMs)) {
            if (gap in GAP_MS until PAUSE_MS) suppressed++
            return
        }
        val alsoSkipped = suppressed
        lastLoggedMs = nowMs
        suppressed = 0
        val app = context.applicationContext
        io.execute {
            AppLog.w("AudioStall: $channelName packet gap ${gap}ms; ${wifi(app)}" +
                if (alsoSkipped > 0) "; $alsoSkipped more gaps over ${GAP_MS}ms since the last line" else "")
        }
    }

    /** A new session starts with no previous packet. */
    @Synchronized
    fun reset() {
        lastArrivalMs.clear()
        suppressed = 0
        lastLoggedMs = Long.MIN_VALUE / 2
    }

    /** A stopped stream starts again with no previous packet. */
    @Synchronized
    fun forget(channel: Int) {
        lastArrivalMs.remove(channel)
    }

    @Suppress("DEPRECATION")
    private fun wifi(context: Context): String = try {
        val wm = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val info = wm?.connectionInfo
        if (info == null || info.networkId == -1) "WiFi not joined"
        else "WiFi RSSI ${info.rssi} dBm, link ${info.linkSpeed} Mbps, " +
            (WifiSnapshot.frequencyMhz(info)?.let { "$it MHz (${band(it)})" } ?: "unknown band")
    } catch (e: Exception) {
        "WiFi unreadable (${e.javaClass.simpleName})"
    }
}
