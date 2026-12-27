package app.ballistic.kern

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.expm1
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

class Aufschlag(
    t: Double, val seite: Seite, // Seite des Aufschlägers
    val haelfte: Haelfte, // von welcher Hälfte aus aufgeschlagen wird
    val ort: DoubleArray, // Treffpunkt
    val landung: DoubleArray, // x, y der Landung ohne Netz
    val tLandung: Double, val kmh: Double, // Abflug
    var kosten: Double, // kleiner = passt besser
) {
    /** Treffen; gehört ([gehoert]) genauer als im Bild. */ var t = t; internal set
    var gehoert = false; internal set // Der Schlagton sagt, wann der Ball getroffen wurde

    /** Der Schlagton (oder der Knick im Bild: ton = false) legt das Treffen auf neu. Schläge des Gegners, die der Aufschlag dabei überholt, fallen weg: So schnell schlägt niemand zurück. */
    internal fun verschiebe(neu: Double, schlaege: MutableList<Richtungsschlag>, ton: Boolean = true) {
        schlaege.removeAll { (it.seite > 0) != (seite == Seite.HINTEN) && it.t in minOf(t, neu)..maxOf(t, neu) }
        t = neu
        if (ton) gehoert = true
    }

    var wurf = 0 // Bilder (gerechnet mit 30 je Sekunde), in denen der Ballwurf zu sehen ist
    var anflug = 0 // Bilder (ebenso), in denen kurz davor ein Ball angeflogen kommt (dann war es kein Aufschlag)
    var glatt = false // Bahn läuft ohne Knick durch den Treffpunkt: Der Ball war schon unterwegs
    var unterwegs = false // … und zwar ganz glatt: Wann er getroffen wurde, ist nicht zu sehen
    var amNetz = Double.NaN // m; Höhe der Bahn am Netz
    var hochwurf = false // Der Ballwurf ist vom Steigen bis zum Fallen zu sehen
    internal var passtAb: (Double) -> Boolean = { false } // Passt die gesehene Bahn auch, wenn schon zu dieser Zeit getroffen wurde?
    var erschlossen = false; internal set // Weder Flugbahn noch Schlag gemessen, nur aus Standort und Return erschlossen: kein Tempo, kein In/Out

    /** Derselbe Aufschlag von der anderen Hälfte. */
    internal fun mit(haelfte: Haelfte) = Aufschlag(t, seite, haelfte, ort, landung, tLandung, kmh, kosten).also {
        it.gehoert = gehoert; it.wurf = wurf; it.anflug = anflug; it.glatt = glatt; it.unterwegs = unterwegs; it.amNetz = amNetz; it.hochwurf = hochwurf
        it.passtAb = passtAb; it.erschlossen = erschlossen
    }
}

/** (von, bis, Seite) -> wo der Spieler dieser Seite in der Zeit quer stand: x der Füße [m]; null: nicht zu sehen. */
typealias Standort = (Double, Double, Seite) -> Double?

/**
 * Ein Punkt beginnt mit dem 1. Aufschlag. Weitere Aufschläge von derselben Seite gehören dazu (2. Aufschlag oder
 * Wiederholung), denn nach jedem Punkt wechselt die Seite.
 */
class Punktbeginn(val aufschlaege: List<Aufschlag>) {
    val t get() = aufschlaege[0].t
    val seite get() = aufschlaege[0].seite
    val haelfte get() = aufschlaege[0].haelfte
}

/**
 * Aufschläge in der Ballspur finden (Port von serves.py, dort erklärt): Lässt sich die Spur ab einem Bild als Flug erklären,
 * der über einer Grundlinie in Aufschlaghöhe beginnt und beim schräg gegenüberliegenden Aufschlagfeld landet?
 */
class Aufschlagsuche(private val kam: Kamera) {
    private val c = kam.zentrum
    private val px = kam.breite / 1920.0
    private val rauschen = RAUSCHEN_PX * px / kam.f

    /** Beginnt an idx[m] ein neues Flugstück? Falsch, wenn die Punkte davor auf derselben glatten Bahn liegen. */
    private fun beginnt(s: Reihe, idx: IntArray, m: Int): Boolean {
        val t0 = s.t[idx[m]]
        val r = jeBild(s)
        val a = (max(0, m - 4 * r) until m).map { idx[it] }.filter { s.t[it] > t0 - 0.15 }
        val b = (m until min(idx.size, m + 7 * r)).map { idx[it] }
        if (a.size < 2 || b.size < 5) return true
        val tb = DoubleArray(b.size) { s.t[b[it]] }
        val cu = ausgleich(tb, DoubleArray(b.size) { s.u[b[it]] }, t0, 2)
        val cv = ausgleich(tb, DoubleArray(b.size) { s.v[b[it]] }, t0, 2)
        return median(DoubleArray(a.size) {
            val x = s.t[a[it]] - t0
            hypot2(cu[0] + x * (cu[1] + x * cu[2]) - s.u[a[it]], cv[0] + x * (cv[1] + x * cv[2]) - s.v[a[it]])
        }) > 6 * px
    }

