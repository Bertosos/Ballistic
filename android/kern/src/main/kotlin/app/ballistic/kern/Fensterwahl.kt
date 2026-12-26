package app.ballistic.kern

import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.TreeSet
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Welche Bilder sieht sich das Ballnetz an? Port von windows.py, dort erklärt: In den Pausen genügt eine Stichprobe, rund um jeden
 * fliegenden Ball kommt alles dazu, und in Lücken der Ballspur lohnt ein zweiter Blick nur, wo davor und danach ein bewegter Ball
 * war oder die Bahn gerade erst endet. Entschieden wird allein nach der Reihenfolge der Bilder, das Ergebnis hängt also nicht
 * davon ab, wie schnell das Handy ist.
 *
 * rechne: das Netz auf die Bilder a, a + [abstand], a + 2 [abstand] ansetzen und jeden Fund mit [ball] melden. Dazu die Mitte des
 * Ausschnitts, der dafür genügt; null: das ganze Bild.
 */
internal class Fensterwahl(
    private val fps: Double, breite: Int, /** im ersten Durchgang jedes wievielte Fenster */ private val stichprobe: Int, private val luecken: Boolean,
    private val rechne: (Int, DoubleArray?) -> Unit,
) {
    val abstand = max(1, rundeGanz(fps / 30)) // Bildabstand im Fenster wie im Trainingsmaterial
    private val block = 3 * abstand
    private val px = breite / 1920.0
    private val weit = rundeGanz(LUECKE_S * fps)
    private val ende = max(1, rundeGanz(ENDE_S * fps))
    private val umkreis = rundeGanz(UMKREIS_S * fps)
    private val warten = umkreis + 4 * abstand + if (luecken) weit else 0

    /** So viele Bilder hält das Netz höchstens gleichzeitig fest. */
    val vorrat get() = warten + block

    private var n = 0
    private var einmal = 0 // so weit reicht der erste Durchgang
    /** Bilder davor braucht kein Fenster mehr. */
    var geprueft = 0; private set
    private val baelle = HashMap<Int, ArrayList<DoubleArray>>()
    private val gerechnet = TreeSet<Int>()
    private val ausgelassen = TreeSet<Int>() // Fenster des ersten Durchgangs, die noch dazukommen könnten
    private val versuche = HashMap<Int, Int>()
    private var vergessen = 0

    fun ball(i: Int, u: Double, v: Double) { baelle.getOrPut(i) { ArrayList(2) } += doubleArrayOf(u, v) }

    /** Bild i liegt bereit; der Reihe nach aufrufen. */
    fun bild(i: Int) {
        n = i + 1
        if (n - einmal < block) return
        for (o in 0 until abstand) {
            val a = einmal + o
            if ((a / block * abstand + o) % stichprobe == 0) los(a) else ausgelassen += a
        }
        einmal = n
        wecke()
        pruefe(einmal - warten)
    }

    /** Es kommt kein Bild mehr. Ergebnis: ab hier hat der erste Durchgang nichts mehr gesehen, für ein ganzes Fenster reichte es nicht. */
    fun schluss(): Int {
        pruefe(n - 2 * abstand)
        geprueft = n
        return einmal
    }

    private fun los(a: Int, mitte: DoubleArray? = null) { gerechnet += a; rechne(a, mitte) }

    // ---- erster Durchgang

    private fun erster(a: Int) = a % block < abstand

    /** Ist im Fenster ab a ein Ball, der nicht nur daliegt? */
    private fun fliegt(a: Int) = (0..2).any { k -> baelle[a + k * abstand]?.any { !liegt(a + k * abstand, it) } == true }

    private fun liegt(i: Int, p: DoubleArray): Boolean {
        val d = LIEGT_PX * px
        return (max(0, i - rundeGanz(LIEGT_BIS_S * fps))..i - rundeGanz(LIEGT_AB_S * fps)).any { j -> baelle[j]?.any { abs(p[0] - it[0]) < d && abs(p[1] - it[1]) < d } == true }
    }

    /** Ausgelassene Fenster nachholen, solange in ihrer Nähe ein Ball fliegt. */
    private fun wecke() {
        while (ausgelassen.isNotEmpty() && ausgelassen.first() < geprueft) ausgelassen.pollFirst()
        val r = umkreis + 2 * abstand
        var weiter = ausgelassen.isNotEmpty()
        while (weiter) {
            val nah = gerechnet.tailSet(geprueft - r).filter { erster(it) && fliegt(it) }
            val dazu = ausgelassen.filter { a -> nah.any { abs(a - it) <= r } }
            for (a in dazu) { ausgelassen -= a; los(a) }
            weiter = dazu.isNotEmpty()
        }
    }

    // ---- Lücken

    private fun pruefe(bis: Int) {
        while (geprueft < bis) {
            val a = geprueft++
            if (!luecken || erster(a)) continue
            val ids = List(3) { a + it * abstand }
            if (ids.none(::lohnt)) continue
            for (i in ids) versuche[i] = (versuche[i] ?: 0) + 1
            los(a, wo(ids))
        }
        vergiss()
    }

    /** Hat der erste Durchgang Bild i angesehen? Sonst fehlt dort nichts, es war nur nicht dran. */
    private fun gesehen(i: Int) = i / block * block + i % block % abstand in gerechnet

    private fun naechster(i: Int, d: Int): Int? = (1..weit).firstOrNull { i + d * it in baelle }?.let { i + d * it }

    private fun weg(p: DoubleArray, q: DoubleArray) = (p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1])

    /** Mitte des Ausschnitts, in dem der Ball in diesen Bildern sein müsste; null: Dafür ist er zu weit unterwegs. */
    private fun wo(ids: List<Int>): DoubleArray? {
        val kasten = doubleArrayOf(Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE)
        fun mit(p: DoubleArray) = doubleArrayOf(min(kasten[0], p[0]), min(kasten[1], p[1]), max(kasten[2], p[0]), max(kasten[3], p[1]))
        fun passt(k: DoubleArray) = k[2] - k[0] <= PLATZ_X * px && k[3] - k[1] <= PLATZ_Y * px
        for (i in ids) if (i !in baelle) {
            val vor = naechster(i, -1); val nach = naechster(i, 1)
            if (vor != null && nach != null) {
                val (p, q) = baelle.getValue(vor).flatMap { p -> baelle.getValue(nach).map { p to it } }.minBy { (p, q) -> weg(p, q) }
                val w = (i - vor).toDouble() / (nach - vor)
                mit(doubleArrayOf(p[0] + w * (q[0] - p[0]), p[1] + w * (q[1] - p[1]))).copyInto(kasten)
            } else (vor ?: nach)?.let { mit(baelle.getValue(it)[0]).copyInto(kasten) }
        }
        if (!passt(kasten)) return null
        for (i in ids) { // Wo der Ball schon gefunden ist, soll er möglichst auch zu sehen sein
            val m = doubleArrayOf((kasten[0] + kasten[2]) / 2, (kasten[1] + kasten[3]) / 2)
            baelle[i]?.minBy { weg(it, m) }?.let(::mit)?.takeIf(::passt)?.copyInto(kasten)
        }
        return doubleArrayOf((kasten[0] + kasten[2]) / 2, (kasten[1] + kasten[3]) / 2)
    }

    /** Kleinster Weg zwischen den Bällen zweier Bilder in Pixeln je Sekunde, auf 1920 Spalten gerechnet. */
    private fun tempo(i: Int, j: Int): Double {
        var weg = Double.MAX_VALUE
        for (p in baelle.getValue(i)) for (q in baelle.getValue(j)) weg = min(weg, hypot2(p[0] - q[0], p[1] - q[1]))
        return weg / abs(i - j) * fps / px
    }

    private fun lohnt(i: Int): Boolean {
        if (i in baelle || (versuche[i] ?: 0) >= VERSUCHE || !gesehen(i)) return false
        val vor = naechster(i, -1); val nach = naechster(i, 1)
        if (vor != null && nach != null) return tempo(vor, nach) >= LANGSAM
        val d = if (vor != null) -1 else 1
        val j = vor ?: nach ?: return false
        if (abs(i - j) > ende) return false
        val k = (1..rundeGanz(BAHN_S * fps) + 1).firstOrNull { j + d * it in baelle } ?: return false
        return tempo(j, j + d * k) in LANGSAM..SCHNELL
    }

    // ---- Gedächtnis

    /** Was so lange her ist, dass keine Regel mehr danach fragt. */
    private fun vergiss() {
        val ab = geprueft - rundeGanz(LIEGT_BIS_S * fps) - umkreis - 2 * block - weit
        if (ab < vergessen + 64) return // nicht bei jedem Bild
        vergessen = ab
        baelle.keys.removeAll { it < ab }
        versuche.keys.removeAll { it < ab }
        gerechnet.headSet(ab).clear()
    }

    fun sichere(d: DataOutputStream) {
        d.writeInt(n); d.writeInt(einmal); d.writeInt(geprueft)
        d.writeInt(baelle.size); for ((i, l) in baelle) { d.writeInt(i); d.punkte(l) }
        for (m in listOf(gerechnet, ausgelassen)) { d.writeInt(m.size); m.forEach(d::writeInt) }
        d.writeInt(versuche.size); for ((i, k) in versuche) { d.writeInt(i); d.writeInt(k) }
    }

    fun stelleHer(d: DataInputStream) {
        n = d.readInt(); einmal = d.readInt(); geprueft = d.readInt()
        repeat(d.readInt()) { baelle[d.readInt()] = ArrayList(d.punkte()) }
        for (m in listOf(gerechnet, ausgelassen)) repeat(d.readInt()) { m += d.readInt() }
        repeat(d.readInt()) { versuche[d.readInt()] = d.readInt() }
    }

    companion object {
        /** Ausschnitt für Lücken im 512 Spalten breiten Netzbild */
        const val KLEIN_B = 192; const val KLEIN_H = 144
        private const val PLATZ_X = (KLEIN_B - 40) * 1920.0 / 512; private const val PLATZ_Y = (KLEIN_H - 40) * 1920.0 / 512 // so weit dürfen die erwarteten Orte darin auseinanderliegen
        private const val LUECKE_S = 0.33 // so weit weg darf der nächste Ball davor und danach sein
        private const val ENDE_S = 0.07 // so lange nach dem letzten oder vor dem ersten Ballbild lohnt es noch
        private const val UMKREIS_S = 0.35 // um jeden Fund herum wird alles gerechnet
        private const val BAHN_S = 0.12
        private const val LANGSAM = 45.0; private const val SCHNELL = 5400.0 // Pixel je Sekunde bei 1920 Spalten
        private const val LIEGT_PX = 4.0; private const val LIEGT_AB_S = 0.4; private const val LIEGT_BIS_S = 1.2 // War vor so langer Zeit an derselben Stelle ein Ball, liegt er dort
        private const val VERSUCHE = 2
    }
}
