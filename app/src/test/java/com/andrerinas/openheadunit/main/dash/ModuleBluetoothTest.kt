package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtPhoneLink.Answer
import com.andrerinas.openheadunit.main.dash.ModuleBluetooth.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleBluetoothTest {

    @Test fun clearAnswersCount() {
        assertEquals(State.PHONE, ModuleBluetooth.next(Answer.PHONE, State.NONE, 0))
        assertEquals(State.NO_PHONE, ModuleBluetooth.next(Answer.NO_PHONE, State.PHONE, 0))
    }

    @Test fun unclearAnswersKeepTheLastOneForAWhile() {
        for (answer in listOf(Answer.SILENT, Answer.REFUSED, Answer.BUSY)) {
            assertEquals(State.PHONE, ModuleBluetooth.next(answer, State.PHONE, ModuleBluetooth.KEEP_MS - 1))
            assertEquals(State.UNKNOWN, ModuleBluetooth.next(answer, State.PHONE, ModuleBluetooth.KEEP_MS))
            assertEquals(State.UNKNOWN, ModuleBluetooth.next(answer, State.NONE, 0))
        }
    }

    @Test fun aSilentDaemonIsAskedLessOften() {
        assertTrue(ModuleBluetooth.askAgainMs(Answer.SILENT) > ModuleBluetooth.askAgainMs(Answer.REFUSED))
        assertTrue(ModuleBluetooth.askAgainMs(Answer.REFUSED) > ModuleBluetooth.askAgainMs(Answer.PHONE))
    }
}
