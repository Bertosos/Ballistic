package app.ballistic.probe

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import app.ballistic.kern.Knalle
import app.ballistic.kern.Stueck
import app.ballistic.kern.Tonhoerer
import java.io.Closeable
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Hört in die Tonspur eines Videos hinein und merkt sich, wann es knallt: Daraus kommt die genaue Trefferzeit der Aufschläge.
 * Angehört werden nur die Stellen, an denen es einen geben könnte. Das ganze Match am Stück dauerte am S23 viele Minuten, und ein
 * Aussetzer kurz vor Schluss machte alles zunichte. zeitenUs: Zeitstempel aller Bilder; Stellen und Knalle zählen wie die Ballspur
 * in Bildern. fortschritt: gehört in Prozent.
 */
class Tonspur(
    private val ctx: Context, private val uri: Uri, private val zeitenUs: LongArray, private val fps: Double, private val abbruch: AtomicBoolean,
    private val fortschritt: (Int) -> Unit = {},
) {
    /** Für den Bericht: was angehört wurde oder warum es nicht ging. Leer: noch gar nicht versucht. */
    var bericht = ""; private set
    /** Der Ton ist da, ließ sich aber nicht anhören; vielleicht klappt es beim nächsten Mal. */
    var gescheitert = false; private set

    private val fertig = AtomicInteger()
    private val wiederholt = AtomicInteger()
    private val schluss = AtomicBoolean(false) // ein anderer Leser ist gescheitert

    /** null: kein Ton im Video oder nicht lesbar. Dann zählt wie früher nur das Bild. */
    fun hoere(stellen: List<Stueck>): Knalle? {
        val start = SystemClock.elapsedRealtime()
        fun dauer() = (SystemClock.elapsedRealtime() - start) / 1000.0
        val k = runCatching {
            val teile = stellen.chunked(maxOf(1, (stellen.size + LESER - 1) / LESER))
            val aus = arrayOfNulls<Result<List<Pair<Stueck, Knalle?>>?>>(teile.size)
            teile.mapIndexed { i, t -> thread(name = "tonspur$i") { aus[i] = runCatching { lies(t, stellen.size) }.onFailure { schluss.set(true) } } }.forEach { it.join() }
            check(!abbruch.get()) { "abgebrochen" }
            // Scheitert einer, brechen die anderen nur seinetwegen ab
            aus.firstNotNullOfOrNull { it!!.exceptionOrNull()?.takeIf { f -> f !is Mitgegangen } }?.let { throw it }
            aus.map { it!!.getOrThrow() }
        }.onFailure {
            check(!abbruch.get()) { "abgebrochen" }
            Log.w("Tonspur", "Ohne Ton ausgewertet", it)
            gescheitert = true
            bericht = String.format(Locale.GERMANY, "Ton: nach %.1f s aufgegeben (%s)", dauer(), it.message ?: it.javaClass.simpleName)
        }.getOrNull() ?: return null
        if (k.any { it == null }) { bericht = "Ton: Das Video hat keinen"; return null }
        val alle = k.flatMap { it!! }
        val da = alle.filter { it.second != null }
        bericht = String.format(Locale.GERMANY, "Ton: %d Stellen (%.1f min) in %.1f s angehört", alle.size, stellen.sumOf { it.endInclusive - it.start } / 60, dauer()) +
            (if (da.size < alle.size) ", ${alle.size - da.size} davon stumm" else "") + if (wiederholt.get() > 0) ", $wiederholt noch einmal" else ""
        val knalle = da.flatMap { (s, k) -> k!!.t.indices.filter { k.t[it] in s }.map { k.t[it] to k.anstieg[it] } }
        return Knalle(DoubleArray(knalle.size) { knalle[it].first }, DoubleArray(knalle.size) { knalle[it].second }, gehoert = da.map { it.first })
    }

    /** null: Das Video hat keinen Ton. Sonst zu jeder Stelle die Knalle; dort null, wenn der Ton fehlt oder stumm ist. */
    private fun lies(stellen: List<Stueck>, alle: Int): List<Pair<Stueck, Knalle?>>? = Leser().use { l ->
        if (l.spur < 0) return null
        // Nach dem ersten Sprung könnte der Decoder alles um eine feste Zeit verschieben. Damit das für alle Stellen gleich ist, kommt die erste zweimal
        runCatching { l.hoere(stellen[0]) }
        stellen.map { s ->
            s to runCatching { l.hoere(s) }.getOrElse { f ->
                pruefe()
                Log.w("Tonspur", "Stelle $s noch einmal", f)
                wiederholt.incrementAndGet()
                l.oeffne()
                l.hoere(s)
            }.also { synchronized(fertig) { fortschritt(100 * fertig.incrementAndGet() / alle) } }
        }
    }

    private class Mitgegangen : IllegalStateException("abgebrochen")

    private fun pruefe() { if (abbruch.get() || schluss.get()) throw Mitgegangen() }

    /** Von der Zeit der Ballspur in die echte [µs]. */
    private fun echt(t: Double): Long {
        val k = (t * fps).toInt().coerceIn(0, zeitenUs.size - 2)
        return zeitenUs[k] + ((t * fps - k) * (zeitenUs[k + 1] - zeitenUs[k])).toLong()
    }

    private inner class Leser : Closeable {
        private lateinit var quelle: MediaExtractor
        private var codec: MediaCodec? = null
        private val zeiten = DoubleArray(zeitenUs.size) { zeitenUs[it] / 1e6 }
        private val info = MediaCodec.BufferInfo()
        private var werte = FloatArray(0)
        private var benutzt = false
        /** −1: kein Ton */ var spur = -1; private set

        init { oeffne() }

        fun oeffne() {
            close()
            val q = MediaExtractor()
            quelle = q
            q.setDataSource(ctx, uri, null)
            fun art(i: Int) = q.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            spur = (0 until q.trackCount).firstOrNull { art(it).startsWith("audio/") } ?: return
            q.selectTrack(spur)
            codec = MediaCodec.createDecoderByType(art(spur)).apply { configure(q.getTrackFormat(spur), null, null, 0); start() }
            benutzt = false
        }

        override fun close() {
            codec?.release()
            codec = null
            if (::quelle.isInitialized) quelle.release()
        }

        /** Knalle rund um diese Stelle; null, wenn dort Ton fehlt oder stumm ist. */
        fun hoere(s: Stueck): Knalle? {
            val c = codec!!
            // Etwas früher anfangen: Der Decoder braucht zwei Pakete, bis er stimmt, und ein Knall die Ruhe davor
            val von = maxOf(0, echt(s.start) - VORLAUF_US); val bis = echt(s.endInclusive) + NACHLAUF_US
            quelle.seekTo(von, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            if (benutzt) c.flush() // gleich nach dem Start ginge dabei die Beschreibung des Tons verloren
            benutzt = true
            var hoerer: Tonhoerer? = null
            var rate = 0; var kanaele = 1; var kommazahlen = false
            var zuEnde = false
            var geduld = 0
            while (true) {
                pruefe()
                while (!zuEnde) {
                    val i = c.dequeueInputBuffer(0)
                    if (i < 0) break
                    val n = quelle.readSampleData(c.getInputBuffer(i)!!, 0)
                    zuEnde = n < 0
                    c.queueInputBuffer(i, 0, maxOf(0, n), maxOf(0L, quelle.sampleTime), if (n < 0) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    if (n >= 0) quelle.advance()
                }
                val o = c.dequeueOutputBuffer(info, 10_000)
                if (o < 0) {
                    if (o == MediaCodec.INFO_TRY_AGAIN_LATER) check(++geduld < 300) { "Der Decoder antwortet nicht" }
                    continue
                }
                geduld = 0
                val fertig = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                if (info.size > 0) {
                    if (hoerer == null) {
                        val f = c.outputFormat
                        kanaele = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        kommazahlen = f.getInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT) == AudioFormat.ENCODING_PCM_FLOAT
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        hoerer = Tonhoerer(rate)
                    }
                    val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                    b.position(info.offset).limit(info.offset + info.size)
                    val n = info.size / (if (kommazahlen) 4 else 2) / kanaele
                    if (werte.size < n) werte = FloatArray(n)
                    // Alle Kanäle zusammen
                    if (kommazahlen) b.asFloatBuffer().let { q -> for (k in 0 until n) { var x = 0f; for (j in 0 until kanaele) x += q.get(); werte[k] = x / kanaele } }
                    else b.asShortBuffer().let { q -> for (k in 0 until n) { var x = 0; for (j in 0 until kanaele) x += q.get(); werte[k] = x / (32768f * kanaele) } }
                    hoerer.hoere(werte, n, info.presentationTimeUs / 1e6)
                }
                c.releaseOutputBuffer(o, false)
                if (fertig || hoerer != null && hoerer.ende * 1e6 >= bis) break
            }
            // Beginnt der Ton erst später oder endet er früher als das Bild, sagt Stille dort nichts
            if (hoerer == null || hoerer.luecke || hoerer.beginn * 1e6 > echt(s.start) || hoerer.ende * 1e6 < echt(s.endInclusive)) return null
            return hoerer.knalle().aufBilder(zeiten, fps)
        }
    }

    private companion object {
        const val LESER = 3 // gleichzeitig
        const val VORLAUF_US = 150_000L
        const val NACHLAUF_US = 20_000L
    }
}
