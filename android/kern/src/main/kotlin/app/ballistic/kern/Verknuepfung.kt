package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** Möglicher Ball in einem Bild. netz: vom neuronalen Netz gefunden, kopf: liegt im Kopfbereich eines fernen Spielers. */
class Kandidat(var u: Double, var v: Double, val netz: Boolean, var kopf: Boolean = false)

class Kasten(val x: Double, val y: Double, val b: Double, val h: Double) {
    companion object { const val NAH = 200.0 } // px; ab dieser Höhe ist es der Spieler vor der Kamera
}

/** Bildspur des Balls; NaN, wo er nicht gefunden wurde. */
class Spur(val u: DoubleArray, val v: DoubleArray) {
    val groesse get() = u.size
    fun da(i: Int) = !u[i].isNaN()
    fun anzahl() = u.count { !it.isNaN() }
}

/** Kandidaten mehrerer Erkenner zu einer Ballspur verknüpfen (Port von linking.py, dort ausführlich erklärt). */
object Verknuepfung {
    private const val REF_FPS = 60.0
    private const val SPRUNGKOSTEN = 14.0
    private const val NAH_FAKTOR = 1.7 // so viel genauer muss ein Fleck am nahen Spieler auf der Bahn liegen
    private const val MAX_BREMSEN = 0.3 // um diesen Anteil wird der Weg eines wegfliegenden Balls von Bild zu Bild höchstens kürzer (Aufschlag bei 30 Bildern/s)

    fun vereine(netz: List<DoubleArray>, klassisch: List<DoubleArray>, spieler: List<Kasten>, naehe: Double = 9.0): List<Kandidat> {
        val p = netz.mapTo(ArrayList()) { Kandidat(it[0], it[1], true) }
        val verbunden = BooleanArray(p.size)
        for (c in klassisch) {
            val k = p.indices.minByOrNull { hypot2(c[0] - p[it].u, c[1] - p[it].v) } ?: -1
            if (k >= 0 && hypot2(c[0] - p[k].u, c[1] - p[k].v) <= naehe) {
                if (p[k].netz && !verbunden[k]) {
                    p[k].u = c[0]; p[k].v = c[1] // misst in höherer Auflösung als das Netz
                    verbunden[k] = true
                }
            } else {
                p += Kandidat(c[0], c[1], false)
            }
        }
        for (q in p) q.kopf = spieler.any { // nahe Spieler auslassen: Kasten samt Schläger zu groß
            it.h < Kasten.NAH && q.u >= it.x - 4 && q.u <= it.x + it.b + 4 && q.v >= it.y - 4 && q.v <= it.y + 0.25 * it.h
        }
        return p
    }

    /** Bildbeschleunigung [px/s²] der Schwerkraft für einen Ball weit hinten. */
    fun schwerkraftPx(k: Kamera): Double {
        val a = k.projiziere(0.0, 20.0, 1.0)
        val b = k.projiziere(0.0, 20.0, 2.0)
        return 9.81 * hypot2(b[0] - a[0], b[1] - a[1])
    }

    private fun gleitet(t: DoubleArray, v: DoubleArray, grenze: Double): Boolean {
        val fenster = 0.28
        var flach = 0
        var alle = 0
        val n = ceil((t.last() - fenster + 1e-9 - t.first()) / (fenster / 4)).toInt()
        for (q in 0 until n) {
            val a = t.first() + q * (fenster / 4)
            val s = t.indices.filter { t[it] >= a - 1e-9 && t[it] <= a + fenster + 1e-9 }
            if (s.size < 8) continue
            alle++
            val ts = DoubleArray(s.size) { t[s[it]] }
            val c = ausgleich(ts, DoubleArray(s.size) { v[s[it]] }, ts.average(), 2)
            if (abs(2 * c[2]) < grenze && abs(c[1]) < 100.0) flach++
        }
        return alle > 0 && flach > 0.5 * alle
    }

    private class Stueck(val t: IntArray, val u: DoubleArray, val v: DoubleArray, val wert: Double)

