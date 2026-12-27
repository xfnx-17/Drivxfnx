package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import com.andrerinas.openheadunit.lyrics.LyricsHttp
import com.andrerinas.openheadunit.lyrics.LyricsNetworks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** The loaded file is not this app, by another signer, or older than the installed version. */
class NotAnUpdateException : IOException("not an update for this app")

/** Drivxfnx: loads a new version inside the app and hands it to Android's installer, which asks the user. */
object AppUpdate {
    private const val TAG = "AppUpdate"
    /** The APK is about 24 MB. */
    private const val MAX_BYTES = 150_000_000L
    /** A cancelled download may still wait for its last bytes: the next one starts after it. */
    private val oneAtATime = Mutex()

    /** Always the same file, in the private storage: no other app can swap it after [isUpdate]. */
    internal fun file(context: Context) = File(context.cacheDir, "update/Drivxfnx.apk")

    /**
     * The complete file at [link], once [check] accepts it; any other file is deleted. [onPercent] is called off
     * the main thread, never when the size is unknown.
     */
    suspend fun download(
        context: Context,
        link: String,
        max: Long = MAX_BYTES,
        connect: (URL) -> HttpURLConnection = LyricsHttp(context) { LyricsNetworks.pick(context)?.first }::connect,
        check: (File) -> Boolean = { isUpdate(context, it) },
        onPercent: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        oneAtATime.withLock {
            val file = file(context)
            var complete = false
            try {
                if (!link.startsWith("https://")) throw IOException("not an encrypted link")
                file.parentFile?.mkdirs()
                val conn = connect(URL(link))
                try {
                    if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
                    val total = conn.contentLength.toLong()
                    var done = 0L
                    var told = -1
                    file.outputStream().use { out ->
                        conn.inputStream.use { input ->
                            val part = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val n = input.read(part)
                                if (n < 0) break
                                done += n
                                if (done > max) throw IOException("longer than $max bytes")
                                out.write(part, 0, n)
                                val percent = if (total > 0) (done * 100 / total).toInt() else -1
                                if (percent > told) onPercent(percent.also { told = it })
                            }
                        }
                    }
                    if (total > 0 && done != total) throw IOException("$done of $total bytes")
                } finally {
                    conn.disconnect()
                }
                // Under the lock, and before a cancelled one leaves: the next download writes the same file.
                if (!check(file)) throw NotAnUpdateException()
                ensureActive()
                complete = true
                file
            } finally {
                if (!complete) file.delete()
            }
        }
    }

    /**
     * True if [apk] is this app, made by the same signer, and not older: a test version can have the number of the
     * real one. Android checks the signer again when it installs.
     */
    @Suppress("DEPRECATION") // The newer way to read signers gives none for a file on some versions of Android.
    fun isUpdate(context: Context, apk: File): Boolean {
        val pm = context.packageManager
        val new = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNATURES)
        val own = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        val signers = own.signatures?.toSet().orEmpty()
        return (new != null && new.packageName == own.packageName && new.versionCode >= own.versionCode &&
            signers.isNotEmpty() && new.signatures?.toSet() == signers).also {
            AppLog.i("$TAG: loaded ${new?.packageName} ${new?.versionName} (${new?.versionCode}), an update: $it")
        }
    }

    /** Frees the space of a file that is installed by now. By its version: the clock of a head unit is often wrong. */
    @Suppress("DEPRECATION")
    suspend fun deleteInstalled(context: Context) = oneAtATime.withLock {
        try {
            val file = file(context)
            if (file.exists()) {
                val pm = context.packageManager
                val loaded = pm.getPackageArchiveInfo(file.path, 0)?.versionCode ?: 0
                if (loaded <= pm.getPackageInfo(context.packageName, 0).versionCode) AppLog.i("$TAG: installed, file deleted: ${file.delete()}")
            }
        } catch (e: Exception) {
            AppLog.e("$TAG: could not look at the loaded file", e) // This runs at every start of the app.
        }
    }

    /** Opens Android's installer. It asks for the "install unknown apps" permission itself. False if there is none. */
    fun install(context: Context, apk: File): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        context.startActivity(Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: Exception) {
        AppLog.e("$TAG: the installer did not open", e)
        false
    }
}
