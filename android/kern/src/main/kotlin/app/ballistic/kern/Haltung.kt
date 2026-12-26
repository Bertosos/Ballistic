package app.ballistic.kern

import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Wo die Hände kurz vor einem Schlag waren: waagrechter Abstand von der Körpermitte in Körperhöhen, positiv = rechts, vom Spieler
 * aus gesehen. NaN: angesehen, aber nicht zu erkennen.
 */
class Haltung(val t: Double, val seite: Seite, val rechteHand: Double, val linkeHand: Double)

/** Diese Bilder mit dem Kasten des Spielers darin soll sich das Gelenknetz für den Schlag zur Zeit t ansehen. */
class Blick(val t: Double, val seite: Seite, val bilder: List<Pair<Int, Kasten>>) {
    /** je: Hände in den Bildern, siehe [Koerper.haende]; null: kein Mensch zu erkennen. Einzelne Bilder liegen daneben, deshalb der Median. */
    fun haltung(je: List<DoubleArray?>): Haltung {
        val da = je.filterNotNull()
        fun mitte(k: Int) = if (da.size < Koerper.MINDESTENS) Double.NaN else median(DoubleArray(da.size) { da[it][k] }) * if (seite == Seite.VORN) 1 else -1
        return Haltung(t, seite, mitte(0), mitte(1))
    }
}

/**
 * Vorhand oder Rückhand an der Körperhaltung, wo der Ball dafür nicht zu sehen ist oder zu nah am Körper vorbeifliegt: Holt die
 * Schlaghand auf ihrer eigenen Seite aus oder vor dem Körper auf der anderen? Das Gelenknetz (MediaPipe Pose Landmarker „full“)
 * rechnet die App; hier stehen Auswahl der Bilder, Eingabe und Regel. Den Menschen muss es nicht suchen, sein Kasten ist bekannt.
 */
object Koerper {
    const val KANTE = 256 // Pixel, Eingabe des Netzes
    const val WERTE = 195 // Ausgabe: 39 Punkte zu x, y, z, Sichtbarkeit, Anwesenheit
    private const val AUSSCHNITT = 1.5 // Seite des Quadrats in Kastenhöhen
    private val VOR = 2..6 // Bilder vor dem Treffer bei 30 Bildern je Sekunde
    private const val KASTEN_NAH = 16.0 / 30 // s; so weit darf der nächste Kasten vom Bild entfernt sein
    internal const val MINDESTENS = 2 // Bilder mit erkanntem Menschen

    // Körperhöhen, an 89 von Hand bestimmten Schlägen gewählt: Außerhalb der Zweifelzone stimmen 55 von 60
    private const val GRENZE = 0.03
    private const val ZWEIFEL = 0.05

    /** kasten: der Spieler in einem Bild. null: Er ist rund um den Schlag nie zu sehen. */
    internal fun blick(t: Double, seite: Seite, fps: Double, bilder: Int, kasten: (Int) -> Kasten?): Blick? {
        val treffer = rundeGanz(t * fps); val nah = rundeGanz(KASTEN_NAH * fps)
        val l = VOR.map { treffer - rundeGanz(it / 30.0 * fps) }.filter { it in 0 until bilder }.distinct().sorted().mapNotNull { i ->
            (0..nah).firstNotNullOfOrNull { d -> listOf(i - d, i + d).filter { it in 0 until bilder }.firstNotNullOfOrNull(kasten) }?.let { i to it }
        }
        return if (l.size < MINDESTENS) null else Blick(t, seite, l)
    }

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

    /** Rechte und linke Hand gegen die Mitte aus Schultern und Hüfte, positiv = rechts im Bild. Punkte wie vom Netz ausgegeben. */
    fun haende(netz: FloatArray): DoubleArray {
        fun x(p: Int) = netz[5 * p].toDouble()
        val mitte = (x(11) + x(12) + x(23) + x(24)) / 4
        return doubleArrayOf((x(16) - mitte) * AUSSCHNITT / KANTE, (x(15) - mitte) * AUSSCHNITT / KANTE)
    }

    /** null: Die Hand ist zu nah an der Körpermitte oder nicht zu erkennen. */
    internal fun art(h: Haltung, linkshaender: Boolean): Schlagart? {
        val hand = if (linkshaender) -h.linkeHand else h.rechteHand // positiv = auf der Vorhandseite
        return if (hand.isNaN() || abs(hand - GRENZE) < ZWEIFEL) null else if (hand > GRENZE) Schlagart.VORHAND else Schlagart.RUECKHAND
    }
}