    /**
     * Beste Aufschlagbahn durch diese Punkte. d = +1: Aufschläger hinten. gesprungen: Der letzte Punkt ist der Aufsprung.
     * ab: Zeit des Treffens, falls bekannt; sonst setzt die Spur bis zu 0,3 s danach ein.
     */
    private fun passe(s: Reihe, quer: DoubleArray, hoch: DoubleArray, k: List<Int>, d: Int, gesprungen: Boolean, ab: Double? = null): Aufschlag? {
        val y0 = d * (Platz.HALBE_LAENGE - VOR_LINIE)
        val n = k.size
        val zeit = DoubleArray(n); val weg = DoubleArray(n); val x = DoubleArray(n); val z = DoubleArray(n); val w = DoubleArray(n); val wz = DoubleArray(n)
        var beste: Aufschlag? = null
        var wahl = Double.POSITIVE_INFINITY
        for (i in 0 until TEMPI) for (j in 0 until if (ab == null) SPAET else 1) {
            val v = 17.0 + 1.5 * i
            val spaet = if (ab == null) j * (1 / 30.0) else s.t[k[0]] - ab // wie in Python, auch in der letzten Stelle
            // x = X0 + X1·weg und z = Z0 + Z1·weg - Z2·g/2·t² mit gewichtetem Ausgleich und Vorwissen
            var a00 = 1e-4; var a01 = 0.0; var a11 = 1e-4; var b0 = 0.0; var b1 = 0.0
            val a = arrayOf(doubleArrayOf(HOEHE_SD.quad(), 0.0, 0.0), doubleArrayOf(0.0, STEIGUNG_SD.quad(), 0.0), doubleArrayOf(0.0, 0.0, SPIN_SD.quad()))
            val b = doubleArrayOf(HOEHE_SD.quad() * HOEHE, STEIGUNG_SD.quad() * -0.05, SPIN_SD.quad())
            for (q in 0 until n) {
                zeit[q] = s.t[k[q]] - s.t[k[0]] + spaet
                weg[q] = ln(1 + K * v * zeit[q]) / K // Weg längs mit Luftwiderstand
                val tiefe = y0 - d * weg[q] - c[1]
                x[q] = quer[k[q]] * tiefe + c[0]; z[q] = hoch[k[q]] * tiefe + c[2]
                w[q] = 1 / (rauschen * tiefe * (rauschen * tiefe)); wz[q] = w[q]
                // Dort ist der Ball am Boden; zwischen zwei Bildern fällt er bis zu 0,3 m
                if (gesprungen && q == n - 1) { z[q] = Platz.BALLRADIUS; wz[q] = BODEN_SD.quad() }
                a00 += w[q]; a01 += w[q] * weg[q]; a11 += w[q] * weg[q] * weg[q]; b0 += w[q] * x[q]; b1 += w[q] * weg[q] * x[q]
                val f = -0.5 * Flug.G * zeit[q] * zeit[q]
                a[0][0] += wz[q]; a[0][1] += wz[q] * weg[q]; a[0][2] += wz[q] * f
                a[1][1] += wz[q] * weg[q] * weg[q]; a[1][2] += wz[q] * weg[q] * f; a[2][2] += wz[q] * f * f
                b[0] += wz[q] * z[q]; b[1] += wz[q] * weg[q] * z[q]; b[2] += wz[q] * f * z[q]
            }
            a[1][0] = a[0][1]; a[2][0] = a[0][2]; a[2][1] = a[1][2]
            val det = a00 * a11 - a01 * a01
            val x0 = (b0 * a11 - b1 * a01) / det; val x1 = (a00 * b1 - a01 * b0) / det
            val (z0, z1, z2) = loese(a, b) ?: continue
            if (z0 < TREFFHOEHE.start || z0 > TREFFHOEHE.endInclusive || abs(x0) > MAX_X) continue
            var fehler = 0.0
            for (q in 0 until n) {
                val rx = x[q] - x0 - x1 * weg[q]
                val rz = z[q] - z0 - z1 * weg[q] + 0.5 * Flug.G * z2 * zeit[q] * zeit[q]
                fehler += rx * rx * w[q] + rz * rz * wz[q]
            }
            val rms = sqrt(fehler / n / 2)
            if (!(rms <= MAX_RMS)) continue // auch NaN
            // Landung: Höhe 0 auf der Zeitachse suchen
            fun wegNach(t: Double) = ln(1 + K * v * t) / K
            val g = (0 until 70).firstOrNull { val t = 0.2 + 0.02 * it; z0 + z1 * wegNach(t) - 0.5 * Flug.G * z2 * t * t < 0 } ?: 69
            val tl = 0.2 + 0.02 * g
            val lx = x0 + x1 * wegNach(tl); val ly = d * (Platz.HALBE_LAENGE - VOR_LINIE - wegNach(tl)) // d·ly < 0: hinter dem Netz
            val ausY = max(-d * ly - Platz.AUFSCHLAGLINIE, 0.0) + max(d * ly, 0.0)
            val quert = -sign(x0) * lx // > 0: andere Seite der Mitte
            val ausX = max(quert - Platz.EINZEL, 0.0) + max(-quert, 0.0)
            fun q(r: Double) = r * r
            val kosten = max(rms * rms - 1, 0.0) * 6 + q((z0 - HOEHE) / HOEHE_SD) + q((z2 - 1) / SPIN_SD) + q(ausX / 0.8) + q(ausY) +
                q(max((LANGSAM - v) / 2.5, 0.0))
            if (kosten + spaet / SPAET_S >= wahl) continue
            wahl = kosten + spaet / SPAET_S
            val seite = if (d > 0) Seite.HINTEN else Seite.VORN
            val t0 = s.t[k[0]] - spaet
            beste = Aufschlag(t0, seite, haelfte(x0, seite), doubleArrayOf(x0, y0, z0), doubleArrayOf(lx, ly), t0 + tl,
                v * sqrt(1 + x1 * x1 + z1 * z1) * 3.6, kosten)
            val zumNetz = Platz.HALBE_LAENGE - VOR_LINIE
            val tNetz = expm1(K * zumNetz) / (K * v)
            beste.amNetz = z0 + z1 * zumNetz - 0.5 * Flug.G * z2 * tNetz * tNetz
        }
        return beste
    }

    /** So viele Bilder der Spur zählen wie eines bei 30 Bildern/s: Sonst sähe derselbe Ballwurf bei 60 Bildern/s doppelt so lang aus. */
    private fun jeBild(s: Reihe) = if (s.t.size < 2) 1 else max(1, Math.round((s.t.size - 1) / (s.t.last() - s.t[0]) / 30).toInt())

    /**
     * Was tat der Ball vor dem Treffen? Beim Aufschlag ist er in der letzten halben Sekunde über dem Treffpunkt (Wurf), beim
     * Grundschlag kommt er angeflogen: von der Seite, von unten oder als Lob von weit oben.
     */
    private fun davor(s: Reihe, a: Aufschlag, schnitte: List<Double>) {
        val ab = max(a.t - WURF, schnitte.filter { it <= a.t }.maxOrNull() ?: Double.NEGATIVE_INFINITY)
        val k = s.zwischen(ab, a.t).filter { s.t[it] > ab && s.t[it] < a.t - 0.05 && !s.u[it].isNaN() }
        if (k.isEmpty()) return
        val meter = kam.f / abs(a.ort[1] - c[1])
        val p = kam.projiziere(a.ort[0], a.ort[1], a.ort[2])
        val dx = DoubleArray(k.size) { (s.u[k[it]] - p[0]) / meter }; val dy = DoubleArray(k.size) { (s.v[k[it]] - p[1]) / meter } // Meter neben / unter dem Treffpunkt
        fun kurz(i: Int) = s.t[k[i]] > a.t - 0.6
        fun wurf(i: Int) = abs(dx[i]) < WURF_SEITLICH && (!kurz(i) || dy[i] < 0.4) && dy[i] > -WURF_HOCH
        fun bewegt(i: Int): Boolean { // sonst liegt da ein Ball
            val um = k.indices.filter { abs(s.t[k[it]] - s.t[k[i]]) < 0.1 }
            return max(um.maxOf { dx[it] } - um.minOf { dx[it] }, um.maxOf { dy[it] } - um.minOf { dy[it] }) > 0.15
        }
        val andere = k.indices.filter { !wurf(it) && bewegt(it) }
        val r = jeBild(s)
        a.wurf = k.indices.count { wurf(it) && kurz(it) } / r
        // Der Ball muss es bis zum Schläger schaffen; sonst folgte die Spur einem anderen
        a.anflug = andere.lastOrNull()?.takeIf { hypot2(dx[it], dy[it]) <= 45 * (a.t - s.t[k[it]]) + 0.5 }?.let { (andere.size + r - 1) / r } ?: 0
    }

