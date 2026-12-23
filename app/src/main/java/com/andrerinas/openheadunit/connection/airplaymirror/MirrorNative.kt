package com.andrerinas.openheadunit.connection.airplaymirror

import androidx.annotation.Keep

/** Drivxfnx: the AirPlay mirroring library (`cpp/airplay`). Only the ":airplay" process touches it. */
internal object MirrorNative {

    /** Called on the library's own threads. Method names and signatures are looked up from C++. */
    @Keep
    interface Listener {
        /** One H.264 Annex-B access unit; the first of a stream starts with its parameter sets. */
        @Keep fun onVideo(frame: ByteArray)
        @Keep fun onVideoSize(width: Int, height: Int)
        @Keep fun onAudio(packet: ByteArray)
        /** [type] is AirPlay's `ct`: 8 AAC-ELD (mirroring), 4 AAC-LC, 2 ALAC. */
        @Keep fun onAudioFormat(type: Int, samplesPerFrame: Int)
        @Keep fun onAudioStop()
        /** The iPhone's volume, -30 to 0 dB, or -144 for mute. */
        @Keep fun onVolume(db: Float)
        @Keep fun onMirroring(running: Boolean)
        /** The iPhone's sign of life, every two seconds or so. */
        @Keep fun onHeartbeat()
        /** The library asks for a restart. It must not happen on the calling thread. */
        @Keep fun onReset()
    }

    /** False on a processor the library is not built for. */
    val loaded: Boolean by lazy {
        try { System.loadLibrary("drivxfnx_airplay"); true } catch (_: UnsatisfiedLinkError) { false }
    }

    /** Starts listening and advertising. Returns a handle for [stop], or 0. */
    external fun start(
        listener: Listener, name: String, hwAddr: ByteArray, keyFile: String,
        width: Int, height: Int,
    ): Long

    /** Blocks until the library's threads have ended, so never call it from a [Listener] method. */
    external fun stop(handle: Long)
}
