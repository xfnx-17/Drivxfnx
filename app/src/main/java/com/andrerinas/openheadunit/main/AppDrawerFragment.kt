package com.andrerinas.openheadunit.main

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.AppDrawerTabsPolicy.Tab
import com.andrerinas.openheadunit.main.dash.BackdropView
import com.andrerinas.openheadunit.main.dash.DashStyle
import com.andrerinas.openheadunit.main.dash.DashTokens
import com.andrerinas.openheadunit.main.dash.Glass
import com.andrerinas.openheadunit.main.dash.GlassPolicy
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.HomeUiHelper
import com.andrerinas.openheadunit.utils.ToastUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppDrawerItem(
    val label: String,
    val packageName: String,
    val activityName: String,
    /** Set when this item is one of the app's shortcuts instead of the app itself. */
    val shortcutId: String? = null,
    /** For a shortcut, the name of the app it belongs to. */
    val appLabel: String? = null
) {
    /** Key of this item's icon in [AppDrawerCache], unique per app and per shortcut. */
    val iconKey: String
        get() = if (shortcutId == null) appIconKey else "$packageName/$shortcutId"

    /** Key of the owning app's icon, which a shortcut wears as its badge. */
    val appIconKey: String
        get() = "$packageName/$activityName"

    /** What a favorite slot stores for this item. */
    fun favoriteTarget(): FavoriteTarget =
        if (shortcutId == null) FavoriteTarget.App(packageName)
        else FavoriteTarget.Shortcut(packageName, shortcutId)
}

object AppDrawerCache {
    @Volatile
    var cachedApps: List<AppDrawerItem>? = null
    val iconCache = LruCache<String, Drawable>(150)

    fun invalidate() {
        cachedApps = null
        iconCache.evictAll()
    }
}

class AppDrawerFragment : DialogFragment() {

