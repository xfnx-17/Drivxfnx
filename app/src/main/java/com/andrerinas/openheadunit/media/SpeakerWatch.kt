package com.andrerinas.openheadunit.media

import android.media.AudioAttributes

/**
 * Drivxfnx: whether another app plays on the head unit. Most apps say so in a media session. Some only take the
 * speaker (audio focus), such as a web player, and keep it while paused; their audio player then tells when they
 * stop. Pure.
 */
class SpeakerWatch {
    private var sessionPlaying = false
    private var held = false
    private var speakerPlaying = false
    private var playerSeen = false

    val playing: Boolean get() = sessionPlaying || speakerPlaying

    /** The app with the session is the one that took the speaker, so its stop frees both. */
    fun onSessions(playing: Boolean) {
        if (sessionPlaying && !playing) onSpeaker(taken = false)
        sessionPlaying = playing
    }

    fun onSpeaker(taken: Boolean) {
        held = taken
        speakerPlaying = taken
        playerSeen = false
    }

    /** Whether another app's audio player runs. Counts only while an app holds the speaker, and once one was seen. */
    fun onPlayers(running: Boolean) {
        if (!held) return
        if (running) playerSeen = true
        if (playerSeen) speakerPlaying = running
    }

    fun reset() {
        sessionPlaying = false
        onSpeaker(taken = false)
    }

    companion object {
        /**
         * Whether a running audio player is another app's film or page. Android hides whose it is, and Drivxfnx's own
         * sound is marked as music, so a music player is never counted.
         */
        fun isOtherPlayer(usage: Int, contentType: Int): Boolean =
            (usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME) &&
                contentType != AudioAttributes.CONTENT_TYPE_MUSIC
    }
}
