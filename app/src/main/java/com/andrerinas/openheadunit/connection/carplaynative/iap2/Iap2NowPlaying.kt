package com.andrerinas.openheadunit.connection.carplaynative.iap2

import com.andrerinas.openheadunit.lyrics.PlaybackClock

/** The song the iPhone plays. [positionMs] was true at [atMs]; [art] is the encoded picture. */
class CarPlaySong(
    val title: String,
    val artist: String,
    val album: String?,
    val durationMs: Long?,
    val art: ByteArray?,
    val playing: Boolean,
    private val positionMs: Long,
    private val atMs: Long,
) {
    fun positionAt(now: Long): Long = if (playing) positionMs + (now - atMs).coerceAtLeast(0) else positionMs

    /** Same song with the same details and picture, so only the playback can differ. */
    fun sameTrack(other: CarPlaySong?): Boolean = other != null && title == other.title && artist == other.artist &&
        album == other.album && durationMs == other.durationMs && art === other.art
}

/**
 * Drivxfnx: puts the iPhone's 0x5001 updates and album art together. An update names only what changed, so a missing
 * field keeps its value. The art comes as a file under the id the update gives, before or after that update.
 * Parameter ids as in LIVI (https://github.com/f-io/LIVI) `iap2-csm/src/messages/now_playing.rs`. Pure; one thread.
 */
class Iap2NowPlaying {
    private var title = ""
    private var artist = ""
    private var album: String? = null
    private var durationMs: Long? = null
    private var playing = false
    private var artId: Int? = null
    private var art: ByteArray? = null
    private var unclaimed: Pair<Int, ByteArray>? = null
    private val clock = PlaybackClock()

    /** Throws [Iap2FormatException] on a malformed update, and then changes nothing. */
    fun onUpdate(frame: Iap2Frame, now: Long) {
        val item = group(frame, MEDIA_ITEM)
        val playback = group(frame, PLAYBACK)
        val newTitle = item[TITLE]?.let(::text)
        val newArtist = item[ARTIST]?.let(::text)
        val newAlbum = item[ALBUM]?.let(::text)
        val newDuration = item[DURATION]?.let(::number)
        val newArtId = item[ART_ID]?.let(::number)?.toInt()
        val status = playback[STATUS]?.let(::number)
        val elapsed = playback[ELAPSED]?.let(::number)

        val otherSong = newTitle != null && newTitle != title
        val otherAlbum = newAlbum != null && newAlbum != album.orEmpty()
        val hadSong = title.isNotEmpty()
        newTitle?.let { title = it }
        newArtist?.let { artist = it }
        newAlbum?.let { album = it.ifEmpty { null } }
        if (newDuration != null) durationMs = newDuration.takeIf { it > 0 } else if (otherSong) durationMs = null
        if (newArtId != null && newArtId != artId || newArtId == null && otherAlbum) {
            artId = newArtId
            art = null
        }
        unclaimed?.let { (id, bytes) -> if (id == artId) { art = bytes; unclaimed = null } }

        if (status != null) playing = status in PLAYING
        when {
            elapsed != null -> clock.update(elapsed, playing, now)
            otherSong && hadSong -> clock.update(0, playing, now)
            else -> clock.setPlaying(playing, now)
        }
    }

    fun onArt(id: Int, bytes: ByteArray) {
        if (id == artId) art = bytes else unclaimed = id to bytes
    }

    /** Null until the iPhone names a song. */
    fun song(now: Long): CarPlaySong? =
        if (title.isEmpty()) null else CarPlaySong(title, artist, album, durationMs, art, playing, clock.positionMs(now), now)

    companion object {
        private const val MEDIA_ITEM = 0
        private const val TITLE = 1
        private const val DURATION = 4
        private const val ALBUM = 6
        private const val ARTIST = 12
        private const val ART_ID = 26
        private const val PLAYBACK = 1
        private const val STATUS = 0
        private const val ELAPSED = 1

        /** Playing, seeking forward and seeking back. 0 is stopped and 2 is paused. */
        private val PLAYING = setOf(1L, 3L, 4L)

        private fun group(frame: Iap2Frame, id: Int): Map<Int, ByteArray> =
            frame.first(id)?.let { body -> Iap2Csm.parseParams(body).associate { it.id to it.payload } }.orEmpty()

        private fun text(payload: ByteArray) = String(payload, Charsets.UTF_8).trimEnd('\u0000').trim()

        private fun number(payload: ByteArray): Long {
            if (payload.size !in 1..4) throw Iap2FormatException("now playing number has ${payload.size} bytes")
            return payload.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xFF) }
        }

        /** Which parameters an update holds, for the log: never their values. */
        fun describe(frame: Iap2Frame): String =
            "item ${group(frame, MEDIA_ITEM).keys.sorted()}, playback ${group(frame, PLAYBACK).keys.sorted()}"
    }
}
