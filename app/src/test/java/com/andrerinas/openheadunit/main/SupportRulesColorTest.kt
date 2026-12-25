package com.andrerinas.openheadunit.main

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import androidx.fragment.app.FragmentActivity
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** The coloured title inside the reporting rules can be read: 4.5:1 or more against the dialog. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SupportRulesColorTest {

    private fun texts(view: View): List<TextView> = when (view) {
        is TextView -> listOf(view)
        is ViewGroup -> view.children.flatMap { texts(it) }.toList()
        else -> emptyList()
    }

    private fun check() {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).also { it.get().setTheme(R.style.AppTheme) }.setup().get()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, SupportFragment()).commitNow()
        activity.findViewById<View>(R.id.support_rules_button).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val root = ShadowDialog.getLatestDialog().window!!.decorView
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also { root.draw(Canvas(it)) }
        val points = IntArray(root.width * root.height).also { picture.getPixels(it, 0, root.width, 0, 0, root.width, root.height) }
        val background = points.filter { it ushr 24 == 0xFF }.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key

        val colors = texts(root).mapNotNull { it.text as? Spanned }
            .flatMap { it.getSpans(0, it.length, ForegroundColorSpan::class.java).toList() }.map { it.foregroundColor }
        assertTrue("no coloured title found", colors.isNotEmpty())
        val weak = colors.map { ColorUtils.calculateContrast(it, background) }.filter { it < 4.5 }
        assertEquals(emptyList<Double>(), weak)
    }

    @Test
    @Config(application = App::class, qualifiers = "w1280dp-h720dp-land-notnight-mdpi")
    fun `by day`() = check()

    @Test
    @Config(application = App::class, qualifiers = "w1280dp-h720dp-land-night-mdpi")
    fun `by night`() = check()
}
