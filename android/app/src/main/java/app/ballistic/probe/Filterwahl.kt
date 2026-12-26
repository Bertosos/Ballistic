package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import app.ballistic.kern.Abschluss
import app.ballistic.kern.Eroeffnung
import app.ballistic.kern.Lage
import app.ballistic.kern.Punktfilter
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Tempowahl
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.GRUND
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.auswahl
import app.ballistic.probe.Bausteine.faerbe
import app.ballistic.probe.Bausteine.karte
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.nebeneinander
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.schalter
import app.ballistic.probe.Bausteine.text

/** Knöpfe, mit denen man Punkte nach Satz, Spieler, Spielstand und mehr aussucht: im Speichern-Fenster und für die Punkteliste. */
@SuppressLint("ViewConstructor")
class Filterwahl(ctx: Context, w: Wertung, anfang: Punktfilter = Punktfilter(), highlights: Boolean = false, private val beiAenderung: () -> Unit) : LinearLayout(ctx) {
    private var filter = anfang.copy(tempo = null)
    private var tempo: Schnitt.Schlaege? = anfang.tempo?.welche // nur Ballwechsel mit den schnellsten …
    private var tempoAnzahl = anfang.tempo?.anzahl ?: 5
    private var tempoSpieler: Int? = anfang.tempo?.spieler
    private val tempoGenauer: View
    private val tempofilter: View

    /** Bei „Schlag für Schlag“ sucht man die schnellsten Schläge selbst aus, nicht die Ballwechsel dazu. */
    var mitTempo = true
        set(an) { field = an; zeichne() }

    fun filter() = filter.copy(tempo = tempo?.takeIf { mitTempo }?.let { Tempowahl(it, tempoAnzahl, tempoSpieler) })

