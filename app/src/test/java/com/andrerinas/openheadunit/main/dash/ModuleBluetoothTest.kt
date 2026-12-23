package com.andrerinas.openheadunit.main.dash

import com.andrerinas.openheadunit.connection.wifi.modes.nativeaa.zbt.ZbtPhoneLink.Answer
import com.andrerinas.openheadunit.main.dash.ModuleBluetooth.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleBluetoothTest {

    @Test fun clearAnswersCount() {
        assertEquals(State.PHONE, ModuleBluetooth.next(Answer.PHONE, State.NONE, 0, certain = false))
        assertEquals(State.NO_PHONE, ModuleBluetooth.next(Answer.NO_PHONE, State.PHONE, 0, certain = true))
    }

    @Test fun unclearAnswersKeepTheLastOneForAWhile() {
        for (answer in listOf(Answer.SILENT, Answer.REFUSED, Answer.BUSY)) {
            assertEquals(State.PHONE, ModuleBluetooth.next(answer, State.PHONE, ModuleBluetooth.KEEP_MS - 1, true))
            assertEquals(State.UNKNOWN, ModuleBluetooth.next(answer, State.PHONE, ModuleBluetooth.KEEP_MS, true))
            assertEquals(State.UNKNOWN, ModuleBluetooth.next(answer, State.NONE, 0, true))
        }
    }

    @Test fun aGuessedModuleHasToAnswerOnce() {
        for (answer in listOf(Answer.SILENT, Answer.REFUSED, Answer.BUSY)) {
            assertEquals(State.NONE, ModuleBluetooth.next(answer, State.NONE, 0, certain = false))
            assertEquals(State.PHONE, ModuleBluetooth.next(answer, State.PHONE, 0, certain = false))
        }
    }

    @Test fun aSilentDaemonIsAskedLessOften() {
        assertTrue(ModuleBluetooth.askAgainMs(Answer.SILENT, State.PHONE, 1) > ModuleBluetooth.askAgainMs(Answer.REFUSED, State.PHONE, 0))
        assertTrue(ModuleBluetooth.askAgainMs(Answer.REFUSED, State.PHONE, 1) > ModuleBluetooth.askAgainMs(Answer.PHONE, State.PHONE, 0))
        assertTrue(ModuleBluetooth.askAgainMs(Answer.SILENT, State.NONE, 3) > ModuleBluetooth.askAgainMs(Answer.SILENT, State.NONE, 2))
    }
}
