package app.ballistic.kern

import java.io.DataInputStream
import java.io.DataOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Welche Bilder sieht sich das Ballnetz an, und welchen Teil davon? Port von windows.py, dort erklärt: einmal über alles, und wo der
 * Ball kurz vor oder nach einem Fund fehlt, ein zweiter Blick in anderer Gesellschaft, dann aber nur auf einen kleinen Ausschnitt.
 * Entschieden wird allein nach der Reihenfolge der Bilder, das Ergebnis hängt also nicht davon ab, wie schnell das Handy ist.
 *
 * rechne: das Netz auf die Bilder a, a + [abstand], a + 2 [abstand] ansetzen und jeden Fund mit [ball] melden. Dazu die Mitte des
 * Ausschnitts, der dafür genügt; null: das ganze Bild.
 */
internal class Fensterwahl(fps: Double, breite: Int, private val luecken: Boolean, private val rechne: (Int, DoubleArray?) -> Unit) {
    val abstand = max(1, rundeGanz(fps / 30)) // Bildabstand im Fenster wie im Trainingsmaterial
    private val block = 3 * abstand
    private val px = breite / 1920.0
    private val weit = rundeGanz(LUECKE_S * fps)
    private val umkreis = rundeGanz(UMKREIS_S * fps)
    private val warten = if (luecken) weit + 2 * abstand else 0 // in Lücken muss die Spur davor und danach bekannt sein

    /** So viele Bilder hält das Netz höchstens gleichzeitig fest. */
    val vorrat get() = warten + block

    private var n = 0
    private var einmal = 0 // so weit reicht der erste Durchgang
    /** Bilder davor braucht kein Fenster mehr. */
    var geprueft = 0; private set
    private val baelle = HashMap<Int, ArrayList<DoubleArray>>()
    private var vergessen = 0

    fun ball(i: Int, u: Double, v: Double) { baelle.getOrPut(i) { ArrayList(2) } += doubleArrayOf(u, v) }

    /** Bild i liegt bereit; der Reihe nach aufrufen. */
    fun bild(i: Int) {
        n = i + 1
        if (n - einmal < block) return
        for (o in 0 until abstand) rechne(einmal + o, null)
        einmal = n
        pruefe(einmal - warten)
    }

    /** Es kommt kein Bild mehr. Ergebnis: ab hier hat der erste Durchgang nichts mehr gesehen, für ein ganzes Fenster reichte es nicht. */
    fun schluss(): Int {
        pruefe(n - 2 * abstand)
        geprueft = n
        return einmal
    }

    private fun pruefe(bis: Int) {
        while (geprueft < bis) {
            val a = geprueft++
            if (!luecken || a % block < abstand) continue // schon im ersten Durchgang gerechnet
            val ids = List(3) { a + it * abstand }
            if (ids.any(::lohnt)) rechne(a, wo(ids))
        }
        vergiss()
    }

    private fun naechster(i: Int, d: Int): Int? = (1..weit).firstOrNull { i + d * it in baelle }?.let { i + d * it }

    /**
     * Mitte des Ausschnitts, in dem der Ball in diesen Bildern sein müsste. Es zählen alle Bälle davor, danach und ringsum: Liegt am Rand
     * noch einer, ist nicht zu entscheiden, welcher fehlt. null: Sie passen nicht alle hinein.
     */
    private fun wo(ids: List<Int>): DoubleArray? {
        var x0 = Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
        fun mit(i: Int?) { for (p in baelle[i ?: return] ?: return) { x0 = min(x0, p[0]); y0 = min(y0, p[1]); x1 = max(x1, p[0]); y1 = max(y1, p[1]) } }
        for (i in ids) if (i in baelle) mit(i) else { mit(naechster(i, -1)); mit(naechster(i, 1)); for (j in i - umkreis..i + umkreis) mit(j) }
        return if (x1 - x0 > PLATZ_X * px || y1 - y0 > PLATZ_Y * px) null else doubleArrayOf((x0 + x1) / 2, (y0 + y1) / 2)
    }

    private fun lohnt(i: Int) = i < einmal && i !in baelle && (naechster(i, -1) != null || naechster(i, 1) != null)

    // ---- Gedächtnis

    /** Was so lange her ist, dass keine Regel mehr danach fragt. */
    private fun vergiss() {
        val ab = geprueft - weit - block
        if (ab < vergessen + 64) return // nicht bei jedem Bild
        vergessen = ab
        baelle.keys.removeAll { it < ab }
    }

    fun sichere(d: DataOutputStream) {
        d.writeInt(n); d.writeInt(einmal); d.writeInt(geprueft)
        d.writeInt(baelle.size); for ((i, l) in baelle) { d.writeInt(i); d.punkte(l) }
    }

    fun stelleHer(d: DataInputStream) {
        n = d.readInt(); einmal = d.readInt(); geprueft = d.readInt()
        repeat(d.readInt()) { baelle[d.readInt()] = ArrayList(d.punkte()) }
    }

    private companion object {
        const val PLATZ_X = (Auswerter.KLEIN_B - 40) * 1920.0 / 512; const val PLATZ_Y = (Auswerter.KLEIN_H - 40) * 1920.0 / 512 // so weit dürfen die Bälle darin auseinanderliegen
        const val LUECKE_S = 0.33 // so nahe an einem gefundenen Ball lohnt es, noch einmal hinzusehen
        const val UMKREIS_S = 0.1 // so weit ringsum müssen alle Bälle in den Ausschnitt passen
    }
}