    /**
     * Steigt und fällt der Ball vor dem Treffen an derselben Stelle, und zwar mit der Erdbeschleunigung? Dann hat ihn der
     * Aufschläger hochgeworfen, auch wenn er zwischendurch oben aus dem Bild fliegt. Bei hohen Würfen vergehen bis zum Treffen
     * fast 1,5 s; das Hochwerfen selbst sieht dann wie ein Schlag aus. Die Bahn muss auch beim Treffpunkt ankommen, sonst war es
     * ein hoher Ball im Ballwechsel.
     */
    private fun hochwurf(s: Reihe, a: Aufschlag, schnitte: List<Double>): Boolean {
        val ab = max(a.t - HOCHWURF, schnitte.filter { it <= a.t }.maxOrNull() ?: Double.NEGATIVE_INFINITY)
        val k = s.zwischen(ab, a.t).filter { s.t[it] > ab && s.t[it] < a.t - 0.02 && !s.u[it].isNaN() }
        val meter = kam.f / abs(a.ort[1] - c[1])
        val p = kam.projiziere(a.ort[0], a.ort[1], a.ort[2])
        for (von in 0..k.size - SICHERER_WURF * jeBild(s)) { // Davor kann er den Ball noch aufgetippt haben
            val q = k.subList(von, k.size)
            val t0 = s.t[q[0]]
            if (a.t - t0 < MIN_HOCHWURF) return false
            if (q.any { abs(s.u[it] - p[0]) > WURF_SEITLICH * meter }) continue
            val t = DoubleArray(q.size) { s.t[q[it]] }
            val hoch = DoubleArray(q.size) { (p[1] - s.v[q[it]]) / meter }
            val f = ausgleich(t, hoch, t0, 2)
            if (f[1] < 1 || -2 * f[2] / Flug.G !in 0.8..1.2) continue // steigt anfangs, fällt wie ein Ball in dieser Entfernung
            val x1 = a.t - t0
            if (abs(f[0] + x1 * (f[1] + x1 * f[2])) > WURF_DANEBEN) continue
            var summe = 0.0
            for (i in t.indices) { val x = t[i] - t0; val e = f[0] + x * (f[1] + x * f[2]) - hoch[i]; summe += e * e }
            if (sqrt(summe / t.size) < WURF_RMS) return true
        }
        return false
    }

    /**
     * Wie stark knickt die Spur bei t0 [px]? Läuft sie glatt durch, flog der Ball schon: Ein von unten kommender Grundschlag kreuzt
     * irgendwann die Aufschlaghöhe und sieht ab dort wie ein Aufschlag aus; getroffen wurde er aber vorher. Unendlich: nicht zu sagen.
     */
    private fun knick(s: Reihe, t0: Double): Double {
        val k = s.zwischen(t0 - 0.23, t0 + 0.23).filter { abs(s.t[it] - t0) < 0.22 && !s.u[it].isNaN() }
        val n = k.count { s.t[it] < t0 - 0.01 }
        if (n < 3 || k.size - n < 3) return Double.POSITIVE_INFINITY
        val t = DoubleArray(k.size) { s.t[k[it]] }
        var summe = 0.0
        for (q in listOf(s.u, s.v)) {
            val y = DoubleArray(k.size) { q[k[it]] }
            val f = ausgleich(t, y, t0, 3)
            for (i in t.indices) { val x = t[i] - t0; val r = f[0] + x * (f[1] + x * (f[2] + x * f[3])) - y[i]; summe += r * r }
        }
        return sqrt(summe / k.size) / px
    }

    /** Alle Stellen der Spur, die ein Aufschlag sein können, je Stelle nur die beste. schnitte: Schnitte im Video (Zeit). */
    fun kandidaten(s: Reihe, schnitte: List<Double>): List<Aufschlag> {
        val idx = s.t.indices.filter { !s.u[it].isNaN() }.toIntArray()
        if (idx.size < MIN_PUNKTE) return emptyList()
        val quer = DoubleArray(s.t.size); val hoch = DoubleArray(s.t.size)
        for (i in idx) { val d = kam.strahl(s.u[i], s.v[i]); quer[i] = d[0] / d[1]; hoch[i] = d[2] / d[1] }
        val gefunden = nebeneinander((0..idx.size - MIN_PUNKTE).toList()) { ab(s, idx, it, quer, hoch, schnitte) }.filterNotNull()
        val aus = ArrayList<Aufschlag>()
        for (f in gefunden.sortedBy { it.kosten }) {
            if (aus.any { abs(f.t - it.t) <= 1.0 }) continue
            // Dieselbe Flugbahn passt oft auch ab einem späteren Bild. Getroffen wurde am Anfang der Spur. Läuft sie glatt durch das
            // spätere Bild, ist das sicher, auch wenn sie ab dem früheren schlechter passt.
            val bis = if (knick(s, f.t) < GLATT_PX) MAX_KOSTEN else f.kosten + 5
            val a = gefunden.filter { it.t > f.t - 0.35 && it.t < f.t && it.seite == f.seite && abs(it.tLandung - f.tLandung) < GLEICHE_LANDUNG && it.kosten < bis }
                .minByOrNull { it.t } ?: f
            davor(s, a, schnitte)
            val knick = knick(s, a.t)
            a.glatt = knick < GLATT_PX
            a.unterwegs = knick < UNTERWEGS_PX
            a.hochwurf = !a.glatt && hochwurf(s, a, schnitte) // glatt: Lobs steigen und fallen genauso
            aus += a
        }
        return aus.sortedBy { it.t }
    }

    /** Aufschlag, der am m-ten gesehenen Punkt (idx) beginnt; quer, hoch: Sehstrahlen je Meter Tiefe. */
    private fun ab(s: Reihe, idx: IntArray, m: Int, quer: DoubleArray, hoch: DoubleArray, schnitte: List<Double>): Aufschlag? {
        val i = idx[m]
        val enden = intArrayOf(1, -1).filter { q ->
            val d = q * (Platz.HALBE_LAENGE - VOR_LINIE) - c[1]
            val z = hoch[i] * d + c[2]
            d > 1 && z > TREFFHOEHE.start - 1.6 && z < TREFFHOEHE.endInclusive + (if (q < 0) 2 else 0) && abs(quer[i] * d + c[0]) < MAX_X + 1
        }
        if (enden.isEmpty() || !beginnt(s, idx, m)) return null
        var n = m + 1
        while (n < idx.size && s.t[idx[n]] - s.t[idx[n - 1]] < MAX_LUECKE && s.t[idx[n]] - s.t[i] <= DAUER_AUFSPRUNG + 0.15 &&
            schnitte.none { it > s.t[i] && it <= s.t[idx[n]] }) n++
        val alle = (m until n).map { idx[it] }
        val tief = alle.indices.maxBy { s.v[alle[it]] } // tiefster Punkt im Bild: danach ist er aufgesprungen
        val danach = alle.subList(tief + 1, min(alle.size, tief + 4))
        val k = alle.subList(0, tief + 1)
        val dauer = s.t[k.last()] - s.t[i]
        val gesprungen = danach.size >= 2 && s.v[danach.last()] < s.v[k.last()] - 4 * px && dauer > 0.3 && dauer <= DAUER_AUFSPRUNG
        val versuche = ArrayList<Triple<List<Int>, Boolean, Double>>()
        if (gesprungen) { // aufgesprungen ist er dort oder kurz vorher
            versuche += Triple(k, true, 0.0)
            versuche += Triple(k.dropLast(1), true, 0.0)
        }
        for (d in doubleArrayOf(DAUER, 0.4, 0.3)) // ein Ball ins Netz passt nur auf dem ersten Stück
            versuche += Triple(k.filter { s.t[it] - s.t[i] <= d + 1e-9 }, false, 6 * (1 - d / DAUER) + if (gesprungen) 3 else 0)
        var schlechter = false // ein längeres Stück passte, aber zu schlecht
        for ((q, unten, zuschlag) in versuche) {
            if (q.size < MIN_PUNKTE || s.t[q.last()] - s.t[i] < MIN_DAUER) break
            // Der hochgeworfene Ball steht fast still
            if (max(q.maxOf { s.u[it] } - q.minOf { s.u[it] }, q.maxOf { s.v[it] } - q.minOf { s.v[it] }) < MIN_WEG * px) continue
            val a = enden.mapNotNull { passe(s, quer, hoch, q, it, unten) }.minByOrNull { it.kosten } ?: continue
            a.kosten += zuschlag
            // Ein Stück der Bahn, das passt, genügt: Welches es ist, hängt von der Zeit des Treffens ab
            a.passtAb = { t ->
                versuche.takeWhile { (q) -> q.size >= MIN_PUNKTE && s.t[q.last()] - s.t[i] >= MIN_DAUER }
                    .any { (q, unten) -> (passe(s, quer, hoch, q, if (a.seite == Seite.HINTEN) 1 else -1, unten, t)?.kosten ?: Double.MAX_VALUE) <= MAX_KOSTEN }
            }
            if (a.kosten <= MAX_KOSTEN && (!schlechter || a.amNetz < NETZBALL)) return a
            schlechter = true // vielleicht, weil der Ball im Netz landete: Dann passt ein kürzeres Stück
        }
        return null
    }

