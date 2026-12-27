package com.andrerinas.openheadunit.lyrics

import android.content.Context
import android.net.Network
import android.os.Build
import com.andrerinas.openheadunit.ssl.ConscryptInitializer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** A service answered with an HTTP status other than 200/404. [retryAfterSec]: how long it asked to wait. */
class LyricsHttpException(val code: Int, val retryAfterSec: Long? = null) : IOException("HTTP $code")

/**
 * Drivxfnx: the request every lyrics source makes, the weather and the updates. Blocking: call it off the main thread.
 *
 * [context] lets Android < 7.1 use up-to-date root certificates, and Android < 5 TLS 1.2 (Conscrypt), as
 * the platform HTTPS stack there can't reach these services.
 */
class LyricsHttp(
    private val context: Context?,
    private val userAgent: String = LyricsNetworks.USER_AGENT,
    /**
     * The network each request is bound to (e.g. the phone's hotspot), or null for the system
     * default. Asked per request, so a network that comes up mid-session is used at once.
     */
    private val network: () -> Network?,
) {
    /** The text at [url], or null when there is none (HTTP 404). */
    fun get(url: URL): String? {
        val conn = connect(url)
        try {
            return when (val code = conn.responseCode) {
                200 -> read(conn.inputStream)
                404 -> null
                else -> throw LyricsHttpException(code, conn.getHeaderField("Retry-After")?.trim()?.toLongOrNull())
            }
        } finally {
            conn.disconnect()
        }
    }

    /** The connection to [url], for an answer that is no text. The caller reads and closes it. */
    fun connect(url: URL): HttpURLConnection {
        val conn = LyricsNetworks.open(url, if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) network() else null, userAgent)
        if (conn is HttpsURLConnection && context != null) {
            ConscryptInitializer.httpsSocketFactory(context)?.let { conn.sslSocketFactory = it }
        }
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        return conn
    }

    private fun read(input: InputStream): String = input.use {
        val out = ByteArrayOutputStream()
        val part = ByteArray(8_192)
        while (true) {
            val n = it.read(part)
            if (n < 0) break
            out.write(part, 0, n)
            check(out.size() <= MAX_BYTES) { "answer too long" }
        }
        out.toString("UTF-8")
    }

    private companion object {
        const val TIMEOUT_MS = 8_000
        /** A song's lyrics take up to about 200 kB; the memory of a head unit is small. */
        const val MAX_BYTES = 2_000_000
    }
}
