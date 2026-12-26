package com.andrerinas.openheadunit.main.dash

import kotlin.math.abs
import kotlin.math.max

/**
 * Drivxfnx: finds the bars beside a tall picture that the phone sends inside a square one. Pure, so it
 * is unit tested.
 *
 * A side of one colour is not enough, many covers have that. The picture has to begin at the same
 * place in most rows, on both sides, and reach the top and the bottom.
 */
object CoverBars {

    /** How many rows are looked at, spread from top to bottom. */
    const val ROWS = 32
    /** Rows at the top and at the bottom of which one has to show the bars. */
    private const val END_ROWS = 3
    /** A channel may differ this much inside a bar: JPEG noise. */
    private const val NOISE = 20

    /** How much to cut off on each side, 0 = no bars. [rows] are pixel rows from top to bottom. */
    fun width(rows: List<IntArray>): Int {
        val w = rows.first().size
        val left = rows.map { row -> row.indices.firstOrNull { differ(row[it], row[0]) } ?: w }
        val right = rows.map { row -> row.indices.firstOrNull { differ(row[w - 1 - it], row[w - 1]) } ?: w }
        val l = left.sorted()[rows.size / 2]
        val r = right.sorted()[rows.size / 2]
        val near = w / 32
        if (l !in w / 12..w * 3 / 10 || abs(l - r) > near) return 0
        val fits = rows.indices.filter {
            abs(left[it] - l) <= near && abs(right[it] - r) <= near && !differ(rows[it][0], rows[it][w - 1])
        }
        if (fits.size * 3 < rows.size * 2 || fits.first() >= END_ROWS || fits.last() < rows.size - END_ROWS) return 0
        // The colours run into each other at the edge, so a little more goes.
        return fits.maxOf { max(left[it], right[it]) } + w / 128
    }

    private fun differ(a: Int, b: Int) = (0..16 step 8).any { abs((a shr it and 0xFF) - (b shr it and 0xFF)) > NOISE }
}