    /**
     * amSpieler: Flecken aus dem Kasten des nahen Spielers. Dort bewegen sich auch Arme und Schläger, deshalb beginnt mit
     * ihnen nie eine Spur. Sie verlängern nur eine, die schon da ist, und müssen dafür genauer passen.
     */
    fun spur(
        eigene: List<List<Kandidat>>, fps: Double, schnitte: List<Int> = emptyList(), minSchwerkraft: Double = 0.0,
        amSpieler: List<List<DoubleArray>> = emptyList(),
    ): Spur {
        val kand = eigene.mapIndexed { t, e -> e + amSpieler.getOrNull(t).orEmpty().map { Kandidat(it[0], it[1], false) } }
        val n = kand.size
        val r = REF_FPS / fps
        val vmax = 90.0 * r; val vmin = 1.5 * r; val mittelMin = 2.2 * r
        val lmin = max(3, rundeGanz(5 / r)); val luecke = max(2, rundeGanz(4 / r))
        val tol = 4.5 * max(1.0, r)
        val schnitt = schnitte.sorted()
        fun trennt(a: Int, b: Int) = schnitt.any { it in (a + 1)..b }

        /** Ein schneller Ball, der von der Kamera wegfliegt, wird im Bild von Bild zu Bild langsamer, weicht zur Seite aber kaum ab. */
        fun entferntSich(vu: Double, vv: Double, wu: Double, wv: Double, seite: Double): Boolean {
            val v = hypot2(vu, vv)
            if (v <= 0) return false
            return abs(vu * wv - vv * wu) / v < seite && (vu * wu + vv * wv) / v in (1 - MAX_BREMSEN) * v..v
        }

        val gesehen = HashSet<List<Int>>()
        val spuren = LinkedHashMap<List<Int>, List<IntArray>>()

        fun verlaengere(tr: ArrayDeque<IntArray>, d: Int) {
            while (true) {
                val (a, b) = if (d > 0) tr[tr.size - 2] to tr[tr.size - 1] else tr[1] to tr[0]
                val pa = kand[a[0]][a[1]]; val pb = kand[b[0]][b[1]]
                val vu = (pb.u - pa.u) / (b[0] - a[0]); val vv = (pb.v - pa.v) / (b[0] - a[0])
                var gefunden = false
                for (s in 1..luecke) {
                    val t = b[0] + d * s
                    if (t < 0 || t >= n || trennt(min(t, b[0]), max(t, b[0]))) return
                    if (kand[t].isEmpty()) continue
                    var k = 0
                    var e = Double.MAX_VALUE
                    kand[t].forEachIndexed { i, p ->
                        val x = hypot2(p.u - (pb.u + vu * d * s), p.v - (pb.v + vv * d * s)) * if (i < eigene[t].size) 1.0 else NAH_FAKTOR
                        if (x < e) { e = x; k = i }
                    }
                    if (e < tol + 2.0 * s * r + 0.08 * hypot2(vu, vv) * s) {
                        if (d > 0) tr.addLast(intArrayOf(t, k)) else tr.addFirst(intArrayOf(t, k))
                        gefunden = true
                        break
                    }
                }
                if (!gefunden) return
            }
        }

        for (t in 1 until n - 1) {
            if (eigene[t - 1].isEmpty() || eigene[t].isEmpty() || eigene[t + 1].isEmpty() || trennt(t - 1, t + 1)) continue
            for ((j, b) in eigene[t].withIndex()) for ((i, a) in eigene[t - 1].withIndex()) {
                val da = hypot2(a.u - b.u, a.v - b.v)
                if (da >= vmax) continue
                var k = 0
                var e = Double.MAX_VALUE
                eigene[t + 1].forEachIndexed { q, p ->
                    val x = hypot2(p.u - (2 * b.u - a.u), p.v - (2 * b.v - a.v))
                    if (x < e) { e = x; k = q }
                }
                val c = eigene[t + 1][k]
                if (e >= tol && !(a.netz && b.netz && c.netz && entferntSich(b.u - a.u, b.v - a.v, c.u - b.u, c.v - b.v, tol / 3)) || max(da, hypot2(c.u - b.u, c.v - b.v)) <= vmin) continue
                if (listOf(t, i, j, k) in gesehen) continue
                val tr = ArrayDeque(listOf(intArrayOf(t - 1, i), intArrayOf(t, j), intArrayOf(t + 1, k)))
                verlaengere(tr, 1)
                verlaengere(tr, -1)
                for (q in 0 until tr.size - 2) if (tr[q + 2][0] - tr[q][0] == 2) {
                    gesehen += listOf(tr[q + 1][0], tr[q][1], tr[q + 1][1], tr[q + 2][1])
                }
                spuren[listOf(tr.first()[0], tr.first()[1], tr.last()[0], tr.last()[1], tr.size)] = tr
            }
        }

        val stuecke = ArrayList<Stueck>()
        for (tr in spuren.values.sortedWith(compareBy({ it.first()[0] }, { it.last()[0] }))) {
            if (tr.size < lmin) continue
            val p = tr.map { kand[it[0]][it[1]] }
            val zeit = IntArray(tr.size) { tr[it][0] }
            val u = DoubleArray(p.size) { p[it].u }; val v = DoubleArray(p.size) { p[it].v }
            // Nur echte Kandidaten entscheiden, ob es ein Ball ist: Flecken am Spieler dürfen eine gute Spur nicht verderben
            val e = p.indices.filter { tr[it][1] < eigene[zeit[it]].size }
            val schritt = (1 until e.size).sumOf { hypot2(u[e[it]] - u[e[it - 1]], v[e[it]] - v[e[it - 1]]) } / (zeit[e.last()] - zeit[e.first()])
            if (schritt < mittelMin || e.count { p[it].kopf } > 0.5 * e.size) continue // steht oder wandert mit einer Kappe mit
            if (minSchwerkraft > 0 && gleitet(DoubleArray(e.size) { zeit[e[it]] / fps }, DoubleArray(e.size) { v[e[it]] }, 0.4 * minSchwerkraft)) continue
            val netz = p.count { it.netz }
            val zaehlt = e.size + min(p.size - e.size, netz) // ohne Netz-Treffer war es eher ein Schuh des Spielers
            val wert = (zaehlt + 0.5 * netz) * r * min(1.0, schritt / (3.0 * r))
            if (wert >= 4) stuecke += Stueck(zeit, u, v, wert)
        }
        val aus = Spur(DoubleArray(n) { Double.NaN }, DoubleArray(n) { Double.NaN })
        for ((k, ab) in besteKette(stuecke, r, ::trennt)) {
            val s = stuecke[k]
            for (q in ab until s.t.size) { aus.u[s.t[q]] = s.u[q]; aus.v[s.t[q]] = s.v[q] }
        }
        return aus
    }

