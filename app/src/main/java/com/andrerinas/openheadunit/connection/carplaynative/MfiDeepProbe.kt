package com.andrerinas.openheadunit.connection.carplaynative

import android.os.Build
import android.system.OsConstants
import com.andrerinas.openheadunit.utils.AppLog
import java.io.File

/**
 * Drivxfnx: does this unit have an Apple MFi authentication chip Drivxfnx can use? On every
 * /dev/i2c-N it reads 8 bytes from 0x10 and 0x11 (where Apple's coprocessor sits) with no register
 * write, retrying because a sleeping chip ignores the first access. An address a kernel driver
 * already owns (/sys/bus/i2c/devices/N-00XX/driver) is skipped: a raw read there would go around
 * that driver and could clear a status register it relies on.
 */
object MfiDeepProbe {

    private val ADDRESSES = intArrayOf(0x10, 0x11)
    private const val TRIES = 6
    private const val RETRY_MS = 15L
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)

    val isRunning: Boolean get() = running.get()

    /** Null when a probe is already running. */
    fun run(): MfiProbePolicy.Result? = exclusive { probe() }

    /**
     * Runs [block] while no other probe or chip check talks to the I2C buses; null when one is.
     * The chip check holds it for its whole conversation, so nothing moves the chip's register pointer.
     */
    fun <T> exclusive(block: () -> T): T? {
        if (!running.compareAndSet(false, true)) return null
        try {
            return block()
        } finally {
            running.set(false)
        }
    }

    internal fun probe(): MfiProbePolicy.Result {
        if (!MfiI2cNative.loaded) return MfiProbePolicy.Result(emptyList(), MfiProbePolicy.Verdict.NO_HELPER)
        val buses = File("/dev").list()?.filter { Regex("i2c-[0-9]+").matches(it) }?.sorted().orEmpty()
        val answers = mutableListOf<MfiProbePolicy.Answer>()
        // Fail closed: if this app can't see which addresses a kernel driver owns, read nothing.
        val devices = File(SYSFS_DEVICES).list()?.toSet()
        if (devices == null) AppLog.i("MfiProbe: $SYSFS_DEVICES is not readable here; no address is read")
        for (bus in buses) {
            val path = "/dev/$bus"
            val busNumber = bus.removePrefix("i2c-")
            for (addr in ADDRESSES) {
                val owner = if (devices == null) MfiProbePolicy.OWNER_UNKNOWN
                    else MfiProbePolicy.ownerOf("$busNumber-%04x".format(addr), devices) { name -> File("$SYSFS_DEVICES/$name").list()?.toSet() }
                val a = if (owner != null) {
                    MfiProbePolicy.Answer(path, addr, null, 0, owner)
                } else {
                    var bytes: ByteArray? = null
                    var err = 0
                    for (i in 0 until TRIES) {
                        bytes = MfiI2cNative.read(path, addr, 8)
                        if (bytes != null) break
                        err = MfiI2cNative.lastError()
                        if (MfiProbePolicy.isAccessError(err) || err == MfiProbePolicy.ENOENT) break
                        Thread.sleep(RETRY_MS)
                    }
                    MfiProbePolicy.Answer(path, addr, bytes, if (bytes == null) err else 0)
                }
                AppLog.i("MfiProbe: ${MfiProbePolicy.describe(a)}")
                answers += a
            }
        }
        val verdict = MfiProbePolicy.verdict(buses.size, answers)
        AppLog.i("MfiProbe: ${buses.size} I2C bus(es) $buses, verdict $verdict")
        return MfiProbePolicy.Result(answers, verdict)
    }

    private const val SYSFS_DEVICES = "/sys/bus/i2c/devices"

}

/** Pure reading of the probe's answers. */
object MfiProbePolicy {

    /** [owner] is the kernel driver that owns the address; then it was not read. */
    class Answer(val bus: String, val address: Int, val bytes: ByteArray?, val errno: Int, val owner: String? = null)

    /** [Answer.owner] when the unit hides which driver owns what: not read, to be safe. */
    const val OWNER_UNKNOWN = "unknown (driver list not readable)"

