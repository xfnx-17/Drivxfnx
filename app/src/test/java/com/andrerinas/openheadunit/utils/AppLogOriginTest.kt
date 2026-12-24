package com.andrerinas.openheadunit.utils

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "Class.method" at the start of every log line. */
class AppLogOriginTest {

    private val lines = mutableListOf<String>()
    private val before = AppLog.LOGGER

    init {
        AppLog.LOGGER = object : AppLog.Logger {
            override fun println(priority: Int, tag: String, msg: String) {
                lines += msg.substringAfter("] ")
            }
        }
    }

    @After
    fun restore() {
        AppLog.LOGGER = before
    }

    /** What the shrinker makes of log calls that several classes repeat. */
    private object SharedHelper {
        fun m(text: String) = AppLog.w(text)
    }

    @Test
    fun namesTheCaller() {
        AppLog.w("direct")
        assertEquals(listOf("AppLogOriginTest.namesTheCaller | direct"), lines)
    }

    @Test
    fun skipsTheShrinkersSharedHelper() {
        SharedHelper.m("shared")
        assertEquals(listOf("AppLogOriginTest.skipsTheShrinkersSharedHelper | shared"), lines)
    }
}
