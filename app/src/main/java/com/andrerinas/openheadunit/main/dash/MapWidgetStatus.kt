package com.andrerinas.openheadunit.main.dash

import android.content.Context
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.HomeWidgets
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: the one lookup behind the map card, its Settings row and the exported log: is Google
 * Maps installed, does Play services work, which widgets does Google Maps offer here, and is one
 * bound. Every read is logged, so an exported log shows why "Add map" did or didn't appear.
 */
object MapWidgetStatus {

    const val MAPS_PACKAGE = "com.google.android.apps.maps"

    class Status(
        val mapsAppInstalled: Boolean,
        val playServicesOk: Boolean,
        /** Google Maps' widgets on this unit, Traffic first. */
        val mapsWidgets: List<HomeWidgets.Provider>,
        /** All widget providers on this unit, for the log. */
        val allWidgets: Int,
        val boundId: Int,
        val unavailable: DashMapPolicy.Unavailable?,
    )

    fun read(context: Context, why: String): Status {
        val settings = App.provide(context).settings
        val supported = HomeWidgets.supported()
        val installed = try { context.packageManager.getPackageInfo(MAPS_PACKAGE, 0); true } catch (e: Exception) { false }
        val gms = try {
            com.google.android.gms.common.GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(context) == com.google.android.gms.common.ConnectionResult.SUCCESS
        } catch (e: Throwable) { false }
        val all = HomeWidgets.providers(context)
        val maps = all.filter { it.info.provider.packageName == MAPS_PACKAGE }
        val order = DashMapPolicy.preferMap(maps.map { it.info.provider.className })
        val sorted = maps.sortedBy { order.indexOf(it.info.provider.className) }
        val unavailable = DashMapPolicy.unavailable(supported, installed, gms, sorted.size, settings.dashMapBindRefused)
        AppLog.i("MapWidget ($why): Google Maps ${if (installed) "installed" else "NOT installed or not visible"}, " +
            "Play services ${if (gms) "ok" else "NOT ok"}, widget providers on this unit: ${all.size}, " +
            "from Google Maps: ${sorted.size} " +
            sorted.joinToString(prefix = "[", postfix = "]") { "${it.label} (${it.info.provider.shortClassName})" } +
            ", bound id ${settings.dashMapWidgetId}, ${unavailable?.let { "unavailable: $it" } ?: "available"}")
        return Status(installed, gms, sorted, all.size, settings.dashMapWidgetId, unavailable)
    }

    fun reasonText(context: Context, u: DashMapPolicy.Unavailable): String = context.getString(when (u) {
        DashMapPolicy.Unavailable.OLD_ANDROID -> R.string.map_widget_old_android
        DashMapPolicy.Unavailable.NO_MAPS -> R.string.map_widget_no_maps
        DashMapPolicy.Unavailable.NO_PLAY_SERVICES -> R.string.map_widget_no_play_services
        DashMapPolicy.Unavailable.NO_WIDGETS -> R.string.map_widget_no_widgets
        DashMapPolicy.Unavailable.BIND_REFUSED -> R.string.map_widget_bind_refused
    })
}

/** Drivxfnx: Settings asked the home screen to pick the map widget (the home owns the widget dialogs). */
object MapWidgetRequest {
    @Volatile var pending = false
}
