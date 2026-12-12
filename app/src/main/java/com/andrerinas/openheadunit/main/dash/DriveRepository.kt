package com.andrerinas.openheadunit.main.dash

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Speed and this drive's time and distance, from the head unit's own GPS.
 *
 * The trip starts with the first movement after the app starts. Head units usually power off
 * with the ignition, so one app run is one drive.
 */
object DriveRepository {

    data class Drive(
        /** km/h, or null without a recent GPS fix. */
        val speedKmh: Int?,
        val moving: Boolean,
        val tripMs: Long,
        val tripMeters: Double,
    ) {
        val hasFix get() = speedKmh != null
    }

    private const val MOVING_KMH = 3.0
    private const val STALE_MS = 5_000L
    /** Ignore jumps that need more than this (GPS glitches). */
    private const val MAX_KMH = 300.0

    private val mutable = MutableStateFlow(Drive(null, false, 0L, 0.0))
    val drive: StateFlow<Drive> = mutable.asStateFlow()

    private var users = 0
    private var manager: LocationManager? = null
    private var last: Location? = null
    private var lastFixAt = 0L
    private var tripStartAt = 0L
    private var meters = 0.0

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onFix(location)
        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        users++
        if (users > 1) return
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            AppLog.i("Dashboard: no location permission, speed card shows no speed")
            return
        }
        val lm = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        try {
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener, Looper.getMainLooper())
                manager = lm
            }
        } catch (e: Exception) {
            AppLog.w("Dashboard: GPS updates unavailable: ${e.message}")
        }
    }

    fun stop() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        try { manager?.removeUpdates(listener) } catch (_: Exception) {}
        manager = null
    }

    /** Re-check staleness and trip time (call about once a second while shown). */
    fun tick() {
        val now = SystemClock.elapsedRealtime()
        val d = mutable.value
        val stale = now - lastFixAt > STALE_MS
        mutable.value = d.copy(
            speedKmh = if (stale) null else d.speedKmh,
            moving = if (stale) false else d.moving,
            tripMs = if (tripStartAt > 0) now - tripStartAt else 0L,
        )
    }

    private fun onFix(loc: Location) {
        val now = SystemClock.elapsedRealtime()
        val prev = last
        val prevAt = lastFixAt
        var kmh = if (loc.hasSpeed()) loc.speed * 3.6 else -1.0
        if (prev != null && prevAt > 0) {
            val step = prev.distanceTo(loc).toDouble()
            val secs = (now - prevAt) / 1000.0
            if (kmh < 0 && secs > 0) kmh = step / secs * 3.6
            val stepKmh = if (secs > 0) step / secs * 3.6 else 0.0
            if (kmh >= MOVING_KMH && stepKmh < MAX_KMH) {
                if (tripStartAt == 0L) tripStartAt = prevAt
                meters += step
            }
        }
        last = loc
        lastFixAt = now
        val speed = kmh.coerceAtLeast(0.0)
        mutable.value = Drive(
            speedKmh = Math.round(speed).toInt(),
            moving = speed >= MOVING_KMH,
            tripMs = if (tripStartAt > 0) now - tripStartAt else 0L,
            tripMeters = meters,
        )
    }
}
