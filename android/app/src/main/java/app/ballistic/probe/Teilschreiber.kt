package app.ballistic.probe

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Schreibt eine lange Aufnahme lückenlos in mehrere nummerierte MP4-Dateien. Gewechselt wird immer an
 * einem Schlüsselbild, deshalb fehlt zwischen zwei Teilen kein Bild. Jeder fertige Teil ist sofort eine
 * vollständige Datei: Stürzt etwas ab, ist höchstens der laufende Teil verloren.
 *
 * Bild und Ton kommen aus zwei Threads; der Ton wartet, bis das Bild so weit ist, damit er im richtigen Teil landet.
 */
class Teilschreiber(
    private val ctx: Context, private val basisname: String, private val mitTon: Boolean,
    private val teilUs: Long, private val log: (String) -> Unit,
    /** hierhin statt in die Galerie */ private val datei: java.io.File? = null,
) {
    private class Teil(val uri: Uri, val fd: ParcelFileDescriptor, val muxer: MediaMuxer, val name: String, val startUs: Long) {
        var bild = -1
        var ton = -1
        var bytes = 0L
        var bilder = 0
        var toene = 0
        var bisUs = startUs // letztes Bild
    }

    /** Schon angelegt, aber noch leer */ private class Datei(val uri: Uri, val fd: ParcelFileDescriptor, val name: String)
    private class Probe(val daten: ByteBuffer, val zeitUs: Long, val flags: Int)

    private val neuerTeil = AtomicBoolean(false)
    private var bildFormat: MediaFormat? = null
    private var tonFormat: MediaFormat? = null
    private var teil: Teil? = null
    private var voriger: Teil? = null // bleibt offen, bis sein letzter Ton da ist
    private val tonWartet = ArrayDeque<Probe>()
    private var letztesBildUs = -1L
    private var tonVersatzUs = 0L
    private var letzterTonUs = -1L // zuletzt angekommen, in der Zeit der Bilder; -1: noch keiner
    private var zu = false
    @Volatile var teile = 0; private set
    val fertigeTeile = ArrayList<Uri>()
    private var naechste: FutureTask<Datei>? = null
    private var naht: Teil? = null // seit dem Wechsel noch keine Sekunde vorbei
    private var abstandUs = 0L // seitdem der größte zwischen zwei Bildern
    private var ueblichUs = 0L

    /** Beim nächsten Schlüsselbild (höchstens 1 s) einen neuen Teil beginnen, z. B. nach einem Game. */
    fun trenne() { neuerTeil.set(true); synchronized(this) { if (teil != null && !zu) bereite() } }

    /** Die Datei für den nächsten Teil schon vorher anlegen: Beim Wechsel darf der Encoder nicht warten müssen, sonst gingen Bilder verloren. */
    private fun bereite() {
        if (naechste != null || datei != null) return
        val nr = teile + 1
        naechste = FutureTask { lege(nr) }.also { Thread(it, "naechsterteil").start() }
    }

    @Synchronized fun bildFormat(f: MediaFormat) { bildFormat = f }
    @Synchronized fun tonFormat(f: MediaFormat) { tonFormat = f }

    /** Ab jetzt geht kein Bild mehr verloren; vorher beginnt die Datei erst beim nächsten Schlüsselbild. */
    val tonBereit @Synchronized get() = !mitTon || tonFormat != null

    @Synchronized
    fun bild(b: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (zu) return
        val schluessel = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
        val t = teil
        if (t == null) {
            // Die Datei beginnt mit einem Schlüsselbild, und beide Spuren müssen vorher bekannt sein
            if (!schluessel || bildFormat == null || (mitTon && tonFormat == null)) return
            // Manche Kameras stempeln mit der Uhr, die im Standby weiterläuft, der Ton immer mit der anderen
            val uhr = System.nanoTime() / 1000
            val standby = SystemClock.elapsedRealtimeNanos() / 1000 - uhr
            if (abs(info.presentationTimeUs - uhr - standby) < abs(info.presentationTimeUs - uhr)) tonVersatzUs = standby
            teil = oeffne(info.presentationTimeUs)
        } else if (schluessel && (neuerTeil.get() || info.presentationTimeUs - t.startUs >= teilUs)) {
            neuerTeil.set(false)
            schreibeTon(info.presentationTimeUs)
            voriger?.let(::schliesse)
            voriger = t
            teil = oeffne(info.presentationTimeUs)
            naht = teil
            abstandUs = 0
            ueblichUs = (t.bisUs - t.startUs) / maxOf(1, t.bilder - 1)
        } else if (info.presentationTimeUs - t.startUs >= teilUs - VORHER_US) bereite()
        val z = teil!!
        if (naht === z) {
            abstandUs = maxOf(abstandUs, info.presentationTimeUs - letztesBildUs)
            if (info.presentationTimeUs - z.startUs > 1_000_000) {
                naht = null
                log("  Wechsel zu Teil $teile: höchstens %.1f ms zwischen zwei Bildern, üblich sind %.1f ms".format(Locale.GERMANY, abstandUs / 1000.0, ueblichUs / 1000.0))
            }
        }
        schreibe(z, z.bild, b, info.offset, info.size, info.presentationTimeUs, info.flags)
        z.bilder++
        z.bisUs = info.presentationTimeUs
        letztesBildUs = info.presentationTimeUs
        schreibeTon(letztesBildUs)
        voriger?.let { if (!mitTon || info.presentationTimeUs - z.startUs > 2_000_000) { schliesse(it); voriger = null } }
    }

    @Synchronized
    fun ton(b: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (zu) return
        val kopie = ByteBuffer.allocateDirect(info.size)
        b.position(info.offset).limit(info.offset + info.size)
        kopie.put(b).flip()
        tonWartet += Probe(kopie, info.presentationTimeUs, info.flags)
        letzterTonUs = info.presentationTimeUs + tonVersatzUs
        if (letztesBildUs >= 0) schreibeTon(letztesBildUs)
        while (tonWartet.size > 500) tonWartet.removeFirst() // etwa 10 s ohne Bild: Aufnahme hat noch nicht begonnen
    }

    /** Ton bis zu dieser Zeit auf die offenen Teile verteilen. */
    private fun schreibeTon(bisUs: Long) {
        val t = teil ?: return
        while (tonWartet.isNotEmpty() && tonWartet.first().zeitUs + tonVersatzUs < bisUs) {
            val p = tonWartet.removeFirst()
            val zeit = p.zeitUs + tonVersatzUs
            val z = if (zeit >= t.startUs) t else voriger ?: continue
            if (zeit >= z.startUs) schreibe(z, z.ton, p.daten, 0, p.daten.remaining(), zeit, p.flags)
        }
    }

    private val info = MediaCodec.BufferInfo()

    private fun schreibe(z: Teil, spur: Int, b: ByteBuffer, ab: Int, n: Int, zeitUs: Long, flags: Int) {
        info.set(ab, n, zeitUs - z.startUs, flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
        z.muxer.writeSampleData(spur, b, info)
        z.bytes += n
        if (spur == z.ton) z.toene++
    }

    private fun lege(nr: Int): Datei {
        val name = "%s_%03d.mp4".format(basisname, nr)
        val uri = datei?.let(Uri::fromFile) ?: Galerie.neu(ctx, name)
        return Datei(uri, ctx.contentResolver.openFileDescriptor(uri, "rw") ?: error("Datei nicht beschreibbar"), name)
    }

    private fun oeffne(startUs: Long): Teil {
        val nr = ++teile
        val d = naechste?.let { runCatching { it.get() }.getOrNull() } ?: lege(nr)
        naechste = null
        val m = MediaMuxer(d.fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        return Teil(d.uri, d.fd, m, d.name, startUs).apply {
            bild = m.addTrack(bildFormat!!)
            if (mitTon) ton = m.addTrack(tonFormat!!)
            m.start()
        }
    }

    /** Datei abschließen; dauert bei großen Teilen etwas, deshalb in einem eigenen Thread. */
    private fun schliesse(t: Teil) {
        val stumm = if (!mitTon || t.toene > 0) "" else
            ", OHNE TON" + if (letzterTonUs < 0) " (nichts vom Mikrofon gekommen)" else " (letzter Ton %+d ms zum letzten Bild)".format((letzterTonUs - t.bisUs) / 1000)
        val th = Thread {
            try {
                t.muxer.stop()
                t.muxer.release()
                t.fd.close()
                if (datei == null) Galerie.fertig(ctx, t.uri)
                synchronized(fertigeTeile) { fertigeTeile += t.uri }
                log("  ✓ ${t.name}: ${t.bilder} Bilder, ${t.bytes / 1_000_000} MB$stumm")
            } catch (e: Throwable) {
                log("  ✗ ${t.name} konnte nicht abgeschlossen werden: ${e.message ?: e}")
            }
        }
        synchronized(schliesser) { schliesser += th }
        th.start()
    }

    private val schliesser = ArrayList<Thread>()

    /** Rest schreiben und warten, bis alle Dateien fertig sind. */
    fun ende() {
        synchronized(this) {
            if (!zu) {
                schreibeTon(letztesBildUs)
                zu = true
                voriger?.let(::schliesse)
                teil?.let(::schliesse)
                voriger = null
                teil = null
                // Angelegt, aber nicht mehr gebraucht
                naechste?.let { f -> runCatching { f.get().let { it.fd.close(); ctx.contentResolver.delete(it.uri, null, null) } } }
                naechste = null
            }
        }
        for (t in synchronized(schliesser) { schliesser.toList() }) t.join(60_000)
    }

    private companion object { const val VORHER_US = 3_000_000L }
}
