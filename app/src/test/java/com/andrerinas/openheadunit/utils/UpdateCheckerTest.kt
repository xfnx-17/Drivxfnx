package com.andrerinas.openheadunit.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** What "Check for updates" makes of the list of releases that GitHub sends. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class UpdateCheckerTest {

    private val releases = "https://github.com/xfnx-17/Drivxfnx/releases"

    private fun release(version: String, more: String = "", apk: Boolean = true) = """
        {"tag_name": "v$version", "html_url": "$releases/tag/v$version", $more
         "assets": [${if (apk) """{"name": "Drivxfnx-$version.apk", "state": "uploaded",
            "browser_download_url": "$releases/download/v$version/Drivxfnx-$version.apk"}""" else ""}]}"""

    private fun read(vararg listed: String, android: Int = 27, current: String = "1.0.0") =
        UpdateChecker.read(listed.joinToString(",", "[", "]"), current, isPlayStore = false, android = android)

    @Test
    fun `a small new version is loaded inside the app`() {
        val got = read(release("1.0.1"), release("1.0.0"))
        assertTrue(got.isUpdateAvailable)
        assertEquals("1.0.1", got.latestVersionName)
        assertEquals("$releases/download/v1.0.1/Drivxfnx-1.0.1.apk", got.apkUrl)
        assertTrue(got.inApp)
        assertTrue(read(release("1.4.0")).inApp)
    }

    @Test
    fun `a new main version opens its page in the browser`() {
        val got = read(release("2.0.0"), release("1.0.1"))
        assertTrue(got.isUpdateAvailable)
        assertTrue(got.isMajor)
        assertFalse(got.inApp)
        assertEquals("$releases/tag/v2.0.0", got.releaseUrl)
    }

    @Test
    fun `below Android 7 the browser loads the file`() {
        val got = read(release("1.0.1"), android = 23)
        assertTrue(got.isUpdateAvailable)
        assertFalse(got.inApp)
        assertFalse(got.isMajor)
    }

    @Test
    fun `the installed version is the newest`() {
        assertFalse(read(release("1.0.0")).isUpdateAvailable)
        assertFalse(read(release("0.9.9")).isUpdateAvailable)
    }

    @Test
    fun `test versions and drafts are offered to nobody`() {
        val got = read(release("1.0.2-test", """"prerelease": true,"""), release("1.0.3", """"draft": true,"""), release("1.0.0"))
        assertFalse(got.isUpdateAvailable)
        assertFalse("the box was forgotten", read(release("1.0.2-test"), release("1.0.0")).isUpdateAvailable)
        val builtName = release("1.0.2-test").replace("Drivxfnx-1.0.2-test.apk", "com.xfnx.drivxfnx_1.0.2.apk")
        assertFalse("only the tag says it", read(builtName, release("1.0.0")).isUpdateAvailable)
    }

    @Test
    fun `whoever runs a test version gets the real one`() {
        assertTrue(read(release("1.0.1"), current = "1.0.1-test").inApp)
        assertFalse(read(release("1.0.0"), current = "1.0.1-test").isUpdateAvailable)
    }

    @Test
    fun `an answer without any release is no proof that the app is up to date`() {
        assertThrows(IOException::class.java) { read() }
        assertThrows(IOException::class.java) { read(release("1.0.2-test", """"prerelease": true,""")) }
        assertThrows(IOException::class.java) { read(release("latest")) }
    }

    @Test
    fun `a release that still waits for its file is not offered yet`() {
        val got = read(release("1.0.1", apk = false), release("1.0.0"))
        assertFalse(got.isUpdateAvailable)
        assertEquals("$releases/download/v1.0.0/Drivxfnx-1.0.0.apk", got.apkUrl)
        assertNull(read(release("1.0.1", apk = false)).apkUrl)
    }
}
