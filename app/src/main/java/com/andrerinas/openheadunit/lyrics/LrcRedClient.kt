package com.andrerinas.openheadunit.lyrics

import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

/** One recording found on LRC.RED, named by its [isrc]. */
data class LrcRedHit(val isrc: String, val title: String, val artist: String, val durationSec: Double?)

/**
 * Drivxfnx: LRC.RED (https://lrc.red/api), free lyrics that often carry a time for every word.
 *
 * Its two conditions: say who is asking ([USER_AGENT]), and credit lrc.red with a link wherever its
 * lyrics are shown. One search and one fetch per song; [fetch] makes the request, see [LyricsHttp].
 */
class LrcRedClient(private val fetch: (URL) -> String?) {

    @Volatile private var lastFound: Pair<TrackInfo, LrcRedHit?>? = null

    /** The recording that is [track], or null. Remembered, so that lyrics lost on the way need no second search. */
    fun find(track: TrackInfo): LrcRedHit? {
        lastFound?.let { (song, hit) -> if (song == track) return hit }
        return LrcRedMatchPolicy.pick(search(track), track).also { lastFound = track to it }
    }

    fun search(track: TrackInfo): List<LrcRedHit> {
        val q = "${LrcRedMatchPolicy.withoutGuests(track.title)} ${track.artist}".trim()
        val body = fetch(URL("$SITE/search.json?q=${URLEncoder.encode(q, "UTF-8")}")) ?: return emptyList()
        val hits = JSONObject(body).optJSONArray("hits") ?: return emptyList()
        return (0 until hits.length()).mapNotNull { i ->
            val o = hits.optJSONObject(i) ?: return@mapNotNull null
            // It becomes part of the next address, so nothing but an ISRC may pass.
            val isrc = o.optString("isrc").takeIf(ISRC::matches) ?: return@mapNotNull null
            LrcRedHit(isrc, o.optString("title"), o.optString("artist"), o.optDouble("duration").takeIf { it > 0 })
        }
    }

    /** The timed lines, or none when the song has no lyrics or no times. */
    fun lines(isrc: String): List<LyricLine> {
        val ttml = fetch(URL("$SITE/s/$isrc.ttml")) ?: return emptyList()
        return try {
            TtmlParser.parse(ttml)
        } catch (e: Exception) {
            LrcParser.parse(fetch(URL("$SITE/s/$isrc.lrc")).orEmpty())
        }
    }

    companion object {
        const val SITE = "https://lrc.red"
        /** Where LRC.RED can reach the people behind the app. It is not asked while this is empty. */
        const val CONTACT = "afeefnaem@hacktivisthaven.tech"
        const val USER_AGENT = "${LyricsNetworks.USER_AGENT} (https://github.com/xfnx-17/Drivxfnx; $CONTACT)"
        private val ISRC = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")
    }
}
