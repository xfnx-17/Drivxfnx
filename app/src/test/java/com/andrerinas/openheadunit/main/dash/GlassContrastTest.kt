package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.DRAWER_BG
import com.andrerinas.openheadunit.main.DRAWER_HINT
import com.andrerinas.openheadunit.main.DRAWER_SEGMENT
import com.andrerinas.openheadunit.main.DRAWER_TEXT
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Text on glass keeps 4.5:1. The glass maths follows the library (v2.0.11): its regular material lays
 * 14% white first, then its lens scatters the tint and its blur version lays the tint flat.
 */
class GlassContrastTest {

    private class Rgb(val r: Double, val g: Double, val b: Double) {
        fun map(f: (Double) -> Double) = Rgb(f(r), f(g), f(b))
        fun luminance(): Double {
            fun lin(v: Double) = (v / 255).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
        }
    }

    private fun alpha(c: Int) = (c ushr 24) / 255.0
    private fun rgb(c: Int) = Rgb((c shr 16 and 0xFF).toDouble(), (c shr 8 and 0xFF).toDouble(), (c and 0xFF).toDouble())
    private fun Rgb.under(c: Int): Rgb {
        val a = alpha(c); val o = rgb(c)
        return Rgb(r * (1 - a) + o.r * a, g * (1 - a) + o.g * a, b * (1 - a) + o.b * a)
    }

    private val material = 0x24FFFFFF
    private fun full(p: DashTokens.Palette, bg: Rgb) = bg.under(material).map { it + alpha(p.glassFill) * 0.38 * (255 - it) }
    private fun basic(p: DashTokens.Palette, bg: Rgb) = bg.under(material).under(p.glassFillBasic)

    private fun check(what: String, text: Int, bg: Rgb) {
        val a = bg.under(text).luminance() + 0.05
        val b = bg.luminance() + 0.05
        val ratio = maxOf(a, b) / minOf(a, b)
        assertTrue("$what is ${"%.2f".format(ratio)}:1", ratio >= 4.5)
    }

    private val themes = listOf("day" to DashTokens.Day, "night" to DashTokens.Night)

    private fun Rgb.fade(over: Rgb, a: Float) = Rgb(r * a + over.r * (1 - a), g * a + over.g * (1 - a), b * a + over.b * (1 - a))

    /** Every mix of five levels of red, green and blue, white and black included. */
    private val covers = listOf(0, 64, 128, 192, 255).let { l -> l.flatMap { r -> l.flatMap { g -> l.map { b -> (0xFF shl 24) or (r shl 16) or (g shl 8) or b } } } }

    @Test fun homeTextOverAnyCover() {
        for ((name, p) in themes) for (bg in covers.map { rgb(SheetBackdrop.guard(SheetBackdrop.darken(it))).fade(rgb(p.bg), p.ambientAlpha) } + rgb(p.bg)) {
            check("$name date on the background", p.label2, bg)
            for ((tier, glass) in listOf("full" to full(p, bg), "basic" to basic(p, bg), "fallback" to bg.under(p.glassFill))) {
                check("$name $tier label", p.label, glass)
                check("$name $tier secondary", p.glassLabel2, glass)
            }
        }
    }

    @Test fun drawerText() {
        val p = DashTokens.Day
        val bg = rgb(DRAWER_BG)
        for ((tier, glass) in listOf("full" to full(p, bg), "basic" to basic(p, bg), "fallback" to bg.under(p.glassFill))) {
            check("drawer $tier text", DRAWER_TEXT, glass)
            check("drawer $tier hint", DRAWER_HINT, glass)
            check("drawer $tier unselected tab", DRAWER_SEGMENT, glass)
        }
    }

    @Test fun quickSettingsTextOverAnyCover() {
        for ((name, p) in themes) for (behind in covers + p.bg) {
            val copy = rgb(SheetBackdrop.guard(behind)).under(DashTokens.SHEET_SCRIM)
            val panels = listOf(
                "full" to full(p, copy), "basic" to basic(p, copy),
                // No blurred copy there: Home itself is behind the dark layer.
                "fallback" to rgb(behind).under(DashTokens.SHEET_SCRIM).under(p.sheetFallback),
            )
            for ((tier, panel) in panels) for ((where, bg) in listOf("panel" to panel, "row" to panel.under(p.buttonBg))) {
                check("$name $tier $where title", p.label, bg)
                check("$name $tier $where secondary", p.glassLabel2, bg)
            }
        }
    }
}
