package com.andrerinas.openheadunit.connection.airplaymirror

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import androidx.annotation.RequiresApi
import com.andrerinas.openheadunit.utils.AppLog
import java.nio.Buffer
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Drivxfnx: the mirrored screen's sound. AirPlay mirroring sends AAC-ELD, which the app's own
 * `AudioDecoder` (AAC-LC and PCM for the car's channels) does not take.
 */
@RequiresApi(MirrorPolicy.MIN_SDK)
internal class MirrorAudio(context: Context) {

    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var player: Player? = null
    @Volatile private var gain = 1f
    @Volatile private var hasFocus = true

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        hasFocus = change > 0
        player?.applyVolume()
    }

    @Synchronized fun start(type: Int, samplesPerFrame: Int) {
        stop()
        val config = config(type, samplesPerFrame)
        if (config == null) { AppLog.w("AirPlayMirror: sound type $type is not supported"); return }
        player = Player(config).also { it.start() }
        claimFocus()
    }

    /** Takes the speakers back, for example after another app played while the picture was away. */
    @Synchronized fun claimFocus() {
        val playing = player ?: return
        @Suppress("DEPRECATION")
        val answer = manager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        hasFocus = answer == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        playing.applyVolume()
    }

    fun packet(packet: ByteArray) { player?.offer(packet) }

    fun volume(db: Float) {
        gain = MirrorPolicy.gain(db)
        player?.applyVolume()
    }

    @Synchronized fun stop() {
        val old = player ?: return
        player = null
        old.close()
        @Suppress("DEPRECATION")
        manager.abandonAudioFocus(focusListener)
    }

    private inner class Player(private val config: ByteArray) : Thread("airplay-audio") {
        private val packets = ArrayBlockingQueue<ByteArray>(QUEUE)
        @Volatile private var running = true
        @Volatile private var track: AudioTrack? = null

        fun offer(packet: ByteArray) {
            // Behind: skip the oldest, so sound never drifts away from the picture.
            while (!packets.offer(packet)) packets.poll()
        }

        fun applyVolume() {
            try { track?.setVolume(if (hasFocus) gain else 0f) } catch (_: IllegalStateException) { }
        }

        fun close() {
            running = false
            interrupt()
            join(1_000)
        }

        override fun run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            var codec: MediaCodec? = null
            var out: AudioTrack? = null
            try {
                codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 2)
                format.setByteBuffer("csd-0", ByteBuffer.wrap(config))
                codec.configure(format, null, null, 0)
                codec.start()
                out = newTrack().also { track = it }
                applyVolume()
                out.play()
                AppLog.i("AirPlayMirror: ${codec.name} plays the sound")
                val info = MediaCodec.BufferInfo()
                var sent = 0L
                while (running) {
                    val packet = packets.poll(20, TimeUnit.MILLISECONDS)
                    if (packet != null) {
                        val index = codec.dequeueInputBuffer(20_000)
                        if (index >= 0) {
                            codec.getInputBuffer(index)?.let { (it as Buffer).clear(); it.put(packet) }
                            codec.queueInputBuffer(index, 0, packet.size, sent++ * PACKET_US, 0)
                        }
                    }
                    while (running) {
                        val index = codec.dequeueOutputBuffer(info, 0)
                        if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
                        if (index < 0) break
                        val pcm = codec.getOutputBuffer(index)
                        if (pcm != null && info.size > 0) {
                            (pcm as Buffer).position(info.offset).limit(info.offset + info.size)
                            out.write(pcm, info.size, AudioTrack.WRITE_BLOCKING)
                        }
                        codec.releaseOutputBuffer(index, false)
                    }
                }
            } catch (_: InterruptedException) {
            } catch (e: Exception) {
                if (running) AppLog.e("AirPlayMirror: the sound stopped", e)
            } finally {
                track = null
                try { codec?.stop() } catch (_: IllegalStateException) { }
                codec?.release()
                out?.release()
            }
        }

        private fun newTrack(): AudioTrack {
            val format = AudioFormat.Builder().setSampleRate(RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val least = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            return AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                .setAudioFormat(format)
                .setBufferSizeInBytes(least * 2)
                .build()
        }
    }

    companion object {
        private const val RATE = 44_100
        private const val PACKET_US = 480L * 1_000_000L / RATE
        /** About a third of a second of AAC-ELD packets. */
        private const val QUEUE = 32

        /** The AudioSpecificConfig for AirPlay's sound types, all 44.1 kHz stereo; null when unsupported. */
        internal fun config(type: Int, samplesPerFrame: Int): ByteArray? = when (type) {
            8 -> byteArrayOf(0xF8.toByte(), 0xE8.toByte(), if (samplesPerFrame == 512) 0x40 else 0x50, 0)
            4 -> byteArrayOf(0x12, if (samplesPerFrame == 960) 0x14 else 0x10)
            else -> null
        }
    }
}
