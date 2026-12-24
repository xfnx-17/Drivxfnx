package com.andrerinas.openheadunit.connection.carplaynative.iap2

import com.andrerinas.openheadunit.utils.AppLog

/**
 * Drivxfnx: the iPhone's song from its iAP2 messages, for CarPlay by cable and wireless alike. [publish] gets each
 * change. A song the head unit cannot read must not end CarPlay, so a bad update is logged and skipped. One thread.
 */
class Iap2SongFeed(
    private val link: Iap2Link,
    private val clock: () -> Long,
    private val publish: (CarPlaySong?) -> Unit,
) {
    private val nowPlaying = Iap2NowPlaying()
    private val artReceiver = Iap2ArtReceiver()
    private var updatesLogged = 0

    /** Takes a 0x5001 update. */
    fun onUpdate(frame: Iap2Frame) {
        try {
            if (updatesLogged < MAX_UPDATE_LINES) {
                updatesLogged++
                AppLog.i("CarPlayNative: now playing update: ${Iap2NowPlaying.describe(frame)}")
            }
            nowPlaying.onUpdate(frame, clock())
        } catch (e: Iap2FormatException) {
            AppLog.w("CarPlayNative: now playing update skipped (${e.message})")
            return
        }
        publish(nowPlaying.song(clock()))
    }

    /** Takes a file transfer datagram, which can only be a cover, and queues the reply on the link. */
    fun onFile(datagram: ByteArray) {
        val now = clock()
        val result = artReceiver.feed(datagram)
        result.reply?.let { link.send(Iap2Link.FILE_TRANSFER_SESSION_ID, it, now) }
        result.log?.let { AppLog.i("CarPlayNative: album art $it") }
        result.art?.let { nowPlaying.onArt(result.id, it); publish(nowPlaying.song(now)) }
    }

    private companion object {
        const val MAX_UPDATE_LINES = 8
    }
}
