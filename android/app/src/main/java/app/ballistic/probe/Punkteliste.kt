package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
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
import app.ballistic.kern.Punktfilter
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Satzbeginn
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Seite
import java.util.Locale

/**
 * Alle Punkte des Videos mit Spielstand und dem Vorschlag, wer gewonnen hat. Antippen zeigt das Ende des Ballwechsels; darunter
 * bestätigt oder berichtigt man den Gewinner. spieleAb: Video ab dieser Zeit [s] zeigen, zeit: gerade gezeigte Zeit, clip: diesen
 * Punkt als eigenes Video speichern. beiAuswahl: Nur noch diese Punkte abspielen, null: alles. Mit einem Filter zeigt die Liste
 * nur, was dazu passt, und der Player geht diese Punkte nacheinander durch.
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class Punkteliste(ctx: Context, val wertung: Wertung, private val spieleAb: (Double) -> Unit, private val zeit: () -> Double, private val clip: (Int) -> Unit, private val beiAuswahl: (List<Int>?) -> Unit, private val beiAenderung: () -> Unit) : LinearLayout(ctx) {
    private val dp = resources.displayMetrics.density
    private val stand = text(13f, GRAU)
    private val pruefen = knopf("Prüfen ▸") { naechsterOffener() }
    private val zeilen = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val rolle = ScrollView(ctx).apply { addView(zeilen) }
    private val felder = LinkedHashMap<Int, View>() // je Punkt, der gezeigt wird, seine Zeile
    private var gewaehlt = -1
    private var laeuft = -1

    /** Was gezeigt wird; null: alle Punkte. */
    var filter: Punktfilter? = null; private set
    /** Nummern der Punkte, auf die der Filter passt. */
    var passend = emptyList<Int>(); private set
    private val filterknopf = knopf("Filter") { waehleFilter() }
    private val filtertext = text(13f, HELL).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setOnClickListener { waehleFilter() } }
    private val zurueck = wahl("◂", false) { gehe(-1) }.apply { contentDescription = "Voriger passender Punkt" }
    private val weiter = wahl("▸", false) { gehe(1) }.apply { contentDescription = "Nächster passender Punkt" }
    private val filterzeile = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        setPadding(px(6), px(4), px(6), px(4))
        setBackgroundColor(GEWAEHLT)
        addView(zurueck, LayoutParams(px(44), px(38)))
        addView(filtertext, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(weiter, LayoutParams(px(44), px(38)))
        addView(knopf("✕") { filtere(null) }.apply { contentDescription = "Filter aus"; minimumWidth = px(40) })
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(GRUND)
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(10), 0, 0, 0)
            addView(stand, LayoutParams(0, WRAP_CONTENT, 1f))
            addView(filterknopf)
            addView(pruefen)
            addView(knopf("⋮") { menue() }.apply { contentDescription = "Mehr zur Punkteliste"; minimumWidth = px(44) })
        })
        addView(filterzeile, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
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
        val zuSehen = felder[gewaehlt]?.let { it.bottom > rolle.scrollY && it.top < rolle.scrollY + rolle.height } ?: false
        tu()
        baue()
        if (zuSehen && gewaehlt >= 0) zeige(gewaehlt, sofort = true) // mit der Änderung kann der offene Punkt gewachsen sein
        beiAenderung()
    }

    /** Nach einer Änderung in einem anderen Fenster. */
    fun frischeAuf() = aendere { }

    private fun baue() {
        val alle = wertung.zeilen
        gewaehlt = gewaehlt.coerceAtMost(alle.size - 1)
        val offen = wertung.offen
        val zahl = alle.count { it.gewertet != null }.let { "$it ${if (it == 1) "Punkt" else "Punkte"}" }
        stand.text = if (alle.isEmpty()) "Punkte" else if (offen == 0) "$zahl ✓" else "$zahl\n$offen unsicher"
        passend = filter?.let(wertung::finde).orEmpty()
        // Was gerade offen ist, bleibt stehen, auch wenn es nach einer Änderung nicht mehr passt
        val zeigen = if (filter == null) alle.indices.toList() else (passend + listOf(gewaehlt).filter { it >= 0 }).distinct().sorted()
        pruefen.visibility = if (zeigen.any { !alle[it].sicher }) VISIBLE else GONE
        filterknopf.visibility = if (filter == null && alle.any { it.gewertet != null }) VISIBLE else GONE
        filterzeile.visibility = if (filter != null) VISIBLE else GONE
        if (filter != null) beiAuswahl(zeigen)
        zeilen.removeAllViews()
        felder.clear()
        if (alle.isEmpty()) zeilen.addView(text(14f, HELL).apply {
            text = "In diesem Video wurde kein Aufschlag erkannt.\n\nMit ⋮ kannst du Punkte selbst hinzufügen."
            setPadding(px(10), px(8), px(10), px(8))
        })
        if (filter != null && zeigen.isEmpty()) zeilen.addView(text(14f, HELL).apply {
            text = "Dazu passt kein Punkt mehr."
            setPadding(px(10), px(8), px(10), px(8))
        })
        // Womit alles Weitere steht und fällt, steht ganz oben und lässt sich jederzeit neu machen
        if (filter == null && alle.any { it.gewertet != null }) zeilen.addView(LinearLayout(context).apply {
            isBaselineAligned = false
            setPadding(px(8), px(4), px(3), px(4))
            addView(wahl("Anfang ${Anfangsfrage.kurz(wertung)} ✎", false) { waehleAnfang() }.apply { contentDescription = "Stand am Anfang ändern" }, LayoutParams(0, px(38), if (wertung.anfang.vorsprung != null) 1.3f else 1f).apply { marginEnd = px(5) })
            addView(wahl(if (wertung.namen == null) "Namen eingeben ✎" else "Wer ist wer? ✎", false) { if (wertung.namen == null) nenne() else frageWerIstWer() }, LayoutParams(0, px(38), 1f).apply { marginEnd = px(5) })
        })
        val saetze = wertung.saetze
        val ergebnis = wertung.satzstaende
        var satz = -1
        var spiel = -1
        for (i in zeigen) {
            val z = alle[i]
            val g = z.gewertet
            if (g != null && saetze[i] != satz) {
                satz = saetze[i]
                if (ergebnis.size > 1 || z.beginn != null) zeilen.addView(text(14f, Color.WHITE, fett = true).apply {
                    text = "Satz ${satz + 1}" + (ergebnis.getOrNull(satz)?.let { e -> " · " + wertung.reihe.joinToString(":") { "${e[it]}" } } ?: "")
                    setPadding(px(10), px(10), px(6), 0)
                })
            }
            z.beginn?.let { b -> zeilen.addView(text(12f, GRUEN).apply { text = "✓ ${b.art.text}, von dir angegeben"; setPadding(px(10), px(3), px(6), 0) }) }
            if (g != null && g.spiel != spiel) {
                spiel = g.spiel
                val ende = alle.last { it.gewertet?.spiel == spiel }
                zeilen.addView(text(12f, GRAU, fett = true).apply {
                    text = (if (z.wechsel) "⇄ Seitenwechsel\n" else "") + (if (g.vorher.matchTiebreak) "Match-Tiebreak" else if (g.vorher.tiebreak) "Tiebreak" else if (g.bekannt) "Spiel ${spiel + 1}" else "Spielstand offen") + " · Aufschlag ${wertung.wer(z, g.seite)}" +
                        if (ende.gewertet!!.let { it.bekannt && it.nachher.vorbei }) " · gewonnen ${wertung.wer(ende, ende.gewertet!!.gewinner)}" else ""
                    setPadding(px(10), px(8), px(6), px(3))
                })
            }
            if (z.fehltDavor > 0 && filter == null) zeilen.addView(text(12f, GELB).apply {
                text = wertung.fehlt(z) + ". Such ihn im Video und füge ihn mit ⋮ hinzu."
                setPadding(px(10), px(4), px(6), px(4))
            })
            zeile(i, z).let { felder[i] = it; zeilen.addView(it, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(px(4), px(1), px(4), px(1)) }) }
        }
        laeuft = laufender(zeit())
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
            for (s in listOf(Seite.HINTEN, Seite.VORN)) {
                addView(wahl(if (wertung.istA(z, s) == null) "Punkt ${Punktzeile.wer(s)}" else "${wertung.wer(z, s)} (${Punktzeile.wer(s)})", z.angabe?.gewinner == s) {
                    aendere { wertung.setze(z, if (z.angabe?.gewinner == s) null else s) }
                }, LayoutParams(0, px(40), 1f).apply { marginEnd = px(5) })
                if (s == Seite.HINTEN && wertung.istA(z, s) != null) addView(wahl("⇄", false) { vertausche(z) }.apply { contentDescription = "Vorn steht der andere" },
                    LayoutParams(px(36), px(40)).apply { marginEnd = px(5) })
            }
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

    private fun wahl(s: String, gilt: Boolean, haken: Boolean = true, tu: () -> Unit) = wahlknopf(context, s, gilt, haken, tu)

    fun waehle(i: Int) {
        gewaehlt = if (i == gewaehlt) -1 else i
        baue()
        if (gewaehlt < 0) return
        zeige(i)
        zeigeEnde(wertung.zeilen[i])
    }

    private fun vertausche(z: Punktzeile) {
        val hinten = wertung.wer(z, Seite.VORN) // wer jetzt noch vorn steht
        AlertDialog.Builder(context).setTitle("Stehen die beiden andersherum?")
            .setMessage("Dann steht im ganzen Spiel ${wertung.wer(z, Seite.HINTEN)} vorn und $hinten hinten. Den Spielstand rechnet die App neu.")
            .setPositiveButton("Tauschen") { _, _ -> aendere { wertung.vertausche(z) } }.setNegativeButton("Abbrechen", null).show()
    }

    /** Als Highlight markieren oder nicht mehr. */
    fun markiere(i: Int) = wertung.zeilen[i].let { z -> aendere { wertung.setzeFavorit(z, !z.favorit) } }

    /** Die letzten Schläge; bei kurzen Punkten von Anfang an. */
    private fun zeigeEnde(z: Punktzeile) = spieleAb(maxOf(z.punkt.aufschlaege.last() - 1, z.punkt.ende.t - 2.5))

    private fun naechsterOffener() {
        val z = wertung.zeilen
        val gezeigt = felder.keys.toList()
        val i = (gezeigt.filter { it > gewaehlt } + gezeigt.filter { it <= gewaehlt }).firstOrNull { !z[it].sicher } ?: return
        if (i != gewaehlt) waehle(i) else zeigeEnde(z[i])
    }

    /** Zeile ganz ins Bild rollen, sobald sie ihre Größe hat. */
    private fun zeige(i: Int, sofort: Boolean = false) = rolle.post {
        val f = felder[i] ?: return@post
        val ziel = if (f.top < rolle.scrollY) f.top - px(24) else if (f.bottom > rolle.scrollY + rolle.height) minOf(f.top - px(24), f.bottom - rolle.height + px(8)).let { maxOf(it, f.bottom - rolle.height) } else return@post
        if (sofort) rolle.scrollTo(0, maxOf(0, ziel)) else rolle.smoothScrollTo(0, maxOf(0, ziel))
    }

    /** Beim Öffnen und Abspielen: den Punkt hervorheben, der gerade läuft. */
    fun stelleZeit(t: Double, rollen: Boolean = false) {
        val i = laufender(t)
        if (rollen && i >= 0) zeige(i)
        if (i == laeuft) return
        laeuft = i
        faerbe()
        if (filter != null && i >= 0) zeige(i)
    }

    /** Beim Durchgehen gehört auch der Vorlauf schon zum Punkt. */
    private fun laufender(t: Double) = if (filter == null) wertung.bei(t) else passend.lastOrNull { beginn(it) <= t + 0.05 } ?: -1

    private fun beginn(i: Int) = Schnitt.beginn(wertung.zeilen[i], Exportfenster.regel(context))

    /** null: wieder alle Punkte. Sonst läuft gleich der erste, der passt. */
    fun filtere(f: Punktfilter?) {
        if (f == null && filter == null) return
        filter = f
        gewaehlt = -1
        if (f == null) beiAuswahl(null)
        baue()
        if (f == null) { if (laeuft >= 0) zeige(laeuft) } else passend.firstOrNull()?.let { rolle.scrollTo(0, 0); spieleAb(beginn(it)) }
    }

    private fun waehleFilter() { Filterwahl.frage(context, wertung, filter, ::filtere) }

    /** Beim Durchgehen zum nächsten Punkt oder an den Anfang von diesem, von dort zum vorigen. */
    private fun gehe(d: Int) {
        val k = passend.indexOf(laeuft)
        val i = passend.getOrNull(if (d > 0) k + 1 else if (k >= 0 && zeit() - beginn(passend[k]) > 1.5) k else maxOf(0, k - 1)) ?: return
        if (gewaehlt >= 0 && gewaehlt != i) { gewaehlt = -1; baue() }
        spieleAb(beginn(i))
    }

    private fun faerbe() {
        filter?.let { f ->
            val k = passend.indexOf(laeuft)
            filtertext.text = (if (k >= 0) "${k + 1} von ${passend.size}" else "${passend.size} ${if (passend.size == 1) "Punkt" else "Punkte"}") + "\n" + Filterwahl.worte(wertung, f).joinToString(" · ")
            for ((knopf, geht) in listOf(zurueck to (k >= 0), weiter to (k + 1 < passend.size))) { knopf.isEnabled = geht; knopf.alpha = if (geht) 1f else 0.4f }
        }
        for ((i, f) in felder) f.background = flaeche(if (i == gewaehlt) GEWAEHLT else Color.TRANSPARENT, if (i == laeuft) Anzeigetafel.STRICH else 0)
    }

    private fun menue() {
        val t = zeit()
        val eintraege = ArrayList<Pair<String, () -> Unit>>()
        eintraege += "Fehlenden Punkt ab ${Ergebnis.uhr(t)} hinzufügen" to { fuegeHinzu(t) }
        val i = if (gewaehlt >= 0) gewaehlt else laeuft
        val z = wertung.zeilen.getOrNull(i)
        val zweiter = z?.zweiter
        if (z?.gewertet != null && zweiter != null) {
            eintraege += "Punkt ${i + 1} lief mit dem ${if (zweiter) 1 else 2}. Aufschlag" to { aendere { wertung.setzeAufschlag(z, !zweiter) } }
        }
        if (z?.gewertet != null && wertung.zeilen.take(i).any { it.gewertet != null }) {
            eintraege += (if (z.wechsel) "Kein Seitenwechsel vor Punkt ${i + 1}" else "Seitenwechsel vor Punkt ${i + 1}") to { aendere { wertung.setzeWechsel(z, !z.wechsel) } }
        }
        if (z?.gewertet != null) eintraege += "Neuer Satz oder Tiebreak ab Punkt ${i + 1}" to { waehleBeginn(i) }
        eintraege += "Stand am Anfang oder Vorsprung" to ::waehleAnfang
        if (wertung.namen != null) eintraege += "Bilder neu zuordnen: Wer ist wer?" to { frageWerIstWer() }
        eintraege += "Spielernamen und Linkshänder" to ::nenne
        eintraege += "Alle meine Angaben verwerfen" to {
            AlertDialog.Builder(context).setMessage("Alle Gewinner, Seitenwechsel und Satzanfänge, die du angegeben hast, und selbst hinzugefügte Punkte entfernen? Highlights bleiben.")
                .setPositiveButton("Verwerfen") { _, _ -> aendere { wertung.verwirf() } }.setNegativeButton("Abbrechen", null).show()
        }
        AlertDialog.Builder(context).setTitle("Punkteliste").setItems(eintraege.map { it.first }.toTypedArray()) { _, k -> eintraege[k].second() }.show()
    }

    fun nenne() = Spielerfrage.namen(context, wertung.namen?.paar, "Weiter", "Keine Namen") { n ->
        aendere { wertung.nenne(n) }
        frageWerIstWer()
    }

    /** Die eingegebenen Namen den beiden Spielern zuordnen, das erste Mal oder noch einmal. nurNeue: nur, wo noch kein Bild zugeordnet ist. */
    fun frageWerIstWer(nurNeue: Boolean = false) = Spielerfrage.werIstWer(context, wertung, if (nurNeue) 2 else 1) { aendere { } }

    /**
     * Ein Aufschlag wurde nicht erkannt. Vorgeschlagen ist der wahrscheinlichste. Wer aufschlägt und von wo, sind zwei Fragen:
     * Vielleicht wurden gerade davor die Seiten gewechselt.
     */
    private fun fuegeHinzu(t: Double) {
        val (f, werAuf) = wertung.fehlender(t)
        var istA = werAuf
        var seite = f.seite
        var haelfte = f.haelfte
        val inhalt = LinearLayout(context).apply { orientation = VERTICAL; setPadding(px(20), px(2), px(20), 0) }
        fun zeige() {
            inhalt.removeAllViews()
            fun frage(s: String, knoepfe: List<Triple<String, Boolean, () -> Unit>>) {
                inhalt.addView(text(14f, HELL).apply { text = s; setPadding(0, px(6), 0, px(3)) })
                inhalt.addView(LinearLayout(context).apply {
                    isBaselineAligned = false
                    for ((was, gilt, tu) in knoepfe) addView(wahl(was, gilt) { tu(); zeige() }, LayoutParams(0, px(42), 1f).apply { marginEnd = px(5) })
                })
            }
            val n = wertung.namen?.takeIf { istA != null }
            if (n != null) frage("Wer schlägt auf?", listOf(true to n.a, false to n.b).map { (ist, name) -> Triple(name, ist == istA) { istA = ist } })
            frage(if (n != null) "Von wo?" else "Wer schlägt auf?", listOf(Seite.HINTEN, Seite.VORN).map { s ->
                Triple(if (n == null) "Der Spieler ${Punktzeile.wer(s)}" else if (s == Seite.VORN) "Vorn, nah an der Kamera" else "Hinten", s == seite) { seite = s }
            })
            frage("Bei welchem Stand?", listOf(Triple("0:0, 15:15, 30:0, 40:40 …", haelfte == Haelfte.EINSTAND) { haelfte = Haelfte.EINSTAND }, Triple("15:0, 30:15, 40:0, Vorteil …", haelfte == Haelfte.VORTEIL) { haelfte = Haelfte.VORTEIL }))
        }
        zeige()
        AlertDialog.Builder(context).setTitle("Fehlenden Punkt ab ${Ergebnis.uhr(t)} hinzufügen").setView(ScrollView(context).apply { addView(inhalt) }).setPositiveButton("Hinzufügen") { _, _ ->
            val schonDa = wertung.zeilen.indexOfFirst { it.punkt.hatAufschlag(t, seite) }
            if (schonDa >= 0) Toast.makeText(context, "Dieser Aufschlag gehört schon zu Punkt ${schonDa + 1}.", Toast.LENGTH_LONG).show()
            else aendere { wertung.fuegeHinzu(t, seite, haelfte, istA) }
            gewaehlt = if (schonDa >= 0) schonDa else wertung.zeilen.indexOfFirst { it.eigen && it.punkt.t == t }
            baue()
            zeige(gewaehlt)
        }.setNegativeButton("Abbrechen", null).apply {
            // Wer am Anfang des Videos Punkte nachträgt, will vielleicht nur den Stand eingeben. Später nimmt der Knopf nur Platz weg
            if (wertung.zeilen.count { it.punkt.t < t } <= 1) setNeutralButton("Stand am Anfang eingeben") { _, _ -> waehleAnfang() }
        }.show()
    }

    private fun waehleAnfang() = Anfangsfrage.frage(context, wertung) { neu -> aendere { wertung.beginneMit(neu) } }

    /** werte, fertig: Spiele je Spieler (siehe [Punktzeile.werVorn]). z: Bei diesem Punkt stehen sie, wie es bei fehlenden Namen dasteht. */
    private fun frageSpiele(titel: String, z: Punktzeile, werte: List<Int>, hoechstens: Int, fertig: (List<Int>) -> Unit) {
        val zahl = wertung.reihe.map { p -> p to NumberPicker(context).apply { minValue = 0; maxValue = hoechstens; value = werte[p]; wrapSelectorWheel = false; contentDescription = "Spiele ${wertung.spieler(p)}" } }
        AlertDialog.Builder(context).setTitle(titel).setView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            for ((p, n) in zahl) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16), 0, px(16), 0)
                addView(text(16f, Color.WHITE).apply { text = wertung.wer(z, if (z.werVorn == p) Seite.VORN else Seite.HINTEN); setPadding(0, 0, px(12), 0) })
                addView(n)
            })
        }).setPositiveButton("OK") { _, _ ->
            zahl.forEach { it.second.clearFocus() } // übernimmt auch getippte Zahlen
            fertig(zahl.sortedBy { it.first }.map { it.second.value })
        }.setNegativeButton("Abbrechen", null).show()
    }

    /** Von Hand festlegen, was mit diesem Punkt beginnt. */
    private fun waehleBeginn(i: Int) {
        val z = wertung.zeilen[i]
        val g = z.gewertet ?: return
        val saetze = wertung.saetze
        val davor = (0 until i).lastOrNull { wertung.zeilen[it].gewertet != null }
        val tiebreak = g.vorher.tiebreak && g.vorher.auf + g.vorher.rueck == 0
        val moeglich = listOfNotNull(
            null to "Wie die App es zählt",
            if (davor != null) Satzbeginn.Art.SATZ to "Neuer Satz" else null, // den ersten gibt es schon
            Satzbeginn.Art.TIEBREAK to "Tiebreak bis 7, entscheidet den laufenden Satz",
            Satzbeginn.Art.MATCH_TIEBREAK to "Match-Tiebreak bis 10, statt eines ganzen Satzes",
            if (z.beginn?.art == Satzbeginn.Art.WEITER || z.beginn == null && davor != null && (saetze[davor] != saetze[i] || tiebreak)) Satzbeginn.Art.WEITER to "Kein neuer Satz und kein Tiebreak, es geht normal weiter" else null,
        )
        AlertDialog.Builder(context).setTitle("Was beginnt mit Punkt ${i + 1}?")
            .setSingleChoiceItems(moeglich.map { it.second }.toTypedArray(), moeglich.indexOfFirst { it.first == z.beginn?.art }) { d, k ->
                d.dismiss()
                val art = moeglich[k].first
                aendere { wertung.setzeBeginn(z, art?.let { Satzbeginn(it) }) }
                if (art == Satzbeginn.Art.SATZ || art == Satzbeginn.Art.MATCH_TIEBREAK) pruefeSatzDavor(i)
                zeige(i)
            }.setNegativeButton("Abbrechen", null).show()
    }

    /** Meist legt man einen Satz fest, weil sich die App verzählt hat. Dann stimmt auch das Ergebnis des Satzes davor nicht. */
    private fun pruefeSatzDavor(i: Int) {
        val saetze = wertung.saetze
        val nr = saetze[i] - 1
        val erster = saetze.indices.firstOrNull { saetze[it] == nr && wertung.zeilen[it].gewertet != null } ?: return
        fun matchTiebreak(k: Int) = wertung.zeilen[k].gewertet!!.vorher.matchTiebreak
        if (matchTiebreak(erster)) return
        val ergebnis = wertung.satzstaende[nr]
        val voriger = (0 until erster).lastOrNull { wertung.zeilen[it].gewertet != null }
        if (voriger == null || matchTiebreak(voriger) || wertung.zeilen[erster].beginn != null || ergebnis.max() >= KURZ) return frageSatzDavor(i, nr)
        // Kaum etwas gespielt: Wahrscheinlich hat die App den Satz davor zu früh beendet
        AlertDialog.Builder(context).setTitle("Gehören Punkt ${erster + 1} bis $i noch zu Satz $nr?")
            .setMessage("Nach der Zählung der App war Satz $nr vor Punkt ${erster + 1} zu Ende. Bis zu deinem neuen Satz steht es danach erst ${wertung.reihe.joinToString(":") { "${ergebnis[it]}" }}.")
            .setPositiveButton("Ja, zu Satz $nr") { _, _ ->
                aendere { wertung.setzeBeginn(wertung.zeilen[erster], Satzbeginn(Satzbeginn.Art.WEITER)) }
                frageSatzDavor(i, nr - 1)
            }
            .setNegativeButton("Nein, eigener Satz") { _, _ -> frageSatzDavor(i, nr) }.show()
    }

    private fun frageSatzDavor(i: Int, nr: Int) {
        val z = wertung.zeilen[i]
        val gezaehlt = wertung.satzstaende[nr]
        frageSpiele("So ging Satz ${nr + 1} aus", z, gezaehlt, maxOf(7, gezaehlt.max())) { if (it != gezaehlt) aendere { wertung.setzeBeginn(z, z.beginn?.copy(davor = it)) } }
    }

    companion object {
        /** Schaltfläche mit Rand; blau gefüllt, wenn sie gilt. */
        internal fun wahlknopf(ctx: Context, s: String, gilt: Boolean, haken: Boolean = true, tu: () -> Unit) = Button(ctx).apply {
            val dp = resources.displayMetrics.density
            text = if (gilt && haken) "✓ $s" else s
            isAllCaps = false
            textSize = 13f
            maxLines = 1
            minWidth = 0; minimumWidth = 0
            setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP) // lange Namen kleiner statt abgeschnitten
            setPadding((2 * dp).toInt(), 0, (2 * dp).toInt(), 0)
            stateListAnimator = null
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(if (gilt) Anzeigetafel.BLAU else Color.TRANSPARENT)
                cornerRadius = 6 * dp
                setStroke((2 * dp).toInt(), if (gilt) Anzeigetafel.BLAU else Anzeigetafel.STRICH)
            }
            setOnClickListener { tu() }
        }

        private const val KURZ = 4 // Spiele; so weit kommt in einem richtigen Satz immer jemand
        private const val ZEILE_DP = 19
        private val GRAU = Color.rgb(150, 162, 178)
        private val HELL = Color.rgb(215, 220, 228)
        private val GRUEN = Color.rgb(90, 210, 110)
        private val GELB = Color.rgb(255, 200, 60)
        private val GRUND = Color.rgb(12, 24, 42) // etwas heller als die Tafeln, damit sie sich abheben
        private val GEWAEHLT = Color.rgb(28, 46, 72)
    }
}
