package com.andrerinas.openheadunit.aap

import com.andrerinas.openheadunit.aap.protocol.proto.MediaPlayback
import com.andrerinas.openheadunit.utils.AppLog
import com.andrerinas.openheadunit.utils.protoUint32ToLong
import com.google.protobuf.ByteString

internal class AapMediaPlayback(
    private val onAaMediaMetadata: ((MediaPlayback.MediaMetaData) -> Unit)?,
    private val onAaPlaybackStatus: ((MediaPlayback.MediaPlaybackStatus) -> Unit)?,
    private val presentation: PresentationQueue,
) {
    private var latestStatus = MediaPlayback.MediaPlaybackStatus.getDefaultInstance()

    private class Cover(val album: String, val art: ByteString)

    /** Drivxfnx: the covers of the last songs, by title and artist: the album may come later. */
    private val covers = object : LinkedHashMap<Pair<String, String>, Cover>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, Cover>) = size > MAX_COVERS
    }

    /** The transport has already reassembled and validated this complete protobuf message. */
    fun process(message: AapMessage) {
        when (message.type) {
            MSG_MEDIA_PLAYBACK_METADATA -> {
                try {
                    val metadata = withCover(message.parse(MediaPlayback.MediaMetaData.newBuilder()).build())
                    presentation.submit(PresentationQueue.Slot.METADATA) { onAaMediaMetadata?.invoke(metadata) }
                } catch (e: Exception) {
                    AppLog.w("AapMediaPlayback: Failed to parse metadata: ${e.message}")
                }
            }
            MSG_MEDIA_PLAYBACK_STATUS -> processStatusPacket(message)
            MSG_MEDIA_PLAYBACK_INPUT -> Unit
            else -> AppLog.e("Unsupported %s", message.toString())
        }
    }

    /**
     * Drivxfnx: the phone sends a song several times and not always with its cover, and [presentation]
     * keeps only the newest message. So a song without a cover gets the one it came with before.
     */
    private fun withCover(meta: MediaPlayback.MediaMetaData): MediaPlayback.MediaMetaData {
        if (meta.song.isBlank()) return meta
        val song = meta.song to meta.artist
        if (!meta.albumArt.isEmpty) covers[song] = Cover(meta.album, meta.albumArt)
        else covers[song]?.takeIf { it.album == meta.album || it.album.isEmpty() || meta.album.isEmpty() }
            ?.let { return meta.toBuilder().setAlbumArt(it.art).build() }
        return meta
    }

    private fun processStatusPacket(message: AapMessage) {
        try {
            val status = message.parse(MediaPlayback.MediaPlaybackStatus.newBuilder()).build()
            // Status fields are optional: a position-only update must retain the previous
            // PLAYING/PAUSED state when several packets become one display update. Known fields
            // are singular; discard unknown fields rather than accumulate them for the session.
            latestStatus = latestStatus.toBuilder().mergeFrom(status)
                .setUnknownFields(com.google.protobuf.UnknownFieldSet.getDefaultInstance()).build()
            val snapshot = latestStatus
            presentation.submit(PresentationQueue.Slot.PLAYBACK) { onAaPlaybackStatus?.invoke(snapshot) }
            AppLog.d(
                "AapMediaPlayback: status mediaSource='${status.mediaSource}', " +
                    "playbackSeconds(u32)=${status.playbackSeconds.protoUint32ToLong()}, state=${status.state}"
            )
        } catch (e: Exception) {
            AppLog.w("AapMediaPlayback: Failed to parse playback status: ${e.message}")
        }
    }

    private companion object {
        // Based on AA protocol enum MediaPlaybackStatusMessageId from protos.proto.
        const val MSG_MEDIA_PLAYBACK_STATUS = 32769
        const val MSG_MEDIA_PLAYBACK_INPUT = 32770
        const val MSG_MEDIA_PLAYBACK_METADATA = 32771

        const val MAX_COVERS = 10
    }
}
