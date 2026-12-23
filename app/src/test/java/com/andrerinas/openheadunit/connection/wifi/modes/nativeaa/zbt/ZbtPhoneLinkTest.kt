package com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt

import android.os.SystemClock
import com.andrerinas.openheadunit.utils.AppLog
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ConnectException
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mockStatic

class ZbtPhoneLinkTest {
    private lateinit var clock: org.mockito.MockedStatic<SystemClock>
    private var elapsedMs = 10_000L
    private val logger = AppLog.LOGGER

    @Before fun setup() {
        clock = mockStatic(SystemClock::class.java)
        clock.`when`<Long> { SystemClock.elapsedRealtime() }.thenAnswer { elapsedMs }
        AppLog.LOGGER = object : AppLog.Logger {
            override fun println(priority: Int, tag: String, msg: String) = Unit
        }
    }

    @After fun tearDown() {
        AppLog.LOGGER = logger
        clock.close()
    }

    private fun bytes(hex: String) = hex.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    // Bodies a real daemon sent; see ZbtMessagesTest.
    private val greeting = ZbtFraming.encodeFrame(bytes(
        "08 82 02 12 24 72 72 61 65 66 64 61 76 2d 73 70 64 61 2d 34 33 30 35 2d 39 38 34 62 " +
            "2d 61 65 74 64 36 39 37 32 32 30 30 31 1a 07 43 41 52 38 30 33 32 22 0c 30 30 30 " +
            "32 35 42 44 33 35 30 42 43"), ZbtMessages.INIT_INFO)
    private val connected = ZbtFraming.encodeFrame(
        bytes("08 84 02 10 01 18 01 20 00 2a 0c 30 30 30 32 35 42 44 33 35 30 42 43"), ZbtMessages.LINK_INFO)
    private val gone = ZbtFraming.encodeFrame(
        bytes("08 84 02 10 01 18 00 20 00 2a 0c 30 30 30 32 35 42 44 33 35 30 42 43"), ZbtMessages.LINK_INFO)
    private val noHandsFree = ZbtFraming.encodeFrame(
        ZbtMessages.varintField(1, ZbtMessages.HFP_LINK_INFO) + ZbtMessages.varintField(2, 0), ZbtMessages.HFP_LINK_INFO)

