package com.andrerinas.openheadunit.aap

import android.content.Context

object AudioStallLog {
    fun onPacket(context: Context, channelName: String, channel: Int, nowMs: Long) = Unit
    fun reset() = Unit
    fun forget(channel: Int) = Unit
}
