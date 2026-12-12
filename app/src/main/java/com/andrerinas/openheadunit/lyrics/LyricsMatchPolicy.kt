package com.andrerinas.openheadunit.lyrics

import kotlin.math.abs

/** One lyrics entry as returned by LRCLIB. */
data class LyricsCandidate(
    val id: Long,
    val trackName: String,
    val artistName: String,
    val albumName: String?,
    val durationSec: Int?,
    val instrumental: Boolean,
    val syncedLyrics: String?,
    val plainLyrics: String?,
)

/**
 * Picks the best lyrics entry for the song the phone reports.
 *
 * - Entries whose length differs from the song by more than [MAX_DURATION_DIFF_SEC] are
 *   rejected (when both lengths are known): they are usually a different version or edit.
 * - Synced (time-stamped) lyrics beat plain lyrics.
 * - Then a matching album name, then the closest length.
 */
object LyricsMatchPolicy {
    const val MAX_DURATION_DIFF_SEC = 3

    fun pick(candidates: List<LyricsCandidate>, durationSec: Int?, album: String?): LyricsCandidate? =
        candidates
            .filter { it.instrumental || !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
            .filter { durationDiff(it, durationSec)?.let { d -> d <= MAX_DURATION_DIFF_SEC } ?: true }
            .maxWithOrNull(
                compareBy<LyricsCandidate> { !it.syncedLyrics.isNullOrBlank() }
                    .thenBy { albumMatches(it, album) }
                    .thenByDescending { durationDiff(it, durationSec) ?: Int.MAX_VALUE }
            )

    private fun durationDiff(c: LyricsCandidate, durationSec: Int?): Int? {
        val d = c.durationSec ?: return null
        val want = durationSec ?: return null
        if (want <= 0) return null
        return abs(d - want)
    }

    private fun albumMatches(c: LyricsCandidate, album: String?): Boolean =
        !album.isNullOrBlank() && c.albumName.equals(album.trim(), ignoreCase = true)
}
