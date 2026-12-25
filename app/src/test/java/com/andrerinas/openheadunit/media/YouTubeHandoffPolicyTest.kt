package com.andrerinas.openheadunit.media

import com.andrerinas.openheadunit.media.YouTubeHandoffPolicy.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class YouTubeHandoffPolicyTest {

    private fun play(p: YouTubeHandoffPolicy, phonePlaying: Boolean = true, enabled: Boolean = true, connected: Boolean = true, at: Long = 0) =
        p.onYouTube(true, enabled, connected, phonePlaying, at).action

    private fun stop(p: YouTubeHandoffPolicy, at: Long = 10_000) = p.onYouTube(false, true, true, false, at).action

    @Test
    fun `YouTube starts over playing music - pause, then resume after it stops`() {
        val p = YouTubeHandoffPolicy()
        assertEquals(Action.PAUSE_PHONE, play(p))
        assertEquals(Action.SCHEDULE_RESUME, stop(p))
        assertEquals(Action.RESUME_PHONE, p.onResumeDue(connected = true, phonePlaying = false).action)
    }

    @Test
    fun `music I paused myself is never resumed`() {
        val p = YouTubeHandoffPolicy()
        assertEquals(Action.NONE, play(p, phonePlaying = false))
        assertEquals(Action.NONE, stop(p))
    }

    @Test
    fun `a quick YouTube pause within the wait does not resume`() {
        val p = YouTubeHandoffPolicy()
        play(p)
        assertEquals(Action.SCHEDULE_RESUME, stop(p))
        assertEquals(Action.CANCEL_RESUME, play(p, phonePlaying = false))
        assertEquals(Action.NONE, p.onResumeDue(connected = true, phonePlaying = false).action)
    }

    @Test
    fun `music I start again during YouTube is mine - no resume later`() {
        val p = YouTubeHandoffPolicy()
        play(p, at = 0)
        assertEquals(Action.CANCEL_RESUME, p.onPhonePlaying(true, nowMs = 5_000).action)
        assertEquals(Action.NONE, stop(p))
    }

    @Test
    fun `the phone catching up right after the pause is not the user`() {
        val p = YouTubeHandoffPolicy()
        play(p, at = 0)
        assertEquals(Action.NONE, p.onPhonePlaying(true, nowMs = 500).action)
        assertEquals(Action.SCHEDULE_RESUME, stop(p))
    }

    @Test
    fun `a pause that could not be sent is decided again on the next look`() {
        val p = YouTubeHandoffPolicy()
        assertEquals(Action.PAUSE_PHONE, play(p))
        p.onPauseFailed()
        assertEquals(Action.PAUSE_PHONE, play(p))
    }

    @Test
    fun `setting off or no phone - nothing happens`() {
        assertEquals(Action.NONE, play(YouTubeHandoffPolicy(), enabled = false))
        assertEquals(Action.NONE, play(YouTubeHandoffPolicy(), connected = false))
    }

    @Test
    fun `no resume when the phone disconnected or already plays`() {
        val p = YouTubeHandoffPolicy()
        play(p); stop(p)
        assertEquals(Action.NONE, p.onResumeDue(connected = false, phonePlaying = false).action)
        val q = YouTubeHandoffPolicy()
        play(q); stop(q)
        assertEquals(Action.NONE, q.onResumeDue(connected = true, phonePlaying = true).action)
    }

    @Test
    fun `any app counts, but not Drivxfnx or the phone's own Bluetooth music`() {
        fun other(name: String) = YouTubeHandoffPolicy.isOtherApp(name, own = "com.xfnx.drivxfnx")
        for (app in listOf("com.google.android.youtube", "com.netflix.mediaclient", "org.streaming.lk21official", "com.tw.radio")) assertEquals(app, true, other(app))
        for (no in listOf("com.xfnx.drivxfnx", "com.tw.bt", "com.android.bluetooth", "com.vendor.btservice", "com.vendor.BTMusic", "com.vendor.Bluetooth", "com.android.server.telecom", "android")) assertEquals(no, false, other(no))
    }

    @Test
    fun `an app with a session frees the speaker when it stops, a web player keeps it`() {
        val watch = SpeakerWatch()
        watch.onSpeaker(taken = true)
        watch.onSessions(playing = true)
        watch.onSessions(playing = false)
        assertEquals(false, watch.playing)

        watch.onSpeaker(taken = true)
        watch.onSessions(playing = false)
        assertEquals("only the speaker was taken", true, watch.playing)
        watch.onSpeaker(taken = false)
        assertEquals(false, watch.playing)
    }

    @Test
    fun `an app that keeps the speaker while paused is followed by its player`() {
        val watch = SpeakerWatch()
        watch.onPlayers(running = true)
        assertEquals("nothing took the speaker", false, watch.playing)

        watch.onSpeaker(taken = true)
        watch.onPlayers(running = false)
        assertEquals("no player seen yet, so its silence says nothing", true, watch.playing)
        watch.onPlayers(running = true)
        watch.onPlayers(running = false)
        assertEquals("the film was paused", false, watch.playing)
        watch.onPlayers(running = true)
        assertEquals("the film goes on", true, watch.playing)

        watch.onSpeaker(taken = false)
        watch.onPlayers(running = true)
        assertEquals("CarPlay has the speaker back", false, watch.playing)
    }

    @Test
    fun `an app with a session is followed by its session, not its player`() {
        val watch = SpeakerWatch()
        watch.onSpeaker(taken = true)
        watch.onSessions(playing = true)
        watch.onPlayers(running = true)
        watch.onSessions(playing = false)
        watch.onPlayers(running = true)
        assertEquals(false, watch.playing)
    }

    @Test
    fun `Drivxfnx's own sound and system sounds are not another app's player`() {
        val media = android.media.AudioAttributes.USAGE_MEDIA
        assertEquals(true, SpeakerWatch.isOtherPlayer(media, android.media.AudioAttributes.CONTENT_TYPE_UNKNOWN))
        assertEquals(true, SpeakerWatch.isOtherPlayer(media, android.media.AudioAttributes.CONTENT_TYPE_MOVIE))
        assertEquals(false, SpeakerWatch.isOtherPlayer(media, android.media.AudioAttributes.CONTENT_TYPE_MUSIC))
        assertEquals(
            false,
            SpeakerWatch.isOtherPlayer(
                android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION,
            ),
        )
    }
}
