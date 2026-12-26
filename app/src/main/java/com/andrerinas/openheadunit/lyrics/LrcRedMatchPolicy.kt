package com.andrerinas.openheadunit.lyrics

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Drivxfnx: which LRC.RED hit is the song the phone reports.
 *
 * The length has to be within [LyricsMatchPolicy.MAX_DURATION_DIFF_SEC], and title and artist have to
 * fit: more words on one side are fine for the artist, and for the title in brackets or after a dash
 * ("Love - Remastered" is "Love", "Love Story" is not). Of those, the closest title and artist wins,
 * then the closest length. Without a length the title has to be the same. Wrong lyrics are worse than none.
 */
object LrcRedMatchPolicy {

    fun pick(hits: List<LrcRedHit>, track: TrackInfo): LrcRedHit? = hits
        .filter { fits(it, track) }
        .maxWithOrNull(compareBy<LrcRedHit> { likeness(it, track) }.thenByDescending { off(it, track) ?: Double.MAX_VALUE })

    private fun fits(hit: LrcRedHit, track: TrackInfo): Boolean {
        val title = words(track.title)
        val hitTitle = words(hit.title)
        val artist = words(track.artist)
        val hitArtist = words(hit.artist)
        if (title.isEmpty() || hitTitle.isEmpty()) return false
        if (artist.isNotEmpty() && (hitArtist.isEmpty() || !oneHoldsTheOther(artist, hitArtist))) return false
        val off = off(hit, track) ?: return title == hitTitle
        return off <= LyricsMatchPolicy.MAX_DURATION_DIFF_SEC && (title == hitTitle ||
            oneHoldsTheOther(title, hitTitle) && songName(track.title, artist) == songName(hit.title, hitArtist))
    }

    private fun oneHoldsTheOther(a: Set<String>, b: Set<String>) = a.containsAll(b) || b.containsAll(a)

    /** The title without its additions: "Artist - Song (Live)" and "Song - Remastered 2011" are "song". */
    private fun songName(title: String, artist: Set<String>): Set<String> {
        val parts = title.replace(BRACKETS, " ").split(DASH).map(::words).filter { it.isNotEmpty() }
        return parts.firstOrNull { !artist.containsAll(it) } ?: parts.firstOrNull().orEmpty()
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
    private val BRACKETS = Regex("""[(\[【（][^)\]】）]*[)\]】）]""")
    private val DASH = Regex("""\s[-–—|]\s""")
    private val ACCENTS = Regex("""\p{M}+""")
    private val NOT_A_WORD = Regex("""[^\p{L}\p{N}]+""")
}
