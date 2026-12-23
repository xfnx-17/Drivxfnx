package com.andrerinas.openheadunit.main.dash

/**
 * Drivxfnx: the size of a forecast column in the weather pill. Pure, so every case is a unit test.
 */
object ForecastFit {

    /** The digit 0 is as wide as any in the caption font, so every hour fits where this one does. */
    const val WIDEST_TIME = "00:00"

    /** The widest temperatures a forecast shows. */
    val WIDEST_TEMPS = listOf("-10°", "-20°", "100°")

    /**
     * Room for the widest text or the icon. One pixel more than measured: older Androids round each
     * glyph when they draw on a low-density screen.
     */
    fun columnWidth(iconPx: Int, textWidths: List<Float>): Int =
        maxOf(iconPx, Math.ceil((textWidths.maxOrNull() ?: 0f).toDouble()).toInt() + 1)

    /** How much to shrink two lines of text that are [textPx] tall together so they fit [roomPx]; 1 = not at all. */
    fun textScale(textPx: Int, roomPx: Int): Float =
        if (textPx <= roomPx || textPx <= 0) 1f else roomPx.coerceAtLeast(0).toFloat() / textPx
}
