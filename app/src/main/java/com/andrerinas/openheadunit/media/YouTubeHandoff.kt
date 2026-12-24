package com.andrerinas.openheadunit.media

import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.app.NotificationManagerCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayLive
import com.andrerinas.openheadunit.main.dash.NowPlayingRepository
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Drivxfnx: watches for another app playing on the head unit (YouTube, Netflix, ...) while Android Auto or CarPlay
 * is connected, and pauses or resumes the phone's music through it per [YouTubeHandoffPolicy].
 * Main thread only.
 */
object YouTubeHandoff {

    private const val TAG = "YouTubeHandoff"
    private val main = Handler(Looper.getMainLooper())
    private val policy = YouTubeHandoffPolicy()
    private val speaker = SpeakerWatch()
    private var phoneWasPlaying = false
    private var takeSpeakerBack: (() -> Unit)? = null
    private var context: Context? = null
    private var sessions: MediaSessionManager? = null
    private var scope: CoroutineScope? = null
    private val watched = HashMap<SessionKey, MediaController>()
    private val callbacks = HashMap<SessionKey, MediaController.Callback>()

    private data class SessionKey(val token: Any)

    // Lazy: the listener type only exists from API 21, and this object is touched on every unit.
    private val sessionsListener by lazy {
        MediaSessionManager.OnActiveSessionsChangedListener { list -> attach(list.orEmpty()) }
    }
    private val resumeDue = Runnable { decide(policy.onResumeDue(connected(), phonePlaying())) }
    private val playersQuiet = Runnable { speaker.onPlayers(running = false); look() }

