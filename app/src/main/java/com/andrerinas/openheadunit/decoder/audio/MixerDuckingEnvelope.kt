package com.andrerinas.openheadunit.decoder.audio

/** Sample-clock ducking: buffered prompts and overlapping speech channels share one envelope.
 * No transport/main-thread timers can restore media while a prompt is still being rendered. */
internal class MixerDuckingEnvelope(private val sampleRate: Int = 48000) {
    private var gain = 1f
    private var target = 1f
    private var step = 0f
    private var remaining = 0

    /** Safe for an entire block only after setSpeechActive has selected this block's target. */
    val isSettledUnity: Boolean get() = remaining == 0 && gain == 1f

    fun setSpeechActive(active: Boolean) {
        val next = if (active) 0.4f else 1f
        if (next == target) return
        target = next
        remaining = sampleRate * (if (active) 10 else 120) / 1000
        step = (target - gain) / remaining
    }

    fun nextGain(): Float {
        if (remaining > 0) {
            remaining--
            gain = if (remaining == 0) target else gain + step
        }
        return gain
    }

    /** Drivxfnx: the fade as the four numbers RustCore.finishMix works on, and back. */
    fun save(to: FloatArray, at: Int) {
        to[at] = gain; to[at + 1] = target; to[at + 2] = step; to[at + 3] = remaining.toFloat()
    }

    fun load(from: FloatArray, at: Int) {
        gain = from[at]; remaining = from[at + 3].toInt()
    }
}
