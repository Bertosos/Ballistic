package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.ballistic.kern.Abschluss
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktetafel.hatAufschlag
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Seite
import app.ballistic.kern.Stand
import java.util.Locale

/**
 * Alle Punkte des Videos mit Spielstand und dem Vorschlag, wer gewonnen hat. Antippen zeigt das Ende des Ballwechsels; darunter
 * bestätigt oder berichtigt man den Gewinner. spieleAb: Video ab dieser Zeit [s] zeigen, zeit: gerade gezeigte Zeit, clip: diesen
 * Punkt als eigenes Video speichern.
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class Punkteliste(ctx: Context, val wertung: Wertung, private val spieleAb: (Double) -> Unit, private val zeit: () -> Double, private val clip: (Int) -> Unit, private val beiAenderung: () -> Unit) : LinearLayout(ctx) {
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
        setBackgroundColor(GRUND)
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
        val zahl = alle.count { it.gewertet != null }.let { "$it ${if (it == 1) "Punkt" else "Punkte"}" }
        stand.text = if (alle.isEmpty()) "Punkte" else if (offen == 0) "$zahl ✓" else "$zahl\n$offen unsicher"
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
                val ende = alle.last { it.gewertet?.spiel == spiel }
                zeilen.addView(text(12f, GRAU, fett = true).apply {
                    text = (if (z.wechsel) "⇄ Seitenwechsel\n" else "") + (if (g.bekannt) "Spiel ${spiel + 1}" else "Spielstand offen") + " · Aufschlag ${wertung.wer(z, g.seite)}" +
                        if (ende.gewertet!!.let { it.bekannt && it.nachher.vorbei }) " · gewonnen ${wertung.wer(ende, ende.gewertet!!.gewinner)}" else ""
                    setPadding(px(10), px(8), px(6), px(3))
                })
            }
            if (z.fehltDavor > 0) zeilen.addView(text(12f, GELB).apply {
                text = wertung.fehlt(z) + ". Such ihn im Video und füge ihn mit ⋮ hinzu."
                setPadding(px(10), px(4), px(6), px(4))
            })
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
            addView(text(12f, GRAU).apply { text = "${i + 1}${if (z.favorit) " ★" else ""}\n${Ergebnis.uhr(z.punkt.t).substringBefore(',')}"; if (z.favorit) setTextColor(GELB) }, LayoutParams(px(38), WRAP_CONTENT))
            val tafel = wertung.tafelNach(i)
            if (g == null || tafel == null) {
                addView(text(15f, GRAU).apply { text = z.stand; minHeight = px(36); gravity = Gravity.CENTER_VERTICAL }, LayoutParams(0, WRAP_CONTENT, 1f))
                if (!z.sicher) addView(text(14f, GELB, fett = true).apply { text = "?"; gravity = Gravity.CENTER }, LayoutParams(px(22), WRAP_CONTENT))
                return@apply
            }
            addView(Tafelansicht(context, tafel, ZEILE_DP * dp), LayoutParams(0, WRAP_CONTENT, 1f))
            // Das Zeichen steht neben dem Gewinner des Punkts
            addView(text(14f, if (z.bestaetigt) GRUEN else if (z.sicher) HELL else GELB, fett = true).apply {
                text = if (z.bestaetigt) "✓" else if (z.sicher) "◂" else "?"
                gravity = Gravity.CENTER
            }, LayoutParams(px(22), px(ZEILE_DP)).apply { gravity = if (tafel[0].matt) Gravity.BOTTOM else Gravity.TOP })
        })
        if (i != gewaehlt) return@apply
        addView(text(12f, HELL).apply {
            text = when {
                z.verworfen -> "Dieser Aufschlag passt nicht zum Spielstand, wohl ein Fehlalarm. War es doch ein Punkt, tippe an, wer ihn gewonnen hat."
                g == null -> "Zählt nicht mit."
                z.bestaetigt -> "Punkt ${wertung.wer(z, g.gewinner)}, von dir angegeben."
                z.punkt.ende.gewinner != g.gewinner -> "Der Ball sprach eher für ${wertung.wer(z, g.gewinner.andere)}, der Spielstand für ${wertung.wer(z, g.gewinner)}."
                else -> "Punkt ${wertung.wer(z, g.gewinner)}: ${wertung.grund(z)}" + if (z.abschluss == null && !z.punkt.offen) ". Winner oder Fehler?" else ""
            }
            setPadding(0, px(3), 0, px(2))
        })
        addView(LinearLayout(context).apply {
            isBaselineAligned = false
            for (s in listOf(Seite.HINTEN, Seite.VORN)) addView(wahl(if (wertung.istA(z, s) == null) "Punkt ${Punktzeile.wer(s)}" else "${wertung.wer(z, s)} (${Punktzeile.wer(s)})", z.angabe?.gewinner == s) {
                aendere { wertung.setze(z, if (z.angabe?.gewinner == s) null else s) }
            }, LayoutParams(0, px(40), 1f).apply { marginEnd = px(5) })
        })
        // Womit er endete. Erkannt: heller Rand; angegeben: blau. Doppelfehler und Ass stehen im Text darüber.
        if (g != null) addView(LinearLayout(context).apply {
            isBaselineAligned = false
            setPadding(0, px(5), 0, 0)
            for ((winner, was) in listOf(true to "Winner ${wertung.wer(z, g.gewinner)}", false to "Fehler ${wertung.wer(z, g.gewinner.andere)}")) {
                val erkannt = z.angabe?.winner == null && z.abschluss == if (winner) Abschluss.WINNER else Abschluss.FEHLER
                addView(wahl(was, z.angabe?.winner == winner) { aendere { wertung.setzeEnde(z, if (z.angabe?.winner == winner) null else winner) } }.apply {
                    if (erkannt) background = flaeche(Color.TRANSPARENT, HELL)
                }, LayoutParams(0, px(36), 1f).apply { marginEnd = px(5) })
            }
        })
        addView(LinearLayout(context).apply {
            isBaselineAligned = false
            setPadding(0, px(5), 0, px(2))
            addView(wahl("▶ ganz", false) { spieleAb(z.punkt.aufschlaege.first() - 1) }, LayoutParams(0, px(36), 1f).apply { marginEnd = px(5) })
            addView(wahl("▶ Ende", false) { zeigeEnde(z) }, LayoutParams(0, px(36), 1f).apply { marginEnd = px(5) })
            addView(wahl("Clip", false) { clip(i) }, LayoutParams(0, px(36), 0.8f).apply { marginEnd = px(5) })
            addView(wahl(if (z.favorit) "★" else "☆", false) { markiere(i) }.apply { contentDescription = if (z.favorit) "Kein Highlight mehr" else "Als Highlight markieren"; if (z.favorit) setTextColor(GELB) },
                LayoutParams(px(36), px(36)).apply { marginEnd = px(5) })
            val raus = z.angabe?.zaehlt == false
            addView(wahl(if (z.eigen) "löschen" else "zählt nicht", raus, haken = false) {
                aendere { if (z.eigen) wertung.loesche(z) else wertung.setze(z, null, zaehlt = raus) }
            }, LayoutParams(0, px(36), 1.2f).apply { marginEnd = px(5) })
        })
    }

    /** Schaltfläche mit Rand; blau gefüllt, wenn sie gilt. */
    private fun wahl(s: String, gilt: Boolean, haken: Boolean = true, tu: () -> Unit) = Button(context).apply {
        text = if (gilt && haken) "✓ $s" else s
        isAllCaps = false
        textSize = 13f
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP) // lange Namen kleiner statt abgeschnitten
        setPadding(px(2), 0, px(2), 0)
        stateListAnimator = null
        setTextColor(Color.WHITE)
        background = flaeche(if (gilt) Anzeigetafel.BLAU else Color.TRANSPARENT, if (gilt) Anzeigetafel.BLAU else Anzeigetafel.STRICH)
        setOnClickListener { tu() }
    }

    fun waehle(i: Int) {
        gewaehlt = if (i == gewaehlt) -1 else i
        baue()
        if (gewaehlt < 0) return
        zeige(i)
        zeigeEnde(wertung.zeilen[i])
    }

    /** Als Highlight markieren oder nicht mehr. */
    fun markiere(i: Int) = wertung.zeilen[i].let { z -> aendere { wertung.setzeFavorit(z, !z.favorit) } }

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
        for ((i, f) in felder.withIndex()) f.background = flaeche(if (i == gewaehlt) GEWAEHLT else Color.TRANSPARENT, if (i == laeuft) Anzeigetafel.STRICH else 0)
    }

    private fun menue() {
        val t = zeit()
        val eintraege = ArrayList<Pair<String, () -> Unit>>()
        eintraege += "Punkt ab ${Ergebnis.uhr(t)} hinzufügen" to { fuegeHinzu(t) }
        val i = if (gewaehlt >= 0) gewaehlt else laeuft
        val z = wertung.zeilen.getOrNull(i)
        val zweiter = z?.zweiter
        if (z?.gewertet != null && zweiter != null) {
            eintraege += "Punkt ${i + 1} lief mit dem ${if (zweiter) 1 else 2}. Aufschlag" to { aendere { wertung.setzeAufschlag(z, !zweiter) } }
        }
        if (z?.gewertet != null && wertung.zeilen.take(i).any { it.gewertet != null }) {
            eintraege += (if (z.wechsel) "Kein Seitenwechsel vor Punkt ${i + 1}" else "Seitenwechsel vor Punkt ${i + 1}") to { aendere { wertung.setzeWechsel(z, !z.wechsel) } }
        }
        eintraege += "Spielernamen und Linkshänder" to ::nenne
        if (wertung.namen != null) eintraege += "Wer ist auf welchem Bild?" to ::frageWerIstWer
        eintraege += "Spielstand am Anfang" to ::waehleAnfang
        eintraege += "Gewonnene Spiele am Anfang" to ::waehleSpiele
        eintraege += "Alle meine Angaben verwerfen" to {
            AlertDialog.Builder(context).setMessage("Alle Gewinner und Seitenwechsel, die du angegeben hast, und selbst hinzugefügte Punkte entfernen? Highlights bleiben.")
                .setPositiveButton("Verwerfen") { _, _ -> aendere { wertung.verwirf() } }.setNegativeButton("Abbrechen", null).show()
        }
        AlertDialog.Builder(context).setTitle("Punkteliste").setItems(eintraege.map { it.first }.toTypedArray()) { _, k -> eintraege[k].second() }.show()
    }

    fun nenne() = Spielerfrage.namen(context, wertung.namen?.paar, "Weiter", "Keine Namen") { n ->
        aendere { wertung.nenne(n) }
        frageWerIstWer()
    }

    /** Die eingegebenen Namen den beiden Spielern zuordnen, wenn das noch fehlt oder schon einmal gefragt wurde. */
    fun frageWerIstWer() = Spielerfrage.werIstWer(context, wertung) { aendere { } }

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

    /** Das Video beginnt mitten im Satz: Wie viele Spiele hatte jeder schon? */
    private fun waehleSpiele() {
        val erste = wertung.zeilen.indexOfFirst { it.gewertet != null }
        if (erste < 0) return
        val z = wertung.zeilen[erste]
        val zahl = wertung.reihe.map { p -> p to NumberPicker(context).apply { minValue = 0; maxValue = 6; value = wertung.spieleAnfang[p]; wrapSelectorWheel = false } }
        AlertDialog.Builder(context).setTitle("Gewonnene Spiele vor dem ersten Punkt").setView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            for ((p, n) in zahl) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16), 0, px(16), 0)
                addView(text(16f, Color.WHITE).apply { text = wertung.wer(z, if (z.werVorn == p) Seite.VORN else Seite.HINTEN); setPadding(0, 0, px(12), 0) })
                addView(n)
            })
        }).setPositiveButton("OK") { _, _ ->
            zahl.forEach { it.second.clearFocus() } // übernimmt auch getippte Zahlen
            aendere { wertung.beginneMitSpielen(zahl.sortedBy { it.first }.map { it.second.value }) }
        }.setNegativeButton("Abbrechen", null).show()
    }

    companion object {
        private const val ZEILE_DP = 19
        private val GRAU = Color.rgb(150, 162, 178)
        private val HELL = Color.rgb(215, 220, 228)
        private val GRUEN = Color.rgb(90, 210, 110)
        private val GELB = Color.rgb(255, 200, 60)
        private val GRUND = Color.rgb(12, 24, 42) // etwas heller als die Tafeln, damit sie sich abheben
        private val GEWAEHLT = Color.rgb(28, 46, 72)
    }
}
