package com.andrerinas.openheadunit.main

import android.os.Looper
import android.view.View
import android.webkit.WebView
import android.widget.ImageButton
import androidx.core.view.children
import androidx.fragment.app.FragmentActivity
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.google.android.material.appbar.MaterialToolbar
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The map takes every arrow key to move itself, so the car's knob must never get into it: Save lies behind it. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class, qualifiers = "w1280dp-h720dp-land-mdpi")
class MapPickerKnobTest {

    @Test
    fun `the knob goes from the title bar past the map to Save`() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).also { it.get().setTheme(R.style.AppTheme) }.setup().get()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, MapPickerFragment()).commitNow()
        shadowOf(Looper.getMainLooper()).idle()

        val reached = mutableListOf<View>()
        var at: View? = activity.findViewById<MaterialToolbar>(R.id.toolbar).children.first { it is ImageButton }
        while (at != null && at !in reached) {
            reached += at
            at = at.focusSearch(View.FOCUS_DOWN)
        }

        // Asked directly: Robolectric's WebView never gets a size, so the search above skips it either way.
        assertFalse("the knob gets into the map", activity.findViewById<WebView>(R.id.map_web_view).isFocusable)
        assertTrue("Save is not reached: ${reached.map { it.javaClass.simpleName }}", reached.any { it.id == R.id.save_button })
    }
}
