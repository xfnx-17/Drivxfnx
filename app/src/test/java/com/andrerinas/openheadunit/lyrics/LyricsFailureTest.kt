package com.andrerinas.openheadunit.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLHandshakeException

class LyricsFailureTest {
    private val now = LyricsFailure.CLOCK_FLOOR_MS + 86_400_000L // a correct clock
    private val wrongClock = 1_262_304_000_000L // 2010-01-01, a head unit that lost its date

    private fun wrapped(cause: Throwable) = IOException("outer", cause)

    @Test fun noInternet() {
        assertEquals(LyricsFailure.NO_INTERNET, LyricsFailure.classify(UnknownHostException("lrclib.net"), now))
        assertEquals(LyricsFailure.NO_INTERNET, LyricsFailure.classify(ConnectException("refused"), now))
        assertEquals(LyricsFailure.NO_INTERNET, LyricsFailure.classify(java.net.SocketException("Network is unreachable"), now))
    }

    @Test fun timeout() {
        assertEquals(LyricsFailure.TIMEOUT, LyricsFailure.classify(SocketTimeoutException(), now))
    }

    @Test fun certificateDateErrorsMeanTheClockIsWrong() {
        val expired = SSLHandshakeException("handshake").apply { initCause(CertificateExpiredException()) }
        val notYet = SSLHandshakeException("handshake").apply { initCause(CertificateNotYetValidException()) }
        assertEquals(LyricsFailure.CLOCK, LyricsFailure.classify(expired, now))
        assertEquals(LyricsFailure.CLOCK, LyricsFailure.classify(wrapped(notYet), now))
    }

    @Test fun tlsErrorIsBlamedOnTheClockOnlyWhenTheClockIsImpossible() {
        val tls = SSLHandshakeException("Trust anchor for certification path not found")
        assertEquals(LyricsFailure.TLS, LyricsFailure.classify(tls, now))
        assertEquals(LyricsFailure.CLOCK, LyricsFailure.classify(tls, wrongClock))
    }

    @Test fun httpAndOther() {
        assertEquals(LyricsFailure.HTTP, LyricsFailure.classify(LyricsHttpException(503), now))
        assertEquals(LyricsFailure.OTHER, LyricsFailure.classify(IllegalStateException("bad json"), now))
    }

    @Test fun clockFloorIs1December2026() {
        assertEquals(1_796_083_200_000L, LyricsFailure.CLOCK_FLOOR_MS)
    }
}
