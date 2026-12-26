package com.andrerinas.openheadunit.aap

/** Drivxfnx: what the phone in the current Android Auto session says it is. */
object ConnectedPhone {
    /** The brand or model from the phone's first request, as sent. Null until it came. */
    @Volatile var model: String? = null

    /** The name of the iPhone in the current CarPlay session, as its owner wrote it. Null until it came. Shown only, never logged or saved. */
    @Volatile var iphone: String? = null
        set(value) { field = value?.trim()?.takeIf { it.isNotEmpty() } }
}
