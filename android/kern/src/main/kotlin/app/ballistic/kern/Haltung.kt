package app.ballistic.kern

import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * drehung: Wie weit war beim Ausholen die rechte Schulter weiter hinten als die linke, vom Spieler aus, in Körperhöhen? NaN: angesehen,
 * aber niemand zu erkennen; null: noch nicht angesehen, dafür gibt es die [haende] einer Auswertung bis 0.31. ueberall: gesucht
 * auf der ganzen Platzbreite, weil weder Kasten noch Ball geholfen haben; bis 0.44 gab es das nicht.
 */
class Haltung(val t: Double, val seite: Seite, val drehung: Double?, val haende: Haende? = null, val ueberall: Boolean = false) {
    /** Lohnt es sich, noch einmal hinzusehen? */
    internal val offen get() = drehung == null || drehung.isNaN() && seite == Seite.HINTEN && !ueberall
}

/** Abstand der Hände von der Körpermitte kurz vor dem Treffer in Körperhöhen, positiv = rechts, vom Spieler aus. NaN: nicht zu erkennen. */
class Haende(val rechts: Double, val links: Double)

/**
 * Diese Bilder soll sich das Gelenknetz für den Schlag zur Zeit t ansehen, in dieser Reihenfolge, jeweils mit dem Kasten des Spielers.
 * Fehlt er oder ist darin niemand zu erkennen, wird der Spieler an der Stelle [amBall] neben dem Ball gesucht, und wenn auch das nichts
 * hilft, im ganzen [streifen] (Python `Look`).
 */
class Blick(val t: Double, val seite: Seite, val bilder: List<Pair<Int, Kasten?>>, val amBall: Kasten? = null, val streifen: Streifen? = null) {
    private val drehungen = DoubleArray(bilder.size) { Double.NaN }
    private var stelle = amBall
    private var gefunden = false
    private var gesehen = 0
    private val leute = Array(bilder.size) { emptyList<Mensch>() }
    private val ihre = Array(bilder.size) { emptyList<Double>() }
    private var ueberall = streifen != null

    /**
     * Das k-te Bild ansehen. netz: Ausgabe des Gelenknetzes für das Quadrat um diesen Kasten, siehe [Koerper.ausschnitt]; null: kein Mensch zu
     * erkennen. finder: alle Menschen in diesem Streifen, siehe [Streifen.leute]; null: Es gibt keinen Personenfinder.
     */
    fun sieh(k: Int, finder: (Streifen) -> List<Mensch>? = { null }, netz: (Kasten) -> FloatArray?) {
        gesehen++
        val p = bilder[k].second?.let(netz)
        drehungen[k] = if (p != null) Koerper.drehung(p) else suche(netz)
        if (streifen == null || !drehungen[k].isNaN()) return
        // Welcher der Schläger ist, zeigt sich erst nach allen Bildern; dann ist dieses nicht mehr da
        leute[k] = finder(streifen) ?: return Unit.also { ueberall = false }
        ihre[k] = leute[k].map { m -> netz(Koerper.mensch(m.x, m.y, m.h))?.let(Koerper::drehung) ?: Double.NaN }
    }

    private fun suche(netz: (Kasten) -> FloatArray?): Double {
        val s = stelle ?: return Double.NaN
        val x = s.x + s.b / 2; val y = s.y + s.h / 2
        for ((neben, kante) in if (gefunden) Koerper.DORT else Koerper.VERSUCHE) {
            var a = Koerper.mensch(x + neben * s.h, y, kante * s.h / Koerper.AUSSCHNITT)
            var p = netz(a) ?: continue
            val m = Koerper.umriss(p, a)
            if (m.h <= Koerper.KLEINSTER * s.h || m.h >= Koerper.GROESSTER * s.h) continue
            val mitte = m.x + m.b / 2; val hoehe = m.y + m.h / 2
            if (!gefunden) { // noch einmal, genau auf ihn
                val b = Koerper.mensch(mitte, hoehe - 0.04 * m.h, m.h)
                netz(b)?.let { p = it; a = b }
            }
            stelle = Koerper.mensch(mitte, hoehe, m.h.coerceIn(0.75 * s.h, 1.3 * s.h)); gefunden = true
            return Koerper.drehung(p) * a.h / m.h
        }
        return Double.NaN
    }

