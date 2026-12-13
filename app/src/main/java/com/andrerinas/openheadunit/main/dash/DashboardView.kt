package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.wifi.WifiManager
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.ConnectionStageTracker
import com.andrerinas.openheadunit.lyrics.LyricsNetworks
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.andrerinas.openheadunit.utils.DeviceStatus
import java.util.Calendar
import java.util.Date

/**
 * Drivxfnx dashboard home ("Option B"): glass rail, clock/weather/status band, Android Auto
 * phone bar and the quick-settings grabber. Built in code so every size comes from [DashTokens].
 *
 * It owns no connection logic: taps go to [Hooks], which HomeFragment wires to its existing
 * handlers. It reads connection state from CommManager/ConnectionStageTracker and weather from
 * [WeatherRepository] while attached.
 */
@SuppressLint("ViewConstructor")
class DashboardView(context: Context, private val night: Boolean, private val hooks: Hooks) : FrameLayout(context) {

    interface Hooks {
        fun onUsb()
        fun onWifi()
        fun onOpenProjection()
        fun onSettings()
        fun onAllApps()
        fun onAddFavorite()
        fun onFavorite(slot: Int)
        /** Edit mode: tap on a favorite (change / remove menu). */
        fun onFavoriteLongPress(slot: Int, anchor: View): Boolean
        fun onFavoriteRemove(slot: Int)
        fun onFavoriteMove(fromSlot: Int, toSlot: Int)
        /** "More settings" in the quick settings sheet: the full projection/audio list. */
        fun onMoreQuickSettings()
        /** "Add map": pick and bind a Google Maps widget for the map card. */
        fun onAddMapWidget()
        /** Long press on the map card: change or remove its widget. */
        fun onMapWidgetMenu(anchor: View)
    }

    companion object {
        private const val TETHER_SETTINGS = "drivxfnx.tether"
        const val MAPS_PACKAGE = "com.google.android.apps.maps"

        /** 0 morning (5–11), 1 afternoon (12–17), 2 evening, from the local hour. */
        fun greetingFor(hour: Int): Int = when (hour) {
            in 5..11 -> 0
            in 12..17 -> 1
            else -> 2
        }
    }

    /** A filled favorite slot for the rail. */
    class RailApp(val slot: Int, val label: String, val icon: Drawable?)


    private val p = DashTokens.palette(night)
    private val m = context.resources.displayMetrics.let { dm ->
        DashTokens.metrics((dm.widthPixels / dm.density).toInt(), (dm.heightPixels / dm.density).toInt())
    }
    private val T = DashTokens.Type

    private val rail = LinearLayout(context)
    private val railApps = LinearLayout(context)
    private val clock = TextView(context)
    private val greeting = TextView(context)
    private val date = TextView(context)
    private val weatherPill = LinearLayout(context)
    private val statusPill = LinearLayout(context)
    private val statusIcons = HashMap<String, ImageView>()
    private val aaBar = LinearLayout(context)
    private val aaTitle = TextView(context)
    private val aaSub = TextView(context)
    private val aaDot = View(context)
    private val aaRight = LinearLayout(context)
    private val band = LinearLayout(context)
    private val forecastViews = ArrayList<View>()
    private var placeView: View? = null

    private val sheet = QuickSheet(context, p, m) { hooks.onMoreQuickSettings() }
    private val editBar = LinearLayout(context)
    private var editing = false
    private var shownApps: List<RailApp> = emptyList()
    private var shownHasFree = false
    private val wiggles = ArrayList<android.animation.ObjectAnimator>()

    private val nowPlaying = NowPlayingCard(context, p, m) { hooks.onOpenProjection() }
    /** Right half of the middle row: the map card, when [DashMapPolicy] allows it. */
    private val mapSlot = FrameLayout(context)
    private var mapCard: DashMapCard? = null
    private val mapAdd = TextView(context)
    private var mapsAppInstalled = false
    private var mapsWidgets = 0
    /** The bound widget that failed to draw this time the home is up; re-picking replaces it. */
    private var brokenMapWidget: Int? = null

    private var scope: CoroutineScope? = null
    private var shownAa: DashAaStatusPolicy.State? = null

