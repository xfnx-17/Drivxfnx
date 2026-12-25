package com.andrerinas.openheadunit.main.dash

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.andrerinas.openheadunit.R
import org.json.JSONObject

/** Current weather plus the next hours, as the dashboard's weather pill shows it. */
data class Weather(
    val tempC: Int,
    val code: Int,
    val isDay: Boolean,
    val place: String?,
    val hours: List<Hour>,
    val fetchedAtMs: Long,
) {
    /** One forecast hour: "15:00", temperature, WMO code. */
    data class Hour(val label: String, val tempC: Int, val code: Int, val isDay: Boolean)
}

/**
 * Open-Meteo (open-meteo.com): free, no account or key. Parsing is pure so it is unit tested;
 * the network side is [WeatherRepository].
 */
object OpenMeteo {
    const val FORECAST_HOURS = 3

    /** Its terms ask for this beside the data. */
    const val CREDIT = "Open-Meteo.com"

    /** Two decimals (about 1 km) are enough for a forecast and a town name, so no more of the location is sent. */
    fun coarse(degrees: Double): Double = Math.round(degrees * 100) / 100.0

    /** Pass [coarse] coordinates: they are sent as they are. */
    fun url(lat: Double, lon: Double): String =
        "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,is_day" +
            "&hourly=temperature_2m,weather_code,is_day" +
            "&forecast_hours=${FORECAST_HOURS + 2}&timezone=auto"

    /** Parses a forecast response. The hours are the next [FORECAST_HOURS] full hours after "current". */
    fun parse(json: String, place: String?, nowMs: Long): Weather {
        val o = JSONObject(json)
        val cur = o.getJSONObject("current")
        val curTime = cur.getString("time") // local time, e.g. 2026-12-13T14:15
        val h = o.getJSONObject("hourly")
        val times = h.getJSONArray("time")
        val temps = h.getJSONArray("temperature_2m")
        val codes = h.getJSONArray("weather_code")
        val days = h.optJSONArray("is_day")
        val hours = ArrayList<Weather.Hour>()
        for (i in 0 until times.length()) {
            val t = times.getString(i)
            if (t <= curTime) continue
            hours += Weather.Hour(
                label = t.substringAfter('T').take(5),
                tempC = Math.round(temps.getDouble(i)).toInt(),
                code = codes.getInt(i),
                isDay = days?.optInt(i, 1) != 0,
            )
            if (hours.size == FORECAST_HOURS) break
        }
        return Weather(
            tempC = Math.round(cur.getDouble("temperature_2m")).toInt(),
            code = cur.getInt("weather_code"),
            isDay = cur.optInt("is_day", 1) != 0,
            place = place,
            hours = hours,
            fetchedAtMs = nowMs,
        )
    }

    /** WMO weather interpretation code (as Open-Meteo returns it) to an icon. */
    @DrawableRes
    fun icon(code: Int, isDay: Boolean): Int = when (code) {
        0 -> if (isDay) R.drawable.ic_dash_clear_day_fill else R.drawable.ic_dash_bedtime_fill
        1, 2 -> if (isDay) R.drawable.ic_dash_partly_cloudy_day_fill else R.drawable.ic_dash_partly_cloudy_night_fill
        3 -> R.drawable.ic_dash_cloud_fill
        45, 48 -> R.drawable.ic_dash_foggy_fill
        in 51..67, in 80..82 -> R.drawable.ic_dash_rainy_fill
        in 71..77, 85, 86 -> R.drawable.ic_dash_weather_snowy_fill
        in 95..99 -> R.drawable.ic_dash_thunderstorm_fill
        else -> R.drawable.ic_dash_cloud_fill
    }

    /** The word for [icon], for screen readers. */
    @StringRes
    fun name(code: Int): Int = when (code) {
        0 -> R.string.dash_weather_clear
        1, 2 -> R.string.dash_weather_partly_cloudy
        45, 48 -> R.string.dash_weather_fog
        in 51..67, in 80..82 -> R.string.dash_weather_rain
        in 71..77, 85, 86 -> R.string.dash_weather_snow
        in 95..99 -> R.string.dash_weather_thunderstorm
        else -> R.string.dash_weather_cloudy
    }

    /** Icon tint, like Apple Weather: sun/moon yellow, rain blue, the rest white. */
    fun iconTint(code: Int, p: DashTokens.Palette): Int = when (code) {
        0 -> DashTokens.hex(0xFFD60A)
        1, 2 -> DashTokens.hex(0xFFD60A)
        in 51..67, in 80..82, in 95..99 -> DashTokens.hex(0x64D2FF)
        else -> p.label
    }
}
