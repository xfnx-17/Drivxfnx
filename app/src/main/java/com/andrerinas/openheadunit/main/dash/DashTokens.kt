package com.andrerinas.openheadunit.main.dash

import androidx.annotation.FontRes
import com.andrerinas.openheadunit.R

/**
 * Drivxfnx dashboard design tokens ("Option B", Apple-style glass), taken from the Claude Design
 * source (`renderVals()` in the exported component): colours per theme, metrics per screen size,
 * and the type ramp. One source of truth for the dashboard views.
 *
 * Colours are ARGB ints. Metrics are dp (sizes) and sp (text), at 1280×720 ([Regular]) and
 * 1024×600 ([Compact]).
 */
object DashTokens {

    /** CSS rgba(r,g,b,a) as an ARGB int. */
    fun rgba(r: Int, g: Int, b: Int, a: Double): Int = (Math.round(a * 255).toInt() shl 24) or (r shl 16) or (g shl 8) or b

    /** CSS #RRGGBB as an opaque ARGB int. */
    fun hex(rgb: Int): Int = (0xFF shl 24) or rgb

    class Palette(
        val bg: Int, val card: Int, val heroBase: Int, val grouped: Int, val separator: Int,
        val label: Int, val label2: Int, val label3: Int, val track: Int,
        val accent: Int, val blue: Int, val green: Int, val indigo: Int, val gray: Int,
        /** Album art behind the whole screen: opacity, and the veil over it. */
        val bgArtAlpha: Float, val bgVeil: Int,
        /** Album colour wash in the now-playing card: opacity, and the scrim over it. */
        val washAlpha: Float, val washScrim: Int, val warmSepia: Float,
        val glassTint: Int, val glassStrong: Int, val glassBorder: Int, val glassSpecular: Int, val ring: Int,
        val select: Int, val buttonBg: Int, val buttonBorder: Int,
        /** Toggle track when off: rgba(120,120,128,0.36) in both themes. */
        val toggleOff: Int,
        /** Glass ([Glass]): its tint, the tint for the library's blur version (which lays 14% white of its own first), and the plain look's border. */
        val glassFill: Int, val glassFillBasic: Int, val glassEdge: Int,
        /** Quick settings: the panel where there is no library glass, and secondary text, stronger than [label2] to stay readable on it. */
        val sheetFallback: Int, val sheetLabel2: Int,
    )

    val Day = Palette(
        bg = hex(0x0B0C0E), card = rgba(22, 24, 27, 0.84), heroBase = rgba(20, 22, 25, 0.6),
        grouped = rgba(255, 255, 255, 0.10), separator = rgba(255, 255, 255, 0.12),
        label = hex(0xFFFFFF), label2 = rgba(235, 235, 245, 0.78), label3 = rgba(235, 235, 245, 0.55), track = rgba(235, 235, 245, 0.2),
        accent = hex(0xFF9F0A), blue = hex(0x0A84FF), green = hex(0x30D158),
        indigo = hex(0x5E5CE6), gray = hex(0x8E8E93),
        bgArtAlpha = 0.9f, bgVeil = rgba(11, 12, 14, 0.5),
        washAlpha = 0.7f, washScrim = rgba(20, 22, 25, 0.5), warmSepia = 0f,
        glassTint = rgba(62, 65, 72, 0.38), glassStrong = rgba(52, 54, 60, 0.78), glassBorder = rgba(255, 255, 255, 0.16),
        glassSpecular = rgba(255, 255, 255, 0.2), ring = hex(0x3A3B40),
        select = rgba(255, 255, 255, 0.16), buttonBg = rgba(255, 255, 255, 0.12), buttonBorder = rgba(255, 255, 255, 0.16),
        toggleOff = rgba(120, 120, 128, 0.36),
        glassFill = 0x40FFFFFF, glassFillBasic = 0x18FFFFFF, glassEdge = rgba(255, 255, 255, 0.20),
        sheetFallback = rgba(0x26, 0x29, 0x2E, 0.84), sheetLabel2 = rgba(235, 235, 245, 0.92),
    )

