package com.andrerinas.openheadunit.aap

/** Drivxfnx: what the phone in the current Android Auto session says it is. */
object ConnectedPhone {
    /** The brand or model from the phone's first request, as sent. Null until it came. */
    @Volatile var model: String? = null
}