    /** Einzelne Bilder liegen daneben, deshalb der Median. null: Es fehlen noch Bilder, um zu sagen, dass niemand zu erkennen ist. */
    fun haltung(): Haltung? {
        var da = drehungen.filter { !it.isNaN() }
        if (da.size < Koerper.MINDESTENS) {
            if (gesehen < bilder.size) return null
            val weg = streifen?.verfolge(leute.toList(), amBall?.let { it.x + it.b / 2 })
            da = weg.orEmpty().withIndex().mapNotNull { (a, j) -> j?.let { ihre[a][it] } }.filter { !it.isNaN() }
            if (da.size < Koerper.MINDESTENS) return Haltung(t, seite, Double.NaN, ueberall = ueberall)
        }
        return Haltung(t, seite, median(da.toDoubleArray()) * if (seite == Seite.VORN) -1 else 1, ueberall = drehungen.count { !it.isNaN() } < Koerper.MINDESTENS)
    }
}

/**
 * Vorhand oder Rückhand an der Körperhaltung: Beim Rechtshänder geht zur Vorhand die rechte Schulter nach hinten, zur Rückhand die linke.
 * Das zeigt sich schon 0,4 bis 0,2 s vor dem Treffer. Das Gelenknetz (MediaPipe Pose Landmarker „full“) rechnet die App; hier stehen
 * Auswahl der Bilder, Eingabe und Regel (Python `strokes.py`). Den Menschen muss es meist nicht suchen, sein Kasten ist bekannt.
 */
object Koerper {
    const val KANTE = 256 // Pixel, Eingabe des Netzes
    const val WERTE = 195 // Ausgabe: 39 Punkte zu x, y, z, Sichtbarkeit, Anwesenheit
    internal const val AUSSCHNITT = 1.5 // Seite des Quadrats in Kastenhöhen
    private val VOR = listOf(12, 9, 6) // Bilder vor dem Treffer bei 30 Bildern je Sekunde
    private const val KASTEN_NAH = 16.0 / 30 // s; so weit darf der nächste Kasten vom Bild entfernt sein
    internal const val MINDESTENS = 2 // Bilder mit erkanntem Menschen
    internal const val MIN_DREHUNG = 0.15 // Körperhöhen; an 539 von Hand bestimmten Schlägen aus fünf Videos gewählt, von 0,1 bis 0,2 kaum ein Unterschied

    // Körperhöhen; Regel bis 0.31 für Auswertungen, die nur die Hände kennen
    private const val GRENZE = 0.03
    private const val ZWEIFEL = 0.05

    private const val BALL_NAH = 0.25 // s; so nah am Treffer muss der Ball zu sehen sein, damit der Spieler neben ihm gesucht wird
    private const val AN_DER_LINIE = 12.5 // m vom Netz, wenn der Treffpunkt unbekannt ist
    /** Ausschnitte um den Ball: Versatz zur Seite und Kantenlänge in Körperhöhen */
    internal val VERSUCHE = listOf(0.0 to 2.0, -0.6 to 1.7, 0.6 to 1.7)
    internal val DORT = listOf(0.0 to AUSSCHNITT)
    internal const val KLEINSTER = 0.6; internal const val GROESSTER = 1.5 // so groß darf der gefundene Mensch sein, gemessen an der erwarteten Körperhöhe
    private const val GANZ = 1.12 // Körperhöhe, gemessen an der Strecke Nase - Fuß

    /** kasten: der Spieler in einem Bild. null: Er ist rund um den Schlag nie zu sehen, und weder Ball noch streifen verraten, wo er steht. */
    internal fun blick(t: Double, seite: Seite, fps: Double, bilder: Int, amBall: Kasten? = null, streifen: Streifen? = null, kasten: (Int) -> Kasten?): Blick? {
        val treffer = rundeGanz(t * fps); val nah = rundeGanz(KASTEN_NAH * fps)
        val l = VOR.map { treffer - rundeGanz(it / 30.0 * fps) }.filter { it in 0 until bilder }.map { i ->
            i to (0..nah).firstNotNullOfOrNull { d -> listOf(i - d, i + d).filter { it in 0 until bilder }.firstNotNullOfOrNull(kasten) }
        }
        return if (l.size < MINDESTENS || amBall == null && streifen == null && l.count { it.second != null } < MINDESTENS) null else Blick(t, seite, l, amBall, streifen)
    }

