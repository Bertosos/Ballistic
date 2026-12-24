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
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Schnittregel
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

/** Fragt, was vom Video gespeichert wird: alles, Punkt für Punkt oder Schlag für Schlag, mit wie viel davor und danach. */
@SuppressLint("SetTextI18n")
object Exportfenster {
    /** teile: null heißt das ganze Video. zusatz: Ende des Dateinamens. */
    class Wahl(val teile: List<ClosedFloatingPointRange<Double>>?, val zusatz: String, val anzeige: Anzeige)

    private const val PUNKTE = 0
    private const val SCHLAEGE = 1
    private const val GANZ = 2

    private fun merker(ctx: Context) = ctx.getSharedPreferences("export", Context.MODE_PRIVATE)

    /** So, wie zuletzt gewählt; gilt auch für „Clip“ in der Punkteliste. */
    fun regel(ctx: Context) = merker(ctx).run { Schnittregel(getInt("vorlauf", 2).toDouble(), getInt("nachlauf", 2).toDouble(), getBoolean("fehlaufschlaege", true)) }

    fun uhr(s: Double) = s.roundToInt().let { "%d:%02d".format(it / 60, it % 60) }

    /** punkt: Nummer des Punkts, der gerade zu sehen ist, oder -1. */
    fun zeige(ctx: Context, e: Ergebnis, w: Wertung, bisher: Anzeige, punkt: Int, speichere: (Wahl) -> Unit): Dialog = with(ctx) {
        val merker = merker(ctx)
        val dialog = Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        val anzeige = bisher.kopie()
        val gezaehlt = w.zeilen.indices.filter { w.zeilen[it].gewertet != null }
        val favoriten = w.favoriten
        val hatPunkte = gezaehlt.isNotEmpty()
        val welche = listOfNotNull("Alle ${gezaehlt.size}" to null, "★ Highlights ${favoriten.size}" to favoriten, if (punkt >= 0) "Nur Punkt ${punkt + 1}" to listOf(punkt) else null)

        var art = if (hatPunkte) merker.getInt("art", PUNKTE) else GANZ
        var auswahl = 0
        var spieler: Int? = null
        var regel = regel(ctx)

        fun teile() = when (art) {
            PUNKTE -> Schnitt.ohnePausen(w.zeilen, e.ball, e.dauer, regel, welche[auswahl].second)
            SCHLAEGE -> Schnitt.schlaege(w.zeilen, e.ball, e.dauer, regel, spieler, welche[auswahl].second)
            else -> null
        }
        fun zusatz() = when {
            art == GANZ -> "ballistic"
            auswahl == 0 -> if (art == PUNKTE) "ohne Pausen" else "Schläge"
            else -> (if (auswahl == 1) "Highlights" else "Punkt ${punkt + 1}") + if (art == SCHLAEGE) " Schläge" else ""
        } + if (art == SCHLAEGE && spieler != null) " ${w.spieler(spieler!!)}" else ""

        val stand = text(13f, GRAU, "").apply { gravity = Gravity.CENTER; setPadding(px(8), px(8), px(8), px(8)) }
        val nurTeile = ArrayList<View>() // gilt nicht für das ganze Video
        val nurSchlaege = ArrayList<View>()
        lateinit var speichern: Button

        fun zeichne() {
            nurTeile.forEach { it.visibility = if (art == GANZ) View.GONE else View.VISIBLE }
            nurSchlaege.forEach { it.visibility = if (art == SCHLAEGE) View.VISIBLE else View.GONE }
            val t = teile()
            val dauer = t?.sumOf { it.endInclusive - it.start } ?: e.dauer
            val leer = t != null && t.isEmpty()
            speichern.isEnabled = !leer
            speichern.alpha = if (leer) 0.4f else 1f
            speichern.text = if (leer) "Speichern" else "Speichern (${uhr(dauer)})"
            stand.setTextColor(if (leer) GELB else GRAU)
            stand.text = when {
                leer && auswahl == 1 && favoriten.isEmpty() -> "Noch kein Highlight. Markiere einen Ballwechsel im Player mit „☆ Highlight“."
                leer -> "Dazu gibt es in diesem Video nichts."
                t == null -> "Das ganze Video, ${uhr(e.dauer)}."
                else -> "${t.size} ${if (t.size == 1) "Abschnitt" else "Abschnitte"}, zusammen ${uhr(dauer)} von ${uhr(e.dauer)}."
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

        val sekunden = listOf("0", "1", "2", "3", "4")
        val inhalt = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), 0, px(12), px(8))
            addView(reihe(
                karte("Welche Ballwechsel?", auswahl(welche.map { it.first }) { auswahl = it; zeichne() }),
                karte("Wessen Schläge?", auswahl(listOf("Beide") + w.reihe.map { w.spieler(it) }) { spieler = if (it == 0) null else w.reihe[it - 1]; zeichne() }).also { nurSchlaege += it },
            ).also { nurTeile += it })
            addView(reihe(
                karte("Beginn: Sekunden vorher", auswahl(sekunden, regel.vorlauf.toInt()) { regel = regel.copy(vorlauf = it.toDouble()); zeichne() }),
                karte("Ende: Sekunden danach", auswahl(sekunden, regel.nachlauf.toInt()) { regel = regel.copy(nachlauf = it.toDouble()); zeichne() }),
            ).also { nurTeile += it })
            addView(reihe(
                karte("Aufschlagfehler", an("Verpasste erste Aufschläge zeigen", regel.fehlaufschlaege) { regel = regel.copy(fehlaufschlaege = it) }).also { nurTeile += it },
                stand,
            ).apply { gravity = Gravity.CENTER_VERTICAL })
            addView(karte("Einblenden", LinearLayout(ctx).apply {
                for ((name, gilt, setze) in listOf<Triple<String, Boolean, (Boolean) -> Unit>>(
                    Triple("Spielstand", anzeige.stand) { anzeige.stand = it }, Triple("Platzkarte", anzeige.karte) { anzeige.karte = it }, Triple("Ballspur", anzeige.spur) { anzeige.spur = it },
                    Triple("Platzlinien", anzeige.linien) { anzeige.linien = it }, Triple("In/Out", anzeige.inOut) { anzeige.inOut = it },
                )) addView(an(name, gilt, setze), LinearLayout.LayoutParams(0, px(36), 1f).apply { marginEnd = px(4) })
            }))
        }
        speichern = knopf("Speichern") {
            merker.edit().putInt("vorlauf", regel.vorlauf.toInt()).putInt("nachlauf", regel.nachlauf.toInt()).putBoolean("fehlaufschlaege", regel.fehlaufschlaege)
                .apply { if (hatPunkte) putInt("art", art) }.apply()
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
            })
            addView(ScrollView(ctx).apply { addView(inhalt) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        zeichne()
        dialog.show()
        dialog
    }
}
