package com.andrerinas.openheadunit.utils

import android.Manifest
import android.app.Activity
import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** What the app asks for by itself when it starts. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [29])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AppPermissionsTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).get()

    @Test fun aPermissionTheUserRefusedIsNotAskedForAgain() {
        assertTrue(Manifest.permission.RECORD_AUDIO in AppPermissions.toAskAtStart(activity))
        // Android says so after a "no", until the user picks "don't ask again".
        shadowOf(activity.packageManager).setShouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO, true)
        assertEquals(AppPermissions.missingNormalPermissions(activity) - Manifest.permission.RECORD_AUDIO, AppPermissions.toAskAtStart(activity))
    }
}
