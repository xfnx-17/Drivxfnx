package com.andrerinas.openheadunit.lyrics

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class LrcRedTest {

    private val asked = ArrayList<String>()
    private fun client(vararg answers: Pair<String, String>) =
        LrcRedClient { url -> asked += url.toString(); answers.toMap()[url.path] }

    private val track = TrackInfo("kita", "Feby Putri", null, 233)
    private fun hit(title: String, artist: String, sec: Double?, isrc: String = "IDA012300001") = LrcRedHit(isrc, title, artist, sec)

    @Test fun oneSearchByTitleAndArtist() {
        val hits = client("/search.json" to """{"hits":[
            {"isrc":"IDA012300001","title":"kita","artist":"Feby Putri","duration":232.6},
            {"isrc":"../../secret","title":"kita","artist":"Feby Putri","duration":232},
            {"isrc":"USRC17607839","title":"no length","artist":"x"}],"next":null}""").search(track.copy(title = "kita (feat. Fiersa Besari)"))
        assertEquals(listOf("https://lrc.red/search.json?q=kita+Feby+Putri"), asked)
        assertEquals(listOf(hit("kita", "Feby Putri", 232.6), LrcRedHit("USRC17607839", "no length", "x", null)), hits)
    }

    /** Their rule: few requests. The search is not repeated when only the lyrics were lost. */
    @Test fun aSongIsSearchedForOnce() {
        val c = client("/search.json" to """{"hits":[{"isrc":"IDA012300001","title":"kita","artist":"Feby Putri","duration":232.6}]}""")
        repeat(2) { assertEquals("IDA012300001", c.find(track)?.isrc) }
        assertEquals(1, asked.size)
        repeat(2) { assertNull(c.find(track.copy(title = "Halu"))) }
        assertEquals("also when nothing fitted", 2, asked.size)
    }

    @Test fun nothingFoundIsNotAnError() {
        assertEquals(emptyList<LrcRedHit>(), client().search(track))
        assertEquals(emptyList<LyricLine>(), client().lines("IDA012300001"))
    }

    @Test fun theLrcFormatIsAskedOnlyWhenTtmlCannotBeRead() {
        val good = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="1">one</p></div></body></tt>"""
        assertEquals("one", client("/s/IDA012300001.ttml" to good).lines("IDA012300001").single().text)
        assertEquals(1, asked.size)
        asked.clear()
        val lines = client("/s/IDA012300001.ttml" to "<tt><body>", "/s/IDA012300001.lrc" to "[00:02.00] two").lines("IDA012300001")
        assertEquals(listOf(LyricLine(2_000, "two")), lines)
        assertEquals(listOf("https://lrc.red/s/IDA012300001.ttml", "https://lrc.red/s/IDA012300001.lrc"), asked)
    }

    @Test fun theUserAgentNamesAppVersionLinkAndAddress() {
        assertTrue(LrcRedClient.USER_AGENT, LrcRedClient.USER_AGENT.matches(
            Regex("""Drivxfnx/\S+ \(https://github\.com/xfnx-17/Drivxfnx; ${Regex.escape(LrcRedClient.CONTACT)}\)""")))
    }

    // --- which hit is the song ---

    private fun pick(vararg hits: LrcRedHit, t: TrackInfo = track) = LrcRedMatchPolicy.pick(hits.toList(), t)

    @Test fun moreThanThreeSecondsOffIsAnotherRecording() {
        assertNull(pick(hit("kita", "Feby Putri", 237.0)))
        assertEquals("kita", pick(hit("kita", "Feby Putri", 236.0))?.title)
    }

    @Test fun theClosestTitleWinsThenTheClosestLength() {
        assertEquals("b", pick(hit("kita (live)", "Feby Putri", 233.0, "a"), hit("Kita", "Feby Putri", 231.0, "b"))?.isrc)
        assertEquals("b", pick(hit("kita", "Feby Putri", 231.0, "a"), hit("kita", "Feby Putri", 233.0, "b"))?.isrc)
        assertEquals("b", pick(hit("kita", "Feby Putri", null, "a"), hit("kita", "Feby Putri", 231.0, "b"))?.isrc)
    }

    @Test fun anotherSongOrArtistIsNotTaken() {
        assertNull(pick(hit("Kita Bisa", "Somebody Else", 233.0)))
        assertNull(pick(hit("Halu", "Feby Putri", 233.0)))
        assertNull(pick(hit("", "", 233.0)))
    }

    @Test fun oneSharedWordIsNotTheSameArtist() {
        val t = TrackInfo("Hold On", "The Alpha Band", null, 200)
        assertNull(pick(hit("Hold On", "The Others", 202.0), t = t))
        assertNull(pick(hit("Hold On", "", 202.0), t = t))
        assertEquals("Alpha Band", pick(hit("Hold On", "Alpha Band", 202.0), t = t)?.artist)
        assertEquals("Queen & David Bowie", pick(hit("Under Pressure", "Queen & David Bowie", 248.0),
            t = TrackInfo("Under Pressure", "Queen", null, 248))?.artist)
    }

    @Test fun aLongerTitleIsAnotherSongUnlessTheRestIsAnAddition() {
        fun same(phone: String, found: String) =
            pick(hit(found, "Tulus", 211.0), t = TrackInfo(phone, "Tulus", null, 210)) != null
        assertEquals(false, same("Love", "Love Story"))
        assertEquals(false, same("Love Story", "Love"))
        assertEquals(false, same("Love - Part 1", "Love - Part 2"))
        assertEquals(false, same("Love - Remastered 2011", "Halu - Remastered 2011"))
        assertEquals(false, same("Tulus - Monokrom", "Tulus - Gajah"))
        assertEquals(true, same("Love - Remastered 2011", "Love"))
        assertEquals(true, same("Love", "Love (Live)"))
        assertEquals(true, same("Love (Live)", "Love - Live"))
        assertEquals(true, same("Tulus - Monokrom (Official Video)", "Monokrom"))
    }

    @Test fun accentsCaseAndGuestsDoNotMatter() {
        val t = TrackInfo("Déjà Vu (feat. Somebody)", "BEYONCÉ, Somebody", null, 240)
        assertEquals("Deja vu", pick(hit("Deja vu", "Beyoncé", 241.0), t = t)?.title)
        assertEquals("夜に駆ける", pick(hit("夜に駆ける", "YOASOBI", 258.0), t = TrackInfo("夜に駆ける", "YOASOBI", null, 259))?.title)
    }

    @Test fun withoutAnArtistNothingFits() {
        assertNull(pick(hit("kita", "Feby Putri", 233.0), t = track.copy(artist = "")))
    }

    @Test fun wordsInBracketsThatAreNoGuestsCount() {
        val t = TrackInfo("Stay (With Me)", "Tulus", null, null)
        assertNull(pick(hit("Stay", "Tulus", 200.0), t = t))
        assertEquals("Stay (With Me)", pick(hit("Stay (With Me)", "Tulus", 200.0), t = t)?.title)
    }

    @Test fun marksThatMakeAnotherWordCount() {
        fun same(phone: String, found: String) = pick(hit(found, "Tulus", 210.0), t = TrackInfo(phone, "Tulus", null, 210)) != null
        assertEquals("Hindi", false, same("\u0926\u093F\u0932", "\u0926\u094C\u0932"))
        assertEquals("Japanese", false, same("\u304C", "\u304B"))
        assertEquals("written in two ways", true, same("\u304C", "\u304B\u3099"))
        assertEquals("Korean", true, same("\uD55C", "\uD55C"))
    }

    @Test fun withoutALengthTheTitleHasToBeTheSame() {
        val t = track.copy(durationSec = null)
        assertNull(pick(hit("kita (live)", "Feby Putri", 233.0), t = t))
        assertEquals("kita", pick(hit("kita", "Feby Putri", 233.0), t = t)?.title)
        assertNull(pick(hit("Kita Bisa", "Feby Putri", null)))
    }
}
