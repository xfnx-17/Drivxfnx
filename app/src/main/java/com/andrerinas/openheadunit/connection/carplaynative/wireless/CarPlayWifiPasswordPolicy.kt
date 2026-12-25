package com.andrerinas.openheadunit.connection.carplaynative.wireless

/** Drivxfnx: a mistyped password is worse than none, as the iPhone can lose the right one for it. */
object CarPlayWifiPasswordPolicy {

    /** Whether a WPA2 network can have this password at all: 8 to 63 letters, digits and signs. */
    fun isPossible(password: String): Boolean = password.length in 8..63 && password.all { it in ' '..'~' }
}
