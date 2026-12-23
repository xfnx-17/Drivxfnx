package com.andrerinas.openheadunit.lyrics

import android.app.Application
import android.content.Context
import com.andrerinas.openheadunit.utils.Settings
import com.andrerinas.openheadunit.utils.SettingsBackupManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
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

    private val proxyKeys = listOf("https.proxyHost" to "127.0.0.1", "https.proxyPort" to "1")
    private var oldProxy: List<Pair<String, String?>> = emptyList()

    /** The repository keeps the first context it gets, but every test has an application of its own. */
    @Before fun forgetTheLastTestsContext() {
        LyricsRepository::class.java.getDeclaredField("appContext").apply { isAccessible = true }.set(LyricsRepository, null)
    }

    /** A lookup started here must fail on this machine, never reach LRCLIB. */
    @Before fun noInternet() {
        oldProxy = proxyKeys.map { (key, value) -> key to System.setProperty(key, value) }
    }

    @After fun forgetTheSong() {
        LyricsRepository.reset()
        oldProxy.forEach { (key, old) -> if (old == null) System.clearProperty(key) else System.setProperty(key, old) }
    }

    private fun playWithLyricsOff(): Context {
        val context: Context = RuntimeEnvironment.getApplication()
        Settings(context).lyricsMode = Settings.LYRICS_MODE_OFF
        LyricsRepository.init(context)
        LyricsRepository.onTrack("Song", "Artist", null, 200)
        assertEquals(LyricsState.Idle, LyricsRepository.state.value)
        return context
    }

    @Test fun anImportThatSwitchesLyricsOnLooksUpTheCurrentSong() {
        val context = playWithLyricsOff()
        val json = SettingsBackupManager.exportToJson(mapOf(Settings.KEY_LYRICS_MODE to Settings.LYRICS_MODE_TWO_LINES), "test", 1)
        SettingsBackupManager.importFromJson(context, json, applyTheme = false)
        assertNotEquals(LyricsState.Idle, LyricsRepository.state.value)
    }

    @Test fun aResetThatSwitchesLyricsOnLooksUpTheCurrentSong() {
        val context = playWithLyricsOff()
        SettingsBackupManager.resetFromContext(context, applyTheme = false)
        assertNotEquals(LyricsState.Idle, LyricsRepository.state.value)
    }

    /** The privacy policy says Off sends nothing: a lookup would leave Idle for Loading at once. */
    @Test fun offLooksNothingUp() {
        playWithLyricsOff()
        LyricsRepository.retry()
        LyricsRepository.onModeChanged()
        assertEquals(LyricsState.Idle, LyricsRepository.state.value)
    }
}
