package com.andrerinas.openheadunit.main

import android.os.Looper
import com.andrerinas.openheadunit.App
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The settings page starts the check for the Apple signer by itself, and may be gone when it ends. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class SettingsPageClosedTest {

    @Test
    fun `a page made anew during the check, as at the switch from day to night, does not crash`() {
        var crash: Throwable? = null
        val before = Thread.getDefaultUncaughtExceptionHandler()
        // A failed coroutine goes to this handler, not to the test.
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crash = e }
        try {
            Robolectric.buildActivity(SettingsActivity::class.java).use { page ->
                page.setup().recreate().recreate()
                repeat(50) {
                    Thread.sleep(10)
                    shadowOf(Looper.getMainLooper()).idle()
                }
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
        assertNull(crash?.stackTraceToString(), crash)
    }
}
