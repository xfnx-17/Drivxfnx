package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.utils.AppLog

/** Drivxfnx: JNI read-only I2C (one READ message, nothing written). See mfi_i2c.c. */
object MfiI2cNative {

    val loaded: Boolean = try {
        System.loadLibrary("hur_mfi_i2c"); true
    } catch (e: Throwable) {
        AppLog.w("MfiProbe: native I2C helper not loaded: ${e.message}"); false
    }

    /** The bytes, or null; then [lastError] is the errno. */
    @JvmStatic external fun read(path: String, address: Int, count: Int): ByteArray?

    @JvmStatic external fun lastError(): Int
}
