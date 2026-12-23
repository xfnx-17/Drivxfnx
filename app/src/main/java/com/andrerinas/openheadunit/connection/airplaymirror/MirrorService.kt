package com.andrerinas.openheadunit.connection.airplaymirror

import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.annotation.RequiresApi
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.SecureRandom

/**
 * Drivxfnx: hosts the AirPlay receiver in its own process, as the library ends the process on some
 * failures. The app's service binds it for as long as mirroring may run (see [MirrorLink]).
 */
@RequiresApi(MirrorPolicy.MIN_SDK)
class MirrorService : Service() {

    private var receiver: MirrorReceiver? = null

    override fun onBind(intent: Intent): IBinder {
        @Suppress("DEPRECATION")
        val reply = intent.getParcelableExtra<Messenger>(MirrorLink.EXTRA_REPLY)
        receiver = MirrorReceiver(applicationContext) { what, on ->
            try {
                reply?.send(Message.obtain(null, what, if (on) 1 else 0, 0))
            } catch (_: RemoteException) {
                // The app's own process is gone, and its binding with it.
            }
        }.also { current = it; it.open() }
        return Binder()
    }

    override fun onDestroy() {
        receiver?.close()
        receiver = null
        current = null
        super.onDestroy()
    }

    companion object {
        /** The running receiver, for [MirrorActivity] in the same process. */
        @Volatile internal var current: MirrorReceiver? = null
            private set
    }
}

/** Drivxfnx: runs the AirPlay server and passes what the iPhone sends to the decoders. */
@RequiresApi(MirrorPolicy.MIN_SDK)
internal class MirrorReceiver(
    private val context: Context,
    /** Sends one of [MirrorLink]'s messages to the app's own process. */
    private val tell: (what: Int, on: Boolean) -> Unit,
) {
    private val sizeFlow = MutableStateFlow<Pair<Int, Int>?>(null)
    private val mirroringFlow = MutableStateFlow(false)
    val pictureSize: StateFlow<Pair<Int, Int>?> = sizeFlow
    val mirroring: StateFlow<Boolean> = mirroringFlow

    val video = MirrorVideo { w, h -> sizeFlow.value = w to h }
    val audio = MirrorAudio(context)

    /** What the iPhone last said, set on its own thread: the worker follows it a moment later. */
    @Volatile private var wanted = false

    /** Everything below is touched on [worker] only, except the heartbeat. */
    private var server = 0L
    private var address: InetAddress? = null
    private var closed = false
    private var multicast: WifiManager.MulticastLock? = null
    @Volatile private var lastHeartbeatMs = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (closed) return
            keepServer()
            worker.postDelayed(this, TICK_MS)
        }
    }

    fun open() { worker.post(tick) }

    /** The picture came on or left the screen. */
    fun screenShown(shown: Boolean) = tell(MirrorLink.MSG_SCREEN, shown)

    fun close() {
        worker.post {
            closed = true
            worker.removeCallbacks(tick)
            stopServer()
            video.release()
        }
    }

    /** The library advertises on one address, so it restarts when the unit's address changes. */
    private fun keepServer() {
        val now = localAddress()
        val silent = mirroringFlow.value && MirrorPolicy.isSilent(lastHeartbeatMs, SystemClock.elapsedRealtime())
        if (silent) AppLog.w("AirPlayMirror: the iPhone went silent, ending its session")
        if (server != 0L && now == address && !silent) return
        stopServer()
        if (now != null) startServer(now)
    }

    private fun startServer(on: InetAddress) {
        if (!MirrorNative.loaded) { AppLog.e("AirPlayMirror: the library is not in this build"); closed = true; return }
        val (width, height) = displaySize()
        // Without this lock Android drops the multicast questions iPhones ask.
        multicast = (context.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createMulticastLock("drivxfnx-airplay")?.apply { setReferenceCounted(false); acquire() }
        server = MirrorNative.start(listener, NAME, deviceId(), File(context.noBackupFilesDir, "airplay_key.pem").path, width, height)
        address = on
        if (server == 0L) AppLog.e("AirPlayMirror: could not start; trying again") else AppLog.i("AirPlayMirror: ready for ${width}x$height")
    }

    private fun stopServer() {
        if (server != 0L) MirrorNative.stop(server)
        server = 0L
        address = null
        multicast?.release()
        multicast = null
        wanted = false
        setMirroring(false)
    }

    private fun setMirroring(running: Boolean) {
        if (mirroringFlow.value == running) return
        AppLog.i("AirPlayMirror: mirroring ${if (running) "started" else "ended"}")
        if (running) sizeFlow.value = null
        mirroringFlow.value = running
        if (!running) { audio.stop(); video.stop() }
        tell(MirrorLink.MSG_MIRRORING, running)
    }

    private val listener = object : MirrorNative.Listener {
        override fun onVideo(frame: ByteArray) = video.frame(frame)
        override fun onVideoSize(width: Int, height: Int) = video.size(width, height)
        override fun onAudio(packet: ByteArray) = audio.packet(packet)
        override fun onAudioFormat(type: Int, samplesPerFrame: Int) = audio.start(type, samplesPerFrame)
        override fun onAudioStop() = audio.stop()
        override fun onVolume(db: Float) = audio.volume(db)
        override fun onHeartbeat() { lastHeartbeatMs = SystemClock.elapsedRealtime() }
        override fun onMirroring(running: Boolean) {
            lastHeartbeatMs = SystemClock.elapsedRealtime()
            wanted = running
            // Here and not on the worker: a new stream can follow at once, and its only key frame
            // must not meet the old decoder or be thrown away with it.
            if (!running) video.stop()
            worker.post { if (!closed) setMirroring(wanted) }
        }
        override fun onReset() { worker.post { if (!closed) { stopServer(); keepServer() } } }
    }

    /** The address multicast leaves from, the same way the library finds it; null while offline. */
    private fun localAddress(): InetAddress? = try {
        val socket = DatagramSocket()
        try {
            socket.connect(InetSocketAddress("224.0.0.251", 5353))
            socket.localAddress.takeUnless { it.isAnyLocalAddress || it.isLoopbackAddress }
        } finally {
            socket.close()
        }
    } catch (_: Exception) { null }

    /** A made-up, stable hardware address: iPhones remember a receiver by it. Never the unit's own. */
    private fun deviceId(): ByteArray {
        val file = File(context.noBackupFilesDir, "airplay_id")
        file.takeIf { it.length() == 6L }?.let { return it.readBytes() }
        val made = ByteArray(6).also { SecureRandom().nextBytes(it) }
        made[0] = (made[0].toInt() and 0xFC or 0x02).toByte()
        file.writeBytes(made)
        return made
    }

    private fun displaySize(): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        return MirrorPolicy.askedSize(metrics.widthPixels, metrics.heightPixels)
    }

    private companion object {
        const val NAME = "Drivxfnx"
        const val TICK_MS = 3_000L

        /** One for the process, so a server that is closing is gone before the next one starts. */
        val worker by lazy { Handler(HandlerThread("airplay-control").apply { start() }.looper) }
    }
}
