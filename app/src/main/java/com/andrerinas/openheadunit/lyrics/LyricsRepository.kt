package com.andrerinas.openheadunit.lyrics

import android.content.Context
import android.os.SystemClock
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** The song the phone reports over Android Auto. [artist] may be empty: some players send none. */
data class TrackInfo(val title: String, val artist: String, val album: String?, val durationSec: Int?) {
    override fun toString() = "'$title' by '$artist'" + (album?.let { " [$it]" } ?: "") + (durationSec?.let { " ${it}s" } ?: "")
}

sealed class LyricsState {
    /** No song info from the phone yet (or no session). */
    object Idle : LyricsState()
    /** The phone sent song info without a title, so there is nothing to search for. */
    data class NoTitle(val artist: String) : LyricsState()
    data class Loading(val track: TrackInfo) : LyricsState()
    /** [lines] is empty when only [plainLyrics] exist (no time stamps). */
    data class Found(
        val track: TrackInfo, val lines: List<LyricLine>, val plainLyrics: String?,
        val source: LyricsSource, val sourceId: String,
    ) : LyricsState() {
        val isSynced get() = lines.isNotEmpty()
    }
    data class Instrumental(val track: TrackInfo) : LyricsState()
    data class NotFound(val track: TrackInfo) : LyricsState()
    data class Failed(val track: TrackInfo, val kind: LyricsFailure, val detail: String, val willRetry: Boolean) : LyricsState()
}

/**
 * Looks up lyrics for the song playing on the phone and keeps track of the song position.
 *
 * Fed from AapService with the now-playing data Android Auto already sends, so it works
 * whatever the "AA now playing on media session" setting is. One lookup per song; results
 * are cached in memory so replays need no network. Failed lookups (no internet yet, a wrong
 * clock) are retried a few times, since a head unit often gets internet after the session starts.
 */
object LyricsRepository {
    private const val TAG = "Lyrics"
    private const val CACHE_SIZE = 50
    private const val TICK_MS = 200L
    private const val LENGTH_WAIT_MS = 1_000L
    private val RETRY_DELAYS_MS = longArrayOf(20_000, 60_000, 120_000)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var appContext: Context? = null

    // Bind each request to a network that really reaches the internet (normally the
    // phone's hotspot in Headunit Server mode), never one Android hasn't validated.
    private val network = { appContext?.let { ctx -> LyricsNetworks.pick(ctx)?.first } }
    private val lrclib by lazy { LrclibClient(LyricsHttp(appContext, network = network)::get) }
    private val lrcRed by lazy { LrcRedClient(LyricsHttp(appContext, LrcRedClient.USER_AGENT, network)::get) }
    private val lrcRedPause = RequestPause()

    private val clock = PlaybackClock()
    private val lock = Any()