    val Night = Palette(
        bg = hex(0x000000), card = hex(0x111214), heroBase = hex(0x111214),
        grouped = hex(0x1E1F22), separator = rgba(255, 255, 255, 0.07),
        label = hex(0xD8DADF), label2 = rgba(216, 218, 223, 0.62), label3 = rgba(216, 218, 223, 0.55), track = rgba(216, 218, 223, 0.16),
        accent = rgba(255, 159, 10, 0.85), blue = rgba(10, 132, 255, 0.85),
        green = rgba(48, 209, 88, 0.85), indigo = rgba(94, 92, 230, 0.85), gray = rgba(142, 142, 147, 0.85),
        bgArtAlpha = 0.2f, bgVeil = rgba(0, 0, 0, 0.62),
        washAlpha = 0.42f, washScrim = rgba(17, 18, 20, 0.66), warmSepia = 0.35f,
        glassTint = rgba(20, 21, 24, 0.74), glassStrong = rgba(18, 19, 22, 0.92), glassBorder = rgba(255, 255, 255, 0.06),
        glassSpecular = rgba(255, 255, 255, 0.07), ring = hex(0x151619),
        select = rgba(255, 255, 255, 0.10), buttonBg = rgba(255, 255, 255, 0.08), buttonBorder = rgba(255, 255, 255, 0.08),
        toggleOff = rgba(120, 120, 128, 0.36),
        glassFill = 0x1FFFFFFF, glassFillBasic = 0x0CFFFFFF, glassEdge = rgba(255, 255, 255, 0.12),
        sheetFallback = rgba(0x26, 0x29, 0x2E, 0.84), sheetLabel2 = rgba(216, 218, 223, 0.85),
    )

    fun palette(night: Boolean) = if (night) Night else Day

    /** Between Home and the quick settings panel. */
    val SHEET_SCRIM = rgba(0x0A, 0x0A, 0x0A, 0.55)

    /** The glass itself: the Control Center preset of the LiquidGlass 2.0.11 demo. Sizes in dp. */
    object Lens {
        const val BLUR = 0.2f
        const val BEVEL_DP = 14f
        const val REFRACTION_DP = 7f
        const val SOFTNESS_DP = 2f
        const val DISPERSION = 0.06f
        const val HIGHLIGHT = 80f
    }

    /** Layout metrics (dp, text sp). Names follow the design source. */
    class Metrics(
        val pad: Int, val gap: Int, val rail: Int, val railGap: Int, val railButton: Int, val logoH: Int, val railLabel: Int, val icon: Int,
        val band: Int, val clockGap: Int, val clock: Int, val greet: Int, val date: Int,
        val pillH: Int, val pillPad: Int, val weatherIcon: Int, val temp: Int, val caption: Int, val forecastValue: Int, val statusIcon: Int,
        val heroPad: Int, val colGap: Int, val leftW: Int, val art: Int, val title: Int, val artist: Int,
        val button: Int, val play: Int, val controlIcon: Int, val playIcon: Int,
        val lyric: Int, val lyricCtx: Int, val lyricCtxLineHeight: Int, val lyricGap: Int, val body: Int,
        val cardPad: Int,
        val aaBar: Int, val aaIcon: Int, val aaTitle: Int, val drawerW: Int, val quickRow: Int,
    ) {
        /** Radii from the token sheet: cards/rail/sheet, widgets/rows, art/tiles. Controls are full pills. */
        val radiusCard = 28
        val radiusWidget = 20
        val radiusArt = 16
        /** Quick-settings grabber on the rail edge. */
        val grabberW = 5
        val grabberH = 36
    }

