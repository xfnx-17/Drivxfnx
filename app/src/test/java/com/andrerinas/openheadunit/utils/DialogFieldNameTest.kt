package com.andrerinas.openheadunit.utils

import android.app.Activity
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.main.settings.showNumericInputDialog
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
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
        DialogUtils.showPasswordDialog(activity, R.string.carplay_wifi_password, R.string.carplay_wifi_password_message, "secret-1") {}
        val field = fields(ShadowDialog.getLatestDialog().window!!.decorView).single()
        assertEquals(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, field.inputType and InputType.TYPE_MASK_VARIATION)
        assertEquals(InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, field.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        assertEquals("secret-1", field.text.toString())
    }

    @Test
    fun `the field for a number is named after its dialog`() {
        showNumericInputDialog(activity, "Delay", null, 5) {}
        assertEquals(listOf("Delay"), namesInDialog())
    }
}