    companion object {
        private const val TAG = "AppDrawerFragment"
        private const val ARG_FAVORITE_SLOT = "favorite_slot"
        private const val STATE_TAB = "drawer_tab"

        /** Opens the drawer to choose the app for one of the home screen's favorite slots. */
        fun pickFavoriteArgs(slot: Int) = Bundle().apply { putInt(ARG_FAVORITE_SLOT, slot) }

        private const val ARG_PICK_REQUEST_KEY = "pick_request_key"
        private const val RESULT_TARGET = "target"

        /**
         * Opens the drawer to choose an app or shortcut for an action. The choice comes back as a
         * fragment result under [requestKey]; read it with [pickedTarget].
         */
        fun pickActionArgs(requestKey: String) = Bundle().apply { putString(ARG_PICK_REQUEST_KEY, requestKey) }

        fun pickedTarget(result: Bundle): FavoriteTarget? =
            result.getString(RESULT_TARGET)?.let { FavoriteAppsPolicy.decode(it).first() }
                ?.takeIf { it != FavoriteTarget.Empty }

        /** @return false when the package has no launcher entry or refused to start. */
        fun launchPackage(context: Context, packageName: String): Boolean {
            return try {
                val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: Exception) {
                AppLog.e(TAG, "Launch failed for $packageName", e)
                false
            }
        }

        fun preload(context: Context) {
            if (AppDrawerCache.cachedApps != null) return
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    queryInstalledApps(context.applicationContext)
                } catch (e: Exception) {
                    AppLog.w(TAG, "Preload failed", e)
                }
            }
        }

        fun invalidateCache() {
            AppDrawerCache.invalidate()
        }

        internal fun queryInstalledApps(context: Context): List<AppDrawerItem> {
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(mainIntent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(mainIntent, 0)
            }

            val ownPackage = context.packageName
            val appsList = resolved.mapNotNull { resolveInfo ->
                val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
                val pkg = activityInfo.packageName
                if (pkg == ownPackage) null
                else {
                    val label = resolveInfo.loadLabel(pm).toString().trim()
                    val displayLabel = if (label.isNullOrEmpty()) activityInfo.name else label
                    AppDrawerItem(
                        label = displayLabel,
                        packageName = pkg,
                        activityName = activityInfo.name
                    )
                }
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })

            // A shortcut belongs to its app, so it is listed right under it. Only the first
            // launcher activity of a package carries them, so they never show twice. Empty
            // outside launcher mode, where the shortcuts cannot be read.
            val shortcuts = LauncherShortcuts.allByPackage(context)
            val withShortcuts = mutableListOf<AppDrawerItem>()
            val seen = mutableSetOf<String>()
            for (item in appsList) {
                withShortcuts.add(item)
                if (!seen.add(item.packageName)) continue
                for (shortcut in shortcuts[item.packageName].orEmpty()) {
                    withShortcuts.add(
                        AppDrawerItem(
                            label = shortcut.label,
                            packageName = item.packageName,
                            activityName = item.activityName,
                            shortcutId = shortcut.shortcutId,
                            appLabel = item.label
                        )
                    )
                }
            }

            AppDrawerCache.cachedApps = withShortcuts
            return withShortcuts
        }

        /** The icon of an app or one of its shortcuts, or null when the package is gone. */
        internal fun iconFor(context: Context, item: AppDrawerItem): Drawable? {
            if (item.shortcutId != null) {
                LauncherShortcuts.icon(context, item.packageName, item.shortcutId)?.let { return it }
            }
            val pm = context.packageManager
            return try {
                pm.getActivityIcon(ComponentName(item.packageName, item.activityName))
            } catch (_: Exception) {
                try {
                    pm.getApplicationIcon(item.packageName)
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    /** Everything the last query returned; the grid shows the part [chosenTab] asks for. */
    private var allItems: List<AppDrawerItem> = emptyList()
    private var chosenTab = Tab.APPS

    // Drivxfnx: the drawer in the dashboard's style, built in code, on the same backdrop as Home.
    private var query = ""
    private var showHidden = false
    private var rows: List<AppDrawerListPolicy.Row> = emptyList()
    private var columns = 6
    private var picking = false
    private var refreshOnResume = false
    private var adapter: DrawerAdapter? = null
    private var grid: RecyclerView? = null
    private var letterStrip: LinearLayout? = null
    private var segments: View? = null
    private var segApps: TextView? = null
    private var segShortcuts: TextView? = null
    private var emptyView: TextView? = null
    private var progress: ProgressBar? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NORMAL, R.style.AppTheme_Fullscreen)
        chosenTab = savedInstanceState?.getString(STATE_TAB)
            ?.let { name -> Tab.values().firstOrNull { it.name == name } } ?: Tab.APPS
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, chosenTab.name)
    }

    override fun onDestroyView() {
        adapter = null
        grid = null
        letterStrip = null
        segments = null
        segApps = null
        segShortcuts = null
        emptyView = null
        progress = null
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        )
        if (dialog != null) {
            view?.let { applyHudMirroring(it) }
        }
    }

    override fun onResume() {
        super.onResume()
        // Back from an uninstall or App info: the list may have changed.
        if (refreshOnResume) {
            refreshOnResume = false
            AppDrawerCache.invalidate()
            loadApps()
        }
    }

    private fun applyHudMirroring(view: View) {
        val ctx = context ?: return
        val appSettings = App.provide(ctx).settings
        val mirror = if (appSettings.hudMirroring) -1.0f else 1.0f
        dialog?.window?.let { win ->
            val root = win.findViewById<View>(android.R.id.content) ?: win.decorView
            root.scaleX = mirror
        } ?: run {
            view.scaleX = mirror
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val favoriteSlot = arguments?.getInt(ARG_FAVORITE_SLOT, -1) ?: -1
        val pickRequestKey = arguments?.getString(ARG_PICK_REQUEST_KEY)
        picking = favoriteSlot >= 0 || pickRequestKey != null

        val look = DrawerLook(DashTokens.palette(DashStyle.isNight(ctx)), BackdropView(ctx, DashStyle.isNight(ctx)))
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(16), dp(8))
            // Keeps the search field from taking focus (and the keyboard) on open.
            isFocusableInTouchMode = true
        }

        // Header: back, title, search, Apps / Shortcuts.
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val back = FrameLayout(ctx).apply {
            background = ripple(ctx, 999)
            isClickable = true
            DashStyle.focusable(this, look.palette, 999)
            contentDescription = getString(R.string.back)
            setOnClickListener { closeDrawer() }
            addView(ImageView(ctx).apply {
                setImageDrawable(DashStyle.tinted(ctx, R.drawable.ic_sym_arrow_back, DRAWER_TEXT))
            }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        }
        header.addView(look.glass(back, 999), LinearLayout.LayoutParams(dp(64), dp(64)))
        // Everything lies inside the root, so arrow keys (rotary) would never find a way out of it.
        root.setOnKeyListener { _, key, event ->
            event.action == KeyEvent.ACTION_DOWN && key in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && back.requestFocus()
        }
        header.addView(TextView(ctx).apply {
            DashStyle.text(this, DashTokens.Type.title, 28, DRAWER_TEXT)
            setText(if (picking) R.string.home_choose_favorite_app else R.string.apps)
            maxLines = 1
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(16) })

        val search = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(20), 0)
            addView(ImageView(ctx).apply {
                setImageDrawable(DashStyle.tinted(ctx, R.drawable.ic_sym_search, DRAWER_TEXT2))
            }, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(EditText(ctx).apply {
                background = null
                setTextColor(DRAWER_TEXT)
                setHintTextColor(DRAWER_HINT)
                setHint(R.string.drawer_search_hint)
                textSize = 18f
                typeface = DashStyle.typeface(ctx, R.font.inter, 400)
                isSingleLine = true
                imeOptions = EditorInfo.IME_ACTION_SEARCH
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                    override fun afterTextChanged(e: Editable?) {
                        query = e?.toString().orEmpty()
                        render()
                        grid?.scrollToPosition(0)
                    }
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = dp(12) })
        }
        header.addView(look.glass(search, 999), LinearLayout.LayoutParams(0, dp(56), 1f).apply { leftMargin = dp(24); rightMargin = dp(16) })

        val seg = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        fun segment(text: Int, tab: Tab) = TextView(ctx).apply {
            DashStyle.text(this, DashTokens.Type.captionStrong, 17, DRAWER_HINT)
            setText(text)
            gravity = Gravity.CENTER
            minWidth = dp(128)
            setPadding(dp(20), 0, dp(20), 0)
            isClickable = true
            DashStyle.focusable(this, look.palette, 999)
            setOnClickListener {
                if (chosenTab != tab) {
                    chosenTab = tab
                    grid?.scrollToPosition(0)
                    render()
                }
            }
        }
        segApps = segment(R.string.apps, Tab.APPS).also { seg.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
        segShortcuts = segment(R.string.app_drawer_tab_shortcuts, Tab.SHORTCUTS).also { seg.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
        val segGlass = look.glass(seg, 999)
        segGlass.visibility = View.GONE
        segments = segGlass
        header.addView(segGlass, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)))
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Body: the grid, the A-Z strip on the right, loading and empty states.
        val body = FrameLayout(ctx)
        val widthDp = resources.configuration.screenWidthDp
        columns = AppDrawerListPolicy.columns(widthDp - 24 - 16 - STRIP_DP)
        val rv = RecyclerView(ctx).apply {
            clipToPadding = false
            setPadding(0, dp(8), dp(STRIP_DP), dp(16))
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val lm = GridLayoutManager(ctx, columns)
        lm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (rows.getOrNull(position) is AppDrawerListPolicy.Row.Tile) 1 else columns
        }
        rv.layoutManager = lm
        val a = DrawerAdapter(
            look,
            viewLifecycleOwner.lifecycleScope,
            onItemClick = { app ->
                when {
                    pickRequestKey != null -> pickForAction(pickRequestKey, app)
                    favoriteSlot >= 0 -> pickFavorite(favoriteSlot, app)
                    else -> launchApp(app)
                }
            },
            onItemLongClick = { app, hidden -> if (!picking) showItemActions(app, hidden) },
            onToggleHidden = { showHidden = !showHidden; render() },
        )
        rv.adapter = a
        adapter = a
        grid = rv
        body.addView(rv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val strip = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
        }
        letterStrip = strip
        body.addView(strip, FrameLayout.LayoutParams(dp(STRIP_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

        progress = ProgressBar(ctx).apply {
            indeterminateTintList = ColorStateList.valueOf(DRAWER_ACCENT)
            visibility = View.GONE
        }
        body.addView(progress, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        emptyView = TextView(ctx).apply {
            DashStyle.text(this, DashTokens.Type.body, 18, DRAWER_TEXT2)
            visibility = View.GONE
        }
        body.addView(emptyView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(16) })
        // The backdrop stands still behind everything, also while the tiles scroll.
        return FrameLayout(ctx).apply {
            addView(look.backdrop, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // If list is cached, display immediately without waiting for query
        val cached = AppDrawerCache.cachedApps
        if (cached != null) {
            showItems(cached)
            warmupIcons(cached)
        } else {
            progress?.visibility = View.VISIBLE
        }
        loadApps()
    }

    /** Query in background to populate (or update) the app list. */
    private fun loadApps() {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val apps = try {
                queryInstalledApps(requireContext().applicationContext)
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed to query launcher apps", e)
                emptyList()
            }
            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                progress?.visibility = View.GONE
                showItems(apps)
                warmupIcons(apps)
            }
        }
    }

    private fun showItems(items: List<AppDrawerItem>) {
        allItems = items
        render()
    }

    private fun hiddenApps(): Set<String> = App.provide(requireContext()).settings.drawerHiddenApps

    /** Fills the grid for the current tab, search and hidden-apps choice. */
    @SuppressLint("NotifyDataSetChanged")
    private fun render() {
        if (!isAdded) return
        val tab = AppDrawerTabsPolicy.effectiveTab(chosenTab, allItems)
        chosenTab = tab
        segments?.visibility = if (AppDrawerTabsPolicy.tabsShown(allItems)) View.VISIBLE else View.GONE
        styleSegment(segApps, tab == Tab.APPS)
        styleSegment(segShortcuts, tab == Tab.SHORTCUTS)
        rows = AppDrawerListPolicy.rows(tab, allItems, query, hiddenApps(), showHidden)
        adapter?.submit(rows)
        val tiles = rows.count { it is AppDrawerListPolicy.Row.Tile }
        emptyView?.apply {
            // Not while the hidden-apps toggle is the only row: that row is the way back.
            val onlyToggle = rows.any { it is AppDrawerListPolicy.Row.HiddenToggle }
            visibility = if (tiles == 0 && !onlyToggle && progress?.visibility != View.VISIBLE) View.VISIBLE else View.GONE
            setText(if (query.isBlank()) R.string.no_apps_found else R.string.drawer_no_match)
        }
        renderLetters(AppDrawerListPolicy.showsLetterStrip(tab, query, tiles, columns))
    }

    private fun styleSegment(v: TextView?, on: Boolean) {
        v ?: return
        v.background = if (on) DashStyle.pill(v.context, DRAWER_ACCENT) else null
        v.setTextColor(if (on) DRAWER_BG else DRAWER_HINT)
    }

    /** A-Z on the right: tap or drag to jump to the first app of a letter. */
    @SuppressLint("ClickableViewAccessibility")
    private fun renderLetters(show: Boolean) {
        val strip = letterStrip ?: return
        strip.removeAllViews()
        if (!show) { strip.visibility = View.GONE; return }
        val index = AppDrawerListPolicy.letterIndex(rows)
        val letters = index.keys.toList()
        for (c in letters) {
            strip.addView(TextView(strip.context).apply {
                DashStyle.text(this, DashTokens.Type.captionStrong, 14, DRAWER_TEXT2)
                text = c.toString()
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        strip.visibility = View.VISIBLE
        strip.setOnTouchListener { v, ev ->
            if (letters.isEmpty() || v.height <= 0) return@setOnTouchListener false
            val i = (ev.y / v.height * letters.size).toInt().coerceIn(0, letters.size - 1)
            index[letters[i]]?.let { (grid?.layoutManager as? GridLayoutManager)?.scrollToPositionWithOffset(it, 0) }
            for (k in 0 until strip.childCount) {
                (strip.getChildAt(k) as TextView).setTextColor(if (k == i && ev.actionMasked != MotionEvent.ACTION_UP && ev.actionMasked != MotionEvent.ACTION_CANCEL) DRAWER_ACCENT else DRAWER_TEXT2)
            }
            true
        }
    }

    private fun closeDrawer() {
        if (dialog != null) {
            try {
                dismissAllowingStateLoss()
            } catch (_: Exception) {
                dismiss()
            }
        } else {
            try {
                if (!findNavController().popBackStack()) {
                    dismissAllowingStateLoss()
                }
            } catch (_: Exception) {
                try {
                    dismissAllowingStateLoss()
                } catch (_: Exception) {}
            }
        }
    }

    private fun warmupIcons(apps: List<AppDrawerItem>) {
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val ctx = context?.applicationContext ?: return@launch
            for (item in apps.take(40)) {
                if (AppDrawerCache.iconCache.get(item.iconKey) != null) continue
                val icon = iconFor(ctx, item) ?: continue
                AppDrawerCache.iconCache.put(item.iconKey, icon)
            }
        }
    }

    private fun pickForAction(requestKey: String, item: AppDrawerItem) {
        parentFragmentManager.setFragmentResult(
            requestKey,
            Bundle().apply { putString(RESULT_TARGET, FavoriteAppsPolicy.encode(listOf(item.favoriteTarget()))) }
        )
        closeDrawer()
    }

    private fun pickFavorite(slot: Int, item: AppDrawerItem) {
        val settings = App.provide(requireContext()).settings
        settings.homeFavoriteApps =
            FavoriteAppsPolicy.place(settings.homeFavoriteApps, slot, item.favoriteTarget())
        closeDrawer()
    }

    /** Long press: Add to rail, App info, Hide or Show in drawer, Uninstall (apps the user installed). */
    private fun showItemActions(item: AppDrawerItem, hidden: Boolean) {
        val ctx = requireContext()
        val isApp = item.shortcutId == null
        val actions = mutableListOf(
            HomeActionDialog.Action(getString(R.string.drawer_add_to_rail), null, R.drawable.ic_dash_add, destructive = false) { addToRail(item) },
            HomeActionDialog.Action(getString(R.string.drawer_app_info), null, R.drawable.ic_sym_info, destructive = false) { openAppInfo(item.packageName) },
        )
        if (isApp) {
            actions += HomeActionDialog.Action(
                getString(if (hidden) R.string.drawer_unhide else R.string.drawer_hide), null,
                R.drawable.ic_dash_remove, destructive = false,
            ) { toggleHidden(item) }
            if (canUninstall(ctx, item.packageName)) {
                actions += HomeActionDialog.Action(getString(R.string.drawer_uninstall), null, R.drawable.ic_home_delete, destructive = true) {
                    uninstall(item.packageName)
                }
            }
        }
        HomeActionDialog.show(ctx, item.label, actions, HomeUiHelper.palette(ctx, HomeThemePolicy.Mode.DARK))
    }

    private fun addToRail(item: AppDrawerItem) {
        val ctx = context ?: return
        val settings = App.provide(ctx).settings
        // The classic home shows only its first slots; the dashboard rail shows them all.
        val visible = if (settings.homeDashboard) FavoriteAppsPolicy.SLOT_COUNT else FavoriteAppsPolicy.CLASSIC_SLOTS
        val updated = FavoriteAppsPolicy.add(settings.homeFavoriteApps, item.favoriteTarget(), visible)
        if (updated == null) {
            // Not in a visible slot, or add() would have kept it: it sits in one only the dashboard shows.
            val stored = item.favoriteTarget() in settings.homeFavoriteApps
            ToastUtils.showToast(ctx, getString(if (stored) R.string.favorites_full_stored_n else R.string.favorites_full_n, visible), Toast.LENGTH_LONG)
        } else {
            settings.homeFavoriteApps = updated
        }
    }

    private fun toggleHidden(item: AppDrawerItem) {
        val settings = App.provide(requireContext()).settings
        val key = AppDrawerListPolicy.hideKey(item)
        settings.drawerHiddenApps = if (key in settings.drawerHiddenApps) settings.drawerHiddenApps - key else settings.drawerHiddenApps + key
        AppLog.i("$TAG: drawer: ${item.packageName} ${if (key in settings.drawerHiddenApps) "hidden" else "shown"}")
        render()
    }

    private fun openAppInfo(packageName: String) {
        try {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            refreshOnResume = true
        } catch (e: Exception) {
            AppLog.w(TAG, "App info failed for $packageName", e)
        }
    }

    private fun canUninstall(ctx: Context, packageName: String): Boolean = try {
        val info = ctx.packageManager.getApplicationInfo(packageName, 0)
        AppDrawerListPolicy.canUninstall(
            isSystem = info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
            isOwnApp = packageName == ctx.packageName,
        )
    } catch (e: Exception) {
        false
    }

    private fun uninstall(packageName: String) {
        try {
            @Suppress("DEPRECATION")
            startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null)))
            refreshOnResume = true
        } catch (e: Exception) {
            AppLog.w(TAG, "Uninstall failed for $packageName", e)
        }
    }

    private fun launchApp(item: AppDrawerItem) {
        // A shortcut that no longer resolves falls through to the app itself.
        val shortcutId = item.shortcutId
        if (shortcutId != null &&
            LauncherShortcuts.launch(requireContext(), item.packageName, shortcutId)) {
            closeDrawer()
            return
        }

        val comp = ComponentName(item.packageName, item.activityName)
        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = comp
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }

        var launched = false
        try {
            startActivity(launchIntent)
            launched = true
        } catch (e: Exception) {
            AppLog.w(TAG, "Direct launch failed for $comp, trying getLaunchIntentForPackage fallback", e)
            launched = launchPackage(requireContext(), item.packageName)
        }

        if (launched) {
            closeDrawer()
        }
    }
}

