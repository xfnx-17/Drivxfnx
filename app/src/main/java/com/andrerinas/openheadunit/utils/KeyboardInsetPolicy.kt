package com.andrerinas.openheadunit.utils

/**
 * Drivxfnx: whether a window pads itself for the on-screen keyboard.
 *
 * Car report (v0.2.9, Android 10): in Settings, after typing and closing the keyboard the whole list
 * vanished, leaving only the top bar. The keyboard inset is emulated there, and the update for a
 * closed keyboard did not always arrive, so a bottom padding the height of the keyboard stayed and
 * squeezed the list to nothing. A window that asks for adjustPan (Settings) lets Android pan to the
 * focused field instead and never pads; adjustResize windows (the setup wizard) keep the padding.
 */
object KeyboardInsetPolicy {
    fun padsForKeyboard(adjustPan: Boolean): Boolean = !adjustPan
}
