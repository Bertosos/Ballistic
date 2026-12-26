package app.ballistic.kern

import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** Was zu einem Zeitpunkt der Animation zu sehen ist, siehe [KnapperBall]. */
class Einstellung(
    /** Zeit im Video; null: nur noch gezeichnet */ val videoS: Double?,
    /** des gezeichneten Platzes, 0 bis 1 */ val deckkraft: Double,
    val kamera: Kamera, /** wie stark die Verzeichnung des Objektivs noch gilt, 0 bis 1 */ val linse: Double,
    /** Ort des gezeichneten Balls; null: keiner */ val ball: DoubleArray?, /** Deckkraft von Ball und Schatten; nach dem Aufprall löst sich der Ball auf */ val dicht: Double,
    /** Ballspur [s im Video] und ihre Deckkraft */ val spurVon: Double, val spurBis: Double, val spur: Double,
    val abdruck: Double, val ring: Double, /** 0: Überschrift, 1: Urteil */ val urteil: Double,
)

/**
 * Ein Aufsprung nahe an einer Linie als kurze Animation (Port von closeup.py): echtes Bild in Zeitlupe, derselbe Blick auf einen
 * gezeichneten Platz, Fahrt zur Linie, Aufsprung, Abdruck, Urteil. Gemessen sind Kamera, Flug, Ort und Unsicherheit, geschätzt ist die
 * Form des Abdrucks. Beim Aufprall löst sich der Ball auf: Der Flug danach ist oft zu kurz zu sehen, und von oben wirkt auch der richtige wie ein Knick.
 * vor: Flug bis zum Aufsprung. start: die Kamera, wie sie im Bild beim Übergang stand. gemeldet: das Urteil wie überall in der App.
 */
class KnapperBall(val vor: Flugbahn, private val start: Kamera, val abstandM: Double, val unsicherM: Double, gemeldet: String, aufschlag: Boolean = false) {
    val t = vor.t0
    val x = vor.p0[0]
    val y = vor.p0[1]
    /** Waagrechte Flugrichtung beim Aufsprung [rad]. */ val richtung = atan2(vor.v0[1], vor.v0[0])
    /** Länge und Breite des Abdrucks [m]. */ val mass = abdruck(hypot2(vor.v0[0], vor.v0[1]))

    /** Die App misst bis zur Ballmitte, zu sehen ist aber der Rand des Abdrucks: So breit ist die Lücke zur Linie [m], <= 0: berührt. */
    val luecke: Double = abs(abstandM) - (if (anSeitenlinie(x, y, abstandM)) cos(richtung) to sin(richtung) else sin(richtung) to cos(richtung)).let { (a, b) -> hypot2(a * mass[0] / 2, b * mass[1] / 2) }

    /** Berührt der gezeichnete Abdruck die Linie, wäre OUT ein Widerspruch zum Bild. */
    val urteil = if (gemeldet == "OUT" && luecke < 0.005) "ZU KNAPP" else gemeldet
    val titel = if (abs(abstandM) <= NAHE) "KNAPPER ${if (aufschlag) "AUFSCHLAG" else "BALL"}" else if (aufschlag) "AUFSCHLAG" else "AUFSPRUNG"
    val text = "± ${laenge(unsicherM)}".let { u -> if (urteil == "IN") "${laenge(abstandM)} im Feld, $u" else if (urteil == "OUT") "${laenge(luecke)} Abstand, $u" else "Messung auf $u genau" }

    private val ziel = doubleArrayOf(x, y, 0.0)
    private val fern: Double
    private val her: DoubleArray
    private val hin = eins(doubleArrayOf(-0.10 * sign(x), -0.42, 0.90))

    init {
        val d = DoubleArray(3) { start.zentrum[it] - ziel[it] }
        fern = betrag(d)
        her = eins(d)
    }

    /** Fliegt der Ball von der Kamera weg, liegt er unter der Blickrichtung zum Aufsprung und fiele aus dem Bild: Dann geht der Blick dazwischen. */
    private val mit = if (vor.v0[0] * her[0] + vor.v0[1] * her[1] < 0) 0.7 else 0.0

    /** Wo der Ball zur Zeit s im Video war; nach dem Aufsprung bleibt er dort. */
    fun ort(s: Double): DoubleArray = vor.zustand(min(s, t)).copyOf(3)

