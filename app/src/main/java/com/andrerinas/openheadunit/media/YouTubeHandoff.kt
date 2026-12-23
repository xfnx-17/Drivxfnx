package com.andrerinas.openheadunit.media

import android.content.ComponentName
import android.content.Context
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
import com.andrerinas.openheadunit.main.dash.NowPlayingRepository
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Drivxfnx: watches the YouTube app's media session on the head unit while Android Auto is
 * connected, and pauses or resumes the phone's music through Android Auto per [YouTubeHandoffPolicy].
 * Main thread only.
 */
object YouTubeHandoff {

    private const val TAG = "YouTubeHandoff"
    private val main = Handler(Looper.getMainLooper())
    private val policy = YouTubeHandoffPolicy()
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
    private var pauseRetries = 0
    private val retryLook = Runnable { youtubeState() }

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    /** Called when an Android Auto session connects. Media sessions of other apps can be read from Android 5. */
    fun start(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        stop()
        val app = context.applicationContext
        if (!App.provide(app).settings.pauseMusicForYouTube) {
            AppLog.i("$TAG: off (Settings)")
            return
        }
        if (!hasAccess(app)) {
            AppLog.i("$TAG: no notification access, so YouTube cannot be watched. Settings > Audio > Notification access")
            return
        }
        val msm = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val component = ComponentName(app, MediaSessionAccessService::class.java)
        this.context = app
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            sessions = msm
            attach(msm.getActiveSessions(component))
        } catch (e: SecurityException) {
            AppLog.w("$TAG: media sessions refused: ${e.message}")
            this.context = null
            return
        }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { s ->
            s.launch {
                NowPlayingRepository.song.collect { song ->
                    decide(policy.onPhonePlaying(song?.playing == true, SystemClock.elapsedRealtime()))
                }
            }
        }
        AppLog.i("$TAG: watching YouTube")
    }

    /** Called when the Android Auto session ends. */
    fun stop() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        main.removeCallbacks(resumeDue)
        main.removeCallbacks(retryLook)
        pauseRetries = 0
        sessions?.let { try { it.removeOnActiveSessionsChangedListener(sessionsListener) } catch (_: Exception) {} }
        sessions = null
        for ((key, controller) in watched) callbacks[key]?.let { controller.unregisterCallback(it) }
        watched.clear()
        callbacks.clear()
        scope?.cancel()
        scope = null
        policy.reset()
        context = null
    }

    private fun attach(list: List<MediaController>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val youtube = list.filter { it.packageName in YouTubeHandoffPolicy.YOUTUBE_PACKAGES }
        val keys = youtube.map { SessionKey(it.sessionToken) }.toSet()
        // Sessions that went away: a closed YouTube counts as stopped.
        for (gone in watched.keys - keys) {
            callbacks.remove(gone)?.let { watched[gone]?.unregisterCallback(it) }
            watched.remove(gone)
        }
        for (controller in youtube) {
            val key = SessionKey(controller.sessionToken)
            if (key in watched) continue
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = youtubeState()
                override fun onMetadataChanged(metadata: MediaMetadata?) = Unit
                override fun onSessionDestroyed() {
                    // A destroyed controller keeps its last state; it must not count as playing.
                    callbacks.remove(key)?.let { controller.unregisterCallback(it) }
                    watched.remove(key)
                    youtubeState()
                }
            }
            controller.registerCallback(cb, main)
            watched[key] = controller
            callbacks[key] = cb
        }
        youtubeState()
    }

    private fun youtubeState() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val playing = watched.values.any { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val enabled = context?.let { App.provide(it).settings.pauseMusicForYouTube } ?: false
        decide(policy.onYouTube(playing, enabled, connected(), phonePlaying(), SystemClock.elapsedRealtime()))
    }

    private fun decide(d: YouTubeHandoffPolicy.Decision) {
        when (d.action) {
            YouTubeHandoffPolicy.Action.NONE -> {
                // Steady-state repeats stay out of the log.
                if (d.reason.isNotEmpty() && !d.reason.startsWith("YouTube still") && !d.reason.startsWith("YouTube was not")) {
                    AppLog.i("$TAG: ${d.reason}")
                }
                return
            }
            YouTubeHandoffPolicy.Action.PAUSE_PHONE -> if (!sendKey(KeyEvent.KEYCODE_MEDIA_PAUSE)) {
                policy.onPauseFailed()
                // One retry queued at a time; the budget starts over once it is spent.
                main.removeCallbacks(retryLook)
                if (pauseRetries++ < MAX_PAUSE_RETRIES) {
                    AppLog.i("$TAG: Android Auto not taking keys yet; trying the pause again in 1s")
                    main.postDelayed(retryLook, 1_000)
                } else {
                    pauseRetries = 0
                    AppLog.w("$TAG: gave up pausing the phone's music: Android Auto never took the key")
                }
                return
            } else pauseRetries = 0
            YouTubeHandoffPolicy.Action.RESUME_PHONE -> if (!sendKey(KeyEvent.KEYCODE_MEDIA_PLAY)) {
                AppLog.w("$TAG: Android Auto not taking keys; the music Drivxfnx paused stays paused")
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
        val comm = context?.let { App.provide(it).commManager } ?: return false
        if (comm.connectionState.value !is com.andrerinas.openheadunit.connection.CommManager.ConnectionState.TransportStarted) return false
        val down = comm.sendLogicalKey(code, true, null, "youtube-handoff")
        comm.sendLogicalKey(code, false, null, "youtube-handoff")
        return down
    }

    private const val MAX_PAUSE_RETRIES = 10

    /** Able to take keys: the transport is up, not just the socket. */
    private fun connected(): Boolean = context?.let {
        App.provide(it).commManager.connectionState.value is com.andrerinas.openheadunit.connection.CommManager.ConnectionState.TransportStarted
    } ?: false

    private fun phonePlaying(): Boolean = NowPlayingRepository.song.value?.playing == true
}
