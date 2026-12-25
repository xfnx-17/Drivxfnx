package com.andrerinas.openheadunit.main

import android.os.Build
import android.os.Bundle
import android.text.Html
import android.text.Spanned
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.andrerinas.openheadunit.R
import com.google.android.material.appbar.MaterialToolbar
import java.util.Calendar

class AboutFragment : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        return inflater.inflate(R.layout.fragment_about, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val toolbar = view.findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener {
            findNavController().popBackStack()
        }

        val copyrightText = view.findViewById<TextView>(R.id.copyright_text)
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        copyrightText.text = getString(R.string.copyright, currentYear)

        val contentText = view.findViewById<TextView>(R.id.about_content_text)
        
        val sb = StringBuilder()
        sb.append("<b>Special thanks to Mike Reidis for the original idea and android auto protocol and code.</b><br/>")
        sb.append("<a href=\"https://github.com/mikereidis/headunit\">https://github.com/mikereidis/headunit</a><br/><br/>")
        sb.append(getString(R.string.about_carplay_credit)).append("<br/><br/>")
        sb.append("<h3>Issues, bugs, and feedback or questions</h3>")
        sb.append("For help with Drivxfnx, open an issue on its GitHub page:<br/>")
        sb.append("<a href=\"https://github.com/xfnx-17/Drivxfnx/issues\">https://github.com/xfnx-17/Drivxfnx/issues</a><br/><br/>")
        sb.append("Drivxfnx is a modified version of Open Headunit by André Rinas, changed since December 2026: <a href=\"https://github.com/andreknieriem/open-headunit\">project page</a>, <a href=\"https://www.paypal.me/anrinas\">donate to André Rinas via PayPal</a><br/><br/>")

        sb.append(AboutText.markdown(readAsset("PRIVACY.md"))).append("<br/><br/>")
        sb.append(AboutText.markdown(readAsset("TERMS.md"))).append("<br/><br/>")
        // Drivxfnx: these licences ask for their notice in every copy, so the app carries them.
        sb.append(AboutText.markdown(readAsset("THIRD-PARTY-NOTICES.md"))).append("<br/><br/>")

        sb.append(AboutText.markdown(readAsset("CHANGELOG.md")))
        sb.append("<br/><br/>")

        sb.append("<h3>LICENSE</h3>")
        sb.append(AboutText.plain(readAsset("LICENSE")))

        sb.append("<br/><br/><h3>Liquid Glass for Android</h3>")
        sb.append(AboutText.plain(readAsset("LICENSE-LiquidGlass.txt")))

        contentText.text = fromHtml(sb.toString())
        contentText.movementMethod = android.text.method.LinkMovementMethod.getInstance() // Make links clickable
    }

    private fun readAsset(fileName: String): String {
        return try {
            requireContext().assets.open(fileName).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            "Error loading $fileName"
        }
    }

    private fun fromHtml(html: String): Spanned {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)
        } else {
            @Suppress("DEPRECATION")
            Html.fromHtml(html)
        }
    }
}
