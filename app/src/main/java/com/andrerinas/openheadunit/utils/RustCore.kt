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

    /**
     * Opens a CarPlay packet sealed with ChaCha20-Poly1305, whose tag is the last part of [sealedLength], into [out].
     * Returns the length of the content, [FORGED] when the tag does not verify, or [FAILED]: do it in Kotlin.
     */
    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray, sealedLength: Int, aad: ByteArray, out: ByteArray): Int =
        if (ready) nativeOpen(key, nonce, sealed, sealedLength, aad, out) else FAILED

    const val FORGED = -1
    const val FAILED = -2

    private fun selfTest(): Boolean {
        // The example of RFC 8439, section 2.8.2: longer than one block of the cipher. A changed one must be refused.
        val sealed = hex("d31a8d34648e60db7b86afbc53ef7ec2a4aded51296e08fea9e2b5a736ee62d63dbea45e8ca9671282fafb69da92728b1a71de0a9e" +
            "060b2905d6a5b67ecd3b3692ddbd7f2d778b8c9803aee328091b58fab324e4fad675945585808b4831d7bc3ff4def08e4b7a9de576d26586" +
            "cec64b61161ae10b594f09e26a7e902ecbd0600691")
        val key = ByteArray(32) { (0x80 + it).toByte() }
        val nonce = hex("070000004041424344454647")
        val aad = hex("50515253c0c1c2c3c4c5c6c7")
        val content = ByteArray(sealed.size - 16)
        if (nativeOpen(key, nonce, sealed, sealed.size, aad, content) != content.size) return false
        if (String(content) != "Ladies and Gentlemen of the class of '99: If I could offer you only one tip for the future, " +
            "sunscreen would be it.") return false
        sealed[0] = 0
        if (nativeOpen(key, nonce, sealed, sealed.size, aad, content) != FORGED) return false
        val mix = intArrayOf(1, -40_000)
        val sound = ShortArray(2)
        if (!nativeMixIn(mix, shortArrayOf(100, -100), 0.5f) || !mix.contentEquals(intArrayOf(51, -40_050))) return false
        if (!nativeFinishMix(mix, null, FloatArray(8), sound) || !sound.contentEquals(shortArrayOf(51, -32768))) return false
        val gray = enlargeNow(Array(3) { FloatArray(4) { 100f } }, 2, 2, 4, 4, 1)
        return gray != null && gray.all { it ushr 24 == 0xFF && it and 0xFF in 99..101 }
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    private external fun nativeEnlarge(red: FloatArray, green: FloatArray, blue: FloatArray, w: Int, h: Int,
                                       out: IntArray, outW: Int, outH: Int, radius: Int): Boolean
    private external fun nativeOpen(key: ByteArray, nonce: ByteArray, sealed: ByteArray, sealedLength: Int, aad: ByteArray,
                                    out: ByteArray): Int
    private external fun nativeMixIn(mix: IntArray, sound: ShortArray, gain: Float): Boolean
    private external fun nativeFinishMix(mix: IntArray, music: IntArray?, state: FloatArray, out: ShortArray): Boolean
}
