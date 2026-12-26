package com.andrerinas.openheadunit.lyrics

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Drivxfnx: which LRC.RED hit is the song the phone reports.
 *
 * The length has to be within [LyricsMatchPolicy.MAX_DURATION_DIFF_SEC], and title and artist have to
 * fit; of those, the closest title and artist wins, then the closest length. Without a length the
 * title has to be the same. Wrong lyrics are worse than none.
 */
object LrcRedMatchPolicy {

    fun pick(hits: List<LrcRedHit>, track: TrackInfo): LrcRedHit? = hits
        .filter { fits(it, track) }
        .maxWithOrNull(compareBy<LrcRedHit> { likeness(it, track) }.thenByDescending { off(it, track) ?: Double.MAX_VALUE })

    private fun fits(hit: LrcRedHit, track: TrackInfo): Boolean {
        val title = words(track.title) to words(hit.title)
        val artist = words(track.artist) to words(hit.artist)
        if (artist.first.isNotEmpty() && artist.first.none { it in artist.second }) return false
        val off = off(hit, track) ?: return title.first.isNotEmpty() && title.first == title.second
        return off <= LyricsMatchPolicy.MAX_DURATION_DIFF_SEC &&
            title.first.isNotEmpty() && title.second.isNotEmpty() &&
            (title.first.containsAll(title.second) || title.second.containsAll(title.first))
    }

    private fun off(hit: LrcRedHit, track: TrackInfo): Double? =
        track.durationSec?.let { want -> hit.durationSec?.let { abs(it - want) } }

    /** 3 = the same words in both. */
    private fun likeness(hit: LrcRedHit, track: TrackInfo) =
        2 * overlap(words(track.title), words(hit.title)) + overlap(words(track.artist), words(hit.artist))

    private fun overlap(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else a.count { it in b }.toDouble() / maxOf(a.size, b.size)

    /** Lower case, without accents, punctuation and guests: "Café (feat. X)" is "cafe". */
    private fun words(name: String): Set<String> =
        Normalizer.normalize(withoutGuests(name), Normalizer.Form.NFKD).replace(ACCENTS, "").lowercase(Locale.ROOT)
            .split(NOT_A_WORD).filterTo(LinkedHashSet()) { it.isNotEmpty() }

    /** "Song (feat. Somebody)" is "Song". */
    fun withoutGuests(title: String): String = title.replace(GUESTS, "").trim().ifEmpty { title }

    private val GUESTS = Regex("""\s*[(\[](feat|ft|featuring|with)\b[^)\]]*[)\]]|\s+(feat|ft)\.\s.*$""", RegexOption.IGNORE_CASE)
    private val ACCENTS = Regex("""\p{M}+""")
    private val NOT_A_WORD = Regex("""[^\p{L}\p{N}]+""")
}
