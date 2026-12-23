package com.andrerinas.openheadunit

import android.content.Context

object App {
    val instance: Context? = null
    fun provide(context: Context): ProvidedApp = ProvidedApp

    object ProvidedApp {
        val nightOverlayState: Any? = null
    }
}
