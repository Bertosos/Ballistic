package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.media.AudioManager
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
import app.ballistic.kern.Schnellschlag
import app.ballistic.kern.Schnellste
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Schnittfolge
import app.ballistic.kern.Schnittregel
import app.ballistic.kern.Tempowahl
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.GRUND
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.auswahl
import app.ballistic.probe.Bausteine.faerbe
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.nebeneinander
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.schalter
import app.ballistic.probe.Bausteine.text
import kotlin.math.roundToInt

/** Fragt, was vom Video gespeichert wird: alles, Punkt für Punkt oder Schlag für Schlag, mit wie viel davor und danach. Daneben läuft die [Vorschau]. */
@SuppressLint("SetTextI18n")
object Exportfenster {
    /** teile: null heißt das ganze Video. zusatz: Ende des Dateinamens. */
    class Wahl(val teile: List<ClosedFloatingPointRange<Double>>?, val zusatz: String, val anzeige: Anzeige)

    private const val PUNKTE = 0
    private const val SCHLAEGE = 1
    private const val GANZ = 2

    private const val ALLE = 0
    private const val HIGHLIGHTS = 1
    private const val FILTER = 2

    /** Beschriftung, mindestens so viele Schläge, nur so viele der längsten. */
    private val LAENGEN = listOf<Triple<String, Int, Int?>>(
        Triple("Alle", 0, null), Triple("ab 5 Schlägen", 5, null), Triple("ab 9 Schlägen", 9, null), Triple("10 längste", 0, 10), Triple("5 längste", 0, 5), Triple("Der längste", 0, 1),
    )

    /** Beschriftung, nur so viele der schnellsten Schläge. */
    private val SCHNELLSTE = listOf<Pair<String, Int?>>("Alle" to null, "10 schnellste" to 10, "5 schnellste" to 5, "Der schnellste" to 1)
    private val ANZAHLEN = SCHNELLSTE.mapNotNull { it.second }
    private val TEMPO = listOf(null, Schnitt.Schlaege.AUFSCHLAG, Schnitt.Schlaege.VORHAND, Schnitt.Schlaege.RUECKHAND)
    /** Mehr Tempi passen nicht in die Zeile. */
    private const val MAX_TEMPI = 5

    private fun schlagname(s: Schnitt.Schlaege) = if (s == Schnitt.Schlaege.ALLE) "Schläge" else s.text

    /** Für den Dateinamen, etwa „5 schnellste Aufschlag Anna“. */
    private fun tempo(w: Wertung, t: Tempowahl) = SCHNELLSTE.first { it.second == t.anzahl }.first + " ${schlagname(t.welche)}" + (t.spieler?.let { " ${w.spieler(it)}" } ?: "")

    /** Die Tempi für die Zeile unter den Knöpfen; ~ heißt wie in der Statistik: geschätzt. */
    private fun tempi(s: List<Schnellschlag>) = if (s.isEmpty()) "" else
        " Tempo: " + s.take(MAX_TEMPI).joinToString(", ") { "${if (it.geschaetzt) "~" else ""}${it.kmh.roundToInt()}" } + (if (s.size > MAX_TEMPI) " …" else "") + " km/h."

    /** Für den Dateinamen. */
    private fun name(w: Wertung, f: Punktfilter) = listOfNotNull(
        f.satz?.let { "Satz ${it + 1}" }, f.aufschlaeger?.let { "Aufschlag ${w.spieler(it)}" }, f.gewinner?.let { "Punkt ${w.spieler(it)}" },
        *f.lagen.map { it.text }.toTypedArray(), *f.eroeffnungen.map { it.text }.toTypedArray(), *f.abschluesse.map { it.text }.toTypedArray(),
        LAENGEN.first { it.second == f.abSchlaege && it.third == f.laengste }.first.takeIf { it != "Alle" },
        f.tempo?.let { tempo(w, it) },
    ).joinToString(" ").ifEmpty { "Auswahl" }.take(80)

    private fun merker(ctx: Context) = ctx.getSharedPreferences("export", Context.MODE_PRIVATE)

    /** So, wie zuletzt gewählt; gilt auch für „Clip“ in der Punkteliste. */
    fun regel(ctx: Context) = merker(ctx).run { Schnittregel(getInt("vorlauf", 2).toDouble(), getInt("nachlauf", 2).toDouble(), getBoolean("fehlaufschlaege", true)) }

    fun uhr(s: Double) = s.roundToInt().let { "%d:%02d".format(it / 60, it % 60) }