    /** Die Grundlinie hinten, so breit, wie jemand läuft. bild: Ort im Videobild zu einem entzerrten Pixel, mit Verzeichnung und Kameradrehung. */
    internal fun streifen(kamera: Kamera, bild: (DoubleArray) -> DoubleArray): Streifen {
        fun q(x: Double, z: Double) = bild(kamera.projiziere(x, AN_DER_LINIE, z))
        val fuss = q(0.0, 0.0)[1]; val kopf = q(0.0, 1.8)[1]
        return Streifen(q(-Streifen.HALB, 0.9)[0], q(Streifen.HALB, 0.9)[0], (fuss + kopf) / 2, fuss - kopf)
    }

    /**
     * Wo stünde der Spieler neben dem Ball? ball: Spur im Videobild, entzerrt: Pixel in Bild i ohne Verzeichnung und Kameradrehung,
     * y: Längsposition des Treffpunkts [m], 0 = unbekannt.
     */
    internal fun amBall(kamera: Kamera, ball: Spur, t: Double, fps: Double, seite: Seite, y: Double, entzerrt: (Int) -> DoubleArray): Kasten? {
        val i = (0 until ball.groesse).filter { ball.da(it) && abs(it - t * fps) <= BALL_NAH * fps }.minByOrNull { abs(it - t * fps) } ?: return null
        val (hoch, tiefer) = nebenBall(kamera, entzerrt(i), seite, y) ?: return null
        return mensch(ball.u[i], ball.v[i] + tiefer, hoch)
    }

    /** Höhe eines Menschen mit 1,80 m neben dem Ball und wie weit unter dem Ball seine Mitte ist, in Pixeln (Python `ball_box`). */
    internal fun nebenBall(kamera: Kamera, ball: DoubleArray, seite: Seite, ort: Double): Pair<Double, Double>? {
        val z = if (seite == Seite.HINTEN) 1 else -1
        val y = if (z * ort > 6 && z * ort < 17) ort else z * AN_DER_LINIE
        val d = kamera.strahl(ball[0], ball[1])
        val s = (y - kamera.zentrum[1]) / d[1]
        if (s <= 0) return null
        val x = kamera.zentrum[0] + s * d[0]
        val fuss = kamera.projiziere(x, y, 0.0)[1]; val kopf = kamera.projiziere(x, y, 1.8)[1]
        return fuss - kopf to (fuss + kopf) / 2 - ball[1]
    }

    /** Kasten der Höhe h um (x, y); die Breite spielt keine Rolle. */
    internal fun mensch(x: Double, y: Double, h: Double) = Kasten(x, y - h / 2, 0.0, h)

    /** Der gefundene Mensch im Videobild; netz: Ausgabe für den Ausschnitt um a. */
    internal fun umriss(netz: FloatArray, a: Kasten): Kasten {
        val s = AUSSCHNITT * a.h / KANTE
        fun x(p: Int) = a.x + a.b / 2 + (netz[5 * p] - KANTE / 2.0) * s
        fun y(p: Int) = a.y + a.h / 2 + (netz[5 * p + 1] - KANTE / 2.0) * s
        val oben = y(0); val unten = (27..32).maxOf { y(it) }
        return mensch((x(11) + x(12) + x(23) + x(24)) / 4, (oben + unten) / 2, GANZ * (unten - oben))
    }

    /** Tiefe der rechten minus Tiefe der linken Schulter in Höhen des Kastens, positiv = weiter weg von der Kamera. */
    fun drehung(netz: FloatArray): Double = (netz[5 * 12 + 2].toDouble() - netz[5 * 11 + 2]) * AUSSCHNITT / KANTE

