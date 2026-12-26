package app.ballistic.kern

import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Wie weit beim Ausholen die rechte Schulter weiter hinten war als die linke, vom Spieler aus, in Körperhöhen. NaN: angesehen, aber
 * niemand zu erkennen.
 */
class Haltung(val t: Double, val seite: Seite, val drehung: Double)

/**
 * Diese Bilder soll sich das Gelenknetz für den Schlag zur Zeit t ansehen, in dieser Reihenfolge, jeweils mit dem Kasten des Spielers.
 * Fehlt er oder ist darin niemand zu erkennen, wird der Spieler an der Stelle [amBall] neben dem Ball gesucht (Python `Look`).
 */
class Blick(val t: Double, val seite: Seite, val bilder: List<Pair<Int, Kasten?>>, val amBall: Kasten? = null) {
    private val drehungen = DoubleArray(bilder.size) { Double.NaN }
    private var stelle = amBall
    private var gefunden = false

    /** Das k-te Bild ansehen. netz: Ausgabe des Gelenknetzes für das Quadrat um diesen Kasten, siehe [Koerper.ausschnitt]; null: kein Mensch zu erkennen. */
    fun sieh(k: Int, netz: (Kasten) -> FloatArray?) {
        val p = bilder[k].second?.let(netz)
        drehungen[k] = if (p != null) Koerper.drehung(p) else suche(netz)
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

    /** Einzelne Bilder liegen daneben, deshalb der Median. */
    fun haltung(): Haltung {
        val da = drehungen.filter { !it.isNaN() }
        return Haltung(t, seite, if (da.size < Koerper.MINDESTENS) Double.NaN else median(da.toDoubleArray()) * if (seite == Seite.VORN) -1 else 1)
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

    private const val BALL_NAH = 0.25 // s; so nah am Treffer muss der Ball zu sehen sein, damit der Spieler neben ihm gesucht wird
    private const val AN_DER_LINIE = 12.5 // m vom Netz, wenn der Treffpunkt unbekannt ist
    /** Ausschnitte um den Ball: Versatz zur Seite und Kantenlänge in Körperhöhen */
    internal val VERSUCHE = listOf(0.0 to 2.0, -0.6 to 1.7, 0.6 to 1.7)
    internal val DORT = listOf(0.0 to AUSSCHNITT)
    internal const val KLEINSTER = 0.6; internal const val GROESSTER = 1.5 // so groß darf der gefundene Mensch sein, gemessen an der erwarteten Körperhöhe
    private const val GANZ = 1.12 // Körperhöhe, gemessen an der Strecke Nase - Fuß

    /** kasten: der Spieler in einem Bild. null: Er ist rund um den Schlag nie zu sehen, und auch der Ball verrät nicht, wo er steht. */
    internal fun blick(t: Double, seite: Seite, fps: Double, bilder: Int, amBall: Kasten? = null, kasten: (Int) -> Kasten?): Blick? {
        val treffer = rundeGanz(t * fps); val nah = rundeGanz(KASTEN_NAH * fps)
        val l = VOR.map { treffer - rundeGanz(it / 30.0 * fps) }.filter { it in 0 until bilder }.map { i ->
            i to (0..nah).firstNotNullOfOrNull { d -> listOf(i - d, i + d).filter { it in 0 until bilder }.firstNotNullOfOrNull(kasten) }
        }
        return if (l.size < MINDESTENS || amBall == null && l.count { it.second != null } < MINDESTENS) null else Blick(t, seite, l, amBall)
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

    /** Quadrat um den Spieler als Eingabe für das Netz: Rot, Grün, Blau von 0 bis 1; neben dem Bild schwarz. */
    fun ausschnitt(b: YuvBild, k: Kasten, aus: FloatBuffer) {
        val s = AUSSCHNITT * k.h / KANTE // Videopixel je Pixel der Eingabe
        val x0 = k.x + k.b / 2 - KANTE * s / 2; val y0 = k.y + k.h / 2 - KANTE * s / 2
        val n = ceil(s).toInt().coerceIn(1, 8) // verkleinern: so viele Proben je Richtung mitteln
        val f = 1f / (255 * n * n)
        aus.rewind()
        for (z in 0 until KANTE) for (x in 0 until KANTE) {
            var r = 0f; var g = 0f; var bl = 0f
            for (i in 0 until n) for (j in 0 until n) {
                val u = x0 + (x + (j + 0.5) / n) * s - 0.5; val v = y0 + (z + (i + 0.5) / n) * s - 0.5
                if (n > 1) {
                    val c = punkt(b, rundeGanz(u), rundeGanz(v))
                    r += c shr 16; g += c shr 8 and 255; bl += c and 255
                } else {
                    val a = floor(u).toInt(); val e = floor(v).toInt(); val p = (u - a).toFloat(); val q = (v - e).toFloat()
                    for (m in 0..3) {
                        val c = punkt(b, a + (m and 1), e + (m shr 1))
                        val w = (if (m and 1 == 0) 1 - p else p) * (if (m < 2) 1 - q else q)
                        r += w * (c shr 16); g += w * (c shr 8 and 255); bl += w * (c and 255)
                    }
                }
            }
            aus.put(r * f); aus.put(g * f); aus.put(bl * f)
        }
        aus.rewind()
    }

    private fun punkt(b: YuvBild, x: Int, y: Int) = if (x < 0 || y < 0 || x >= b.w || y >= b.h) 0 else b.rgb(x, y)
}
