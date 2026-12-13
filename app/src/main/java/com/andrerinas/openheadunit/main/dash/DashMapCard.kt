package com.andrerinas.openheadunit.main.dash

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.utils.AppLog
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions

/**
 * Drivxfnx: the home's map card (Maps SDK MapView). Dark style in night mode, the my-location dot,
 * the camera following the car (heading up while moving), a Parked / speed chip in the corner.
 * A tap calls [onTap] (open Google Maps, or Android Auto when connected). Create only where
 * [DashMapPolicy] says SPLIT: Android 5+, Play services, Google Maps, an API key.
 */
@SuppressLint("ViewConstructor")
class DashMapCard(
    context: Context,
    private val p: DashTokens.Palette,
    private val m: DashTokens.Metrics,
    private val night: Boolean,
    private val onTap: () -> Unit,
) : FrameLayout(context) {

    private val mapView = MapView(context, GoogleMapOptions().compassEnabled(false).mapToolbarEnabled(false))
    private val chip = TextView(context)
    private var map: GoogleMap? = null
    private var started = false
    private var destroyed = false

    init {
        background = GradientDrawable().apply { cornerRadius = dp(m.radiusCard).toFloat(); setColor(p.heroBase) }
        val r = dp(m.radiusCard).toFloat()
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, r)
        }
        clipToOutline = true

        mapView.onCreate(null)
        addView(mapView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        mapView.getMapAsync { setUp(it) }

        // The map takes no gestures; the whole card is one big button.
        addView(View(context).apply {
            isClickable = true
            contentDescription = context.getString(R.string.dash_open_maps)
            setOnClickListener { onTap() }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        DashStyle.text(chip, DashTokens.Type.captionStrong, 15, p.label)
        chip.background = DashStyle.glass(context, p, 999, strong = true)
        chip.setPadding(dp(14), dp(6), dp(14), dp(6))
        addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END; topMargin = dp(16); rightMargin = dp(16)
        })
        setDrive(DriveRepository.drive.value)
    }

    @SuppressLint("MissingPermission")
    private fun setUp(g: GoogleMap) {
        if (destroyed) return
        map = g
        if (night) {
            try { g.setMapStyle(MapStyleOptions.loadRawResourceStyle(context, R.raw.dash_map_night)) }
            catch (e: Exception) { AppLog.w("DashMap: night style not applied: ${e.message}") }
        }
        g.uiSettings.setAllGesturesEnabled(false)
        g.uiSettings.isMyLocationButtonEnabled = false
        g.uiSettings.isMapToolbarEnabled = false
        g.isBuildingsEnabled = true
        g.setOnMapLoadedCallback {
            DashMapState.markLoaded(context)
            AppLog.i("DashMap: map drawn")
        }
        if (hasLocationPermission()) {
            g.isMyLocationEnabled = true
            @Suppress("DEPRECATION")
            g.setOnMyLocationChangeListener { follow(it) }
        } else {
            AppLog.i("DashMap: no location permission; the map won't show or follow the car")
        }
        g.moveCamera(CameraUpdateFactory.zoomTo(15f))
    }

    /** Camera on the car; heading up while moving, north up when stopped. */
    private fun follow(l: Location) {
        val g = map ?: return
        val moving = l.hasSpeed() && l.speed > 1.5f
        val pos = CameraPosition.Builder()
            .target(LatLng(l.latitude, l.longitude))
            .zoom(if (moving) 16.5f else 15.5f)
            .tilt(if (moving) 45f else 0f)
            .bearing(if (moving && l.hasBearing()) l.bearing else 0f)
            .build()
        g.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 800, null)
    }

    fun setDrive(d: DriveRepository.Drive) {
        chip.text = when {
            d.moving && d.speedKmh != null -> context.getString(R.string.dash_kmh_value, d.speedKmh)
            else -> context.getString(R.string.dash_parked_chip)
        }
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (destroyed || started) return
        started = true
        mapView.onStart()
        mapView.onResume()
    }

    override fun onDetachedFromWindow() {
        if (started && !destroyed) {
            mapView.onPause()
            mapView.onStop()
            started = false
        }
        super.onDetachedFromWindow()
    }

    /** Call when the card is removed for good. */
    fun destroy() {
        if (destroyed) return
        if (started) { mapView.onPause(); mapView.onStop(); started = false }
        destroyed = true
        map = null
        mapView.onDestroy()
    }

    fun onLowMemory() = mapView.onLowMemory()

    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
}

/** Drivxfnx: whether the map has drawn before (its tiles may be cached for offline). */
object DashMapState {
    private const val PREFS = "drivxfnx-dash"
    private const val KEY_LOADED = "map-loaded"

    fun loadedBefore(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_LOADED, false)

    fun markLoaded(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_LOADED, true).apply()
    }
}
