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
}
