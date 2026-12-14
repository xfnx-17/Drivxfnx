package com.andrerinas.openheadunit.utils

/**
 * Drivxfnx: whether the window pads itself for the on-screen keyboard.
 *
 * Car report (v0.2.9, Android 10): in Settings, after typing and closing the keyboard the whole list
 * vanished, leaving only the top bar. Below Android 11 the keyboard inset is emulated from the
 * system-window inset, and the update for a closed keyboard does not always arrive, so a bottom
 * padding the height of the keyboard stayed and squeezed the list to nothing. There the keyboard is
 * left to the window's adjustPan, which keeps the focused field in view without resizing anything.
 */
object KeyboardInsetPolicy {
    /** Android 11 (API 30) brought the real keyboard inset with a reliable hide. */
    fun padsForKeyboard(sdk: Int): Boolean = sdk >= 30
}
