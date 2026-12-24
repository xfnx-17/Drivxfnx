package com.andrerinas.openheadunit.media

/**
 * Drivxfnx: pauses the phone's music while another app plays on the head unit (YouTube first, now any app), and resumes it
 * afterwards only when Drivxfnx was the one that paused it.
 *
 * - The app starts and the phone's music is playing: pause it, and remember that Drivxfnx did.
 * - The app pauses or closes: resume after [RESUME_DELAY_MS], so a quick pause does not flicker.
 * - Music already paused when the app started (paused by the user, or nothing playing): never resumed.
 * - The user starts the music again while the app plays: theirs from then on, never touched.
 *
 * Pure: every decision has a reason for the log, and the rules are unit tests.
 */
class YouTubeHandoffPolicy {

    enum class Action { NONE, PAUSE_PHONE, SCHEDULE_RESUME, CANCEL_RESUME, RESUME_PHONE }

    data class Decision(val action: Action, val reason: String)

    var pausedByUs = false
        private set
    var youtubePlaying = false
        private set
    private var pausedAtMs = 0L

    fun onYouTube(playing: Boolean, enabled: Boolean, connected: Boolean, phonePlaying: Boolean, nowMs: Long): Decision {
        if (playing) {
            if (youtubePlaying) return Decision(Action.NONE, "other app still playing")
            youtubePlaying = true
            if (pausedByUs) return Decision(Action.CANCEL_RESUME, "other app playing again within the wait; the music stays paused")
            if (!enabled) return Decision(Action.NONE, "other app playing; the setting is off")
            if (!connected) return Decision(Action.NONE, "other app playing; no phone connected")
            if (!phonePlaying) return Decision(Action.NONE, "other app playing; the phone's music is not playing, so it is left alone")
            pausedByUs = true
            pausedAtMs = nowMs
            return Decision(Action.PAUSE_PHONE, "other app playing; pausing the phone's music")
        }
        if (!youtubePlaying) return Decision(Action.NONE, "other app was not playing")
        youtubePlaying = false
        if (!pausedByUs) return Decision(Action.NONE, "other app stopped; Drivxfnx did not pause the music, so it is not resumed")
        return Decision(Action.SCHEDULE_RESUME, "other app stopped; resuming the phone's music in ${RESUME_DELAY_MS / 1000}s")
    }

    /** The wait after YouTube stopped is over. */
    fun onResumeDue(connected: Boolean, phonePlaying: Boolean): Decision {
        if (youtubePlaying) return Decision(Action.NONE, "other app is playing again; not resuming")
        if (!pausedByUs) return Decision(Action.NONE, "the music was taken over by you; not resuming")
        pausedByUs = false
        if (!connected) return Decision(Action.NONE, "no phone connected; not resuming")
        if (phonePlaying) return Decision(Action.NONE, "the phone's music is already playing")
        return Decision(Action.RESUME_PHONE, "resuming the phone's music Drivxfnx paused")
    }

    /**
     * The phone reported its play state. Playing again after Drivxfnx paused it means the user
     * started it, so it is theirs. A report within [PAUSE_SETTLE_MS] of the pause is the phone
     * catching up, not the user.
     */
    fun onPhonePlaying(playing: Boolean, nowMs: Long): Decision {
        if (playing && pausedByUs && nowMs - pausedAtMs > PAUSE_SETTLE_MS) {
            pausedByUs = false
            return Decision(Action.CANCEL_RESUME, "you started the music yourself; Drivxfnx will not pause or resume it")
        }
        return Decision(Action.NONE, "")
    }

    /** The pause could not be sent (Android Auto not ready yet): undo, so the next look decides again. */
    fun onPauseFailed() {
        pausedByUs = false
        youtubePlaying = false
    }

    /** The session ended: forget everything. */
    fun reset() {
        pausedByUs = false
        youtubePlaying = false
        pausedAtMs = 0L
    }

    companion object {
        const val RESUME_DELAY_MS = 2_000L
        const val PAUSE_SETTLE_MS = 1_500L

        /**
         * Whether [packageName]'s media session is an app playing on the unit. Not Drivxfnx, the system, or a
         * Bluetooth app: its session is the phone's own music.
         */
        fun isOtherApp(packageName: String, own: String): Boolean =
            packageName != own && packageName != "android" && packageName != "com.android.server.telecom" &&
                packageName.split('.').none { it == "bt" || it.startsWith("btmusic") || it.startsWith("bluetooth") }
    }
}
