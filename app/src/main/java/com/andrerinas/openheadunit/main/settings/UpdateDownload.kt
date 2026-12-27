package com.andrerinas.openheadunit.main.settings

import android.content.Context
import android.widget.Toast
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.AppUpdate
import com.andrerinas.openheadunit.utils.NotAnUpdateException
import com.andrerinas.openheadunit.utils.ToastUtils
import com.andrerinas.openheadunit.utils.UpdateChecker
import com.andrerinas.openheadunit.utils.UpdateInfo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.File

/**
 * Drivxfnx: loads the new version while a dialog shows how far it is, then opens Android's installer.
 * Whatever goes wrong, the user still gets to the page on GitHub. It goes on when the settings are left:
 * the dialog belongs to [activity], not to a page in it.
 */
internal fun downloadUpdate(
    activity: ComponentActivity,
    info: UpdateInfo,
    load: suspend (onPercent: (Int) -> Unit) -> File = { AppUpdate.download(activity.applicationContext, info.apkUrl!!, onPercent = it) },
): Job = activity.lifecycleScope.launch {
    val self = coroutineContext[Job]!!
    var stopped = false
    val stop = { stopped = true; self.cancel() }
    val builder = MaterialAlertDialogBuilder(activity, R.style.DarkAlertDialog)
    val bar = ProgressBar(builder.context, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
    val margin = (24 * activity.resources.displayMetrics.density).toInt()
    val dialog = builder
        .setTitle(activity.getString(R.string.update_downloading, info.latestVersionName))
        .setView(FrameLayout(builder.context).apply { setPadding(margin, margin / 2, margin, 0); addView(bar) })
        .setNegativeButton(R.string.cancel) { _, _ -> stop() }
        .setOnCancelListener { stop() }
        .create()
    dialog.setCanceledOnTouchOutside(false)
    dialog.show()

    // Not a child of this job: a read that still waits for the network must not hold the dialog open.
    val loading = CoroutineScope(Dispatchers.IO).async {
        load { percent -> bar.post { bar.isIndeterminate = false; bar.progress = percent } }
    }
    var problem = R.string.update_download_failed
    try {
        val apk = try {
            loading.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NotAnUpdateException) {
            problem = R.string.update_refused
            null
        } catch (e: Exception) {
            AppLog.e("AppUpdate: download failed", e)
            null
        } finally {
            loading.cancel()
            dialog.dismiss()
        }
        // Android lets no app open another one from the background.
        activity.lifecycle.withResumed {
            if (apk == null || !AppUpdate.install(activity, apk)) showUpdateProblem(activity, problem, info.releaseUrl)
        }
    } catch (e: CancellationException) {
        // ponytail: a screen that is made anew, as when day turns to night, ends the download. Keep it in App if users meet that.
        if (!stopped) ToastUtils.showToast(activity.applicationContext, problem, Toast.LENGTH_LONG, force = true)
        throw e
    }
}

/** Says what went wrong and offers [page] on GitHub. */
internal fun showUpdateProblem(context: Context, message: Int, page: String = UpdateChecker.GITHUB_RELEASES_WEB) {
    MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
        .setTitle(R.string.check_for_updates)
        .setMessage(message)
        .setPositiveButton(R.string.open_github_releases) { _, _ -> openUpdatePage(context, page) }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** Opens [link] in the browser. Many head units have none: then the address is shown. */
internal fun openUpdatePage(context: Context, link: String) {
    if (UpdateChecker.openGitHubReleases(context, link)) return
    MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
        .setTitle(R.string.check_for_updates)
        .setMessage(context.getString(R.string.update_no_browser, link))
        .setPositiveButton(android.R.string.ok, null)
        .show()
}