    init {
        setBackgroundColor(p.bg)
        val pad = dp(m.pad)
        setPadding(pad, pad, pad, pad)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        buildRail()
        row.addView(rail, LinearLayout.LayoutParams(dp(m.rail), LinearLayout.LayoutParams.MATCH_PARENT))
        val main = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        row.addView(main, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = dp(m.gap) })
        main.addView(buildBand(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(m.band)))
        main.addView(buildMiddle(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(m.gap) })
        main.addView(buildAaBar(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(m.aaBar)).apply { topMargin = dp(m.gap) })
        addView(buildGrabber(), LayoutParams(dp(44), dp(88)).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            leftMargin = dp(m.rail) + dp(4) - dp(44) / 2 + dp(m.grabberW) / 2
        })
        // Quick settings sheet over everything, edge to edge (cancel this view's padding).
        addView(sheet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            leftMargin = -pad; topMargin = -pad; rightMargin = -pad; bottomMargin = -pad
        })
        rail.clipChildren = false
        rail.clipToPadding = false
        railApps.clipChildren = false
        railApps.clipToPadding = false
        tickClock()
        renderAa(DashAaStatusPolicy.State.WAITING)
    }

    /** Back closes the sheet, then edit mode. @return true if it did something. */
    fun onBack(): Boolean = when {
        sheet.isOpen -> { sheet.close(); true }
        editing -> { setEditing(false); true }
        else -> false
    }

    // ---------------------------------------------------------------- rail

    private fun buildRail() {
        rail.orientation = LinearLayout.VERTICAL
        rail.background = DashStyle.glass(context, p, m.radiusCard)
        rail.setPadding(dp(8), dp(12), dp(8), dp(12))
        val logo = ImageView(context).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = context.getString(R.string.app_name)
        }
        rail.addView(logo, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(m.logoH)))
        railApps.orientation = LinearLayout.VERTICAL
        railApps.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (b - t != ob - ot) post { fitRail() } }
        rail.addView(railApps, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Favorites, then Settings, All apps and (if a slot is free) Add. */
    fun setFavorites(apps: List<RailApp>, hasFreeSlot: Boolean) {
        shownApps = apps
        shownHasFree = hasFreeSlot
        wiggles.forEach { it.cancel() }
        wiggles.clear()
        railApps.removeAllViews()
        for (a in apps) {
            val item = railItem(a.label, a.icon, tint = false).apply {
                setOnClickListener { if (editing) hooks.onFavoriteLongPress(a.slot, this) else hooks.onFavorite(a.slot) }
                // Long-press starts edit mode, like a phone home screen.
                setOnLongClickListener { if (!editing) setEditing(true); true }
            }
            val box = FrameLayout(context).apply { clipChildren = false; tag = a.slot }
            box.addView(item, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            if (editing) {
                if (apps.size > 1) dragToReorder(box, item)
                box.addView(FrameLayout(context).apply {
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(DashTokens.hex(0xFF453A)) }
                    elevation = dp(4).toFloat()
                    isClickable = true
                    contentDescription = context.getString(R.string.dash_remove_app, a.label)
                    setOnClickListener { hooks.onFavoriteRemove(a.slot) }
                    addView(ImageView(context).apply { setImageResource(R.drawable.ic_dash_remove) },
                        LayoutParams(dp(18), dp(18)).apply { gravity = Gravity.CENTER })
                }, LayoutParams(dp(26), dp(26)).apply { leftMargin = -dp(6); topMargin = -dp(6) })
                wiggle(box)
            }
            railApps.addView(box, railParams())
        }
        railApps.addView(railItem(context.getString(R.string.dash_settings), icon(R.drawable.ic_sym_tune), tint = true).apply {
            setOnClickListener { hooks.onSettings() }
        }, railParams())
        railApps.addView(railItem(context.getString(R.string.dash_all_apps), icon(R.drawable.ic_dash_apps), tint = true).apply {
            setOnClickListener { hooks.onAllApps() }
        }, railParams())
        if (hasFreeSlot) {
            railApps.addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            railApps.addView(railItem(context.getString(R.string.dash_add), icon(R.drawable.ic_dash_add), tint = true).apply {
                background = dashed(if (editing) p.accent else p.label3)
                setOnClickListener { hooks.onAddFavorite() }
            }, railParams())
        }
        post { fitRail() }
    }

    /**
     * Short screens: rail buttons shrink so Add stays on screen, and lose their labels when even
     * that is too tight.
     */
    private fun fitRail() {
        val h = railApps.height
        if (h <= 0) return
        val items = (0 until railApps.childCount).map { railApps.getChildAt(it) }
            .filter { (it.layoutParams as LinearLayout.LayoutParams).weight == 0f }
        if (items.isEmpty()) return
        val gap = dp(m.railGap)
        val per = minOf(dp(m.railButton), (h - gap * items.size) / items.size)
        val withLabel = per >= dp(56)
        for (v in items) {
            val lp = v.layoutParams as LinearLayout.LayoutParams
            if (lp.height != per) { lp.height = per; v.layoutParams = lp }
            labelOf(v)?.visibility = if (withLabel) VISIBLE else GONE
        }
    }

    private fun labelOf(v: View): View? = when (v) {
        is FrameLayout -> v.getChildAt(0)?.let(::labelOf)
        is LinearLayout -> (0 until v.childCount).map { v.getChildAt(it) }.firstOrNull { it is TextView }
        else -> null
    }

    private fun railParams() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(m.railButton)).apply { topMargin = dp(m.railGap) }

    private fun railItem(label: String, icon: Drawable?, tint: Boolean): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        background = ripple()
        val iv = ImageView(context).apply {
            setImageDrawable(icon?.let { if (tint) DashStyle.tint(it, p.label2) else it })
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        addView(iv, LinearLayout.LayoutParams(dp(m.icon), dp(m.icon)))
        val tv = TextView(context).apply {
            text = label
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        DashStyle.text(tv, T.railLabel, m.railLabel, p.label2)
        addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        contentDescription = label
    }

    private fun buildGrabber(): View = FrameLayout(context).apply {
        contentDescription = context.getString(R.string.dash_open_quick_settings)
        isClickable = true
        setOnClickListener { sheet.open() }
        addView(View(context).apply {
            background = DashStyle.pill(context, p.label3)
        }, LayoutParams(dp(m.grabberW), dp(m.grabberH)).apply { gravity = Gravity.CENTER })
    }

    // ---------------------------------------------------------------- top band

    /**
     * Narrow screens (or a phone-density emulator) can't fit everything in the band; drop the
     * forecast hours, then the place name, then the status pill, rather than clip off-screen.
     */
    private fun fitBand() {
        val avail = band.width - band.paddingLeft - band.paddingRight
        if (avail <= 0) return
        val drops = listOf<() -> Unit>(
            { forecastViews.forEach { it.visibility = GONE } },
            { placeView?.visibility = GONE },
            { statusPill.visibility = GONE },
        )
        forecastViews.forEach { it.visibility = VISIBLE }
        placeView?.visibility = VISIBLE
        statusPill.visibility = if (editing) GONE else VISIBLE
        for (drop in drops) {
            if (bandNeeds() <= avail) return
            drop()
        }
    }

    private fun bandNeeds(): Int {
        var sum = 0
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        val h = MeasureSpec.makeMeasureSpec(band.height, MeasureSpec.AT_MOST)
        for (i in 0 until band.childCount) {
            val c = band.getChildAt(i)
            if (c.visibility == GONE) continue
            val lp = c.layoutParams as LinearLayout.LayoutParams
            if (lp.weight > 0f) continue
            c.measure(unspecified, h)
            sum += c.measuredWidth + lp.leftMargin + lp.rightMargin
        }
        return sum
    }

    private fun buildBand(): View = band.apply {
        orientation = LinearLayout.HORIZONTAL
        addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ -> if (r - l != or - ol) post { fitBand() } }
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, 0, 0)
        DashStyle.text(clock, T.clock, m.clock, p.label)
        addView(clock)
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        DashStyle.text(greeting, T.greeting, m.greet, p.label)
        DashStyle.text(date, T.date, m.date, p.label2)
        col.addView(greeting); col.addView(date)
        addView(col, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(m.clockGap) })
        addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        weatherPill.orientation = LinearLayout.HORIZONTAL
        weatherPill.gravity = Gravity.CENTER_VERTICAL
        weatherPill.background = DashStyle.glass(context, p, 999)
        weatherPill.setPadding(dp(m.pillPad), 0, dp(m.pillPad), 0)
        weatherPill.visibility = GONE
        addView(weatherPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(m.pillH)))
        statusPill.orientation = LinearLayout.HORIZONTAL
        statusPill.gravity = Gravity.CENTER_VERTICAL
        statusPill.background = DashStyle.glass(context, p, 999)
        statusPill.setPadding(dp(m.pillPad), 0, dp(m.pillPad), 0)
        // Tap anywhere: quick settings. Long-press an icon: that Android settings page.
        val target = DashStatusPolicy.touchTargetPx(resources.displayMetrics.density)
        for ((key, action) in listOf(
            "wifi" to android.provider.Settings.ACTION_WIFI_SETTINGS,
            "bt" to android.provider.Settings.ACTION_BLUETOOTH_SETTINGS,
            "net" to TETHER_SETTINGS,
            "loc" to android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS,
        )) {
            val iv = ImageView(context)
            statusIcons[key] = iv
            val cell = FrameLayout(context).apply {
                isClickable = true
                isLongClickable = true
                foreground = rippleOrNull()
                minimumWidth = target
                minimumHeight = target
                setOnClickListener { sheet.open() }
                setOnLongClickListener { openSettingsPage(action); true }
                addView(iv, LayoutParams(dp(m.statusIcon), dp(m.statusIcon)).apply { gravity = Gravity.CENTER })
            }
            statusPill.addView(cell, LinearLayout.LayoutParams(target, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        statusPill.setPadding(dp(m.pillPad / 2), 0, dp(m.pillPad / 2), 0)
        addView(statusPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(m.pillH)).apply { leftMargin = dp(16) })
        addView(buildEditBar(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(m.pillH)).apply { leftMargin = dp(16) })
    }

    private fun tickClock() {
        val now = Date()
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        clock.text = DateFormat.format(pattern, now)
        val h = Calendar.getInstance(java.util.TimeZone.getDefault()).get(Calendar.HOUR_OF_DAY)
        greeting.setText(when (greetingFor(h)) {
            0 -> R.string.dash_good_morning
            1 -> R.string.dash_good_afternoon
            else -> R.string.dash_good_evening
        })
        date.text = DateFormat.format("EEEE, d MMMM", now)
    }

    private fun setWeather(w: Weather?) {
        weatherPill.removeAllViews()
        if (w == null) { weatherPill.visibility = GONE; return }
        weatherPill.visibility = VISIBLE
        weatherPill.addView(ImageView(context).apply {
            setImageDrawable(tinted(OpenMeteo.icon(w.code, w.isDay), OpenMeteo.iconTint(w.code, p)))
        }, LinearLayout.LayoutParams(dp(m.weatherIcon), dp(m.weatherIcon)))
        val now = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        now.addView(TextView(context).also { DashStyle.text(it, T.temp, m.temp, p.label); it.text = "${w.tempC}°" })
        placeView = null
        forecastViews.clear()
        w.place?.let { place -> now.addView(TextView(context).also { DashStyle.text(it, T.caption, m.caption, p.label2); it.text = place; placeView = it }) }
        weatherPill.addView(now, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        if (w.hours.isEmpty()) { post { fitBand() }; return }
        weatherPill.addView(View(context).apply { setBackgroundColor(p.separator); forecastViews += this },
            LinearLayout.LayoutParams(dp(1), dp(m.pillH - 24)).apply { leftMargin = dp(m.pillPad); rightMargin = dp(m.pillPad - 12) })
        for (h in w.hours) {
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            col.addView(TextView(context).also { DashStyle.text(it, T.caption, m.caption, p.label2); it.text = h.label })
            col.addView(ImageView(context).apply {
                setImageDrawable(tinted(OpenMeteo.icon(h.code, h.isDay), OpenMeteo.iconTint(h.code, p)))
            }, LinearLayout.LayoutParams(dp(if (m === DashTokens.Regular) 22 else 18), dp(if (m === DashTokens.Regular) 22 else 18)))
            col.addView(TextView(context).also { DashStyle.text(it, T.forecastValue, m.forecastValue, p.label); it.text = "${h.tempC}°" })
            forecastViews += col
            weatherPill.addView(col, LinearLayout.LayoutParams(dp(if (m === DashTokens.Regular) 44 else 38), LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        }
        post { fitBand() }
    }

    /** Radio states for the status pill and the Android Auto bar, read off the main thread. */
    private class Radios(val wifiOn: Boolean, val btOn: Boolean, val netOn: Boolean, val locOn: Boolean, val wifiJoined: Boolean)

    private fun readRadios(): Radios = Radios(
        wifiOn = DeviceStatus.wifiEnabled(context),
        btOn = DeviceStatus.bluetoothEnabled() == true,
        netOn = try { LyricsNetworks.pick(context) != null } catch (e: Exception) { false },
        locOn = try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
            lm?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) == true
        } catch (e: Exception) { false },
        wifiJoined = DeviceStatus.wifiJoined(context),
    )

    private fun refreshStatus(r: Radios, paused: Boolean) {
        fun show(key: String, look: DashStatusPolicy.Look, onRes: Int, offRes: Int, joinedRes: Int = onRes) {
            val (res, color) = when (look) {
                DashStatusPolicy.Look.OFF -> offRes to p.label3
                DashStatusPolicy.Look.ON -> onRes to p.label2
                DashStatusPolicy.Look.JOINED -> joinedRes to p.label
                DashStatusPolicy.Look.PAUSED -> onRes to p.accent
            }
            statusIcons[key]?.setImageDrawable(tinted(res, color))
        }
        show("wifi", DashStatusPolicy.wifi(r.wifiOn, r.wifiJoined, paused), R.drawable.ic_sym_wifi, R.drawable.ic_dash_wifi_off, R.drawable.ic_sym_wifi_fill)
        show("bt", DashStatusPolicy.onOff(r.btOn), R.drawable.ic_dash_bluetooth, R.drawable.ic_dash_bluetooth_disabled)
        show("net", DashStatusPolicy.onOff(r.netOn), R.drawable.ic_dash_sensors, R.drawable.ic_dash_sensors)
        show("loc", DashStatusPolicy.onOff(r.locOn), R.drawable.ic_dash_near_me_fill, R.drawable.ic_dash_location_off)
        statusPill.contentDescription = context.getString(R.string.dash_qs_title)
    }

    /** Hotspot & tethering page: not a public action, so the classic component, else wireless settings. */
    private fun openSettingsPage(action: String) {
        if (action != TETHER_SETTINGS) { DeviceStatus.openSettings(context, action); return }
        val tether = android.content.Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(tether) } catch (e: Exception) {
            DeviceStatus.openSettings(context, android.provider.Settings.ACTION_WIRELESS_SETTINGS)
        }
    }

    private fun rippleOrNull(): android.graphics.drawable.Drawable? {
        val tv = android.util.TypedValue()
        if (!context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) return null
        return ContextCompat.getDrawable(context, tv.resourceId)
    }

    // ---------------------------------------------------------------- middle

    private fun buildMiddle(): View = FrameLayout(context).apply {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(nowPlaying, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        mapSlot.visibility = GONE
        row.addView(mapSlot, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = dp(m.gap) })
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        DashStyle.text(mapAdd, T.captionStrong, 15, p.label)
        mapAdd.setText(R.string.dash_add_map)
        mapAdd.background = DashStyle.glass(context, p, 999)
        mapAdd.setPadding(dp(16), dp(10), dp(16), dp(10))
        mapAdd.isClickable = true
        mapAdd.setOnClickListener { hooks.onAddMapWidget() }
        mapAdd.visibility = GONE
        addView(mapAdd, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.TOP or Gravity.END; topMargin = dp(16); rightMargin = dp(16)
        })
    }

    /** Re-reads what the map card needs that can change only when apps change. */
    private fun checkMapApps() {
        mapsAppInstalled = try {
            context.packageManager.getPackageInfo(MAPS_PACKAGE, 0); true
        } catch (e: Exception) { false }
        mapsWidgets = com.andrerinas.openheadunit.main.HomeWidgets.providers(context)
            .count { it.info.provider.packageName == MAPS_PACKAGE }
        AppLog.i("Dashboard: map card - Google Maps ${if (mapsAppInstalled) "installed" else "not installed"}, " +
            "$mapsWidgets Maps widget(s), bound widget ${App.provide(context).settings.dashMapWidgetId}")
    }

    /** The bound Google Maps widget, if it still exists. */
    private fun boundMapWidget(): Int? {
        val settings = App.provide(context).settings
        val id = settings.dashMapWidgetId
        if (id < 0) return null
        val alive = com.andrerinas.openheadunit.main.HomeWidgets.isAlive(context, id)
        if (DashMapPolicy.isStale(id, alive)) {
            // Google Maps (or its widget) is gone: free the id so it doesn't stay allocated.
            com.andrerinas.openheadunit.main.HomeWidgets.forget(context, id)
            settings.dashMapWidgetId = -1
            AppLog.i("Dashboard: Google Maps widget $id is gone; released it")
            return null
        }
        return id
    }

    /** Split or full-width middle row, from [DashMapPolicy]; call after the widget changes. */
    fun reloadMap() {
        val bound = boundMapWidget()
        val supported = com.andrerinas.openheadunit.main.HomeWidgets.supported()
        val working = bound != null && bound != brokenMapWidget
        val split = DashMapPolicy.layout(supported, mapsAppInstalled, working) == DashMapPolicy.Layout.SPLIT
        if (split && mapCard?.appWidgetId != bound) {
            mapSlot.removeAllViews()
            mapCard = null
            // The system theme, as stock launchers use: Google Maps' widget reads theme attributes
            // that this app's own theme defines differently, and its text then fails to inflate.
            val systemTheme = if (android.os.Build.VERSION.SDK_INT >= 29) android.R.style.Theme_DeviceDefault_DayNight
                else android.R.style.Theme_DeviceDefault
            val view = com.andrerinas.openheadunit.main.HomeWidgets.view(context, bound!!, systemTheme)
            if (view == null) {
                // Could not be created at all: full-width song card, and "Add map" to pick again.
                AppLog.w("Dashboard: Google Maps widget $bound could not be created; song card takes the full row")
                brokenMapWidget = bound
                post { reloadMap() }
                return
            }
            run {
                (view as? com.andrerinas.openheadunit.main.HomeWidgetHostView)?.onDrawError = {
                    if (brokenMapWidget != bound) {
                        AppLog.w("Dashboard: Google Maps widget $bound failed to draw; song card takes the full row")
                        brokenMapWidget = bound
                        post { reloadMap() }
                    }
                }
                val card = DashMapCard(context, p, m, bound, view) { mapCard?.let { hooks.onMapWidgetMenu(it) } }
                mapSlot.addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                mapCard = card
                AppLog.i("Dashboard: middle row split - now playing + Google Maps widget $bound")
            }
        } else if (!split && mapCard != null) {
            mapSlot.removeAllViews()
            mapCard = null
            AppLog.i("Dashboard: middle row full width")
        }
        mapSlot.visibility = if (mapCard != null) VISIBLE else GONE
        mapAdd.visibility = if (DashMapPolicy.offerAdd(supported, mapsAppInstalled, mapsWidgets, working)) VISIBLE else GONE
    }

    /** Apps installed or removed: Google Maps or its widgets may have come or gone. */
    private val packageReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: android.content.Intent?) {
            checkMapApps()
            reloadMap()
        }
    }

    // ---------------------------------------------------------------- phone bar

    private fun buildAaBar(): View {
        aaBar.orientation = LinearLayout.HORIZONTAL
        aaBar.gravity = Gravity.CENTER_VERTICAL
        aaBar.background = DashStyle.glass(context, p, 999)
        aaBar.setPadding(dp(16), 0, dp(16), 0)
        aaBar.isClickable = true
        aaBar.setOnClickListener {
            when (shownAa) {
                DashAaStatusPolicy.State.CONNECTED -> hooks.onOpenProjection()
                DashAaStatusPolicy.State.WAITING, DashAaStatusPolicy.State.WAIT_HOTSPOT,
                DashAaStatusPolicy.State.START_SERVER -> hooks.onWifi()
                DashAaStatusPolicy.State.PAUSED -> WirelessPause.set(context, false)
                else -> Unit
            }
        }
        val icoBox = FrameLayout(context)
        icoBox.addView(ImageView(context).apply {
            setImageDrawable(tinted(R.drawable.ic_dash_smartphone, p.label))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.buttonBg); setStroke(dp(1), p.buttonBorder) }
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }, LayoutParams(dp(m.aaIcon), dp(m.aaIcon)))
        aaDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.green); setStroke(dp(2), p.ring) }
        icoBox.addView(aaDot, LayoutParams(dp(14), dp(14)).apply { gravity = Gravity.BOTTOM or Gravity.END })
        aaBar.addView(icoBox, LinearLayout.LayoutParams(dp(m.aaIcon), dp(m.aaIcon)))
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        DashStyle.text(aaTitle, T.aaTitle, m.aaTitle, p.label)
        DashStyle.text(aaSub, T.date, m.date, p.label2)
        aaSub.maxLines = 1
        aaSub.ellipsize = TextUtils.TruncateAt.END
        text.addView(aaTitle); text.addView(aaSub)
        aaBar.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16) })
        aaRight.orientation = LinearLayout.HORIZONTAL
        aaRight.gravity = Gravity.CENTER_VERTICAL
        aaBar.addView(aaRight, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        return aaBar
    }

    private fun renderAa(state: DashAaStatusPolicy.State) {
        if (state == shownAa) return
        shownAa = state
        aaRight.removeAllViews()
        aaDot.visibility = if (state == DashAaStatusPolicy.State.CONNECTED) VISIBLE else GONE
        when (state) {
            DashAaStatusPolicy.State.WAITING -> {
                aaTitle.setText(R.string.dash_aa_waiting); aaSub.setText(R.string.dash_aa_waiting_sub)
                aaRight.addView(chip(R.string.dash_usb, R.drawable.ic_sym_usb) { hooks.onUsb() })
                aaRight.addView(chip(R.string.dash_wireless, R.drawable.ic_sym_wifi) { hooks.onWifi() },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)).apply { leftMargin = dp(8) })
            }
            DashAaStatusPolicy.State.WAIT_HOTSPOT -> {
                aaTitle.setText(R.string.dash_aa_wait_hotspot); aaSub.setText(R.string.dash_aa_wait_hotspot_sub)
                aaRight.addView(chip(R.string.dash_qs_wifi, R.drawable.ic_sym_wifi) { LyricsNetworks.openWifiSettings(context) })
            }
            DashAaStatusPolicy.State.START_SERVER -> {
                aaTitle.setText(R.string.dash_aa_start_server); aaSub.setText(R.string.dash_aa_start_server_sub)
                aaRight.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    isIndeterminate = true
                }, LinearLayout.LayoutParams(dp(120), dp(6)))
            }
            DashAaStatusPolicy.State.PAUSED -> {
                aaTitle.setText(R.string.dash_aa_paused); aaSub.setText(R.string.dash_aa_paused_sub)
                aaRight.addView(chip(R.string.dash_aa_resume, R.drawable.ic_dash_play_arrow_fill) { WirelessPause.set(context, false) })
            }
            DashAaStatusPolicy.State.CONNECTING -> {
                aaTitle.setText(R.string.dash_aa_connecting); aaSub.setText(R.string.dash_aa_connecting_sub)
                aaRight.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    isIndeterminate = true
                }, LinearLayout.LayoutParams(dp(200), dp(6)))
            }
            DashAaStatusPolicy.State.CONNECTED -> {
                aaTitle.setText(R.string.dash_aa_connected); aaSub.setText(R.string.dash_aa_connected_sub)
                aaRight.addView(FrameLayout(context).apply {
                    background = DashStyle.pill(context, p.accent)
                    isClickable = true
                    setOnClickListener { hooks.onOpenProjection() }
                    addView(ImageView(context).apply { setImageDrawable(tinted(R.drawable.ic_sym_chevron_right, DashTokens.hex(0x000000))) },
                        LayoutParams(dp(28), dp(28)).apply { gravity = Gravity.CENTER })
                }, LinearLayout.LayoutParams(dp(80), dp(54)))
            }
        }
    }

    private fun chip(label: Int, iconRes: Int, onClick: () -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = DashStyle.pill(context, 0, p.label3)
        setPadding(dp(16), 0, dp(18), 0)
        isClickable = true
        setOnClickListener { onClick() }
        addView(ImageView(context).apply { setImageDrawable(tinted(iconRes, p.label2)) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        addView(TextView(context).also { DashStyle.text(it, T.captionStrong, 17, p.label2); it.setText(label) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        minimumHeight = dp(48)
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        ContextCompat.registerReceiver(context, timeReceiver, android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_TIMEZONE_CHANGED)
            addAction(android.content.Intent.ACTION_TIME_CHANGED)
            addAction(android.content.Intent.ACTION_TIME_TICK)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        tickClock()
        WeatherRepository.start(context)
        NowPlayingRepository.init(context)
        DriveRepository.start(context)
        val comm = App.provide(context).commManager
        s.launch { WeatherRepository.weather.collect { setWeather(it) } }
        s.launch { NowPlayingRepository.song.collect { nowPlaying.setSong(it, comm.isConnected) } }
        s.launch { DriveRepository.drive.collect { mapCard?.setDrive(it) } }
        ContextCompat.registerReceiver(context, packageReceiver, android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_PACKAGE_ADDED)
            addAction(android.content.Intent.ACTION_PACKAGE_REMOVED)
            addAction(android.content.Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        checkMapApps()
        reloadMap()
        s.launch {
            while (isActive) {
                nowPlaying.tick()
                delay(100)
            }
        }
        s.launch {
            while (isActive) {
                val radios = withContext(Dispatchers.IO) { readRadios() }
                val wasConnected = shownAa == DashAaStatusPolicy.State.CONNECTED
                val settings = App.provide(context).settings
                val showsWifi = settings.showsWifi()
                renderAa(DashAaStatusPolicy.state(
                    connected = comm.isConnected,
                    paused = showsWifi && settings.wirelessPaused,
                    phoneHotspotServer = DashAaStatusPolicy.phoneHotspotServer(showsWifi, settings.wifiConnectionMode, settings.headunitServerNetwork),
                    wifiJoined = radios.wifiJoined,
                    stage = ConnectionStageTracker.stage.value,
                ))
                if (wasConnected != (shownAa == DashAaStatusPolicy.State.CONNECTED)) nowPlaying.setSong(NowPlayingRepository.song.value, comm.isConnected)
                DriveRepository.tick()
                tickClock()
                refreshStatus(radios, showsWifi && settings.wirelessPaused)
                delay(1_000)
            }
        }
    }

    /** The head unit's clock or time zone changed: follow it now, not at the next tick. */
    private val timeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: android.content.Intent?) {
            if (intent?.action == android.content.Intent.ACTION_TIMEZONE_CHANGED) {
                // Make sure this process reads the new zone (the framework normally resets it too).
                java.util.TimeZone.setDefault(null)
                AppLog.i("Dashboard: time zone is now ${java.util.TimeZone.getDefault().id}")
            }
            tickClock()
        }
    }

    override fun onDetachedFromWindow() {
        try { context.unregisterReceiver(timeReceiver) } catch (e: Exception) { }
        try { context.unregisterReceiver(packageReceiver) } catch (e: Exception) { }
        mapSlot.removeAllViews()
        mapCard = null
        scope?.cancel()
        scope = null
        WeatherRepository.stop()
        DriveRepository.stop()
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------- helpers

    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
    private fun icon(res: Int): Drawable? = ContextCompat.getDrawable(context, res)?.mutate()
    private fun tinted(res: Int, color: Int) = DashStyle.tinted(context, res, color)
    private fun ripple(): Drawable = GradientDrawable().apply { cornerRadius = dp(m.radiusWidget).toFloat(); setColor(0) }
    private fun dashed(color: Int): Drawable = GradientDrawable().apply {
        cornerRadius = dp(m.radiusWidget).toFloat()
        setColor(0)
        setStroke(dp(1), color, dp(4).toFloat(), dp(4).toFloat())
    }

    // ---------------------------------------------------------------- edit mode

    private fun setEditing(on: Boolean) {
        if (editing == on) return
        editing = on
        AppLog.i("Dashboard: edit mode ${if (on) "on" else "off"}")
        editBar.visibility = if (on) VISIBLE else GONE
        statusPill.visibility = if (on) GONE else VISIBLE
        setFavorites(shownApps, shownHasFree)
        post { fitBand() }
    }

    private fun buildEditBar(): View = editBar.apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = DashStyle.glass(context, p, 999)
        setPadding(dp(24), 0, dp(6), 0)
        visibility = GONE
        addView(TextView(context).also { DashStyle.text(it, T.captionStrong, 17, p.label); it.setText(R.string.dash_drag_to_reorder) })
        addView(TextView(context).apply {
            DashStyle.text(this, T.captionStrong, 17, DashTokens.hex(0x000000))
            setText(R.string.dash_done)
            gravity = Gravity.CENTER
            background = DashStyle.pill(context, p.accent)
            setPadding(dp(24), 0, dp(24), 0)
            minWidth = dp(96)
            isClickable = true
            setOnClickListener { setEditing(false) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(if (m === DashTokens.Regular) 48 else 44)).apply { leftMargin = dp(16) })
    }

    /** Gentle rotation back and forth, like iOS edit mode. */
    private fun wiggle(v: View) {
        val a = android.animation.ObjectAnimator.ofFloat(v, View.ROTATION, -0.7f * 2, 0.7f * 2).apply {
            duration = 900
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            startDelay = (wiggles.size * 120L)
        }
        wiggles += a
        a.start()
    }

    /** In edit mode a favorite follows the finger up/down; on release it lands at the nearest favorite's slot. */
    @SuppressLint("ClickableViewAccessibility")
    private fun dragToReorder(box: FrameLayout, item: View) {
        val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
        var downY = 0f
        var dragging = false
        item.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downY = e.rawY; dragging = false; false }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (!dragging && Math.abs(dy) > slop) {
                        dragging = true
                        item.cancelLongPress()
                        box.parent.requestDisallowInterceptTouchEvent(true)
                        box.elevation = dp(8).toFloat()
                        box.scaleX = 1.06f; box.scaleY = 1.06f
                        // Cancel the press so lifting the finger is not a tap.
                        item.onTouchEvent(android.view.MotionEvent.obtain(e).also { it.action = android.view.MotionEvent.ACTION_CANCEL })
                    }
                    if (dragging) box.translationY = dy
                    dragging
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) return@setOnTouchListener false
                    dragging = false
                    val center = box.top + box.translationY + box.height / 2f
                    val boxes = (0 until railApps.childCount).map { railApps.getChildAt(it) }.filter { it.tag is Int }
                    val target = boxes.minByOrNull { Math.abs(it.top + it.height / 2f - center) }
                    box.translationY = 0f; box.elevation = 0f; box.scaleX = 1f; box.scaleY = 1f
                    val from = box.tag as Int
                    val to = target?.tag as? Int
                    if (to != null && to != from) hooks.onFavoriteMove(from, to)
                    true
                }
                else -> false
            }
        }
    }
}
