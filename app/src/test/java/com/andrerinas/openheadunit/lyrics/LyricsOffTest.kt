package com.andrerinas.openheadunit.lyrics

import android.app.Application
import android.content.Context
import com.andrerinas.openheadunit.utils.Settings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class LyricsOffTest {

    @After fun forgetTheSong() = LyricsRepository.reset()

    /** The privacy policy says Off sends nothing: a lookup would leave Idle for Loading at once. */
    @Test fun offLooksNothingUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        Settings(context).lyricsMode = Settings.LYRICS_MODE_OFF
        LyricsRepository.init(context)
        LyricsRepository.onTrack("Song", "Artist", null, 200)
        assertEquals(LyricsState.Idle, LyricsRepository.state.value)
        LyricsRepository.retry()
        LyricsRepository.onModeChanged()
        assertEquals(LyricsState.Idle, LyricsRepository.state.value)
    }
}
