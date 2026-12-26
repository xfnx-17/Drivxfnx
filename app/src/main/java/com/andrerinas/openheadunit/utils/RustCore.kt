package com.andrerinas.openheadunit.utils

/**
 * Drivxfnx: the heavy sums in Rust (app/src/main/rust). Kotlin keeps the same sums for units where the library
 * does not load, so every call here says when it did nothing and the caller then does the work itself.
 */
object RustCore {

    /** Loaded, and every call gave the right answer once: a missing name shows only when it is called. */
    val ready: Boolean by lazy {
        val problem = try {
            System.loadLibrary("drivxfnx_core")
            if (selfTest()) null else "wrong result"
        } catch (e: LinkageError) {
            e.message ?: e.toString()
        }
        if (problem == null) AppLog.i("RustCore: in use") else AppLog.w("RustCore: not in use, Kotlin does the sums: $problem")
        problem == null
    }

    /** The last steps of `BackdropPixels.finish`, or null. [planes] are red, green and blue, [w] x [h]. */
    fun enlarge(planes: Array<FloatArray>, w: Int, h: Int, outW: Int, outH: Int, radius: Int): IntArray? =
        if (ready) enlargeNow(planes, w, h, outW, outH, radius) else null

    private fun enlargeNow(planes: Array<FloatArray>, w: Int, h: Int, outW: Int, outH: Int, radius: Int): IntArray? {
        val out = IntArray(outW * outH)
        return if (nativeEnlarge(planes[0], planes[1], planes[2], w, h, out, outW, outH, radius)) out else null
    }

    /** Adds [sound], as loud as [gain] says, to [mix]. False: nothing was added. */
    fun mixIn(mix: IntArray, sound: ShortArray, gain: Float): Boolean = ready && nativeMixIn(mix, sound, gain)

    /**
     * [mix] and the ducked [music] as 16-bit sound in [out]. [fades] holds the ducking and the limiter fade, four numbers
     * each, and moves on with the samples. False: nothing was changed.
     */
    fun finishMix(mix: IntArray, music: IntArray?, fades: FloatArray, out: ShortArray): Boolean =
        ready && nativeFinishMix(mix, music, fades, out)

    private fun selfTest(): Boolean {
        val mix = intArrayOf(1, -40_000)
        val sound = ShortArray(2)
        if (!nativeMixIn(mix, shortArrayOf(100, -100), 0.5f) || !mix.contentEquals(intArrayOf(51, -40_050))) return false
        if (!nativeFinishMix(mix, null, FloatArray(8), sound) || !sound.contentEquals(shortArrayOf(51, -32768))) return false
        val gray = enlargeNow(Array(3) { FloatArray(4) { 100f } }, 2, 2, 4, 4, 1)
        return gray != null && gray.all { it ushr 24 == 0xFF && it and 0xFF in 99..101 }
    }

    private external fun nativeEnlarge(red: FloatArray, green: FloatArray, blue: FloatArray, w: Int, h: Int,
                                       out: IntArray, outW: Int, outH: Int, radius: Int): Boolean
    private external fun nativeMixIn(mix: IntArray, sound: ShortArray, gain: Float): Boolean
    private external fun nativeFinishMix(mix: IntArray, music: IntArray?, state: FloatArray, out: ShortArray): Boolean
}
