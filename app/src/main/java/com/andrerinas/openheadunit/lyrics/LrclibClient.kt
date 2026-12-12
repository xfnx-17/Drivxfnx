package com.andrerinas.openheadunit.lyrics

import com.andrerinas.openheadunit.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Minimal client for LRCLIB (https://lrclib.net), a free, open lyrics database that needs
 * no API key. Blocking calls: run them off the main thread.
 */
class LrclibClient(private val baseUrl: String = "https://lrclib.net/api") {

    /** Exact lookup. Returns null when LRCLIB has no entry (HTTP 404). */
    fun get(track: String, artist: String, album: String?, durationSec: Int?): LyricsCandidate? {
        val params = buildList {
            add("track_name" to track)
            add("artist_name" to artist)
            if (!album.isNullOrBlank()) add("album_name" to album)
            if (durationSec != null && durationSec > 0) add("duration" to durationSec.toString())
        }
        val body = request("/get", params) ?: return null
        return parse(JSONObject(body))
    }

    /** Looser search by title and artist. */
    fun search(track: String, artist: String): List<LyricsCandidate> {
        val body = request("/search", listOf("track_name" to track, "artist_name" to artist)) ?: return emptyList()
        val arr = JSONArray(body)
        return (0 until arr.length()).map { parse(arr.getJSONObject(it)) }
    }

    private fun request(path: String, params: List<Pair<String, String>>): String? {
        val query = params.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
        val conn = URL("$baseUrl$path?$query").openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            // LRCLIB asks clients to identify themselves.
            conn.setRequestProperty("User-Agent", "Drivxfnx/${BuildConfig.VERSION_NAME}")
            return when (val code = conn.responseCode) {
                200 -> conn.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw IOException("LRCLIB HTTP $code")
            }
        } finally {
            conn.disconnect()
        }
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

    private companion object {
        const val TIMEOUT_MS = 8_000
    }
}
