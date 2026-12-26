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
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.doOnNextLayout
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.aap.ConnectedPhone
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.ConnectionStageTracker
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayLive
import com.andrerinas.openheadunit.lyrics.LyricsNetworks
import com.andrerinas.openheadunit.main.appwindow.AppWindow
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.BluetoothHelper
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
 * [WeatherRepository] while visible.
 */
@SuppressLint("ViewConstructor")
class DashboardView(context: Context, private val night: Boolean, private val hooks: Hooks) : FrameLayout(context) {

    interface Hooks {
        fun onUsb()
        fun onWifi()
        /** Shows the connected phone's screen: Android Auto or CarPlay. */
        fun onOpenProjection()
        fun carPlay(): CarPlayLive.State = CarPlayLive.state()
        fun onSettings()
        fun onAllApps()
        fun onAddFavorite()
        fun onFavorite(slot: Int)
        /** Whether apps can open in a window beside the song card on this unit. */
        fun canWindow(): Boolean
        /** Shows the app in a window at [bounds] (screen pixels). @return false when it cannot. */
        fun onOpenWindow(packageName: String, bounds: android.graphics.Rect): Boolean
        fun onWindowFullScreen()
        fun onWindowClose()
        /** Edit mode: tap on a favorite (change / remove menu). */
        fun onFavoriteLongPress(slot: Int, anchor: View): Boolean
        fun onFavoriteRemove(slot: Int)
        fun onFavoriteMove(fromSlot: Int, toSlot: Int)
        /** "More settings" in the quick settings sheet: the full projection/audio list. */
        fun onMoreQuickSettings()
    }

    companion object {
        private const val TETHER_SETTINGS = "drivxfnx.tether"
        /** The song card's and the app window's share of the row. */
        private const val LEFT_PART = 440f
        /** The most the slide goes on in one frame. */
        private const val MAX_STEP_MS = 32L
        private const val PANEL_PART = 664f
        /** How long an app may take to show up before its window counts as closed. */
        private const val WINDOW_SETTLE_MS = 5_000L
        /** How long the window needs to fill the screen; the split view goes away behind it. */
        private const val FULL_SCREEN_MS = 700L

        /** 0 morning (05–11), 1 afternoon (12–17), 2 evening (18–21), 3 night (22–04), from the local hour. */
        fun greetingFor(hour: Int): Int = when (hour) {
            in 5..11 -> 0
            in 12..17 -> 1
            in 18..21 -> 2
            else -> 3
        }
    }

    /** A filled favorite slot for the rail. [packageName] is null when it can only open full screen (a shortcut). */
    class RailApp(val slot: Int, val label: String, val icon: Drawable?, val packageName: String? = null)


    private val p = DashTokens.palette(night)
    private val m = context.resources.displayMetrics.let { dm ->
        DashTokens.metrics((dm.widthPixels / dm.density).toInt(), (dm.heightPixels / dm.density).toInt())
    }
    private val T = DashTokens.Type

    /** Behind the whole window, camera cutout included: see [onAttachedToWindow]. First, as the glass below needs it. */
    private val backdrop = BackdropView(context, night)
    private val rail = LinearLayout(context)
    private val railApps = LinearLayout(context)
    private val clock = TextView(context)
    private val greeting = TextView(context)
    private val date = TextView(context)
    private val weatherPill = LinearLayout(context)
    private val weatherGlass = onGlass(weatherPill, 999)
    private val statusPill = LinearLayout(context)
    private val statusGlass = onGlass(statusPill, 999)
    private val statusIcons = HashMap<String, ImageView>()
    private val aaBar = LinearLayout(context)
    private val aaTitle = TextView(context)
    private val aaSub = TextView(context)
    private val aaDot = View(context)
    private val aaRight = LinearLayout(context)
    private val band = LinearLayout(context)
    private val forecastViews = ArrayList<View>()
    private var placeView: TextView? = null
    private var placeText = ""

    private val sheet = QuickSheet(context, p, m, backdrop, ::showHome, { shownBt }, ::openBluetooth) { hooks.onMoreQuickSettings() }
    /** What makes room for the backdrop while the sheet is open, and what had the focus then. */
    private val homeParts = ArrayList<View>()
    private var focusBefore: View? = null
    private val editBar = LinearLayout(context)
    private val editGlass = onGlass(editBar, 999)
    private var editing = false
    private var shownApps: List<RailApp> = emptyList()
    private var shownHasFree = false
    private val wiggles = ArrayList<android.animation.ObjectAnimator>()

    private val nowPlaying = NowPlayingCard(context, p, m) { hooks.onOpenProjection() }

    /** Song card and Android Auto bar; beside it, while an app is open, the frame its window sits in. */
    private val leftColumn = LinearLayout(context)
    private val cardGlass by lazy { buildMiddle() }
    private val aaGlass by lazy { buildAaBar() }
    private val body = object : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val room = MeasureSpec.getSize(widthMeasureSpec) - dp(m.gap)
            val panelWidth = (room * PANEL_PART / (LEFT_PART + PANEL_PART)).toInt()
            panelGlass.layoutParams.width = panelWidth
            leftColumn.layoutParams.width = if (windowApp != null) room - panelWidth else LayoutParams.MATCH_PARENT
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
    /** The change between the full card and the split view, from its first layout to its last frame. */
    private var moving = false
    private var moveId = 0
    private val panel = LinearLayout(context)
    private val panelGlass = onGlass(panel, m.radiusCard)
    private val panelTitle = TextView(context)
    private val panelSlot = FrameLayout(context)
    private val panelIcon = ImageView(context)
    /** The app in the window, or null for the full song card. */
    private var windowApp: RailApp? = null
    private var windowSince = 0L
    private var windowGoneTicks = 0
    private var windowWasHidden = false
    /** An app whose window outlived the last dashboard: taken back once the favorites are here. */
    private var restorePackage: String? = null

