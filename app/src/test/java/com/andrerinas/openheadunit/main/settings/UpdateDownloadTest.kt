package com.andrerinas.openheadunit.main.settings

import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.os.Looper
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppUpdate
import com.andrerinas.openheadunit.utils.NotAnUpdateException
import com.andrerinas.openheadunit.utils.UpdateInfo
import com.andrerinas.openheadunit.utils.forgetFileProviderFolders
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch

/** The dialog between "Download APK" and Android's installer. */
@Suppress("DEPRECATION")
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class UpdateDownloadTest {

    private val screen = Robolectric.buildActivity(AppCompatActivity::class.java).also { it.get().setTheme(R.style.AppTheme) }.setup()
    private val activity = screen.get()
    private val app = RuntimeEnvironment.getApplication()
    private val apk = File(app.cacheDir, "update/Drivxfnx.apk")
    private val page = "https://github.com/xfnx-17/Drivxfnx/releases/tag/v1.0.1"
    private val info = UpdateInfo(true, "1.0.1", "1.0.0", page, "$page.apk", isPlayStore = false, inApp = true)

    @Before
    fun setUp() = forgetFileProviderFolders()

    private fun signed(by: String, version: Int) = PackageInfo().apply {
        packageName = app.packageName
        versionCode = version
        signatures = arrayOf(Signature(by.toByteArray()))
    }

    private fun installed(version: Int) = shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).apply {
        versionCode = version
        signatures = arrayOf(Signature("me".toByteArray()))
    }

    /** A download that ends with a file signed by [signer]. */
    private fun loaded(signer: String): File {
        val pm = shadowOf(app.packageManager)
        installed(version = 161)
        pm.setPackageArchiveInfo(apk.path, signed(signer, 162))
        apk.parentFile!!.mkdirs()
        return apk.apply { writeBytes(ByteArray(3)) }
    }

    private fun await(job: Job) {
        val end = System.currentTimeMillis() + 10_000
        while (!job.isCompleted && System.currentTimeMillis() < end) {
            Thread.sleep(5)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue("finished", job.isCompleted)
    }

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog
    private fun message() = dialog().findViewById<TextView>(android.R.id.message)?.text?.toString()
    private fun started(): Intent? = shadowOf(app).nextStartedActivity

    @Test
    fun `a good file goes to the installer`() {
        await(downloadUpdate(activity, info) { loaded("me") })
        assertFalse(dialog().isShowing)
        assertEquals("application/vnd.android.package-archive", started()?.type)
        assertTrue(apk.exists())
    }

    @Test
    fun `a refused file never reaches the installer`() {
        await(downloadUpdate(activity, info) { throw NotAnUpdateException() })
        assertNull(started())
        assertEquals(activity.getString(R.string.update_refused), message())
    }

    @Test
    fun `a failed download offers the page of the release`() {
        await(downloadUpdate(activity, info) { throw IOException("reset") })
        assertEquals(activity.getString(R.string.update_download_failed), message())
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(page, started()?.dataString)
    }

    @Test
    fun `cancel ends it at once, also while the network does not answer`() {
        val answer = CountDownLatch(1)
        val job = downloadUpdate(activity, info) { answer.await(); loaded("me") }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog().isShowing)
        dialog().getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        await(job)
        assertFalse(dialog().isShowing)
        assertNull("the user knows", ShadowToast.getLatestToast())
        answer.countDown()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(started())
    }

    @Test
    fun `the installer waits until the app is in front again`() {
        val job = downloadUpdate(activity, info) { loaded("me") }
        screen.pause().stop()
        repeat(40) { Thread.sleep(5); shadowOf(Looper.getMainLooper()).idle() }
        assertNull(started())
        screen.start().resume()
        await(job)
        assertEquals("application/vnd.android.package-archive", started()?.type)
    }

    @Test
    fun `the user is told when the screen is gone before the installer could open`() {
        val job = downloadUpdate(activity, info) { loaded("me") }
        screen.pause().stop()
        repeat(40) { Thread.sleep(5); shadowOf(Looper.getMainLooper()).idle() }
        screen.destroy()
        await(job)
        assertNull(started())
        assertEquals(app.getString(R.string.update_download_failed), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a closed screen closes the dialog`() {
        val answer = CountDownLatch(1)
        val job = downloadUpdate(activity, info) { answer.await(); loaded("me") }
        shadowOf(Looper.getMainLooper()).idle()
        val open = dialog()
        screen.pause().stop().destroy()
        await(job)
        assertFalse(open.isShowing)
        assertEquals(app.getString(R.string.update_download_failed), ShadowToast.getTextOfLatestToast())
        answer.countDown()
    }

    @Test
    fun `the file is deleted once the new version is installed`() {
        loaded("me")
        runBlocking { AppUpdate.deleteInstalled(app) }
        assertTrue("not installed yet", apk.exists())
        installed(version = 162)
        runBlocking { AppUpdate.deleteInstalled(app) }
        assertFalse(apk.exists())
    }
}
