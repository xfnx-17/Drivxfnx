package com.andrerinas.openheadunit.connection.carkey.topway

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.connection.carkey.CarKeyReceiver
import com.andrerinas.openheadunit.input.TopwayKey
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Wheel and panel keys on Topway / XYAUTO units, from `android.tw.john.TWUtil` on `/dev/tw`.
 * Registered only where both exist, and only during a session or while the keymap screen learns.
 */
class CarTopwayReceiver : CarKeyReceiver {

    private val channel = TopwayChannel(HANDLER_TAG)
    private var handler: Handler? = null
    private var lastCode = TopwayKey.NO_KEY
    private var lastAtMs = 0L

    override val isSupported: Boolean get() = channel.isSupported

    override val isSUNeeded = false
    override val isSessionScoped = true

    override fun register(context: Context) {
        if (channel.isOpen) return
        val app = context.applicationContext
        val filter = shortArrayOf(TopwayKey.WHAT_KEY_EVENT.toShort(), TopwayKey.WHAT_SYNTH_KEY_EVENT.toShort())
        val keys = object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) = onMessage(app, msg)
        }
        if (!channel.open(filter, keys)) return
        handler = keys
        AppLog.i("CarTopwayReceiver: Listening for Topway keys")
    }

    override fun unregister() {
        if (!channel.isOpen) return
        handler?.removeCallbacksAndMessages(null)
        handler = null
        channel.close()
        AppLog.i("CarTopwayReceiver: Stopped listening for Topway keys")
    }

    private fun onMessage(context: Context, msg: Message) {
        val code = TopwayKey.extractKeyCode(msg.what, msg.arg1, msg.arg2)
        if (code == TopwayKey.NO_KEY) return
        val now = SystemClock.elapsedRealtime()
        val repeat = TopwayKey.isRepeat(lastCode, lastAtMs, code, now)
        lastAtMs = TopwayKey.windowStartMs(lastCode, lastAtMs, code, now)
        lastCode = code
        if (repeat) return

        val virtual = TopwayKey.toKeyCode(code)
        val send = TopwayKey.sendCode(code, App.provide(context).settings.keyBindings)
        val name = TopwayKey.nameOf(code) ?: "unnamed"
        AppLog.i("CarTopwayReceiver: Key %s 0x%02X (what=0x%04X arg1=%d) -> keycode %d, sends %d"
            .format(name, code, msg.what, msg.arg1, virtual, send))
        showRawKey(context, "Topway.TWUtil", virtual,
            "topway_code" to "0x%02X (%s)".format(code, name), "what" to "0x%04X".format(msg.what))
        // No press identity: the firmware may also inject this key as a key event, and the copy must merge.
        handleClick(context, virtual, send, ROUTE)
    }

    private companion object {
        const val HANDLER_TAG = "OpenHeadunitKeyRx"
        const val ROUTE = "carkey-topway"
    }
}