    /**
     * Beweist ein Schlag zur Zeit t, dass der Ballwechsel beim Aufschlag a noch läuft? Zwischen den Punkten entstehen
     * Scheinschläge, wenn jemand den Ball zuspielt oder auftippt. schnitt: letzter Schnitt vor a.
     */
    private fun laeuft(s: Reihe, a: Aufschlag, t: Double, seite: Seite, schnitt: Double): Boolean {
        if (t <= max(a.t - LAEUFT, schnitt + ANLAUF)) return false
        // derselbe Spieler: Bis 1 s davor kann es der Ballwurf sein, der als Schlag gezählt wurde
        if (t >= a.t - if (seite == a.seite) 1.0 else 0.5) return false
        // Im Ballwechsel kam der Ball vor dem Schlag angeflogen; gleich nach einem Schnitt springt er nur
        return s.zwischen(t - ANFLUGZEIT, t).any { s.t[it] > max(t - ANFLUGZEIT, schnitt) && s.t[it] < t - 0.1 && !s.u[it].isNaN() }
    }

    /**
     * Aufschläge der ganzen Spur. schlaege: alle Schläge als (Zeit, Seite); wurde eben erst geschlagen, läuft der Ballwechsel
     * noch. vermutet: mögliche Schnitte, an denen eine Pause fehlen kann (zerteilen die Spur nicht).
     */
    fun finde(s: Reihe, schlaege: List<Pair<Double, Seite>> = emptyList(), schnitte: List<Double> = emptyList(), vermutet: List<Double> = emptyList()): List<Aufschlag> =
        waehle(kandidaten(s, schnitte), s, schlaege, schnitte, vermutet)

    /**
     * Welche der Stellen ([kandidaten]) sind Aufschläge? gilt: weitere Bedingung, etwa dass der Treffer zu hören ist. Was daran
     * scheitert, verdrängt auch keinen Aufschlag kurz danach.
     */
    fun waehle(
        kandidaten: List<Aufschlag>, s: Reihe, schlaege: List<Pair<Double, Seite>> = emptyList(), schnitte: List<Double> = emptyList(),
        vermutet: List<Double> = emptyList(), gilt: (Aufschlag) -> Boolean = { true },
    ): List<Aufschlag> {
        val aus = ArrayList<Aufschlag>()
        for (a in kandidaten) {
            val schnitt = (schnitte + vermutet).filter { it <= a.t }.maxOrNull() ?: Double.NEGATIVE_INFINITY
            // Vor einem hohen Ballwurf wurde nicht eben noch geschlagen, das war der Wurf selbst
            val laeuft = !a.hochwurf && schlaege.any { (t, seite) -> laeuft(s, a, t, seite, schnitt) } || aus.any { it.t > max(a.t - LAEUFT, schnitt) } // so schnell folgt kein zweiter
            val davor = aus.lastOrNull()
            if (davor != null && davor.seite == a.seite && davor.haelfte != a.haelfte && davor.t > max(a.t - HAELFTENWECHSEL, schnitt)) continue
            // Ballwurf lange gesehen: Der Schlag davor war wohl keiner. Ohne Knick beim Treffen war es aber kein Wurf, sondern ein Lob
            val sicher = a.wurf >= SICHERER_WURF && a.anflug == 0 && !a.glatt
            // Kurz nach einem Schnitt kann noch kein Ball angeflogen kommen, wenn der Gegner seither keinen geschlagen hat: Das ist der Ballwurf
            val hart = schnitte.filter { it <= a.t }.maxOrNull()
            val beginn = hart != null && a.t - hart < NACH_SCHNITT && schlaege.none { (t, seite) -> seite != a.seite && t > hart && t < a.t }
            val kosten = a.kosten + a.anflug * (if (a.glatt) GLATT_KOSTEN else 1.0) * (if (beginn) ANFANG else 1.0) + (if (laeuft) LAEUFT_KOSTEN * (if (sicher) 0.4 else 1.0) else 0.0)
            if (kosten <= MAX_KOSTEN && gilt(a)) aus += a
        }
        return aus
    }

    /** Wie weit rechts (x) war der Ball in dieser Zeit, wenn er über der Grundlinie dieser Seite war? null: nicht zu sehen. */
    private fun quer(s: Reihe, von: Double, bis: Double, seite: Seite): Double? {
        val y = (if (seite == Seite.HINTEN) 1 else -1) * (Platz.HALBE_LAENGE - VOR_LINIE)
        val x = s.zwischen(von, bis).filter { !s.u[it].isNaN() }.map { val d = kam.strahl(s.u[it], s.v[it]); d[0] / d[1] * (y - c[1]) + c[0] }
        return if (x.isEmpty()) null else median(x.toDoubleArray())
    }

    /** Aufschlag, von dem nur der Schlag bekannt ist. Die Hälfte sagt der Ball beim Treffen, sonst der Return, sonst der Punkt davor. */
    private fun aufschlagBei(s: Reihe, t: Double, seite: Seite, schlaege: List<Pair<Double, Seite>>, davor: Aufschlag?): Aufschlag {
        val x = quer(s, t - 0.35, t + 0.12, seite)
        val return_ = schlaege.firstOrNull { (q, wo) -> wo != seite && q > t + RETURN_AB && q < t + RETURN_BIS }?.first
        val drueben = if (seite == Seite.VORN) Seite.HINTEN else Seite.VORN
        val z = return_?.let { quer(s, it - 0.25, it + 0.05, drueben) }
        val haelfte = when {
            x != null && abs(x) > NEBEN_MITTE -> haelfte(x, seite)
            z != null && abs(z) > RETURN_NEBEN_MITTE -> haelfte(-z, seite)
            else -> if (davor == null || davor.haelfte == Haelfte.VORTEIL) Haelfte.EINSTAND else Haelfte.VORTEIL
        }
        val ort = doubleArrayOf(x ?: 0.0, (if (seite == Seite.HINTEN) 1 else -1) * (Platz.HALBE_LAENGE - VOR_LINIE), HOEHE)
        return Aufschlag(t, seite, haelfte, ort, doubleArrayOf(0.0, 0.0), t, 0.0, MAX_KOSTEN)
    }

