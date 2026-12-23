package com.andrerinas.openheadunit.main.dash

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

// org.json is an Android class: Robolectric provides the real implementation.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class OpenMeteoTest {

    private val json = """
        {"current":{"time":"2026-12-13T14:15","temperature_2m":31.4,"weather_code":2,"is_day":1},
         "hourly":{"time":["2026-12-13T14:00","2026-12-13T15:00","2026-12-13T16:00","2026-12-13T17:00","2026-12-13T18:00"],
                   "temperature_2m":[31.0,30.6,29.5,27.2,26.0],
                   "weather_code":[2,3,61,95,0],
                   "is_day":[1,1,1,1,0]}}
    """.trimIndent()

    @Test
    fun sendsNoMoreThanTwoDecimalsOfTheLocation() {
        val url = OpenMeteo.url(OpenMeteo.coarse(3.073456), OpenMeteo.coarse(101.518765))
        assertTrue(url, url.contains("latitude=3.07&longitude=101.52&"))
        assertEquals(101.52, OpenMeteo.coarse(101.518765), 0.0)
        assertEquals(-3.07, OpenMeteo.coarse(-3.073456), 0.0)
    }

    @Test
    fun parsesCurrentWeather() {
        val w = OpenMeteo.parse(json, "Kuala Lumpur", 42L)
        assertEquals(31, w.tempC)
        assertEquals(2, w.code)
        assertTrue(w.isDay)
        assertEquals("Kuala Lumpur", w.place)
        assertEquals(42L, w.fetchedAtMs)
    }

    @Test
    fun forecastIsTheNextThreeFullHoursAfterNow() {
        val hours = OpenMeteo.parse(json, null, 0L).hours
        assertEquals(listOf("15:00", "16:00", "17:00"), hours.map { it.label })
        assertEquals(listOf(31, 30, 27), hours.map { it.tempC })
        assertEquals(listOf(3, 61, 95), hours.map { it.code })
    }

    @Test
    fun missingIsDayMeansDay() {
        val noDay = json.replace(",\"is_day\":1}", "}").replace(Regex(""",\s*"is_day":\[[^\]]*]"""), "")
        val w = OpenMeteo.parse(noDay, null, 0L)
        assertTrue(w.isDay)
        assertTrue(w.hours.all { it.isDay })
    }

    @Test
    fun nightCodesUseNightIcons() {
        assertEquals(com.andrerinas.openheadunit.R.drawable.ic_dash_bedtime_fill, OpenMeteo.icon(0, isDay = false))
        assertEquals(com.andrerinas.openheadunit.R.drawable.ic_dash_clear_day_fill, OpenMeteo.icon(0, isDay = true))
        assertEquals(com.andrerinas.openheadunit.R.drawable.ic_dash_thunderstorm_fill, OpenMeteo.icon(96, isDay = true))
        assertFalse(OpenMeteo.icon(61, true) == OpenMeteo.icon(71, true))
    }
}
