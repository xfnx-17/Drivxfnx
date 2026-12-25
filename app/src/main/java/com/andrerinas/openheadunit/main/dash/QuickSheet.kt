package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings as SystemSettings
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.QuickSettingsFragment
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.DeviceStatus
import com.andrerinas.openheadunit.utils.AppPermissions
import com.andrerinas.openheadunit.utils.Settings

/**
 * Quick settings sheet from the rail grabber: Night mode, Wi-Fi, Bluetooth, brightness, and
 * "More settings" for the full projection/audio list. Tap outside or swipe left to close.
 * Each is its own piece of glass on the shared backdrop; nothing is behind them together.
 *
 * Android 10+ lets no normal app switch Wi-Fi, and Android 13+ none switch Bluetooth: those
 * rows then open the system panel or settings instead, and say so.
 *
 * Where the car's own module holds the phone, the Bluetooth row shows that and opens the car's app.
 */
@SuppressLint("ViewConstructor")
class QuickSheet(
    context: Context,
    private val p: DashTokens.Palette,
    private val m: DashTokens.Metrics,
    private val backdrop: BackdropView,
    /** Home fades out behind the sheet (false) and back in (true). */
    private val showHome: (Boolean) -> Unit,
    /** The Bluetooth icon as Home draws it now. */
    private val bluetooth: () -> DashStatusPolicy.Bluetooth?,
    /** Opens the car's own Bluetooth app. */
    private val onCarBluetooth: () -> Unit,
    private val onMore: () -> Unit,
) : FrameLayout(context) {

    private val T = DashTokens.Type
    private val settings: Settings = App.provide(context).settings
    private val prefs = context.getSharedPreferences("drivxfnx-quick-sheet", Context.MODE_PRIVATE)
    private val panel = LinearLayout(context)
    private val glasses = ArrayList<GlassHost>()
    private val night = Row(R.drawable.ic_dash_bedtime_fill, p.indigo, R.string.dash_qs_night)
    private val wifi = Row(R.drawable.ic_sym_wifi_fill, p.blue, R.string.dash_qs_wifi)
    private val bt = Row(R.drawable.ic_dash_bluetooth_fill, p.blue, R.string.dash_qs_bluetooth)
    private val pause = Row(R.drawable.ic_dash_pause_fill, p.gray, R.string.dash_qs_pause_wireless)
    private val brightValue = TextView(context)
    private val slider = Slider(context)
    private val carBrightness = CarBrightness(onChange = ::onCarBrightness)
    /** Whether the slider's drag began on the car's night level; null when it began on Android's. */
    private var dragNight: Boolean? = null
    private var closing = false
    private val brightHint = TextView(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f

    private companion object {
        /** How far the tiles slide in. */
        const val AWAY_DP = 48
        /** Key presses from dark to full brightness. */
        const val KEY_STEPS = 20
    }

    init {
        visibility = GONE
        // Tap outside closes.
        isClickable = true
        setOnClickListener { close() }
        DashStyle.touchOnly(this)

        panel.orientation = LinearLayout.VERTICAL
        val pad = dp(m.cardPad)
        panel.setPadding(pad, pad, pad, pad)
        panel.isClickable = true // touches between the tiles do not close the sheet
        DashStyle.touchOnly(panel)
        val left = dp(if (m === DashTokens.Regular) 128 else 120)
        addView(panel, LayoutParams(dp(m.drawerW), LayoutParams.MATCH_PARENT).apply {
            leftMargin = left; topMargin = dp(m.pad); bottomMargin = dp(m.pad)
        })
        // The lens shows what is behind it, so it is redrawn as the tiles slide.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && Glass.tier(context) == GlassPolicy.Tier.FULL) {
            panel.animate().setUpdateListener { redrawGlass() }
        }

        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(context).also { DashStyle.text(it, T.sheetTitle, 22, p.label); it.setText(R.string.dash_qs_title) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(onGlass(FrameLayout(context).apply {
            isClickable = true
            DashStyle.focusable(this, p, 999)
            contentDescription = context.getString(R.string.dash_qs_close)
            setOnClickListener { close() }
            addView(ImageView(context).apply { setImageDrawable(tinted(R.drawable.ic_sym_close, p.label)) },
                LayoutParams(dp(24), dp(24)).apply { gravity = Gravity.CENTER })
        }, 999), LinearLayout.LayoutParams(dp(m.button), dp(m.button)))
        panel.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        // Rows scroll if the screen is short.
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = android.widget.ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) }
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        for (r in listOf(night, wifi, bt, pause)) list.addView(onGlass(r.view, m.radiusWidget), rowParams())
        pause.view.setOnClickListener { WirelessPause.set(context, !WirelessPause.isPaused(context)); refresh() }
        night.view.setOnClickListener { toggleNight() }
        wifi.view.setOnClickListener { toggleWifi() }
        bt.view.setOnClickListener { if (bluetooth()?.car == true) onCarBluetooth() else toggleBluetooth() }
        list.addView(onGlass(buildBrightness(), m.radiusWidget), rowParams())
        list.addView(onGlass(buildMore(), m.radiusWidget), rowParams())

        panel.addView(TextView(context).also { DashStyle.text(it, T.caption, 13, p.glassLabel2); it.setText(R.string.dash_qs_hint) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    // ---------------------------------------------------------------- open / close

    fun open() {
        closing = false
        carBrightness.start()
        refresh()
        showHome(false)
        // Opened again while still closing: go on from where it is.
        val fresh = visibility != VISIBLE
        animate().cancel()
        panel.animate().cancel()
        visibility = VISIBLE
        if (!DashStyle.animationsEnabled(context)) {
            alpha = 1f
            panel.translationX = 0f
            redrawGlass()
            return
        }
        if (fresh) {
            alpha = 0f
            panel.translationX = -dp(AWAY_DP).toFloat()
        }
        animate().alpha(1f).setStartDelay(DashStyle.WAIT_MS).setInterpolator(DashStyle.ease()).setDuration(DashStyle.OPEN_MS).start()
        panel.animate().translationX(0f).setStartDelay(DashStyle.WAIT_MS).setInterpolator(DashStyle.ease()).setDuration(DashStyle.OPEN_MS).start()
    }

    fun close() {
        if (visibility != VISIBLE) return
        // The slider can still be touched while the sheet fades.
        closing = true
        slider.dragging = false
        carBrightness.stop()
        showHome(true)
        if (!DashStyle.animationsEnabled(context)) { visibility = GONE; return }
        animate().alpha(0f).setStartDelay(0).setInterpolator(DashStyle.ease()).setDuration(DashStyle.LEAVE_MS).withEndAction { visibility = GONE }.start()
        // After a swipe it is already further left: never back towards the finger.
        panel.animate().translationX(minOf(panel.translationX, 0f) - dp(AWAY_DP)).setStartDelay(0).setInterpolator(DashStyle.ease()).setDuration(DashStyle.LEAVE_MS).start()
    }

    override fun onDetachedFromWindow() {
        carBrightness.stop()
        super.onDetachedFromWindow()
    }

    val isOpen get() = visibility == VISIBLE

    private fun onGlass(content: View, radiusDp: Int): GlassHost = Glass.wrap(content, p, radiusDp, backdrop).also { glasses += it }

    private fun redrawGlass() = glasses.forEach { it.redrawGlass() }

    // Swipe left anywhere on the sheet closes it.
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> downX = ev.x
            MotionEvent.ACTION_MOVE -> if (downX - ev.x > touchSlop * 3 && !slider.dragging) return true
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP && downX - ev.x > dp(60)) { close(); return true }
        if (ev.actionMasked == MotionEvent.ACTION_MOVE && downX - ev.x > touchSlop * 3) {
            panel.translationX = -(downX - ev.x).coerceAtLeast(0f)
            redrawGlass()
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            panel.animate().translationX(0f).setStartDelay(0).setDuration(150).start()
        }
        return super.onTouchEvent(ev)
    }

    // ---------------------------------------------------------------- state

    private fun refresh() {
        val mode = settings.nightMode
        night.set(mode == Settings.NightMode.NIGHT,
            context.resources.getStringArray(R.array.night_mode).getOrNull(mode.value).orEmpty())

        val wifiOn = DeviceStatus.wifiEnabled(context)
        wifi.set(wifiOn, context.getString(if (wifiOn) R.string.dash_qs_on else R.string.dash_qs_off))
        val paused = WirelessPause.isPaused(context)
        pause.set(paused, context.getString(if (paused) R.string.dash_aa_paused_sub else R.string.dash_qs_off))

        refreshBluetooth(DeviceStatus.bluetoothEnabled())

        showBrightness()
    }

    private fun onCarBrightness() {
        // The headlights came on or went off: the finger was setting the other level.
        if (carBrightness.state?.night != dragNight) slider.dragging = false
        showBrightness()
    }

    /** The car's own level where it has one, else Android's. */
    private fun showBrightness() {
        if (slider.dragging) return
        val car = carBrightness.state
        val canWrite = canSetBrightness()
        val level = try { SystemSettings.System.getInt(context.contentResolver, SystemSettings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { 128 }
        slider.fraction = if (car != null) car.level / CarBrightness.MAX.toFloat() else level / 255f
        brightValue.text = "${Math.round(slider.fraction * 100)}%"
        brightHint.visibility = if (canWrite || carBrightness.waiting) GONE else VISIBLE
        slider.alpha = if (canWrite && !carBrightness.waiting) 1f else 0.5f
    }

    /**
     * Also called every second while the sheet is open, so a row never says one thing and does another.
     * [state] is Android's own radio, null without one.
     */
    fun refreshBluetooth(state: Boolean?) {
        val shown = bluetooth()
        val car = shown?.car == true
        bt.showSwitch(!car)
        bt.set(state == true, context.getString(when {
            car && shown?.look == DashStatusPolicy.Look.CONNECTED -> R.string.dash_qs_bt_phone
            car -> R.string.dash_qs_bt_no_phone
            state == null -> R.string.dash_qs_unavailable
            state -> R.string.dash_qs_on
            else -> R.string.dash_qs_off
        }))
    }

    /** On = always dark; off = back to the mode used before (Auto by default). */
    private fun toggleNight() {
        val cur = settings.nightMode
        val next = if (cur == Settings.NightMode.NIGHT) {
            Settings.NightMode.fromInt(prefs.getInt("night-before", Settings.NightMode.AUTO.value)) ?: Settings.NightMode.AUTO
        } else {
            prefs.edit().putInt("night-before", cur.value).apply()
            Settings.NightMode.NIGHT
        }
        settings.nightMode = next
        settings.commit()
        // Same broadcast the Quick Settings list sends, so the running session re-evaluates night.
        LocalBroadcastManager.getInstance(context).sendBroadcast(Intent(QuickSettingsFragment.ACTION_SETTINGS_CHANGED).apply {
            putExtra(QuickSettingsFragment.EXTRA_SENSOR_REFRESH, true)
        })
        AppLog.i("Dashboard: night mode $cur -> $next from quick settings")
        refresh()
    }

    @Suppress("DEPRECATION")
    private fun toggleWifi() {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
        val want = !wm.isWifiEnabled
        val done = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && try { wm.setWifiEnabled(want) } catch (_: Exception) { false }
        if (!done) {
            // Android 10+: apps may not switch Wi-Fi; the system panel can.
            open(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) SystemSettings.Panel.ACTION_WIFI else SystemSettings.ACTION_WIFI_SETTINGS)
        }
        postDelayed({ refresh() }, 800)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun toggleBluetooth() {
        val adapter = try { BluetoothAdapter.getDefaultAdapter() } catch (_: Exception) { null } ?: return
        val done = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && try {
            if (adapter.isEnabled) adapter.disable() else adapter.enable()
        } catch (_: SecurityException) { false }
        if (!done) open(SystemSettings.ACTION_BLUETOOTH_SETTINGS)
        postDelayed({ refresh() }, 1200)
    }

    private fun canSetBrightness() = carBrightness.state != null || AppPermissions.isWriteSettingsGranted(context)

    private fun setBrightness(f: Float) {
        if (carBrightness.state != null) { carBrightness.set(Math.round(f * CarBrightness.MAX)); return }
        if (!AppPermissions.isWriteSettingsGranted(context)) return
        try {
            val cr = context.contentResolver
            SystemSettings.System.putInt(cr, SystemSettings.System.SCREEN_BRIGHTNESS_MODE, SystemSettings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            SystemSettings.System.putInt(cr, SystemSettings.System.SCREEN_BRIGHTNESS, Math.round(f * 255).coerceIn(1, 255))
        } catch (e: Exception) {
            AppLog.w("Dashboard: brightness not set: ${e.message}")
        }
    }

    private fun open(action: String) { DeviceStatus.openSettings(context, action) }

    // ---------------------------------------------------------------- rows

    private inner class Row(iconRes: Int, chipColor: Int, label: Int) {
        val view = LinearLayout(context)
        private val sub = TextView(context)
        private val track = FrameLayout(context)
        private val knob = View(context)
        private var shown: Pair<Boolean, String>? = null

        init {
            view.orientation = LinearLayout.HORIZONTAL
            view.gravity = Gravity.CENTER_VERTICAL
            view.setPadding(dp(16), 0, dp(16), 0)
            view.isClickable = true
            DashStyle.focusable(view, p, m.radiusWidget)
            view.minimumHeight = dp(m.quickRow)
            view.addView(chip(iconRes, chipColor), LinearLayout.LayoutParams(dp(36), dp(36)))
            val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            text.addView(TextView(context).also { DashStyle.text(it, T.artist, 17, p.label); it.setText(label) })
            DashStyle.text(sub, T.date, 15, p.glassLabel2)
            sub.maxLines = 1; sub.ellipsize = android.text.TextUtils.TruncateAt.END
            text.addView(sub)
            view.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16); rightMargin = dp(8) })
            knob.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(DashTokens.hex(0xFFFFFF)) }
            DashStyle.elevate(knob, 2)
            track.addView(knob, LayoutParams(dp(27), dp(27)).apply { gravity = Gravity.CENTER_VERTICAL; leftMargin = dp(2) })
            view.addView(track, LinearLayout.LayoutParams(dp(51), dp(31)))
        }

        /** Without it the row is a plain button. */
        fun showSwitch(show: Boolean) { track.visibility = if (show) VISIBLE else GONE }

        fun set(on: Boolean, subText: String) {
            if (shown == on to subText) return
            shown = on to subText
            sub.text = subText
            view.contentDescription = "${(view.getChildAt(1) as LinearLayout).getChildAt(0).let { (it as TextView).text }}: $subText"
            track.background = DashStyle.pill(context, if (on) p.accent else p.toggleOff)
            (knob.layoutParams as LayoutParams).leftMargin = dp(if (on) 22 else 2)
            knob.requestLayout()
        }
    }

    private fun buildBrightness(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(8))
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(chip(R.drawable.ic_dash_clear_day_fill, p.gray), LinearLayout.LayoutParams(dp(36), dp(36)))
        top.addView(TextView(context).also { DashStyle.text(it, T.artist, 17, p.label); it.setText(R.string.dash_qs_brightness) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16) })
        DashStyle.text(brightValue, T.scrubTime, 17, p.glassLabel2)
        top.addView(brightValue)
        addView(top)
        slider.onChange = { f, final ->
            brightValue.text = "${Math.round(f * 100)}%"
            setBrightness(f)
            if (final) AppLog.i("Dashboard: brightness set to ${Math.round(f * 100)}%")
        }
        slider.contentDescription = context.getString(R.string.dash_qs_brightness)
        DashStyle.focusable(slider, p, m.radiusWidget)
        addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        DashStyle.text(brightHint, T.caption, 13, p.glassLabel2)
        brightHint.setText(R.string.dash_qs_brightness_allow)
        brightHint.isClickable = true
        brightHint.setOnClickListener { askWriteSettings() }
        DashStyle.focusable(brightHint, p, 8)
        addView(brightHint, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)))
        brightHint.gravity = Gravity.CENTER_VERTICAL
    }

    private fun askWriteSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        try {
            context.startActivity(Intent(SystemSettings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            AppLog.w("Dashboard: cannot open write-settings screen: ${e.message}")
        }
    }

    private fun buildMore(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), 0, dp(16), 0)
        isClickable = true
        DashStyle.focusable(this, p, m.radiusWidget)
        setOnClickListener { close(); onMore() }
        minimumHeight = dp(m.quickRow)
        addView(chip(R.drawable.ic_sym_tune, p.gray), LinearLayout.LayoutParams(dp(36), dp(36)))
        addView(TextView(context).also { DashStyle.text(it, T.artist, 17, p.label); it.setText(R.string.dash_qs_more) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16) })
        addView(ImageView(context).apply { setImageDrawable(tinted(R.drawable.ic_sym_chevron_right, p.label3)) }, LinearLayout.LayoutParams(dp(24), dp(24)))
    }

    private fun rowParams() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(8)
    }

    private fun chip(iconRes: Int, color: Int): View = FrameLayout(context).apply {
        background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(color) }
        addView(ImageView(context).apply { setImageDrawable(tinted(iconRes, DashTokens.hex(0xFFFFFF))) },
            LayoutParams(dp(20), dp(20)).apply { gravity = Gravity.CENTER })
    }

    private fun dp(v: Int) = DashStyle.dp(context, v.toFloat()).toInt()
    private fun tinted(res: Int, color: Int) = DashStyle.tinted(context, res, color)

    /** Brightness slider: track, accent fill, white knob; reports while dragging and on release. */
    private inner class Slider(context: Context) : View(context) {
        var fraction = 0.5f
            set(v) { field = v.coerceIn(0f, 1f); invalidate() }
        var onChange: ((Float, Boolean) -> Unit)? = null
        var dragging = false
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (closing || carBrightness.waiting) return true
            if (!canSetBrightness()) {
                if (e.actionMasked == MotionEvent.ACTION_UP) askWriteSettings()
                return true
            }
            val knob = dp(14).toFloat()
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                dragging = true
                dragNight = carBrightness.state?.night
            }
            if (!dragging) return true
            val at = (e.x - knob) / (width - 2 * knob)
            // The car has whole steps only.
            fraction = if (carBrightness.state != null) Math.round(at * CarBrightness.MAX) / CarBrightness.MAX.toFloat() else at
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { parent.requestDisallowInterceptTouchEvent(true); onChange?.invoke(fraction, false) }
                MotionEvent.ACTION_MOVE -> onChange?.invoke(fraction, false)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; onChange?.invoke(fraction, true) }
            }
            return true
        }

        /** Left and right move it a step, as on Android's own sliders. */
        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            val by = when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> -1f
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1f
                else -> return super.onKeyDown(keyCode, event)
            }
            if (closing || carBrightness.waiting || !canSetBrightness()) return super.onKeyDown(keyCode, event)
            fraction += by / if (carBrightness.state != null) CarBrightness.MAX else KEY_STEPS
            onChange?.invoke(fraction, true)
            return true
        }

        override fun onDraw(canvas: Canvas) {
            val knob = dp(14).toFloat()
            val h = dp(6).toFloat()
            val cy = height / 2f
            val x = knob + (width - 2 * knob) * fraction
            paint.color = p.track
            DashStyle.drawBar(canvas, knob, width - knob, cy, h, paint)
            paint.color = p.accent
            DashStyle.drawBar(canvas, knob, x, cy, h, paint)
            paint.color = DashTokens.hex(0xFFFFFF)
            paint.setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), DashTokens.rgba(0, 0, 0, 0.3))
            canvas.drawCircle(x, cy, knob, paint)
            paint.clearShadowLayer()
        }
    }
}
