package app.ballistic.probe

import android.content.Context
import android.net.Uri
import android.util.Log
import app.ballistic.kern.Blick
import app.ballistic.kern.Haltung
import app.ballistic.kern.Schlagart
import app.ballistic.kern.YuvBild
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sieht sich nach der Auswertung die Schläge noch einmal an, bei denen der Ball nicht verrät, ob es Vorhand oder Rückhand war, je fünf
 * Bilder kurz vor dem Treffer. d: schon offenes Video, sonst wird es geöffnet.
 */
class Haltungssuche(private val ctx: Context, private val uri: Uri, private val zeiten: LongArray, private val abbruch: AtomicBoolean, private val d: Dekoder? = null, private val fortschritt: (String) -> Unit) {
    /** Eine Zeile für den Bericht; leer, wenn es nichts anzusehen gab. */
    var bericht = ""; private set

    /** Geht es nicht, etwa weil das Video weg ist, bleiben die Schläge offen; alles andere stimmt trotzdem. */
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
        val bild = YuvBild(d.breite, d.hoehe)
        val je = blicke.map { arrayOfNulls<DoubleArray>(it.bilder.size) }
        val wann = blicke.flatMapIndexed { b, q -> q.bilder.mapIndexed { k, (i, _) -> Triple(i, b, k) } }.filter { it.first < zeiten.size }.groupBy { it.first }.toSortedMap()
        var zuletzt = Long.MIN_VALUE
        var fertig = 0
        for ((i, stellen) in wann) {
            if (abbruch.get()) error("abgebrochen")
            fortschritt("Die Körperhaltung wird angesehen …\n${100 * fertig++ / wann.size} %")
            // Liegt das nächste Bild nah, ist Weiterlesen schneller als zum Schlüsselbild davor zu springen
            if (zuletzt == Long.MIN_VALUE || zeiten[i] - zuletzt > SPRUNG_US) d.springe(zeiten[i])
            if (!d.lies(zeiten[i], bild)) break
            zuletzt = zeiten[i]
            for ((_, b, k) in stellen) je[b][k] = netz.haende(bild, blicke[b].bilder[k].second)
        }
        val aus = blicke.mapIndexed { b, q -> q.haltung(je[b].asList()) }
        bericht = String.format(Locale.GERMANY, "%s%d Schläge angesehen, %d davon entschieden; %d Bilder in %.0f s, je Bild Ausschnitt %.1f, Netz %.1f ms", ANFANG,
            aus.size, aus.count { Schlagart.aus(null, it, false) != null }, netz.laeufe, (System.nanoTime() - start) / 1e9, netz.ausschnittNs / 1e6 / maxOf(1, netz.laeufe), netz.netzNs / 1e6 / maxOf(1, netz.laeufe))
        aus
    }

    companion object {
        const val ANFANG = "Körperhaltung: "
        private const val SPRUNG_US = 700_000L
    }
}