    /**
     * In Videos, bei denen die Zeit zwischen den Punkten herausgeschnitten ist, kommt der Aufschlag nach jedem Schnitt etwa gleich
     * spät. Diesen Vorlauf verraten die gefundenen Aufschläge. Fehlt in einem Stück einer, wird er dort gesucht, wo er sein müsste:
     * erst unter den [stellen], die [waehle] zu unsicher waren, dann beim ersten Schlag dessen, der aufschlagen müsste. Was danach
     * ohne neuen Schnitt von der anderen Seite kommt oder ein hoher Ball ist, war kein Aufschlag. Sonst bleibt alles, wie es war.
     * stand: Wo stehen die Spieler? Damit steht je Stück fest, wer von welcher Hälfte aufschlägt, auch wenn der Ball fehlt.
     */
    fun nachSchnitten(
        aufschlaege: List<Aufschlag>, stellen: List<Aufschlag>, s: Reihe, schlaege: List<Pair<Double, Seite>>, schnitte: List<Double>,
        stand: Standort? = null, gilt: (Aufschlag) -> Boolean = { true },
    ): List<Aufschlag> {
        if (s.t.isEmpty()) return aufschlaege
        val sortiert = schnitte.sorted()
        val stuecke = sortiert.zip(sortiert.drop(1) + s.t.last()).filter { (a, b) -> b - a > MIN_STUECK }
        val erste = stuecke.map { (a, b) -> aufschlaege.firstOrNull { it.t >= a && it.t < b } }
        val vorlaeufe = erste.zip(stuecke).mapNotNull { (q, st) -> q?.let { it.t - st.first }?.takeIf { it < MAX_VORLAUF } }
        if (vorlaeufe.size < max(VORLAEUFE.toDouble(), VORLAUF_ANTEIL * stuecke.size)) return aufschlaege
        val vorlauf = median(vorlaeufe.toDoubleArray())
        var aus: List<Aufschlag> = aufschlaege
        val wer = werSchlaegtAuf(stuecke, aufschlaege, stellen, schlaege, vorlauf, stand)
        // Kommt der erste Aufschlag später und hat der Gegner vorher schon geschlagen, wurde der richtige übersehen
        val beginn = erste.zip(stuecke).map { (q, st) ->
            q?.takeIf { abs(q.t - st.first - vorlauf) <= VORLAUF_SPIEL || schlaege.none { (t, seite) -> seite != q.seite && t > st.first + ANLAUF && t < q.t } }
        }.toMutableList()
        for ((k, z) in wer.withIndex()) if (z != null && beginn[k]?.seite != z.seite) { // Der Rückschläger war es nicht
            // Stehen beide vor einem späteren Aufschlag noch wie am Anfang, war vorher kein Ballwechsel, nur Ball auftippen
            val (a, b) = stuecke[k]
            beginn[k] = aufschlaege.firstOrNull { it.t >= a && it.t < b && it.seite == z.seite && wartend(stand!!, it, a, z.klar) }
        }
        fun fehlt(a: Aufschlag) = a.kosten + ANFANG * a.anflug
        for ((k, stueck) in stuecke.withIndex()) {
            val (a, b) = stueck
            val w = wer[k]
            val von = a + max(ANLAUF, vorlauf - VORLAUF_SPIEL); val bis = min(b, a + vorlauf + VORLAUF_SPIEL)
            if (beginn[k] == null) {
                val davor = beginn.subList(0, k).lastOrNull { it != null }
                val danach = beginn.subList(k + 1, beginn.size).firstOrNull { it != null }
                val einig = w != null || davor != null && danach != null && davor.seite == danach.seite // dazwischen wechselt der Aufschläger nicht
                val seite = if (w != null) w.seite else if (einig) davor!!.seite else erste[k]?.seite
                beginn[k] = stellen.filter { it.t in von..bis && fehlt(it) <= MAX_KOSTEN && (seite == null || it.seite == seite) && gilt(it) }
                    .minByOrNull { fehlt(it) + 2 * abs(it.t - a - vorlauf) }
                if (beginn[k] == null && seite != null) {
                    val eigene = schlaege.filter { it.first >= a && it.first < b }
                    beginn[k] = eigene.firstOrNull { (t, wo) ->
                        wo == seite && t >= (if (einig) a + ANLAUF else von) && t <= bis && eigene.any { (q, wer) -> wer != seite && q > t + RETURN_AB && q < t + RETURN_BIS }
                    }?.let { (t, _) -> aufschlagBei(s, t, seite, eigene, aus.filter { it.t < a }.maxByOrNull { it.t }) }?.takeIf(gilt)
                }
                // Diesmal ließ sich der Aufschläger Zeit. Seine Seite ist bekannt, also ist es die beste Stelle im ganzen Stück
                if (beginn[k] == null && einig && (erste[k] == null || w != null))
                    beginn[k] = stellen.filter { it.t >= a + ANLAUF && it.t < b && fehlt(it) <= MAX_KOSTEN && it.seite == seite && gilt(it) && (w == null || wartend(stand!!, it, a, w.klar)) }
                        .minByOrNull(::fehlt)
                if (beginn[k] == null && w != null) schlaege.firstOrNull { (t, wo) -> t > a + ANLAUF + RETURN_AB && t < b && wo != seite }?.let { (t, _) ->
                    // Wer aufschlägt, ist sicher, der Schlag selbst aber nicht zu sehen: vor dem Return, sonst nach dem üblichen Vorlauf
                    val um = if (abs(t - BIS_RETURN - a - vorlauf) <= VORLAUF_SPIEL) t - BIS_RETURN else a + vorlauf
                    beginn[k] = aufschlagBei(s, max(a + ANLAUF, um), w.seite, schlaege, aus.filter { it.t < a }.maxByOrNull { it.t }).also { it.erschlossen = true }
                }
                beginn[k]?.let { q -> q.unterwegs = true; if (aus.none { it === q }) aus = aus + q } // wann genau er getroffen wurde, ist unsicher
            }
            var q = beginn[k] ?: continue
            if (w != null) {
                // In einem langen Stück stecken vielleicht unbemerkte Schnitte, dann stammt der Standort noch von davor
                aus = aus.filterNot { it.t >= a && it.t < q.t || b - a < NAECHSTER && it.t > q.t && it.t < b && imBallwechsel(stand!!, it, a) }
                val haelfte = if (q.kmh == 0.0) w.wohl else w.klar // wo der Ball die Hälfte nicht gezeigt hat, entscheidet auch die Reihenfolge
                if (haelfte != null && q.haelfte != haelfte && q.t <= bis) {
                    val alt = q
                    q = alt.mit(haelfte)
                    beginn[k] = q
                    aus = aus.map { if (it === alt) q else it }
                }
            }
            // Vor einem Lob hat der Gegner geschlagen, vor einem zweiten Aufschlag nicht
            fun lob(x: Aufschlag) = x.glatt && x.wurf >= SICHERER_WURF && schlaege.any { (t, wo) -> wo != x.seite && t > q.t && t < x.t }
            aus = aus.filterNot { it.t > q.t && it.t < b && (lob(it) || it.seite != q.seite && it.t < q.t + NAECHSTER) }
        }
        return aus.sortedBy { it.t }
    }

