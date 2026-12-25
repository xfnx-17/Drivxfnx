package com.andrerinas.openheadunit.main.settings

import android.app.Application
import android.view.ContextThemeWrapper
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.andrerinas.openheadunit.R
import com.google.android.material.color.MaterialColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// The real App class touches things Robolectric does not provide (a native library dir); these
// tests only need a themed context.
@Config(application = Application::class)
class SettingsPaletteTest {

    private val app = RuntimeEnvironment.getApplication()

    @Test
    fun `reads the colors and flags from the app theme`() {
        val context = ContextThemeWrapper(app, R.style.AppTheme)
        val palette = SettingsPalette.from(context)

        assertEquals(ContextCompat.getColor(context, R.color.md_surface), palette.surface)
        assertEquals(ContextCompat.getColor(context, R.color.md_surface_container), palette.container)
        assertEquals(ContextCompat.getColor(context, R.color.md_primary), palette.primary)
        assertFalse(palette.outlinedGroups)
        assertTrue(palette.filledIcons)
    }

    @Test
    fun `the extreme dark overlay swaps the colors and the icon style`() {
        val context = ContextThemeWrapper(
            ContextThemeWrapper(app, R.style.AppTheme),
            R.style.ThemeOverlay_ExtremeDark
        )
        val palette = SettingsPalette.from(context)

        assertEquals(ContextCompat.getColor(context, R.color.extreme_dark_background), palette.surface)
        assertEquals(ContextCompat.getColor(context, R.color.md_extreme_primary), palette.primary)
        assertTrue(palette.outlinedGroups)
        assertFalse(palette.filledIcons)
    }

    @Test
    fun `links, buttons and status words can be read by day and at night`() {
        val weak = mutableListOf<String>()
        for (time in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers(time)
            val page = ContextThemeWrapper(app, R.style.AppTheme)
            val looks = mapOf(
                "page" to page,
                "dialog" to ContextThemeWrapper(page, R.style.DarkAlertDialog),
                "extreme dark" to ContextThemeWrapper(ContextThemeWrapper(app, R.style.AppTheme), R.style.ThemeOverlay_ExtremeDark),
            ).filterKeys { it != "extreme dark" || time == "night" }
            for ((look, theme) in looks) {
                fun attr(id: Int) = MaterialColors.getColor(theme, id, "test")
                fun check(what: String, front: Int, back: Int) {
                    val ratio = ColorUtils.calculateContrast(front, back)
                    if (ratio < 4.5) weak += "%s, %s: %s %.2f".format(java.util.Locale.ROOT, time, look, what, ratio)
                }
                val surface = attr(com.google.android.material.R.attr.colorSurface)
                val main = attr(com.google.android.material.R.attr.colorPrimary)
                check("main colour", main, surface)
                val card = attr(com.google.android.material.R.attr.colorSurfaceVariant)
                check("main colour on a card", main, card)
                check("text on a card", attr(com.google.android.material.R.attr.colorOnSurfaceVariant), card)
                check("text on the main colour", attr(com.google.android.material.R.attr.colorOnPrimary), main)
                val row = ContextCompat.getColor(theme, R.color.setting_background_color)
                for (status in intArrayOf(R.color.status_good, R.color.status_warning, R.color.status_bad)) {
                    check(theme.resources.getResourceEntryName(status), ContextCompat.getColor(theme, status), if (look == "dialog") surface else row)
                }
            }
        }
        assertEquals(emptyList<String>(), weak)
    }

    @Test
    fun `a theme without the settings attributes falls back to the day and night colors`() {
        val context = ContextThemeWrapper(app, android.R.style.Theme_DeviceDefault)
        val palette = SettingsPalette.from(context)

        assertEquals(ContextCompat.getColor(context, R.color.md_surface), palette.surface)
        assertEquals(ContextCompat.getColor(context, R.color.md_primary), palette.primary)
        assertFalse(palette.outlinedGroups)
        assertTrue(palette.filledIcons)
    }
}
