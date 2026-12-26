package com.andrerinas.openheadunit.lyrics

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLException

/** Why a lyrics lookup failed, in terms a driver can act on. */
enum class LyricsFailure {
    /** No network, or the name lrclib.net can't be resolved. */
    NO_INTERNET,
    /** The server didn't answer in time. */
    TIMEOUT,
    /** HTTPS failed and the unit's clock looks wrong: certificates seem expired or not yet valid. */
    CLOCK,
    /** HTTPS (TLS) failed for another reason, e.g. an old Android TLS stack. */
    TLS,
    /** LRCLIB answered with an error status. */
    HTTP,
    OTHER;

    companion object {
        /**
         * Before this time the unit's clock is certainly wrong (the app didn't exist yet).
         * 2026-12-01T00:00:00Z.
         */
        const val CLOCK_FLOOR_MS = 1_796_083_200_000L

        fun classify(e: Throwable, nowMs: Long): LyricsFailure {
            val chain = generateSequence(e) { it.cause?.takeIf { c -> c !== it } }.take(10).toList()
            fun has(predicate: (Throwable) -> Boolean) = chain.any(predicate)
            return when {
                has { it is LyricsHttpException } -> HTTP
                has { it is CertificateExpiredException || it is CertificateNotYetValidException } -> CLOCK
                has { it is SSLException } -> if (nowMs < CLOCK_FLOOR_MS) CLOCK else TLS
                has { it is UnknownHostException || it is NoRouteToHostException || it is ConnectException } -> NO_INTERNET
                has { it is SocketTimeoutException } -> TIMEOUT
                has { it is SocketException && it.message.orEmpty().contains("unreachable", ignoreCase = true) } -> NO_INTERNET
                else -> OTHER
            }
        }
    }
}