    /** klar: Hälfte, die der Standort selbst zeigt. wohl: auch, wenn sie sich nur aus der Reihenfolge der Punkte ergibt. */
    private class Wer(val seite: Seite, val klar: Haelfte?, val wohl: Haelfte?)

    /** Wer schlägt in jedem Stück auf, und von welcher Hälfte? Aus Standort, Ball und der Reihenfolge der Punkte; null: nicht sicher genug. */
    private fun werSchlaegtAuf(stuecke: List<Pair<Double, Double>>, aufschlaege: List<Aufschlag>, stellen: List<Aufschlag>,
                               schlaege: List<Pair<Double, Seite>>, vorlauf: Double, stand: Standort?): List<Wer?> {
        val nichts = List<Wer?>(stuecke.size) { null }
        if (stand == null) return nichts
        val steht = stuecke.map { (a, b) -> passtZumStand(stand, a + 0.05, min(b, a + max(vorlauf - 0.1, 0.5))) }
        if (steht.count { e -> e.any { it != 0.0 } } < STAND_BEKANNT * stuecke.size) return nichts // alte Messdaten ohne Spieler: Der Ball allein entscheidet wie bisher
        val gesehen = steht.zip(stuecke).map { (e, st) ->
            val (a, b) = st
            val von = a + max(ANLAUF, vorlauf - VORLAUF_SPIEL); val bis = min(b, a + vorlauf + VORLAUF_SPIEL)
            val sicher = aufschlaege.firstOrNull { it.t in von..bis }
            val q = sicher ?: stellen.filter { it.t in von..bis && it.kosten + ANFANG * it.anflug <= MAX_KOSTEN }.minByOrNull { it.kosten }
            val schlag = schlaege.firstOrNull { it.first >= von && it.first < b } // der Aufschlag oder, wenn der fehlt, der Return
            DoubleArray(4) { i ->
                var x = e[i]
                if (q != null) {
                    if (seite(i) == q.seite) x += if (sicher != null) SAH_AUFSCHLAG else SAH_VIELLEICHT
                    if (seite(i) == q.seite && haelfte(i) == q.haelfte && abs(q.ort[0]) > NEBEN_MITTE) x += SAH_HAELFTE
                }
                if (schlag != null && (seite(i) == schlag.second) == (schlag.first <= bis - RETURN_AB)) x += SAH_BALLWECHSEL
                x
            }
        }
        return reihenfolge(gesehen).zip(steht).map { (p, e) ->
            val seite = if (p[0] + p[1] >= p[2] + p[3]) Seite.VORN else Seite.HINTEN
            val o = if (seite == Seite.VORN) 0 else 2
            val i = if (p[o] >= p[o + 1]) o else o + 1
            val andere = 2 * o + 1 - i
            val wohl = haelfte(i).takeIf { p[i] >= KLAR }
            // Die Reihenfolge allein genügt nicht: Ein Punkt kann fehlen
            if (p[o] + p[o + 1] >= KLAR) Wer(seite, wohl.takeIf { e[i] >= e[andere] + HAELFTE_KLAR }, wohl) else null
        }
    }

    /**
     * Wie gut passt der Standort beider Spieler zu jeder Aufschlagseite und Hälfte (vorn Einstand, vorn Vorteil, hinten Einstand, hinten Vorteil)?
     * Logarithmus der Wahrscheinlichkeit, 0: nichts zu sehen. Der Aufschläger steht nah an der Mitte, der Rückschläger weit außen.
     */
    private fun passtZumStand(stand: Standort, von: Double, bis: Double): DoubleArray {
        val aus = DoubleArray(4)
        for (wo in Seite.entries) {
            val x = stand(von, bis, wo)?.takeIf { abs(it) <= GANZ_AUSSEN } ?: continue
            for (i in 0..3) { // hinten ist die Einstandseite links im Bild, beim Aufschlagen wie beim Zurückschlagen
                val weg = if ((wo == Seite.VORN) == (haelfte(i) == Haelfte.EINSTAND)) x else -x
                val (m, sd) = if (wo == seite(i)) AUFSCHLAEGER_X else RUECKSCHLAEGER_X
                aus[i] += ln((1 - FREMD) * exp(-0.5 * (weg - m) / sd * (weg - m) / sd) / (sd * sqrt(2 * PI)) + FREMD / (2 * GANZ_AUSSEN))
            }
        }
        return aus
    }

    /** Aufschlagseite und Hälfte aller Stücke gemeinsam: je Stück die Wahrscheinlichkeit jeder Möglichkeit (vorwärts und rückwärts gerechnet). */
    private fun reihenfolge(gesehen: List<DoubleArray>): List<DoubleArray> {
        fun schritt(a: Int, b: Int) = when {
            seite(a) == seite(b) -> if (haelfte(a) != haelfte(b)) ANDERE_HAELFTE else GLEICHE_HAELFTE
            haelfte(b) == Haelfte.EINSTAND -> SEITE_NEU
            else -> SEITE_NEU_VORTEIL
        }
        fun anteil(d: DoubleArray) = d.sum().let { s -> DoubleArray(4) { d[it] / s } }
        val eigen = gesehen.map { e -> val top = e.max(); anteil(DoubleArray(4) { exp(e[it] - top) }) }
        val vor = ArrayList<DoubleArray>()
        for (e in eigen) vor += if (vor.isEmpty()) e else vor.last().let { v -> anteil(DoubleArray(4) { z -> e[z] * (0..3).sumOf { v[it] * schritt(it, z) } }) }
        var zurueck = DoubleArray(4) { 1.0 }
        val aus = ArrayList<DoubleArray>()
        for (k in eigen.indices.reversed()) {
            val z = zurueck
            aus += anteil(DoubleArray(4) { vor[k][it] * z[it] })
            zurueck = anteil(DoubleArray(4) { y -> (0..3).sumOf { schritt(y, it) * eigen[k][it] * z[it] } })
        }
        return aus.asReversed()
    }

    private fun davorStand(stand: Standort, q: Aufschlag, schnitt: Double) =
        if (q.t - STEHT_BIS - schnitt > 0.3) passtZumStand(stand, max(q.t - STEHT_AB, schnitt + 0.05), q.t - STEHT_BIS) else DoubleArray(4)

    /** Stehen beide vor q noch wie beim Aufschlag, und zwar auf der Seite dieser Hälfte? */
    private fun wartend(stand: Standort, q: Aufschlag, schnitt: Double, haelfte: Haelfte?): Boolean {
        val e = davorStand(stand, q, schnitt)
        return e.any { it != 0.0 } && (0..3).filter { seite(it) == q.seite && (haelfte == null || haelfte(it) == haelfte) }.maxOf { e[it] } >= WARTEND
    }

    private fun imBallwechsel(stand: Standort, q: Aufschlag, schnitt: Double) =
        davorStand(stand, q, schnitt).let { e -> (0..3).filter { seite(it) == q.seite }.maxOf { e[it] } } < UNTERWEGS

