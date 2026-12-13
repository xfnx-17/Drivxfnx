package com.andrerinas.openheadunit.utils

import android.appwidget.AppWidgetManager
import android.content.Context
import android.os.Build

/**
 * Drivxfnx: writes into an exported log which Google Maps widgets this unit has and how many of
 * each are bound in any host (the stock launcher included). A Maps widget bound while Drivxfnx
 * has none means another launcher shows Google Maps through a widget, not a system-only embed.
 */
object MapWidgetSnapshot {

    private const val MAPS = "com.google.android.apps.maps"

    fun log(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            AppLog.i("MapWidgetSnapshot: Android ${Build.VERSION.SDK_INT}, widgets not checked")
            return
        }
        try {
            val mgr = AppWidgetManager.getInstance(context)
            val maps = mgr.installedProviders.filter { it.provider.packageName == MAPS }
            if (maps.isEmpty()) {
                AppLog.i("MapWidgetSnapshot: Google Maps offers no widgets here (not installed or no widgets)")
            }
            for (info in maps) {
                val bound = mgr.getAppWidgetIds(info.provider)
                AppLog.i("MapWidgetSnapshot: ${info.provider.shortClassName} " +
                    "'${info.loadLabel(context.packageManager)}' min ${info.minWidth}x${info.minHeight}px, " +
                    "bound in any host: ${bound.size} ${bound.joinToString(prefix = "[", postfix = "]")}")
            }
            AppLog.i("MapWidgetSnapshot: Drivxfnx map card widget = ${Settings(context).dashMapWidgetId}")
        } catch (e: Exception) {
            AppLog.w("MapWidgetSnapshot: could not read widgets: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}
