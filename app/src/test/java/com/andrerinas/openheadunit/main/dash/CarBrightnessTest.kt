package com.andrerinas.openheadunit.main.dash

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.Message
import com.andrerinas.openheadunit.connection.carkey.topway.TopwayChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** Stands in for the firmware's class: same methods, found by name. */
class FakeTwUtil {
    fun open(filter: ShortArray): Int { calls += "open ${filter.joinToString()}"; return openResult }
    fun start() { calls += "start" }
    fun stop() { calls += "stop" }
    fun close() { calls += "close" }
    fun addHandler(tag: String, h: Handler) { handler = h }
    fun removeHandler(tag: String) { handler = null }
    fun write(what: Int, a: Int): Int { calls += "write $what $a"; return 0 }
    fun write(what: Int, a: Int, b: Int): Int { calls += "write $what $a $b"; return 0 }

    companion object {
        val calls = ArrayList<String>()
        var handler: Handler? = null
        var openResult = 0
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CarBrightnessTest {

    private var changes = 0
    private val car = CarBrightness(TopwayChannel("test", FakeTwUtil::class.java.name, ".")) { changes++ }

    @Before fun clean() {
        FakeTwUtil.calls.clear(); FakeTwUtil.handler = null; FakeTwUtil.openResult = 0
    }

    private fun report(arg1: Int, arg2: Int) {
        val h = FakeTwUtil.handler!!
        h.sendMessage(Message.obtain(h, 0x0204, arg1, arg2))
        shadowOf(h.looper).idle()
    }

    @Test fun `reads day and night levels`() {
        assertEquals(CarBrightness.State(false, 7, 3), CarBrightness.parse(0x0204, 0, 0x0307))
        assertEquals(3, CarBrightness.parse(0x0204, 1, 0x0307)!!.level)
        assertNull(CarBrightness.parse(0x0201, 1, 0x0307))
        assertNull("not a level", CarBrightness.parse(0x0204, 0, 0x03FF))
    }

    @Test fun `asks on start and sets nothing before the car answers`() {
        car.start()
        car.set(4)
        assertEquals(listOf("open 516", "start", "write 516 255"), FakeTwUtil.calls)
        assertNull(car.state)
    }

    @Test fun `sets the level in use, once per step`() {
        car.start()
        report(0, 0x0307)
        assertEquals(1, changes)
        FakeTwUtil.calls.clear()
        car.set(7); car.set(5); car.set(5); car.set(99)
        assertEquals(listOf("write 516 0 5", "write 516 0 10"), FakeTwUtil.calls)
        report(1, 0x030A)
        assertEquals("the headlights came on", true, car.state!!.night)
        car.set(0)
        assertEquals("write 516 1 0", FakeTwUtil.calls.last())
    }

    @Test fun `a late report about an earlier step is not believed`() {
        car.start()
        report(0, 0x0305)
        car.set(6); car.set(5); report(0, 0x0306); car.set(6)
        assertEquals("write 516 0 6", FakeTwUtil.calls.last())
        report(0, 0x0305)
        assertEquals(6, car.state!!.level)
        idle(CarBrightness.SETTLE_MS)
        assertEquals("asks what it became", "write 516 255", FakeTwUtil.calls.last())
        report(0, 0x0304)
        assertEquals(4, car.state!!.level)
    }

    @Test fun `waits for the car only for a moment`() {
        car.start()
        assertTrue(car.waiting)
        idle(CarBrightness.ANSWER_MS)
        assertFalse(car.waiting)
        assertEquals(1, changes)
        report(0, 0x0307)
        assertEquals("a late answer still counts", 7, car.state!!.level)
        car.stop()
        car.start(); report(0, 0x0307)
        assertFalse(car.waiting)
    }

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    @Test fun `stop lets go of the channel and forgets the level`() {
        car.start(); report(0, 0x0307); car.stop()
        assertNull(car.state)
        assertNull(FakeTwUtil.handler)
        assertTrue(FakeTwUtil.calls.containsAll(listOf("stop", "close")))
        car.start(); report(0, 0x0307)
        assertEquals(7, car.state!!.level)
    }

    @Test fun `other units keep Android's brightness`() {
        val other = CarBrightness(TopwayChannel("test")) { changes++ }
        other.start()
        FakeTwUtil.openResult = -1
        car.start()
        assertNull(other.state)
        assertNull(car.state)
        assertEquals(listOf("open 516"), FakeTwUtil.calls)
    }
}