    /**
     * Verlängert die fertige Spur in ihre Lücken hinein, mit Flecken aus dem Kasten des nahen Spielers. Dort bewegen sich
     * auch Arme, Beine und Schläger; deshalb beginnt mit ihnen nie eine Spur, und sie müssen genau auf die Kurve passen.
     */
    fun fuelleAmSpieler(s: Spur, nah: List<List<DoubleArray>>, fps: Double, schnitte: List<Int> = emptyList()) {
        val n = s.groesse
        val r = REF_FPS / fps
        val luecke = max(2, rundeGanz(4 / r)); val fenster = max(7, rundeGanz(14 / r))
        val tol = 4.5 * max(1.0, r)
        val schnitt = schnitte.toHashSet()
        for (d in intArrayOf(1, -1)) for (i in (0 until n).filter { s.da(it) && it + d in 0 until n && !s.da(it + d) }) {
            val weg = ArrayDeque(listOf(i)) // die letzten Punkte vor der Lücke, zeitlich in Richtung d
            while (weg.size < fenster && weg.first() - d in 0 until n) {
                val a = weg.first()
                val k = if (s.da(a - d)) a - d else a - 2 * d
                if (k !in 0 until n || !s.da(k) || (min(k, a) + 1..max(k, a)).any { it in schnitt }) break
                weg.addFirst(k)
            }
            while (weg.size >= 4) {
                val b = weg.last()
                val letzte = weg.takeLast(fenster)
                val x = DoubleArray(letzte.size) { (letzte[it] - b).toDouble() }
                val grad = if (x.size >= 5) 2 else 1
                val cu = ausgleich(x, DoubleArray(x.size) { s.u[letzte[it]] }, 0.0, grad)
                val cv = ausgleich(x, DoubleArray(x.size) { s.v[letzte[it]] }, 0.0, grad)
                val tempo = hypot2(cu[1], cv[1])
                fun bei(c: DoubleArray, q: Double) = c[0] + q * (c[1] + if (grad == 2) q * c[2] else 0.0)
                var neu = -1
                for (k in 1..luecke) {
                    val t = b + d * k
                    if (t !in 0 until n || s.da(t) || (if (d > 0) t else t + 1) in schnitt) break
                    val q = (d * k).toDouble()
                    val p = nah.getOrNull(t)?.minByOrNull { hypot2(it[0] - bei(cu, q), it[1] - bei(cv, q)) } ?: continue
                    if (NAH_FAKTOR * hypot2(p[0] - bei(cu, q), p[1] - bei(cv, q)) < tol + 2.0 * k * r + 0.08 * tempo * k) {
                        s.u[t] = p[0]; s.v[t] = p[1]
                        neu = t
                        break
                    }
                }
                if (neu < 0) break
                weg.addLast(neu)
            }
        }
    }

