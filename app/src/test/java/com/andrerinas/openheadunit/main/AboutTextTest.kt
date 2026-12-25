package com.andrerinas.openheadunit.main

import android.app.Application
import android.text.Html
import android.text.Spanned
import android.text.style.URLSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** What the reader sees on the About screen, so every text goes through Android's own HTML reader. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class AboutTextTest {

    @Suppress("DEPRECATION")
    private fun shown(html: String): Spanned = Html.fromHtml(html)

    private fun links(html: String) = shown(html).let { s -> s.getSpans(0, s.length, URLSpan::class.java).map { it.url } }

    @Test fun paragraphsStayApart() {
        assertEquals("One two.\n\nThree.", shown(AboutText.markdown("One\r\ntwo.\r\n\r\nThree.\r\n")).toString().trim())
    }

    @Test fun headingsAndBulletsStandOnTheirOwnLines() {
        val text = shown(AboutText.markdown("# Policy\n\n**Date:** today\n\n## Kept\n\n- one\n- two\n  more\n")).toString().trim()
        assertEquals("Policy\n\nDate: today\n\nKept\n\n\u2022 one\n\u2022 two more", text)
    }

    @Test fun codeMarksAreNotShown() {
        assertEquals("In the licenses folder.", shown(AboutText.markdown("In the `licenses` folder.")).toString().trim())
    }

    @Test fun addressesCanBeTapped() {
        val html = AboutText.markdown("Questions: https://example.org/issues (public). Based on https://example.org/a.")
        assertEquals(listOf("https://example.org/issues", "https://example.org/a"), links(html))
    }

    @Test fun aLicenceKeepsItsLinesAndItsAngleBrackets() {
        val html = AboutText.plain("If not, see <https://www.gnu.org/licenses/>.\n  <name of author> & others\n")
        assertEquals("If not, see <https://www.gnu.org/licenses/>.\n<name of author> & others", shown(html).toString().trim().replace("\n ", "\n"))
        assertTrue(links(html).toString(), links(html) == listOf("https://www.gnu.org/licenses/"))
    }
}
