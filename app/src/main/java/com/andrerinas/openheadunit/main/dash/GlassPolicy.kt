package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: which kind of glass this install can draw. Pure, so every case is a unit test.
 */
object GlassPolicy {

    enum class Tier {
        /** The library's real lens (refraction, dispersion): Android 13+. */
        FULL,
        /** The library's blur version: Android 7 to 12. */
        BASIC,
        /** A plain drawable. The library's classes are never loaded. */
        FALLBACK,
    }

    /**
     * [nativeLibraryDir] is ApplicationInfo's, and ends in the installed instruction set. The device's
     * ABI list won't do: x86_64 images also list ARM (translated), but install the x86_64 app, which
     * has no native code from the library.
     */
    fun tier(sdk: Int, nativeLibraryDir: String?): Tier {
        val arm = nativeLibraryDir?.trimEnd('/')?.substringAfterLast('/') in ARM
        return when {
            !arm || sdk < 24 -> Tier.FALLBACK
            sdk >= 33 -> Tier.FULL
            else -> Tier.BASIC
        }
    }

    private val ARM = setOf("arm64", "arm", "arm64-v8a", "armeabi-v7a")
}