    // Lazy: the callback type only exists from API 26.
    private val playersListener by lazy {
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = players(configs)
        }
    }
    private var pauseRetries = 0
    private val retryLook = Runnable { look() }

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /** Called when an Android Auto or CarPlay session connects. Media sessions of other apps can be read from Android 5. */
    fun start(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        stop()
        val app = context.applicationContext
        if (!App.provide(app).settings.pauseMusicForYouTube) {
            AppLog.i("$TAG: off (Settings)")
            return
        }
        this.context = app
        phoneWasPlaying = phonePlaying()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audioManager()?.registerAudioPlaybackCallback(playersListener, main)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { s ->
            s.launch { NowPlayingRepository.song.collect { song -> phoneState(song?.playing == true) } }
        }
        if (!hasAccess(app)) {
            AppLog.i("$TAG: no notification access, so apps that play cannot be watched. Settings > Audio > Notification access")
            return
        }
        val msm = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val component = ComponentName(app, MediaSessionAccessService::class.java)
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            sessions = msm
            attach(msm.getActiveSessions(component))
        } catch (e: SecurityException) {
            AppLog.w("$TAG: media sessions refused: ${e.message}")
            return
        }
        AppLog.i("$TAG: watching apps that play")
    }

    /**
     * CarPlay's hold on the speaker changed, on any thread. [takeBack] asks for it again: done when the iPhone's
     * music starts, so the app that took the speaker stops.
     */
    fun onSpeaker(change: Int, takeBack: () -> Unit) {
        main.post {
            if (context == null) return@post
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                    if (change == AudioManager.AUDIOFOCUS_LOSS) takeSpeakerBack = takeBack
                    speaker.onSpeaker(taken = true)
                    // Its player often starts before it takes the speaker.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audioManager()?.let { players(it.activePlaybackConfigurations) }
                }
                AudioManager.AUDIOFOCUS_GAIN -> speaker.onSpeaker(taken = false)
                else -> return@post
            }
            look()
        }
    }

    private fun audioManager() = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    /** The running audio players changed. A stop counts after [PLAYERS_QUIET_MS], so a film that only loads keeps the pause. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.O)
    private fun players(configs: List<AudioPlaybackConfiguration>) {
        main.removeCallbacks(playersQuiet)
        if (configs.any { SpeakerWatch.isOtherPlayer(it.audioAttributes.usage, it.audioAttributes.contentType) }) {
            speaker.onPlayers(running = true)
            look()
        } else {
            main.postDelayed(playersQuiet, PLAYERS_QUIET_MS)
        }
    }

    private fun phoneState(playing: Boolean) {
        decide(policy.onPhonePlaying(playing, SystemClock.elapsedRealtime()))
        val started = playing && !phoneWasPlaying
        phoneWasPlaying = playing
        val takeBack = takeSpeakerBack ?: return
        if (!started) return
        takeSpeakerBack = null
        takeBack()
        speaker.onSpeaker(taken = false)
        look()
    }

    /** Called when that session ends. */
    fun stop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        main.removeCallbacks(resumeDue)
        main.removeCallbacks(retryLook)
        main.removeCallbacks(playersQuiet)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) audioManager()?.unregisterAudioPlaybackCallback(playersListener)
        pauseRetries = 0
        sessions?.let { try { it.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {} }
        sessions = null
        for ((key, controller) in watched) callbacks[key]?.let { controller.unregisterCallback(it) }
        watched.clear()
        callbacks.clear()
        scope?.cancel()
        scope = null
        policy.reset()
        speaker.reset()
        takeSpeakerBack = null
        context = null
    }

    private fun attach(list: List<MediaController>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val own = context?.packageName ?: return
        val apps = list.filter { YouTubeHandoffPolicy.isOtherApp(it.packageName, own) }
        val keys = apps.map { SessionKey(it.sessionToken) }.toSet()
        // Sessions that went away: a closed app counts as stopped.
        for (gone in watched.keys - keys) {
            callbacks.remove(gone)?.let { watched[gone]?.unregisterCallback(it) }
            watched.remove(gone)
        }
        for (controller in apps) {
            val key = SessionKey(controller.sessionToken)
            if (key in watched) continue
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = sessionState()
                override fun onMetadataChanged(metadata: MediaMetadata?) = Unit
                override fun onSessionDestroyed() {
                    // A destroyed controller keeps its last state; it must not count as playing.
                    callbacks.remove(key)?.let { controller.unregisterCallback(it) }
                    watched.remove(key)
                    sessionState()
                }
            }
            controller.registerCallback(cb, main)
            watched[key] = controller
            callbacks[key] = cb
        }
        sessionState()
    }

    private fun sessionState() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val playing = watched.values.any { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        speaker.onSessions(playing)
        look()
    }

    private fun look() {
        val enabled = context?.let { App.provide(it).settings.pauseMusicForYouTube } ?: false
        decide(policy.onYouTube(speaker.playing, enabled, connected(), phonePlaying(), SystemClock.elapsedRealtime()))
    }

    private fun decide(d: YouTubeHandoffPolicy.Decision) {
        when (d.action) {
            YouTubeHandoffPolicy.Action.NONE -> {
                // Steady-state repeats stay out of the log.
                if (d.reason.isNotEmpty() && !d.reason.startsWith("other app still") && !d.reason.startsWith("other app was not")) {
                    AppLog.i("$TAG: ${d.reason}")
                }
                return
            }
            YouTubeHandoffPolicy.Action.PAUSE_PHONE -> if (!sendKey(KeyEvent.KEYCODE_MEDIA_PAUSE)) {
                policy.onPauseFailed()
                // One retry queued at a time; the budget starts over once it is spent.
                main.removeCallbacks(retryLook)
                if (pauseRetries++ < MAX_PAUSE_RETRIES) {
                    AppLog.i("$TAG: the phone is not taking keys yet; trying the pause again in 1s")
                    main.postDelayed(retryLook, 1_000)
                } else {
                    pauseRetries = 0
                    AppLog.w("$TAG: gave up pausing the phone's music: it never took the key")
                }
                return
            } else pauseRetries = 0
            YouTubeHandoffPolicy.Action.RESUME_PHONE -> if (!sendKey(KeyEvent.KEYCODE_MEDIA_PLAY)) {
                AppLog.w("$TAG: the phone is not taking keys; the music Drivxfnx paused stays paused")
                return
            }
            YouTubeHandoffPolicy.Action.SCHEDULE_RESUME -> {
                main.removeCallbacks(resumeDue)
                main.postDelayed(resumeDue, YouTubeHandoffPolicy.RESUME_DELAY_MS)
            }
            YouTubeHandoffPolicy.Action.CANCEL_RESUME -> main.removeCallbacks(resumeDue)
        }
        AppLog.i("$TAG: ${d.reason}")
    }

    /**
     * A logical key, past the user's key bindings. False when Android Auto cannot take keys yet:
     * CommManager drops them silently before the transport starts.
     */
    private fun sendKey(code: Int): Boolean {
        if (carPlay()) return CarPlayLive.tapKey(code)
        val comm = context?.let { App.provide(it).commManager } ?: return false
        if (comm.connectionState.value !is com.andrerinas.openheadunit.connection.CommManager.ConnectionState.TransportStarted) return false
        val down = comm.sendLogicalKey(code, true, null, "youtube-handoff")
        comm.sendLogicalKey(code, false, null, "youtube-handoff")
        return down
    }

    private const val MAX_PAUSE_RETRIES = 10
    private const val PLAYERS_QUIET_MS = 3_000L

    /** Able to take keys: the transport is up, not just the socket. */
    private fun connected(): Boolean = carPlay() || context?.let {
        App.provide(it).commManager.connectionState.value is com.andrerinas.openheadunit.connection.CommManager.ConnectionState.TransportStarted
    } ?: false

    private fun carPlay() = CarPlayLive.state() == CarPlayLive.State.CONNECTED

    private fun phonePlaying(): Boolean = NowPlayingRepository.song.value?.playing == true
}
