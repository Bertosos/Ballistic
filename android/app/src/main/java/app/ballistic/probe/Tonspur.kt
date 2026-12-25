package app.ballistic.probe

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import app.ballistic.kern.Knalle
import app.ballistic.kern.Tonhoerer
import java.io.Closeable
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Hört auf einem eigenen Thread die Tonspur eines Videos ab und merkt sich, wann es knallt: Daraus kommt die genaue Trefferzeit
 * der Aufschläge. zeitenUs: Zeitstempel aller Bilder; die Knalle zählen wie die Ballspur in Bildern. fortschritt: gehört in Prozent.
 */
class Tonspur(
    private val ctx: Context, private val uri: Uri, zeitenUs: LongArray, fps: Double, private val abbruch: AtomicBoolean,
    private val fortschritt: (Long) -> Unit = {},
) : Closeable {
    private val dauerUs = maxOf(1L, zeitenUs.lastOrNull() ?: 1L)
    private val zu = AtomicBoolean(false)
    private var knalle: Knalle? = null
    private val faden = thread(name = "tonspur") {
        knalle = runCatching { hoere()?.aufBilder(DoubleArray(zeitenUs.size) { zeitenUs[it] / 1e6 }, fps) }
            .onFailure { Log.w("Tonspur", "Ohne Ton ausgewertet", it) }.getOrNull()
    }

    /** Wartet, bis alles gehört ist. null: kein Ton im Video, nicht lesbar oder abgebrochen. Ohne ihn zählt wie früher nur das Bild. */
    fun knalle(): Knalle? { faden.join(); return knalle }

    override fun close() = zu.set(true)

    private fun hoere(): Knalle? {
        val quelle = MediaExtractor()
        try {
            quelle.setDataSource(ctx, uri, null)
            fun art(i: Int) = quelle.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            val spur = (0 until quelle.trackCount).firstOrNull { art(it).startsWith("audio/") } ?: return null
            quelle.selectTrack(spur)
            val codec = MediaCodec.createDecoderByType(art(spur))
            try {
                codec.configure(quelle.getTrackFormat(spur), null, null, 0)
                codec.start()
                return dekodiere(quelle, codec)
            } finally {
                codec.release()
            }
        } finally {
            quelle.release()
        }
    }

    private fun dekodiere(quelle: MediaExtractor, codec: MediaCodec): Knalle? {
        val info = MediaCodec.BufferInfo()
        var hoerer: Tonhoerer? = null
        var rate = 0
        var kanaele = 1
        var kommazahlen = false
        var werte = FloatArray(0)
        var eingabeZuEnde = false
        var geduld = 0
        var prozent = -1L
        while (true) {
            if (zu.get() || abbruch.get()) return null
            while (!eingabeZuEnde) {
                val i = codec.dequeueInputBuffer(0)
                if (i < 0) break
                val n = quelle.readSampleData(codec.getInputBuffer(i)!!, 0)
                eingabeZuEnde = n < 0
                codec.queueInputBuffer(i, 0, maxOf(0, n), maxOf(0L, quelle.sampleTime), if (n < 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                if (n >= 0) quelle.advance()
            }
            val o = codec.dequeueOutputBuffer(info, 10_000)
            if (o < 0 && o != MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                check(++geduld < 500) { "Der Ton-Decoder antwortet nicht" }
                continue
            }
            geduld = 0
            if (o < 0 || hoerer == null) {
                val f = codec.outputFormat
                kanaele = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                kommazahlen = f.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) == AudioFormat.ENCODING_PCM_FLOAT
                val neu = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                check(hoerer == null || neu == rate) { "Abtastrate wechselt mittendrin" }
                rate = neu
                hoerer = hoerer ?: Tonhoerer(rate)
                if (o < 0) continue
            }
            if (info.size > 0) {
                val b = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                b.position(info.offset).limit(info.offset + info.size)
                val n = info.size / (if (kommazahlen) 4 else 2) / kanaele
                if (werte.size < n) werte = FloatArray(n)
                // Alle Kanäle zusammen
                if (kommazahlen) b.asFloatBuffer().let { q -> for (k in 0 until n) { var x = 0f; for (j in 0 until kanaele) x += q.get(); werte[k] = x / kanaele } }
                else b.asShortBuffer().let { q -> for (k in 0 until n) { var x = 0; for (j in 0 until kanaele) x += q.get(); werte[k] = x / (32768f * kanaele) } }
                hoerer.hoere(werte, n, info.presentationTimeUs / 1e6)
                val p = (100 * info.presentationTimeUs / dauerUs).coerceIn(0, 100)
                if (p > prozent) { prozent = p; fortschritt(p) }
            }
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return hoerer.knalle()
        }
    }
}