    /** Folge zeitlich getrennter Stücke mit der größten Gesamtwertung; Ergebnis: (Stück, erster Punkt). */
    private fun besteKette(st: List<Stueck>, r: Double, trennt: (Int, Int) -> Boolean): List<Pair<Int, Int>> {
        if (st.isEmpty()) return emptyList()
        val horizont = rundeGanz(40 / r); val rand = rundeGanz(3 / r)
        val w = max(2, rundeGanz(3 / r)) + 1

        fun kosten(j: Int, k: Int, ab: Int): Double {
            val a = st[j]; val b = st[k]
            val t0 = a.t.last(); val t1 = b.t[ab]
            if (trennt(t0, t1)) return 0.0
            val g = t1 - t0
            val a0 = max(0, a.t.size - w); val a1 = a.t.size - 1
            val b1 = min(b.t.size, ab + w) - 1
            val au = (a.u[a1] - a.u[a0]) / (a.t[a1] - a.t[a0]); val av = (a.v[a1] - a.v[a0]) / (a.t[a1] - a.t[a0])
            val bu = (b.u[b1] - b.u[ab]) / (b.t[b1] - b.t[ab]); val bv = (b.v[b1] - b.v[ab]) / (b.t[b1] - b.t[ab])
            val fehl = (0..2 * g).minOf {
                val s = it / 2.0
                hypot2(a.u[a1] + au * s - (b.u[ab] - bu * (g - s)), a.v[a1] + av * s - (b.v[ab] - bv * (g - s)))
            }
            return ((fehl - 8.0 - 3.0 * g * r) / 3.0).coerceIn(0.0, SPRUNGKOSTEN)
        }

        val best = DoubleArray(st.size)
        val vor = Array(st.size) { -1 to 0 }
        val fertig = ArrayList<Int>()
        val bisher = ArrayList<Int>() // bestes Stück unter fertig[0..i]
        for (k in st.indices.sortedBy { st[it].t.last() }) {
            val s = st[k]
            best[k] = s.wert
            val fern = fertig.count { st[it].t.last() < s.t[0] - horizont }
            if (fern > 0 && best[bisher[fern - 1]] > 0) {
                best[k] = s.wert + best[bisher[fern - 1]]
                vor[k] = bisher[fern - 1] to 0
            }
            for (q in fern until fertig.size) {
                val j = fertig[q]
                val ende = st[j].t.last()
                if (ende > s.t[0] + rand) break
                val ab = s.t.count { it <= ende }
                if ((ab > 0 && s.t.size - ab < max(4, s.t.size / 2)) || st[j].t[0] >= s.t[0]) continue
                var wert = best[j] + s.wert * (s.t.size - ab) / s.t.size
                if (wert > best[k]) wert -= kosten(j, k, ab)
                if (wert > best[k]) { best[k] = wert; vor[k] = j to ab }
            }
            fertig += k
            val b = bisher.lastOrNull()
            bisher += if (b == null || best[k] > best[b] || (best[k] == best[b] && k > b)) k else b
        }
        val aus = ArrayList<Pair<Int, Int>>()
        var k = best.indices.maxBy { best[it] }
        while (k >= 0) {
            aus += k to vor[k].second
            k = vor[k].first
        }
        return aus
    }

    /** Abschnitte [von, bis) ohne Schnitt und ohne lange Lücke. */
    fun abschnitte(s: Spur, fps: Double, schnitte: List<Int> = emptyList()): List<IntRange> {
        val da = (0 until s.groesse).filter { s.da(it) }
        if (da.isEmpty()) return emptyList()
        val aus = ArrayList<IntRange>()
        var anfang = da[0]
        var vor = da[0]
        for (f in da.drop(1)) {
            if (f - vor > 1.5 * fps || schnitte.any { it in (vor + 1)..f }) {
                aus += anfang..vor
                anfang = f
            }
            vor = f
        }
        aus += anfang..vor
        return aus.filter { it.last + 1 - it.first >= fps / 3 }
    }
}
