package com.andrerinas.openheadunit.connection.carplaynative

import com.andrerinas.openheadunit.connection.carplaynative.CarPlayLive.State
import com.andrerinas.openheadunit.connection.carplaynative.CarPlayNativeSession.Phase
import android.view.KeyEvent
import com.andrerinas.openheadunit.input.MediaKeyRoutingPolicy.Mode
import org.junit.Assert.assertEquals
import org.junit.Test

class CarPlayLiveTest {
    @Test fun connectedOnlyWhileTheIphoneIsOnTheLine() {
        assertEquals(State.NONE, CarPlayLive.state(false, null))
        assertEquals("the session closes", State.NONE, CarPlayLive.state(false, Phase.Streaming))
        assertEquals(State.CONNECTING, CarPlayLive.state(true, Phase.Iap2))
        assertEquals(State.CONNECTED, CarPlayLive.state(true, Phase.AirPlay))
        assertEquals(State.CONNECTED, CarPlayLive.state(true, Phase.Streaming))
    }

    @Test fun theCarsMediaButtonsGoToAConnectedIphone() {
        val next = KeyEvent.KEYCODE_MEDIA_NEXT
        assertEquals(true, CarPlayLive.takesCarKey(State.CONNECTED, next, Mode.ALWAYS, null))
        assertEquals("Android Auto keeps its keys", false, CarPlayLive.takesCarKey(State.NONE, next, Mode.ALWAYS, null))
        assertEquals("the setting leaves them to the radio", false, CarPlayLive.takesCarKey(State.CONNECTED, next, Mode.NEVER, null))
        assertEquals("the car's Bluetooth already acts on it", false, CarPlayLive.takesCarKey(State.CONNECTED, next, Mode.AUTO, true))
        assertEquals("not a media button", false, CarPlayLive.takesCarKey(State.CONNECTED, KeyEvent.KEYCODE_CALL, Mode.ALWAYS, null))
    }
}