/** Tiles, group headers and the hidden-apps toggle, built in code in the dashboard's style. */
internal class DrawerAdapter(
    private val look: DrawerLook,
    private val coroutineScope: CoroutineScope,
    private val onItemClick: (AppDrawerItem) -> Unit,
    private val onItemLongClick: (AppDrawerItem, Boolean) -> Unit,
    private val onToggleHidden: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var rows: List<AppDrawerListPolicy.Row> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(newRows: List<AppDrawerListPolicy.Row>) {
        rows = newRows
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is AppDrawerListPolicy.Row.Tile -> 0
        is AppDrawerListPolicy.Row.Header -> 1
        is AppDrawerListPolicy.Row.HiddenToggle -> 2
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder = when (viewType) {
        // Only the real lens is worth a glass view per tile; it draws on the GPU.
        0 -> TileHolder(parent.context, LinearLayout(parent.context), Glass.tier(parent.context) == GlassPolicy.Tier.FULL)
        1 -> HeaderHolder(parent.context)
        else -> ToggleHolder(parent.context)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is AppDrawerListPolicy.Row.Tile -> (holder as TileHolder).bind(row.item, row.hidden)
            is AppDrawerListPolicy.Row.Header -> (holder as HeaderHolder).bind(row.title)
            is AppDrawerListPolicy.Row.HiddenToggle -> (holder as ToggleHolder).bind(row)
        }
    }

    private class HeaderHolder(ctx: Context) : RecyclerView.ViewHolder(TextView(ctx)) {
        init {
            val d = ctx.resources.displayMetrics.density
            (itemView as TextView).apply {
                DashStyle.text(this, DashTokens.Type.head, 20, DRAWER_TEXT)
                setPadding((10 * d).toInt(), (20 * d).toInt(), 0, (6 * d).toInt())
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }
        fun bind(title: String) { (itemView as TextView).text = title }
    }

    private inner class ToggleHolder(ctx: Context) : RecyclerView.ViewHolder(FrameLayout(ctx)) {
        private val pill = TextView(ctx)
        init {
            val d = ctx.resources.displayMetrics.density
            itemView.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            itemView.setPadding(0, (16 * d).toInt(), 0, (8 * d).toInt())
            DashStyle.text(pill, DashTokens.Type.captionStrong, 17, DRAWER_TEXT)
            pill.gravity = Gravity.CENTER
            pill.minHeight = (56 * d).toInt()
            pill.setPadding((28 * d).toInt(), 0, (28 * d).toInt(), 0)
            pill.background = ripple(ctx, 999)
            pill.isClickable = true
            DashStyle.focusable(pill, look.palette, 999)
            pill.setOnClickListener { onToggleHidden() }
            (itemView as FrameLayout).addView(look.glass(pill, 999), FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        fun bind(row: AppDrawerListPolicy.Row.HiddenToggle) {
            pill.text = if (row.showing) pill.context.getString(R.string.drawer_hide_hidden)
                else pill.context.getString(R.string.drawer_show_hidden, row.count)
        }
    }

    /** [tile] is the app's tile; on library glass the item is the glass around it. */
    private inner class TileHolder(ctx: Context, private val tile: LinearLayout, private val glass: Boolean) :
        RecyclerView.ViewHolder(if (glass) look.glass(tile, TILE_RADIUS) else tile) {
        private val ivIcon = ImageView(ctx)
        private val ivBadge = ImageView(ctx)
        private val tvName = TextView(ctx)

        init {
            val d = ctx.resources.displayMetrics.density
            fun px(v: Int) = (v * d).toInt()
            tile.apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(px(8), px(16), px(8), px(12))
                minimumHeight = px(140)
                background = if (glass) ripple(ctx, TILE_RADIUS) else ripple(ctx, TILE_RADIUS, Glass.plain(ctx, look.palette, TILE_RADIUS))
                isClickable = true
                DashStyle.focusable(this, look.palette, TILE_RADIUS)
            }
            itemView.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(px(6), px(6), px(6), px(6)) }
            val box = FrameLayout(ctx)
            box.addView(ivIcon, FrameLayout.LayoutParams(px(52), px(52), Gravity.CENTER))
            box.addView(ivBadge, FrameLayout.LayoutParams(px(24), px(24), Gravity.BOTTOM or Gravity.END))
            tile.addView(box, LinearLayout.LayoutParams(px(68), px(68)))
            DashStyle.text(tvName, DashTokens.Type.railLabel, 15, DRAWER_TEXT)
            tvName.gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            tvName.minLines = 2
            tvName.maxLines = 2
            tvName.ellipsize = TextUtils.TruncateAt.END
            tile.addView(tvName, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(10) })
        }

        fun bind(item: AppDrawerItem, hidden: Boolean) {
            tvName.text = item.label
            itemView.alpha = if (hidden) 0.45f else 1f
            tile.contentDescription = item.appLabel?.let { "${item.label}, $it" } ?: item.label
            bindBadge(item)
            val itemKey = item.iconKey
            ivIcon.tag = itemKey

            val cachedIcon = AppDrawerCache.iconCache.get(itemKey)
            if (cachedIcon != null) {
                ivIcon.alpha = 1.0f
                ivIcon.setImageDrawable(cachedIcon)
            } else {
                ivIcon.setImageDrawable(DashStyle.tinted(itemView.context, R.drawable.ic_apps, DRAWER_TEXT2))
                ivIcon.alpha = 0.4f
                coroutineScope.launch(Dispatchers.IO) {
                    val icon = AppDrawerFragment.iconFor(itemView.context.applicationContext, item)
                    if (icon != null) {
                        AppDrawerCache.iconCache.put(itemKey, icon)
                        withContext(Dispatchers.Main) {
                            if (ivIcon.tag == itemKey) {
                                ivIcon.alpha = 1.0f
                                ivIcon.setImageDrawable(icon)
                            }
                        }
                    }
                }
            }
            tile.setOnClickListener { onItemClick(item) }
            tile.setOnLongClickListener {
                onItemLongClick(item, hidden)
                true
            }
        }

        /** The badge is drawn at another size than the app's own tile, so it gets its own copy. */
        private fun ownCopy(icon: Drawable): Drawable = icon.constantState?.newDrawable()?.mutate() ?: icon

        /** A shortcut wears its app's icon, so two "Search" tiles say which app they open. */
        private fun bindBadge(item: AppDrawerItem) {
            if (item.shortcutId == null) {
                ivBadge.visibility = View.GONE
                return
            }
            ivBadge.visibility = View.VISIBLE
            val appKey = item.appIconKey
            ivBadge.tag = appKey
            val cached = AppDrawerCache.iconCache.get(appKey)
            if (cached != null) {
                ivBadge.setImageDrawable(ownCopy(cached))
                return
            }
            ivBadge.setImageDrawable(AppCompatResources.getDrawable(itemView.context, R.drawable.ic_shortcut_badge))
            coroutineScope.launch(Dispatchers.IO) {
                val icon = AppDrawerFragment.iconFor(itemView.context.applicationContext, item.copy(shortcutId = null))
                    ?: return@launch
                AppDrawerCache.iconCache.put(appKey, icon)
                withContext(Dispatchers.Main) {
                    if (ivBadge.tag == appKey) ivBadge.setImageDrawable(ownCopy(icon))
                }
            }
        }
    }
}

