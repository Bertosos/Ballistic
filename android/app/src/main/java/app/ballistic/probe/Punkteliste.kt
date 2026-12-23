package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktetafel.hatAufschlag
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Seite
import app.ballistic.kern.Stand
import java.util.Locale

/**
 * Alle Punkte des Videos mit Spielstand und dem Vorschlag, wer gewonnen hat. Antippen zeigt das Ende des Ballwechsels; darunter
 * bestätigt oder berichtigt man den Gewinner. spieleAb: Video ab dieser Zeit [s] zeigen, zeit: gerade gezeigte Zeit.
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class Punkteliste(ctx: Context, val wertung: Wertung, private val spieleAb: (Double) -> Unit, private val zeit: () -> Double, private val beiAenderung: () -> Unit) : LinearLayout(ctx) {
    private val dp = resources.displayMetrics.density
    private val stand = text(13f, GRAU)
    private val pruefen = knopf("Prüfen ▸") { naechsterOffener() }
    private val zeilen = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val rolle = ScrollView(ctx).apply { addView(zeilen) }
    private val felder = ArrayList<View>() // je Punkt seine Zeile
    private var gewaehlt = -1
    private var laeuft = -1

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.rgb(16, 21, 28))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10), 0, 0, 0)
            addView(stand, LayoutParams(0, WRAP_CONTENT, 1f))
            addView(pruefen)
            addView(knopf("⋮") { menue() }.apply { contentDescription = "Mehr zur Punkteliste"; minimumWidth = px(44) })
        })
        addView(rolle, LayoutParams(MATCH_PARENT, 0, 1f))
        baue()
    }

    private fun px(d: Int) = (d * dp).toInt()

    private fun text(groesse: Float, farbe: Int, fett: Boolean = false) = TextView(context).apply {
        textSize = groesse
        setTextColor(farbe)
        if (fett) typeface = Typeface.DEFAULT_BOLD
    }

    private fun knopf(s: String, tu: () -> Unit) = Button(context).apply {
        text = s
        isAllCaps = false
        textSize = 13f
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = px(40)
        setPadding(px(9), 0, px(9), 0)
        setOnClickListener { tu() }
    }

    private fun flaeche(farbe: Int, rand: Int = 0) = GradientDrawable().apply { setColor(farbe); cornerRadius = 6 * dp; if (rand != 0) setStroke(px(2), rand) }

    private fun aendere(tu: () -> Unit) {
        tu()
        baue()
        beiAenderung()
    }

    private fun baue() {
        val alle = wertung.zeilen
        gewaehlt = gewaehlt.coerceAtMost(alle.size - 1)
        val offen = wertung.offen
        stand.text = if (alle.isEmpty()) "Punkte" else if (offen == 0) "${alle.size} Punkte ✓" else "${alle.size} Punkte\n$offen unsicher"
        pruefen.visibility = if (offen > 0) VISIBLE else GONE
        zeilen.removeAllViews()
        felder.clear()
        if (alle.isEmpty()) zeilen.addView(text(14f, HELL).apply {
            text = "In diesem Video wurde kein Aufschlag erkannt.\n\nMit ⋮ kannst du Punkte selbst hinzufügen."
            setPadding(px(10), px(8), px(10), px(8))
        })
        var spiel = -1
        for ((i, z) in alle.withIndex()) {
            val g = z.gewertet
            if (g != null && g.spiel != spiel) {
                spiel = g.spiel
                val letzter = alle.last { it.gewertet?.spiel == spiel }.gewertet!!
                zeilen.addView(text(12f, GRAU, fett = true).apply {
                    text = (if (g.bekannt) "Spiel ${spiel + 1}" else "Spielstand offen") + " · Aufschlag ${Punktzeile.wer(g.seite)}" +
                        if (letzter.bekannt && letzter.nachher.vorbei) " · gewonnen ${Punktzeile.wer(letzter.gewinner)}" else ""
                    setPadding(px(10), px(8), px(6), px(3))
                })
            }
            zeile(i, z).let { felder += it; zeilen.addView(it, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(px(4), px(1), px(4), px(1)) }) }
        }
        faerbe()
    }

    private fun zeile(i: Int, z: Punktzeile) = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(px(8), px(5), px(6), px(5))
        isClickable = true
        contentDescription = "Punkt ${i + 1}"
        setOnClickListener { waehle(i) }
        val g = z.gewertet
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(12f, GRAU).apply { text = "${i + 1}\n${Ergebnis.uhr(z.punkt.t).substringBefore(',')}" }, LayoutParams(px(38), WRAP_CONTENT))
            addView(text(16f, if (g == null) GRAU else Color.WHITE, fett = g != null).apply { text = z.stand }, LayoutParams(0, WRAP_CONTENT, 1f))
            if (g != null) addView(text(14f, farbe(g.gewinner), fett = true).apply { text = "● ${Punktzeile.wer(g.gewinner)}" })
            addView(text(15f, if (z.sicher) GRUEN else GELB, fett = true).apply {
                text = if (z.bestaetigt) "✓" else if (z.sicher) "" else "?"
                gravity = Gravity.CENTER
            }, LayoutParams(px(22), WRAP_CONTENT))
        })
        if (i != gewaehlt) return@apply
        addView(text(12f, HELL).apply {
            text = when {
                g == null -> "Zählt nicht mit."
                z.bestaetigt -> "Von dir angegeben."
                z.punkt.ende.gewinner != g.gewinner -> "Der Ball sprach eher für ${Punktzeile.wer(g.gewinner.andere)}, der Spielstand für ${Punktzeile.wer(g.gewinner)}."
                else -> z.punkt.ende.grund
            }
            setPadding(0, px(3), 0, px(2))
        })
        addView(LinearLayout(context).apply {
            isBaselineAligned = false
            for (s in listOf(Seite.HINTEN, Seite.VORN)) addView(wahl("Punkt ${Punktzeile.wer(s)}", z.angabe?.gewinner == s, farbe(s)) {
                aendere { wertung.setze(z, if (z.angabe?.gewinner == s) null else s) }
            }, LayoutParams(0, px(40), 1f).apply { marginEnd = px(5) })
        })
        addView(LinearLayout(context).apply {
            isBaselineAligned = false
            setPadding(0, px(5), 0, px(2))
            addView(wahl("▶ ganz", false, GRAU) { spieleAb(z.punkt.aufschlaege.first() - 1) }, LayoutParams(0, px(36), 1f).apply { marginEnd = px(5) })
            addView(wahl("▶ Ende", false, GRAU) { zeigeEnde(z) }, LayoutParams(0, px(36), 1f).apply { marginEnd = px(5) })
            addView(wahl(if (z.eigen) "löschen" else "zählt nicht", g == null, GRAU) {
                aendere { if (z.eigen) wertung.loesche(z) else if (g == null) wertung.setze(z, null) else wertung.setze(z, null, zaehlt = false) }
            }, LayoutParams(0, px(36), 1.2f).apply { marginEnd = px(5) })
        })
    }

    /** Schaltfläche mit farbigem Rand; gefüllt, wenn sie gilt. */
    private fun wahl(s: String, gilt: Boolean, farbe: Int, tu: () -> Unit) = Button(context).apply {
        text = if (gilt && farbe != GRAU) "✓ $s" else s
        isAllCaps = false
        textSize = 13f
        maxLines = 1
        setPadding(px(2), 0, px(2), 0)
        stateListAnimator = null
        setTextColor(if (gilt) Color.rgb(16, 21, 28) else Color.WHITE)
        background = flaeche(if (gilt) farbe else Color.TRANSPARENT, farbe)
        setOnClickListener { tu() }
    }

    fun waehle(i: Int) {
        gewaehlt = if (i == gewaehlt) -1 else i
        baue()
        if (gewaehlt < 0) return
        zeige(i)
        zeigeEnde(wertung.zeilen[i])
    }

    /** Die letzten Schläge; bei kurzen Punkten von Anfang an. */
    private fun zeigeEnde(z: Punktzeile) = spieleAb(maxOf(z.punkt.aufschlaege.last() - 1, z.punkt.ende.t - 2.5))

    private fun naechsterOffener() {
        val z = wertung.zeilen
        val i = (z.indices.filter { it > gewaehlt } + z.indices.filter { it <= gewaehlt }).firstOrNull { !z[it].sicher } ?: return
        if (i != gewaehlt) waehle(i) else zeigeEnde(z[i])
    }

    /** Zeile ganz ins Bild rollen, sobald sie ihre Größe hat. */
    private fun zeige(i: Int) = rolle.post {
        val f = felder.getOrNull(i) ?: return@post
        val ziel = if (f.top < rolle.scrollY) f.top - px(24) else if (f.bottom > rolle.scrollY + rolle.height) minOf(f.top - px(24), f.bottom - rolle.height + px(8)).let { maxOf(it, f.bottom - rolle.height) } else return@post
        rolle.smoothScrollTo(0, maxOf(0, ziel))
    }

    /** Beim Öffnen und Abspielen: den Punkt hervorheben, der gerade läuft. */
    fun stelleZeit(t: Double, rollen: Boolean = false) {
        val i = wertung.bei(t)
        if (rollen && i >= 0) zeige(i)
        if (i == laeuft) return
        laeuft = i
        faerbe()
    }

    private fun faerbe() {
        for ((i, f) in felder.withIndex()) f.background = flaeche(if (i == gewaehlt) Color.rgb(38, 48, 62) else Color.TRANSPARENT, if (i == laeuft) Color.rgb(95, 110, 130) else 0)
    }

    private fun menue() {
        val t = zeit()
        val eintraege = arrayOf("Punkt ab ${Ergebnis.uhr(t)} hinzufügen", "Spielstand am Anfang", "Alle meine Angaben verwerfen")
        AlertDialog.Builder(context).setTitle("Punkteliste").setItems(eintraege) { _, i ->
            when (i) {
                0 -> fuegeHinzu(t)
                1 -> waehleAnfang()
                else -> AlertDialog.Builder(context).setMessage("Alle Gewinner, die du angegeben hast, und selbst hinzugefügte Punkte entfernen?")
                    .setPositiveButton("Verwerfen") { _, _ -> aendere { wertung.verwirf() } }.setNegativeButton("Abbrechen", null).show()
            }
        }.show()
    }

    /** Ein Aufschlag wurde nicht erkannt. Am wahrscheinlichsten kommt er vom selben Ende wie der davor, aber von der anderen Hälfte. */
    private fun fuegeHinzu(t: Double) {
        val davor = wertung.zeilen.lastOrNull { it.punkt.t < t }?.punkt
        val seite = davor?.seite ?: Seite.HINTEN
        val haelfte = if (davor?.haelfte == Haelfte.EINSTAND) Haelfte.VORTEIL else Haelfte.EINSTAND
        fun andere(h: Haelfte) = if (h == Haelfte.EINSTAND) Haelfte.VORTEIL else Haelfte.EINSTAND
        val moeglich = listOf(seite to haelfte, seite to andere(haelfte), seite.andere to haelfte, seite.andere to andere(haelfte))
        AlertDialog.Builder(context).setTitle("Aufschlag bei ${Ergebnis.uhr(t)} von …").setItems(moeglich.map { (s, h) ->
            "${Punktzeile.wer(s)}, ${if (h == Haelfte.EINSTAND) "Einstandseite (0:0, 15:15, 40:40)" else "Vorteilseite (15:0, 30:15, Vorteil)"}"
        }.toTypedArray()) { _, i ->
            val (s, h) = moeglich[i]
            val schonDa = wertung.zeilen.indexOfFirst { it.punkt.hatAufschlag(t, s) }
            if (schonDa >= 0) Toast.makeText(context, "Dieser Aufschlag gehört schon zu Punkt ${schonDa + 1}.", Toast.LENGTH_LONG).show()
            else aendere { wertung.fuegeHinzu(t, s, h) }
            gewaehlt = if (schonDa >= 0) schonDa else wertung.zeilen.indexOfFirst { it.eigen && it.punkt.t == t }
            baue()
            zeige(gewaehlt)
        }.show()
    }

    private fun waehleAnfang() {
        val erster = wertung.zeilen.firstOrNull { it.gewertet != null }?.punkt ?: return
        val moeglich = listOf(null) + Stand.ALLE.filter { ((it.auf + it.rueck) % 2 == 0) == (erster.haelfte == Haelfte.EINSTAND) }.sortedBy { it.auf + it.rueck }
        val namen = moeglich.map { if (it == null) "weiß ich nicht" else Punktzeile.text(it, erster.seite) + if (it == Stand(0, 0)) " (Spielbeginn)" else "" }
        AlertDialog.Builder(context).setTitle("Stand vor dem ersten Punkt (Aufschläger zuerst)")
            .setSingleChoiceItems(namen.toTypedArray(), moeglich.indexOf(wertung.anfang)) { d, i -> aendere { wertung.beginneBei(moeglich[i]) }; d.dismiss() }
            .setNegativeButton("Abbrechen", null).show()
    }

    companion object {
        private val GRAU = Color.rgb(150, 162, 178)
        private val HELL = Color.rgb(215, 220, 228)
        private val GRUEN = Color.rgb(90, 210, 110)
        private val GELB = Color.rgb(255, 200, 60)

        fun farbe(s: Seite) = if (s == Seite.VORN) Color.rgb(90, 180, 255) else Color.rgb(255, 160, 70)
    }
}
