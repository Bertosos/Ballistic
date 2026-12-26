package app.ballistic.probe

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import app.ballistic.kern.Kasten
import app.ballistic.kern.Kleidung
import app.ballistic.kern.Messdaten
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Seite
import app.ballistic.kern.YuvBild
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Sieht sich nach der Auswertung die Spieler bei jedem Aufschlag noch einmal an: Die Farbe des Oberteils verrät, wer wo steht, und
 * je Spieler bleibt ein kleines Bild für die Frage „Wer ist wer?“. Die Bilder liegen nur im privaten Speicher der App.
 */
object Spielersuche {
    private const val HOEHE = 260 // Pixel der gespeicherten Bilder

    private fun ordner(ctx: Context, uri: Uri) = File(File(ctx.filesDir, "spieler"), Ergebnis.kennung(uri))
    private fun seite(s: Seite) = if (s == Seite.VORN) "vorn" else "hinten"
    private fun name(t: Double, s: Seite) = "${(t * 1000).roundToInt()}_${seite(s)}"

    /**
     * leer: der Platz ohne Spieler. doppel: Dort stehen zwei auf jeder Seite, die Farbe sagt dann nichts. bekannt: je Punkt, wie er
     * schon mit Farben und Bildern vorliegt; nur wo das fehlt, wird das Video noch einmal gelesen.
     */
    fun suche(
        ctx: Context, uri: Uri, d: Dekoder, zeiten: LongArray, m: Messdaten, punkte: List<Punktvorschlag>, leer: YuvBild, doppel: Boolean,
        abbruch: AtomicBoolean, bekannt: List<Punktvorschlag?>? = null, fortschritt: (String) -> Unit,
    ): List<Punktvorschlag> {
        val ziel = ordner(ctx, uri).apply { if (bekannt == null) deleteRecursively(); mkdirs() }
        val bild = YuvBild(d.breite, d.hoehe)
        val offen = punkte.size - (bekannt?.count { it != null } ?: 0)
        var nr = 0
        return punkte.mapIndexed { i, p ->
            bekannt?.get(i)?.let { return@mapIndexed p.mit(it.hemdHinten, it.hemdVorn) }
            if (abbruch.get()) error("abgebrochen")
            fortschritt("Spieler werden verglichen …\nPunkt ${++nr} von $offen")
            val t = p.aufschlaege.last()
            val ansichten = m.ansichten(t)
            val farben = Seite.entries.associateWith { ArrayList<DoubleArray>() }
            val bestes = HashMap<Seite, Pair<Double, Bitmap>>()
            val bilder = ansichten.values.flatten().map { it.first }.distinct().sorted().filter { it < zeiten.size }
            if (bilder.isNotEmpty()) d.springe(zeiten[bilder[0]])
            for (i in bilder) {
                if (!d.lies(zeiten[i], bild)) break
                for ((s, l) in ansichten) for ((j, k) in l) if (i == j) {
                    Kleidung.farbe(bild, leer, k, m.lagen?.get(i), m.kamera.f)?.let { farben.getValue(s) += it }
                    // Am besten aufrecht und mit angelegten Armen: Dann ist der Kasten gut zweieinhalbmal so hoch wie breit
                    val krumm = abs(ln(k.h / (2.6 * k.b)))
                    if (krumm < (bestes[s]?.first ?: Double.MAX_VALUE)) bestes[s] = krumm to ausschnitt(bild, k)
                }
            }
            for ((s, b) in bestes) File(ziel, name(t, s) + ".jpg").outputStream().use { b.second.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            if (doppel) p else p.mit(Kleidung.mitte(farben.getValue(Seite.HINTEN)), Kleidung.mitte(farben.getValue(Seite.VORN)))
        }
    }

    private fun ausschnitt(b: YuvBild, k: Kasten): Bitmap {
        val rand = 0.06 * k.h
        val x0 = (k.x - rand).toInt().coerceIn(0, b.w - 2); val x1 = (k.x + k.b + rand).toInt().coerceIn(x0 + 1, b.w - 1)
        val y0 = (k.y - rand).toInt().coerceIn(0, b.h - 2); val y1 = (k.y + k.h + rand).toInt().coerceIn(y0 + 1, b.h - 1)
        val w = x1 - x0 + 1; val h = y1 - y0 + 1
        val voll = Bitmap.createBitmap(IntArray(w * h) { b.rgb(x0 + it % w, y0 + it / w) or (255 shl 24) }, w, h, Bitmap.Config.ARGB_8888)
        return if (h <= HOEHE) voll else Bitmap.createScaledBitmap(voll, maxOf(1, w * HOEHE / h), HOEHE, true)
    }

    /** Ein Bild für die Frage „Wer ist das?“: der Spieler auf dieser Seite beim Aufschlag zu diesem Punkt. */
    class Bildfrage(val zeile: Punktzeile, val seite: Seite, val bild: Bitmap)

    /** Punkte zwischen zwei Seitenwechseln: Da steht jeder immer auf derselben Seite. */
    fun abschnitte(zeilen: List<Punktzeile>): List<List<Punktzeile>> = teile(zeilen) { a, b -> a.werVorn != b.werVorn }

    private fun teile(zeilen: List<Punktzeile>, trennt: (Punktzeile, Punktzeile) -> Boolean): List<List<Punktzeile>> {
        val aus = ArrayList<ArrayList<Punktzeile>>()
        for (z in zeilen) if (aus.isEmpty() || trennt(aus.last().last(), z)) aus += arrayListOf(z) else aus.last() += z
        return aus
    }

    /**
     * alle: ein Bild je Spiel. Danach könnten sie die Seiten gewechselt haben, auch wenn die App nichts davon gemerkt hat; ist ein Spiel
     * auffallend lang, sind es zwei. Sonst nur eins aus jedem Abschnitt ohne Seitenwechsel, aus dem der Nutzer noch keins zugeordnet hat.
     */
    fun fragen(ctx: Context, uri: Uri, zeilen: List<Punktzeile>, alle: Boolean): List<Bildfrage> {
        val ordner = ordner(ctx, uri)
        val bilder = Seite.entries.associateWith { s -> ordner.list().orEmpty().mapNotNull { n -> n.removeSuffix("_${seite(s)}.jpg").takeIf { it != n }?.toLongOrNull()?.let { it / 1000.0 to File(ordner, n) } } }
        // Der Aufschlag kann seit der Aufnahme des Bildes ein wenig gewandert sein, etwa weil die App inzwischen auch den Ton gehört hat
        fun datei(z: Punktzeile, s: Seite) = bilder.getValue(s).map { (t, d) -> z.punkt.aufschlaege.minOf { abs(it - t) } to d }.minByOrNull { it.first }?.takeIf { it.first < DERSELBE_S }?.second
        val bloecke = if (!alle) abschnitte(zeilen) else teile(zeilen) { a, b -> a.werVorn != b.werVorn || a.gewertet != null && b.gewertet != null && a.gewertet!!.spiel != b.gewertet!!.spiel }
        return bloecke.filter { b -> alle || b.none { it.angabe?.aVorn != null } }.flatMap { b ->
            val teile = if (b.size > LANG) listOf(b.subList(0, b.size / 2), b.subList(b.size / 2, b.size)) else listOf(b)
            teile.flatMap { t ->
                // Aus der Mitte, weg von den Seitenwechseln; vorn ist der Spieler größer zu sehen
                val mitte = t.sortedBy { abs(t.indexOf(it) - t.size / 2) }
                fun auf(s: Seite) = mitte.firstNotNullOfOrNull { z -> datei(z, s)?.let { BitmapFactory.decodeFile(it.path) }?.let { Bildfrage(z, s, it) } }
                // Ohne Seitenwechsel wäre sonst nur einer der beiden zu sehen
                if (bloecke.size == 1) listOfNotNull(auf(Seite.VORN), auf(Seite.HINTEN)) else listOfNotNull(auf(Seite.VORN) ?: auf(Seite.HINTEN))
            }
        }
    }

    private const val DERSELBE_S = 1.5 // s; der nächste Punkt beginnt immer deutlich später
    private const val LANG = 9 // Punkte; so lange dauern Spiele selten
}
