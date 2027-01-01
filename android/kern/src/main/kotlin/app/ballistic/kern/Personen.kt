package app.ballistic.kern

import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** Ein Mensch laut Personenfinder: wie sicher, Mitte und Größe in Pixeln des Videobilds (Python `Person`). */
class Mensch(val sicher: Double, val x: Double, val y: Double, val b: Double, val h: Double)

/** Quadrat im Videobild: Mitte und Kante in Pixeln. */
class Kachel(val x: Double, val y: Double, val kante: Double)

/**
 * Hier steht der hintere Spieler irgendwo: von x1 bis x2, Körpermitte auf der Höhe y, h: Körperhöhe; alles in Pixeln des Videobilds (Python
 * `Strip`). Gebraucht wird er, wenn weder sein Kasten noch der Ball verrät, wo er steht.
 */
class Streifen(val x1: Double, val x2: Double, val y: Double, val h: Double) {
    /** Bedecken den Streifen mit Überlappung: Im ganzen Bild wäre der Spieler für den Finder zu klein. */
    fun kacheln(): List<Kachel> {
        val kante = KACHEL * h
        val n = max(1, ceil((x2 - x1 - kante) / (ABSTAND * kante)).toInt() + 1)
        if (n == 1) return listOf(Kachel((x1 + x2) / 2, y, kante))
        val a = x1 + kante / 2; val b = x2 - kante / 2
        return List(n) { Kachel(a + (b - a) * it / (n - 1), y, kante) }
    }

    /** Aus allen Kacheln: jeder nur einmal, und nur, wer auf dem Platz die richtige Größe hätte. Die sichersten zuerst. */
    fun leute(gefunden: List<Mensch>): List<Mensch> {
        val aus = ArrayList<Mensch>()
        for (p in gefunden.sortedByDescending { it.sicher }) if (aus.all { max(abs(p.x - it.x) / max(p.b, it.b), abs(p.y - it.y) / max(p.h, it.h)) > DERSELBE }) aus += p
        return aus.filter { it.h > KLEINSTER * h && it.h < GROESSTER * h && abs(it.y - y) < DARUEBER * h && it.x >= x1 - DANEBEN * h && it.x <= x2 + DANEBEN * h }
    }

    /**
     * Derselbe Mensch in den Bildern vor dem Schlag: je Bild seine Nummer oder null. Gibt es mehrere, zählt, wer sicher erkannt ist, sich bewegt
     * und nah am Ball steht. ball: x des Balls beim Treffer; außerhalb des Streifens ist er auf dem Nachbarplatz und zählt nicht. null: In
     * keinen zwei Bildern steht derselbe (Python `follow`).
     */
    fun verfolge(bilder: List<List<Mensch>>, ball: Double?): List<Int?>? {
        var bester: List<Int?>? = null; var hoechster = 0.0
        for (s in bilder.indices) for (i in bilder[s].indices) {
            val weg = arrayOfNulls<Int>(bilder.size)
            weg[s] = i
            fun weiter(a: Int, zuletzt: Mensch): Mensch {
                val j = bilder[a].indices.minByOrNull { abs(bilder[a][it].x - zuletzt.x) + abs(bilder[a][it].y - zuletzt.y) } ?: return zuletzt
                val p = bilder[a][j]
                if (abs(p.x - zuletzt.x) >= QUER * h || abs(p.y - zuletzt.y) >= HOCH * h) return zuletzt
                weg[a] = j
                return p
            }
            var p = bilder[s][i]; for (a in s + 1 until bilder.size) p = weiter(a, p)
            p = bilder[s][i]; for (a in s - 1 downTo 0) p = weiter(a, p)
            val da = weg.withIndex().mapNotNull { (a, j) -> j?.let { bilder[a][it] } }
            if (da.size < Koerper.MINDESTENS) continue
            var wert = da.sumOf { it.sicher } / bilder.size + min(MAX_WEG, (da.maxOf { it.x } - da.minOf { it.x }) / h)
            if (ball != null && ball >= x1 && ball <= x2) wert -= JE_ABSTAND * min(MAX_ABSTAND, abs(da.sumOf { it.x } / da.size - ball) / h)
            if (bester == null || wert > hoechster) { bester = weg.toList(); hoechster = wert }
        }
        return bester
    }

    companion object {
        internal const val HALB = 10.0 // m; so weit links und rechts der Platzmitte wird gesucht
        // Das Übrige in Körperhöhen, Begründungen in strokes.py
        private const val KACHEL = 8.0; private const val ABSTAND = 0.75 // Kanten
        private const val KLEINSTER = 0.55; private const val GROESSTER = 1.5; private const val DANEBEN = 0.2
        private const val DARUEBER = 1.5 // am Netz sind es 0,8; der vordere Spieler, am Rand der Kachel halb zu sehen, steht 3 tiefer
        private const val DERSELBE = 0.5 // Breiten und Höhen
        private const val QUER = 1.0; private const val HOCH = 0.6 // von einem Bild zum nächsten
        private const val MAX_WEG = 0.6; private const val JE_ABSTAND = 0.25; private const val MAX_ABSTAND = 4.0
    }
}

/** Eingabe und Ausgabe des Personenfinders YOLOX-nano; gerechnet wird in der App. */
object Personen {
    const val KANTE = 416 // Pixel, Eingabe des Netzes
    private const val SICHER = 0.15
    private const val RAND = 114f // so grau ist es neben dem Bild, darauf ist das Netz trainiert
    private const val JE = 85 // Werte je Stelle: Ort, Größe, ist da etwas, 80 Arten; die erste ist der Mensch
    private val SCHRITTE = intArrayOf(8, 16, 32)
    val STELLEN = SCHRITTE.sumOf { (KANTE / it) * (KANTE / it) }

    /** Die Kachel als Eingabe: erst alles Blau, dann Grün, dann Rot, jeweils 0 bis 255. */
    fun ausschnitt(b: YuvBild, k: Kachel, aus: FloatBuffer) {
        val n = KANTE * KANTE
        val farbe = Array(3) { FloatArray(KANTE) }
        Koerper.quadrat(b, k.x, k.y, k.kante, KANTE, RAND) { z, reihe ->
            for (x in 0 until KANTE) { farbe[0][x] = reihe[3 * x + 2]; farbe[1][x] = reihe[3 * x + 1]; farbe[2][x] = reihe[3 * x] }
            for (c in 0..2) { aus.position(c * n + z * KANTE); aus.put(farbe[c]) }
        }
        aus.rewind()
    }

    /** Die Menschen in dieser Kachel. netz: seine Ausgabe, [STELLEN] mal 85 Werte. */
    fun lies(netz: FloatBuffer, k: Kachel): List<Mensch> {
        val aus = ArrayList<Mensch>(); val f = k.kante / KANTE
        var o = 0
        for (s in SCHRITTE) for (z in 0 until KANTE / s) for (x in 0 until KANTE / s) {
            val sicher = netz.get(o + 4).toDouble() * netz.get(o + 5)
            if (sicher > SICHER) aus += Mensch(sicher, k.x - k.kante / 2 + (netz.get(o) + x) * s * f, k.y - k.kante / 2 + (netz.get(o + 1) + z) * s * f,
                exp(netz.get(o + 2).toDouble()) * s * f, exp(netz.get(o + 3).toDouble()) * s * f)
            o += JE
        }
        return aus
    }
}
