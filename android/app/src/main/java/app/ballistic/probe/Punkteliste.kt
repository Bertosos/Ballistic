package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import app.ballistic.kern.Abschluss
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktetafel.hatAufschlag
import app.ballistic.kern.Punktfilter
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Satzbeginn
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Seite
import app.ballistic.probe.Bausteine.FEIN
import app.ballistic.probe.Bausteine.FLAECHE
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.GRUEN
import app.ballistic.probe.Bausteine.GRUND
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.HOCH
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.RAND
import app.ballistic.probe.Bausteine.flaeche
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.symbol
import app.ballistic.probe.Bausteine.zeichenknopf

/**
 * Alle Punkte des Videos mit Spielstand und dem Vorschlag, wer gewonnen hat. Antippen zeigt das Ende des Ballwechsels; darunter
 * bestätigt oder berichtigt man den Gewinner. spieleAb: Video ab dieser Zeit [s] zeigen, zeit: gerade gezeigte Zeit, clip: diesen
 * Punkt als eigenes Video speichern. beiAuswahl: Nur noch diese Punkte abspielen, null: alles. Mit einem Filter zeigt die Liste
 * nur, was dazu passt, und der Player geht diese Punkte nacheinander durch.
 */
@SuppressLint("ViewConstructor", "SetTextI18n")
class Punkteliste(ctx: Context, val wertung: Wertung, private val spieleAb: (Double) -> Unit, private val zeit: () -> Double, private val clip: (Int) -> Unit, private val beiAuswahl: (List<Int>?) -> Unit, private val beiAenderung: () -> Unit) : LinearLayout(ctx) {
    private val zahl = text(17f, HELL, fett = true).apply { maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, TypedValue.COMPLEX_UNIT_SP) }
    private val stand = text(15f, GRAU).apply { maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, TypedValue.COMPLEX_UNIT_SP) }
    private val pruefen = ctx.knopf("Prüfen", art = Art.HAUPT) { naechsterOffener() }.apply { setPadding(ctx.px(4), 0, ctx.px(4), 0); passendeSchrift(); tooltipText = "Zum nächsten unsicheren Punkt" }
    private val zeilen = LinearLayout(ctx).apply { orientation = VERTICAL; setPadding(0, 0, 0, ctx.px(6)) }
    private val rolle = ScrollView(ctx).apply { addView(zeilen) }
    private val felder = LinkedHashMap<Int, View>() // je Punkt, der gezeigt wird, seine Zeile
    private var gewaehlt = -1
    private var laeuft = -1

    /** Was gezeigt wird; null: alle Punkte. */
    var filter: Punktfilter? = null; private set
    /** Nummern der Punkte, auf die der Filter passt. */
    var passend = emptyList<Int>(); private set
    private val filterknopf = ctx.knopf("Filter", R.drawable.sym_filter) { waehleFilter() }.apply { setPadding(ctx.px(6), 0, ctx.px(6), 0); bildgroesse = 18; compoundDrawablePadding = ctx.px(4); passendeSchrift() }
    private val filtertext = text(16f, HELL).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setOnClickListener { waehleFilter() } }
    private val zurueck = ctx.zeichenknopf("Voriger passender Punkt", R.drawable.sym_zurueck, Art.LINIE) { gehe(-1) }
    private val weiter = ctx.zeichenknopf("Nächster passender Punkt", R.drawable.sym_vor, Art.LINIE) { gehe(1) }
    private val filterzeile = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        isBaselineAligned = false
        setPadding(px(5), px(4), px(3), px(4))
        setBackgroundColor(HOCH)
        addView(zurueck, LayoutParams(px(KNOPF_ENG), px(KNOPF_ENG)))
        addView(filtertext, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(weiter, LayoutParams(px(KNOPF_ENG), px(KNOPF_ENG)))
        addView(ctx.zeichenknopf("Filter aus", R.drawable.sym_kreuz, Art.NACKT) { filtere(null) }, LayoutParams(px(KNOPF_ENG), px(KNOPF_ENG)))
    }

    init {
        orientation = VERTICAL
        // Feine Linie zum Video hin
        background = LayerDrawable(arrayOf(ColorDrawable(FEIN), ColorDrawable(GRUND))).apply { setLayerInset(1, maxOf(1, px(1)), 0, 0, 0) }
        setPadding(maxOf(1, px(1)), 0, 0, 0)
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            isBaselineAligned = false
            setPadding(px(8), px(3), px(4), px(3))
            addView(LinearLayout(ctx).apply {
                orientation = VERTICAL
                addView(zahl, LayoutParams(MATCH_PARENT, 0, 1f)); addView(stand, LayoutParams(MATCH_PARENT, 0, 1f))
            }, LayoutParams(0, px(KNOPF_ENG), 1f))
            addView(filterknopf, LayoutParams(px(70), px(KNOPF_ENG)).apply { marginStart = px(4) })
            addView(pruefen, LayoutParams(px(54), px(KNOPF_ENG)).apply { marginStart = px(4) })
            addView(ctx.zeichenknopf("Mehr zur Punkteliste", R.drawable.sym_mehr) { menue() }, LayoutParams(px(KNOPF_ENG), px(KNOPF_ENG)).apply { marginStart = px(4) })
        }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(filterzeile, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(rolle, LayoutParams(MATCH_PARENT, 0, 1f))
        baue()
    }

    private fun px(d: Int) = context.px(d)

    private fun text(groesse: Float, farbe: Int, fett: Boolean = false) = with(Bausteine) { context.text(groesse, farbe, "", fett) }.apply { includeFontPadding = false }

    /** Hinweis über einer Zeile, auf Wunsch mit Zeichen davor. */
    private fun vermerk(s: String, farbe: Int, bild: Int = 0, groesse: Float = 15f, fett: Boolean = false, oben: Int = 4, unten: Int = 3) = text(groesse, farbe, fett).apply {
        text = s
        if (bild != 0) { setCompoundDrawables(context.symbol(bild, farbe, 16), null, null, null); compoundDrawablePadding = px(6) }
        setPadding(px(8), px(oben), px(6), px(unten))
    }

    private fun reihe(vararg v: Pair<View, Float>) = LinearLayout(context).apply {
        isBaselineAligned = false
        for ((i, x) in v.withIndex()) addView(x.first, (if (x.second > 0) LayoutParams(0, px(KNOPF_ENG), x.second) else LayoutParams(px(KNOPF_ENG), px(KNOPF_ENG))).apply { if (i > 0) marginStart = px(4) })
    }

    /** Schaltfläche mit Rand, gelb, wenn sie gilt. */
    private fun wahl(s: String, gilt: Boolean = false, bild: Int = 0, tu: () -> Unit) = context.knopf(s, bild, Art.LINIE, tu).apply {
        isSelected = gilt
        bildgroesse = 16
        compoundDrawablePadding = px(4)
        setPadding(px(3), 0, px(3), 0)
        passendeSchrift() // lange Namen kleiner statt abgeschnitten
    }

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
        zahl.text = if (alle.isEmpty()) "Punkte" else alle.count { it.gewertet != null }.let { "$it ${if (it == 1) "Punkt" else "Punkte"}" }
        stand.text = if (alle.isEmpty()) "" else if (offen == 0) "alle klar" else "$offen unsicher"
        stand.setTextColor(if (offen == 0) GRUEN else GELB)
        passend = filter?.let(wertung::finde).orEmpty()
        // Was gerade offen ist, bleibt stehen, auch wenn es nach einer Änderung nicht mehr passt
        val zeigen = if (filter == null) alle.indices.toList() else (passend + listOf(gewaehlt).filter { it >= 0 }).distinct().sorted()
        pruefen.visibility = if (zeigen.any { !alle[it].sicher }) VISIBLE else GONE
        filterknopf.visibility = if (filter == null && alle.any { it.gewertet != null }) VISIBLE else GONE
        filterzeile.visibility = if (filter != null) VISIBLE else GONE
        if (filter != null) beiAuswahl(zeigen)
        zeilen.removeAllViews()
        felder.clear()
        if (alle.isEmpty()) zeilen.addView(vermerk("In diesem Video wurde kein Aufschlag erkannt.\n\nÜber die drei Punkte oben kannst du Punkte selbst hinzufügen.", HELL, groesse = 16f, oben = 8, unten = 8))
        if (filter != null && zeigen.isEmpty()) zeilen.addView(vermerk("Dazu passt kein Punkt mehr.", HELL, groesse = 16f, oben = 8, unten = 8))
        // Womit alles Weitere steht und fällt, steht ganz oben und lässt sich jederzeit neu machen
        if (filter == null && alle.any { it.gewertet != null }) zeilen.addView(reihe(
            wahl("Anfang ${Anfangsfrage.kurz(wertung)}", bild = R.drawable.sym_stift) { waehleAnfang() }.apply { contentDescription = "Stand am Anfang ändern" } to if (wertung.anfang.vorsprung != null) 1.3f else 1f,
            wahl(if (wertung.namen == null) "Namen eingeben" else "Wer ist wer?", bild = R.drawable.sym_stift) { if (wertung.namen == null) nenne() else frageWerIstWer() } to 1f,
        ).apply { setPadding(px(4), px(3), px(4), px(3)) })
        val saetze = wertung.saetze
        val ergebnis = wertung.satzstaende
        var satz = -1
        var spiel = -1
        for (i in zeigen) {
            val z = alle[i]
            val g = z.gewertet
            if (g != null && saetze[i] != satz) {
                satz = saetze[i]
                if (ergebnis.size > 1 || z.beginn != null) zeilen.addView(vermerk("Satz ${satz + 1}" + (ergebnis.getOrNull(satz)?.let { e -> " · " + wertung.reihe.joinToString(":") { "${e[it]}" } } ?: ""), HELL, groesse = 18f, fett = true, oben = 10, unten = 0))
            }
            z.beginn?.let { b -> zeilen.addView(vermerk("${b.art.text}, von dir angegeben", GRUEN, R.drawable.sym_haken)) }
            if (g != null && g.spiel != spiel) {
                spiel = g.spiel
                if (z.wechsel) zeilen.addView(vermerk("Seitenwechsel", GRAU, R.drawable.sym_tausch, oben = 8, unten = 0))
                val ende = alle.last { it.gewertet?.spiel == spiel }
                zeilen.addView(vermerk((if (g.vorher.matchTiebreak) "Match-Tiebreak" else if (g.vorher.tiebreak) "Tiebreak" else if (g.bekannt) "Spiel ${spiel + 1}" else "Spielstand offen") + " · Aufschlag ${wertung.wer(z, g.seite)}" +
                    if (ende.gewertet!!.let { it.bekannt && it.nachher.vorbei }) " · gewonnen ${wertung.wer(ende, ende.gewertet!!.gewinner)}" else "", GRAU, oben = if (z.wechsel) 3 else 8))
            }
            if (z.fehltDavor > 0 && filter == null) zeilen.addView(vermerk(wertung.fehlt(z) + ". Such ihn im Video und füge ihn über die drei Punkte oben hinzu.", GELB, R.drawable.sym_plus))
            zeile(i, z).let { felder[i] = it; zeilen.addView(it, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(px(3), px(1), px(3), px(1)) }) }
        }
        laeuft = laufender(zeit())
        faerbe()
    }

    private fun zeile(i: Int, z: Punktzeile) = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(px(7), px(5), px(5), px(5))
        isClickable = true
        contentDescription = "Punkt ${i + 1}"
        setOnClickListener { waehle(i) }
        val g = z.gewertet
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(KNOPF_ENG)
            addView(LinearLayout(context).apply {
                orientation = VERTICAL
                addView(text(18f, HELL, fett = true).apply {
                    text = "${i + 1}"
                    contentDescription = if (z.favorit) "${i + 1}, Highlight" else text
                    if (z.favorit) { setCompoundDrawables(null, null, context.symbol(R.drawable.sym_sternvoll, GELB, 14), null); compoundDrawablePadding = px(3) }
                }, LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                addView(text(14f, GRAU).apply { text = Ergebnis.uhr(z.punkt.t).substringBefore(','); maxLines = 1 })
            }, LayoutParams(px(46), WRAP_CONTENT))
            val tafel = wertung.tafelNach(i)
            if (g == null || tafel == null) {
                addView(text(17f, GRAU).apply { text = z.stand }, LayoutParams(0, WRAP_CONTENT, 1f))
                if (!z.sicher) addView(zeichen(z), LayoutParams(px(ZEICHEN_DP), px(ZEILE_DP)))
                return@apply
            }
            addView(Plattenansicht(context, tafel, px(ZEILE_DP).toFloat()), LayoutParams(0, WRAP_CONTENT, 1f))
            // Das Zeichen steht neben dem Gewinner des Punkts
            addView(zeichen(z), LayoutParams(px(ZEICHEN_DP), px(ZEILE_DP)).apply { gravity = if (tafel[0].matt) Gravity.BOTTOM else Gravity.TOP })
        })
        if (i != gewaehlt) return@apply
        addView(text(15f, HELL).apply {
            text = when {
                z.verworfen -> "Dieser Aufschlag passt nicht zum Spielstand, wohl ein Fehlalarm. War es doch ein Punkt, tippe an, wer ihn gewonnen hat."
                g == null && z.angabe?.uhr?.sicher == false -> "Im Video erkannt, an deiner Uhr aber nicht gezählt. Stimmt das, tippe auf „zählt nicht“. War es doch ein Punkt, tippe an, wer ihn gewonnen hat."
                g == null -> "Zählt nicht mit."
                z.bestaetigt && z.angabe?.uhr?.sicher == true -> "Punkt ${wertung.wer(z, g.gewinner)}, von deiner Uhr."
                z.bestaetigt && z.angabe?.uhr?.sicher == false -> "Punkt ${wertung.wer(z, g.gewinner)} nach deiner Uhr" + (if (z.eigen) ", im Video nicht erkannt. Die Zeit ist geschätzt." else ", aber nicht sicher zugeordnet.") + " Stimmt es, tippe den Gewinner an."
                z.bestaetigt -> "Punkt ${wertung.wer(z, g.gewinner)}, von dir angegeben."
                z.punkt.ende.gewinner != g.gewinner -> "Der Ball sprach eher für ${wertung.wer(z, g.gewinner.andere)}, der Spielstand für ${wertung.wer(z, g.gewinner)}."
                else -> "Punkt ${wertung.wer(z, g.gewinner)}: ${wertung.grund(z)}" + if (z.abschluss == null && !z.punkt.offen) ". Winner oder Fehler?" else ""
            }
            setPadding(0, px(3), 0, px(4))
        })
        val unten = ArrayList<View>()
        fun gewinner(s: Seite) = wahl(if (wertung.istA(z, s) == null) "Punkt ${Punktzeile.wer(s)}" else "${wertung.wer(z, s)} (${Punktzeile.wer(s)})", z.angabe?.gewinner == s && z.angabe?.uhr?.sicher != false) {
            aendere { wertung.setze(z, if (z.angabe?.gewinner == s && z.angabe?.uhr?.sicher == null) null else s) }
        } to 1f
        unten += if (wertung.istA(z, Seite.HINTEN) == null) reihe(gewinner(Seite.HINTEN), gewinner(Seite.VORN))
        else reihe(gewinner(Seite.HINTEN), context.zeichenknopf("Vorn steht der andere", R.drawable.sym_tausch, Art.LINIE) { vertausche(z) } to 0f, gewinner(Seite.VORN))
        // Womit er endete. Erkannt: heller Rand; angegeben: gelb. Doppelfehler und Ass stehen im Text darüber.
        if (g != null) unten += reihe(*listOf(true to "Winner ${wertung.wer(z, g.gewinner)}", false to "Fehler ${wertung.wer(z, g.gewinner.andere)}").map { (winner, was) ->
            wahl(was, z.angabe?.winner == winner) { aendere { wertung.setzeEnde(z, if (z.angabe?.winner == winner) null else winner) } }.apply {
                if (z.angabe?.winner == null && z.abschluss == if (winner) Abschluss.WINNER else Abschluss.FEHLER) art = Art.ERKANNT
            } to 1f
        }.toTypedArray())
        unten += reihe(
            wahl("ganz", bild = R.drawable.sym_start) { spieleAb(z.punkt.aufschlaege.first() - 1) }.apply { contentDescription = "Ganzen Ballwechsel abspielen" } to 1f,
            wahl("Ende", bild = R.drawable.sym_start) { zeigeEnde(z) }.apply { contentDescription = "Ende des Ballwechsels abspielen" } to 1f,
            wahl("Clip", bild = R.drawable.sym_clip) { clip(i) }.apply { contentDescription = "Diesen Punkt als Clip speichern" } to 1f,
        )
        val raus = z.angabe?.zaehlt == false && z.angabe?.uhr?.sicher != false
        unten += reihe(
            wahl("Highlight", z.favorit, if (z.favorit) R.drawable.sym_sternvoll else R.drawable.sym_stern) { markiere(i) }.apply { contentDescription = if (z.favorit) "Kein Highlight mehr" else "Als Highlight markieren" } to 1f,
            wahl(if (z.eigen) "löschen" else "zählt nicht", raus, R.drawable.sym_weg) { aendere { if (z.eigen) wertung.loesche(z) else wertung.setze(z, null, zaehlt = raus) } } to 1f,
        )
        for ((k, r) in unten.withIndex()) addView(r, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (k > 0) topMargin = px(4) })
    }

    /** Haken: von dir oder deiner Uhr. Pfeil: von der App erkannt. Fragezeichen: unsicher. */
    private fun zeichen(z: Punktzeile): View =
        if (!z.sicher) text(20f, GELB, fett = true).apply { text = "?"; gravity = Gravity.CENTER }
        else ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(context.symbol(if (z.bestaetigt) R.drawable.sym_haken else R.drawable.sym_sieger, if (z.bestaetigt) GRUEN else HELL))
            scaleType = ImageView.ScaleType.FIT_CENTER
            px(3).let { setPadding(it, it, it, it) }
            contentDescription = if (z.angabe?.uhr?.sicher != null) "von deiner Uhr" else if (z.bestaetigt) "von dir angegeben" else "erkannt"
        }

    fun waehle(i: Int) {
        gewaehlt = if (i == gewaehlt) -1 else i
        baue()
        if (gewaehlt < 0) return
        zeige(i)
        zeigeEnde(wertung.zeilen[i])
    }

    private fun vertausche(z: Punktzeile) {
        val hinten = wertung.wer(z, Seite.VORN) // wer jetzt noch vorn steht
        Blatt.frage(context, "Stehen die beiden andersherum?", "Dann steht im ganzen Spiel ${wertung.wer(z, Seite.HINTEN)} vorn und $hinten hinten. Den Spielstand rechnet die App neu.", "Tauschen") {
            aendere { wertung.vertausche(z) }
        }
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
            zurueck.isEnabled = k >= 0; weiter.isEnabled = k + 1 < passend.size
        }
        for ((i, f) in felder) f.background = context.flaeche(if (i == gewaehlt) FLAECHE else Color.TRANSPARENT, if (i == laeuft) HELL else if (i == gewaehlt) RAND else 0, 2f)
    }

    private fun menue() {
        val t = zeit()
        val blatt = Blatt(context, "Punkteliste", schliessbar = true)
        blatt.eintrag("Fehlenden Punkt ab ${Ergebnis.uhr(t)} hinzufügen", R.drawable.sym_plus) { fuegeHinzu(t) }
        val i = if (gewaehlt >= 0) gewaehlt else laeuft
        val z = wertung.zeilen.getOrNull(i)
        val zweiter = z?.zweiter
        if (z?.gewertet != null && zweiter != null) blatt.eintrag("Punkt ${i + 1} lief mit dem ${if (zweiter) 1 else 2}. Aufschlag", R.drawable.sym_aufvor) { aendere { wertung.setzeAufschlag(z, !zweiter) } }
        if (z?.gewertet != null && wertung.zeilen.take(i).any { it.gewertet != null })
            blatt.eintrag(if (z.wechsel) "Kein Seitenwechsel vor Punkt ${i + 1}" else "Seitenwechsel vor Punkt ${i + 1}", R.drawable.sym_tausch) { aendere { wertung.setzeWechsel(z, !z.wechsel) } }
        if (z?.gewertet != null) blatt.eintrag("Neuer Satz oder Tiebreak ab Punkt ${i + 1}", R.drawable.sym_punkte) { waehleBeginn(i) }
        blatt.eintrag("Stand am Anfang oder Vorsprung", R.drawable.sym_uhr) { waehleAnfang() }
        if (wertung.namen != null) blatt.eintrag("Bilder neu zuordnen: Wer ist wer?", R.drawable.sym_anzeige) { frageWerIstWer() }
        blatt.eintrag("Spielernamen und Linkshänder", R.drawable.sym_stift) { nenne() }
        blatt.eintrag("Punkte von der Garmin-Uhr", R.drawable.sym_uhr) { app.ballistic.probe.uhr.Uhrblatt.zeige(context, wertung) { frischeAuf() } } // Garmin-Uhr, Versuch
        blatt.eintrag("Alle meine Angaben verwerfen", R.drawable.sym_weg) {
            Blatt.frage(context, "Alle Angaben verwerfen?", "Alle Gewinner, Seitenwechsel und Satzanfänge, die du angegeben hast, und selbst hinzugefügte Punkte entfernen? Highlights bleiben.", "Verwerfen") { aendere { wertung.verwirf() } }
        }
        blatt.show()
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
        val blatt = Blatt(context, "Fehlenden Punkt ab ${Ergebnis.uhr(t)} hinzufügen")
        val fragen = LinearLayout(context).apply { orientation = VERTICAL }
        blatt.inhalt.addView(fragen)
        fun zeige() {
            fragen.removeAllViews()
            fun frage(s: String, knoepfe: List<Triple<String, Boolean, () -> Unit>>) {
                fragen.addView(text(15f, GRAU).apply { text = s; setPadding(0, px(5), 0, px(3)) })
                fragen.addView(reihe(*knoepfe.map { (was, gilt, tu) -> wahl(was, gilt) { tu(); zeige() }.apply { zweizeilig() } to 1f }.toTypedArray()))
            }
            val n = wertung.namen?.takeIf { istA != null }
            if (n != null) frage("Wer schlägt auf?", listOf(true to n.a, false to n.b).map { (ist, name) -> Triple(name, ist == istA) { istA = ist } })
            frage(if (n != null) "Von wo?" else "Wer schlägt auf?", listOf(Seite.HINTEN, Seite.VORN).map { s ->
                Triple(if (n == null) "Der Spieler ${Punktzeile.wer(s)}" else if (s == Seite.VORN) "Vorn, nah an der Kamera" else "Hinten", s == seite) { seite = s }
            })
            frage("Bei welchem Stand?", listOf(Triple("0:0, 15:15, 30:0, 40:40 …", haelfte == Haelfte.EINSTAND) { haelfte = Haelfte.EINSTAND }, Triple("15:0, 30:15, 40:0, Vorteil …", haelfte == Haelfte.VORTEIL) { haelfte = Haelfte.VORTEIL }))
        }
        zeige()
        // Wer am Anfang des Videos Punkte nachträgt, will vielleicht nur den Stand eingeben. Später nimmt der Knopf nur Platz weg
        if (wertung.zeilen.count { it.punkt.t < t } <= 1) blatt.inhalt.addView(context.knopf("Stand am Anfang eingeben", R.drawable.sym_uhr) { blatt.dismiss(); waehleAnfang() }, LayoutParams(MATCH_PARENT, px(KNOPF_ENG)).apply { topMargin = px(10) })
        blatt.antwort("Abbrechen").antwort("Hinzufügen", haupt = true) {
            val schonDa = wertung.zeilen.indexOfFirst { it.punkt.hatAufschlag(t, seite) }
            if (schonDa >= 0) Toast.makeText(context, "Dieser Aufschlag gehört schon zu Punkt ${schonDa + 1}.", Toast.LENGTH_LONG).show()
            else aendere { wertung.fuegeHinzu(t, seite, haelfte, istA) }
            gewaehlt = if (schonDa >= 0) schonDa else wertung.zeilen.indexOfFirst { it.eigen && it.punkt.t == t }
            baue()
            zeige(gewaehlt)
        }.show()
    }

    private fun waehleAnfang() = Anfangsfrage.frage(context, wertung) { neu -> aendere { wertung.beginneMit(neu) } }

    /** werte, fertig: Spiele je Spieler (siehe [Punktzeile.werVorn]). z: Bei diesem Punkt stehen sie, wie es bei fehlenden Namen dasteht. */
    private fun frageSpiele(titel: String, z: Punktzeile, werte: List<Int>, hoechstens: Int, fertig: (List<Int>) -> Unit) {
        val neu = werte.toIntArray()
        Blatt(context, titel).apply {
            for (p in wertung.reihe) inhalt.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(19f, HELL, fett = true).apply { text = wertung.wer(z, if (z.werVorn == p) Seite.VORN else Seite.HINTEN) }, LayoutParams(0, WRAP_CONTENT, 1f))
                addView(Zaehler(context, wertung.spieler(p), neu[p], hoechstens) { neu[p] = it })
            }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8) })
            antwort("Abbrechen").antwort("OK", haupt = true) { fertig(neu.toList()) }
        }.show()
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
        Blatt(context, "Was beginnt mit Punkt ${i + 1}?").apply {
            for ((art, was) in moeglich) eintrag(was, if (art == z.beginn?.art) R.drawable.kreis_an else R.drawable.kreis_aus, gilt = art == z.beginn?.art) {
                aendere { wertung.setzeBeginn(z, art?.let { Satzbeginn(it) }) }
                if (art == Satzbeginn.Art.SATZ || art == Satzbeginn.Art.MATCH_TIEBREAK) pruefeSatzDavor(i)
                this@Punkteliste.zeige(i)
            }
            antwort("Abbrechen")
        }.show()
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
        Blatt.frage(context, "Gehören Punkt ${erster + 1} bis $i noch zu Satz $nr?",
            "Nach der Zählung der App war Satz $nr vor Punkt ${erster + 1} zu Ende. Bis zu deinem neuen Satz steht es danach erst ${wertung.reihe.joinToString(":") { "${ergebnis[it]}" }}.",
            "Ja, zu Satz $nr", "Nein, eigener Satz", beiNein = { frageSatzDavor(i, nr) }) {
            aendere { wertung.setzeBeginn(wertung.zeilen[erster], Satzbeginn(Satzbeginn.Art.WEITER)) }
            frageSatzDavor(i, nr - 1)
        }
    }

    private fun frageSatzDavor(i: Int, nr: Int) {
        val z = wertung.zeilen[i]
        val gezaehlt = wertung.satzstaende[nr]
        frageSpiele("So ging Satz ${nr + 1} aus", z, gezaehlt, maxOf(7, gezaehlt.max())) { if (it != gezaehlt) aendere { wertung.setzeBeginn(z, z.beginn?.copy(davor = it)) } }
    }

    private companion object {
        const val KURZ = 4 // Spiele; so weit kommt in einem richtigen Satz immer jemand
        const val ZEILE_DP = 22
        const val ZEICHEN_DP = 20
    }
}
