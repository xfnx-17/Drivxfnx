package com.andrerinas.openheadunit.connection.carkey.topway

import android.os.Handler
import com.andrerinas.openheadunit.utils.AppLog
import java.io.File

/**
 * One connection to the firmware of Topway / XYAUTO units: `android.tw.john.TWUtil` on `/dev/tw`.
 * [tag] names its handler. The class and device are parameters only for tests.
 */
class TopwayChannel(
    private val tag: String,
    private val className: String = "android.tw.john.TWUtil",
    private val device: String = "/dev/tw",
) {

    private var instance: Any? = null

    val isOpen get() = instance != null

    /** False on every other unit. */
    val isSupported: Boolean by lazy {
        try {
            Class.forName(className)
            File(device).exists()
        } catch (e: Throwable) {
            false
        }
    }

    /** Sends the messages in [filter] to [handler]. True when the channel is open. */
    fun open(filter: ShortArray, handler: Handler): Boolean {
        if (isOpen) return true
        var opened: Any? = null
        try {
            val clazz = Class.forName(className)
            val util = clazz.getDeclaredConstructor().newInstance()
            val result = clazz.getMethod("open", ShortArray::class.java).invoke(util, filter) as? Int ?: -1
            if (result != 0) {
                AppLog.w("$tag: TWUtil.open($device) returned $result")
                return false
            }
            opened = util
            clazz.getMethod("start").invoke(util)
            clazz.getMethod("addHandler", String::class.java, Handler::class.java).invoke(util, tag, handler)
            instance = util
            return true
        } catch (e: Throwable) {
            AppLog.e("$tag: TWUtil listener failed", e)
            // An open device left behind would add one more on every later try.
            opened?.let { release(it) }
            return false
        }
    }

    /** Sends one message. False when it could not be sent. */
    fun write(what: Int, vararg args: Int): Boolean {
        val util = instance ?: return false
        return try {
            val types = Array<Class<*>>(args.size + 1) { Int::class.javaPrimitiveType!! }
            util.javaClass.getMethod("write", *types).invoke(util, what, *args.toTypedArray())
            true
        } catch (e: Throwable) {
            AppLog.w("$tag: TWUtil.write failed: $e")
            false
        }
    }

    fun close() {
        val util = instance ?: return
        instance = null
        release(util)
    }

    private fun release(util: Any) {
        val clazz = util.javaClass
        for (call in listOf("removeHandler", "stop", "close")) {
            try {
                if (call == "removeHandler") {
                    clazz.getMethod(call, String::class.java).invoke(util, tag)
                } else {
                    clazz.getMethod(call).invoke(util)
                }
            } catch (e: Throwable) {
                AppLog.w("$tag: TWUtil.$call failed: $e")
            }
        }
    }
}
