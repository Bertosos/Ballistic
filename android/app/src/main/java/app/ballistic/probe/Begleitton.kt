package app.ballistic.probe

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import java.io.Closeable

/**
 * Der Ton zum [Abspieler]: ein MediaPlayer ohne Bildfläche, der also nur die Tonspur spielt. Er gibt den Takt vor, das
 * Bild richtet sich nach ihm; umgekehrt würde der Ton bei jeder Korrektur knacken. Nur von einem Thread aus benutzen.
 */
class Begleitton private constructor(private val player: MediaPlayer) : Closeable {
    /** Läuft der Ton gerade? */
    @Volatile var an = false; private set

    /** Ab dieser Stelle spielen; kommt zurück, sobald wirklich etwas zu hören ist. false: Nach einer halben Sekunde noch nichts. */
    fun spieleAb(us: Long): Boolean {
        val ms = us / 1000
        player.seekTo(ms, MediaPlayer.SEEK_CLOSEST)
        player.start()
        an = true
        val los = System.nanoTime()
        while (System.nanoTime() - los < 500_000_000) {
            if (player.currentPosition.let { it > ms && it < ms + 1000 }) return true
            if (!player.isPlaying && System.nanoTime() - los > 100_000_000) return false // der Ton ist kürzer als das Bild
            Thread.sleep(4)
        }
        return false
    }

    fun halte() {
        if (!an) return
        an = false
        player.pause()
    }

    /** Wann (System.nanoTime) die Stelle us des Videos zu hören ist; null, wenn der Ton steht oder schon zu Ende ist. */
    fun faellig(us: Long): Long? {
        if (!an || !player.isPlaying) return null
        val stelle = player.currentPosition * 1000L
        return System.nanoTime() + (us - stelle) * 1000
    }

    override fun close() = player.release()

    companion object {
        /** null, wenn das Video keinen Ton hat oder er sich nicht abspielen lässt; dann läuft das Bild allein. */
        fun oeffne(ctx: Context, uri: Uri): Begleitton? {
            val quelle = MediaExtractor()
            val hatTon = try {
                Videoquelle.setze(quelle, ctx, uri)
                (0 until quelle.trackCount).any { quelle.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            } catch (_: Exception) {
                false
            } finally {
                quelle.release()
            }
            if (!hatTon) return null
            val p = MediaPlayer()
            return try {
                p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                p.setOnErrorListener { _, _, _ -> true }
                Videoquelle.setze(p, ctx, uri)
                p.prepare()
                Begleitton(p)
            } catch (_: Exception) {
                p.release()
                null
            }
        }
    }
}