    init {
        orientation = VERTICAL
        fun setze(f: Punktfilter) { filter = f; beiAenderung() }
        fun reihe(vararg v: View) = LinearLayout(ctx).apply { for (x in v) addView(x, nebeneinander(1f)) }
        fun <T> mehrere(alle: List<T>, an: Set<T>, name: (T) -> String, setze: (Set<T>) -> Unit): View {
            val gewaehlt = LinkedHashSet(an)
            return LinearLayout(ctx).apply {
                isBaselineAligned = false // sonst rutschen Knöpfe mit kleinerer Schrift nach unten und werden abgeschnitten
                for (x in alle) addView(ctx.schalter(name(x)) { b -> b.faerbe(!b.isSelected); if (b.isSelected) gewaehlt += x else gewaehlt -= x; setze(gewaehlt.toSet()) }.apply { faerbe(x in an) },
                    LayoutParams(0, ctx.px(36), name(x).length + 4f).apply { marginEnd = ctx.px(4) })
            }
        }
        val beide = w.reihe.map { w.spieler(it) }
        fun wer(i: Int) = if (i == 0) null else w.reihe[i - 1]
        fun stelle(p: Int?) = if (p == null) 0 else 1 + w.reihe.indexOf(p)
        val saetze = (w.saetze.maxOrNull() ?: 0) + 1

        val erste = listOfNotNull(
            if (saetze > 1) ctx.karte("Satz", ctx.auswahl(listOf("Alle") + List(saetze) { "Satz ${it + 1}" }, filter.satz?.let { it + 1 } ?: 0) { setze(filter.copy(satz = if (it == 0) null else it - 1)) }) else null,
            if (highlights) ctx.karte("Markiert", ctx.auswahl(listOf("Egal", "★ Nur Highlights"), if (filter.favoriten) 1 else 0) { setze(filter.copy(favoriten = it == 1)) }) else null,
        )
        if (erste.isNotEmpty()) addView(reihe(*erste.toTypedArray()))
        if (w.baelle(nurMarkierte = false).isNotEmpty()) addView(ctx.karte("Bälle an der Linie", ctx.auswahl(listOf("Egal", KNAPP), if (filter.knapp) 1 else 0) { setze(filter.copy(knapp = it == 1)) }))
        addView(ctx.karte("Spielstand (auch mehrere)", mehrere(Lage.entries, filter.lagen, { it.text }) { setze(filter.copy(lagen = it)) }))
        addView(reihe(
            ctx.karte("Wer schlägt auf?", ctx.auswahl(listOf("Beide") + beide, stelle(filter.aufschlaeger)) { setze(filter.copy(aufschlaeger = wer(it))) }),
            ctx.karte("Wer gewinnt den Punkt?", ctx.auswahl(listOf("Egal") + beide, stelle(filter.gewinner)) { setze(filter.copy(gewinner = wer(it))) }),
        ))
        addView(ctx.karte("Aufschlag (auch mehrere)", mehrere(Eroeffnung.entries, filter.eroeffnungen, { it.text }) { setze(filter.copy(eroeffnungen = it)) }))
        addView(ctx.karte("Ende des Punkts (auch mehrere)", mehrere(listOf(Abschluss.WINNER, Abschluss.FEHLER), filter.abschluesse, { "Mit ${it.text}" }) { setze(filter.copy(abschluesse = it)) }))
        addView(ctx.karte("Länge des Ballwechsels", ctx.auswahl(LAENGEN.map { it.first }, LAENGEN.indexOfFirst { it.second == filter.abSchlaege && it.third == filter.laengste }) { setze(filter.copy(abSchlaege = LAENGEN[it].second, laengste = LAENGEN[it].third)) }))
        tempoGenauer = reihe(
            ctx.karte("Wer schlägt sie?", ctx.auswahl(listOf("Beide") + beide, stelle(tempoSpieler)) { tempoSpieler = wer(it); beiAenderung() }),
            ctx.karte("Wie viele?", ctx.auswahl(ANZAHLEN.map { if (it == 1) "Nur 1" else "Top $it" }, ANZAHLEN.indexOf(tempoAnzahl)) { tempoAnzahl = ANZAHLEN[it]; beiAenderung() }),
        )
        tempofilter = LinearLayout(ctx).apply {
            orientation = VERTICAL
            addView(ctx.karte("Nur Ballwechsel mit den schnellsten …", ctx.auswahl(TEMPO.map { if (it == null) "Egal" else "Tempo ${it.text}" }, TEMPO.indexOf(tempo)) { tempo = TEMPO[it]; zeichne(); beiAenderung() }))
            addView(tempoGenauer)
        }
        addView(tempofilter)
        addView(ctx.text(11f, GRAU, "Druckpunkt heißt: 0:30, 15:30, 30:30, Einstand, jeder Breakball und jeder Punkt im Tiebreak. Die Schläge eines Ballwechsels sind ungefähr gezählt, mit dem Aufschlag. Das Tempo ist bei 30 Bildern je Sekunde auf etwa 10 % genau, ~ heißt geschätzt.")
            .apply { setPadding(ctx.px(6), ctx.px(2), ctx.px(6), ctx.px(4)) })
        zeichne()
    }

    private fun zeichne() {
        tempofilter.visibility = if (mitTempo) VISIBLE else GONE
        tempoGenauer.visibility = if (tempo != null) VISIBLE else GONE
    }

