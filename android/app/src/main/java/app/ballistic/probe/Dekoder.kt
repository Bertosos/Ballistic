package app.ballistic.probe

import android.content.Context
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import android.view.Surface
import app.ballistic.kern.Nativ
import app.ballistic.kern.YuvBild
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * Liest ein Video Bild für Bild. Mit Surface für den Player, ohne für die Auswertung (Bilder als YUV).
 * Nur von einem Thread aus benutzen.
 */
class Dekoder(ctx: Context, uri: Uri, surface: Surface?) : Closeable {
    private val quelle = MediaExtractor()
    private val codec: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private val kopfdaten: List<ByteBuffer>
    private var kopfFehlt = 0 // so viele Kopfdaten müssen vor dem nächsten Bild noch einmal hinein
    private var gefuettert = false
    private var kamEtwas = false // seit dem Start schon etwas herausgekommen?
    private var eingabeZuEnde = false
    private var zuEnde = false
    private var sprung = -1L // dorthin ging es zuletzt, bis das erste Bild von dort kommt
    private var versuche = 0

    /** So oft meldete der Decoder nach einem Sprung noch das alte Ende des Videos. */
    @Volatile var altesEnde = 0; private set

    private val vollBreite: Int
    private val vollHoehe: Int
    private val teiler: Int
    val drehung: Int
    val breite: Int
    val hoehe: Int

    /** Zeitstempel des zuletzt gelieferten Bildes in µs. */
    val zeitUs get() = info.presentationTimeUs

