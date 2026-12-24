package app.ballistic.kern

import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Videobild, wie es der Decoder liefert: Helligkeit in voller, Farbe in halber Auflösung, dicht gepackt.
 * Farbumrechnung nach BT.601 mit begrenztem Bereich, damit dieselben Schwellen gelten wie in den
 * Python-Werkzeugen (OpenCV rechnet immer so).
 */
class YuvBild(val w: Int, val h: Int) {
    val y = ByteArray(w * h)
    val u = ByteArray((w / 2) * (h / 2))
    val v = ByteArray((w / 2) * (h / 2))

    /** Helligkeit auf 0..255 gestreckt, für die Kalibrierung. */
    fun grau() = Graubild(w, h, y)

    /** Rot, Grün, Blau eines Pixels als 0xRRGGBB. */
    fun rgb(x: Int, z: Int): Int {
        val c = min(z / 2, h / 2 - 1) * (w / 2) + min(x / 2, w / 2 - 1)
        return rgb(y[z * w + x].toInt() and 255, u[c].toInt() and 255, v[c].toInt() and 255)
    }

    companion object {
        fun rgb(y: Int, u: Int, v: Int): Int {
            val c = 298 * (y - 16) + 128
            val d = u - 128
            val e = v - 128
            val r = ((c + 409 * e) shr 8).coerceIn(0, 255)
            val g = ((c - 100 * d - 208 * e) shr 8).coerceIn(0, 255)
            val b = ((c + 516 * d) shr 8).coerceIn(0, 255)
            return (r shl 16) or (g shl 8) or b
        }

        /** Median je Pixel über mehrere Bilder: Hintergrund ohne Spieler. */
        fun median(bilder: List<YuvBild>): YuvBild {
            val aus = YuvBild(bilder[0].w, bilder[0].h)
            val n = bilder.size
            fun ebene(ziel: ByteArray, q: Array<ByteArray>) {
                val z = IntArray(256)
                for (i in ziel.indices) {
                    for (b in q) z[b[i].toInt() and 255]++
                    var s = 0
                    var k = -1
                    while (s <= n / 2) s += z[++k]
                    ziel[i] = k.toByte()
                    for (b in q) z[b[i].toInt() and 255] = 0
                }
            }
            ebene(aus.y, Array(n) { bilder[it].y })
            ebene(aus.u, Array(n) { bilder[it].u })
            ebene(aus.v, Array(n) { bilder[it].v })
            return aus
        }
    }
}

/** Teilt Bildzeilen auf mehrere Threads auf. Die Teile dürfen sich nicht in die Quere kommen. */
class Zeilenhelfer(private val teile: Int) : Closeable {
    private val faeden = Executors.newFixedThreadPool(max(1, teile - 1))

    /** Ruft tu(von, bis) für aufeinanderfolgende Stücke von 0 bis n auf und wartet, bis alle fertig sind. */
    fun zeilen(n: Int, tu: (Int, Int) -> Unit) {
        val rest = ArrayList<Future<*>>()
        for (k in 1 until teile) rest += faeden.submit { tu(n * k / teile, n * (k + 1) / teile) }
        try { tu(0, n / teile) } finally { for (f in rest) f.get() }
    }

    override fun close() { faeden.shutdown() }
}

/** Zusammenhängender Fleck in einer Maske (8er-Nachbarschaft). */
class Fleck(val x: Int, val y: Int, val b: Int, val h: Int, val flaeche: Int, val mx: Double, val my: Double)

/**
 * Was sich in einem Bild bewegt hat. amSpieler: ballfarbene Flecken im Kasten des nahen Spielers. Der reicht samt Schläger
 * weit über ihn hinaus, der Ball fliegt oft mittendurch; es sind viele falsche dabei (siehe [Verknuepfung.fuelleAmSpieler]).
 */
class Bewegt(val baelle: List<DoubleArray>, val spieler: List<Kasten>, val amSpieler: List<DoubleArray>) {
    companion object { val NICHTS = Bewegt(emptyList(), emptyList(), emptyList()) }
}

