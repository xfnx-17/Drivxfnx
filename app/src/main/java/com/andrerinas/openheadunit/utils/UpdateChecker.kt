package com.andrerinas.openheadunit.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.lyrics.LyricsHttp
import com.andrerinas.openheadunit.lyrics.LyricsNetworks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.IOException
import java.net.URL

data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preReleaseStage: Int, // 0 = alpha, 1 = beta, 2 = rc, 3 = stable release
    val preReleaseNumber: Int
) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (preReleaseStage != other.preReleaseStage) return preReleaseStage.compareTo(other.preReleaseStage)
        return preReleaseNumber.compareTo(other.preReleaseNumber)
    }

    companion object {
        fun parse(versionStr: String): AppVersion? {
            val clean = versionStr.trim()
                .removePrefix("v.")
                .removePrefix("V.")
                .removePrefix("v")
                .removePrefix("V")
                .trim()

            val parts = clean.split("-")
            val numParts = parts[0].split(".")
            val major = numParts.getOrNull(0)?.toIntOrNull() ?: return null
            val minor = numParts.getOrNull(1)?.toIntOrNull() ?: 0
            val patch = numParts.getOrNull(2)?.toIntOrNull() ?: 0

            var stage = 3 // default: stable
            var preNum = 0

            if (parts.size > 1) {
                val suffix = parts[1].lowercase()
                when {
                    // Drivxfnx: "1.0.1-test" comes before 1.0.1, so its testers get the real one.
                    suffix.startsWith("test") -> stage = 0
                    suffix.startsWith("alpha") -> {
                        stage = 0
                        preNum = suffix.removePrefix("alpha").toIntOrNull() ?: 0
                    }
                    suffix.startsWith("beta") -> {
                        stage = 1
                        preNum = suffix.removePrefix("beta").toIntOrNull() ?: 0
                    }
                    suffix.startsWith("rc") -> {
                        stage = 2
                        preNum = suffix.removePrefix("rc").toIntOrNull() ?: 0
                    }
                }
            }

            return AppVersion(major, minor, patch, stage, preNum)
        }
    }
}

data class UpdateInfo(
    val isUpdateAvailable: Boolean,
    val latestVersionName: String,
    val currentVersionName: String,
    val releaseUrl: String,
    val apkUrl: String?,
    val isPlayStore: Boolean,
    /** Drivxfnx: a new main version (2.0.0). Its page tells what changed. */
    val isMajor: Boolean = false,
    /** Drivxfnx: [AppUpdate] loads it; else the browser does. */
    val inApp: Boolean = false
)

object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val STABLE = 3

    /** All of one page: many test versions in a row must not push the newest real one off the list. */
    private const val GITHUB_RELEASES_API = "https://api.github.com/repos/xfnx-17/Drivxfnx/releases?per_page=100"
    const val GITHUB_RELEASES_WEB = "https://github.com/xfnx-17/Drivxfnx/releases"

    fun isPlayStoreInstallation(context: Context): Boolean {
        if (BuildConfig.FLAVOR == "playstore") return true
        return try {
            val installer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
            installer == "com.android.vending"
        } catch (_: Exception) {
            false
        }
    }

    suspend fun check(context: Context): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        try {
            // Drivxfnx: over the same network as the lyrics, such as the phone's hotspot.
            val answer = LyricsHttp(context) { LyricsNetworks.pick(context)?.first }.get(URL(GITHUB_RELEASES_API))
                ?: throw IOException("HTTP 404 from GitHub")
            Result.success(read(answer, BuildConfig.VERSION_NAME, isPlayStoreInstallation(context)))
        } catch (e: Exception) {
            AppLog.e("$TAG: Update check failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /** What the list of releases that GitHub sent means for an app of version [current]. */
    internal fun read(answer: String, current: String, isPlayStore: Boolean, android: Int = Build.VERSION.SDK_INT): UpdateInfo {
        val releasesJson = JSONArray(answer)
        val releases = ArrayList<UpdateLinkPolicy.Release>(releasesJson.length())
        for (i in 0 until releasesJson.length()) {
            val rel = releasesJson.getJSONObject(i)
            // Drivxfnx: a pre-release is a test version, for nobody but its testers.
            if (rel.optBoolean("draft", false) || rel.optBoolean("prerelease", false)) continue
            val release = UpdateLinkPolicy.Release(
                tag = rel.optString("tag_name", ""),
                pageUrl = rel.optString("html_url", GITHUB_RELEASES_WEB),
                assets = assetPairs(rel.optJSONArray("assets"))
            )
            // Its name or tag tells it too, if the box "pre-release" on GitHub was forgotten.
            val version = UpdateLinkPolicy.versionOf(release)?.first ?: continue
            val tag = AppVersion.parse(release.tag) ?: version
            if (version.preReleaseStage == STABLE && tag.preReleaseStage == STABLE) releases.add(release)
        }
        if (releases.isEmpty()) throw IOException("no release in the answer")
        releases.filter(UpdateLinkPolicy::tagDisagrees).forEach {
            AppLog.w("$TAG: release tag ${it.tag} disagrees with its APK name; using the APK's version")
        }

        val newest = UpdateLinkPolicy.newestInstallable(releases)
        val currentVersion = AppVersion.parse(current)
        val isUpdateAvailable = newest != null && currentVersion != null && newest.version > currentVersion
        val isMajor = newest != null && currentVersion != null && newest.version.major > currentVersion.major
        if (newest == null) AppLog.i("$TAG: no listed release has its APK uploaded yet")

        return UpdateInfo(
            isUpdateAvailable = isUpdateAvailable,
            latestVersionName = newest?.versionName ?: current,
            currentVersionName = current,
            releaseUrl = newest?.pageUrl ?: GITHUB_RELEASES_WEB,
            apkUrl = newest?.apkUrl,
            isPlayStore = isPlayStore,
            isMajor = isMajor,
            // Below Android 7 the installer cannot read a file that stays in the app's private storage.
            inApp = isUpdateAvailable && !isMajor && android >= Build.VERSION_CODES.N
        )
    }

    private fun assetPairs(assets: JSONArray?): List<Pair<String, String>> {
        if (assets == null) return emptyList()
        val pairs = ArrayList<Pair<String, String>>(assets.length())
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            // An asset is listed while it uploads; its URL answers only once the state is "uploaded".
            if (asset.optString("state", "uploaded") != "uploaded") continue
            pairs.add(asset.optString("name", "") to asset.optString("browser_download_url", ""))
        }
        return pairs
    }

    fun openPlayStore(context: Context) {
        val pkg = context.packageName
        try {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(marketIntent)
        } catch (_: Exception) {
            try {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
            } catch (e: Exception) {
                AppLog.e("$TAG: Failed to open Play Store", e)
            }
        }
    }

    /** False if no browser opened. */
    fun openGitHubReleases(context: Context, url: String = GITHUB_RELEASES_WEB): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            AppLog.e("$TAG: Failed to open GitHub releases URL: $url", e)
            false
        }
    }
}