// Drivxfnx drawer colors: dark charcoal, off-white, orange accent (same in day and night: the backdrop is always dark).
internal val DRAWER_BG = DashTokens.hex(0x111418)
internal val DRAWER_TEXT = DashTokens.hex(0xF3F5F8)
internal val DRAWER_TEXT2 = DashTokens.rgba(243, 245, 248, 0.62)
/** On glass, where [DRAWER_TEXT2] is too faint: the search hint, and the tab that isn't chosen. */
internal val DRAWER_HINT = DashTokens.rgba(243, 245, 248, 0.85)
internal val DRAWER_ACCENT = DashTokens.hex(0xFF6B2C)
private const val STRIP_DP = 36
private const val TILE_RADIUS = 20

/** The day or night colours of the drawer's glass, and the backdrop it all stands on. */
internal class DrawerLook(val palette: DashTokens.Palette, val backdrop: BackdropView) {
    fun glass(content: View, radiusDp: Int) = Glass.wrap(content, palette, radiusDp, backdrop)
}

/** Press feedback inside the glass's shape; [content] is drawn under it. */
private fun ripple(ctx: Context, radiusDp: Int, content: Drawable? = null): Drawable? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) content else RippleDrawable(ColorStateList.valueOf(DashTokens.Night.select), content, GradientDrawable().apply {
        cornerRadius = DashStyle.dp(ctx, radiusDp.toFloat())
        setColor(DashTokens.hex(0xFFFFFF))
    })
