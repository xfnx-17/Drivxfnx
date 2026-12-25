package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.main.DRAWER_HINT
import com.andrerinas.openheadunit.main.DRAWER_TEXT
import com.andrerinas.openheadunit.main.DRAWER_TEXT2
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Text on glass keeps 4.5:1, icons 3:1. The glass maths follows the library (v2.0.11): its regular material lays
 * 14% white first, then its lens scatters the tint. The plain look lays the tint flat.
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

    private fun smooth(a: Double, b: Double, x: Double) = ((x - a) / (b - a)).coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }

    /** What the lens does to the picture's colours before the white goes on. */
    private fun vivid(c: Rgb): Rgb {
        val l = 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b
        val room = 1 - smooth(0.2, 0.85, (maxOf(c.r, c.g, c.b) - minOf(c.r, c.g, c.b)) / 255)
        val amount = 1 + (DashTokens.Lens.SATURATION / 100 - 1) * (0.3 + 0.7 * room * (1 - smooth(0.75, 0.98, l / 255)))
        return c.map { (l + (it - l) * amount).coerceIn(0.0, 255.0) }
    }

    private fun check(what: String, text: Int, bg: Rgb, needed: Double = 4.5) {
        val a = bg.under(text).luminance() + 0.05
        val b = bg.luminance() + 0.05
        val ratio = maxOf(a, b) / minOf(a, b)
        assertTrue("$what is ${"%.2f".format(ratio)}:1", ratio >= needed)
    }

    private val themes = listOf("day" to DashTokens.Day, "night" to DashTokens.Night)

    /** Every mix of five levels of red, green and blue, white and black included. */
    private val covers = listOf(0, 64, 128, 192, 255).let { l -> l.flatMap { r -> l.flatMap { g -> l.map { b -> (0xFF shl 24) or (r shl 16) or (g shl 8) or b } } } }

    /** The backdrop the home screen makes of a cover, one level brighter: the noise. */
    private fun backdrop(cover: Int, p: DashTokens.Palette): Rgb {
        val one = BackdropPixels.Planes(1, 1)
        for (k in 0..2) one.c[k][0] = (cover shr (16 - 8 * k) and 0xFF).toFloat()
        BackdropPixels.darken(one, night = p === DashTokens.Night)
        return Rgb(one.c[0][0] + 1.0, one.c[1][0] + 1.0, one.c[2][0] + 1.0)
    }

    private fun glasses(bg: Rgb, p: DashTokens.Palette) = listOf("full" to full(p, vivid(bg)), "plain" to bg.under(p.glassFill))

    /** Home, quick settings and All apps: the date and the hint sit on the backdrop itself, the rest on glass over it. */
    @Test fun textOverAnyCover() {
        for ((name, p) in themes) for (cover in covers) {
            val bg = backdrop(cover, p)
            check("$name date on the backdrop", p.label2, bg)
            check("$name title on the backdrop", p.label, bg)
            check("$name hint on the backdrop", p.glassLabel2, bg)
            check("$name drawer title on the backdrop", DRAWER_TEXT, bg)
            check("$name drawer letters on the backdrop", DRAWER_TEXT2, bg)
            for ((tier, glass) in glasses(bg, p)) {
                check("$name $tier title", p.label, glass)
                check("$name $tier secondary", p.glassLabel2, glass)
                check("$name $tier drawer text", DRAWER_TEXT, glass)
                check("$name $tier drawer hint and unselected tab", DRAWER_HINT, glass)
            }
        }
    }

    /** Status icons, weather, the accent buttons and the coloured squares in quick settings. */
    @Test fun iconsOverAnyCover() {
        val white = DashTokens.hex(0xFFFFFF)
        for ((name, p) in themes) for (cover in covers) for ((tier, glass) in glasses(backdrop(cover, p), p)) {
            fun icon(what: String, color: Int, on: Rgb = glass) = check("$name $tier $what", color, on, needed = 3.0)
            icon("status icon, off", p.label3)
            icon("status icon, connected", p.accent)
            icon("connected dot", p.green)
            for (code in 0..99) icon("weather $code", OpenMeteo.iconTint(code, p))
            icon("play", DashTokens.hex(0x000000), glass.under(p.accent))
            for (square in listOf(p.blue, p.gray, p.indigo)) icon("square", white, glass.under(square))
        }
    }
}
