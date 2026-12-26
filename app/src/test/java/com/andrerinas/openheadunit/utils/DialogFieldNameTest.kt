package com.andrerinas.openheadunit.utils

import android.app.Activity
import android.content.DialogInterface
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.connection.carplaynative.wireless.CarPlayWifiPasswordPolicy
import com.andrerinas.openheadunit.main.settings.showNumericInputDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** A screen reader says a text field's hint, also while text stands in it. Without one it only says the text. */
@RunWith(RobolectricTestRunner::class)
@Config(application = App::class)
class DialogFieldNameTest {

    private val activity = Robolectric.buildActivity(Activity::class.java).also { it.get().setTheme(R.style.AppTheme) }.setup().get()

    private fun fields(view: View): List<EditText> = when (view) {
        is EditText -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { fields(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun namesInDialog() = fields(ShadowDialog.getLatestDialog().window!!.decorView).map { it.hint?.toString() }

    @Test
    fun `the field for a text is named after its dialog`() {
        DialogUtils.showTextInputDialog(activity, R.string.bluetooth_address_s, "AA:BB:CC:DD:EE:FF") {}
        assertEquals(listOf(activity.getString(R.string.bluetooth_address_s)), namesInDialog())
    }

    @Test
    fun `a password is not learned by the keyboard, and stays readable`() {
        DialogUtils.showPasswordDialog(activity, R.string.carplay_wifi_password, "Type it", "secret-1") {}
        val field = fields(ShadowDialog.getLatestDialog().window!!.decorView).single()
        assertEquals(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, field.inputType and InputType.TYPE_MASK_VARIATION)
        assertEquals(InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, field.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        assertEquals("secret-1", field.text.toString())
    }

    @Test
    fun `a password that no Wi-Fi can have is not taken, and Reset takes the saved one away`() {
        val taken = mutableListOf<String>()
        fun open(): AlertDialog {
            DialogUtils.showPasswordDialog(activity, R.string.carplay_wifi_password, "Type it", "", CarPlayWifiPasswordPolicy::isPossible) { taken += it }
            return ShadowDialog.getLatestDialog() as AlertDialog
        }
        val dialog = open()
        val ok = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
        val field = fields(dialog.window!!.decorView).single()
        assertFalse(ok.isEnabled)
        field.setText("1234")
        assertFalse(ok.isEnabled)
        field.onEditorAction(EditorInfo.IME_ACTION_DONE)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("the keyboard's Done took it", dialog.isShowing)
        field.setText("12345678")
        assertTrue(ok.isEnabled)
        ok.performClick()
        open().getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("12345678", ""), taken)
    }

    @Test
    fun `the field for a number is named after its dialog`() {
        showNumericInputDialog(activity, "Delay", null, 5) {}
        assertEquals(listOf("Delay"), namesInDialog())
    }
}