    private var scope: CoroutineScope? = null
    private var shownAa: DashAaStatusPolicy.State? = null
    private var shownPhone: String? = null

    init {
        val pad = dp(m.pad)
        setPadding(pad, pad, pad, pad)
        clipToPadding = false // the sheet reaches the screen edges
        // Not aligned by text: that measures the cards twice, first at a trial width, on every layout.
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        buildRail()
        row.addView(onGlass(rail, m.radiusCard), LinearLayout.LayoutParams(dp(m.rail), LinearLayout.LayoutParams.MATCH_PARENT))
        val main = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        row.addView(main, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = dp(m.gap) })
        main.addView(buildBand(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(m.band)))
        leftColumn.orientation = LinearLayout.VERTICAL
        leftColumn.addView(cardGlass, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        leftColumn.addView(aaGlass, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(m.aaBar)).apply { topMargin = dp(m.gap) })
        buildPanel()
        body.addView(leftColumn, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        body.addView(panelGlass, LayoutParams(0, LayoutParams.MATCH_PARENT, Gravity.END))
        // The song card is drawn wider than its place while it gives way.
        listOf(this, row, main, body).forEach { it.clipChildren = false } // the frame slides in from the screen edge
        leftColumn.clipChildren = false
        main.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(m.gap) })
        val grabber = buildGrabber()
        homeParts += listOf(row, grabber)
        addView(grabber, LayoutParams(dp(44), dp(88)).apply {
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

    /** Fades Home out for the quick settings sheet, or back in. */
    private fun showHome(show: Boolean) {
        if (!show) { closeWindow(animate = false); focusBefore = findFocus() } // the window would cover the sheet
        val move = DashStyle.animationsEnabled(context)
        for (v in homeParts) {
            v.animate().cancel()
            v.visibility = VISIBLE
            val to = if (show) 1f else 0f
            val scale = if (show) 1f else DashStyle.AWAY_SCALE
            // Hidden as well as clear, so the focus can't wander behind the sheet.
            val end = Runnable { if (!show) v.visibility = INVISIBLE }
            if (move) {
                v.animate().alpha(to).scaleX(scale).scaleY(scale).setInterpolator(DashStyle.ease())
                    .setStartDelay(if (show) DashStyle.WAIT_MS else 0)
                    .setDuration(if (show) DashStyle.CLOSE_MS else DashStyle.LEAVE_MS).withEndAction(end).start()
            } else {
                v.alpha = to; v.scaleX = scale; v.scaleY = scale; end.run()
            }
        }
        if (show) { focusBefore?.requestFocus(); focusBefore = null }
    }

    private fun onGlass(content: View, radiusDp: Int): GlassHost = Glass.wrap(content, p, radiusDp, backdrop)

    /** Back closes the sheet, then edit mode. @return true if it did something. */
    fun onBack(): Boolean = when {
        sheet.isOpen -> { sheet.close(); true }
        editing -> { setEditing(false); true }
        windowApp != null -> { closeWindow(); true }
        else -> false
    }

    // ---------------------------------------------------------------- rail

    private fun buildRail() {
        rail.orientation = LinearLayout.VERTICAL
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
        fun look(list: List<RailApp>) = list.map { listOf(it.slot, it.label, it.packageName, it.icon == null) }
        // Every return to Home loads them again; new views under a finger would lose its tap.
        if (editing || railApps.childCount == 0 || hasFreeSlot != shownHasFree || look(apps) != look(shownApps)) showFavorites(apps, hasFreeSlot)
        restorePackage?.let { pkg ->
            restorePackage = null
            val app = apps.firstOrNull { it.packageName == pkg }
            if (app != null && windowApp == null && hooks.canWindow()) showWindow(app, animate = false) else hooks.onWindowClose()
        }
    }

    private fun showFavorites(apps: List<RailApp>, hasFreeSlot: Boolean) {
        shownApps = apps
        shownHasFree = hasFreeSlot
        wiggles.forEach { it.cancel() }
        wiggles.clear()
        railApps.removeAllViews()
        for (a in apps) {
            val item = railItem(a.label, a.icon, tint = false).apply {
                setOnClickListener { if (editing) hooks.onFavoriteLongPress(a.slot, this) else onRailApp(a) }
                // Long-press starts edit mode, like a phone home screen.
                setOnLongClickListener { if (!editing) setEditing(true); true }
            }
            val box = FrameLayout(context).apply { clipChildren = false; tag = a.slot }
            box.addView(item, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            if (editing) {
                if (apps.size > 1) dragToReorder(box, item)
                box.addView(FrameLayout(context).apply {
                    DashStyle.elevate(this, 4)
                    isClickable = true
                    contentDescription = context.getString(R.string.dash_remove_app, a.label)
                    setOnClickListener { hooks.onFavoriteRemove(a.slot) }
                    DashStyle.focusable(this, p, 22)
                    addView(FrameLayout(context).apply {
                        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(DashTokens.hex(0xFF453A)) }
                        addView(ImageView(context).apply { setImageResource(R.drawable.ic_dash_remove) },
                            LayoutParams(dp(18), dp(18)).apply { gravity = Gravity.CENTER })
                    }, LayoutParams(dp(26), dp(26)).apply { gravity = Gravity.CENTER })
                }, LayoutParams(dp(44), dp(44)).apply { leftMargin = -dp(15); topMargin = -dp(15) })
                wiggle(box)
            }
            railApps.addView(box, railParams())
        }
        railApps.addView(railItem(context.getString(R.string.dash_settings), icon(R.drawable.ic_sym_tune), tint = true).apply {
            setOnClickListener { closeWindow(animate = false); hooks.onSettings() }
        }, railParams())
        railApps.addView(railItem(context.getString(R.string.dash_all_apps), icon(R.drawable.ic_dash_apps), tint = true).apply {
            setOnClickListener { closeWindow(animate = false); hooks.onAllApps() }
        }, railParams())
        if (hasFreeSlot) {
            railApps.addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            railApps.addView(railItem(context.getString(R.string.dash_add), icon(R.drawable.ic_dash_add), tint = true).apply {
                background = dashed(if (editing) p.accent else p.label3)
                setOnClickListener { closeWindow(animate = false); hooks.onAddFavorite() }
            }, railParams())
        }
        post { fitRail() }
        markOpenApp()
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

    // ---------------------------------------------------------------- app window

    private fun buildPanel() {
        panel.orientation = LinearLayout.VERTICAL
        val side = dp(12)
        val button = dp(if (m === DashTokens.Regular) 56 else 48)
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        DashStyle.text(panelTitle, T.aaTitle, m.aaTitle, p.label)
        panelTitle.maxLines = 1
        panelTitle.ellipsize = TextUtils.TruncateAt.END
        head.addView(panelTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = side })
        fun headButton(icon: Int, label: Int, onClick: () -> Unit) = head.addView(FrameLayout(context).apply {
            background = DashStyle.pill(context, p.select)
            isClickable = true
            contentDescription = context.getString(label)
            DashStyle.focusable(this, p, 999)
            setOnClickListener { onClick() }
            addView(ImageView(context).apply { setImageDrawable(tinted(icon, p.label)) }, LayoutParams(dp(24), dp(24)).apply { gravity = Gravity.CENTER })
        }, LinearLayout.LayoutParams(button, button).apply { leftMargin = dp(8) })
        headButton(R.drawable.ic_dash_fullscreen, R.string.app_window_full) { windowFullScreen() }
        headButton(R.drawable.ic_sym_close, R.string.app_window_close) { closeWindow() }
        // Android takes a finger this close to a window for resizing it, and the button under it gets nothing.
        val top = dp(4)
        val clear = dp(AppWindow.RESIZE_EDGE_DP)
        head.setPadding(0, top, 0, clear)
        panel.addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, top + button + clear).apply { leftMargin = side; rightMargin = dp(8) })
        // Seen while the app starts, and when its window is gone though the app still runs: a tap brings it back.
        panelSlot.setBackgroundColor(DashTokens.rgba(0, 0, 0, 0.6))
        panelSlot.setOnClickListener { launchWindow() }
        DashStyle.touchOnly(panelSlot)
        panelSlot.addView(panelIcon, LayoutParams(dp(64), dp(64)).apply { gravity = Gravity.CENTER })
        panel.addView(panelSlot, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { leftMargin = side; rightMargin = side; bottomMargin = side })
        panelGlass.visibility = GONE
    }

    private fun onRailApp(app: RailApp) {
        if (app.packageName != null && hooks.canWindow()) showWindow(app) else { closeWindow(animate = false); hooks.onFavorite(app.slot) }
    }

    /** Takes back the window of [packageName], which was open when the last dashboard went away. */
    fun restoreWindow(packageName: String) { restorePackage = packageName }

    private fun showWindow(app: RailApp, animate: Boolean = true) {
        val switching = windowApp != null && panelGlass.visibility == VISIBLE
        windowApp = app
        windowSince = android.os.SystemClock.elapsedRealtime() // or checkWindow() takes it for the last app, which ended
        panelTitle.text = app.label
        panelIcon.setImageDrawable(app.icon)
        panelSlot.contentDescription = app.label
        markOpenApp()
        if (!switching) arrange(animate) else if (!moving) launchWindow() // else it opens when the frame is in place
    }

    /** Closes the app window, if there is one, and gives the row back to the song card. */
    fun closeWindow(animate: Boolean = true) {
        if (windowApp == null) return
        hooks.onWindowClose()
        dropWindow(animate)
    }

    private fun dropWindow(animate: Boolean) {
        if (windowApp == null) return
        windowApp = null
        markOpenApp()
        arrange(animate)
    }

    /** Marks the open app in the rail, without building the rail again. */
    private fun markOpenApp() {
        for (i in 0 until railApps.childCount) {
            val box = railApps.getChildAt(i) as? FrameLayout ?: continue
            val app = shownApps.firstOrNull { it.slot == box.tag } ?: continue
            val open = app.packageName != null && app.packageName == windowApp?.packageName
            box.getChildAt(0).background = if (open) selected() else ripple()
        }
    }

    private fun windowFullScreen() {
        val app = windowApp ?: return
        if (moving) return // no window yet
        hooks.onWindowFullScreen()
        // Behind the app, so the song card is back when the driver returns.
        postDelayed({ if (windowApp === app) dropWindow(animate = false) }, FULL_SCREEN_MS)
    }

    /**
     * Changes the row between the full card and the split view. The glass stays: its edge moves to the
     * new width while the old words fade out and the new ones in. The views are laid out once, before
     * the first frame, and only drawing changes after that. The app starts last, as that takes the
     * unit's whole processor.
     */
    private fun arrange(animate: Boolean) {
        val id = ++moveId
        val open = windowApp != null
        moving = animate && body.width > 0
        val from = cardGlass.shownWidth
        val old = if (moving) cardGlass.picture() else null
        panelGlass.visibility = if (open || moving) VISIBLE else GONE
        nowPlaying.onCardTap = if (open) { { closeWindow() } } else null
        fitAaBar()
        if (!moving) endMove()
        leftColumn.requestLayout()
        body.requestLayout()
        body.doOnNextLayout {
            if (id != moveId) return@doOnNextLayout
            if (!moving) { if (open) post { launchWindow() }; return@doOnNextLayout }
            drawMove(0f, from, old)
            listOf(nowPlaying, panelGlass).forEach { it.setLayerType(LAYER_TYPE_HARDWARE, null) }
            // The frame of the layout is a long one: the clock starts after it.
            postOnAnimation { postOnAnimation { if (id == moveId) move(id, from, old) } }
        }
    }

    /**
     * Runs the change on its own clock: Android's animator does nothing on units whose maker switched
     * animations off, and there the cards only jumped. A late frame makes the slide longer, not jumpier.
     */
    private fun move(id: Int, from: Int, old: android.graphics.Bitmap?) {
        val duration = if (windowApp != null) DashStyle.SPLIT_MS else DashStyle.UNSPLIT_MS
        val started = android.os.SystemClock.uptimeMillis()
        var last = started
        var played = 0L
        var frames = 0
        var longest = 0L
        postOnAnimation(object : Runnable {
            override fun run() {
                if (id != moveId) return // another change took over
                val now = android.os.SystemClock.uptimeMillis()
                longest = maxOf(longest, now - last)
                played += (now - last).coerceAtMost(MAX_STEP_MS)
                last = now
                frames++
                if (played < duration) {
                    drawMove(played / duration.toFloat(), from, old)
                    postOnAnimation(this)
                    return
                }
                AppLog.i("Dashboard: cards moved in ${now - started} ms, $frames frames, longest $longest ms, " +
                    "Android animations ${if (DashStyle.animationsEnabled(context)) "on" else "off"}")
                endMove()
                launchWindow()
            }
        })
    }

    /** The row at [t] (0..1) of the change that began with a card [from] wide. */
    private fun drawMove(t: Float, from: Int, old: android.graphics.Bitmap?) {
        fun part(start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)
        val open = windowApp != null
        // Starts and stops gently, so the eye can follow the cards.
        val eased = t * t * t * (t * (t * 6f - 15f) + 10f)
        val width = (from + (cardGlass.width - from) * eased).toInt()
        cardGlass.drawAt(width, old, oldAlpha = 1f - part(0f, 0.35f), newAlpha = part(0.3f, 0.9f))
        aaGlass.drawAt(width, null, 0f, 1f)
        aaRight.alpha = part(0.4f, 1f)
        // The frame keeps its distance from the card's edge.
        panelGlass.translationX = (width + dp(m.gap) - panelGlass.left).toFloat()
        // Solid while it slides, like a card; clear only at the very edge of the screen.
        panelGlass.alpha = if (open) part(0f, 0.15f) else 1f - part(0.85f, 1f)
    }

    private fun endMove() {
        moving = false
        cardGlass.drawAtSize()
        aaGlass.drawAtSize()
        aaRight.alpha = 1f
        panelGlass.alpha = 1f
        panelGlass.translationX = 0f
        panelGlass.visibility = if (windowApp != null) VISIBLE else GONE
        listOf(nowPlaying, panelGlass).forEach { it.setLayerType(LAYER_TYPE_NONE, null) }
    }

    private fun launchWindow() {
        val app = windowApp ?: return
        val pkg = app.packageName ?: return
        // While the frame slides, the end of the slide opens the app.
        if (moving || !isAttachedToWindow || panelSlot.width <= 0) return
        val at = IntArray(2).also { panelSlot.getLocationOnScreen(it) }
        val bounds = android.graphics.Rect(at[0], at[1], at[0] + panelSlot.width, at[1] + panelSlot.height)
        windowSince = android.os.SystemClock.elapsedRealtime()
        windowGoneTicks = 0
        AppLog.i("Dashboard: $pkg in a window at $bounds")
        if (!hooks.onOpenWindow(pkg, bounds)) { dropWindow(animate = false); hooks.onFavorite(app.slot) }
    }

    /** Once a second: an app that ended (Back in its window) leaves no empty frame. */
    private fun checkWindow() {
        val pkg = windowApp?.packageName ?: return
        val settled = android.os.SystemClock.elapsedRealtime() - windowSince > WINDOW_SETTLE_MS
        val gone = settled && windowVisibility == VISIBLE && hasWindowFocus() && !AppWindow.isOpen(context, pkg)
        windowGoneTicks = if (gone) windowGoneTicks + 1 else 0
        if (windowGoneTicks < 2) return
        AppLog.i("Dashboard: $pkg ended, its window is closed")
        AppWindow.endProcess(context, pkg)
        closeWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) { windowWasHidden = true; return }
        // Back from a full screen app, which may have left the window behind Home.
        if (windowWasHidden && windowApp != null) post { launchWindow() }
        windowWasHidden = false
    }

    /** Beside a window the bar is short: only the big Open button fits, and the bar itself does the rest. */
    private fun fitAaBar() {
        val room = windowApp == null || shownAa == DashAaStatusPolicy.State.CONNECTED || shownAa == DashAaStatusPolicy.State.CARPLAY
        aaRight.visibility = if (room) VISIBLE else GONE
    }

    private fun selected(): Drawable = GradientDrawable().apply { cornerRadius = dp(m.radiusWidget).toFloat(); setColor(p.select) }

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
        background = ripple()
        DashStyle.focusable(this, p, m.radiusWidget)
        val iv = ImageView(context).apply {
            setImageDrawable(icon?.let { if (tint) DashStyle.tint(it, p.glassLabel2) else it })
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        addView(iv, LinearLayout.LayoutParams(dp(m.icon), dp(m.icon)))
        val tv = TextView(context).apply {
            text = label
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
        }
        DashStyle.text(tv, T.railLabel, m.railLabel, p.glassLabel2)
        addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        contentDescription = label
    }

    private fun buildGrabber(): View = FrameLayout(context).apply {
        contentDescription = context.getString(R.string.dash_open_quick_settings)
        isClickable = true
        setOnClickListener { sheet.open() }
        DashStyle.focusable(this, p, 22)
        addView(View(context).apply {
            background = DashStyle.pill(context, p.label3)
        }, LayoutParams(dp(m.grabberW), dp(m.grabberH)).apply { gravity = Gravity.CENTER })
    }

    // ---------------------------------------------------------------- top band

    /**
     * Narrow screens (or a phone-density emulator) can't fit everything in the band; drop the
     * last forecast hour, then all of them, then the place name, then the status pill, rather
     * than clip off-screen.
     */
    private fun fitBand() {
        // 12 dp is the least gap between the date and the weather.
        val avail = band.width - band.paddingLeft - band.paddingRight - dp(12)
        if (avail <= 0) return
        val drops = listOf<() -> Unit>(
            { if (forecastViews.size > 2) forecastViews.last().visibility = GONE },
            { forecastViews.forEach { it.visibility = GONE } },
            { placeView?.text = OpenMeteo.CREDIT },
            { statusGlass.visibility = GONE },
        )
        forecastViews.forEach { it.visibility = VISIBLE }
        placeView?.text = placeText
        statusGlass.visibility = if (editing) GONE else VISIBLE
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
        weatherPill.setPadding(dp(m.pillPad), 0, dp(m.pillPad), 0)
        weatherGlass.visibility = GONE
        addView(weatherGlass, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(m.pillH)))
        statusPill.orientation = LinearLayout.HORIZONTAL
        statusPill.gravity = Gravity.CENTER_VERTICAL
        statusPill.setPadding(dp(m.pillPad), 0, dp(m.pillPad), 0)
        // Tap anywhere: quick settings. Long-press an icon: that Android settings page.
        val target = DashStatusPolicy.touchTargetPx(resources.displayMetrics.density)
        for ((key, action, name) in listOf(
            Triple("wifi", android.provider.Settings.ACTION_WIFI_SETTINGS, R.string.dash_qs_wifi),
            Triple("bt", android.provider.Settings.ACTION_BLUETOOTH_SETTINGS, R.string.dash_qs_bluetooth),
            Triple("net", TETHER_SETTINGS, R.string.dash_qs_hotspot),
            Triple("loc", android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS, R.string.dash_qs_location),
        )) {
            val iv = ImageView(context)
            statusIcons[key] = iv
            val cell = FrameLayout(context).apply {
                isClickable = true
                isLongClickable = true
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) foreground = rippleOrNull()
                contentDescription = context.getString(name)
                DashStyle.focusable(this, p, 22)
                minimumWidth = target
                minimumHeight = target
                setOnClickListener { sheet.open() }
                setOnLongClickListener { openSettingsPage(action); true }
                addView(iv, LayoutParams(dp(m.statusIcon), dp(m.statusIcon)).apply { gravity = Gravity.CENTER })
            }
            statusPill.addView(cell, LinearLayout.LayoutParams(target, LinearLayout.LayoutParams.MATCH_PARENT))
        }
        statusPill.setPadding(dp(m.pillPad / 2), 0, dp(m.pillPad / 2), 0)
        addView(statusGlass, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(m.pillH)).apply { leftMargin = dp(16) })
        buildEditBar()
        editGlass.visibility = GONE
        addView(editGlass, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(m.pillH)).apply { leftMargin = dp(16) })
    }

    private fun tickClock() {
        val before = listOf(clock.text.toString(), greeting.text.toString(), date.text.toString())
        val now = Date()
        val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
        clock.text = DateFormat.format(pattern, now)
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        greeting.setText(when (greetingFor(h)) {
            0 -> R.string.dash_good_morning
            1 -> R.string.dash_good_afternoon
            2 -> R.string.dash_good_evening
            else -> R.string.dash_good_night
        })
        date.text = DateFormat.format("EEEE, d MMMM", now)
        // Wider text here leaves less room for the weather and status pills.
        if (before != listOf(clock.text.toString(), greeting.text.toString(), date.text.toString())) post { fitBand() }
    }

    private fun setWeather(w: Weather?) {
        weatherPill.removeAllViews()
        if (w == null) { weatherGlass.visibility = GONE; return }
        weatherGlass.visibility = VISIBLE
        weatherPill.addView(ImageView(context).apply {
            setImageDrawable(tinted(OpenMeteo.icon(w.code, w.isDay), OpenMeteo.iconTint(w.code, p)))
            contentDescription = context.getString(OpenMeteo.name(w.code))
        }, LinearLayout.LayoutParams(dp(m.weatherIcon), dp(m.weatherIcon)))
        val now = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        now.addView(TextView(context).also { DashStyle.text(it, T.temp, m.temp, p.label); it.text = "${w.tempC}°" })
        placeView = null
        forecastViews.clear()
        placeText = listOfNotNull(w.place, OpenMeteo.CREDIT).joinToString(" \u00b7 ")
        now.addView(TextView(context).also { DashStyle.text(it, T.caption, m.caption, p.glassLabel2); it.text = placeText; placeView = it })
        weatherPill.addView(now, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        if (w.hours.isEmpty()) { post { fitBand() }; return }
        weatherPill.addView(View(context).apply { setBackgroundColor(p.separator); forecastViews += this },
            LinearLayout.LayoutParams(dp(1), dp(m.pillH - 24)).apply { leftMargin = dp(m.pillPad); rightMargin = dp(m.pillPad - 12) })
        val iconPx = dp(if (m === DashTokens.Regular) 22 else 18)
        fun line(style: DashTokens.TextStyle, sizeSp: Int, color: Int, value: String) = TextView(context).also {
            DashStyle.text(it, style, sizeSp, color)
            it.setSingleLine()
            it.gravity = Gravity.CENTER_HORIZONTAL
            it.text = value
        }
        val times = w.hours.map { line(T.caption, m.caption, p.glassLabel2, it.label) }
        val temps = w.hours.map { line(T.forecastValue, m.forecastValue, p.label, "${it.tempC}°") }
        // A large system font would push the temperature out of the pill: shrink the text to its height.
        val textHeight = times[0].lineHeight + temps[0].lineHeight
        val shrink = ForecastFit.textScale(textHeight, dp(m.pillH) - iconPx)
        if (shrink < 1f) for (t in times + temps) {
            val lineHeight = (t.lineHeight * shrink).toInt()
            t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.textSize * shrink)
            androidx.core.widget.TextViewCompat.setLineHeight(t, lineHeight)
        }
        // One width for every column, measured with the real fonts.
        val colW = ForecastFit.columnWidth(iconPx,
            (times.map { it.text.toString() } + ForecastFit.WIDEST_TIME).map { times[0].paint.measureText(it) } +
                (temps.map { it.text.toString() } + ForecastFit.WIDEST_TEMPS).map { temps[0].paint.measureText(it) })
        w.hours.forEachIndexed { i, h ->
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            fun row() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            col.addView(times[i], row())
            col.addView(ImageView(context).apply {
                setImageDrawable(tinted(OpenMeteo.icon(h.code, h.isDay), OpenMeteo.iconTint(h.code, p)))
                contentDescription = context.getString(OpenMeteo.name(h.code))
            }, LinearLayout.LayoutParams(iconPx, iconPx))
            col.addView(temps[i], row())
            forecastViews += col
            weatherPill.addView(col, LinearLayout.LayoutParams(colW, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        }
        post { fitBand() }
    }

    private var shownBt: DashStatusPolicy.Bluetooth? = null

    /** Radio states for the status pill and the Android Auto bar, read off the main thread. */
    private class Radios(val wifiOn: Boolean, val androidBt: Boolean?, val bt: DashStatusPolicy.Bluetooth, val netOn: Boolean, val locOn: Boolean, val wifiJoined: Boolean)

    private fun readRadios(androidBt: Boolean? = DeviceStatus.bluetoothEnabled()): Radios = Radios(
        wifiOn = DeviceStatus.wifiEnabled(context),
        androidBt = androidBt,
        bt = DashStatusPolicy.bluetooth(
            androidOn = androidBt == true,
            androidPhone = BluetoothHelper.phoneLinkState() == true,
            module = ModuleBluetooth.state,
        ),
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
                DashStatusPolicy.Look.ON -> onRes to p.glassLabel2
                DashStatusPolicy.Look.JOINED -> joinedRes to p.label
                DashStatusPolicy.Look.CONNECTED -> joinedRes to p.accent
                DashStatusPolicy.Look.PAUSED -> onRes to p.accent
            }
            statusIcons[key]?.setImageDrawable(tinted(res, color))
        }
        show("wifi", DashStatusPolicy.wifi(r.wifiOn, r.wifiJoined, paused), R.drawable.ic_sym_wifi, R.drawable.ic_dash_wifi_off, R.drawable.ic_sym_wifi_fill)
        show("bt", r.bt.look, R.drawable.ic_dash_bluetooth, R.drawable.ic_dash_bluetooth_disabled, R.drawable.ic_dash_bluetooth_fill)
        if (r.bt != shownBt) {
            shownBt = r.bt
            AppLog.i("Bluetooth icon: ${r.bt.look}, decided by ${r.bt.source}")
        }
        if (sheet.isOpen) sheet.refreshBluetooth(r.androidBt)
        show("net", DashStatusPolicy.onOff(r.netOn), R.drawable.ic_dash_sensors, R.drawable.ic_dash_sensors)
        show("loc", DashStatusPolicy.onOff(r.locOn), R.drawable.ic_dash_near_me_fill, R.drawable.ic_dash_location_off)
        statusPill.contentDescription = context.getString(R.string.dash_qs_title)
    }

    /** Hotspot & tethering page: not a public action, so the classic component, else wireless settings. */
    private fun openSettingsPage(action: String) {
        closeWindow(animate = false)
        if (action == android.provider.Settings.ACTION_BLUETOOTH_SETTINGS && ModuleBluetooth.state != ModuleBluetooth.State.NONE) { openBluetooth(); return }
        if (action != TETHER_SETTINGS) { DeviceStatus.openSettings(context, action); return }
        val tether = android.content.Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(tether) } catch (e: Exception) {
            DeviceStatus.openSettings(context, android.provider.Settings.ACTION_WIRELESS_SETTINGS)
        }
    }

    /** The maker's own Bluetooth app, which holds the phone on units with a separate module, else Android's settings. */
    private fun openBluetooth() {
        scope?.launch {
            val app = withContext(Dispatchers.IO) {
                try { DeviceStatus.makerBluetoothApp(context) } catch (e: Exception) {
                    AppLog.w("Bluetooth icon: cannot list apps: ${e.message}")
                    null
                }
            }
            AppLog.i("Bluetooth icon: long-press opens ${app?.let { "${it.label} (${it.packageName}/${it.activity})" } ?: "Android's Bluetooth settings, no maker app found"}")
            if (app == null || !DeviceStatus.openApp(context, app)) {
                DeviceStatus.openSettings(context, android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
            }
        }
    }

    private fun rippleOrNull(): android.graphics.drawable.Drawable? {
        val tv = android.util.TypedValue()
        if (!context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) return null
        return ContextCompat.getDrawable(context, tv.resourceId)
    }

    // ---------------------------------------------------------------- middle

    /** The song card across the whole middle row. */
    private fun buildMiddle(): GlassHost = onGlass(nowPlaying, m.radiusCard)

    // ---------------------------------------------------------------- phone bar

    private fun buildAaBar(): GlassHost {
        aaBar.orientation = LinearLayout.HORIZONTAL
        aaBar.gravity = Gravity.CENTER_VERTICAL
        aaBar.setPadding(dp(16), 0, dp(16), 0)
        aaBar.isClickable = true
        DashStyle.focusable(aaBar, p, 999)
        aaBar.setOnClickListener {
            closeWindow(animate = false)
            when (shownAa) {
                DashAaStatusPolicy.State.CONNECTED, DashAaStatusPolicy.State.CARPLAY, DashAaStatusPolicy.State.CARPLAY_CONNECTING -> hooks.onOpenProjection()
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
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0); setStroke(dp(1), p.label3) }
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }, LayoutParams(dp(m.aaIcon), dp(m.aaIcon)))
        aaDot.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.green); setStroke(dp(2), p.ring) }
        icoBox.addView(aaDot, LayoutParams(dp(14), dp(14)).apply { gravity = Gravity.BOTTOM or Gravity.END })
        aaBar.addView(icoBox, LinearLayout.LayoutParams(dp(m.aaIcon), dp(m.aaIcon)))
        val text = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        DashStyle.text(aaTitle, T.aaTitle, m.aaTitle, p.label)
        DashStyle.text(aaSub, T.date, m.date, p.glassLabel2)
        aaTitle.maxLines = 1
        aaTitle.ellipsize = TextUtils.TruncateAt.END
        aaSub.maxLines = 1
        aaSub.ellipsize = TextUtils.TruncateAt.END
        text.addView(aaTitle); text.addView(aaSub)
        aaBar.addView(text, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(16) })
        aaRight.orientation = LinearLayout.HORIZONTAL
        aaRight.gravity = Gravity.CENTER_VERTICAL
        aaBar.addView(aaRight, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        return onGlass(aaBar, 999)
    }

    private fun renderAa(state: DashAaStatusPolicy.State, phone: String? = null) {
        if (state == shownAa && phone == shownPhone) return
        shownAa = state
        shownPhone = phone
        aaRight.removeAllViews()
        aaDot.visibility = if (state == DashAaStatusPolicy.State.CONNECTED || state == DashAaStatusPolicy.State.CARPLAY) VISIBLE else GONE
        fitAaBar()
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
                addProgress()
            }
            DashAaStatusPolicy.State.CONNECTED -> {
                aaTitle.setText(R.string.dash_aa_connected); aaSub.text = listOfNotNull(context.getString(R.string.dash_aa_connected_sub), phone).joinToString(" - ")
                addOpenButton { closeWindow(animate = false); hooks.onOpenProjection() }
            }
            DashAaStatusPolicy.State.CARPLAY -> {
                aaTitle.setText(R.string.dash_aa_connected); aaSub.text = listOfNotNull(context.getString(R.string.projection_platform_carplay), phone).joinToString(" - ")
                addOpenButton { closeWindow(animate = false); hooks.onOpenProjection() }
            }
            DashAaStatusPolicy.State.CARPLAY_CONNECTING -> {
                aaTitle.setText(R.string.carplay_connecting); aaSub.setText(R.string.dash_carplay_connecting_sub)
                addProgress()
            }
        }
    }

    private fun addProgress() {
        aaRight.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
        }, LinearLayout.LayoutParams(dp(200), dp(6)))
    }

    private fun refreshSong() {
        val carPlay = hooks.carPlay() == CarPlayLive.State.CONNECTED
        nowPlaying.setSong(NowPlayingRepository.song.value, carPlay || App.provide(context).commManager.isConnected, carPlay)
    }

    private fun addOpenButton(onClick: () -> Unit) {
        aaRight.addView(FrameLayout(context).apply {
            background = DashStyle.pill(context, p.accent)
            isClickable = true
            setOnClickListener { onClick() }
            DashStyle.touchOnly(this)
            addView(ImageView(context).apply { setImageDrawable(tinted(R.drawable.ic_sym_chevron_right, DashTokens.hex(0x000000))) },
                LayoutParams(dp(28), dp(28)).apply { gravity = Gravity.CENTER })
        }, LinearLayout.LayoutParams(dp(80), dp(54)))
    }

    private fun chip(label: Int, iconRes: Int, onClick: () -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = DashStyle.pill(context, 0, p.label3)
        setPadding(dp(16), 0, dp(18), 0)
        isClickable = true
        DashStyle.focusable(this, p, 999)
        setOnClickListener { onClick() }
        addView(ImageView(context).apply { setImageDrawable(tinted(iconRes, p.glassLabel2)) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        addView(TextView(context).also { DashStyle.text(it, T.captionStrong, 17, p.glassLabel2); it.setText(label) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        minimumHeight = dp(48)
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // The app's own content keeps clear of the camera cutout, so the backdrop goes behind it.
        // Posted: that parent may still be going through its children to attach them.
        post {
            if (scope != null && backdrop.parent == null) (rootView.findViewById<View>(android.R.id.content) as? ViewGroup)
                ?.addView(backdrop, 0, ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        // The once-a-second loop keeps the time; only a time-zone change needs a nudge.
        ContextCompat.registerReceiver(context, timeReceiver,
            android.content.IntentFilter(android.content.Intent.ACTION_TIMEZONE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        weatherOn = null
        applyWeatherSetting()
        NowPlayingRepository.init(context)
        val comm = App.provide(context).commManager
        s.launch { WeatherRepository.weather.collect { setWeather(it) } }
        s.launch { NowPlayingRepository.song.collect { refreshSong() } }
        s.launch {
            while (isActive) {
                nowPlaying.tick()
                delay(100)
            }
        }
        s.launch {
            while (isActive) {
                // The vendor daemon serves one client: ask only while someone can see the icon.
                if (windowVisibility != VISIBLE) { delay(1_000); continue }
                delay(withContext(Dispatchers.IO) { ModuleBluetooth.poll { s.isActive && windowVisibility == VISIBLE } })
            }
        }
        s.launch {
            while (isActive) {
                val radios = withContext(Dispatchers.IO) { readRadios() }
                val before = shownAa
                val settings = App.provide(context).settings
                val showsWifi = settings.showsWifi()
                val connected = comm.isConnected
                val hotspot = if (connected) comm.wifiPeerIp?.let { withContext(Dispatchers.IO) { DeviceStatus.phoneHotspotName(context, it) } } else null
                val phone = if (connected) DashAaStatusPolicy.phoneName(hotspot, ConnectedPhone.model) else ConnectedPhone.iphone
                renderAa(DashAaStatusPolicy.state(
                    connected = connected,
                    paused = showsWifi && settings.wirelessPaused,
                    phoneHotspotServer = DashAaStatusPolicy.phoneHotspotServer(showsWifi, settings.wifiConnectionMode, settings.headunitServerNetwork),
                    wifiJoined = radios.wifiJoined,
                    stage = ConnectionStageTracker.stage.value,
                    carPlay = hooks.carPlay(),
                ), phone)
                if (before != shownAa) refreshSong()
                checkWindow()
                tickClock()
                applyWeatherSetting()
                refreshStatus(radios, showsWifi && settings.wirelessPaused)
                delay(1_000)
            }
        }
    }

    private var weatherOn: Boolean? = null

    /**
     * Follows the weather setting, and sends the location only while someone can see the weather.
     * Settings opens above this view, which stays attached, so it is read every second.
     */
    private fun applyWeatherSetting() {
        val on = App.provide(context).settings.dashboardWeather
        if (on != weatherOn && !on) WeatherRepository.clear(context)
        weatherOn = on
        if (on && windowVisibility == VISIBLE) WeatherRepository.start(context) else WeatherRepository.stop()
    }

    /** The head unit's time zone changed: make sure this process reads it, and redraw now. */
    private val timeReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: android.content.Intent?) {
            // The framework normally resets the zone too; this makes sure before the redraw.
            java.util.TimeZone.setDefault(null)
            AppLog.i("Dashboard: time zone is now ${java.util.TimeZone.getDefault().id}")
            tickClock()
        }
    }

    override fun onDetachedFromWindow() {
        try { context.unregisterReceiver(timeReceiver) } catch (e: Exception) { }
        scope?.cancel()
        scope = null
        (backdrop.parent as? ViewGroup)?.removeView(backdrop)
        WeatherRepository.stop()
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
        if (on) closeWindow(animate = false) // it would cover the app picker
        editing = on
        AppLog.i("Dashboard: edit mode ${if (on) "on" else "off"}")
        editGlass.visibility = if (on) VISIBLE else GONE
        statusGlass.visibility = if (on) GONE else VISIBLE
        showFavorites(shownApps, shownHasFree)
        post { fitBand() }
    }

    private fun buildEditBar() = editBar.apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(24), 0, dp(6), 0)
        addView(TextView(context).also { DashStyle.text(it, T.captionStrong, 17, p.label); it.setText(R.string.dash_drag_to_reorder) })
        addView(TextView(context).apply {
            DashStyle.text(this, T.captionStrong, 17, DashTokens.hex(0x000000))
            setText(R.string.dash_done)
            gravity = Gravity.CENTER
            background = DashStyle.pill(context, p.accent)
            setPadding(dp(24), 0, dp(24), 0)
            minWidth = dp(96)
            isClickable = true
            DashStyle.focusable(this, p, 999)
            setOnClickListener { setEditing(false) }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(if (m === DashTokens.Regular) 48 else 44)).apply { leftMargin = dp(16) })
    }

    /** Gentle rotation back and forth, like iOS edit mode. */
    private fun wiggle(v: View) {
        if (!DashStyle.animationsEnabled(context)) return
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
                        DashStyle.elevate(box, 8)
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
                    box.translationY = 0f; DashStyle.elevate(box, 0); box.scaleX = 1f; box.scaleY = 1f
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