    private val cache = object : LinkedHashMap<TrackInfo, LyricsState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<TrackInfo, LyricsState>) = size > CACHE_SIZE
    }

    private val _state = MutableStateFlow<LyricsState>(LyricsState.Idle)
    val state: StateFlow<LyricsState> = _state

    /** Wall-clock time of the last state change, for the Settings status line. */
    @Volatile var stateChangedAtMs: Long = 0L
        private set

    private var currentTrack: TrackInfo? = null
    private var lookupJob: Job? = null
    private var tickJob: Job? = null
    private var lastLoggedIndex = Int.MIN_VALUE

    /** Call once with any context; the application context is kept (TLS setup for old Android, strings). */
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
    }

    /** New now-playing info from the phone. Ignored if it's the same song. */
    fun onTrack(title: String?, artist: String?, album: String?, durationSec: Int?) {
        val t = title?.trim().orEmpty()
        val a = artist?.trim().orEmpty()
        if (t.isEmpty()) {
            // Only when no song is known yet: never replace lyrics already found for this song.
            if (synchronized(lock) { currentTrack == null }) {
                AppLog.i("$TAG: song info without a title (artist '$a'), nothing to search for")
                setState(LyricsState.NoTitle(a))
            }
            return
        }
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
        startLookup(track)
    }

    /** Look the current song up again now (e.g. after a failure). False when there is no song. */
    fun retry(): Boolean {
        val track = synchronized(lock) { currentTrack } ?: return false
        val state = _state.value
        if (state is LyricsState.Found || state is LyricsState.Instrumental || state is LyricsState.Loading) return false
        synchronized(lock) { cache.remove(track) }
        AppLog.i("$TAG: retry requested for $track")
        startLookup(track)
        return true
    }

    /** Lyrics set to Off in Settings: no song is sent anywhere. */
    private fun switchedOff() = appContext?.let { Settings(it).lyricsMode == Settings.LYRICS_MODE_OFF } ?: false

    /** The lyrics mode was saved: stop looking up when it is off, or look up the current song when it is on again. */
    fun onModeChanged() {
        val track = synchronized(lock) { currentTrack } ?: return
        if (switchedOff() || _state.value == LyricsState.Idle || _state.value is LyricsState.Failed) startLookup(track)
    }

    /** The Sources setting was saved: the next answer may be a different one, so nothing found before counts. */
    fun onSourcesChanged() {
        val track = synchronized(lock) { cache.clear(); currentTrack } ?: return
        startLookup(track)
    }

    private fun sources() = LyricsSource.order(
        appContext?.let { Settings(it).lyricsSources } ?: Settings.LYRICS_SOURCES_LRCLIB_FIRST,
        lrcRed = LrcRedClient.CONTACT.isNotEmpty())

    /** Asked before every request: a lookup outlives its song by the request it is waiting for. */
    private fun mayAsk(source: LyricsSource, track: TrackInfo) =
        synchronized(lock) { track == currentTrack } && !switchedOff() && source in sources()

    /** One step under the lock: a settings import calls this off the main thread, and the song may change meanwhile. */
    private fun startLookup(track: TrackInfo) {
        synchronized(lock) {
            if (track != currentTrack) return
            lookupJob?.cancel()
            if (switchedOff()) {
                setState(LyricsState.Idle)
                return
            }
            setState(LyricsState.Loading(track))
            val lookup = LyricsLookup(track, sources()) { ask(it, track) }
            lookupJob = scope.launch {
                // CarPlay tells the length a moment after the title. That counts as a new song, so nobody is asked for this one.
                if (track.durationSec == null) delay(LENGTH_WAIT_MS)
                var attempt = 0
                while (isActive) {
                    val result = runLookup(lookup, track, willRetry = attempt < RETRY_DELAYS_MS.size)
                    synchronized(lock) {
                        // A blocking request outlives cancel(), so its late answer is dropped here.
                        if (!isActive || track != currentTrack || switchedOff()) return@launch
                        if (result !is LyricsState.Failed && lookup.complete) cache[track] = result
                        publish(track, result)
                    }
                    if (result !is LyricsState.Failed || !result.willRetry) return@launch
                    delay(RETRY_DELAYS_MS[attempt++])
                    synchronized(lock) {
                        if (!isActive || track != currentTrack || switchedOff()) return@launch
                        setState(LyricsState.Loading(track))
                    }
                }
            }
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
        setState(LyricsState.Idle)
    }

    /** One line describing the current state, for the strip (long-press) and Settings. */

    /** Status plus which network lyrics use, e.g. "Found 38 lines… · Internet via Bluetooth". */
    fun statusWithNetwork(context: Context, state: LyricsState = _state.value): String =
        statusText(context, state) + "\n" + networkLine(context)

    /** True when no network reaches the internet (so a tap can open Wi-Fi settings to join the phone's hotspot). */
    fun noInternet(context: Context): Boolean = LyricsNetworks.pick(context) == null

    fun networkLine(context: Context): String {
        val all = LyricsNetworks.snapshot(context)
        val picked = LyricsNetworkPolicy.pick(all)
        return when {
            picked != null -> context.getString(R.string.lyrics_net_via, LyricsNetworks.label(context, picked.transport))
            else -> context.getString(R.string.lyrics_net_none)
        }
    }

    fun statusText(context: Context, state: LyricsState): String = when (state) {
        LyricsState.Idle -> context.getString(R.string.lyrics_status_no_song)
        is LyricsState.NoTitle -> context.getString(R.string.lyrics_status_no_title)
        is LyricsState.Loading -> context.getString(R.string.lyrics_status_searching, songName(state.track))
        is LyricsState.Found ->
            if (state.isSynced) context.getString(R.string.lyrics_status_found, state.lines.size, songName(state.track))
            else context.getString(R.string.lyrics_status_plain, songName(state.track))
        is LyricsState.Instrumental -> context.getString(R.string.lyrics_status_instrumental, songName(state.track))
        is LyricsState.NotFound -> context.getString(R.string.lyrics_status_no_match, songName(state.track))
        is LyricsState.Failed -> {
            val base = when (state.kind) {
                LyricsFailure.NO_INTERNET -> context.getString(R.string.lyrics_status_no_internet)
                LyricsFailure.TIMEOUT -> context.getString(R.string.lyrics_status_timeout)
                LyricsFailure.CLOCK -> context.getString(R.string.lyrics_status_clock,
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date()))
                LyricsFailure.TLS -> context.getString(R.string.lyrics_status_tls)
                LyricsFailure.HTTP -> context.getString(R.string.lyrics_status_http, state.detail)
                LyricsFailure.OTHER -> context.getString(R.string.lyrics_status_other, state.detail)
            }
            if (state.willRetry) base + " " + context.getString(R.string.lyrics_status_retrying) else base
        }
    }

    private fun songName(track: TrackInfo) =
        if (track.artist.isEmpty()) track.title else "${track.title} – ${track.artist}"

    private fun ask(source: LyricsSource, track: TrackInfo): LyricsState = when {
        !mayAsk(source, track) -> LyricsState.NotFound(track)
        source == LyricsSource.LRCLIB -> askLrclib(track)
        else -> askLrcRed(track)
    }

    private fun askLrclib(track: TrackInfo): LyricsState {
        val exact = lrclib.get(track.title, track.artist, track.album, track.durationSec)
        val picked = LyricsMatchPolicy.pick(listOfNotNull(exact), track.durationSec, track.album)
            ?: if (!mayAsk(LyricsSource.LRCLIB, track)) null
            else LyricsMatchPolicy.pick(lrclib.search(track.title, track.artist), track.durationSec, track.album)
        return when {
            picked == null -> LyricsState.NotFound(track)
            picked.instrumental -> LyricsState.Instrumental(track)
            else -> LyricsState.Found(
                track = track,
                lines = picked.syncedLyrics?.let { LrcParser.parse(it) }.orEmpty(),
                plainLyrics = picked.plainLyrics,
                source = LyricsSource.LRCLIB,
                sourceId = picked.id.toString(),
            )
        }
    }

    private fun askLrcRed(track: TrackInfo): LyricsState {
        // Without an artist no hit could be trusted.
        if (track.artist.isBlank()) return LyricsState.NotFound(track)
        if (!lrcRedPause.isOver(SystemClock.elapsedRealtime())) throw LyricsHttpException(429)
        try {
            val hit = lrcRed.find(track)
            val lines = if (hit == null || !mayAsk(LyricsSource.LRC_RED, track)) emptyList() else lrcRed.lines(hit.isrc)
            lrcRedPause.answered()
            return if (hit == null || lines.isEmpty()) LyricsState.NotFound(track)
            else LyricsState.Found(track, lines, plainLyrics = null, source = LyricsSource.LRC_RED, sourceId = hit.isrc)
        } catch (e: LyricsHttpException) {
            if (e.code == 429) lrcRedPause.start(SystemClock.elapsedRealtime(), e.retryAfterSec)
            throw e
        }
    }

    private fun runLookup(lookup: LyricsLookup, track: TrackInfo, willRetry: Boolean): LyricsState = try {
        lookup.run()
    } catch (e: Exception) {
        val kind = LyricsFailure.classify(e, System.currentTimeMillis())
        appContext?.let { AppLog.i("$TAG: networks at failure: ${LyricsNetworks.describe(LyricsNetworks.snapshot(it))}") }
        val detail = if (e is LyricsHttpException) e.code.toString() else e.javaClass.simpleName
        AppLog.w("$TAG: lookup failed for $track: $kind (${e.javaClass.name}: ${e.message})")
        LyricsState.Failed(track, kind, detail, willRetry)
    }

    private fun setState(s: LyricsState) {
        _state.value = s
        stateChangedAtMs = System.currentTimeMillis()
    }

    private fun publish(track: TrackInfo, result: LyricsState) {
        synchronized(lock) { if (track != currentTrack) return }
        setState(result)
        when (result) {
            is LyricsState.Found ->
                if (result.isSynced) AppLog.i("$TAG: found ${result.lines.size} synced lines for $track (${result.source} ${result.sourceId}, " +
                    "word times in ${result.lines.count { it.words.isNotEmpty() }})")
                else AppLog.i("$TAG: only plain lyrics for $track (${result.source} ${result.sourceId})")
            is LyricsState.Instrumental -> AppLog.i("$TAG: $track is instrumental")
            is LyricsState.NotFound -> AppLog.i("$TAG: no lyrics found for $track")
            else -> Unit
        }
        startLineLogger()
    }

    /**
     * Debug aid: logs each new line as the song reaches it (only at log level Debug or
     * Verbose). The on-screen strip (LyricsStripView) does its own timing.
     */
    private fun startLineLogger() {
        tickJob?.cancel()
        if (!AppLog.LOG_DEBUG) return
        tickJob = scope.launch {
            while (isActive) {
                val found = _state.value as? LyricsState.Found ?: return@launch
                if (found.isSynced) {
                    val pos = positionMs()
                    val idx = LrcParser.indexAt(found.lines, pos)
                    if (idx != lastLoggedIndex) {
                        lastLoggedIndex = idx
                        val text = found.lines.getOrNull(idx)?.text ?: "(intro)"
                        AppLog.d("$TAG: ${formatMs(pos)} line ${idx + 1}/${found.lines.size}: $text")
                    }
                }
                delay(TICK_MS)
            }
        }
    }

    private fun formatMs(ms: Long) = "%d:%02d.%d".format(ms / 60_000, (ms / 1000) % 60, (ms / 100) % 10)
}
