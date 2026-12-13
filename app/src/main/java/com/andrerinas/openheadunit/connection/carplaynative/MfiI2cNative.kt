package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.utils.AppLog

/** Drivxfnx: JNI I2C, one message per call (see mfi_i2c.c). Writes go only through [ChipOnlyI2cTransport]. */
object MfiI2cNative {

    val loaded: Boolean = try {
        System.loadLibrary("hur_mfi_i2c"); true
    } catch (e: Throwable) {
        AppLog.w("MfiProbe: native I2C helper not loaded: ${e.message}"); false
    }

    /** The bytes, or null; then [lastError] is the errno. */
    @JvmStatic external fun read(path: String, address: Int, count: Int): ByteArray?

    @JvmStatic external fun lastError(): Int

    /** One WRITE message; false with [lastError] set when the chip did not take it. */
    @JvmStatic external fun write(path: String, address: Int, data: ByteArray): Boolean
}
