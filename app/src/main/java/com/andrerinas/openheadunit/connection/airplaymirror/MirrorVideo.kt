package com.andrerinas.openheadunit.connection.airplaymirror

import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import androidx.annotation.RequiresApi
import com.andrerinas.openheadunit.utils.AppLog
import java.nio.Buffer
import java.nio.ByteBuffer

/**
 * Drivxfnx: decodes the mirrored picture. An iPhone cannot be asked for a new key frame, so the
 * decoder keeps running while no screen is attached and only stops drawing; the app's own
 * `VideoDecoder` stops with its surface, which would leave the picture broken after Home.
 */
@RequiresApi(MirrorPolicy.MIN_SDK)
internal class MirrorVideo(private val onSize: (width: Int, height: Int) -> Unit) {

    private val lock = Any()
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var sets: ByteArray? = null
    private var width = 1920
    private var height = 1080
    private var frames = 0L

    /** Where the codec draws while there is no screen: nothing is ever sent to it. */
    private val idleTexture = android.graphics.SurfaceTexture(0)
    private val idleSurface = Surface(idleTexture)

    /** The screen to draw on, or null. Returns only once the old one is no longer used. */
    fun setSurface(next: Surface?) = synchronized(lock) {
        surface = next
        val running = codec ?: return@synchronized
        try {
            running.setOutputSurface(next ?: idleSurface)
        } catch (e: Exception) {
            // Some units cannot move a running decoder: the picture returns with the next key frame.
            AppLog.w("AirPlayMirror: decoder could not change screens (${e.message}); restarting it")
            open()
        }
    }

    fun size(width: Int, height: Int) = synchronized(lock) {
        if (width > 0 && height > 0) { this.width = width; this.height = height }
    }

    fun frame(frame: ByteArray) {
        val target = synchronized(lock) {
            val fresh = MirrorPolicy.parameterSets(frame)
            if (fresh != null && !fresh.contentEquals(sets)) {
                sets = fresh
                open()
            } else if (codec == null && sets != null) {
                open()
            }
            codec
        } ?: return
        try {
            val index = target.dequeueInputBuffer(INPUT_WAIT_US)
            if (index < 0) { AppLog.w("AirPlayMirror: decoder is full, a frame was dropped"); return }
            val buffer = target.getInputBuffer(index) ?: return
            if (frame.size > buffer.capacity()) {
                AppLog.w("AirPlayMirror: a frame of ${frame.size} bytes does not fit")
                target.queueInputBuffer(index, 0, 0, 0, 0)
                return
            }
            (buffer as Buffer).clear()
            buffer.put(frame)
            target.queueInputBuffer(index, 0, frame.size, frames++ * FRAME_US, 0)
        } catch (e: IllegalStateException) {
            // MediaCodec.CodecException is one of these too.
            synchronized(lock) {
                if (codec === target) {
                    AppLog.w("AirPlayMirror: decoder failed (${e.message}); restarting it")
                    close()
                }
            }
        }
    }

    /** The stream ended; the next one brings its own parameter sets. */
    fun stop() = synchronized(lock) {
        close()
        sets = null
    }

    fun release() {
        stop()
        idleSurface.release()
        idleTexture.release()
    }

    private fun open() {
        close()
        val csd = sets ?: return
        var made: MediaCodec? = null
        try {
            val format = MediaFormat.createVideoFormat(MIME, width, height)
            format.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
            format.setInteger(MediaFormat.KEY_PRIORITY, 0)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_FRAME_BYTES)
            val next = MediaCodec.createDecoderByType(MIME).also { made = it }
            next.configure(format, surface ?: idleSurface, null, 0)
            next.start()
            codec = next
            Thread({ drain(next) }, "airplay-video").start()
            AppLog.i("AirPlayMirror: ${next.name} decodes the picture at ${width}x$height")
        } catch (e: Exception) {
            AppLog.e("AirPlayMirror: no decoder at ${width}x$height", e)
            made?.release()
            // Not again for every frame: the next parameter sets try afresh.
            sets = null
        }
    }

    private fun close() {
        val old = codec ?: return
        codec = null
        try { old.stop() } catch (_: IllegalStateException) { }
        old.release()
    }

    private fun drain(own: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val index = own.dequeueOutputBuffer(info, OUTPUT_WAIT_US)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) report(own.outputFormat)
                if (index < 0) { if (synchronized(lock) { codec !== own }) return else continue }
                synchronized(lock) {
                    if (codec !== own) return
                    own.releaseOutputBuffer(index, surface != null)
                }
            }
        } catch (_: IllegalStateException) {
            // Closed under us, or failed: the input side restarts it.
        }
    }

    private fun report(format: MediaFormat) {
        val cropped = format.containsKey("crop-right") && format.containsKey("crop-bottom")
        val w = if (cropped) format.getInteger("crop-right") - format.getInteger("crop-left") + 1 else format.getInteger(MediaFormat.KEY_WIDTH)
        val h = if (cropped) format.getInteger("crop-bottom") - format.getInteger("crop-top") + 1 else format.getInteger(MediaFormat.KEY_HEIGHT)
        AppLog.i("AirPlayMirror: picture is ${w}x$h")
        onSize(w, h)
    }

    companion object {
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        /** Long, as a dropped frame breaks the picture until the next key frame. */
        private const val INPUT_WAIT_US = 500_000L
        private const val OUTPUT_WAIT_US = 100_000L
        private const val FRAME_US = 16_667L
        private const val MAX_FRAME_BYTES = 2 * 1024 * 1024
    }
}