    /** Kamera auf dem Weg vom echten Standort (a = 0) über den Abdruck (a = 1) und noch näher heran (b = 1). */
    private fun fahrt(a: Double, b: Double, ball: DoubleArray): Kamera {
        val e = sanft(a)
        val winkel = acos((0..2).sumOf { her[it] * hin[it] }.coerceIn(-1.0, 1.0))
        val weite = exp((1 - e) * ln(fern) + e * ln(WEIT * start.f / start.breite)) * (NAH / WEIT).pow(sanft(b))
        val ort = DoubleArray(3) { ziel[it] + (sin((1 - e) * winkel) * her[it] + sin(e * winkel) * hin[it]) / sin(winkel) * weite }
        val voraus = eins(DoubleArray(3) { ziel[it] + (if (it == 2) 0.03 * (1 - b) else 0.0) + mit * (ball[it] - vor.p0[it]) - ort[it] })
        val rechts = eins(kreuz(voraus, doubleArrayOf(0.0, 0.0, 1.0)))
        val soll = rechts + kreuz(voraus, rechts) + voraus
        val s = start.r
        val dreh = Drehung.vektor(M3.mal(soll, doubleArrayOf(s[0], s[3], s[6], s[1], s[4], s[7], s[2], s[5], s[8])))
        val r = M3.mal(Drehung.matrix(DoubleArray(3) { dreh[it] * sanft(1.35 * a) }), s)
        return Kamera(start.f, r, Kamera.verschiebung(r, ort), start.breite, start.hoehe)
    }

    /** s: Sekunden seit Beginn der Animation, bis [DAUER]. */
    fun bei(s: Double): Einstellung {
        fun spur(bis: Double, lang: Double, staerke: Double) = Triple(max(vor.von, bis - lang), bis, if (bis > vor.von) staerke else 0.0) // davor flog der Ball noch anders
        if (s < ECHT) {
            val v = t - BEGINN + (BEGINN - VORHER) * s / ECHT
            val (a, b, c) = spur(v, SPUR, 0.75)
            return Einstellung(v, 0.0, start, 1.0, null, 0.0, a, b, c, 0.0, 0.0, 0.0)
        }
        val ueber = s - ECHT
        if (ueber < BLENDE) {
            val v = t - VORHER + 0.03 * ueber / BLENDE
            val (a, b, c) = spur(v, SPUR, 0.75)
            return Einstellung(t - VORHER, sanft(ueber / BLENDE), start, 1.0, ort(v), 1.0, a, b, c, 0.0, 0.0, 0.0)
        }
        val q = ueber - BLENDE
        val a = min(1.0, q / FAHRT)
        val danach = q - FAHRT
        val ab = t - VORHER + 0.03
        val v = ab + (t - ab) * (1 - (1 - a).pow(1.6))
        val seit = max(0.0, danach)
        val ball = ort(v)
        val (von, bis, staerke) = spur(v, 0.3 * (1 - 0.55 * sanft(a)), 0.55 * max(0.0, 1 - seit / AUFGELOEST))
        return Einstellung(
            null, 1.0, fahrt(a, (danach / (HERAN + 0.4)).coerceIn(0.0, 1.0), ball), 1 - sanft(1.35 * a), ball, 1 - sanft(seit / AUFGELOEST), von, bis, staerke,
            min(1.0, seit / 0.1), sanft((danach - 1.0) / 0.5), ((danach - 0.75) / 0.3).coerceIn(0.0, 1.0),
        )
    }

    companion object {
        const val NAHE = 0.30 // m; so nah an der Linie ist ein Ball knapp
        private const val GENAU = 0.10 // m; nur so genau gemessene Aufsprünge werden gezeigt
        private const val AUFSCHLAG_GENAU = 0.15 // m; Die Aufschlaglinie ist weiter weg als die Grundlinie, dort misst die App gröber

        // s je Abschnitt
        private const val ECHT = 1.5; private const val BLENDE = 0.55; private const val FAHRT = 2.3; private const val HERAN = 1.1; private const val HALT = 2.0
        const val DAUER = ECHT + BLENDE + FAHRT + HERAN + HALT
        private const val BEGINN = 0.93 // s vor dem Aufsprung beginnt das echte Bild
        const val VORHER = 0.22 // s vor dem Aufsprung wechselt es zum gezeichneten
        private const val SPUR = 0.35 // s
        private const val AUFGELOEST = 0.55 // s nach dem Aufprall ist der Ball weg
        private const val BREIT = 0.045 // m; Abdruck, geschätzt
        private const val WEIT = 2.11; private const val NAH = 1.14 // m Platz im Bild, erst über dem Abdruck, dann ganz nah

        /** Hinten ist die Messung meist zu grob, und die Fahrt dorthin würde mehr versprechen, als sie hält. Aufschläge zählen auch dort. */
        fun genau(seite: Seite, unsicherM: Double, aufschlag: Boolean) = if (aufschlag) unsicherM <= AUFSCHLAG_GENAU else seite == Seite.VORN && unsicherM <= GENAU
        fun knapp(seite: Seite, abstandM: Double, unsicherM: Double, aufschlag: Boolean) = genau(seite, unsicherM, aufschlag) && abs(abstandM) <= NAHE

        /** Länge und Breite des Abdrucks [m] je nach Tempo [m/s]. Faustformel, nicht gemessen: Der Ball rutscht rund 4 ms über den Boden. */
        fun abdruck(tempo: Double) = doubleArrayOf(BREIT + 0.6 * 0.004 * tempo, BREIT)

        /** Gehört der Abstand zu einer Seiten- oder Mittellinie (sonst Grund- oder Aufschlaglinie)? */
        internal fun anSeitenlinie(x: Double, y: Double, abstandM: Double): Boolean {
            fun passt(q: Double, linien: DoubleArray) = linien.minOf { abs(abs(abs(q) - it) - abs(abstandM)) }
            return passt(x, doubleArrayOf(Platz.EINZEL, Platz.DOPPEL, 0.0)) <= passt(y, doubleArrayOf(Platz.HALBE_LAENGE, Platz.AUFSCHLAGLINIE))
        }

        internal fun laenge(m: Double) = if (abs(m) >= 0.995) String.format(Locale.GERMANY, "%.1f m", abs(m)) else "${max(1, floor(100 * abs(m) + 0.5).toInt())} cm"

        private fun sanft(q: Double) = q.coerceIn(0.0, 1.0).let { it * it * it * (it * (6 * it - 15) + 10) }
        private fun betrag(v: DoubleArray) = sqrt(v.sumOf { it * it })
        private fun eins(v: DoubleArray) = betrag(v).let { n -> DoubleArray(3) { v[it] / n } }
        private fun kreuz(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])