    enum class Verdict {
        /** Apple's device version and protocol bytes: native CarPlay could use this chip. */
        APPLE_CHIP,
        /** Something answers at 0x10/0x11 but not with Apple's signature (or its register pointer isn't 0). */
        UNKNOWN_DEVICE,
        /** A kernel driver owns 0x10/0x11; it may be the chip, and an app can't check it. */
        OWNED_BY_DRIVER,
        /** The unit hides which driver owns what, so nothing was read (to be safe). */
        OWNERSHIP_HIDDEN,
        /** At least one bus can't be opened by an app (needs root or a system app). */
        NO_ACCESS,
        /** Nothing answers at 0x10/0x11 on any bus, and every bus could be read. */
        NO_CHIP,
        /** No /dev/i2c-* at all. */
        NO_BUSES,
        NO_HELPER,
    }

    class Result(val answers: List<Answer>, val verdict: Verdict)

    fun isAccessError(errno: Int): Boolean = errno == EACCES || errno == EPERM

    /** Apple's coprocessors report device version 0x05 (2.0C) or 0x07 (3.0) and protocol major 2 or 3. */
    fun looksApple(b: ByteArray): Boolean =
        b.size >= 3 && (b[0].toInt() and 0xff) in setOf(0x05, 0x07) && (b[2].toInt() and 0xff) in setOf(0x02, 0x03)

    /** A positive answer wins; then an owned address; then any bus an app can't open means "no access". */
    fun verdict(buses: Int, answers: List<Answer>, accessError: (Int) -> Boolean = ::isAccessError): Verdict = when {
        buses == 0 -> Verdict.NO_BUSES
        answers.any { it.bytes != null && looksApple(it.bytes) } -> Verdict.APPLE_CHIP
        answers.any { it.bytes != null } -> Verdict.UNKNOWN_DEVICE
        answers.any { it.owner != null && it.owner != OWNER_UNKNOWN } -> Verdict.OWNED_BY_DRIVER
        answers.any { it.owner == OWNER_UNKNOWN } -> Verdict.OWNERSHIP_HIDDEN
        answers.any { accessError(it.errno) } -> Verdict.NO_ACCESS
        else -> Verdict.NO_CHIP
    }

    /**
     * Who owns I2C device [name] (e.g. "1-0010") given the sysfs device names [devices]: null when the
     * kernel has no device there (safe to read), the driver when one is bound, [OWNER_UNKNOWN] when the
     * device is listed but its folder can't be read (fail closed: not read).
     * [listDevice] lists that device's folder, or null when it can't be read.
     */
    fun ownerOf(name: String, devices: Set<String>, listDevice: (String) -> Set<String>?): String? {
        if (name !in devices) return null
        val entries = listDevice(name) ?: return OWNER_UNKNOWN
        return if ("driver" in entries) "bound (see /sys/bus/i2c/devices/$name/driver)" else null
    }

    /** Counts for the "no access" message: buses an app couldn't open, and all buses tried. */
    fun accessCounts(answers: List<Answer>, accessError: (Int) -> Boolean = ::isAccessError): Pair<Int, Int> {
        val byBus = answers.groupBy { it.bus }
        return byBus.count { (_, list) -> list.any { accessError(it.errno) } } to byBus.size
    }

    fun describe(a: Answer, errnoName: (Int) -> String = ::errnoName): String {
        val where = "${a.bus} @0x${a.address.toString(16)}"
        a.owner?.let { return "$where: owned by kernel driver '$it', not read" }
        val b = a.bytes ?: return "$where: no answer (errno ${a.errno} ${errnoName(a.errno)})"
        val hex = b.joinToString(" ") { "%02x".format(it.toInt() and 0xff) }
        return "$where: answered [$hex]${if (looksApple(b)) " - looks like an Apple MFi chip" else ""}"
    }

    // Linux's own numbers: Android's OsConstants has them only from version 5 on.
    private const val EPERM = 1
    internal const val ENOENT = 2
    private const val ENXIO = 6
    private const val EACCES = 13

    /** Linux EREMOTEIO (not in OsConstants): the I2C adapter got no acknowledge. */
    private const val EREMOTEIO = 121

    /** Name and meaning of an errno for the log (Android's names; "nothing answered" for NACKs). */
    fun errnoName(errno: Int): String {
        val name = try { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) OsConstants.errnoName(errno) ?: "" else "" } catch (e: Throwable) { "" }
        val nack = try { errno == ENXIO || errno == EREMOTEIO } catch (e: Throwable) { false }
        return if (nack) "$name, nothing answered" else name
    }
}
