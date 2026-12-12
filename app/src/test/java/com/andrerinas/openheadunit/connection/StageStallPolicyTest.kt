package com.andrerinas.openheadunit.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StageStallPolicyTest {

    @Test fun waitingStepsNeverStall() {
        for (stage in listOf(null, ConnectionStage.ARMED, ConnectionStage.WAITING_FOR_PHONE, ConnectionStage.SEARCHING)) {
            assertNull(stage?.name, StageStallPolicy.limitMs(stage))
            assertFalse(StageStallPolicy.isStalled(stage, sinceMs = 0, nowMs = 10 * 60_000L))
        }
    }

    @Test fun phoneAnsweredStallsAfter30Seconds() {
        // The car report: Bluetooth answered, then the progress bar sat at 50 %.
        val s = ConnectionStage.PHONE_ANSWERED
        assertFalse(StageStallPolicy.isStalled(s, sinceMs = 1_000, nowMs = 30_999))
        assertTrue(StageStallPolicy.isStalled(s, sinceMs = 1_000, nowMs = 31_000))
    }

    @Test fun everyHandoffStepHasALimit() {
        listOf(
            ConnectionStage.CREATING_NETWORK, ConnectionStage.WAKING_PHONE, ConnectionStage.PHONE_ANSWERED,
            ConnectionStage.SENDING_CREDENTIALS, ConnectionStage.PHONE_JOINING, ConnectionStage.CONNECTING,
            ConnectionStage.SECURING, ConnectionStage.STARTING_PROJECTION, ConnectionStage.USB_SWITCHING,
        ).forEach { assertTrue(it.name, (StageStallPolicy.limitMs(it) ?: 0) > 0) }
    }

    @Test fun shortProblemDropsCallerPrefixAndCapsLength() {
        assertEquals(
            "this unit refused a named group",
            StageStallPolicy.shortProblem("[2] WifiDirectManager.onFailure | this unit refused a named group"),
        )
        assertEquals("plain message", StageStallPolicy.shortProblem("plain message"))
        val long = StageStallPolicy.shortProblem("x".repeat(500), maxChars = 50)
        assertEquals(50, long.length)
        assertTrue(long.endsWith("…"))
    }
}
