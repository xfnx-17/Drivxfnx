package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.utils.AppLog
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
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

    /** [chip] is where the verified chip sits; set only when [ok]. */
    class Report(val ok: Boolean, val lines: List<String>, val chip: MfiChipStore.Location? = null)

    /** [known] is a chip verified before: used when the plain read no longer shows it (its register pointer moved). */
    fun run(known: MfiChipStore.Location? = null): Report = MfiDeepProbe.exclusive { check(known) } ?: Report(false, listOf("The chip probe or check is already running"))

    private fun check(known: MfiChipStore.Location?): Report {
        val lines = mutableListOf<String>()
        fun say(s: String) { lines += s; AppLog.i("MfiChip: $s") }

        val probe = MfiDeepProbe.probe()
        val chip = probe.answers.firstOrNull { it.bytes != null && MfiProbePolicy.looksApple(it.bytes) }
            ?.let { MfiChipStore.Location(it.bus, it.address) }
            // Never an address a kernel driver owns: the probe left it alone for a reason.
            ?: known?.takeIf { k -> probe.answers.any { it.bus == k.bus && it.address == k.address && it.owner == null } }
            ?: return Report(false, listOf("No Apple MFi chip found (probe verdict ${probe.verdict})")).also { say(it.lines[0]) }
        say("Apple chip at ${chip.bus} 0x${chip.address.toString(16)}")

        val client = MfiChipStore.client(chip)
        return try {
            if (!client.probe()) return Report(false, lines + "The chip did not answer the client").also { say("The chip did not answer the client") }
            // The same signer native CarPlay uses, so the check proves what a session will do.
            val signer = ChipSigner(client)
            val major = signer.protocolMajor()
            say("Protocol major version $major (3 = ECDSA P-256 / SHA-256, 2 = RSA / SHA-1)")

            val cert = signer.certificate()
            say("Certificate: ${cert.size} bytes, SHA-256 ${sha256(cert).take(16)}…")
            val x509 = CarPlayIdentityImport.leafOf(cert)
            if (x509 == null) {
                say("Certificate did not parse as X.509 / PKCS#7")
            } else {
                say("Certificate subject: ${x509.subjectX500Principal.name}")
                say("Issuer: ${x509.issuerX500Principal.name}, key ${x509.publicKey.algorithm}, valid until ${x509.notAfter}")
            }

            // Protocol 3: SHA-256 digest, ECDSA P-256. Protocol 2 (2.0C): SHA-1 digest, RSA.
            val ec = major == 3
            val message = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val digest = MessageDigest.getInstance(if (ec) "SHA-256" else "SHA-1").digest(message)
            val signature = signer.sign(digest)
            say("Signed a ${digest.size}-byte challenge: signature ${signature.size} bytes")
            val verified = x509?.let { verify(it, ec, message, signature) }
            say(when (verified) {
                true -> "Signature VERIFIED with the certificate's public key"
                false -> "Signature did NOT verify with the certificate's public key"
                null -> "Signature not checked (no parsed certificate)"
            })
            Report(verified == true, lines, chip.takeIf { verified == true })
        } catch (e: Exception) {
            say("Failed: ${e.javaClass.simpleName}: ${e.message}")
            Report(false, lines)
        }
    }

    /** As CarPlayIdentityImport checks an imported identity: the leaf's key over the original message. */
    private fun verify(cert: X509Certificate, ec: Boolean, message: ByteArray, signature: ByteArray): Boolean = try {
        val v = Signature.getInstance(if (ec) "SHA256withECDSA" else "SHA1withRSA")
        v.initVerify(cert.publicKey)
        v.update(message)
        v.verify(if (ec && signature.size == 64) EcdsaSignature.rawToDer(signature) else signature)
    } catch (e: Exception) {
        AppLog.w("MfiChip: verify: ${e.javaClass.simpleName}: ${e.message}")
        false
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
