package com.andrerinas.openheadunit.main.dash

import android.content.Context
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.HomeWidgets
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: the one lookup behind the map card, its Settings row and the exported log: is Google
 * Maps installed, which widgets does Google Maps offer here, and is one bound. Play services is
 * only logged: a widget is drawn by Google Maps itself and doesn't need this app to have it. Every read is logged, so an exported log shows why "Add map" did or didn't appear.
 */
object MapWidgetStatus {

    const val MAPS_PACKAGE = "com.google.android.apps.maps"

    class Status(
        val mapsAppInstalled: Boolean,
        /** Google Maps' widget providers on this unit, Traffic first (no icons loaded). */
        val mapsWidgets: List<android.appwidget.AppWidgetProviderInfo>,
        /** All widget providers on this unit, for the log. */
        val allWidgets: Int,
        val boundId: Int,
        val unavailable: DashMapPolicy.Unavailable?,
    )

    /** Cheap (no icons or labels unless logging). [log] false for a screen that reads it on every redraw. */
    fun read(context: Context, why: String, log: Boolean = true): Status {
        val settings = App.provide(context).settings
        val supported = HomeWidgets.supported()
        val installed = try { context.packageManager.getPackageInfo(MAPS_PACKAGE, 0); true } catch (e: Exception) { false }
        val all = if (supported) try {
            android.appwidget.AppWidgetManager.getInstance(context).installedProviders
        } catch (e: Exception) { emptyList() } else emptyList()
        val maps = all.filter { it.provider.packageName == MAPS_PACKAGE }
        val order = DashMapPolicy.preferMap(maps.map { it.provider.className })
        val sorted = maps.sortedBy { order.indexOf(it.provider.className) }
        val unavailable = DashMapPolicy.unavailable(supported, installed, sorted.size, settings.dashMapBindRefused)
        if (log) {
            val gms = try {
                com.google.android.gms.common.GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
            } catch (e: Throwable) { -1 }
            AppLog.i("MapWidget ($why): Google Maps ${if (installed) "installed" else "NOT installed or not visible"}, " +
                "Play services status $gms (0 = ok, not required), widget providers on this unit: ${all.size}, " +
                "from Google Maps: ${sorted.size} " +
                sorted.joinToString(prefix = "[", postfix = "]") { "${labelOf(context, it)} (${it.provider.shortClassName})" } +
                ", bound id ${settings.dashMapWidgetId}, ${unavailable?.let { "unavailable: $it" } ?: "available"}")
        }
        return Status(installed, sorted, all.size, settings.dashMapWidgetId, unavailable)
    }

    private fun labelOf(context: Context, info: android.appwidget.AppWidgetProviderInfo): String = try {
        if (HomeWidgets.supported()) info.loadLabel(context.packageManager) ?: "?" else "?"
    } catch (e: Exception) { "?" }

    /** Unbinds the map widget (Settings and the map card's long-press menu). */
    fun remove(context: Context) {
        val settings = App.provide(context).settings
        val id = settings.dashMapWidgetId
        if (id >= 0) HomeWidgets.forget(context, id)
        settings.dashMapWidgetId = -1
        AppLog.i("MapWidget: widget $id removed from the dashboard")
    }

    fun reasonText(context: Context, u: DashMapPolicy.Unavailable): String = context.getString(when (u) {
        DashMapPolicy.Unavailable.OLD_ANDROID -> R.string.map_widget_old_android
        DashMapPolicy.Unavailable.NO_MAPS -> R.string.map_widget_no_maps
        DashMapPolicy.Unavailable.NO_WIDGETS -> R.string.map_widget_no_widgets
        DashMapPolicy.Unavailable.BIND_REFUSED -> R.string.map_widget_bind_refused
    })
}

/**
 * Drivxfnx: Settings asked the home screen to pick the map widget (the home owns the widget
 * dialogs). Only honoured straight after, on the dashboard home: a request left behind (Settings
 * closed onto another screen) never pops the picker up later.
 */
object MapWidgetRequest {
    const val VALID_MS = 15_000L
    @Volatile private var requestedAtMs = 0L

    fun request(nowMs: Long) { requestedAtMs = nowMs }

    /** Whether to open the picker now; the request is used up either way. */
    fun take(nowMs: Long, dashboardShown: Boolean): Boolean {
        val at = requestedAtMs
        requestedAtMs = 0L
        return at > 0L && dashboardShown && nowMs - at in 0..VALID_MS
    }
}
