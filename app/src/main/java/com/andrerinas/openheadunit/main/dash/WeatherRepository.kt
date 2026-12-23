package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.BuildConfig
import com.andrerinas.openheadunit.lyrics.LyricsNetworks
import com.andrerinas.openheadunit.ssl.ConscryptInitializer
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

/**
 * Weather for the dashboard from Open-Meteo, refreshed every 30 minutes while the dashboard is
 * shown. The last result is kept on disk, so a unit without internet (Native wireless on its own
 * hotspot) still shows the last weather. Requests use a network that really reaches the internet
 * (see [LyricsNetworks]), e.g. the phone's hotspot.
 */
object WeatherRepository {
    private const val TAG = "Weather"
    private const val PREFS = "drivxfnx-weather"
    private const val REFRESH_MS = 30 * 60_000L
    private const val RETRY_MS = 2 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _weather = MutableStateFlow<Weather?>(null)
    val weather: StateFlow<Weather?> = _weather
    private var loop: Job? = null
    /** False once switched off, so a request still under way then is not saved. */
    private var on = false

    /** Start refreshing (dashboard visible). Shows the cached value at once. */
    fun start(context: Context) {
        val app = context.applicationContext
        synchronized(this) { on = true }
        if (_weather.value == null) _weather.value = loadCached(app)
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (isActive) {
                val cached = _weather.value
                val due = cached == null || System.currentTimeMillis() - cached.fetchedAtMs >= REFRESH_MS
                val ok = if (due) refresh(app) else true
                delay(if (ok) REFRESH_MS else RETRY_MS)
            }
        }
    }

    fun stop() {
        loop?.cancel()
        loop = null
    }

    /** Weather switched off: forget the last forecast and the town it was for. */
    fun clear(context: Context) {
        stop()
        synchronized(this) {
            on = false
            _weather.value = null
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
    }

    private fun refresh(context: Context): Boolean {
        val loc = lastLocation(context)
        if (loc == null) {
            AppLog.i("$TAG: no location yet, weather waits for a GPS or network fix")
            return false
        }
        return try {
            val lat = OpenMeteo.coarse(loc.latitude)
            val lon = OpenMeteo.coarse(loc.longitude)
            val json = get(context, OpenMeteo.url(lat, lon))
            if (!synchronized(this) { on }) return true
            val place = placeName(context, lat, lon) ?: _weather.value?.place
            val w = OpenMeteo.parse(json, place, System.currentTimeMillis())
            synchronized(this) {
                if (!on) return true
                _weather.value = w
                saveCached(context, json, place)
            }
            AppLog.i("$TAG: ${w.tempC}°C code ${w.code}, ${w.hours.size} forecast hours")
            true
        } catch (e: Exception) {
            AppLog.w("$TAG: refresh failed (${e.javaClass.simpleName}: ${e.message}); showing the last weather")
            false
        }
    }

    private fun get(context: Context, address: String): String {
        val url = URL(address)
        val network = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) LyricsNetworks.pick(context)?.first else null
        val conn = LyricsNetworks.open(url, network)
        try {
            if (conn is HttpsURLConnection) ConscryptInitializer.httpsSocketFactory(context)?.let { conn.sslSocketFactory = it }
            conn.connectTimeout = 8_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "Drivxfnx/${BuildConfig.VERSION_NAME}")
            if (conn.responseCode != 200) throw java.io.IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastLocation(context: Context): Location? {
        val fine = ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        return try {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (e: Exception) {
            null
        }
    }

    /** Town name, if this unit has a geocoder (many head units without Google services don't). */
    @Suppress("DEPRECATION")
    private fun placeName(context: Context, lat: Double, lon: Double): String? = try {
        if (!Geocoder.isPresent()) null
        else Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
            ?.firstOrNull()?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
    } catch (e: Exception) {
        null
    }

    private fun saveCached(context: Context, json: String, place: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("json", json).putString("place", place).putLong("at", System.currentTimeMillis()).apply()
    }

    private fun loadCached(context: Context): Weather? = try {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getString("json", null)?.let { OpenMeteo.parse(it, p.getString("place", null), p.getLong("at", 0L)) }
    } catch (e: Exception) {
        null
    }
}
