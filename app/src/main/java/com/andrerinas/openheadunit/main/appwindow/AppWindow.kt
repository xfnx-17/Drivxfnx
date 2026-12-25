package com.andrerinas.openheadunit.main.appwindow

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.SystemProperties

/**
 * Drivxfnx: shows another app in a window over the home screen.
 *
 * The unit's firmware keeps freeform windows on, but only for a start that asks for that mode by
 * name. `setLaunchWindowingMode` is hidden from apps, so the mode goes into the options bundle
 * under its own key. The window stays above the home screen when that is touched; it would go
 * behind any other kind of screen.
 */
object AppWindow {

    /** ActivityOptions.KEY_LAUNCH_WINDOWING_MODE (hidden). */
    private const val KEY_WINDOWING_MODE = "android.activity.windowingMode"
    /** WindowConfiguration.WINDOWING_MODE_FREEFORM (hidden). */
    private const val FREEFORM = 5

    /** The unit maker's window control in the system: full screen, or out of the window and to the back. */
    private const val ACTION_CONTROL = "com.android.server.am.REC"
    private const val EXTRA_COMMAND = "cmd"
    private const val COMMAND_FULL_SCREEN = 255
    private const val COMMAND_CLOSE = 256
    private const val MAX_TASKS = 100
    private const val MIN_WIDTH_DP = 900

    /** How far outside a window Android still takes a finger for resizing it (RESIZE_HANDLE_WIDTH_IN_DP, hidden). */
    const val RESIZE_EDGE_DP = 30

    /** Windows a close clears: one is open at a time, but some may be left from before a restart. */
    private const val MAX_WINDOWS = 3

    /** The app this process last put in a window, or null when it knows of none. */
    var front: String? = null
        private set

    /**
     * Whether a window would open and stay beside [activity]: the unit's firmware has windows on, and
     * the activity runs as the home screen (not as an app started from an icon or the installer).
     */
    fun supported(activity: Activity): Boolean {
        val dm = activity.resources.displayMetrics
        val asHome = activity.resources.configuration.toString().contains("mActivityType=home")
        val firmware = (SystemProperties.get("persist.tw.forcepip", "0").trim().toIntOrNull() ?: 0) > 0
        val wide = dm.widthPixels > dm.heightPixels && dm.widthPixels / dm.density >= MIN_WIDTH_DP
        if (!asHome || !firmware || !wide) AppLog.i("AppWindow: no window here (as home $asHome, firmware $firmware, wide $wide)")
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && asHome && firmware && wide
    }

    @RequiresApi(Build.VERSION_CODES.N)
    fun options(context: Context, bounds: Rect): Bundle = ActivityOptions.makeCustomAnimation(context, R.anim.app_window_in, 0)
        .setLaunchBounds(bounds).toBundle()
        .apply { putInt(KEY_WINDOWING_MODE, FREEFORM) }

    /**
     * Shows [packageName] as the only app window, at [bounds] (screen pixels). Another app's window is
     * closed first. An app that is open is moved there, else it is started.
     * @return false when the app is not installed.
     */
    @RequiresApi(Build.VERSION_CODES.N)
    fun open(activity: Activity, packageName: String, bounds: Rect): Boolean {
        val intent = activity.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        val show = {
            try {
                if (!place(activity, packageName, bounds)) {
                    activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), options(activity, bounds))
                }
            } catch (e: Exception) {
                AppLog.e("AppWindow: $packageName refused the window, opening it full screen", e)
                front = null
                try {
                    activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    AppLog.e("AppWindow: $packageName does not open", e)
                }
            }
        }
        if (front == packageName) show() else close(activity, windows = if (front != null) 1 else MAX_WINDOWS) {
            // A later tap on another app wins.
            if (front == packageName) show()
        }
        front = packageName
        return true
    }

    /**
     * Moves the open [packageName] into a window at exactly [bounds] and to the front, as it is: a
     * route or video goes on. Android hides other apps' tasks; the unit's firmware shows them.
     * @return false when no task of it is known.
     */
    @RequiresApi(Build.VERSION_CODES.N)
    private fun place(context: Context, packageName: String, bounds: Rect): Boolean {
        val task = task(context, packageName) ?: return false
        manager(context).moveTaskToFront(task.id, 0, options(context, bounds))
        return true
    }

    /** Whether [packageName] still has a screen open, in a window or not. */
    @Suppress("DEPRECATION")
    fun isOpen(context: Context, packageName: String): Boolean = manager(context).getRunningTasks(MAX_TASKS)
        .any { it.baseActivity?.packageName == packageName || it.topActivity?.packageName == packageName }

    /**
     * Ends what still runs of [packageName] after its last screen is gone. A finger beside the window makes Android 10
     * lay an unseen touch layer over the whole screen, and that layer stays, and takes every touch, when the app's
     * screen ends before the next touch. It goes with the app's process.
     */
    fun endProcess(context: Context, packageName: String) = manager(context).killBackgroundProcesses(packageName)

    private fun manager(context: Context) = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    @Suppress("DEPRECATION")
    private fun task(context: Context, packageName: String): ActivityManager.RunningTaskInfo? =
        manager(context).getRunningTasks(MAX_TASKS).firstOrNull { it.baseActivity?.packageName == packageName }

    /** The windowed app fills the screen. */
    fun fullScreen(context: Context) {
        front = null
        context.sendBroadcast(control(COMMAND_FULL_SCREEN))
    }

    /** The front [windows] leave the screen, their apps stay open in the background; [then] runs after that. */
    fun close(context: Context, windows: Int = MAX_WINDOWS, then: () -> Unit = {}) {
        front = null
        val app = context.applicationContext
        repeat(windows - 1) { app.sendOrderedBroadcast(control(COMMAND_CLOSE), null) }
        // Ordered broadcasts run one by one, so the last one's end means all windows are closed.
        app.sendOrderedBroadcast(control(COMMAND_CLOSE), null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = then()
        }, null, Activity.RESULT_OK, null, null)
    }

    private fun control(command: Int) = Intent(ACTION_CONTROL).putExtra(EXTRA_COMMAND, command)
        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
}
