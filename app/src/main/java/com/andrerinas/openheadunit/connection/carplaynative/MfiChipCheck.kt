package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.utils.AppLog
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * Drivxfnx: an I2C bus for the Apple MFi chip client that only talks to the one address the
 * read-only probe identified as an Apple chip. Any other address is refused and logged.
 */
class ChipOnlyI2cTransport(private val bus: String, private val chipAddress: Int) : I2cTransport {

    override fun write(address: Int, bytes: ByteArray): Boolean {
        if (address != chipAddress) return refuse("write", address)
        return MfiI2cNative.write(bus, address, bytes)
    }

    override fun read(address: Int, count: Int): ByteArray? {
        if (address != chipAddress) { refuse("read", address); return null }
        return MfiI2cNative.read(bus, address, count)
    }

    private fun refuse(what: String, address: Int): Boolean {
        AppLog.w("MfiChip: refused $what at 0x${address.toString(16)} on $bus (only 0x${chipAddress.toString(16)} is the Apple chip)")
        return false
    }
}

/**
 * Drivxfnx: Settings → Debug → CarPlay chip check. Finds the Apple chip with the read-only probe,
 * then over the auth protocol only: reads the protocol version and the certificate, signs a random
 * challenge, and verifies the signature with the certificate's public key. Every step is logged.
 * This is what native CarPlay needs from the unit; no iPhone is involved.
 */
object MfiChipCheck {

    class Report(val ok: Boolean, val lines: List<String>)

    fun run(): Report {
        val lines = mutableListOf<String>()
        fun say(s: String) { lines += s; AppLog.i("MfiChip: $s") }

        val probe = MfiDeepProbe.run() ?: return Report(false, listOf("The chip probe is already running"))
        val chip = probe.answers.firstOrNull { it.bytes != null && MfiProbePolicy.looksApple(it.bytes) }
            ?: return Report(false, listOf("No Apple MFi chip found (probe verdict ${probe.verdict})")).also { say(it.lines[0]) }
        say("Apple chip at ${chip.bus} 0x${chip.address.toString(16)}")

        val client = MfiChipClient(
            ChipOnlyI2cTransport(chip.bus, chip.address),
            nanoClock = System::nanoTime,
            sleepNanos = { ns -> Thread.sleep(ns / 1_000_000, (ns % 1_000_000).toInt()) },
        )
        return try {
            if (!client.probe()) return Report(false, lines + "The chip did not answer the client").also { say("The chip did not answer the client") }
            val major = client.protocolMajorRegister()
            say("Protocol major version $major (3 = ECDSA P-256 / SHA-256)")

            val cert = client.readCertificate()
            say("Certificate: ${cert.size} bytes, SHA-256 ${sha256(cert).take(16)}…")
            val x509 = parse(cert)
            if (x509 == null) {
                say("Certificate did not parse as X.509 / PKCS#7")
            } else {
                say("Certificate subject: ${x509.subjectX500Principal.name}")
                say("Issuer: ${x509.issuerX500Principal.name}, key ${x509.publicKey.algorithm}, valid until ${x509.notAfter}")
            }

            val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val signature = client.sign(challenge)
            say("Signed a 32-byte challenge: signature ${signature.size} bytes")
            val verified = x509?.let { verify(it, challenge, signature) }
            say(when (verified) {
                true -> "Signature VERIFIED with the certificate's public key"
                false -> "Signature did NOT verify with the certificate's public key"
                null -> "Signature not checked (no parsed certificate)"
            })
            Report(verified == true, lines)
        } catch (e: Exception) {
            say("Failed: ${e.javaClass.simpleName}: ${e.message}")
            Report(false, lines)
        }
    }

    private fun parse(der: ByteArray): X509Certificate? = try {
        CertificateFactory.getInstance("X.509").generateCertificates(der.inputStream()).firstOrNull() as? X509Certificate
    } catch (e: Exception) {
        AppLog.w("MfiChip: certificate parse: ${e.message}")
        null
    }

    /** Protocol 3 signs the digest it is given (no second hash); the chip returns raw r||s or DER. */
    private fun verify(cert: X509Certificate, digest: ByteArray, signature: ByteArray): Boolean = try {
        val der = if (signature.size == 64) EcdsaSignature.rawToDer(signature) else signature
        val v = try { Signature.getInstance("NONEwithECDSA") }
            catch (e: Exception) { Signature.getInstance("NONEwithECDSA", org.bouncycastle.jce.provider.BouncyCastleProvider()) }
        v.initVerify(cert.publicKey)
        v.update(digest)
        v.verify(der)
    } catch (e: Exception) {
        AppLog.w("MfiChip: verify: ${e.javaClass.simpleName}: ${e.message}")
        false
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
