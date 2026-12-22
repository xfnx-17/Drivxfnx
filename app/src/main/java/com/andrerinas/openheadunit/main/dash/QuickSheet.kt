package com.andrerinas.openheadunit.main.dash

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings as SystemSettings
import android.view.Gravity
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
 *
 * Android 10+ lets no normal app switch Wi-Fi, and Android 13+ none switch Bluetooth: those
 * rows then open the system panel or settings instead, and say so.
 */
@SuppressLint("ViewConstructor")
class QuickSheet(
    context: Context,
    private val p: DashTokens.Palette,
    private val m: DashTokens.Metrics,
    private val onMore: () -> Unit,
) : FrameLayout(context) {

    private val T = DashTokens.Type
    private val settings: Settings = App.provide(context).settings
    private val prefs = context.getSharedPreferences("drivxfnx-quick-sheet", Context.MODE_PRIVATE)
    private val panel = LinearLayout(context)
    /** Everything behind the panel: the blurred copy of Home (while open), then the dark layer. */
    private val homeCopy = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private val backdrop = FrameLayout(context).apply {
        addView(homeCopy, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(View(context).apply { setBackgroundColor(DashTokens.SHEET_SCRIM) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
    private val panelGlass = Glass.wrapOver(panel, p, m.radiusCard, backdrop, p.sheetFallback)
    private val night = Row(R.drawable.ic_dash_bedtime_fill, p.indigo, R.string.dash_qs_night)
    private val wifi = Row(R.drawable.ic_sym_wifi_fill, p.blue, R.string.dash_qs_wifi)
    private val bt = Row(R.drawable.ic_dash_bluetooth_fill, p.blue, R.string.dash_qs_bluetooth)
    private val pause = Row(R.drawable.ic_dash_pause_fill, p.gray, R.string.dash_qs_pause_wireless)
    private val brightValue = TextView(context)
    private val slider = Slider(context)
    private val brightHint = TextView(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f

    init {
        visibility = GONE
        // Scrim: tap outside closes.
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        isClickable = true
        setOnClickListener { close() }

        panel.orientation = LinearLayout.VERTICAL
        val pad = dp(m.cardPad)
        panel.setPadding(pad, pad, pad, pad)
        panel.isClickable = true // touches on the panel never reach the scrim
        val left = dp(if (m === DashTokens.Regular) 128 else 120)
        addView(panelGlass, LayoutParams(dp(m.drawerW), LayoutParams.MATCH_PARENT).apply {
            leftMargin = left; topMargin = dp(m.pad); bottomMargin = dp(m.pad)
        })
        // The lens bends what is behind it, so it follows the panel as it slides. The blur version
        // works on the CPU: it is redrawn once, where the panel lands.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && Glass.tier(context) == GlassPolicy.Tier.FULL) {
            panelGlass.animate().setUpdateListener { panelGlass.redrawGlass() }
        }

        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(TextView(context).also { DashStyle.text(it, T.sheetTitle, 22, p.label); it.setText(R.string.dash_qs_title) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(FrameLayout(context).apply {
            background = DashStyle.pill(context, p.buttonBg, p.buttonBorder, 1f)
            isClickable = true
            contentDescription = context.getString(R.string.dash_qs_close)
            setOnClickListener { close() }
            addView(ImageView(context).apply { setImageDrawable(tinted(R.drawable.ic_sym_close, p.label)) },
                LayoutParams(dp(24), dp(24)).apply { gravity = Gravity.CENTER })
        }, LinearLayout.LayoutParams(dp(m.button), dp(m.button)))
        panel.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) })

        // Rows scroll if the screen is short.
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val scroll = android.widget.ScrollView(context).apply { isVerticalScrollBarEnabled = false; addView(list) }
        panel.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        for (r in listOf(night, wifi, bt, pause)) list.addView(r.view, rowParams())
        pause.view.setOnClickListener { WirelessPause.set(context, !WirelessPause.isPaused(context)); refresh() }
        night.view.setOnClickListener { toggleNight() }
        wifi.view.setOnClickListener { toggleWifi() }
        bt.view.setOnClickListener { toggleBluetooth() }
        list.addView(buildBrightness(), rowParams())
        list.addView(buildMore(), rowParams())

        panel.addView(TextView(context).also { DashStyle.text(it, T.caption, 13, p.glassLabel2); it.setText(R.string.dash_qs_hint) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    // ---------------------------------------------------------------- open / close

    fun open() {
        refresh()
        // Still fading out: the copy it has is fresh enough.
        if (visibility != VISIBLE) takeHomeCopy()
        visibility = VISIBLE
        if (!DashStyle.animationsEnabled(context)) {
            alpha = 1f
            panelGlass.translationX = 0f
            panelGlass.redrawGlass()
            return
        }
        alpha = 0f
        panelGlass.translationX = -dp(32).toFloat()
        animate().alpha(1f).setDuration(200).start()
        panelGlass.animate().translationX(0f).setDuration(350)
            .setInterpolator(android.view.animation.OvershootInterpolator(1.2f))
            .withEndAction { panelGlass.redrawGlass() }.start()
    }

    fun close() {
        if (visibility != VISIBLE) return
        animate().alpha(0f).setDuration(180).withEndAction { visibility = GONE; dropHomeCopy() }.start()
        panelGlass.animate().translationX(-dp(32).toFloat()).setDuration(180).start()
    }

    val isOpen get() = visibility == VISIBLE

    /** Home as it is now, blurred. Called while this sheet is still hidden, so it isn't in the picture. */
    private fun takeHomeCopy() {
        if (Glass.tier(context) == GlassPolicy.Tier.FALLBACK) return
        // The colour is for when there is no copy: Home must not show through sharp.
        homeCopy.setBackgroundColor(p.bg)
        homeCopy.setImageBitmap((parent as? View)?.let(SheetBackdrop::capture))
        panelGlass.keepGlass(true)
    }

    /** The glass goes too: it holds on to the picture it last drew. */
    private fun dropHomeCopy() {
        if (Glass.tier(context) == GlassPolicy.Tier.FALLBACK) return
        homeCopy.setImageDrawable(null)
        panelGlass.keepGlass(false)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        homeCopy.setImageDrawable(null)
    }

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
            panelGlass.translationX = -(downX - ev.x).coerceAtLeast(0f)
            if (Glass.tier(context) == GlassPolicy.Tier.FULL) panelGlass.redrawGlass()
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            panelGlass.animate().translationX(0f).setDuration(150).withEndAction { panelGlass.redrawGlass() }.start()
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

        val btState = DeviceStatus.bluetoothEnabled()
        val btOn = btState == true
        bt.set(btOn, context.getString(when {
            btState == null -> R.string.dash_qs_unavailable
            btOn -> R.string.dash_qs_on
            else -> R.string.dash_qs_off
        }))

        val canWrite = AppPermissions.isWriteSettingsGranted(context)
        val level = try { SystemSettings.System.getInt(context.contentResolver, SystemSettings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { 128 }
        slider.fraction = (level / 255f).coerceIn(0f, 1f)
        brightValue.text = "${Math.round(slider.fraction * 100)}%"
        brightHint.visibility = if (canWrite) GONE else VISIBLE
        slider.alpha = if (canWrite) 1f else 0.5f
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

    private fun setBrightness(f: Float) {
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

        init {
            view.orientation = LinearLayout.HORIZONTAL
            view.gravity = Gravity.CENTER_VERTICAL
            view.background = rowBg()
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
            knob.elevation = dp(2).toFloat()
            track.addView(knob, LayoutParams(dp(27), dp(27)).apply { gravity = Gravity.CENTER_VERTICAL; leftMargin = dp(2) })
            view.addView(track, LinearLayout.LayoutParams(dp(51), dp(31)))
        }

        fun set(on: Boolean, subText: String) {
            sub.text = subText
            view.contentDescription = "${(view.getChildAt(1) as LinearLayout).getChildAt(0).let { (it as TextView).text }}: $subText"
            track.background = DashStyle.pill(context, if (on) p.accent else p.toggleOff)
            (knob.layoutParams as LayoutParams).leftMargin = dp(if (on) 22 else 2)
            knob.requestLayout()
        }
    }

    private fun buildBrightness(): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = rowBg()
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
        addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        DashStyle.text(brightHint, T.caption, 13, p.glassLabel2)
        brightHint.setText(R.string.dash_qs_brightness_allow)
        brightHint.isClickable = true
        brightHint.setOnClickListener { askWriteSettings() }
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
        background = rowBg()
        setPadding(dp(16), 0, dp(16), 0)
        isClickable = true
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

    private fun rowBg(): Drawable = GradientDrawable().apply { cornerRadius = dp(m.radiusWidget).toFloat(); setColor(p.buttonBg) }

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
            if (!AppPermissions.isWriteSettingsGranted(context)) {
                if (e.actionMasked == MotionEvent.ACTION_UP) askWriteSettings()
                return true
            }
            val knob = dp(14).toFloat()
            fraction = (e.x - knob) / (width - 2 * knob)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dragging = true; parent.requestDisallowInterceptTouchEvent(true); onChange?.invoke(fraction, false) }
                MotionEvent.ACTION_MOVE -> onChange?.invoke(fraction, false)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { dragging = false; onChange?.invoke(fraction, true) }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            val knob = dp(14).toFloat()
            val h = dp(6).toFloat()
            val cy = height / 2f
            val x = knob + (width - 2 * knob) * fraction
            paint.color = p.track
            canvas.drawRoundRect(knob, cy - h / 2, width - knob, cy + h / 2, h / 2, h / 2, paint)
            paint.color = p.accent
            canvas.drawRoundRect(knob, cy - h / 2, x, cy + h / 2, h / 2, h / 2, paint)
            paint.color = DashTokens.hex(0xFFFFFF)
            paint.setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), DashTokens.rgba(0, 0, 0, 0.3))
            canvas.drawCircle(x, cy, knob, paint)
            paint.clearShadowLayer()
        }
    }
}