    /** Die große Vorschau schließt sich mit „Zurück“ zuerst selbst. */
    private class Fenster(ctx: Context) : Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen) {
        lateinit var vorschau: Vorschau

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        @SuppressLint("GestureBackNavigation")
        override fun onBackPressed() { if (vorschau.gross) vorschau.gross = false else super.onBackPressed() }
    }

    /** punkt: Nummer des Punkts, der gerade zu sehen ist, oder -1. */
    fun zeige(ctx: Context, e: Ergebnis, w: Wertung, bisher: Anzeige, punkt: Int, speichere: (Wahl) -> Unit): Dialog = with(ctx) {
        val merker = merker(ctx)
        val dialog = Fenster(ctx)
        dialog.volumeControlStream = AudioManager.STREAM_MUSIC // die Lautstärketasten gelten der Vorschau
        val anzeige = bisher.kopie()
        val gezaehlt = w.zeilen.indices.filter { w.zeilen[it].gewertet != null }
        val favoriten = w.favoriten
        val hatPunkte = gezaehlt.isNotEmpty()
        var filter = Punktfilter()
        var tempo: Schnitt.Schlaege? = null // nur Ballwechsel mit den schnellsten …
        var tempoAnzahl = 5
        var tempoSpieler: Int? = null
        var art = if (hatPunkte) merker.getInt("art", PUNKTE) else GANZ
        // Bei „Schlag für Schlag“ sucht schnellste die Schläge selbst aus
        fun filter() = filter.copy(tempo = tempo?.takeIf { art == PUNKTE }?.let { Tempowahl(it, tempoAnzahl, tempoSpieler) })
        val welche = listOfNotNull<Pair<String, () -> List<Int>?>>(
            "Alle ${gezaehlt.size}" to { null }, "★ Highlights ${favoriten.size}" to { favoriten }, "Filter" to { w.finde(filter()) }, if (punkt >= 0) "Nur Punkt ${punkt + 1}" to { listOf(punkt) } else null,
        )

        var auswahl = 0
        var spieler: Int? = null
        var schlaege = Schnitt.Schlaege.ALLE
        var schnellste: Int? = null
        var regel = regel(ctx)

        fun teile() = when (art) {
            PUNKTE -> Schnitt.ohnePausen(w.zeilen, e.ball, e.dauer, regel, welche[auswahl].second())
            SCHLAEGE -> Schnitt.schlaege(w.zeilen, e.ball, e.dauer, regel, spieler, welche[auswahl].second(), schlaege, w.linkshaender, schnellste)
            else -> null
        }
        fun schlagname() = schnellste?.let { tempo(w, Tempowahl(schlaege, it)) } ?: schlagname(schlaege)
        fun zusatz() = when {
            art == GANZ -> "ballistic"
            auswahl == ALLE -> if (art == PUNKTE) "ohne Pausen" else schlagname()
            else -> when (auswahl) { HIGHLIGHTS -> "Highlights"; FILTER -> name(w, filter()); else -> "Punkt ${punkt + 1}" } + if (art == SCHLAEGE) " ${schlagname()}" else ""
        } + if (art == SCHLAEGE && spieler != null) " ${w.spieler(spieler!!)}" else ""

        val stand = text(13f, GRAU, "").apply { gravity = Gravity.CENTER; setPadding(px(18), px(2), px(18), px(4)) }
        val nurTeile = ArrayList<View>() // gilt nicht für das ganze Video
        val nurSchlaege = ArrayList<View>()
        val nurFilter = ArrayList<View>()
        val nurTempo = ArrayList<View>()
        lateinit var speichern: Button
        lateinit var tempofilter: View
        val neben = ArrayList<View>() // macht der großen Vorschau Platz
        val vorschau = Vorschau(ctx, e, w, anzeige) { gross -> neben.forEach { it.visibility = if (gross) View.GONE else View.VISIBLE } }
        dialog.vorschau = vorschau

        fun zeichne() {
            nurTeile.forEach { it.visibility = if (art == GANZ) View.GONE else View.VISIBLE }
            nurSchlaege.forEach { it.visibility = if (art == SCHLAEGE) View.VISIBLE else View.GONE }
            nurFilter.forEach { it.visibility = if (art != GANZ && auswahl == FILTER) View.VISIBLE else View.GONE }
            nurTempo.forEach { it.visibility = if (art == PUNKTE && tempo != null) View.VISIBLE else View.GONE }
            tempofilter.visibility = if (art == PUNKTE) View.VISIBLE else View.GONE
            val t = teile()
            val punkte = welche[auswahl].second()
            val schnell = when {
                art == SCHLAEGE && schnellste != null -> Schnellste.finde(w.zeilen, e.ball, schlaege, schnellste!!, spieler, punkte, w.linkshaender)
                art == PUNKTE && auswahl == FILTER -> filter().tempo(w.zeilen, punkte!!, e.ball, w.linkshaender)
                else -> emptyList()
            }
            val dauer = t?.sumOf { it.endInclusive - it.start } ?: e.dauer
            val leer = t != null && t.isEmpty()
            vorschau.zeige(Schnittfolge.aus(t, e.fps, e.zeitenUs.size))
            speichern.isEnabled = !leer
            speichern.alpha = if (leer) 0.4f else 1f
            speichern.text = if (leer) "Speichern" else "Speichern (${uhr(dauer)})"
            stand.setTextColor(if (leer) GELB else GRAU)
            stand.text = when {
                leer && auswahl == HIGHLIGHTS && favoriten.isEmpty() -> "Noch kein Highlight. Markiere einen Ballwechsel im Player mit „☆ Highlight“."
                leer -> "Dazu gibt es in diesem Video nichts."
                t == null -> "Das ganze Video, ${uhr(e.dauer)}."
                else -> (if (auswahl == FILTER) "${punkte!!.size} von ${gezaehlt.size} Punkten${if (w.offen > 0) " (${w.offen} noch unsicher, siehe Punkteliste)" else ""}: " else "") + "${t.size} ${if (t.size == 1) "Abschnitt" else "Abschnitte"}, zusammen ${uhr(dauer)} von ${uhr(e.dauer)}." + tempi(schnell)
            }
        }

        fun karte(titel: String, inhalt: View) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), px(5), px(6), px(2))
            addView(text(13f, HELL, titel, fett = true).apply { setPadding(0, 0, 0, px(5)) })
            addView(inhalt, LinearLayout.LayoutParams(MATCH_PARENT, px(36)))
        }
        fun reihe(vararg v: View) = LinearLayout(ctx).apply { for (x in v) addView(x, nebeneinander(1f)) }
        fun an(s: String, gilt: Boolean, tu: (Boolean) -> Unit) = schalter(s) { b -> b.faerbe(!b.isSelected); tu(b.isSelected); zeichne() }.apply { faerbe(gilt) }

        fun <T> mehrere(alle: List<T>, name: (T) -> String, setze: (Set<T>) -> Unit): View {
            val gewaehlt = LinkedHashSet<T>()
            return LinearLayout(ctx).apply {
                isBaselineAligned = false // sonst rutschen Knöpfe mit kleinerer Schrift nach unten und werden abgeschnitten
                for (x in alle) addView(an(name(x), false) { if (it) gewaehlt += x else gewaehlt -= x; setze(gewaehlt.toSet()) }, LinearLayout.LayoutParams(0, px(36), name(x).length + 4f).apply { marginEnd = px(4) })
            }
        }
        val beide = w.reihe.map { w.spieler(it) }
        fun wer(i: Int) = if (i == 0) null else w.reihe[i - 1]
        val saetze = (w.saetze.maxOrNull() ?: 0) + 1

        val sekunden = listOf("0", "1", "2", "3", "4")
        val inhalt = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), 0, px(12), px(8))
            addView(karte("Welche Ballwechsel?", auswahl(welche.map { it.first }) { auswahl = it; zeichne() }).also { nurTeile += it })
            addView(karte("Wessen Schläge?", auswahl(listOf("Beide") + beide) { spieler = wer(it); zeichne() }).also { nurSchlaege += it })
            addView(karte("Welche Schläge?", auswahl(Schnitt.Schlaege.entries.map { it.text }) { schlaege = Schnitt.Schlaege.entries[it]; zeichne() }).also { nurSchlaege += it })
            addView(karte("Nur die schnellsten? (nur mit verlässlichem Tempo)", auswahl(SCHNELLSTE.map { it.first }) { schnellste = SCHNELLSTE[it].second; zeichne() }).also { nurSchlaege += it })
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                if (saetze > 1) addView(karte("Satz", auswahl(listOf("Alle") + List(saetze) { "Satz ${it + 1}" }) { filter = filter.copy(satz = if (it == 0) null else it - 1); zeichne() }))
                addView(reihe(
                    karte("Wer schlägt auf?", auswahl(listOf("Beide") + beide) { filter = filter.copy(aufschlaeger = wer(it)); zeichne() }),
                    karte("Wer gewinnt den Punkt?", auswahl(listOf("Egal") + beide) { filter = filter.copy(gewinner = wer(it)); zeichne() }),
                ))
                addView(karte("Spielstand (auch mehrere)", mehrere(Lage.entries, { it.text }) { filter = filter.copy(lagen = it) }))
                addView(karte("Aufschlag (auch mehrere)", mehrere(Eroeffnung.entries, { it.text }) { filter = filter.copy(eroeffnungen = it) }))
                addView(karte("Ende des Punkts (auch mehrere)", mehrere(listOf(Abschluss.WINNER, Abschluss.FEHLER), { "Mit ${it.text}" }) { filter = filter.copy(abschluesse = it) }))
                addView(karte("Länge des Ballwechsels", auswahl(LAENGEN.map { it.first }) { filter = filter.copy(abSchlaege = LAENGEN[it].second, laengste = LAENGEN[it].third); zeichne() }))
                tempofilter = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(karte("Nur Ballwechsel mit den schnellsten …", auswahl(TEMPO.map { if (it == null) "Egal" else "Tempo ${it.text}" }) { tempo = TEMPO[it]; zeichne() }))
                    addView(reihe(
                        karte("Wer schlägt sie?", auswahl(listOf("Beide") + beide) { tempoSpieler = wer(it); zeichne() }),
                        karte("Wie viele?", auswahl(ANZAHLEN.map { if (it == 1) "Nur 1" else "Top $it" }, ANZAHLEN.indexOf(tempoAnzahl)) { tempoAnzahl = ANZAHLEN[it]; zeichne() }),
                    ).also { nurTempo += it })
                }
                addView(tempofilter)
                addView(text(11f, GRAU, "Druckpunkt heißt: 0:30, 15:30, 30:30, Einstand, jeder Breakball und jeder Punkt im Tiebreak. Die Schläge eines Ballwechsels sind ungefähr gezählt, mit dem Aufschlag. Das Tempo ist bei 30 Bildern je Sekunde auf etwa 10 % genau, ~ heißt geschätzt.")
                    .apply { setPadding(px(6), px(2), px(6), px(4)) })
            }.also { nurFilter += it })
            addView(reihe(
                karte("Beginn: Sekunden vorher", auswahl(sekunden, regel.vorlauf.toInt()) { regel = regel.copy(vorlauf = it.toDouble()); zeichne() }),
                karte("Ende: Sekunden danach", auswahl(sekunden, regel.nachlauf.toInt()) { regel = regel.copy(nachlauf = it.toDouble()); zeichne() }),
            ).also { nurTeile += it })
            addView(karte("Aufschlagfehler", an("Verpasste erste Aufschläge zeigen", regel.fehlaufschlaege) { regel = regel.copy(fehlaufschlaege = it) }).also { nurTeile += it })
            addView(karte("Einblenden", LinearLayout(ctx).apply {
                isBaselineAligned = false
                for ((name, gilt, setze) in listOf<Triple<String, Boolean, (Boolean) -> Unit>>(
                    Triple("Spielstand", anzeige.stand) { anzeige.stand = it }, Triple("Platzkarte", anzeige.karte) { anzeige.karte = it }, Triple("Ballspur", anzeige.spur) { anzeige.spur = it },
                    Triple("Platzlinien", anzeige.linien) { anzeige.linien = it }, Triple("In/Out", anzeige.inOut) { anzeige.inOut = it },
                )) addView(an(name, gilt, setze), LinearLayout.LayoutParams(0, px(36), 1f).apply { marginEnd = px(4) })
            }))
        }
        speichern = knopf("Speichern") {
            merker.edit().putInt("vorlauf", regel.vorlauf.toInt()).putInt("nachlauf", regel.nachlauf.toInt()).putBoolean("fehlaufschlaege", regel.fehlaufschlaege)
                .apply { if (hatPunkte) putInt("art", art) }.apply()
            vorschau.beende()
            dialog.dismiss()
            speichere(Wahl(teile(), zusatz(), anzeige))
        }.apply { faerbe(true); stateListAnimator = null; minimumHeight = px(36); minHeight = px(36) }
        dialog.setContentView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(GRUND)
            haltAbstand()
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(18), px(2), px(12), 0)
                if (hatPunkte) addView(auswahl(listOf("Punkt für Punkt", "Schlag für Schlag", "Ganzes Video"), art) { art = it; zeichne() }, nebeneinander(1f))
                else addView(text(16f, HELL, "Video speichern", fett = true), nebeneinander(1f))
                addView(knopf("Abbrechen") { dialog.dismiss() })
                addView(speichern, LinearLayout.LayoutParams(WRAP_CONTENT, px(36)))
            }.also { neben += it })
            addView(stand.also { neben += it })
            addView(LinearLayout(ctx).apply {
                addView(ScrollView(ctx).apply { addView(inhalt) }.also { neben += it }, LinearLayout.LayoutParams(0, MATCH_PARENT, 4f))
                addView(vorschau, LinearLayout.LayoutParams(0, MATCH_PARENT, 3f))
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        zeichne()
        dialog.show()
        dialog
    }
}
