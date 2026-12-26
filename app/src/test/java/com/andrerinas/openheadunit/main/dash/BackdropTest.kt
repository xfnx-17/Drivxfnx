package com.andrerinas.openheadunit.main.dash

import android.app.Activity
import android.widget.FrameLayout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackdropTest {

    private fun picture(night: Boolean = false) = runBlocking { Backdrop.get(null, night, 1024, 600) }

    /** Home builds a new home screen on every press: working the same picture out again took an old unit up to 35 seconds. */
    @Test fun theSamePictureIsNotMadeAgainForTheNextHomeScreen() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val home = FrameLayout(activity).also { activity.setContentView(it) }
        val view = BackdropView(activity, night = false).also { home.addView(it) }
        val first = picture()
        home.removeView(view)
        assertSame(first, picture())
        assertNotSame(first, picture(night = true))
    }
}
