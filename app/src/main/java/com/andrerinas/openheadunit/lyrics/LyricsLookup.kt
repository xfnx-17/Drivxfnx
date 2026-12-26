package com.andrerinas.openheadunit.lyrics

import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import java.io.IOException

/** Where lyrics come from. */
enum class LyricsSource {
    LRCLIB, LRC_RED;

    companion object {
        /** Who is asked, in which order, for the Sources [setting]. LRC.RED only when [lrcRed] may be asked at all. */
        fun order(setting: Int, lrcRed: Boolean): List<LyricsSource> = when {
            !lrcRed || setting == Settings.LYRICS_SOURCES_LRCLIB_ONLY -> listOf(LRCLIB)
            setting == Settings.LYRICS_SOURCES_LRC_RED_FIRST -> listOf(LRC_RED, LRCLIB)
            else -> listOf(LRCLIB, LRC_RED)
        }
    }
}

/**
 * Drivxfnx: looks one song up in the sources, in [order]. [ask] makes the requests.
 *
 * The first source with synced lyrics (or that knows the song is instrumental) wins; plain lyrics count
 * only when no source has synced ones. A source that answered is not asked again when [run] is repeated,
 * and LRC.RED not even when it answered with an error, and only once when no answer came: that service
 * asks for few requests.
 */
class LyricsLookup(
    private val track: TrackInfo,
    private val order: List<LyricsSource>,
    /** Asks one source. Throws when it does not answer. */
    private val ask: (LyricsSource) -> LyricsState,
) {
    private val answers = LinkedHashMap<LyricsSource, LyricsState>()
    private var lrcRedRefused = false
    private var lrcRedSilent = 0

    /** False while a source has not answered: the result may be better the next time the song plays. */
    val complete get() = order.all { it in answers } || answers.values.any(::isFinal)

    /** The best answer. Throws the error when there is none and another try may help. */
    fun run(): LyricsState {
        var failure: Exception? = null
        for (source in order) {
            if (source == LyricsSource.LRC_RED && lrcRedRefused) continue
            val answer = answers[source] ?: try {
                ask(source).also { answers[source] = it }
            } catch (e: Exception) {
                if (source == LyricsSource.LRCLIB) failure = e
                else {
                    lrcRedRefused = when {
                        e !is IOException || e is LyricsHttpException -> true
                        // Without internet the request never left.
                        LyricsFailure.classify(e, System.currentTimeMillis()) == LyricsFailure.NO_INTERNET -> false
                        else -> lrcRedSilent++ > 0
                    }
                    if (!lrcRedRefused && failure == null) failure = e
                    AppLog.w("Lyrics: LRC.RED gave nothing for $track (${e.javaClass.simpleName}: ${e.message})")
                }
                continue
            }
            if (isFinal(answer)) return answer
        }
        return answers.values.firstOrNull { it is LyricsState.Found } ?: failure?.let { throw it } ?: LyricsState.NotFound(track)
    }

    private fun isFinal(s: LyricsState) = s is LyricsState.Instrumental || s is LyricsState.Found && s.isSynced
}

/** Drivxfnx: how long a service is left alone after "too many requests" (HTTP 429). Times are of a clock that never jumps. */
class RequestPause {
    private var untilMs = Long.MIN_VALUE
    private var nextMs = FIRST_MS

    @Synchronized fun isOver(nowMs: Long) = nowMs >= untilMs

    /** Each time in a row doubles the pause, up to an hour; the service may ask for a longer one. */
    @Synchronized fun start(nowMs: Long, retryAfterSec: Long?) {
        untilMs = nowMs + maxOf(nextMs, (retryAfterSec ?: 0).coerceIn(0, DAY_SEC) * 1_000)
        nextMs = (nextMs * 2).coerceAtMost(LONGEST_MS)
    }

    @Synchronized fun answered() { nextMs = FIRST_MS }

    private companion object {
        const val FIRST_MS = 60_000L
        const val LONGEST_MS = 3_600_000L
        const val DAY_SEC = 86_400L
    }
}
