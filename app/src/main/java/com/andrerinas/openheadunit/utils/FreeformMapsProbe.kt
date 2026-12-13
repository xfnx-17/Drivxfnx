package com.andrerinas.openheadunit.utils

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.graphics.Rect
import android.os.Build

/**
 * Drivxfnx: can this unit show Google Maps live in the right half, as a freeform window, with the
 * dashboard on the left (what the stock launcher appears to do)? Logs the unit's freeform flags,
 * then asks for the right half with launch bounds and, through reflection, the freeform windowing
 * mode. Android decides; the log and the screen tell whether it listened.
 */
object FreeformMapsProbe {

    private const val MAPS = "com.google.android.apps.maps"
    /** WindowConfiguration.WINDOWING_MODE_FREEFORM (hidden). */
    private const val WINDOWING_MODE_FREEFORM = 5

    /** What the unit says about freeform windows, for the log and the result dialog. */
    fun flags(activity: Activity): String {
        val cr = activity.contentResolver
        fun global(name: String) = try { android.provider.Settings.Global.getString(cr, name) ?: "unset" } catch (e: Exception) { "?" }
        val pm = activity.packageManager
        return "freeform feature ${pm.hasSystemFeature("android.software.freeform_window_management")}, " +
            "enable_freeform_support=${global("enable_freeform_support")}, " +
            "force_resizable_activities=${global("force_resizable_activities")}, " +
            "picture-in-picture feature ${pm.hasSystemFeature("android.software.picture_in_picture")}, " +
            "Android ${Build.VERSION.SDK_INT}"
    }

    /** @return a one-line result for the dialog; every step is also logged. */
    fun launchRightHalf(activity: Activity): String {
        val flags = flags(activity)
        AppLog.i("FreeformMaps: $flags")
        if (Build.VERSION.SDK_INT < 24) return "Android ${Build.VERSION.SDK_INT}: launch bounds need Android 7. $flags"
        val launch = activity.packageManager.getLaunchIntentForPackage(MAPS)
            ?: return "Google Maps has no launcher entry. $flags".also { AppLog.w("FreeformMaps: $it") }
        val frame = Rect().also { activity.window.decorView.getWindowVisibleDisplayFrame(it) }
        val bounds = Rect(frame.centerX(), frame.top, frame.right, frame.bottom)
        val options = ActivityOptions.makeBasic().setLaunchBounds(bounds)
        val mode = try {
            ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(options, WINDOWING_MODE_FREEFORM)
            "freeform mode requested"
        } catch (e: Throwable) {
            "freeform mode not requestable (${e.javaClass.simpleName}: ${e.cause?.message ?: e.message})"
        }
        AppLog.i("FreeformMaps: bounds $bounds, $mode")
        return try {
            activity.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK), options.toBundle())
            "Asked for Google Maps in $bounds ($mode). Look: is Maps a window in the right half, or full screen? $flags"
                .also { AppLog.i("FreeformMaps: launched; $it") }
        } catch (e: Exception) {
            "Launch refused: ${e.javaClass.simpleName}: ${e.message}. $flags".also { AppLog.w("FreeformMaps: $it") }
        }
    }
}
