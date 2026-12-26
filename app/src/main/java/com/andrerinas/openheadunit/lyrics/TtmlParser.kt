package com.andrerinas.openheadunit.lyrics

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.text.Bidi

/**
 * Drivxfnx: parses TTML lyrics, where a line can carry a time for every word or syllable:
 *
 *     <p begin="24.39" end="27.1"><span begin="24.39" end="25.0">Ter</span><span ...>sesak</span></p>
 *
 * Times count from the start of the song. Background vocals are left out, unless a line has nothing else.
 * A line in two writing directions has no single place up to which it is sung, so it gets no word times.
 */
object TtmlParser {
    private const val METADATA = "http://www.w3.org/ns/ttml#metadata"
    private val SPACES = Regex("""\s+""")

    /** A run of text; no times when it stands outside a timed span. */
    private class Piece(val text: String, var spaceAfter: Boolean, val beginMs: Long?, val endMs: Long?)
    private class Span(val background: Boolean, val beginMs: Long?, val endMs: Long?)

    /** The timed lines in order of time; none when the song has no times. Throws when [ttml] is not valid. */
    fun parse(ttml: String): List<LyricLine> {
        // Lyrics need no DTD, and one could blow up the text with entities of its own.
        require(!ttml.contains("<!DOCTYPE", ignoreCase = true)) { "TTML with a DTD" }
        val xml = Xml.newPullParser()
        xml.setInput(StringReader(ttml.trim()))
        val lines = ArrayList<LyricLine>()
        var inBody = false
        var lineBegin: Long? = null
        var main: ArrayList<Piece>? = null
        val background = ArrayList<Piece>()
        val spans = ArrayList<Span>()
        while (xml.next() != XmlPullParser.END_DOCUMENT) {
            val pieces = main
            when (xml.eventType) {
                XmlPullParser.START_TAG -> when {
                    xml.name == "body" -> inBody = true
                    xml.name == "p" && inBody -> {
                        lineBegin = timeMs(xml.getAttributeValue(null, "begin"))
                        main = ArrayList()
                        background.clear()
                        spans.clear()
                    }
                    xml.name == "span" && pieces != null -> {
                        val outer = spans.lastOrNull()
                        spans += Span(
                            background = outer?.background == true || xml.getAttributeValue(METADATA, "role") == "x-bg",
                            beginMs = timeMs(xml.getAttributeValue(null, "begin")) ?: outer?.beginMs,
                            endMs = timeMs(xml.getAttributeValue(null, "end")) ?: outer?.endMs,
                        )
                    }
                }
                XmlPullParser.TEXT -> if (pieces != null) {
                    val span = spans.lastOrNull()
                    add(if (span?.background == true) background else pieces, xml.text.orEmpty(), span)
                }
                XmlPullParser.END_TAG -> when {
                    xml.name == "span" -> spans.removeLastOrNull()
                    xml.name == "p" && pieces != null -> {
                        line(lineBegin, pieces.ifEmpty { background })?.let { lines += it }
                        main = null
                    }
                }
            }
        }
        require(inBody && xml.depth == 0) { "TTML without a body or cut off" }
        return lines.sortedBy { it.timeMs }
    }

    private fun add(pieces: MutableList<Piece>, raw: String, span: Span?) {
        if (raw.isEmpty()) return
        if (raw[0].isWhitespace()) pieces.lastOrNull()?.spaceAfter = true
        val text = raw.trim().replace(SPACES, " ")
        if (text.isNotEmpty()) pieces += Piece(text, raw.last().isWhitespace(), span?.beginMs, span?.endMs)
    }

    private fun line(begin: Long?, pieces: List<Piece>): LyricLine? {
        val text = StringBuilder()
        val words = ArrayList<LyricWord>()
        for (piece in pieces) {
            val from = text.length
            text.append(piece.text)
            if (piece.beginMs != null) words += LyricWord(piece.beginMs, piece.endMs ?: piece.beginMs, from, text.length)
            if (piece.spaceAfter) text.append(' ')
        }
        val time = begin ?: words.firstOrNull()?.beginMs ?: return null
        if (text.isBlank()) return null
        val shown = text.trimEnd().toString()
        val twoDirections = words.isNotEmpty() && Bidi(shown, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).isMixed
        return LyricLine(time, shown, if (twoDirections) emptyList() else words)
    }

    /** "1:02.345", "62.345", "62.345s" and "62345ms" are all the same moment. Null when there is no time. */
    fun timeMs(raw: String?): Long? {
        val t = raw?.trim().orEmpty()
        val seconds = when {
            t.endsWith("ms") -> t.dropLast(2).toDoubleOrNull()?.div(1_000)
            t.endsWith("s") -> t.dropLast(1).toDoubleOrNull()
            t.endsWith("m") -> t.dropLast(1).toDoubleOrNull()?.times(60)
            t.endsWith("h") -> t.dropLast(1).toDoubleOrNull()?.times(3_600)
            else -> t.split(':').fold(0.0 as Double?) { sum, part -> part.toDoubleOrNull()?.let { sum?.times(60)?.plus(it) } }
        }
        return seconds?.takeIf { it in 0.0..86_400.0 }?.let { Math.round(it * 1_000) }
    }
}
