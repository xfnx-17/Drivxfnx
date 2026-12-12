package com.andrerinas.openheadunit.lyrics

import android.os.SystemClock
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The song the phone reports over Android Auto. */
data class TrackInfo(val title: String, val artist: String, val album: String?, val durationSec: Int?) {
    override fun toString() = "'$title' by '$artist'" + (album?.let { " [$it]" } ?: "") + (durationSec?.let { " ${it}s" } ?: "")
}

sealed class LyricsState {
    object Idle : LyricsState()
    data class Loading(val track: TrackInfo) : LyricsState()
    /** [lines] is empty when only [plainLyrics] exist (no time stamps). */
    data class Found(val track: TrackInfo, val lines: List<LyricLine>, val plainLyrics: String?, val sourceId: Long) : LyricsState() {
        val isSynced get() = lines.isNotEmpty()
    }
    data class Instrumental(val track: TrackInfo) : LyricsState()
    data class NotFound(val track: TrackInfo) : LyricsState()
    data class Failed(val track: TrackInfo, val reason: String) : LyricsState()
}

/**
 * Looks up lyrics for the song playing on the phone and keeps track of the song position.
 *
 * Fed from AapService with the now-playing data Android Auto already sends, so it works
 * whatever the "AA now playing on media session" setting is. One lookup per song; results
 * are cached in memory so replays need no network.
 */
object LyricsRepository {
    private const val TAG = "Lyrics"
    private const val CACHE_SIZE = 50
    private const val TICK_MS = 200L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = LrclibClient()
    private val clock = PlaybackClock()
    private val lock = Any()

    private val cache = object : LinkedHashMap<TrackInfo, LyricsState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TrackInfo, LyricsState>) = size > CACHE_SIZE
    }

    private val _state = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val state: StateFlow<LyricsState> = _state

    private var currentTrack: TrackInfo? = null
    private var lookupJob: Job? = null
    private var tickJob: Job? = null
    private var lastLoggedIndex = Int.MIN_VALUE

    /** New now-playing info from the phone. Ignored if it's the same song. */
    fun onTrack(title: String?, artist: String?, album: String?, durationSec: Int?) {
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        if (t.isEmpty() || a.isEmpty()) return
        val track = TrackInfo(t, a, album?.trim()?.ifEmpty { null }, durationSec?.takeIf { it > 0 })
        synchronized(lock) {
            if (track == currentTrack) return
            currentTrack = track
            lastLoggedIndex = Int.MIN_VALUE
            lookupJob?.cancel()
        }
        AppLog.i("$TAG: now playing $track")

        val cached = synchronized(lock) { cache[track] }
        if (cached != null) {
            AppLog.i("$TAG: using cached result for $track")
            publish(track, cached)
            return
        }
        _state.value = LyricsState.Loading(track)
        lookupJob = scope.launch {
            val result = lookup(track)
            synchronized(lock) {
                if (result !is LyricsState.Failed) cache[track] = result
            }
            publish(track, result)
        }
    }

    /** New playback status from the phone. [positionMs] is null when the update has no position. */
    fun onPlayback(positionMs: Long?, isPlaying: Boolean) {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            if (positionMs != null) clock.update(positionMs, isPlaying, now) else clock.setPlaying(isPlaying, now)
        }
    }

    /** Current song position, counted forward between the phone's updates. */
    fun positionMs(): Long = synchronized(lock) { clock.positionMs(SystemClock.elapsedRealtime()) }

    /** Session ended: forget the song (the cache is kept). */
    fun reset() {
        synchronized(lock) {
            lookupJob?.cancel()
            tickJob?.cancel()
            currentTrack = null
            clock.reset()
            lastLoggedIndex = Int.MIN_VALUE
        }
        _state.value = LyricsState.Idle
    }

    private fun lookup(track: TrackInfo): LyricsState = try {
        val exact = client.get(track.title, track.artist, track.album, track.durationSec)
        val picked = LyricsMatchPolicy.pick(listOfNotNull(exact), track.durationSec, track.album)
            ?: LyricsMatchPolicy.pick(client.search(track.title, track.artist), track.durationSec, track.album)
        when {
            picked == null -> LyricsState.NotFound(track)
            picked.instrumental -> LyricsState.Instrumental(track)
            else -> LyricsState.Found(
                track = track,
                lines = picked.syncedLyrics?.let { LrcParser.parse(it) }.orEmpty(),
                plainLyrics = picked.plainLyrics,
                sourceId = picked.id,
            )
        }
    } catch (e: Exception) {
        LyricsState.Failed(track, e.message ?: e.javaClass.simpleName)
    }

    private fun publish(track: TrackInfo, result: LyricsState) {
        synchronized(lock) { if (track != currentTrack) return }
        _state.value = result
        when (result) {
            is LyricsState.Found ->
                if (result.isSynced) AppLog.i("$TAG: found ${result.lines.size} synced lines for $track (lrclib id ${result.sourceId})")
                else AppLog.i("$TAG: only plain lyrics for $track (lrclib id ${result.sourceId})")
            is LyricsState.Instrumental -> AppLog.i("$TAG: $track is instrumental")
            is LyricsState.NotFound -> AppLog.i("$TAG: no lyrics found for $track")
            is LyricsState.Failed -> AppLog.w("$TAG: lookup failed for $track: ${result.reason}")
            else -> Unit
        }
        startLineLogger()
    }

    /**
     * Logs each new line as the song reaches it, so sync can be checked in logcat before
     * the on-screen strip exists.
     * TODO(lyrics UI): drive the strip from here and lower these logs to debug.
     */
    private fun startLineLogger() {
        tickJob?.cancel()
        tickJob = scope.launch {
            while (isActive) {
                val found = _state.value as? LyricsState.Found ?: return@launch
                if (found.isSynced) {
                    val pos = positionMs()
                    val idx = LrcParser.indexAt(found.lines, pos)
                    if (idx != lastLoggedIndex) {
                        lastLoggedIndex = idx
                        val text = found.lines.getOrNull(idx)?.text ?: "(intro)"
                        AppLog.i("$TAG: ${formatMs(pos)} line ${idx + 1}/${found.lines.size}: $text")
                    }
                }
                delay(TICK_MS)
            }
        }
    }

    private fun formatMs(ms: Long) = "%d:%02d.%d".format(ms / 60_000, (ms / 1000) % 60, (ms / 100) % 10)
}