    /** 1280×720 class screens. */
    val Regular = Metrics(
        pad = 24, gap = 16, rail = 96, railGap = 6, railButton = 72, logoH = 44, railLabel = 14, icon = 26,
        band = 80, clockGap = 16, clock = 54, greet = 18, date = 15,
        pillH = 64, pillPad = 24, weatherIcon = 28, temp = 20, caption = 13, forecastValue = 15, statusIcon = 24,
        heroPad = 32, colGap = 40, leftW = 216, art = 200, title = 28, artist = 17,
        button = 60, play = 72, controlIcon = 24, playIcon = 30,
        lyric = 34, lyricCtx = 22, lyricCtxLineHeight = 28, lyricGap = 12, body = 17,
        cardPad = 24,
        aaBar = 80, aaIcon = 48, aaTitle = 18, drawerW = 360, quickRow = 72,
    )

    /** 1024×600 class screens. */
    val Compact = Metrics(
        pad = 16, gap = 16, rail = 96, railGap = 6, railButton = 64, logoH = 32, railLabel = 14, icon = 24,
        band = 64, clockGap = 12, clock = 44, greet = 16, date = 14,
        pillH = 56, pillPad = 16, weatherIcon = 24, temp = 17, caption = 14, forecastValue = 14, statusIcon = 20,
        heroPad = 24, colGap = 24, leftW = 200, art = 172, title = 22, artist = 15,
        button = 60, play = 64, controlIcon = 22, playIcon = 26,
        lyric = 26, lyricCtx = 20, lyricCtxLineHeight = 26, lyricGap = 8, body = 15,
        cardPad = 20,
        aaBar = 72, aaIcon = 44, aaTitle = 16, drawerW = 328, quickRow = 68,
    )

    /** Compact below 1200×680 dp of usable screen, like the design's two artboards. */
    fun metrics(widthDp: Int, heightDp: Int) = if (widthDp < 1200 || heightDp < 680) Compact else Regular

    /** One text style: font family, weight, line height (multiple of size, 0 = default) and tracking (em). */
    class TextStyle(@FontRes val font: Int, val weight: Int, val lineHeight: Float, val letterSpacingEm: Float, val tabular: Boolean = false)

    object Type {
        private val display = R.font.inter_display
        private val text = R.font.inter
        val clock = TextStyle(display, 600, 1.0f, -0.03f, tabular = true)
        val speed = TextStyle(display, 600, 1.0f, -0.03f, tabular = true)
        val distance = TextStyle(display, 600, 1.0f, -0.03f, tabular = true)
        val title = TextStyle(display, 700, 1.2f, -0.025f)
        val lyric = TextStyle(display, 700, 1.18f, -0.025f)
        /** Previous/next lyric lines: line height is [Metrics.lyricCtxLineHeight]. */
        val lyricContext = TextStyle(display, 600, 0f, -0.015f)
        val sheetTitle = TextStyle(display, 700, 0f, -0.02f)
        val greeting = TextStyle(display, 600, 1.25f, -0.01f)
        val aaTitle = TextStyle(display, 600, 1.25f, -0.01f)
        val head = TextStyle(display, 600, 1.3f, -0.01f)
        val temp = TextStyle(display, 600, 1.1f, 0f, tabular = true)
        val stat = TextStyle(display, 600, 0f, -0.01f, tabular = true)
        val forecastValue = TextStyle(display, 600, 1.3f, 0f, tabular = true)
        val artist = TextStyle(text, 500, 1.3f, -0.01f)
        val body = TextStyle(text, 400, 1.35f, 0f)
        val date = TextStyle(text, 400, 1.3f, 0f)
        val railLabel = TextStyle(text, 500, 0f, -0.01f)
        val railLabelSelected = TextStyle(text, 600, 0f, -0.01f)
        val caption = TextStyle(text, 400, 1.3f, 0f)
        val captionStrong = TextStyle(text, 600, 0f, 0f)
        val scrubTime = TextStyle(text, 400, 0f, 0f, tabular = true)
    }
}
