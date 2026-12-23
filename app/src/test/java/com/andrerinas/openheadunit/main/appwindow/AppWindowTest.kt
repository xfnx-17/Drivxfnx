package com.andrerinas.openheadunit.main.appwindow

import android.app.Application
import android.content.Intent
import android.graphics.Rect
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [29])
class AppWindowTest {

    @Test
    fun `the start asks for a freeform window at the given place`() {
        val bounds = Rect(604, 184, 1244, 764)
        val options = AppWindow.options(RuntimeEnvironment.getApplication(), bounds)
        assertEquals(5, options.getInt("android.activity.windowingMode"))
        @Suppress("DEPRECATION")
        assertEquals(bounds, options.getParcelable("android:activity.launchBounds"))
    }

    @Test
    fun `full screen and close use the maker's commands`() {
        val app = RuntimeEnvironment.getApplication()
        AppWindow.fullScreen(app)
        AppWindow.close(app)
        val sent = shadowOf(app).broadcastIntents.filter { it.action == "com.android.server.am.REC" }
        assertEquals(listOf(255, 256, 256, 256), sent.map { it.getIntExtra("cmd", -1) })
    }

    @Test
    fun `an app that is not installed is reported, not started`() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).get()
        assertEquals(false, AppWindow.open(activity, "not.installed", Rect(0, 0, 1, 1)))
    }

    @Test
    fun `other windows close first, and an open app is moved instead of started`() {
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).get()
        val app = RuntimeEnvironment.getApplication()
        fun install(pkg: String) = android.content.ComponentName(pkg, "$pkg.Main").also { name ->
            shadowOf(activity.packageManager).apply {
                addActivityIfNotPresent(name)
                addIntentFilterForActivity(name, android.content.IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
            }
        }
        fun closes() = shadowOf(app).broadcastIntents.count { it.getIntExtra("cmd", -1) == 256 }
        fun open(pkg: String): String? {
            assertEquals(true, AppWindow.open(activity, pkg, Rect(0, 0, 1, 1)))
            shadowOf(android.os.Looper.getMainLooper()).idle()
            return shadowOf(activity).nextStartedActivity?.component?.packageName
        }
        AppWindow.fullScreen(app) // forgets the window of an earlier test
        val video = install("video.app")
        install("map.app")

        assertEquals("video.app", open("video.app"))
        assertEquals(3, closes())
        assertEquals("map.app", open("map.app"))
        assertEquals("one window is known, one is closed", 4, closes())
        // Its window is the one in front: nothing to close.
        assertEquals("map.app", open("map.app"))
        assertEquals(4, closes())

        val manager = activity.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        @Suppress("DEPRECATION")
        shadowOf(manager).setTasks(listOf(android.app.ActivityManager.RunningTaskInfo().apply { id = 7; baseActivity = video }))
        assertEquals(null, open("video.app"))
        assertEquals(5, closes())
    }
}