    /** Die Hälfte jedes Aufschlags am Standort beider Spieler prüfen: Der Ball verrät sie nicht immer, etwa wenn nahe der Mitte aufgeschlagen wird. */
    fun haelftenAmStand(aufschlaege: List<Aufschlag>, stand: Standort?, schnitte: List<Double>): List<Aufschlag> {
        if (stand == null) return aufschlaege
        return aufschlaege.map { q ->
            val e = davorStand(stand, q, schnitte.filter { it <= q.t }.maxOrNull() ?: 0.0)
            val i = (0..3).first { seite(it) == q.seite && haelfte(it) == q.haelfte }; val andere = i xor 1
            if (e[andere] > e[i] + HAELFTE_KLAR && e[andere] >= -HAELFTE_KLAR) q.mit(haelfte(andere)) else q
        }
    }

    companion object {
        private const val ANFLUGZEIT = 2.5 // s; so lange vor einem echten Schlag im Ballwechsel war der Ball schon zu sehen
        private const val NETZBALL = 1.2 // m; tiefer kommt am Netz nur ein Ball an, der hineingeht oder es streift
        internal const val VOR_LINIE = 0.3 // m; Treffpunkt so weit vor der Grundlinie
        private const val HOEHE = 2.75 // m; Treffhöhe
        private const val HOEHE_SD = 0.25
        internal val TREFFHOEHE = 2.1..3.5
        private const val MAX_X = 5.0 // m; weiter außen schlägt niemand auf
        private const val TEMPI = 32 // 17 bis 63,5 m/s längs beim Abflug
        private const val SPAET = 10 // bis 0,3 s nach dem Treffen darf die Spur erst einsetzen
        private const val SPAET_S = 0.1 // s; meist ist der Ball vom Treffen an zu sehen
        private const val STEIGUNG_SD = 0.12 // Abflugwinkel auf/ab (Tangens), Mittel aus Tempo und Landung im Aufschlagfeld
        private const val SPIN_SD = 0.35 // Auf-/Abtrieb in Vielfachen der Schwerkraft
        private const val DAUER = 0.55 // s Spur, die ohne Aufsprung höchstens angepasst wird
        private const val DAUER_AUFSPRUNG = 1.1 // s; so spät springt ein langsamer Aufschlag auf
        private const val BODEN_SD = 0.25 // m
        private const val LANGSAM = 20.0 // m/s; langsamer schlägt kaum jemand auf
        private const val MIN_DAUER = 0.2 // s
        private const val MAX_LUECKE = 0.2 // s; vor dem Netzband verschwindet der Ball manchmal
        private const val MIN_PUNKTE = 6
        private const val MIN_WEG = 25.0 // px
        private const val RAUSCHEN_PX = 1.2 // bei 1920 px Bildbreite
        private const val MAX_RMS = 2.2 // in RAUSCHEN_PX
        private const val WURF = 1.0 // s; so lange vor dem Treffen verlässt der Ball die Hand
        private const val WURF_SEITLICH = 1.6 // m; so weit neben dem Treffpunkt wird er hochgeworfen
        private const val WURF_HOCH = 2.5 // m; höher über dem Treffpunkt ist kein Ballwurf, sondern ein Lob (echte Aufschläge: höchstens 1,2 m)
        private const val HOCHWURF = 1.7 // s; länger ist kein Ballwurf in der Luft
        private const val MIN_HOCHWURF = 0.7 // s; nur so lange Würfe verraten sich durch Steigen und Fallen
        private const val WURF_RMS = 0.1 // m neben der Wurfparabel
        private const val WURF_DANEBEN = 0.8 // m; so weit über oder unter dem Treffpunkt darf sie enden
        private const val LAEUFT = 3.0 // s seit dem letzten Schlag
        private const val LAEUFT_KOSTEN = 10.0 // Aufschlag auf die Kosten, wenn der Ballwechsel läuft
        private const val HAELFTENWECHSEL = 4.0 // s; so schnell schlägt niemand von der anderen Hälfte noch einmal auf: Das war ein hoher Ball im Ballwechsel
        private const val SICHERER_WURF = 8 // Bilder, gerechnet mit 30 je Sekunde
        private const val GLATT_PX = 2.6 // bei 1920 px Bildbreite; echte Aufschläge knicken beim Treffen um mehr ab
        private const val UNTERWEGS_PX = 1.0 // ebenso; höchstens das Rauschen der Spur
        private const val GLATT_KOSTEN = 4.0 // je Bild Anflug, wenn die Bahn glatt durch den Treffpunkt läuft (sonst 1)
        private const val ANLAUF = 0.4 // s; so kurz nach einem Schnitt kann noch kein Ball angeflogen und zurückgeschlagen sein
        private const val NACH_SCHNITT = 2.5 // s; so kurz nach einem Schnitt ist der erste Schlag meist der Aufschlag
        private const val ANFANG = 0.3 // so viel zählt ein Anflug dann noch
        private const val MAX_KOSTEN = 11.0
        private const val NACHBARN = 3 // Bilder davor und danach
        private const val STARK_SOCKEL = 0.002 // Anteil der Pixel
        private const val BLOCK_SOCKEL = 8.0 // Helligkeitsstufen
        private const val SPRUNG = 1.4
        private const val UEBER_KOPF = 3.0 // m
        private const val VORLAEUFE = 5 // in so vielen Stücken …
        private const val VORLAUF_ANTEIL = 0.6 // … und diesem Anteil davon muss kurz nach dem Schnitt ein Aufschlag kommen
        private const val MAX_VORLAUF = 4.0 // s; so spät höchstens …
        private const val VORLAUF_SPIEL = 1.1 // … und so weit darf es vom üblichen Vorlauf abweichen
        private const val MIN_STUECK = 2.5 // s; kürzere Stücke zwischen zwei Schnitten sagen nichts
        private const val RETURN_AB = 0.6 // s nach dem Aufschlag schlägt der Gegner zurück …
        private const val RETURN_BIS = 3.0
        private const val NEBEN_MITTE = 0.3 // m; erst dann verrät der Ball beim Aufschlag …
        private const val RETURN_NEBEN_MITTE = 1.0 // … oder beim Return die Hälfte
        private const val BIS_RETURN = 1.2 // s vom Aufschlag bis zum Return

        // Standort beim Aufschlag, |x| [m] vor dem Treffen (Mitte, Streuung), an vier geschnittenen Videos gemessen; siehe serves.py
        private val AUFSCHLAEGER_X = 1.3 to 0.6
        private val RUECKSCHLAEGER_X = 3.4 to 0.5
        private const val FREMD = 0.1 // so oft ist es jemand anderes, oder er steht woanders
        private const val GANZ_AUSSEN = 5.5 // m; weiter außen wartet niemand auf den Aufschlag
        private const val STAND_BEKANNT = 0.5 // in so vielen Stücken muss mindestens ein Spieler zu sehen sein
        private const val SAH_AUFSCHLAG = 2.5 // so viel zählt der Ball: Aufschlag, …
        private const val SAH_VIELLEICHT = 1.0 // … unsichere Stelle, …
        private const val SAH_BALLWECHSEL = 0.7 // … wer danach schlägt, …
        private const val SAH_HAELFTE = 1.0 // … und die Hälfte
        private const val ANDERE_HAELFTE = 0.8 // von einem Stück zum nächsten bei gleicher Aufschlagseite …
        private const val GLEICHE_HAELFTE = 0.15 // … beim 2. Aufschlag oder im neuen Spiel
        private const val SEITE_NEU = 0.1 // die Aufschlagseite wechselt mit einem neuen Spiel, das auf der Einstandseite beginnt …
        private const val SEITE_NEU_VORTEIL = 0.04 // … im Tiebreak auch auf der anderen
        private const val KLAR = 0.9 // so wahrscheinlich müssen Seite und Hälfte sein, damit sie gelten
        private const val HAELFTE_KLAR = 3.0 // um so viel besser muss der Standort zur anderen Hälfte passen
        private const val STEHT_AB = 1.5 // s vor dem Aufschlag stehen beide an ihrem Platz …
        private const val STEHT_BIS = 0.2
        private const val WARTEND = -1.6 // so gut muss der Standort dafür passen
        private const val UNTERWEGS = -5.4 // So schlecht passt er nur im Ballwechsel. Dafür müssen beide zu sehen sein, einer allein kommt nie unter -4,7
        private fun seite(i: Int) = if (i < 2) Seite.VORN else Seite.HINTEN
        private fun haelfte(i: Int) = if (i % 2 == 0) Haelfte.EINSTAND else Haelfte.VORTEIL
        private const val GLEICHE_LANDUNG = 0.1215 // s; liegt absichtlich zwischen den Rasterpunkten, sonst entscheidet die Rundung
        private const val K = Flug.K_LUFT * Flug.CD

        private fun Double.quad() = 1 / (this * this) // Gewicht zu einer Streuung

        /** Hinter der Grundlinie rechts der Mitte (aus Sicht des Aufschlägers) = Einstand. */
        fun haelfte(x: Double, seite: Seite) = if (if (seite == Seite.VORN) x > 0 else x < 0) Haelfte.EINSTAND else Haelfte.VORTEIL

        internal const val NAECHSTER = 35.0 // s; länger braucht niemand bis zum 2. Aufschlag. Danach ist es ein neuer Punkt, etwa nach dem Seitenwechsel

        private const val BALLWECHSEL = 4 // so oft hin und her geht es nach einem Fehlaufschlag nicht (108 zweite Aufschläge: höchstens 3)
        private const val SCHLAGPAUSE = 2.6 // s zwischen zwei Schlägen
        private const val VORBEI = 5.0 // s ohne Schlag; früher war der „Aufschlag“ wohl ein Schlag im selben Ballwechsel

        /** Wurde der Punkt nach dem Aufschlag a ausgespielt, bevor b kam? schlaege: ohne Aufschläge, als (Zeit, Seite). */
        private fun ausgespielt(a: Aufschlag, b: Aufschlag, schlaege: List<Pair<Double, Seite>>, schnitte: List<Double>): Boolean {
            var n = 0; var letzter = a.t; var seite = a.seite
            for ((t, q) in schlaege) {
                if (t <= a.t || t >= b.t) continue
                if (t - letzter > SCHLAGPAUSE) break
                if (q != seite) { n++; letzter = t; seite = q }
            }
            return n >= BALLWECHSEL && (b.t - letzter > VORBEI || schnitte.any { it > letzter && it <= b.t })
        }

        /**
         * Weitere Aufschläge von derselben Stelle gehören zum Punkt (2. Aufschlag oder Wiederholung). Lag ein Ballwechsel dazwischen
         * (schlaege, schnitte), wurde ein Punkt übersehen.
         */
        fun punkte(a: List<Aufschlag>, schlaege: List<Pair<Double, Seite>> = emptyList(), schnitte: List<Double> = emptyList()): List<Punktbeginn> {
            val aus = ArrayList<ArrayList<Aufschlag>>()
            for (s in a) {
                val p = aus.lastOrNull()
                val dazu = p != null && p[0].seite == s.seite && p[0].haelfte == s.haelfte && s.t - p.last().t < NAECHSTER && !ausgespielt(p.last(), s, schlaege, schnitte) &&
                    !(p.size >= 2 && schnitte.any { it > p.last().t && it <= s.t }) // ein dritter Aufschlag, und davor ist geschnitten
                if (dazu) p!! += s else aus += arrayListOf(s)
            }
            return aus.map { Punktbeginn(it) }
        }

        /**
         * Schnitte bei gleicher Kamera, auch wenn sich im Bild gerade viel bewegt oder nur der kleine Spieler hinten springt: Ein
         * einziges Bild ändert sich viel stärker als jedes seiner Nachbarn, und zwar im Anteil stark geänderter Pixel (stark) und
         * am am stärksten geänderten Block (block) zusammen. Beides nur unterhalb von [obenAmPlatz] gemessen, darüber stehen
         * eingeblendete Spielstände. abstand: Zeit seit dem Bild davor; wo ein paar Bilder ausgelassen sind, springt es ebenso.
         * In 21 Minuten ohne Schnitt kam das Maß nie über 1,1, an 230 Schnitten in vier Videos fast immer über 1,5.
         */
        fun spruenge(stark: DoubleArray, block: DoubleArray, abstand: DoubleArray? = null): List<Int> {
            fun spitze(x: DoubleArray, k: Int, sockel: Double): Double {
                var m = 0.0
                for (j in max(0, k - NACHBARN)..min(x.size - 1, k + NACHBARN)) if (j != k) m = max(m, x[j])
                return x[k] / (m + sockel)
            }
            val ueblich = abstand?.takeIf { it.isNotEmpty() }?.let { median(it) }
            return stark.indices.filter { k ->
                spitze(stark, k, STARK_SOCKEL) * spitze(block, k, BLOCK_SOCKEL) > SPRUNG && (ueblich == null || abstand[k].let { it < 1.5 * ueblich || it > 10 * ueblich })
            }
        }

        /** Oberste Bildzeile, in der noch ein Spieler hinter der Grundlinie gegenüber zu sehen ist. */
        fun obenAmPlatz(kam: Kamera): Double = max(0.0, kam.projiziere(0.0, Platz.HALBE_LAENGE, UEBER_KOPF)[1])

        /**
         * Versteckte Schnitte bei gleicher Kamera und gleicher Szene: Nur die Spieler springen in einem einzigen Bild an eine
         * andere Stelle. Nicht ganz sicher, deshalb zerschneiden sie keine Ballspur; sie sagen nur, dass eine Pause fehlen kann.
         * d: mittlere Bildänderung je Bild, block: größte Änderung eines Bildblocks, schnitte: schon sichere Schnitte.
         */
        fun vermuteteSchnitte(d: DoubleArray, block: DoubleArray, schnitte: List<Int>): List<Int> {
            fun sprung(x: DoubleArray, k: Int, sockel: Double) = x[k] / (median(x.copyOfRange(max(0, k - 4), min(x.size, k + 5))) + sockel)
            val s = DoubleArray(d.size) { max(sprung(d, it, 0.3) / 3.0, sprung(block, it, 3.0) / 2.9) }
            return s.indices.filter { k -> s[k] > 1 && (max(0, k - 5)..min(s.size - 1, k + 5)).none { s[it] > s[k] } && schnitte.none { abs(k - it) <= 5 } }
        }
    }
}
