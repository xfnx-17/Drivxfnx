package com.andrerinas.openheadunit.utils

/**
 * Drivxfnx: which installed app is the head unit maker's own Bluetooth app (the one that holds the
 * phone for calls and music on units with a separate module). Its package differs per maker, so it
 * is recognised by name. Pure, so every case is a unit test.
 */
object BluetoothAppPolicy {

    data class App(val packageName: String, val label: String, val activity: String = "")

    private val SEGMENTS = setOf("bt", "bluetooth", "btphone", "btcall", "btapp")
    /** Android's own Bluetooth screens, which is where the fallback goes anyway. */
    private val ANDROID = setOf("com.android.settings", "com.android.bluetooth", "com.google.android.bluetooth")

    /** The maker's Bluetooth app among [systemApps] (preinstalled, with a launcher entry), or null. */
    fun pick(systemApps: List<App>): App? {
        val apps = systemApps.filter { it.packageName !in ANDROID }
        return apps.firstOrNull { it.packageName.lowercase(java.util.Locale.US).split('.').any { s -> s in SEGMENTS } }
            ?: apps.firstOrNull { it.label.contains("bluetooth", ignoreCase = true) || it.label.trim().equals("BT", ignoreCase = true) }
    }
}