    companion object {
        /** Beschriftung, mindestens so viele Schläge, nur so viele der längsten. */
        private val LAENGEN = listOf<Triple<String, Int, Int?>>(
            Triple("Alle", 0, null), Triple("ab 5 Schlägen", 5, null), Triple("ab 9 Schlägen", 9, null), Triple("10 längste", 0, 10), Triple("5 längste", 0, 5), Triple("Der längste", 0, 1),
        )

        /** Beschriftung, nur so viele der schnellsten Schläge. */
        val SCHNELLSTE = listOf<Pair<String, Int?>>("Alle" to null, "10 schnellste" to 10, "5 schnellste" to 5, "Der schnellste" to 1)
        private const val KNAPP = "Knapper Ball"
        private val ANZAHLEN = SCHNELLSTE.mapNotNull { it.second }
        private val TEMPO = listOf(null, Schnitt.Schlaege.AUFSCHLAG, Schnitt.Schlaege.VORHAND, Schnitt.Schlaege.RUECKHAND)

        fun schlagname(s: Schnitt.Schlaege) = if (s == Schnitt.Schlaege.ALLE) "Schläge" else s.text

        /** Etwa „5 schnellste Aufschlag Anna“. */
        fun tempo(w: Wertung, t: Tempowahl) = SCHNELLSTE.first { it.second == t.anzahl }.first + " ${schlagname(t.welche)}" + (t.spieler?.let { " ${w.spieler(it)}" } ?: "")

        /** Was der Filter verlangt, in Worten; leer: alle Punkte. */
        fun worte(w: Wertung, f: Punktfilter) = listOfNotNull(
            f.satz?.let { "Satz ${it + 1}" }, if (f.favoriten) "Highlights" else null, if (f.knapp) KNAPP else null, f.aufschlaeger?.let { "Aufschlag ${w.spieler(it)}" }, f.gewinner?.let { "Punkt ${w.spieler(it)}" },
            *f.lagen.map { it.text }.toTypedArray(), *f.eroeffnungen.map { it.text }.toTypedArray(), *f.abschluesse.map { it.text }.toTypedArray(),
            LAENGEN.first { it.second == f.abSchlaege && it.third == f.laengste }.first.takeIf { it != "Alle" },
            f.tempo?.let { tempo(w, it) },
        )

        /** Fragt, welche Punkte die Punkteliste zeigen und der Player durchgehen soll. fertig: null heißt alle. */
        fun frage(ctx: Context, w: Wertung, bisher: Punktfilter?, fertig: (Punktfilter?) -> Unit): Dialog = with(ctx) {
            val dialog = Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
            val gezaehlt = w.zeilen.count { it.gewertet != null }
            val stand = text(13f, GRAU, "")
            lateinit var los: Button
            lateinit var wahl: Filterwahl
            fun zeichne() {
                val n = w.finde(wahl.filter()).size
                stand.text = if (n == 0) "Dazu gibt es in diesem Video nichts." else "$n von $gezaehlt Punkten" + if (w.offen > 0) " (${w.offen} noch unsicher)" else ""
                stand.setTextColor(if (n == 0) GELB else HELL)
                los.isEnabled = n > 0
                los.alpha = if (n > 0) 1f else 0.4f
            }
            fun schluss(f: Punktfilter?) { dialog.dismiss(); fertig(f) }
            los = knopf("▶ Durchgehen") { schluss(wahl.filter().takeIf { it != Punktfilter() }) }.apply { faerbe(true); stateListAnimator = null; minimumHeight = px(36); minHeight = px(36) }
            wahl = Filterwahl(ctx, w, bisher ?: Punktfilter(), highlights = true) { zeichne() }.apply { setPadding(px(12), 0, px(12), px(8)) }
            dialog.setContentView(LinearLayout(ctx).apply {
                orientation = VERTICAL
                setBackgroundColor(GRUND)
                haltAbstand()
                addView(LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(18), px(4), px(12), px(2))
                    addView(LinearLayout(ctx).apply {
                        orientation = VERTICAL
                        addView(text(16f, HELL, "Welche Punkte?", fett = true))
                        addView(stand)
                    }, nebeneinander(1f))
                    addView(knopf("Abbrechen") { dialog.dismiss() })
                    if (bisher != null) addView(knopf("Alle zeigen") { schluss(null) })
                    addView(los, LayoutParams(WRAP_CONTENT, px(36)))
                })
                addView(ScrollView(ctx).apply { addView(wahl) }, LayoutParams(MATCH_PARENT, 0, 1f))
            })
            zeichne()
            dialog.show()
            dialog
        }
    }
}
