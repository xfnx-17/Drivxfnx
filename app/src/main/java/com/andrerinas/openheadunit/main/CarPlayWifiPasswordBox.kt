package com.andrerinas.openheadunit.main

import android.content.DialogInterface
import android.view.View
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.R
import com.andrerinas.openheadunit.aap.AapService
import com.andrerinas.openheadunit.connection.CommManager
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayLive
import com.andrerinas.openheadunit.connection.carplaynative.wireless.CarPlayWifiPasswordPolicy
import com.andrerinas.openheadunit.connection.carplaynative.wireless.CarPlayWirelessManager
import com.andrerinas.openheadunit.utils.DialogUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Drivxfnx: a newly paired iPhone does not open CarPlay before it was told the Wi-Fi's password (car, 2026-12-26). While this
 * screen is in front and no phone has it, it asks for a password that is missing. The box closes by itself when CarPlay opens.
 */
fun ComponentActivity.askForCarPlayWifiPassword() {
    val commManager = App.provide(this).commManager
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            // CarPlay over the cable opens over this screen, so it is enough to look for it when this screen is back in front.
            combine(CarPlayWirelessManager.passwordWanted, commManager.connectionState) { network, android ->
                network.takeUnless { android is CommManager.ConnectionState.TransportStarted || CarPlayLive.state() != CarPlayLive.State.NONE }
            }.distinctUntilChanged().collectLatest { network ->
                if (network == null) return@collectLatest
                val box = showBox(network)
                try { awaitCancellation() } finally { box.dismiss() }
            }
        }
    }
}

private fun ComponentActivity.showBox(network: String): AlertDialog = DialogUtils.showPasswordDialog(
    this, R.string.carplay_wifi_password, getString(R.string.carplay_wifi_password_ask, network), null, CarPlayWifiPasswordPolicy::isPossible,
) { typed ->
    val settings = App.provide(this).settings
    settings.carPlayWifiPasswords += network to typed
    CarPlayWirelessManager.stopAskingForPassword()
    // Not this screen's scope: CarPlay opens over it.
    CoroutineScope(Dispatchers.IO).launch { AapService.instance?.carPlayWirelessManagerIfMade?.startAgain() }
}.apply {
    getButton(DialogInterface.BUTTON_NEUTRAL).visibility = View.GONE // Reset: there is nothing yet.
    setCanceledOnTouchOutside(false)
    getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener { cancel() }
    setOnCancelListener { CarPlayWirelessManager.stopAskingForPassword() }
}
