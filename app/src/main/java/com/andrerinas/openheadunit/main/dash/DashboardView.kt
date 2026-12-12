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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
        fun onFavoriteLongPress(slot: Int, anchor: View): Boolean
        fun onQuickSettings()
    }

    /** A filled favorite slot for the rail. */
    class RailApp(val slot: Int, val label: String, val icon: Drawable?)

    private enum class Aa { WAITING, CONNECTING, CONNECTED }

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

    private val nowPlaying = NowPlayingCard(context, p, m) { hooks.onOpenProjection() }
    private val side = SideColumn(context, p, m) { hooks.onOpenProjection() }

    private var scope: CoroutineScope? = null
    private var shownAa: Aa? = null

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
        tickClock()
        refreshStatus()
        renderAa(Aa.WAITING)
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
        rail.addView(railApps, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /** Favorites, then Settings, All apps and (if a slot is free) Add. */
    fun setFavorites(apps: List<RailApp>, hasFreeSlot: Boolean) {
        railApps.removeAllViews()
        for (a in apps) {
            railApps.addView(railItem(a.label, a.icon, tint = false).apply {
                setOnClickListener { hooks.onFavorite(a.slot) }
                setOnLongClickListener { hooks.onFavoriteLongPress(a.slot, it) }
            }, railParams())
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
                background = dashed()
                setOnClickListener { hooks.onAddFavorite() }
            }, railParams())
        }
    }

    private fun railParams() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(m.railButton)).apply { topMargin = dp(m.railGap) }

    private fun railItem(label: String, icon: Drawable?, tint: Boolean): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        background = ripple()
        val iv = ImageView(context).apply {
            setImageDrawable(icon?.let { if (tint) tinted(it, p.label2) else it })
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
        setOnClickListener { hooks.onQuickSettings() }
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
        statusPill.visibility = VISIBLE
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
        for ((key, res) in listOf("wifi" to R.drawable.ic_sym_wifi, "bt" to R.drawable.ic_dash_bluetooth,
                "net" to R.drawable.ic_dash_sensors, "loc" to R.drawable.ic_dash_near_me_fill)) {
            val iv = ImageView(context)
            statusIcons[key] = iv
            statusPill.addView(iv, LinearLayout.LayoutParams(dp(m.statusIcon), dp(m.statusIcon)).apply {
                if (statusPill.childCount > 0) leftMargin = dp(16)
            })
            iv.setImageDrawable(icon(res))
        }
        addView(statusPill, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(m.pillH)).apply { leftMargin = dp(16) })
    }

    private fun tickClock() {
        val now = Date()
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        clock.text = DateFormat.format(pattern, now)
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        greeting.setText(when (h) {
            in 5..11 -> R.string.dash_good_morning
            in 12..17 -> R.string.dash_good_afternoon
            else -> R.string.dash_good_evening
        })
        date.text = DateFormat.format("EEEE, d MMMM", now)
    }

    private fun setWeather(w: Weather?) {
        weatherPill.removeAllViews()
        if (w == null) { weatherPill.visibility = GONE; return }
        weatherPill.visibility = VISIBLE
        weatherPill.addView(ImageView(context).apply {
            setImageDrawable(tinted(icon(OpenMeteo.icon(w.code, w.isDay)), OpenMeteo.iconTint(w.code, p)))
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
                setImageDrawable(tinted(icon(OpenMeteo.icon(h.code, h.isDay)), OpenMeteo.iconTint(h.code, p)))
            }, LinearLayout.LayoutParams(dp(if (m === DashTokens.Regular) 22 else 18), dp(if (m === DashTokens.Regular) 22 else 18)))
            col.addView(TextView(context).also { DashStyle.text(it, T.forecastValue, m.forecastValue, p.label); it.text = "${h.tempC}°" })
            forecastViews += col
            weatherPill.addView(col, LinearLayout.LayoutParams(dp(if (m === DashTokens.Regular) 44 else 38), LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        }
        post { fitBand() }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun refreshStatus() {
        val wifiOn = try { (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true } catch (e: Exception) { false }
        val btOn = try { BluetoothAdapter.getDefaultAdapter()?.isEnabled == true } catch (e: Exception) { false }
        val netOn = try { LyricsNetworks.pick(context) != null } catch (e: Exception) { false }
        val locOn = try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
            lm?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) == true
        } catch (e: Exception) { false }
        statusIcons["wifi"]?.setImageDrawable(tinted(icon(if (wifiOn) R.drawable.ic_sym_wifi else R.drawable.ic_dash_wifi_off), if (wifiOn) p.label else p.label3))
        statusIcons["bt"]?.setImageDrawable(tinted(icon(if (btOn) R.drawable.ic_dash_bluetooth else R.drawable.ic_dash_bluetooth_disabled), if (btOn) p.label else p.label3))
        statusIcons["net"]?.setImageDrawable(tinted(icon(R.drawable.ic_dash_sensors), if (netOn) p.label else p.label3))
        statusIcons["loc"]?.setImageDrawable(tinted(icon(if (locOn) R.drawable.ic_dash_near_me_fill else R.drawable.ic_dash_location_off), if (locOn) p.label else p.label3))
    }

    // ---------------------------------------------------------------- middle

    private fun buildMiddle(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(nowPlaying, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        addView(side, LinearLayout.LayoutParams(dp(m.side), LinearLayout.LayoutParams.MATCH_PARENT).apply { leftMargin = dp(m.gap) })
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
                Aa.CONNECTED -> hooks.onOpenProjection()
                Aa.WAITING -> hooks.onWifi()
                else -> Unit
            }
        }
        val icoBox = FrameLayout(context)
        icoBox.addView(ImageView(context).apply {
            setImageDrawable(tinted(icon(R.drawable.ic_dash_smartphone), p.label))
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

    private fun renderAa(state: Aa) {
        if (state == shownAa) return
        shownAa = state
        aaRight.removeAllViews()
        aaDot.visibility = if (state == Aa.CONNECTED) VISIBLE else GONE
        when (state) {
            Aa.WAITING -> {
                aaTitle.setText(R.string.dash_aa_waiting); aaSub.setText(R.string.dash_aa_waiting_sub)
                aaRight.addView(chip(R.string.dash_usb, R.drawable.ic_sym_usb) { hooks.onUsb() })
                aaRight.addView(chip(R.string.dash_wireless, R.drawable.ic_sym_wifi) { hooks.onWifi() },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(48)).apply { leftMargin = dp(8) })
            }
            Aa.CONNECTING -> {
                aaTitle.setText(R.string.dash_aa_connecting); aaSub.setText(R.string.dash_aa_connecting_sub)
                aaRight.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    isIndeterminate = true
                }, LinearLayout.LayoutParams(dp(200), dp(6)))
            }
            Aa.CONNECTED -> {
                aaTitle.setText(R.string.dash_aa_connected); aaSub.setText(R.string.dash_aa_connected_sub)
                aaRight.addView(FrameLayout(context).apply {
                    background = DashStyle.pill(context, p.accent)
                    isClickable = true
                    setOnClickListener { hooks.onOpenProjection() }
                    addView(ImageView(context).apply { setImageDrawable(tinted(icon(R.drawable.ic_sym_chevron_right), DashTokens.hex(0x000000))) },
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
        addView(ImageView(context).apply { setImageDrawable(tinted(icon(iconRes), p.label2)) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        addView(TextView(context).also { DashStyle.text(it, T.captionStrong, 17, p.label2); it.setText(label) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        minimumHeight = dp(48)
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        WeatherRepository.start(context)
        NowPlayingRepository.init(context)
        DriveRepository.start(context)
        val comm = App.provide(context).commManager
        s.launch { WeatherRepository.weather.collect { setWeather(it) } }
        s.launch { NowPlayingRepository.song.collect { nowPlaying.setSong(it, comm.isConnected) } }
        s.launch { DashNavigation.nav.collect { side.setNav(it) } }
        s.launch { DriveRepository.drive.collect { side.setDrive(it) } }
        s.launch {
            while (isActive) {
                nowPlaying.tick()
                delay(250)
            }
        }
        s.launch {
            while (isActive) {
                val wasConnected = shownAa == Aa.CONNECTED
                renderAa(when {
                    comm.isConnected -> Aa.CONNECTED
                    ConnectionStageTracker.stage.value != null -> Aa.CONNECTING
                    else -> Aa.WAITING
                })
                if (wasConnected != (shownAa == Aa.CONNECTED)) nowPlaying.setSong(NowPlayingRepository.song.value, comm.isConnected)
                DriveRepository.tick()
                tickClock()
                refreshStatus()
                delay(1_000)
            }
        }
    }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        scope = null
        WeatherRepository.stop()
        DriveRepository.stop()
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------- helpers

    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
    private fun icon(res: Int): Drawable? = ContextCompat.getDrawable(context, res)?.mutate()
    private fun tinted(d: Drawable?, color: Int): Drawable? = d?.let { DrawableCompat.wrap(it).mutate().also { w -> DrawableCompat.setTint(w, color) } }
    private fun ripple(): Drawable = GradientDrawable().apply { cornerRadius = dp(m.radiusWidget).toFloat(); setColor(0) }
    private fun dashed(): Drawable = GradientDrawable().apply {
        cornerRadius = dp(m.radiusWidget).toFloat()
        setColor(0)
        setStroke(dp(1), p.label3, dp(4).toFloat(), dp(4).toFloat())
    }
}
