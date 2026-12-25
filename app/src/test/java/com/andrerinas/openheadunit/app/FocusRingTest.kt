package com.andrerinas.openheadunit.app

import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.settings.SettingItem
import com.andrerinas.openheadunit.main.settings.SettingsAdapter
import com.andrerinas.openheadunit.view.DpiLayoutPickerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The button the car's knob is on has to stand out from the same button without it: 3:1 or more. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, qualifiers = "w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FocusRingTest {

    private lateinit var screen: ActivityController<Activity>
    private val activity get() = screen.get()
    private val root get() = activity.window.decorView

    private fun open(finger: Boolean = false) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(finger)
        screen = Robolectric.buildActivity(Activity::class.java).also { it.get().setTheme(R.style.AppTheme) }.setup()
    }

    private fun settle() = repeat(5) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100)) }

    private fun picture(root: View): IntArray {
        settle()
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap).apply { drawColor(Color.WHITE) })
        return IntArray(root.width * root.height).also { bitmap.getPixels(it, 0, root.width, 0, 0, root.width, root.height) }
    }

    /** How many points of the picture changed by 3:1 or more. */
    private fun strong(before: IntArray, after: IntArray) = before.indices.count {
        ColorUtils.calculateContrast(before[it] or OPAQUE, after[it] or OPAQUE) >= 3.0
    }

    /** One button per colour, 300 x 80, and the focus on the last one. */
    private fun buttons(vararg colors: Int): List<Button> {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val made = colors.map { color -> Button(activity).apply { setBackgroundColor(color) } }
        made.forEach { column.addView(it, LinearLayout.LayoutParams(300, 80)) }
        activity.setContentView(column)
        settle()
        made.last().requestFocus()
        return made
    }

    @Test
    fun `the button with the focus stands out on every colour`() {
        open()
        val made = buttons(Color.WHITE, Color.BLACK, Color.GRAY, 0xFF415F91.toInt(), Color.TRANSPARENT, Color.WHITE)
        val weak = made.dropLast(1).mapIndexedNotNull { i, button ->
            made.last().requestFocus()
            val before = picture(root)
            assertTrue(button.requestFocus())
            val points = strong(before, picture(root))
            if (points > 2000) null else "button $i: $points"
        }
        assertEquals(emptyList<String>(), weak)
    }

    @Test
    fun `the ring leaves with the focus`() {
        open()
        val (first, second) = buttons(Color.WHITE, Color.GRAY)
        val before = picture(root)
        first.requestFocus()
        settle()
        second.requestFocus()
        assertEquals(0, strong(before, picture(root)))
    }

    @Test
    fun `a finger sees no ring`() {
        open(finger = true)
        val (button) = buttons(Color.WHITE)
        val before = picture(root)
        button.isFocusableInTouchMode = true
        assertTrue(button.requestFocus())
        assertEquals(0, strong(before, picture(root)))
    }

    @Test
    fun `a view as big as the screen gets no ring`() {
        // The layer that takes the touches for the phone's picture is one, and it has the focus while the phone is shown.
        open()
        val (first) = buttons(Color.WHITE)
        val page = first.parent as LinearLayout
        page.isFocusable = true
        page.isClickable = true
        first.isFocusable = false
        val before = picture(root)
        assertTrue(page.requestFocus())
        assertEquals(0, strong(before, picture(root)))
    }

    @Test
    fun `an arrow key leaves a page that holds the focus`() {
        open()
        val (first, second) = buttons(Color.WHITE, Color.WHITE)
        val page = (first.parent as LinearLayout).apply { isFocusableInTouchMode = true }
        FocusRing.startAt(page, second)
        page.requestFocus()
        page.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
        assertTrue(second.isFocused)
    }

    @Test
    fun `an arrow key goes into the Android Auto size box`() {
        open()
        val picker = DpiLayoutPickerView(activity)
        activity.setContentView(picker)
        picker.configure(1280, 720, 213, portrait = false, storedDpi = 0, openPane = null, fresh = true)
        settle()
        assertTrue(picker.reachablePanes.size > 1)
        picker.requestFocus()
        assertTrue(picker.isFocused)
        picker.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(picker.findFocus() is MaterialCardView)
    }

    @Test
    fun `arrow keys reach the back arrow of every title bar and leave it again, and it has a name`() {
        open()
        shadowOf(activity.packageManager).setSystemFeature(PackageManager.FEATURE_TOUCHSCREEN, true)
        val pages = R.layout::class.java.fields.filter { it.name.startsWith("fragment_") }
        val seen = pages.mapNotNull { page ->
            activity.setContentView(page.getInt(null))
            settle()
            val bar = activity.findViewById<View>(R.id.toolbar) as? MaterialToolbar ?: return@mapNotNull null
            val back = bar.children.first { it is ImageButton }
            val reached = back in root.getFocusables(View.FOCUS_DOWN)
            back.requestFocus()
            val below = root.getFocusables(View.FOCUS_DOWN).any { it.isShown && it.parent !== bar }
            val left = !below || back.focusSearch(View.FOCUS_DOWN).let { it != null && it.parent !== bar }
            page.name to (reached && left && !back.contentDescription.isNullOrEmpty())
        }
        assertTrue(seen.size > 20)
        assertEquals(emptyList<String>(), seen.filterNot { it.second }.map { it.first })
    }

    @Test
    fun `right goes from a settings row to its help and its test button`() {
        open()
        val help = R.string.dpi_screen_help
        val list = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity) }
        activity.setContentView(list)
        list.adapter = SettingsAdapter().apply {
            submitList(listOf(
                SettingItem.SettingEntry("a", R.string.keymap, "", helpResId = help) {},
                SettingItem.ToggleSettingEntry("b", R.string.keymap, null, true, helpResId = help) {},
                SettingItem.StreamSettingEntry("c", R.string.keymap, "", helpResId = help, onClick = {}, onTest = {}),
                SettingItem.StreamSettingEntry("d", R.string.keymap, "", onClick = {}, onTest = {}),
            ))
        }
        settle()
        val rows = list.children.toList()
        rows.take(3).forEach { assertEquals(it.findViewById<View>(R.id.settingHelp), it.focusSearch(View.FOCUS_RIGHT)) }
        rows.drop(2).forEach { row ->
            val last = row.findViewById<View>(R.id.settingHelp).takeIf { it.isShown } ?: row
            assertEquals(row.findViewById<View>(R.id.settingTestButton), last.focusSearch(View.FOCUS_RIGHT))
        }
    }

    @Test
    fun `left goes from a help button back to its own row`() {
        open()
        val help = R.string.dpi_screen_help
        val list = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity) }
        activity.setContentView(list)
        // A short name puts the help button further left than the one in the row above or below.
        list.adapter = SettingsAdapter().apply {
            submitList(listOf(
                SettingItem.SettingEntry("a", R.string.home_connection_colors, "", helpResId = help) {},
                SettingItem.ToggleSettingEntry("b", R.string.save, null, true, helpResId = help) {},
                SettingItem.StreamSettingEntry("c", R.string.home_connection_colors, "", helpResId = help, onClick = {}, onTest = {}),
            ))
        }
        settle()
        val rows = list.children.toList()
        assertEquals(rows, rows.map { it.findViewById<View>(R.id.settingHelp).focusSearch(View.FOCUS_LEFT) })
    }

    @Test
    fun `a choice in a dialog and each of its buttons stand out`() {
        open()
        val dialog = MaterialAlertDialogBuilder(activity, R.style.DarkAlertDialog).setTitle("x")
            .setSingleChoiceItems(arrayOf("a", "b", "c"), 1, null)
            .setPositiveButton("ok", null).setNegativeButton("no", null).setNeutralButton("later", null).show()
        screen.windowFocusChanged(false)
        settle()
        val window = dialog.window!!.decorView
        val places = listOf<View>(dialog.listView) + intArrayOf(-1, -2, -3).map { dialog.getButton(it) }
        val weak = places.mapIndexedNotNull { i, view ->
            places[(i + 1) % places.size].requestFocus()
            val before = picture(window)
            assertTrue(view.requestFocus())
            val points = strong(before, picture(window))
            // The place that loses its ring changes too, so ask for more than one ring of a small button.
            if (points > 600) null else "$i: $points"
        }
        assertEquals(emptyList<String>(), weak)
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
    }
}
