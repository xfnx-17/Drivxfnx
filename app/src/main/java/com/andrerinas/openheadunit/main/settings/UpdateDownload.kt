package com.andrerinas.openheadunit.main.settings

import android.content.Context
import android.widget.FrameLayout
import android.widget.ProgressBar
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.AppUpdate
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
 * Whatever goes wrong, the user still gets to the page on GitHub.
 */
internal fun downloadUpdate(
    context: Context,
    owner: LifecycleOwner,
    info: UpdateInfo,
    load: suspend (onPercent: (Int) -> Unit) -> File = { AppUpdate.download(context.applicationContext, info.apkUrl!!, onPercent = it) },
): Job = owner.lifecycleScope.launch {
    val self = coroutineContext[Job]!!
    val builder = MaterialAlertDialogBuilder(context, R.style.DarkAlertDialog)
    val bar = ProgressBar(builder.context, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
    val margin = (24 * context.resources.displayMetrics.density).toInt()
    val dialog = builder
        .setTitle(context.getString(R.string.update_downloading, info.latestVersionName))
        .setView(FrameLayout(builder.context).apply { setPadding(margin, margin / 2, margin, 0); addView(bar) })
        .setNegativeButton(R.string.cancel) { _, _ -> self.cancel() }
        .setOnCancelListener { self.cancel() }
        .create()
    dialog.setCanceledOnTouchOutside(false)
    dialog.show()

    // Not a child of this job: a read that still waits for the network must not hold the dialog open.
    val loading = CoroutineScope(Dispatchers.IO).async {
        val apk = load { percent -> bar.post { bar.isIndeterminate = false; bar.progress = percent } }
        if (AppUpdate.isUpdate(context, apk)) apk else null.also { apk.delete() }
    }
    var problem = R.string.update_refused
    val apk = try {
        loading.await()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.e("AppUpdate: download failed", e)
        problem = R.string.update_download_failed
        null
    } finally {
        loading.cancel()
        dialog.dismiss()
    }
    // Android lets no app open another one from the background.
    owner.lifecycle.withResumed {
        if (apk == null) showUpdateProblem(context, problem, info.releaseUrl)
        else if (!AppUpdate.install(context, apk)) showUpdateProblem(context, R.string.update_download_failed, info.releaseUrl)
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
