package com.andrerinas.openheadunit.main.dash

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.andrerinas.openheadunit.utils.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors

/**
 * The song Android Auto is playing, for the dashboard's now-playing card.
 *
 * Fed by AapService from the phone's media metadata and playback status. The last song (text
 * and album art) is saved, so while no phone is connected the card can show it paused.
 */
object NowPlayingRepository {

    data class Song(
        val title: String,
        val artist: String,
        val album: String?,
        val art: Bitmap?,
        val durationSec: Int?,
        val playing: Boolean,
        /** True while it comes from a connected phone; false = the saved last song. */
        val live: Boolean,
    )

    private const val PREFS = "drivxfnx-now-playing"
    private const val ART_FILE = "dash_last_art"
    private const val ART_MAX_PX = 512

    private val mutable = MutableStateFlow<Song?>(null)
    val song: StateFlow<Song?> = mutable.asStateFlow()

    @Volatile private var loaded = false
    /** The bytes of the last cover that could be opened: the phone sends a song several times. */
    private var lastArt: ByteArray? = null
    /** One after the other: the cover of the newest message has to be the one that stays. */
    private val saver = Executors.newSingleThreadExecutor()

    /** Load the saved last song once (cheap; call from the dashboard). */
    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val app = context.applicationContext
        Thread {
            try {
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                val title = prefs.getString("title", null)?.takeIf { it.isNotBlank() } ?: return@Thread
                val art = File(app.filesDir, ART_FILE).takeIf { it.isFile }?.readBytes()?.let(::decode)
                val saved = Song(
                    title = title,
                    artist = prefs.getString("artist", "").orEmpty(),
                    album = prefs.getString("album", null),
                    art = art,
                    durationSec = prefs.getInt("duration", -1).takeIf { it > 0 },
                    playing = false,
                    live = false,
                )
                // A live song may have arrived meanwhile; never replace it with the saved one.
                mutable.compareAndSet(null, saved)
            } catch (e: Exception) {
                AppLog.w("Dashboard: could not load the last song: ${e.message}")
            }
        }.start()
    }

    /** New metadata from the phone. [artBytes] null = none in this message (keep the old art for the same song). */
    fun onMetadata(context: Context, title: String, artist: String, album: String?, artBytes: ByteArray?, durationSec: Int?) {
        loaded = true
        val old = mutable.value
        val sameSong = old != null && old.title == title && old.artist == artist
        val sameArt = sameSong && (artBytes == null || old?.art != null && artBytes.contentEquals(lastArt))
        val newArt = if (sameArt) null else artBytes?.let(::decode)
        if (newArt != null) lastArt = artBytes
        val art = newArt ?: if (sameSong) old?.art else null
        mutable.value = Song(title, artist, album, art, durationSec, playing = old?.playing ?: false, live = true)
        save(context.applicationContext, title, artist, album, durationSec, artBytes.takeIf { newArt != null }, keepArt = sameSong)
    }

    fun onPlaying(playing: Boolean) {
        val old = mutable.value ?: return
        if (old.playing != playing || !old.live) mutable.value = old.copy(playing = playing, live = true)
    }

    /** The phone went away: keep the song on screen, paused, as the saved last song. */
    fun onDisconnected() {
        val old = mutable.value ?: return
        mutable.value = old.copy(playing = false, live = false)
    }

    private fun decode(bytes: ByteArray): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= ART_MAX_PX && bounds.outHeight / (sample * 2) >= ART_MAX_PX) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?.let(::withoutBars)
    } catch (e: Exception) {
        AppLog.w("Dashboard: album art not decodable: ${e.message}")
        null
    }

    /** A tall picture between bars becomes a square of the picture alone, from a little below its top: heads are there. */
    private fun withoutBars(cover: Bitmap): Bitmap {
        val w = cover.width
        val h = cover.height
        val bar = CoverBars.width(List(CoverBars.ROWS) { i ->
            IntArray(w).also { cover.getPixels(it, 0, w, 0, (2 * i + 1) * h / (2 * CoverBars.ROWS), w, 1) }
        })
        if (bar == 0) return cover
        val side = minOf(w - 2 * bar, h)
        return Bitmap.createBitmap(cover, (w - side) / 2, (h - side) / 5, side, side)
    }

    private fun save(app: Context, title: String, artist: String, album: String?, durationSec: Int?, artBytes: ByteArray?, keepArt: Boolean) {
        saver.execute {
            try {
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString("title", title).putString("artist", artist).putString("album", album)
                    .putInt("duration", durationSec ?: -1).apply()
                val file = File(app.filesDir, ART_FILE)
                when {
                    artBytes != null -> file.writeBytes(artBytes)
                    !keepArt -> file.delete()
                }
            } catch (e: Exception) {
                AppLog.w("Dashboard: could not save the last song: ${e.message}")
            }
        }
    }
}
