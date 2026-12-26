package com.andrerinas.openheadunit.lyrics

import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.net.URLEncoder

/**
 * Minimal client for LRCLIB (https://lrclib.net), a free, open lyrics database that needs
 * no API key. [fetch] makes the request, see [LyricsHttp].
 */
class LrclibClient(private val fetch: (URL) -> String?) {

    /** Exact lookup. Returns null when LRCLIB has no entry (HTTP 404) or the artist is unknown. */
    fun get(track: String, artist: String, album: String?, durationSec: Int?): LyricsCandidate? {
        if (artist.isBlank()) return null
        val params = buildList {
            add("track_name" to track)
            add("artist_name" to artist)
            if (!album.isNullOrBlank()) add("album_name" to album)
            if (durationSec != null && durationSec > 0) add("duration" to durationSec.toString())
        }
        val body = request("/get", params) ?: return null
        return parse(JSONObject(body))
    }

    /** Looser search by title and artist, or by title alone when the phone sent no artist. */
    fun search(track: String, artist: String): List<LyricsCandidate> {
        val params = if (artist.isBlank()) listOf("q" to track)
            else listOf("track_name" to track, "artist_name" to artist)
        val body = request("/search", params) ?: return emptyList()
        val arr = JSONArray(body)
        return (0 until arr.length()).map { parse(arr.getJSONObject(it)) }
    }

    private fun request(path: String, params: List<Pair<String, String>>): String? {
        val query = params.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        return fetch(URL("https://lrclib.net/api$path?$query"))
    }

    private fun parse(o: JSONObject) = LyricsCandidate(
        id = o.optLong("id"),
        trackName = o.optString("trackName"),
        artistName = o.optString("artistName"),
        albumName = o.optStringOrNull("albumName"),
        durationSec = if (o.has("duration") && !o.isNull("duration")) o.optDouble("duration").toInt() else null,
        instrumental = o.optBoolean("instrumental"),
        syncedLyrics = o.optStringOrNull("syncedLyrics"),
        plainLyrics = o.optStringOrNull("plainLyrics"),
    )

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).ifBlank { null } else null
}
