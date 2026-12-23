package com.andrerinas.openheadunit.connection.carplaynative

import android.content.Context
import android.os.Build
import com.andrerinas.openheadunit.App
import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: the unit's own Apple chip as native CarPlay's signer, once the chip check has verified it. The
 * place is stored with the unit's build, so settings restored on another unit never write to its I2C bus.
 */
object MfiChipStore {

    class Location(val bus: String, val address: Int)

    fun encode(location: Location, unit: String): String = "${location.bus}@${location.address}@$unit"

    /** Null when nothing is stored, the text is damaged, or another unit stored it. */
    fun decode(stored: String, unit: String): Location? {
        val parts = stored.split("@", limit = 3)
        if (parts.size != 3 || parts[2] != unit || !Regex("/dev/i2c-[0-9]+").matches(parts[0])) return null
        val address = parts[1].toIntOrNull()?.takeIf { it in MfiChipClient.ADDRESS_CANDIDATES } ?: return null
        return Location(parts[0], address)
    }

    /** The verified chip of this unit, or null. Reads a setting only, never the bus. */
    fun location(context: Context): Location? = decode(App.provide(context).settings.mfiChipLocation, Build.FINGERPRINT)

    fun save(context: Context, location: Location) {
        App.provide(context).settings.mfiChipLocation = encode(location, Build.FINGERPRINT)
    }

    /**
     * The verified chip's signer, or null when none is stored. Building it touches no bus. A chip that no
     * longer answers leaves the signing to [fallback], the imported identity.
     */
    fun signer(context: Context, fallback: CarPlaySigner?): CarPlaySigner? = location(context)?.let { place ->
        ExclusiveSigner(
            open = {
                val client = client(place)
                if (client.probe()) ChipSigner(client)
                else fallback?.also { AppLog.w("MfiChip: the Apple chip did not answer, using the imported identity") }
                    ?: throw SignerException("the Apple chip did not answer")
            },
            tryExclusive = { block -> MfiDeepProbe.exclusive(block) != null },
        )
    }

    fun client(place: Location) = MfiChipClient(
        ChipOnlyI2cTransport(place.bus, place.address),
        nanoClock = System::nanoTime,
        sleepNanos = { ns -> Thread.sleep(ns / 1_000_000, (ns % 1_000_000).toInt()) },
        addresses = intArrayOf(place.address),
    )
}

/**
 * Opens a signer at its first use and runs one whole operation at a time: the AirPlay server and the iAP2
 * session share it, and mixed register accesses would spoil a signature. [tryExclusive] is false while the
 * chip is in use (another operation, or the Debug check); then this waits.
 */
class ExclusiveSigner(
    private val open: () -> CarPlaySigner,
    private val tryExclusive: (block: () -> Unit) -> Boolean,
    private val sleepMs: (Long) -> Unit = Thread::sleep,
) : CarPlaySigner {

    private var opened: CarPlaySigner? = null

    override fun protocolMajor(): Int = locked { it.protocolMajor() }
    override fun certificate(): ByteArray = locked { it.certificate() }
    override fun sign(challenge: ByteArray): ByteArray = locked { it.sign(challenge) }

    private fun <T : Any> locked(operation: (CarPlaySigner) -> T): T {
        var result: T? = null
        repeat(WAIT_TRIES) {
            val ran = tryExclusive { result = operation(opened ?: open().also { opened = it }) }
            if (ran) return result!!
            sleepMs(WAIT_MS)
        }
        throw SignerException("the Apple chip is busy")
    }

    companion object {
        const val WAIT_MS = 20L
        const val WAIT_TRIES = 250
    }
}
