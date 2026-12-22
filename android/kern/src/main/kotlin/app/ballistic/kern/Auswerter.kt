package app.ballistic.kern

import kotlin.math.max

/** Ballnetz: 9 x 288 x 512 Werte hinein (3 Bilder RGB, normiert), 3 x 288 x 512 Wahrscheinlichkeiten heraus. */
fun interface Ballnetz {
    fun rechne(eingabe: FloatArray): FloatArray
}

/** Bild für Bild füttern, am Ende die Spur und alle Ereignisse abholen (Port von pipeline.py). */
class Auswerter(
    private val fps: Double,
    hintergrund: YuvBild,
    private val kal: Kalibrierung,
    private val netz: Ballnetz,
    ausblenden: IntArray? = null,
    private val jedesBildDreimal: Boolean = false,
    private val doppel: Boolean = false,
) {
    class Ergebnis(val spur: Spur, val ereignisse: List<Ereignis>, val protokoll: List<String>, val schnitte: List<Int>)

    private val w = hintergrund.w
    private val h = hintergrund.h
    private val abstand = max(1, rundeGanz(fps / 30)) // Bildabstand im Netz-Fenster wie im Trainingsmaterial
    private val massstab = B.toDouble() / max(w, h)
    private val versatzX = B / 2.0 - massstab * w / 2
    private val versatzY = H / 2.0 - massstab * h / 2
    private val bewegung = Bewegung(hintergrund, ausblenden)

    private val eingaben = HashMap<Int, FloatArray>()
    private val halten = HashMap<Int, YuvBild>()
    private val freieBilder = ArrayList<YuvBild>()
    private val freieEingaben = ArrayList<FloatArray>()
    private val treffer = HashMap<Int, ArrayList<DoubleArray>>()
    private val kandidaten = ArrayList<List<DoubleArray>>()
    private val klassisch = ArrayList<List<DoubleArray>>()
    private val spieler = ArrayList<List<Kasten>>()
    private val fenster = FloatArray(9 * B * H)
    private val unterschied = ArrayList<Double>()
    private val stark = ArrayList<Double>()
    private var klein: IntArray? = null
    private var klein2: IntArray? = null
    private var n = 0
    var fensterzahl = 0; private set

    /** Leeres Bild zum Befüllen holen (Speicher wird wiederverwendet). */
    fun leeresBild(): YuvBild = freieBilder.removeLastOrNull() ?: YuvBild(w, h)

    /** Nächstes Bild; es gehört danach dem Auswerter. */
    fun bild(b: YuvBild) {
        val i = n++
        halten[i] = b
        eingaben[i] = netzeingabe(b, freieEingaben.removeLastOrNull() ?: FloatArray(3 * B * H))
        if (jedesBildDreimal) {
            if (i >= 2 * abstand) {
                rechne(listOf(i - 2 * abstand, i - abstand, i))
                freieEingaben += eingaben.remove(i - 2 * abstand)!!
            }
        } else if (eingaben.size == 3 * abstand) {
            val erst = i - 3 * abstand + 1
            for (o in 0 until abstand) rechne(List(3) { erst + o + it * abstand })
            leere()
        }
        val r = bewegung.bild(b)
        if (r != null) { klassisch += r.first; spieler += r.second } else if (i == 0) { klassisch += emptyList<DoubleArray>(); spieler += emptyList<Kasten>() }
        miss(b)
        abschliessen(i - 3 * abstand - 1)
    }

    fun fertig(): Ergebnis {
        if (!jedesBildDreimal && eingaben.size >= 3) {
            val ids = eingaben.keys.sorted()
            for (k in 0..ids.size - 3 step 3) rechne(ids.subList(k, k + 3))
            if (ids.size % 3 != 0) rechne(ids.takeLast(3))
        }
        leere()
        abschliessen(n - 1)
        while (klassisch.size < n) { klassisch += emptyList<DoubleArray>(); spieler += emptyList<Kasten>() }

        val schnitte = schnitte()
        val kand = List(n) { Verknuepfung.vereine(kandidaten[it], klassisch[it], spieler[it]) }
        val roh = Verknuepfung.spur(kand, fps, schnitte, Verknuepfung.schwerkraftPx(kal.kamera))
        val gerade = Spur(roh.u.copyOf(), roh.v.copyOf())
        for (i in 0 until n) if (gerade.da(i)) {
            val p = kal.linse.entzerre(gerade.u[i], gerade.v[i])
            gerade.u[i] = p[0]; gerade.v[i] = p[1]
        }
        val a = Schlagauswertung(kal.kamera, doppel, ::spielerY)
        val ereignisse = a.werteAus(gerade, fps, Verknuepfung.abschnitte(gerade, fps, schnitte), schnitte)
        return Ergebnis(roh, ereignisse, a.protokoll, schnitte)
    }

    private fun leere() {
        freieEingaben += eingaben.values
        eingaben.clear()
    }

    private fun netzeingabe(b: YuvBild, z: FloatArray): FloatArray {
        val n = B * H
        for (y in 0 until H) {
            val v = (y - versatzY) / massstab
            for (x in 0 until B) {
                val u = (x - versatzX) / massstab
                val i = y * B + x
                var r = 0.0; var g = 0.0; var bl = 0.0
                if (u > -1 && v > -1 && u < w && v < h) {
                    val x0 = Math.floor(u).toInt(); val y0 = Math.floor(v).toInt()
                    val fx = u - x0; val fy = v - y0
                    for (k in 0..3) {
                        val px = x0 + (k and 1); val py = y0 + (k shr 1)
                        if (px < 0 || py < 0 || px >= w || py >= h) continue
                        val g0 = (if (k and 1 == 1) fx else 1 - fx) * (if (k shr 1 == 1) fy else 1 - fy)
                        val p = b.rgb(px, py)
                        r += g0 * (p shr 16); g += g0 * (p shr 8 and 255); bl += g0 * (p and 255)
                    }
                }
                z[i] = ((r / 255 - 0.485) / 0.229).toFloat()
                z[n + i] = ((g / 255 - 0.456) / 0.224).toFloat()
                z[2 * n + i] = ((bl / 255 - 0.406) / 0.225).toFloat()
            }
        }
        return z
    }

    private fun rechne(ids: List<Int>) {
        for ((k, i) in ids.withIndex()) eingaben.getValue(i).copyInto(fenster, k * 3 * B * H)
        val heat = netz.rechne(fenster)
        fensterzahl++
        for ((k, i) in ids.withIndex()) {
            val ab = k * B * H
            val maske = BooleanArray(B * H) { heat[ab + it] > 0.5f }
            for (s in maske.indices) {
                if (!maske[s]) continue
                val stapel = arrayListOf(s)
                maske[s] = false
                var g = 0.0; var gu = 0.0; var gv = 0.0
                while (stapel.isNotEmpty()) {
                    val p = stapel.removeAt(stapel.size - 1)
                    val x = p % B; val y = p / B
                    val f = heat[ab + p]
                    g += f; gu += f * x; gv += f * y
                    for (q in max(0, y - 1)..minOf(H - 1, y + 1)) for (r in max(0, x - 1)..minOf(B - 1, x + 1)) {
                        if (maske[q * B + r]) { maske[q * B + r] = false; stapel += q * B + r }
                    }
                }
                treffer.getOrPut(i) { ArrayList() } += doubleArrayOf((gu / g - versatzX) / massstab, (gv / g - versatzY) / massstab, g)
            }
        }
    }

    /** Bilder bis j sind von allen Fenstern gesehen: Doppelte zusammenfassen, Lage verfeinern, Bild freigeben. */
    private fun abschliessen(j: Int) {
        while (kandidaten.size <= j) {
            val i = kandidaten.size
            val b = halten.remove(i)!!
            val summen = ArrayList<DoubleArray>()
            for ((u, v, s) in treffer.remove(i).orEmpty().sortedByDescending { it[2] }) {
                val o = summen.firstOrNull { hypot2(u - it[0] / it[2], v - it[1] / it[2]) < 6 }
                if (o == null) summen += doubleArrayOf(u * s, v * s, s)
                else { o[0] += u * s; o[1] += v * s; o[2] += s }
            }
            kandidaten += summen.map { Bewegung.verfeinere(b, it[0] / it[2], it[1] / it[2]) }
            freieBilder += b
        }
    }

    /** Änderung zum vorigen Bild auf 320 Spalten verkleinert: Mittel und Anteil stark geänderter Felder. */
    private fun miss(b: YuvBild) {
        val s = max(1, w / 320)
        val bz = w / s; val hz = h / s
        val z = klein2 ?: IntArray(bz * hz)
        for (r in 0 until hz) for (c in 0 until bz) {
            var g = 0
            for (y in r * s until (r + 1) * s step 2) for (x in c * s until (c + 1) * s step 2) g += b.y[y * w + x].toInt() and 255
            z[r * bz + c] = g
        }
        val f = 255.0 / 219 / (((s + 1) / 2) * ((s + 1) / 2)) // Helligkeit auf 0..255 gestreckt
        var summe = 0L
        var viele = 0
        klein?.let { k -> for (i in z.indices) { val d = Math.abs(z[i] - k[i]); summe += d; if (d * f > 25) viele++ } }
        unterschied += summe * f / z.size
        stark += viele.toDouble() / z.size
        klein2 = klein
        klein = z
    }

    /** Schnitt = einzelner Ausreißer im Mittel und im Anteil stark geänderter Felder (siehe find_cuts in pipeline.py). */
    private fun schnitte(): List<Int> {
        fun um(d: List<Double>, k: Int) = median(d.subList(max(0, k - 15), minOf(d.size, k + 16)).toDoubleArray())
        val d = unterschied
        return d.indices.filter { k ->
            val m = um(d, k); val n = um(stark, k)
            d[k] > max(4 * m, m + 1.0) && stark[k] > max(3 * n, n + 0.006) && d[k] >= d.subList(max(0, k - 3), minOf(d.size, k + 4)).max()
        }
    }

    /** Längsposition des Spielers aus dem Fußpunkt seines Kastens, Median über 0,4 s. */
    private fun spielerY(t: Double, seite: Seite): Double? {
        val y = ArrayList<Double>()
        for (i in max(0, rundeGanz((t - 0.2) * fps))..minOf(spieler.size - 1, rundeGanz((t + 0.2) * fps))) for (k in spieler[i]) {
            val p = kal.linse.entzerre(k.x + k.b / 2, k.y + k.h)
            val o = kal.kamera.aufHoehe(p[0], p[1], 0.0)
            if ((o[1] > 0) == (seite == Seite.HINTEN) && Math.abs(o[0]) < 9 && Math.abs(o[1]) > 3 && Math.abs(o[1]) < 19) y += o[1]
        }
        return if (y.isEmpty()) null else median(y.toDoubleArray())
    }

    companion object {
        const val B = 512
        const val H = 288
    }
}
