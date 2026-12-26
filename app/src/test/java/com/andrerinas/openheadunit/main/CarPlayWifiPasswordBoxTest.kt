package com.andrerinas.openheadunit.main

import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.CommManager.ConnectionState
import com.andrerinas.openheadunit.connection.carplaynative.wireless.CarPlayWirelessManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The home screen asks for the Wi-Fi password that a newly paired iPhone waits for. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class CarPlayWifiPasswordBoxTest {

    private val home = Robolectric.buildActivity(ComponentActivity::class.java).also {
        it.get().setTheme(R.style.AppTheme)
        it.get().askForCarPlayWifiPassword()
        it.setup()
    }
    private val settings = App.provide(home.get()).settings

    @After fun tearDown() {
        wants(null)
        home.destroy() // Its look at the question would last into other tests.
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun wants(network: String?) {
        CarPlayWirelessManager.passwordWantedFlow.value = network
        idle()
    }

    private fun box(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    private fun field(view: View): EditText? = when (view) {
        is EditText -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { field(view.getChildAt(it)) }
        else -> null
    }

    private fun press(button: Int) {
        box()!!.getButton(button).performClick()
        idle()
    }

    @Test fun `it opens when an iPhone waits for the password, and closes when CarPlay opens`() {
        assertNull(box())
        wants("Home")
        assertNotNull(box())
        wants(null)
        assertNull(box())
    }

    @Test fun `it is not shown while Android Auto has the screen, and a try to connect does not close it`() {
        val field = CommManager::class.java.getDeclaredField("_connectionState").also { it.isAccessible = true }
        @Suppress("UNCHECKED_CAST") val android = field.get(App.provide(home.get()).commManager) as MutableStateFlow<ConnectionState>
        wants("Home")
        val first = box()!!
        android.value = ConnectionState.Connected
        idle()
        assertTrue(first.isShowing)
        android.value = ConnectionState.TransportStarted
        idle()
        assertNull(box())
        android.value = ConnectionState.Disconnected()
        idle()
        assertNotNull(box())
    }

    @Test fun `the typed password is saved for that network, beside the others`() {
        settings.carPlayWifiPasswords = mapOf("Cafe" to "cafe pass 1")
        wants("Home")
        field(box()!!.window!!.decorView)!!.setText("home pass 1")
        press(DialogInterface.BUTTON_POSITIVE)
        assertEquals(mapOf("Cafe" to "cafe pass 1", "Home" to "home pass 1"), settings.carPlayWifiPasswords)
        assertNull(box())
        assertNull(CarPlayWirelessManager.passwordWanted.value)
    }

    @Test fun `no password stays no, and nothing is saved`() {
        for (no in listOf<() -> Unit>({ press(DialogInterface.BUTTON_NEGATIVE) }, { box()!!.cancel(); idle() })) {
            wants("Home")
            no()
            assertNull(box())
            assertNull("the box comes back at every look at the home screen", CarPlayWirelessManager.passwordWanted.value)
        }
        assertEquals(emptyMap<String, String>(), settings.carPlayWifiPasswords)
    }

    @Test fun `there is nothing to reset, and a tap beside it does not lose what was typed`() {
        wants("Home")
        assertEquals(View.GONE, box()!!.getButton(DialogInterface.BUTTON_NEUTRAL).visibility)
        assertFalse(shadowOf(box()!!).isCancelableOnTouchOutside)
        assertTrue(shadowOf(box()!!).isCancelable)
    }

    @Test fun `another screen in front hides it, and it is there again after that`() {
        wants("Home")
        home.pause().stop()
        idle()
        assertNull(box())
        assertEquals("the user did not say no", "Home", CarPlayWirelessManager.passwordWanted.value)
        home.restart().start().resume()
        idle()
        assertNotNull(box())
    }
}
