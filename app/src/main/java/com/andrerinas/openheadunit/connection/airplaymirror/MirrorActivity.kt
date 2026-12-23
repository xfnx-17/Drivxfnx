package com.andrerinas.openheadunit.connection.airplaymirror

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.app.SurfaceActivity
import com.andrerinas.openheadunit.connection.carplaybox.CarPlayBoxViewFit
import com.andrerinas.openheadunit.main.MainActivity
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Drivxfnx: the mirrored iPhone, full screen and letterboxed. It runs in the receiver's process.
 * Leaving it keeps the sound; the dashboard's phone bar opens it again.
 */
@RequiresApi(MirrorPolicy.MIN_SDK)
class MirrorActivity : SurfaceActivity(), SurfaceHolder.Callback {

    private lateinit var root: FrameLayout
    private lateinit var picture: SurfaceView
    private lateinit var cover: TextView
    private lateinit var home: Button
    private lateinit var gate: ParkedGate
    private var receiver: MirrorReceiver? = null
    private val hideHome = Runnable { home.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val live = MirrorService.current
        if (live == null || !live.mirroring.value) { finish(); return }
        receiver = live
        gate = newGate()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildViews()
        setContentView(root)
        hideBars()
        picture.holder.addCallback(this)
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) root.post { fit() }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goHome()
        })
        lifecycleScope.launch { live.mirroring.collect { if (!it) finish() } }
        lifecycleScope.launch { live.pictureSize.collect { fit() } }
        lifecycleScope.launch { while (isActive) { applyGate(); delay(500) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val before = this.intent
        setIntent(intent)
        if (receiver == null || onlyWhenParked(before) == onlyWhenParked(intent)) return
        gate = newGate()
        applyGate()
        stopSpeed()
        startSpeed()
    }

    private fun onlyWhenParked(from: Intent) = from.getBooleanExtra(MirrorLink.EXTRA_ONLY_WHEN_PARKED, true)
    private fun newGate() = ParkedGate(onlyWhenParked(intent))

    override fun onStart() {
        super.onStart()
        if (receiver == null) return
        receiver?.audio?.claimFocus()
        receiver?.screenShown(true)
        startSpeed()
    }

    override fun onStop() {
        stopSpeed()
        receiver?.screenShown(false)
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && receiver != null) hideBars()
    }

    // --- Picture ---

    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        receiver?.video?.setSurface(holder.surface)
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) { receiver?.video?.setSurface(null) }

    private fun fit() {
        val (w, h) = receiver?.pictureSize?.value ?: return
        val (vw, vh) = CarPlayBoxViewFit.size(root.width, root.height, w, h, Settings.VideoFitMode.CONTAIN)
        val lp = picture.layoutParams
        if (lp.width == vw && lp.height == vh) return
        lp.width = vw
        lp.height = vh
        picture.layoutParams = lp
    }

    // --- Parked rule ---

    private val speed = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            gate.onFix(if (location.hasSpeed()) location.speed * 3.6f else null, location.elapsedRealtimeNanos / 1_000_000)
            applyGate()
        }
        // Abstract before API 30: without these, old units crash when the provider changes.
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
        @Deprecated("Called below API 29 only")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    @SuppressLint("MissingPermission")
    private fun startSpeed() {
        if (!onlyWhenParked(intent)) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) { AppLog.w("MirrorActivity: no location permission, so the picture stays hidden"); return }
        try {
            locations().requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, speed)
        } catch (e: Exception) {
            AppLog.w("MirrorActivity: this unit gives no GPS speed: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopSpeed() = locations().removeUpdates(speed)
    private fun locations() = getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private fun applyGate() {
        val text = when (gate.verdict(SystemClock.elapsedRealtime())) {
            ParkedGate.Verdict.SHOW -> null
            ParkedGate.Verdict.DRIVING -> R.string.airplay_hidden_driving
            ParkedGate.Verdict.CHECKING -> R.string.airplay_hidden_checking
        }
        cover.visibility = if (text == null) View.GONE else View.VISIBLE
        if (text != null && cover.tag != text) { cover.tag = text; cover.setText(text) }
    }

    // --- Leaving ---

    /** Back to the dashboard. The iPhone keeps mirroring, so its sound goes on. */
    private fun goHome() {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }

    /** A tap or a turn of the knob brings the Home button up for a few seconds. */
    private fun showHome() {
        root.removeCallbacks(hideHome)
        home.visibility = View.VISIBLE
        home.requestFocus()
        root.postDelayed(hideHome, HOME_MS)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (receiver != null && event.action == KeyEvent.ACTION_DOWN && event.keyCode in NAVIGATION_KEYS) {
            val hidden = home.visibility != View.VISIBLE
            showHome()
            if (hidden) return true
        }
        return super.dispatchKeyEvent(event)
    }

    // --- Views ---

    private fun buildViews() {
        val match = FrameLayout.LayoutParams.MATCH_PARENT
        val wrap = FrameLayout.LayoutParams.WRAP_CONTENT
        fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK); setOnClickListener { showHome() } }
        picture = SurfaceView(this)
        root.addView(picture, FrameLayout.LayoutParams(match, match, Gravity.CENTER))
        cover = TextView(this).apply {
            setBackgroundColor(Color.BLACK)
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(dp(48), dp(48), dp(48), dp(48))
        }
        root.addView(cover, FrameLayout.LayoutParams(match, match))
        home = Button(this).apply {
            setText(R.string.airplay_go_home)
            textSize = 18f
            minHeight = dp(56)
            visibility = View.GONE
            setOnClickListener { goHome() }
        }
        root.addView(home, FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.START).apply { setMargins(dp(24), dp(24), 0, 0) })
        // Before the first frame, so a moving car never shows one.
        applyGate()
    }

    private fun hideBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        private const val HOME_MS = 5_000L
        private val NAVIGATION_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB,
        )
    }
}