    init {
        try {
            quelle.setDataSource(ctx, uri, null)
            val spur = (0 until quelle.trackCount).firstOrNull {
                quelle.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")
            } ?: error("Die Datei enthält kein Video")
            quelle.selectTrack(spur)
            val f = quelle.getTrackFormat(spur)
            vollBreite = f.getInteger(MediaFormat.KEY_WIDTH)
            vollHoehe = f.getInteger(MediaFormat.KEY_HEIGHT)
            drehung = f.getInteger(MediaFormat.KEY_ROTATION, 0)
            teiler = if (vollBreite > 2200) 2 else 1 // 4K halbieren, mehr bringt der Auswertung nichts
            breite = vollBreite / teiler / 2 * 2
            hoehe = vollHoehe / teiler / 2 * 2
            kopfdaten = listOf("csd-0", "csd-1", "csd-2").mapNotNull { f.getByteBuffer(it) }.map { it.duplicate() }
            if (surface == null) f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            codec = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(f, surface, null, 0)
                codec.start()
            } catch (t: Throwable) {
                codec.release()
                throw t
            }
        } catch (t: Throwable) {
            quelle.release()
            throw t
        }
    }

    /** Zeitstempel aller Bilder in Anzeigereihenfolge (ohne zu dekodieren); steht danach wieder am Anfang. */
    fun zeiten(): LongArray {
        val t = ArrayList<Long>()
        quelle.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        while (quelle.sampleTime >= 0) {
            t += quelle.sampleTime
            if (!quelle.advance()) break
        }
        springe(0)
        return t.toLongArray().apply { sort() }
    }

    /** Zum Schlüsselbild vor dieser Zeit; danach liefert [naechstes] die Bilder ab dort. */
    fun springe(us: Long) {
        sprung = us
        versuche = 0
        suche(us)
    }

    private fun suche(us: Long) {
        quelle.seekTo(us, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        if (gefuettert) {
            codec.flush()
            // Zu früh geleert, gehen die Kopfdaten (Auflösung usw.) verloren, und kein Bild käme mehr heraus
            if (!kamEtwas) kopfFehlt = kopfdaten.size
        }
        eingabeZuEnde = false
        zuEnde = false
    }

    /** Nummer des nächsten Ausgabepuffers oder -1 am Ende. Danach [zeige] oder [kopiere] aufrufen. */
    fun naechstes(): Int {
        var geduld = 0
        while (!zuEnde) {
            while (!eingabeZuEnde) {
                val i = codec.dequeueInputBuffer(0)
                if (i < 0) break
                gefuettert = true
                if (kopfFehlt > 0) {
                    val k = kopfdaten[kopfdaten.size - kopfFehlt--].duplicate().apply { rewind() }
                    val n = k.remaining()
                    codec.getInputBuffer(i)!!.put(k)
                    codec.queueInputBuffer(i, 0, n, 0, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)
                    continue
                }
                val n = quelle.readSampleData(codec.getInputBuffer(i)!!, 0)
                if (n < 0) {
                    codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eingabeZuEnde = true
                } else {
                    codec.queueInputBuffer(i, 0, n, quelle.sampleTime, 0)
                    quelle.advance()
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o >= 0 || o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) kamEtwas = true
            if (o < 0) {
                check(++geduld < 500) { "Der Video-Decoder antwortet nicht" }
                continue
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                zuEnde = true
                if (info.size == 0) {
                    codec.releaseOutputBuffer(o, false)
                    // Ab einem Schlüsselbild gibt es immer mindestens eines. Kam keines, stammt die Meldung noch von vor dem Sprung
                    if (sprung < 0 || ++versuche > 3) return -1
                    altesEnde++
                    Log.w("Dekoder", "Altes Ende nach dem Sprung zu $sprung")
                    suche(sprung)
                    continue
                }
            }
            sprung = -1
            return o
        }
        return -1
    }

    fun zeige(puffer: Int, sichtbar: Boolean) = codec.releaseOutputBuffer(puffer, sichtbar)

    /** Bild in ein [YuvBild] kopieren und den Puffer freigeben. */
    fun kopiere(puffer: Int, ziel: YuvBild) {
        val bild = codec.getOutputImage(puffer) ?: error("Der Decoder liefert keine lesbaren Bilder")
        bild.use {
            ebene(it, 0, ziel.y, breite, hoehe)
            ebene(it, 1, ziel.u, breite / 2, hoehe / 2)
            ebene(it, 2, ziel.v, breite / 2, hoehe / 2)
        }
        codec.releaseOutputBuffer(puffer, false)
        if (drehung == 180) for (e in arrayOf(ziel.y, ziel.u, ziel.v)) e.reverse()
    }

    private var zeile = ByteArray(0)

    /** Vorwärts bis zum Bild mit dieser Zeit; false: Das Video ist vorher zu Ende. */
    fun lies(us: Long, ziel: YuvBild): Boolean {
        while (true) {
            val o = naechstes()
            if (o < 0) return false
            if (zeitUs >= us) { kopiere(o, ziel); return true }
            zeige(o, false)
        }
    }

    private fun ebene(b: Image, nr: Int, ziel: ByteArray, w: Int, h: Int) {
        val p = b.planes[nr]
        val f = if (nr == 0) 1 else 2 // Farbe liegt in halber Auflösung vor
        val zehnBit = b.planes[0].pixelStride == 2
        val quer = p.pixelStride * teiler
        val ab = b.cropRect.left / f * p.pixelStride + if (zehnBit) 1 else 0 // bei 10 Bit genügt das obere Byte
        val puffer = p.buffer
        if (Nativ.kopiere(puffer, b.cropRect.top / f * p.rowStride + ab, p.rowStride * teiler, quer, ziel, w, h)) return
        val laenge = (w - 1) * quer + 1
        if (zeile.size < laenge) zeile = ByteArray(laenge)
        for (y in 0 until h) {
            puffer.position((b.cropRect.top / f + y * teiler) * p.rowStride + ab)
            if (quer == 1) {
                puffer.get(ziel, y * w, w)
            } else {
                puffer.get(zeile, 0, laenge)
                var q = 0
                for (x in y * w until (y + 1) * w) { ziel[x] = zeile[q]; q += quer }
            }
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
        quelle.release()
    }
}