        /**
         * Aus der gespeicherten Auswertung. u, v: Ballspur im Bild, NaN: nicht gesehen. lagen: Kameradrehung je Bild. von: Schlag davor [s].
         * null: Der Ball war vor dem Aufsprung zu selten zu sehen.
         */
        fun aus(
            u: DoubleArray, v: DoubleArray, fps: Double, kamera: Kamera, linse: Linse, lagen: List<DoubleArray>?, t: Double, x: Double, y: Double,
            von: Double, abstandM: Double, unsicherM: Double, urteil: String, aufschlag: Boolean,
        ): KnapperBall? {
            val a = max(von + 0.03, t - 0.45); val b = t - 0.004
            val k = (max(0, (a * fps).toInt())..min(u.size - 1, (b * fps).toInt() + 1)).filter { it / fps > a && it / fps < b && !u[it].isNaN() }
            if (k.size < 5) return null
            val p = k.map { i ->
                val q = linse.entzerre(u[i], v[i])
                if (lagen == null) q else Drehung.punkt(q[0], q[1], Drehung.matrix(Drehung.minus(lagen[i])), kamera.f, kamera.breite, kamera.hoehe)
            }
            val r = Reihe(DoubleArray(k.size) { k[it] / fps }, DoubleArray(k.size) { p[it][0] }, DoubleArray(k.size) { p[it][1] })
            val vor = Flugsuche(kamera).passeAn(r, t, doubleArrayOf(x, y, Platz.BALLRADIUS))?.takeIf { it.fehlerPx < MAX_FEHLER * kamera.breite } ?: return null
            val bild = ((t - VORHER) * fps).let(::rundeGanz).coerceIn(0, max(0, u.size - 1))
            return KnapperBall(vor, if (lagen == null) kamera else kamera.gedreht(lagen[min(bild, lagen.size - 1)]), abstandM, unsicherM, urteil, aufschlag)
        }

        private const val MAX_FEHLER = 0.006 // der Bildbreite; darüber gehören die Bilder nicht zu diesem Flug
    }
}

/** Ein Stück des gespeicherten Videos: Bilder des Originals oder die Animation zum Ball mit dieser Nummer. */
class Abschnitt(val bilder: IntRange?, val ball: Int = -1)

/** Wo die Animationen im gespeicherten Video stehen: nach dem Ballwechsel, damit sie ihn nicht unterbrechen. */
object Einschub {
    /** bild: Aufsprung; nach: frühestens nach diesem Bild. Bälle, die in keinem der Teile zu sehen sind, bleiben weg. */
    class Stelle(val bild: Int, val nach: Int)

    fun plane(teile: List<IntRange>, stellen: List<Stelle>): List<Abschnitt> = teile.flatMap { teil ->
        val aus = ArrayList<Abschnitt>()
        var ab = teil.first
        for ((nr, bis) in stellen.withIndex().filter { it.value.bild in teil }.map { (i, s) -> i to s.nach.coerceIn(s.bild, teil.last) }.sortedWith(compareBy({ it.second }, { stellen[it.first].bild }))) {
            if (bis >= ab) { aus += Abschnitt(ab..bis); ab = bis + 1 }
            aus += Abschnitt(null, nr)
        }
        if (ab <= teil.last) aus += Abschnitt(ab..teil.last)
        aus
    }
}
