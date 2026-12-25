package com.andrerinas.openheadunit.connection.wifi

import com.andrerinas.openheadunit.connection.UnresponsivePeerPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Drivxfnx: the next round of the search for a phone. There is never more than one, because two searches at once wedge
 * the phone's head unit server. While [held] (CarPlay runs) it waits, and it goes on once that is over.
 */
class DiscoveryRescan(private val scope: CoroutineScope, private val held: () -> Boolean) {
    private var job: Job? = null

    @Synchronized
    fun schedule(delayMs: Long, scan: () -> Unit) {
        cancel()
        job = scope.launch {
            delay(delayMs)
            while (held()) delay(UnresponsivePeerPolicy.NORMAL_RESCAN_MS)
            scan()
        }
    }

    @Synchronized
    fun cancel() {
        job?.cancel()
        job = null
    }
}