/**
 * Ballfarbene, bewegte Flecken und Spieler finden; arbeitet in halber Auflösung (Port von MotionDetector). Was sich 3 s lang
 * nicht ändert, wird zum Hintergrund: Sackt das Handy nur 1-2 Pixel nach, galten sonst alle harten Kanten (Fenster, Netz,
 * Pfosten) dauerhaft als Spieler und verdeckten echte Bälle. Ausgenommen sind große Kästen, in denen sich noch etwas bewegt:
 * Ein wartender Spieler hält Teile des Körpers still und zerfiele sonst in Stücke. Das gilt nur, wenn der Kasten ein Mensch sein kann
 * (dafür die Kamera, siehe [Kamera.menschMoeglich]). Ändert sich das Licht oder steht die Kamera anders, wird sonst eine riesige
 * Fläche zum Kasten, der nie verschwindet, solange sich ein Spieler darin bewegt oder das Fenster flimmert.
 * Auch ein falsch gelernter Hintergrund kann so groß sein wie ein Mensch, etwa wo eben noch jemand dicht vor der Kamera stand. Weicht
 * eine Stelle 10 s lang ununterbrochen ab und ist gerade 3 s still, gilt der Schutz deshalb nicht mehr.
 */
class Bewegung(
    hintergrund: YuvBild, private val ausblenden: IntArray? = null, fps: Double = 30.0, private val helfer: Zeilenhelfer? = null,
    private val kamera: Kamera? = null,
) {
    private var jetzt = kamera // in ihrer gegenwärtigen Stellung
    private val w = hintergrund.w / 2
    private val h = hintergrund.h / 2
    /** Bild in halber Auflösung: Helligkeit gemittelt, Farbe wie im Vollbild. */
    private inner class Halb { val y = ByteArray(w * h); val u = ByteArray(w * h); val v = ByteArray(w * h) }

    private val leer = Halb().also { halb(hintergrund, it, 0, h) }
    private val bg = Halb().also { nimm(leer, it) }
    private val unbekannt = BooleanArray(w * h) // hier zeigt die gedrehte Kamera, was der Hintergrund nicht kennt
    private val still = ShortArray(w * h) // so viele Prüfungen lang unverändert
    private val ruhig = ShortArray(w * h) // dasselbe, aber ohne den Schutz großer Kästen
    private val fremd = ShortArray(w * h) // so viele Prüfungen lang ununterbrochen anders als der Hintergrund
    private val lerneNach = max(2, rundeGanz(STILL_S * fps / JEDES))
    private val loeseNach = max(lerneNach, rundeGanz(FREMD_S * fps / JEDES))
    private var zuletzt: Halb? = null // Bild bei der letzten Prüfung
    private var vor2: Halb? = null
    private var vor1: Halb? = null
    private var frei: Halb? = null // Puffer zum Wiederverwenden
    private var kaesten: List<Kasten> = emptyList()
    private var kaestenVon = 0
    private var bild = 0
    private val maske = ByteArray(w * h)
    private val dick = ByteArray(w * h)
    private val stapel = IntArray(w * h)

    /** Alles, was sich die Bewegungserkennung seit dem Start gemerkt hat, für [Zwischenstand]. */
    internal fun sichere(d: DataOutputStream) {
        fun halb(z: Halb?) { d.writeBoolean(z != null); if (z != null) for (e in listOf(z.y, z.u, z.v)) d.write(e) }
        halb(bg); halb(zuletzt); halb(vor2); halb(vor1)
        d.write(ByteArray(w * h) { if (unbekannt[it]) 1 else 0 })
        for (e in listOf(still, ruhig, fremd)) d.write(ByteBuffer.allocate(2 * w * h).also { it.asShortBuffer().put(e) }.array())
        d.kaesten(kaesten); d.writeInt(kaestenVon); d.writeInt(bild)
    }

    /** lage: Stellung der Kamera beim letzten [drehe]. */
    internal fun stelleHer(d: DataInputStream, lage: DoubleArray) {
        jetzt = kamera?.gedreht(lage)
        fun halb(z: Halb = Halb()) = if (d.readBoolean()) z.also { for (e in listOf(it.y, it.u, it.v)) d.readFully(e) } else null
        halb(bg); zuletzt = halb(); vor2 = halb(); vor1 = halb(); frei = null
        val b = ByteArray(w * h).also(d::readFully)
        for (i in b.indices) unbekannt[i] = b[i] != 0.toByte()
        for (e in listOf(still, ruhig, fremd)) ByteBuffer.wrap(ByteArray(2 * w * h).also(d::readFully)).asShortBuffer().get(e)
        kaesten = d.kaesten(); kaestenVon = d.readInt(); bild = d.readInt()
    }

    /** Auf die Helfer verteilt; in C ist ein Thread schneller, als die anderen zu wecken. */
    private fun zeilen(tu: (Int, Int) -> Unit) = if (Nativ.an) tu(0, h) else helfer?.zeilen(h, tu) ?: tu(0, h)

    private fun nimm(q: Halb, z: Halb) { q.y.copyInto(z.y); q.u.copyInto(z.u); q.v.copyInto(z.v) }

    private fun halb(b: YuvBild, z: Halb, von: Int, bis: Int) {
        val q = b.y; val y = z.y; val bw = b.w
        if (Nativ.an && von == 0 && bis == h) Nativ.halb(q, bw, y, w, h)
        else for (r in von until bis) {
            var o = 2 * r * bw
            for (i in r * w until (r + 1) * w) {
                y[i] = (((q[o].toInt() and 255) + (q[o + 1].toInt() and 255) + (q[o + bw].toInt() and 255) + (q[o + bw + 1].toInt() and 255) + 2) shr 2).toByte()
                o += 2
            }
        }
        b.u.copyInto(z.u, von * w, von * w, bis * w)
        b.v.copyInto(z.v, von * w, von * w, bis * w)
        ausblenden?.let { (x0, y0, x1, y1) ->
            for (r in max(von, y0 / 2) until min(bis, y1 / 2)) {
                val a = r * w + x0 / 2; val e = r * w + min(w, x1 / 2)
                z.y.fill(16, a, e); z.u.fill(GRAU, a, e); z.v.fill(GRAU, a, e) // schwarz
            }
        }
    }

    /** Hintergrund an die gedrehte Kamera anpassen (w: Hintergrund -> jetziges Bild, f: Brennweite im Vollbild). */
    fun drehe(d: DoubleArray, f: Double) {
        jetzt = kamera?.gedreht(d)
        val r = Drehung.matrix(Drehung.minus(d))
        val g = f / 2
        for (y in 0 until h) for (x in 0 until w) {
            val a = (x - w / 2.0) / g; val b = (y - h / 2.0) / g
            val t = r[6] * a + r[7] * b + r[8]
            val u = rundeGanz(g * (r[0] * a + r[1] * b + r[2]) / t + w / 2.0)
            val v = rundeGanz(g * (r[3] * a + r[4] * b + r[5]) / t + h / 2.0)
            val i = y * w + x
            unbekannt[i] = u !in 0 until w || v !in 0 until h
            if (!unbekannt[i]) { val k = v * w + u; bg.y[i] = leer.y[k]; bg.u[i] = leer.u[k]; bg.v[i] = leer.v[k] }
        }
        for (e in listOf(still, ruhig, fremd)) e.fill(0)
    }

    private fun lerne(m: Halb) {
        val z = zuletzt
        if (z != null) {
            if (Nativ.an) Nativ.zaehleStill(m.y, m.u, m.v, z.y, z.u, z.v, w * h, 4, 3, 4, STILL_GRENZE, still)
            else zeilen { von, bis -> for (i in von * w until bis * w) if (anders(m, z, i, 4, 3, 4, STILL_GRENZE)) still[i] = 0 else still[i]++ }
            if (Nativ.an) Nativ.zaehleRuhig(still, ruhig, w * h)
            else for (i in still.indices) ruhig[i] = if (still[i] == 0.toShort()) 0 else min(ruhig[i] + 1, 30000).toShort()
            fun zeilen(k: Kasten) = (k.y / 2).toInt() until ((k.y + k.h) / 2).toInt()
            fun spalten(k: Kasten) = (k.x / 2).toInt() until ((k.x + k.b) / 2).toInt()
            kaesten.filter { k -> // erst alle zählen, dann ändern: Kästen überlappen sich
                k.h >= Kasten.NAH && jetzt?.menschMoeglich(k) != false && zeilen(k).sumOf { y -> spalten(k).count { still[y * w + it] == 0.toShort() } } > LEBT
            }.forEach { k -> for (y in zeilen(k)) for (x in spalten(k)) still[y * w + x] = 0 }
            if (Nativ.an) Nativ.loese(fremd, ruhig, still, w * h, loeseNach, lerneNach)
            else for (i in still.indices) if (fremd[i] >= loeseNach && ruhig[i] >= lerneNach && still[i] < lerneNach) still[i] = lerneNach.toShort()
            val b = bg
            if (Nativ.an) Nativ.uebernimm(m.y, m.u, m.v, b.y, b.u, b.v, unbekannt, still, w * h, lerneNach)
            else zeilen { von, bis ->
                for (i in von * w until bis * w) if (still[i] >= lerneNach) {
                    b.y[i] = m.y[i]; b.u[i] = m.u[i]; b.v[i] = m.v[i]
                    unbekannt[i] = false
                    still[i] = lerneNach.toShort()
                }
            }
        }
        zuletzt = (z ?: Halb()).also { nimm(m, it) }
    }

    /**
     * Unterscheiden sich die Bilder an der Stelle i in Rot, Grün oder Blau um mehr als s? Fast immer entscheidet schon der billige
     * Vergleich: Weichen Helligkeit und Farbe höchstens um dy, du, dv ab, kann kein Farbwert um mehr als s abweichen. Dafür muss
     * 298·dy + 516·du, 298·dy + 409·dv und 298·dy + 100·du + 208·dv unter 256·s bleiben (siehe [YuvBild.rgb]).
     */
    private fun anders(a: Halb, b: Halb, i: Int, dy: Int, du: Int, dv: Int, s: Int): Boolean {
        val y1 = a.y[i].toInt() and 255; val y2 = b.y[i].toInt() and 255
        val u1 = a.u[i].toInt() and 255; val u2 = b.u[i].toInt() and 255
        val v1 = a.v[i].toInt() and 255; val v2 = b.v[i].toInt() and 255
        if (abs(y1 - y2) <= dy && abs(u1 - u2) <= du && abs(v1 - v2) <= dv) return false
        return anders(YuvBild.rgb(y1, u1, v1), YuvBild.rgb(y2, u2, v2), s)
    }

    private fun anders(a: Int, b: Int, s: Int) = abs((a shr 16) - (b shr 16)) > s ||
        abs((a shr 8 and 255) - (b shr 8 and 255)) > s || abs((a and 255) - (b and 255)) > s

    private fun ballfarbe(p: Int): Boolean {
        val g = p shr 8 and 255
        return g > 120 && g + 25 >= (p and 255) && g + 25 >= (p shr 16)
    }

    /** Ergebnis gilt für das VORIGE Bild; null beim ersten und zweiten Aufruf. */
    fun bild(b: YuvBild): Bewegt? {
        val c = frei ?: Halb()
        val a = vor2; val m = vor1
        frei = a
        vor2 = m
        vor1 = c
        bild++
        if (a == null || m == null) { zeilen { von, bis -> halb(b, c, von, bis) }; return null }
        return auswerten(a, m, c, b)
    }

    private fun auswerten(a: Halb, m: Halb, c: Halb, neu: YuvBild): Bewegt {
        val t = bild - 2
        if (t % JEDES == 0 || t == 1) {
            val b = bg
            if (Nativ.an) Nativ.vordergrund(m.y, m.u, m.v, b.y, b.u, b.v, unbekannt, w * h, 16, 10, 13, 40, maske)
            else {
                maske.fill(0)
                zeilen { von, bis -> for (i in von * w until bis * w) if (!unbekannt[i] && anders(m, b, i, 16, 10, 13, 40)) maske[i] = 1 }
            }
            if (Nativ.an) Nativ.zaehleFremd(maske, fremd, w * h)
            else for (i in fremd.indices) fremd[i] = if (maske[i] == 0.toByte()) 0 else min(fremd[i] + 1, 30000).toShort()
            if (Nativ.an) Nativ.schliesse(maske, dick, w, h) else schliesse()
            kaesten = flecken(maske, w, h, stapel).filter { it.flaeche > 150 && it.h > 15 }
                .map { Kasten(2.0 * it.x, 2.0 * it.y, 2.0 * it.b, 2.0 * it.h) }
            lerne(m)
            kaestenVon = t
        }
        zeilen { von, bis -> halb(neu, c, von, bis) }
        if (Nativ.an) Nativ.ballstellen(a.y, a.u, a.v, m.y, m.u, m.v, c.y, c.u, c.v, w, h, 8, 6, 7, 22, maske)
        else {
            maske.fill(0)
            zeilen { von, bis -> ballstellen(a, m, c, von, bis) } // am Rand der Stücke schreiben beide höchstens dieselbe 1
        }
        val aus = ArrayList<DoubleArray>()
        val nah = ArrayList<DoubleArray>()
        for (f in flecken(maske, w, h, stapel)) {
            if (f.flaeche < 12 || f.b > 22 || f.h > 22 || max(f.b, f.h) > 3 * min(f.b, f.h)) continue
            val u = (f.mx + 0.5) * 2 - 0.5
            val v = (f.my + 0.5) * 2 - 0.5
            val drin = kaesten.filter {
                val rand = if (it.h >= Kasten.NAH) 6 + SCHRITT * (t - kaestenVon) else 6
                u >= it.x - rand && u <= it.x + it.b + rand && v >= it.y - rand && v <= it.y + it.h + rand
            }
            if (drin.isEmpty()) aus += doubleArrayOf(u, v)
            else if (drin.all { it.h >= Kasten.NAH }) nah += doubleArrayOf(u, v)
        }
        if (aus.size > 12) return Bewegt(emptyList(), kaesten, emptyList()) // viele Flecken: Kamera wackelt
        return Bewegt(aus, kaesten, if (nah.size <= 40) nah else emptyList())
    }

    /** Ballfarbene Pixel, die sich vom Bild davor und danach unterscheiden, um eins verbreitert in die Maske. */
    private fun ballstellen(a: Halb, m: Halb, c: Halb, von: Int, bis: Int) {
        for (y in von until bis) for (x in 0 until w) {
            val i = y * w + x
            if (anders(m, a, i, 8, 6, 7, 22) && anders(m, c, i, 8, 6, 7, 22) && ballfarbe(YuvBild.rgb(m.y[i].toInt() and 255, m.u[i].toInt() and 255, m.v[i].toInt() and 255))) {
                for (q in max(0, y - 1)..min(h - 1, y + 1)) for (p in max(0, x - 1)..min(w - 1, x + 1)) maske[q * w + p] = 1
            }
        }
    }

    /** Lücken schließen: erst mit einer 7er-Ellipse verbreitern, dann ebenso verschmälern. */
    private fun schliesse() {
        dick.fill(0)
        for (y in 0 until h) for (x in 0 until w) if (maske[y * w + x] != 0.toByte()) {
            for (dy in -3..3) {
                val q = y + dy
                if (q < 0 || q >= h) continue
                val r = BREITE[dy + 3]
                dick.fill(1, q * w + max(0, x - r), q * w + min(w - 1, x + r) + 1)
            }
        }
        for (y in 0 until h) for (x in 0 until w) {
            var voll = dick[y * w + x] != 0.toByte()
            var dy = -3
            while (voll && dy <= 3) {
                val q = y + dy
                if (q in 0 until h) {
                    val r = BREITE[dy + 3]
                    for (p in max(0, x - r)..min(w - 1, x + r)) if (dick[q * w + p] == 0.toByte()) { voll = false; break }
                }
                dy++
            }
            maske[y * w + x] = if (voll) 1 else 0
        }
    }

    companion object {
        private const val GRAU: Byte = -128 // Farbwert 128: keine Farbe
        private const val JEDES = 4 // Bilder zwischen zwei Prüfungen auf Spieler
        private const val STILL_S = 3.0
        private const val FREMD_S = 10.0 // so lange steht kein Spieler so, dass dieselbe Stelle immer verdeckt und dabei 3 s ganz still ist
        private const val STILL_GRENZE = 12
        private const val SCHRITT = 10 // px; so weit kommt ein Fuß des nahen Spielers je Bild, die Kästen sind bis zu 3 Bilder alt
        private const val LEBT = 150 // so viele bewegte Punkte (halbe Auflösung) hat ein Spieler, der fast still steht
        private val BREITE = intArrayOf(0, 2, 3, 3, 3, 2, 0)
        private const val PLATZ = 256 // so viele Flecken holt ein Aufruf aus C

        /** Alle Flecken einer Maske; die Maske ist danach leer. */
        fun flecken(m: ByteArray, w: Int, h: Int, stapel: IntArray = IntArray(w * h)): List<Fleck> {
            val aus = ArrayList<Fleck>()
            if (Nativ.an) {
                val z = IntArray(5 * PLATZ + 1); val s = LongArray(2 * PLATZ)
                do {
                    val n = Nativ.flecken(m, w, h, stapel, z[5 * PLATZ], PLATZ, z, s)
                    for (k in 0 until n) { val fl = z[5 * k + 4]; aus += Fleck(z[5 * k], z[5 * k + 1], z[5 * k + 2], z[5 * k + 3], fl, s[2 * k].toDouble() / fl, s[2 * k + 1].toDouble() / fl) }
                } while (z[5 * PLATZ] < w * h)
                return aus
            }
            var start = -1
            while (true) {
                start = Nativ.suche(m, start + 1, m.size, 255)
                if (start == m.size) break
                var n = 0
                stapel[n++] = start
                m[start] = 0
                var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
                var sx = 0L; var sy = 0L; var fl = 0
                while (n > 0) {
                    val i = stapel[--n]
                    val x = i % w; val y = i / w
                    x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
                    sx += x; sy += y; fl++
                    for (q in max(0, y - 1)..min(h - 1, y + 1)) for (p in max(0, x - 1)..min(w - 1, x + 1)) {
                        val k = q * w + p
                        if (m[k] != 0.toByte()) { m[k] = 0; stapel[n++] = k }
                    }
                }
                aus += Fleck(x0, y0, x1 - x0 + 1, y1 - y0 + 1, fl, sx.toDouble() / fl, sy.toDouble() / fl)
            }
            return aus
        }

        /** Schwerpunkt des hellsten, gelbsten Flecks nahe (u, v) in voller Auflösung; unverändert, wenn unklar. */
        fun verfeinere(b: YuvBild, u: Double, v: Double): DoubleArray {
            val r = 14
            val n = 2 * r + 1
            val x0 = rundeGanz(u) - r; val y0 = rundeGanz(v) - r
            val gleich = doubleArrayOf(u, v)
            if (x0 < 0 || y0 < 0 || x0 + n > b.w || y0 + n > b.h) return gleich
            val s = DoubleArray(n * n) {
                val p = b.rgb(x0 + it % n, y0 + it / n)
                (p shr 8 and 255) + 0.5 * (p shr 16) - 0.5 * (p and 255)
            }
            val rand = DoubleArray(4 * n) { val k = it % n; s[when (it / n) { 0 -> k; 1 -> (n - 1) * n + k; 2 -> k * n; else -> k * n + n - 1 }] }
            val basis = median(rand)
            val m = rand.average()
            val streu = sqrt(rand.sumOf { (it - m) * (it - m) } / rand.size)
            var spitze = -1
            for (i in s.indices) {
                val dx = i % n - (u - x0); val dy = i / n - (v - y0)
                if (dx * dx + dy * dy <= 49 && (spitze < 0 || s[i] > s[spitze])) spitze = i
            }
            if (s[spitze] - basis < max(25.0, 3 * streu)) return gleich // unruhiger Hintergrund
            val schwelle = basis + 0.5 * (s[spitze] - basis)
            val drin = BooleanArray(n * n) { s[it] > schwelle }
            val stapel = ArrayList<Int>().apply { add(spitze) }
            drin[spitze] = false
            var ax = n; var bx = 0; var ay = n; var by = 0
            var sw = 0.0; var su = 0.0; var sv = 0.0
            while (stapel.isNotEmpty()) {
                val i = stapel.removeAt(stapel.size - 1)
                val x = i % n; val y = i / n
                ax = min(ax, x); bx = max(bx, x); ay = min(ay, y); by = max(by, y)
                val g = s[i] - basis
                sw += g; su += g * x; sv += g * y
                for (q in max(0, y - 1)..min(n - 1, y + 1)) for (p in max(0, x - 1)..min(n - 1, x + 1)) {
                    if (drin[q * n + p]) { drin[q * n + p] = false; stapel += q * n + p }
                }
            }
            if (max(bx - ax, by - ay) + 1 > 1.6 * r) return gleich
            return doubleArrayOf(x0 + su / sw, y0 + sv / sw)
        }
    }
}
