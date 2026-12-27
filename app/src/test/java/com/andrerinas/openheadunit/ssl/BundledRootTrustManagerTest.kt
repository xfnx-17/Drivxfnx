package com.andrerinas.openheadunit.ssl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.security.cert.X509Certificate

class BundledRootTrustManagerTest {

    private fun load(name: String): X509Certificate =
        File("src/main/res/raw/$name.pem").inputStream().use { BundledRootTrustManager.parse(it) }

    private fun sha256(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    @Test
    fun eccRootIsUserTrustEccPinnedByFingerprint() {
        val cert = load("usertrust_ecc_root")
        assertEquals(
            "4F:F4:60:D5:4B:9C:86:DA:BF:BC:FC:57:12:E0:40:0D:2B:ED:3F:BC:4D:4F:BD:AA:86:E0:6A:DC:D2:A9:AD:7A",
            sha256(cert)
        )
        assertTrue(cert.subjectX500Principal.name.contains("USERTrust ECC Certification Authority"))
    }

    @Test
    fun rsaRootIsUserTrustRsaPinnedByFingerprint() {
        val cert = load("usertrust_rsa_root")
        assertEquals(
            "E7:93:C9:B0:2F:D8:AA:13:E2:1C:31:22:8A:CC:B0:81:19:64:3B:74:9C:89:89:64:B1:74:6D:46:C3:D4:CB:D2",
            sha256(cert)
        )
        assertTrue(cert.subjectX500Principal.name.contains("USERTrust RSA Certification Authority"))
    }

    @Test
    fun isrgRootIsPinnedByFingerprint() {
        val cert = load("isrg_root_x1")
        assertEquals(
            "96:BC:EC:06:26:49:76:F3:74:60:77:9A:CF:28:C5:A7:CF:E8:A3:C0:AA:E1:1A:8F:FC:EE:05:C0:BD:DF:08:C6",
            sha256(cert)
        )
        assertTrue(cert.subjectX500Principal.name.contains("ISRG Root X1"))
    }

    @Test
    fun allRootsAreSelfSignedCertificateAuthorities() {
        for (cert in listOf(load("usertrust_ecc_root"), load("usertrust_rsa_root"), load("isrg_root_x1"))) {
            assertEquals(cert.subjectX500Principal, cert.issuerX500Principal)
            cert.verify(cert.publicKey)
            assertTrue(cert.basicConstraints >= 0)
        }
    }

    @Test
    fun acceptedIssuersCarryTheBundledRootsBesideTheSystemOnes() {
        val roots = listOf(load("usertrust_ecc_root"), load("usertrust_rsa_root"))
        val issuers = BundledRootTrustManager(roots).acceptedIssuers.toList()
        assertTrue(issuers.containsAll(roots))
    }
}
