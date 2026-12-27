package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import androidx.core.content.FileProvider
import com.andrerinas.openheadunit.App
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** FileProvider keeps the app's folders for the life of the process, but every test gets new ones. */
internal fun forgetFileProviderFolders() {
    (FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear()
}

/** An update that is loaded inside the app: only a complete file of this app and this signer reaches the installer. */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class AppUpdateTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val apk = AppUpdate.file(context)
    private val link = "https://example.org/Drivxfnx-1.0.1.apk"

    @Before
    fun setUp() = forgetFileProviderFolders()

    /** What a server answers with; no network is used. */
    private class Answer(private val code: Int, private val length: Int, private val body: InputStream) : HttpURLConnection(URL("https://example.org")) {
        override fun connect() {}
        override fun disconnect() {}
        override fun usingProxy() = false
        override fun getResponseCode() = code
        override fun getContentLength() = length
        override fun getInputStream() = body
    }

    private fun load(answer: Answer, max: Long = 1_000_000, check: (File) -> Boolean = { true }, onPercent: (Int) -> Unit = {}) =
        runBlocking { AppUpdate.download(context, link, max, { answer }, check, onPercent) }

    private fun failsAndLeavesNothing(message: String, block: () -> Unit) {
        val failure = try { block(); null } catch (e: IOException) { e }
        assertNotNull(message, failure)
        assertFalse(message, apk.exists())
    }

    @Test
    fun `the whole file is stored in the private storage and the progress ends at 100`() {
        val bytes = ByteArray(200_000) { it.toByte() }
        val seen = mutableListOf<Int>()
        val file = load(Answer(200, bytes.size, ByteArrayInputStream(bytes))) { seen += it }
        assertArrayEquals(bytes, file.readBytes())
        assertTrue(file.path.startsWith(context.cacheDir.path))
        assertEquals(100, seen.last())
        assertEquals("each step is told once, in order", seen.distinct().sorted(), seen)
    }

    @Test
    fun `an answer without a length still loads, without a progress`() {
        val seen = mutableListOf<Int>()
        assertEquals(5L, load(Answer(200, -1, ByteArrayInputStream(ByteArray(5)))) { seen += it }.length())
        assertEquals(emptyList<Int>(), seen)
    }

    @Test
    fun `a failed download leaves no file`() {
        failsAndLeavesNothing("not found") { load(Answer(404, 3, ByteArrayInputStream(ByteArray(3)))) }
        failsAndLeavesNothing("told to be too long") { load(Answer(200, 2_000, ByteArrayInputStream(ByteArray(2_000))), max = 1_000) }
        failsAndLeavesNothing("longer than allowed without telling") { load(Answer(200, -1, ByteArrayInputStream(ByteArray(2_000))), max = 1_000) }
        failsAndLeavesNothing("cut off, and the connection does not say so") { load(Answer(200, 10, ByteArrayInputStream(ByteArray(4)))) }
        failsAndLeavesNothing("connection lost") {
            load(Answer(200, 10, object : InputStream() {
                private var sent = 0
                override fun read() = if (sent++ < 4) 1 else throw IOException("reset")
            }))
        }
        failsAndLeavesNothing("complete, but no update") { load(Answer(200, 3, ByteArrayInputStream(ByteArray(3))), check = { false }) }
    }

    @Test
    fun `only an encrypted link is loaded`() = failsAndLeavesNothing("http") {
        runBlocking { AppUpdate.download(context, "http://example.org/a.apk", 1_000, { error("must not be opened") }) {} }
    }

    @Test
    fun `cancel stops the download and leaves no file`() = runBlocking {
        val job: Job = launch {
            val answer = Answer(200, 1_000_000, object : InputStream() { override fun read() = 1 })
            AppUpdate.download(context, link, 1_000_000, { answer }, { true }) { if (it >= 10) throw CancellationException("Cancel") }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(apk.exists())
    }

    @Test
    fun `cancel while the file is checked leaves no file either`() = runBlocking {
        lateinit var job: Job
        job = launch(start = CoroutineStart.LAZY) {
            AppUpdate.download(context, link, 1_000, { Answer(200, 3, ByteArrayInputStream(ByteArray(3))) }, { job.cancel(); true }) {}
        }
        job.join()
        assertTrue(job.isCancelled)
        assertFalse(apk.exists())
    }

    private fun packageInfo(name: String = context.packageName, version: Int = 200, vararg signers: String) = PackageInfo().apply {
        packageName = name
        versionCode = version
        signatures = signers.map { Signature(it.toByteArray()) }.toTypedArray()
    }

    private fun isUpdate(downloaded: PackageInfo?): Boolean {
        apk.parentFile!!.mkdirs()
        apk.writeBytes(ByteArray(3))
        val pm = shadowOf(context.packageManager)
        pm.getInternalMutablePackageInfo(context.packageName).apply {
            versionCode = 161
            signatures = arrayOf(Signature("me".toByteArray()))
        }
        pm.setPackageArchiveInfo(apk.path, downloaded)
        return AppUpdate.isUpdate(context, apk)
    }

    @Test
    fun `a file of this app and this signer is an update`() {
        assertTrue(isUpdate(packageInfo(signers = arrayOf("me"))))
        assertTrue("the real one after its test version", isUpdate(packageInfo(version = 161, signers = arrayOf("me"))))
    }

    @Test
    fun `nothing else is`() {
        assertFalse("another signer", isUpdate(packageInfo(signers = arrayOf("other"))))
        assertFalse("another signer beside ours", isUpdate(packageInfo(signers = arrayOf("me", "other"))))
        assertFalse("no signer", isUpdate(packageInfo()))
        assertFalse("another app", isUpdate(packageInfo(name = "com.andrerinas.headunitrevived", signers = arrayOf("me"))))
        assertFalse("an older version", isUpdate(packageInfo(version = 160, signers = arrayOf("me"))))
        assertFalse("not an app", isUpdate(null))
    }

    @Test
    fun `the installer gets the file to read, and Android lets this app ask for it`() {
        apk.parentFile!!.mkdirs()
        apk.writeBytes(ByteArray(3))
        assertTrue(AppUpdate.install(context, apk))
        val intent = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/vnd.android.package-archive", intent.type)
        assertEquals("content", intent.data!!.scheme)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val asked = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!
        assertTrue("android.permission.REQUEST_INSTALL_PACKAGES" in asked)
    }
}
