package app.ballistic.kern

import kotlin.math.roundToInt

/** Ausschnitte eines Videos, durchgezählt wie im geschnittenen Video. teile: Bildnummern, aufsteigend und ohne Überlappung. */
class Schnittfolge(val teile: List<IntRange>) {
    init { require(teile.isNotEmpty() && teile.none { it.isEmpty() }) { "Kein Bild ausgewählt" } }

    private val davor = teile.runningFold(0) { n, t -> n + t.last - t.first + 1 }

    /** Anzahl der Bilder. */
    val laenge get() = davor.last()

    /** Ausschnitt mit diesem Bild; liegt es dazwischen, der nächste, hinter allen der letzte. */
    fun teil(bild: Int) = teile.indexOfFirst { bild <= it.last }.let { if (it < 0) teile.size - 1 else it }

    /** Das wievielte Bild im geschnittenen Video ist es? Ab 0. */
    fun stelle(bild: Int) = teil(bild).let { davor[it] + bild.coerceIn(teile[it]) - teile[it].first }

    /** Umkehrung von [stelle]. */
    fun bild(stelle: Int): Int {
        val s = stelle.coerceIn(0, laenge - 1)
        val k = davor.indexOfLast { it <= s }
        return teile[k].first + s - davor[k]
    }

    /** Welches Bild nach diesem kommt; -1: Es war das letzte. */
    fun nach(bild: Int): Int = if (bild >= teile.last().last) -1 else teile[teil(bild + 1)].let { maxOf(bild + 1, it.first) }

    companion object {
        /** Die Bilder eines Bereichs in Sekunden, wie sie auch gespeichert werden. anzahl: Bilder im ganzen Video. */
        fun bilder(t: ClosedFloatingPointRange<Double>, fps: Double, anzahl: Int): IntRange {
            val a = (t.start * fps).roundToInt().coerceIn(0, anzahl - 1)
            return a..(t.endInclusive * fps).roundToInt().coerceIn(a, anzahl - 1)
        }

        /** teile [s], siehe [Schnitt]; null: das ganze Video. Ist nichts ausgewählt, kommt null heraus. */
        fun aus(teile: List<ClosedFloatingPointRange<Double>>?, fps: Double, anzahl: Int): Schnittfolge? =
            if (teile == null) Schnittfolge(listOf(0 until anzahl)) else if (teile.isEmpty()) null else Schnittfolge(teile.map { bilder(it, fps, anzahl) })
    }
}
