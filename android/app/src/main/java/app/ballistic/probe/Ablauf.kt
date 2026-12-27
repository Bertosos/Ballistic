package app.ballistic.probe

import android.content.Context
import android.graphics.Canvas
import app.ballistic.kern.Einschub
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Zeitlupe
import app.ballistic.kern.rundeGanz

/**
 * Ein Stück des neuen Videos: bilder des Originals, eine einlage oder eine karte, die alles verdeckt. bereich: zu welchem es gehört, bei Karten der
 * danach. wischt: Davor wischt es, zur Zeitlupe oder zurück.
 */
internal class Filmstueck(val bereich: Int, val bilder: IntRange? = null, val einlage: Einlage? = null, val karte: Wischkarte? = null, val wischt: Boolean = false) {
    companion object {
        /** Alles in der Reihenfolge, in der es zu sehen ist. bereiche: Bilder des Originals. karten: siehe [Titelkarte.zu], oder keine. */
        fun aus(bereiche: List<IntRange>, einlagen: List<Einlage>, karten: List<List<Wischkarte>>): List<Filmstueck> {
            fun karten(k: Int) = karten.getOrNull(k).orEmpty().map { Filmstueck(k, karte = it) }
            val stellen = einlagen.map { Einschub.Stelle(it.bild, it.nach) }
            return bereiche.flatMapIndexed { k, bereich ->
                val teile = Einschub.plane(listOf(bereich), stellen)
                karten(k) + teile.mapIndexed { i, t ->
                    val wischt = listOfNotNull(t, teile.getOrNull(i - 1)).any { it.bilder == null && einlagen[it.ball].lupe != null }
                    Filmstueck(k, t.bilder, if (t.bilder == null) einlagen[t.ball] else null, wischt = wischt)
                }
            } + karten(bereiche.size)
        }
    }
}

/** Das neue Video für die [Vorschau]: was der [Abspieler] der Reihe nach zeigt und wann [s] es an der Reihe ist. */
internal class Ablauf(ctx: Context, private val e: Ergebnis, val bereiche: List<IntRange>, einlagen: List<Einlage>, karten: List<List<Wischkarte>>) {
    /** beginn [s]: wann ihr erstes Bild an der Reihe ist, nach den Halten. bereich: zu welchem sie gehört. */
    class Teil(val strecke: Strecke, val beginn: Double, val bereich: Int, val einlage: Einlage?, private val fps: Double) {
        val halte = strecke.halte.map { it ?: KnapperBall.DAUER }

        /** Nur Halte: eine Animation oder das, was am Ende steht. */
        val steht = strecke.halte.isNotEmpty() && strecke.bilder.first == strecke.bilder.last
        val dauer = if (steht) 0.0 else (strecke.bilder.last - strecke.bilder.first + 1) / (fps * strecke.tempo)

        fun zeit(bild: Int) = beginn + (bild - strecke.bilder.first) / (fps * strecke.tempo)
        fun bild(zeit: Double) = (strecke.bilder.first + ((zeit - beginn) * fps * strecke.tempo + 1e-6).toInt()).coerceIn(strecke.bilder)
    }

    private val wischer = ArrayList<Pair<Double, Wischkarte>>()
    val teile: List<Teil>
    val strecken get() = teile.map { it.strecke }
    val dauer: Double

    /** Steht am Ende, wenn alles gespielt ist. */
    val schlusskarte = karten.lastOrNull()?.takeIf { karten.size > bereiche.size }?.lastOrNull()

    init {
        val aus = ArrayList<Teil>()
        var zeit = 0.0
        val halte = ArrayList<Double?>()
        fun fertig(bilder: IntRange, tempo: Double, bereich: Int, einlage: Einlage?) {
            aus += Teil(Strecke(bilder, tempo, halte.toList()), zeit, bereich, einlage, e.fps)
            halte.clear()
            zeit += aus.last().dauer
        }
        fun nummer(s: Double) = rundeGanz(s * e.fps).coerceIn(0, e.zeitenUs.size - 1)
        for (x in Filmstueck.aus(bereiche, einlagen, karten)) {
            if (x.wischt) wischer += zeit to Titelkarte.wischer(ctx)
            val lupe = x.einlage?.lupe
            if (x.karte != null) { wischer += zeit to x.karte; halte += x.karte.steht; zeit += x.karte.steht }
            else if (lupe != null) fertig(nummer(lupe.von)..nummer(lupe.bis), Zeitlupe.tempo(e.fps), x.bereich, x.einlage)
            else if (x.bilder != null) fertig(x.bilder, 1.0, x.bereich, null)
            else { halte += null; zeit += KnapperBall.DAUER; aus.last().strecke.bilder.last.let { fertig(it..it, 1.0, x.bereich, x.einlage) } }
        }
        if (halte.isNotEmpty()) aus.last().strecke.bilder.last.let { fertig(it..it, 1.0, bereiche.size - 1, null) }
        teile = aus
        dauer = zeit
    }

    /** film [s]: so weit ist die Animation, die gerade läuft. jetzt [ns]. */
    fun zeit(o: Ort, halt: Halt, film: Double, jetzt: Long): Double {
        val t = teile[o.strecke]
        if (o.bild != t.strecke.bilder.first || halt.nr >= t.halte.size) return t.zeit(o.bild)
        val seit = if (t.strecke.halte[halt.nr] == null) film else if (halt.ab == 0L) 0.0 else (jetzt - halt.ab) / 1e9
        return t.beginn - t.halte.drop(halt.nr).sum() + seit.coerceIn(0.0, t.halte[halt.nr])
    }

    /** Was zu dieser Zeit zu sehen ist; während eines Halts das Bild, vor dem er steht. */
    fun ort(zeit: Double): Ort {
        val k = teile.indexOfFirst { zeit < it.beginn + it.dauer }.let { if (it < 0) teile.size - 1 else it }
        return Ort(k, teile[k].bild(maxOf(zeit, teile[k].beginn)))
    }

    /** Wo in diesem Ablauf zu sehen ist, was bei alt gerade dran war; gibt es das nicht mehr, das nächste Bild danach. */
    fun entspricht(alt: Ablauf, o: Ort): Ort {
        val vorher = alt.teile[o.strecke].einlage
        fun gleich(x: Einlage?) = if (x == null || vorher == null) x === vorher else x.bild == vorher.bild && (x.lupe == null) == (vorher.lupe == null)
        fun finde(passt: (Teil) -> Boolean) = teile.indexOfFirst { !(it.steht && it.einlage == null) && passt(it) }.takeIf { it >= 0 }
        finde { gleich(it.einlage) && o.bild in it.strecke.bilder }?.let { return Ort(it, o.bild) }
        finde { it.einlage == null && o.bild in it.strecke.bilder }?.let { return Ort(it, o.bild) }
        val k = finde { it.einlage == null && it.strecke.bilder.first > o.bild } ?: teile.indexOfLast { it.einlage == null && !it.steht }
        return Ort(k, teile[k].strecke.bilder.let { o.bild.coerceIn(it) })
    }

    /** Titel, Tafeln und Wischer zu dieser Zeit. */
    fun zeichne(c: Canvas, b: Float, h: Float, zeit: Double) = wischer.forEach { (ab, karte) -> karte.zeichne(c, b, h, zeit - ab) }
}
