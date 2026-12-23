package com.andrerinas.openheadunit.connection.airplaymirror

/** Drivxfnx: when AirPlay mirroring may run and what its screen shows. Pure, so every case is a unit test. */
object MirrorPolicy {

    /** Oldest Android the receiver library is built for. */
    const val MIN_SDK = 24

    /** Longest silence before the iPhone counts as gone: it reports about every two seconds. */
    const val SILENT_MS = 15_000L

    /** Whether this build and unit have the receiver at all; without it the settings stay hidden. */
    fun available(builtIn: Boolean, sdk: Int, abis: List<String>): Boolean =
        builtIn && sdk >= MIN_SDK && abis.any { it in ABIS }

    /**
     * Android Auto and CarPlay always win: mirroring is not even advertised beside them. Android Auto
     * counts from its handshake on, as a phone that never answers is dialled again and again.
     */
    fun shouldRun(available: Boolean, enabled: Boolean, androidAutoLive: Boolean, carPlayActive: Boolean): Boolean =
        available && enabled && !androidAutoLive && !carPlayActive

    /** The picture asked of the iPhone for this display: its own shape, but at most 1080p. */
    fun askedSize(width: Int, height: Int): Pair<Int, Int> {
        val scale = minOf(1f, 1920f / maxOf(width, height, 1), 1080f / maxOf(minOf(width, height), 1))
        return (width * scale).toInt() / 2 * 2 to (height * scale).toInt() / 2 * 2
    }

    fun isSilent(lastHeartbeatMs: Long, nowMs: Long): Boolean = nowMs - lastHeartbeatMs > SILENT_MS

    /** AirPlay's volume in dB as a track gain. */
    fun gain(db: Float): Float =
        if (db <= -100f) 0f else Math.pow(10.0, db.coerceIn(-30f, 0f) / 20.0).toFloat()

    /**
     * The H.264 parameter sets a frame starts with, or null when it has none. A change in them means
     * a new picture size, such as a turned phone.
     */
    fun parameterSets(frame: ByteArray): ByteArray? {
        var at = 0
        var found = false
        while (at + 4 < frame.size) {
            if (!startCode(frame, at)) { at++; continue }
            val isSet = (frame[at + 4].toInt() and 0x1f) in 7..8
            if (!isSet) return if (found) frame.copyOf(at) else null
            found = true
            at += 5
        }
        return if (found) frame.copyOf() else null
    }

    private fun startCode(b: ByteArray, i: Int) =
        b[i].toInt() == 0 && b[i + 1].toInt() == 0 && b[i + 2].toInt() == 0 && b[i + 3].toInt() == 1

    private val ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")
}
