package com.andrerinas.openheadunit.main

/**
 * Drivxfnx: turns the texts shipped with the app (policy, terms, changelog, licences) into HTML for
 * the About screen. Knows only the Markdown they use: headings, bold, bullets and paragraphs.
 */
object AboutText {
    private val ADDRESS = Regex("""https?://[^\s<>()]*[^\s<>().,;:]""")
    private val BLANK_LINE = Regex("""\n\s*\n""")
    private val HEADING = Regex("""(#{1,3}) (.*)""")
    private val BOLD = Regex("""\*\*(.*?)\*\*""")

    /** A licence, line by line as it was written. */
    fun plain(text: String): String = inline(text.replace("\r\n", "\n")).replace("\n", "<br/>")

    fun markdown(text: String): String =
        text.replace("\r\n", "\n").replace("`", "").trim().split(BLANK_LINE).joinToString("") { block(it) }

    /** Lines between two blank lines. A line that starts nothing new goes on with the one before. */
    private fun block(text: String): String {
        val html = StringBuilder()
        val lines = ArrayList<String>()
        for (line in text.split("\n")) {
            val heading = HEADING.matchEntire(line)
            when {
                heading != null -> {
                    val size = heading.groupValues[1].length + 1
                    html.append("<h$size>").append(inline(heading.groupValues[2])).append("</h$size>")
                }
                line.startsWith("- ") -> lines += "\u2022 " + line.drop(2)
                lines.isEmpty() -> lines += line
                else -> lines[lines.lastIndex] += " " + line.trim()
            }
        }
        if (lines.isNotEmpty()) html.append(lines.joinToString("<br/>", "<p>", "</p>") { inline(it) })
        return html.toString()
    }

    /** Signs that HTML would swallow stay visible, and addresses become links. */
    private fun inline(text: String): String {
        val html = StringBuilder()
        var at = 0
        for (address in ADDRESS.findAll(text)) {
            val url = escape(address.value)
            html.append(escape(text.substring(at, address.range.first))).append("<a href=\"$url\">$url</a>")
            at = address.range.last + 1
        }
        return html.append(escape(text.substring(at))).replace(BOLD, "<b>$1</b>")
    }

    private fun escape(text: String) =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