    /** Holt die Schlaghand auf ihrer Seite aus oder vor dem Körper auf der anderen? null: zu nah an der Körpermitte oder nicht zu erkennen. */
    internal fun art(h: Haende, linkshaender: Boolean): Schlagart? {
        val hand = if (linkshaender) -h.links else h.rechts // positiv = auf der Vorhandseite
        return if (hand.isNaN() || abs(hand - GRENZE) < ZWEIFEL) null else if (hand > GRENZE) Schlagart.VORHAND else Schlagart.RUECKHAND
    }

    /** Quadrat um den Spieler als Eingabe für das Netz: Rot, Grün, Blau von 0 bis 1; neben dem Bild schwarz. */
    fun ausschnitt(b: YuvBild, k: Kasten, aus: FloatBuffer) {
        aus.rewind()
        quadrat(b, k.x + k.b / 2, k.y + k.h / 2, AUSSCHNITT * k.h, KANTE, 0f) { _, reihe ->
            for (o in reihe.indices) reihe[o] /= 255
            aus.put(reihe)
        }
        aus.rewind()
    }

    /** Quadrat um (mx, my) mit dieser Seite im Bild, auf kante mal kante Pixel gebracht; je Zeile Rot, Grün, Blau von 0 bis 255, neben dem Bild rand. */
    internal fun quadrat(b: YuvBild, mx: Double, my: Double, seite: Double, kante: Int, rand: Float, zeile: (Int, FloatArray) -> Unit) {
        val s = seite / kante // Videopixel je Pixel der Eingabe
        val n = ceil(s).toInt().coerceIn(1, 8) // verkleinern: so viele Proben je Richtung mitteln; sonst zwischen zweien
        val je = max(n, 2)
        val spalte = IntArray(kante * je); val quer = FloatArray(kante * je); val reihen = IntArray(kante * je); val hoch = FloatArray(kante * je)
        fun proben(von: Double, groesse: Int, pixel: IntArray, anteil: FloatArray) {
            for (x in 0 until kante) for (j in 0 until je) {
                val i = x * je + j
                if (n > 1) { pixel[i] = rundeGanz(von + (x + (j + 0.5) / n) * s - 0.5); anteil[i] = 1f / n } else {
                    val u = von + (x + 0.5) * s - 0.5; val a = floor(u).toInt()
                    pixel[i] = a + j; anteil[i] = (u - a).toFloat().let { if (j == 0) 1 - it else it }
                }
                if (pixel[i] !in 0 until groesse) pixel[i] = -1
            }
        }
        proben(mx - kante * s / 2, b.w, spalte, quer)
        proben(my - kante * s / 2, b.h, reihen, hoch)
        val cw = b.w / 2; val rechts = cw - 1; val unten = b.h / 2 - 1
        val reihe = FloatArray(3 * kante)
        for (z in 0 until kante) {
            var o = 0
            for (x in 0 until kante) {
                // Gemittelt wird vor dem Umrechnen in Farben: Das ist viermal so schnell
                var hell = 0f; var u = 0f; var v = 0f; var da = 0f
                for (i in z * je until z * je + je) {
                    val y = reihen[i]
                    if (y < 0) continue
                    val c = min(y shr 1, unten) * cw; val w = y * b.w
                    for (j in x * je until x * je + je) {
                        val q = spalte[j]
                        if (q < 0) continue
                        val g = hoch[i] * quer[j]; val f = c + min(q shr 1, rechts)
                        hell += g * (b.y[w + q].toInt() and 255); u += g * (b.u[f].toInt() and 255); v += g * (b.v[f].toInt() and 255); da += g
                    }
                }
                val l = 1.164f * (hell - 16 * da); u -= 128 * da; v -= 128 * da
                val voll = 255 * da; val daneben = rand * max(0f, 1 - da)
                reihe[o++] = (l + 1.598f * v).coerceIn(0f, voll) + daneben
                reihe[o++] = (l - 0.391f * u - 0.8125f * v).coerceIn(0f, voll) + daneben
                reihe[o++] = (l + 2.016f * u).coerceIn(0f, voll) + daneben
            }
            zeile(z, reihe)
        }
    }
}
