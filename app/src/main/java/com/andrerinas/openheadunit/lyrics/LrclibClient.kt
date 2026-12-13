package com.andrerinas.openheadunit.lyrics

import android.content.Context
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.ssl.ConscryptInitializer
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/** LRCLIB answered with an HTTP status other than 200/404. */
class LrclibHttpException(val code: Int) : IOException("LRCLIB HTTP $code")

/**
 * Minimal client for LRCLIB (https://lrclib.net), a free, open lyrics database that needs
 * no API key. Blocking calls: run them off the main thread.
 *
 * [context] lets Android < 5 use TLS 1.2 and up-to-date root certificates (Conscrypt), as
 * the platform HTTPS stack there can't reach LRCLIB.
 */
class LrclibClient(
    private val context: Context?,
    private val baseUrl: String = "https://lrclib.net/api",
) {
    /**
     * The network each request is bound to (e.g. the phone's hotspot), or null for the system
     * default. Asked per request, so a network that comes up mid-session is used at once.
     */
    var networkProvider: (() -> android.net.Network?)? = null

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
        val url = URL("$baseUrl$path?$query")
        val network = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) networkProvider?.invoke() else null
        val conn = (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        try {
            if (conn is HttpsURLConnection && context != null) {
                ConscryptInitializer.httpsSocketFactory(context)?.let { conn.sslSocketFactory = it }
            }
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            // LRCLIB asks clients to identify themselves.
            conn.setRequestProperty("User-Agent", "Drivxfnx/${BuildConfig.VERSION_NAME}")
            return when (val code = conn.responseCode) {
                200 -> conn.inputStream.bufferedReader().use { it.readText() }
                404 -> null
                else -> throw LrclibHttpException(code)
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
