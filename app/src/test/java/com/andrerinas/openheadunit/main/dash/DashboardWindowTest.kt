package com.andrerinas.openheadunit.main.dash

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayLive
import com.andrerinas.openheadunit.connection.carplaynative.airplay.awaitTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.Duration

/** The split view of the home screen: song card left, app window right. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardWindowTest {

    private class FakeHooks : DashboardView.Hooks {
        val log = ArrayList<String>()
        var bounds = Rect()
        var windows = true
        var carPlay = CarPlayLive.State.NONE
        override fun carPlay() = carPlay
        override fun onUsb() = Unit
        override fun onWifi() = Unit
        override fun onOpenProjection() { log += "projection" }
        override fun onSettings() { log += "settings" }
        override fun onAllApps() = Unit
        override fun onAddFavorite() = Unit
        override fun onFavorite(slot: Int) { log += "full:$slot" }
        override fun canWindow() = windows
        override fun onOpenWindow(packageName: String, bounds: Rect): Boolean { log += "open:$packageName"; this.bounds = bounds; return true }
        override fun onWindowFullScreen() { log += "fill" }
        override fun onWindowClose() { log += "close" }
        override fun onFavoriteLongPress(slot: Int, anchor: View) = true
        override fun onFavoriteRemove(slot: Int) = Unit
        override fun onFavoriteMove(fromSlot: Int, toSlot: Int) = Unit
        override fun onMoreQuickSettings() = Unit
    }

    private val hooks = FakeHooks()
    private val activity = Robolectric.buildActivity(android.app.Activity::class.java)
        .also { it.get().setTheme(R.style.AppTheme) }.setup().windowFocusChanged(true).get()
    private val apps = listOf(
        DashboardView.RailApp(0, "Maps", null, "maps"),
        DashboardView.RailApp(1, "YouTube", null, "youtube"),
        DashboardView.RailApp(2, "Shortcut", null),
    )
    private val home = DashboardView(activity, night = true, hooks = hooks).also {
        activity.setContentView(it, FrameLayout.LayoutParams(-1, -1))
        it.setFavorites(apps, hasFreeSlot = true)
        settle()
    }

    private fun settle() = repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }

    private fun views(root: View = home): List<View> =
        listOf(root) + if (root is ViewGroup) (0 until root.childCount).flatMap { views(root.getChildAt(it)) } else emptyList()

    private fun tap(description: String) {
        views().first { it.contentDescription == description && it.hasOnClickListeners() && it.isShown }.performClick()
        settle()
    }

    private val card get() = views().first { it is NowPlayingCard }

    /** A finger on the screen, with a layout pass before it lifts, as the song's clock causes every second. @return whether the view was clicked. */
    private fun touch(description: String): Boolean {
        val v = views().first { it.contentDescription == description && it.hasOnClickListeners() && it.isShown }
        var clicked = false
        v.setOnClickListener { clicked = true }
        val at = IntArray(2).also { v.getLocationInWindow(it) }
        val now = android.os.SystemClock.uptimeMillis()
        fun send(action: Int) = activity.dispatchTouchEvent(
            android.view.MotionEvent.obtain(now, now, action, at[0] + v.width / 2f, at[1] + v.height / 2f, 0))
        send(android.view.MotionEvent.ACTION_DOWN)
        views(card).forEach { it.requestLayout() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        send(android.view.MotionEvent.ACTION_UP)
        settle()
        return clicked
    }

    @Test
    fun `a layout during a tap does not take the button away`() {
        hooks.carPlay = CarPlayLive.State.CONNECTED
        settle()
        val next = activity.getString(R.string.dash_next)
        assertTrue("full card", touch(next))
        tap("Maps")
        assertTrue("beside an app", touch(next))
    }

    /** The buttons on screen that a screen reader cannot name, or that do not show when the knob is on them. */
    private fun poorButtons(where: String): List<String> {
        fun named(v: View): Boolean = !v.contentDescription.isNullOrBlank() || (v is TextView && !v.text.isNullOrBlank()) ||
            (v is ViewGroup && (0 until v.childCount).any { named(v.getChildAt(it)) })
        return views().filter { it.isShown && it.isClickable && it.isFocusable }.mapNotNull {
            val missing = listOfNotNull("name".takeUnless { _ -> named(it) }, "ring".takeUnless { _ -> it.foreground?.hasFocusStateSpecified() == true })
            if (missing.isEmpty()) null else "$where: ${it.javaClass.simpleName} ${it.contentDescription} ${it.width}x${it.height} has no $missing"
        }
    }

    @Test
    fun `every button has a name and shows when the knob is on it`() {
        val poor = ArrayList<String>()
        poor += poorButtons("home")
        tap(activity.getString(R.string.dash_open_quick_settings))
        poor += poorButtons("quick settings")
        tap(activity.getString(R.string.dash_qs_close))
        hooks.carPlay = CarPlayLive.State.CONNECTED
        settle()
        poor += poorButtons("CarPlay")
        tap("Maps")
        poor += poorButtons("beside an app")
        views().first { it.contentDescription == "Maps" && it.hasOnClickListeners() }.performLongClick()
        settle()
        poor += poorButtons("edit mode")
        assertEquals("", poor.joinToString("\n"))
    }

    @Test
    fun `the knob sets the brightness`() {
        tap(activity.getString(R.string.dash_open_quick_settings))
        val slider = views().first { it.contentDescription == activity.getString(R.string.dash_qs_brightness) && it.isShown }
        fun percent() = views().filterIsInstance<TextView>().first { it.isShown && it.text.endsWith("%") }.text.toString().dropLast(1).toInt()
        val before = percent()
        assertTrue(slider.isFocusable)
        slider.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(before - 5, percent())
        slider.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(before, percent())
    }

    private fun picture(name: String) {
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/dash-pictures").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun text(id: Int) = views().filterIsInstance<android.widget.TextView>().firstOrNull { it.isShown && it.text.toString() == activity.getString(id) }

    @Test
    fun `the bar names the iPhone`() {
        fun shows(text: String) = views().filterIsInstance<TextView>().any { it.isShown && it.text.toString() == text }
        com.andrerinas.openheadunit.aap.ConnectedPhone.iphone = "Sam's iPhone"
        try {
            hooks.carPlay = CarPlayLive.State.CONNECTED
            // The status round reads the radios on a real thread, which is slow the first time.
            assertTrue(awaitTrue(10_000) { settle(); shows("Apple CarPlay - Sam's iPhone") })
            com.andrerinas.openheadunit.aap.ConnectedPhone.iphone = null
            assertTrue(awaitTrue(10_000) { settle(); shows("Apple CarPlay") })
        } finally {
            com.andrerinas.openheadunit.aap.ConnectedPhone.iphone = null
        }
    }

    @Test
    fun `with CarPlay the bar goes back to it and the card waits for the iPhone`() {
        assertTrue(text(R.string.dash_connect_to_play) != null)
        hooks.carPlay = CarPlayLive.State.CONNECTED
        // The status round reads the radios on a real thread, which is slow the first time.
        assertTrue(awaitTrue(10_000) { settle(); text(R.string.dash_connect_to_play) == null })
        picture("carplay")
        assertTrue(text(R.string.dash_carplay_play) != null)
        assertTrue(views().first { it.contentDescription == activity.getString(R.string.dash_play) }.isEnabled)
        assertTrue(text(R.string.projection_platform_carplay) != null)
        val title = text(R.string.dash_aa_connected)!!
        ((title.parent as View).parent as View).performClick()
        assertEquals(listOf("projection"), hooks.log)

        hooks.carPlay = CarPlayLive.State.NONE
        settle()
        assertTrue(text(R.string.dash_connect_to_play) != null)
        assertTrue(text(R.string.projection_platform_carplay) == null)
    }

    @Test
    fun `an app opens beside the song card, and apps change places in the same frame`() {
        val full = card.width
        picture("home")
        tap("Maps")
        assertEquals(listOf("open:maps"), hooks.log)
        assertTrue("card ${card.width} of $full", card.width in 300 until full / 2)
        val first = Rect(hooks.bounds)
        val cardAt = IntArray(2).also { card.getLocationOnScreen(it) }
        assertTrue("$first right of the card", first.left > cardAt[0] + card.width)
        assertTrue("$first on screen", first.right <= activity.window.decorView.width && first.bottom <= activity.window.decorView.height)
        assertTrue("$first big enough", first.width() > 500 && first.height() > 300)
        picture("split")

        tap("YouTube")
        assertEquals("open:youtube", hooks.log.last())
        assertEquals(first, hooks.bounds)
    }

    @Test
    fun `the glass stays on screen while the card changes size`() {
        // As on the head unit, where the maker switched them off.
        android.provider.Settings.Global.putFloat(activity.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        fun frames(name: String, start: () -> Unit) {
            val glass = card.parent as GlassHost
            val before = glass.shownWidth
            start()
            val widths = ArrayList<Int>()
            repeat(60) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                widths += glass.shownWidth
                assertEquals(1f, glass.alpha)
                if (it % 6 == 2) picture("$name-$it")
            }
            val steps = listOf(before) + widths
            assertTrue("$name moves in steps: $steps", steps.zipWithNext { a, b -> Math.abs(a - b) }.max()!! < 200)
            assertTrue("$name takes several frames: $steps", steps.distinct().size > 8)
            assertEquals(glass.width, widths.last())
        }
        frames("open") { views().first { it.contentDescription == "Maps" }.performClick() }
        frames("close") { card.performClick() }
    }

    @Test
    fun `a tap on the song card or on close gives the full card back`() {
        val full = card.width
        tap("Maps")
        card.performClick(); settle()
        assertEquals(listOf("open:maps", "close"), hooks.log)
        assertEquals(full, card.width)
        assertEquals("the full card is not a button", false, card.hasOnClickListeners())

        tap("YouTube")
        tap(activity.getString(R.string.app_window_close))
        assertEquals("close", hooks.log.last())
        assertEquals(full, card.width)
    }

    @Test
    fun `full screen leaves the app open and the full card behind it`() {
        val full = card.width
        tap("YouTube")
        tap(activity.getString(R.string.app_window_full))
        assertEquals(listOf("open:youtube", "fill"), hooks.log)
        assertEquals(full, card.width)
    }

    @Test
    fun `a quick close does not open the app afterwards`() {
        val full = card.width
        views().first { it.contentDescription == "Maps" }.performClick()
        home.closeWindow()
        settle()
        assertEquals(listOf("close"), hooks.log)
        assertEquals(full, card.width)
    }

    @Test
    fun `taps on the frame while it slides do nothing, and the app opens once`() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        views().first { it.contentDescription == "Maps" && it.hasOnClickListeners() }.performClick()
        repeat(10) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16)) }
        views().first { it.contentDescription == activity.getString(R.string.app_window_full) }.performClick()
        views().last { it.contentDescription == "Maps" && it.hasOnClickListeners() }.performClick()
        assertEquals(emptyList<String>(), hooks.log)
        settle()
        assertEquals(listOf("open:maps"), hooks.log)
    }

    @Test
    fun `loading the same favorites again keeps their views, edit mode closes the window`() {
        fun maps() = views().first { it.contentDescription == "Maps" && it.hasOnClickListeners() }
        val before = maps()
        home.setFavorites(apps.map { DashboardView.RailApp(it.slot, it.label, null, it.packageName) }, hasFreeSlot = true)
        assertTrue(before === maps())
        home.setFavorites(apps.take(2), hasFreeSlot = true)
        assertTrue(before !== maps())

        tap("Maps")
        maps().performLongClick(); settle()
        assertEquals(listOf("open:maps", "close"), hooks.log)
        assertTrue("Back leaves edit mode", home.onBack())
    }

    @Test
    fun `settings closes the window, and what cannot be windowed opens as before`() {
        tap("Maps")
        tap(activity.getString(R.string.dash_settings))
        assertEquals(listOf("open:maps", "close", "settings"), hooks.log)
        hooks.log.clear()
        tap("Shortcut")
        hooks.windows = false
        tap("Maps")
        assertEquals(listOf("full:2", "full:0"), hooks.log)
    }

    @Test
    fun `the buttons stay clear of the edge where Android takes a finger for resizing the window`() {
        tap("Maps")
        for (id in listOf(R.string.app_window_close, R.string.app_window_full)) {
            val button = views().first { it.contentDescription == activity.getString(id) && it.isShown }
            val at = IntArray(2).also { button.getLocationOnScreen(it) }
            val room = hooks.bounds.top - (at[1] + button.height)
            assertTrue("${button.contentDescription}: $room px above the window, Android takes 30", room >= 30)
        }
    }

    @Test
    fun `what is left of an app that ended in its window is closed too, not of one the driver closes`() {
        val system = shadowOf(activity.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
        fun openTask(name: String?) = system.setTasks(listOfNotNull(name?.let {
            android.app.ActivityManager.RunningTaskInfo().apply { baseActivity = android.content.ComponentName(it, "Main") }
        }))
        openTask("youtube")
        tap("YouTube")
        repeat(5) { settle() }
        tap(activity.getString(R.string.app_window_close))
        assertEquals(null, system.backgroundPackage)

        openTask("maps")
        tap("Maps")
        repeat(5) { settle() }
        assertEquals("open:maps", hooks.log.last())
        openTask(null)
        repeat(2) { settle() }
        assertEquals("close", hooks.log.last())
        assertEquals("maps", system.backgroundPackage)
    }

    @Test
    fun `after an app ended in its window, one tap opens it again, however slow the slide is`() {
        val system = shadowOf(activity.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
        system.setTasks(emptyList())
        tap("Maps")
        repeat(8) { settle() }
        assertEquals(listOf("open:maps", "close"), hooks.log)

        hooks.log.clear()
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(200))
        views().first { it.contentDescription == "Maps" && it.hasOnClickListeners() }.performClick()
        repeat(40) { if (hooks.log.isEmpty()) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)) }
        assertEquals(listOf("open:maps"), hooks.log)
    }

    @Test
    fun `a rebuilt dashboard takes its window back`() {
        home.restoreWindow("youtube")
        home.setFavorites(apps, hasFreeSlot = true)
        settle()
        assertEquals(listOf("open:youtube"), hooks.log)
    }
}