    /** Sends [opening] at once and [reply] after the first thing the client writes; otherwise stays quiet. */
    private inner class Daemon(
        opening: ByteArray,
        private val reply: ByteArray = ByteArray(0),
        private val onQuiet: () -> Unit = {},
    ) : Socket() {
        val written = ByteArrayOutputStream()
        var closed = false
        private var data = opening
        private var at = 0

        override fun connect(endpoint: SocketAddress, timeout: Int) = Unit
        override fun setSoTimeout(timeout: Int) = Unit
        override fun close() { closed = true }
        override fun getOutputStream() = object : java.io.OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (written.size() == 0) { data = reply; at = 0 }
                written.write(b, off, len)
            }
        }
        override fun getInputStream() = object : InputStream() {
            override fun read(): Int = error("bulk read only")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (at >= data.size) {
                    elapsedMs += 3_000
                    onQuiet()
                    throw SocketTimeoutException()
                }
                val n = minOf(len, data.size - at)
                System.arraycopy(data, at, b, off, n)
                at += n
                return n
            }
        }
    }

    private fun slotIsFree() = ZbtDaemonReachability.observerOpening { true }!!.let {
        it.close()
        ZbtDaemonReachability.releaseObserver(it)
    }

    @Test fun `the opening reports answer without anything being sent`() {
        for ((frame, answer) in listOf(connected to ZbtPhoneLink.Answer.PHONE, gone to ZbtPhoneLink.Answer.NO_PHONE)) {
            val daemon = Daemon(greeting + noHandsFree + frame)
            assertEquals(answer, ZbtPhoneLink.read(socketFactory = { daemon }))
            assertEquals(0, daemon.written.size())
            assertTrue(daemon.closed)
            slotIsFree()
        }
    }

    @Test fun `a phone connected only for calls counts`() {
        val handsFree = ZbtFraming.encodeFrame(
            ZbtMessages.varintField(1, ZbtMessages.HFP_LINK_INFO) + ZbtMessages.varintField(2, 1), ZbtMessages.HFP_LINK_INFO)
        assertEquals(ZbtPhoneLink.Answer.PHONE, ZbtPhoneLink.read(socketFactory = { Daemon(greeting + gone + handsFree) }))
        assertEquals(ZbtPhoneLink.Answer.NO_PHONE, ZbtPhoneLink.read(socketFactory = { Daemon(greeting + gone) }))
    }

    @Test fun `a greeting without link state is followed by one read-only question`() {
        val daemon = Daemon(greeting, reply = connected)
        assertEquals(ZbtPhoneLink.Answer.PHONE, ZbtPhoneLink.read(socketFactory = { daemon }))
        assertArrayEquals(
            ZbtFraming.encodeFrame(ZbtMessages.encodeLinkInfoRequest(), ZbtMessages.LINK_INFO_REQUEST),
            daemon.written.toByteArray())
    }

    @Test fun `a silent daemon is left alone`() {
        val daemon = Daemon(ByteArray(0))
        assertEquals(ZbtPhoneLink.Answer.SILENT, ZbtPhoneLink.read(socketFactory = { daemon }))
        assertEquals(0, daemon.written.size())
        assertTrue(daemon.closed)
        slotIsFree()
    }

    @Test fun `a refused connection is told apart from a silent one`() {
        assertEquals(ZbtPhoneLink.Answer.REFUSED, ZbtPhoneLink.read(socketFactory = {
            object : Socket() {
                override fun connect(endpoint: SocketAddress, timeout: Int) = throw ConnectException()
            }
        }))
        slotIsFree()
    }

    @Test fun `no socket is opened beside our own carrier, whose own report is used`() {
        val claim = ZbtDaemonReachability.claimCarrier()
        try {
            val noSocket = { error("a second client") }
            assertEquals(ZbtPhoneLink.Answer.BUSY, ZbtPhoneLink.read(socketFactory = noSocket))
            claim.setLive(true)
            ZbtPhoneLink.onCarrierOpened()
            assertEquals(ZbtPhoneLink.Answer.BUSY, ZbtPhoneLink.read(socketFactory = noSocket))
            ZbtPhoneLink.onCarrierReport(linked = true)
            assertEquals(ZbtPhoneLink.Answer.PHONE, ZbtPhoneLink.read(socketFactory = noSocket))
            ZbtPhoneLink.onCarrierReport(linked = false)
            assertEquals(ZbtPhoneLink.Answer.NO_PHONE, ZbtPhoneLink.read(socketFactory = noSocket))
            ZbtPhoneLink.onCarrierReport(handsFree = true)
            assertEquals(ZbtPhoneLink.Answer.PHONE, ZbtPhoneLink.read(socketFactory = noSocket))
            ZbtPhoneLink.onCarrierReport(linked = true)
            ZbtPhoneLink.onCarrierReport(linked = false)
            assertEquals(ZbtPhoneLink.Answer.NO_PHONE, ZbtPhoneLink.read(socketFactory = noSocket))
            ZbtPhoneLink.onCarrierOpened()
            assertEquals(ZbtPhoneLink.Answer.BUSY, ZbtPhoneLink.read(socketFactory = noSocket))
        } finally {
            claim.close()
        }
    }

    @Test fun `a carrier that starts meanwhile gets the slot and nothing is sent`() {
        var claim: ZbtDaemonReachability.CarrierClaim? = null
        val daemon = Daemon(greeting, onQuiet = { if (claim == null) claim = ZbtDaemonReachability.claimCarrier() })
        try {
            assertEquals(ZbtPhoneLink.Answer.BUSY, ZbtPhoneLink.read(socketFactory = { daemon }))
            assertEquals(0, daemon.written.size())
            assertTrue(daemon.closed)
        } finally {
            claim?.close()
        }
    }

    @Test fun `an interrupted wait for the hands-free report is not a clear no`() {
        var claim: ZbtDaemonReachability.CarrierClaim? = null
        try {
            assertEquals(ZbtPhoneLink.Answer.BUSY, ZbtPhoneLink.read(socketFactory = {
                Daemon(greeting + gone, onQuiet = { claim = ZbtDaemonReachability.claimCarrier() })
            }))
        } finally {
            claim?.close()
        }
    }

    @Test fun `a check the user starts gets the slot`() {
        assertFalse(ZbtPhoneLink.giveWay())
        var gaveWay = false
        val user = Thread { gaveWay = ZbtPhoneLink.giveWay() }
        val daemon = Daemon(greeting, onQuiet = { user.start(); Thread.sleep(200) })
        assertEquals(ZbtPhoneLink.Answer.BUSY, ZbtPhoneLink.read(socketFactory = { daemon }))
        user.join(3_000)
        assertTrue(gaveWay)
        assertEquals(0, daemon.written.size())
        slotIsFree()
    }

    @Test fun `only a listener that did not greet counts as foreign, and not forever`() {
        fun after(outcome: ZbtIdentityProbe.Outcome): Boolean {
            ZbtDaemonReachability.forget()
            ZbtDaemonReachability.resolve(requireIdentity = true, identityDial = { outcome })
            return ZbtDaemonReachability.foreignListener()
        }
        try {
            assertFalse(after(ZbtIdentityProbe.Outcome.REFUSED))
            assertFalse(after(ZbtIdentityProbe.Outcome.IDENTIFIED))
            assertTrue(after(ZbtIdentityProbe.Outcome.UNCONFIRMED))
            elapsedMs += ZbtDaemonReachability.RECHECK_AFTER_MS
            assertFalse(ZbtDaemonReachability.foreignListener())
        } finally {
            ZbtDaemonReachability.forget()
        }
    }

    @Test fun `reading leaves the route caches alone`() {
        ZbtDaemonReachability.forget()
        ZbtPhoneLink.read(socketFactory = { Daemon(greeting + connected) })
        assertEquals(null, ZbtDaemonReachability.cached())
        assertEquals(null, ZbtDaemonReachability.cached(requireIdentity = true))
        assertFalse(ZbtDaemonReachability.carrierWantsClient())
    }
}
