package app.ballistic.probe

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import app.ballistic.kern.Blick
import app.ballistic.kern.Haltung
import app.ballistic.kern.Schlagart
import app.ballistic.kern.Streifen
import app.ballistic.kern.YuvBild
import java.io.Closeable
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sieht sich nach der Auswertung die Schläge in den Ballwechseln noch einmal an, je drei Bilder beim Ausholen: Wohin die Schultern
 * gedreht sind, verrät Vorhand oder Rückhand. Ist hinten so niemand zu finden, hilft der [Personenfinder]. d: schon offenes Video, sonst wird es geöffnet.
 */
class Haltungssuche(private val ctx: Context, private val uri: Uri, private val zeiten: LongArray, private val abbruch: AtomicBoolean, private val d: Dekoder? = null, private val fortschritt: (String) -> Unit) {
    /** Eine Zeile für den Bericht; leer, wenn es nichts anzusehen gab. */
    var bericht = ""; private set

    /** Geht es nicht, etwa weil das Video weg ist, gilt die Regel bis 0.31, siehe [Schlagart]; alles andere stimmt trotzdem. */
    fun sieh(blicke: List<Blick>): List<Haltung> = runCatching {
        if (d != null) sieh(d, blicke) else Dekoder(ctx, uri, null).use { sieh(it, blicke) }
    }.getOrElse {
        if (abbruch.get()) throw it
        Log.w("Haltungssuche", "Körperhaltung nicht angesehen", it)
        bericht = "${ANFANG}nicht angesehen (${it.message})"
        emptyList()
    }

    private fun sieh(d: Dekoder, blicke: List<Blick>): List<Haltung> = Gelenknetz(ctx).use { netz ->
        val start = System.nanoTime()
        val wann = blicke.flatMap { q -> q.bilder.mapIndexed { k, (i, _) -> Triple(i, q, k) } }.filter { it.first < zeiten.size }.groupBy { it.first }.toSortedMap()
        // Lesen und Netz laufen nebeneinander, der Reihe nach: Wer im ersten Bild gefunden wird, wird im nächsten dort gesucht
        val frei = ArrayBlockingQueue<YuvBild>(BILDER).apply { repeat(BILDER) { add(YuvBild(d.breite, d.hoehe)) } }
        val rechner = Executors.newSingleThreadExecutor()
        val laufend = ArrayDeque<Future<*>>()
        // Nur öffnen, wenn er gebraucht wird; geht er nicht, zählt, was ohne ihn zu sehen ist
        val finder = lazy { runCatching { Personenfinder(ctx) }.onFailure { Log.w("Haltungssuche", "Personenfinder geht nicht", it) }.getOrNull() }
        fun leute(b: YuvBild, s: Streifen) = runCatching { finder.value?.leute(b, s) }.onFailure { Log.w("Haltungssuche", "Personenfinder gescheitert", it) }.getOrNull()
        var suche = ""
        var warten = 0L
        try {
            Schluesselbilder(ctx, uri).use { schluessel ->
                var zuletzt = Long.MIN_VALUE
                var fertig = 0
                for ((i, stellen) in wann) {
                    if (abbruch.get()) error("abgebrochen")
                    fortschritt("Die Körperhaltung wird angesehen …\n${100 * fertig++ / wann.size} %")
                    while (laufend.isNotEmpty() && laufend.first().isDone) laufend.removeFirst().get() // Fehler von dort hier melden
                    val t = System.nanoTime()
                    val bild = frei.take()
                    warten += System.nanoTime() - t
                    // Liegt kein Schlüsselbild dazwischen, wäre Springen ein Rückschritt
                    if (zuletzt == Long.MIN_VALUE || schluessel.vor(zeiten[i]) > zuletzt) d.springe(zeiten[i])
                    if (!d.lies(zeiten[i], bild)) break
                    zuletzt = zeiten[i]
                    laufend += rechner.submit { try { for ((_, q, k) in stellen) q.sieh(k, { leute(bild, it) }) { netz.punkte(bild, it) } } finally { frei += bild } }
                }
                laufend.forEach { it.get() }
            }
        } finally {
            rechner.shutdownNow()
            rechner.awaitTermination(10, TimeUnit.SECONDS) // danach werden die Netze geschlossen
            if (finder.isInitialized()) finder.value.let { f ->
                suche = if (f == null) "ohne Personenfinder gesucht" else String.format(Locale.GERMANY, "%d-mal auf ganzer Breite gesucht, je Ausschnitt %.1f, Netz %.1f ms", f.laeufe, f.ausschnittNs / 1e6 / maxOf(1, f.laeufe), f.netzNs / 1e6 / maxOf(1, f.laeufe))
                f?.close()
            }
        }
        val aus = blicke.mapNotNull { it.haltung() } // die übrigen sind nicht angesehen, etwa weil das Video früher endet
        val laeufe = maxOf(1, netz.laeufe)
        bericht = String.format(Locale.GERMANY, "%s%d Schläge angesehen, %d davon entschieden; %d Bilder in %.0f s, je Bild Ausschnitt %.1f, Netz %.1f ms, davon %.0f s auf das Netz gewartet", ANFANG,
            aus.size, aus.count { Schlagart.aus(null, it, false) != null }, netz.laeufe, (System.nanoTime() - start) / 1e9, netz.ausschnittNs / 1e6 / laeufe, netz.netzNs / 1e6 / laeufe, warten / 1e9) +
            if (suche.isEmpty()) "" else "; hinten $suche, ${aus.count { it.ueberall && !it.drehung!!.isNaN() }} Schläge erst so gefunden"
        aus
    }

    companion object {
        const val ANFANG = "Körperhaltung: "
        private const val BILDER = 3 // gelesen und noch nicht angesehen, je rund 3 MB
    }
}

/** Wo das Video Schlüsselbilder hat. Nur dorthin kann der [Dekoder] springen; dazwischen muss er jedes Bild lesen. */
private class Schluesselbilder(ctx: Context, uri: Uri) : Closeable {
    private val quelle = MediaExtractor()

    init {
        try {
            Videoquelle.setze(quelle, ctx, uri)
            quelle.selectTrack((0 until quelle.trackCount).first { quelle.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") })
        } catch (t: Throwable) {
            quelle.release()
            throw t
        }
    }

    /** Zeit des letzten Schlüsselbilds bis zu dieser Zeit [µs]. */
    fun vor(us: Long): Long {
        quelle.seekTo(us, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        return quelle.sampleTime
    }

    override fun close() = quelle.release()
}
