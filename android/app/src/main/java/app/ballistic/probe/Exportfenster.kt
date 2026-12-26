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
import app.ballistic.kern.Einschub
import app.ballistic.kern.KnapperBall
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
import app.ballistic.probe.Bausteine.karte
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.nebeneinander
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.schalter
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Filterwahl.Companion.SCHNELLSTE
import app.ballistic.probe.Filterwahl.Companion.schlagname
import app.ballistic.probe.Filterwahl.Companion.tempo
import kotlin.math.roundToInt

/** Fragt, was vom Video gespeichert wird: alles, Punkt für Punkt oder Schlag für Schlag, mit wie viel davor und danach. Daneben läuft die [Vorschau]. */
@SuppressLint("SetTextI18n")
object Exportfenster {
    /** teile: null heißt das ganze Video. zusatz: Ende des Dateinamens. */
    class Wahl(val teile: List<ClosedFloatingPointRange<Double>>?, val zusatz: String, val anzeige: Anzeige, val einlagen: List<Einlage>)

    private const val PUNKTE = 0
    private const val SCHLAEGE = 1
    private const val GANZ = 2

    private const val ALLE = 0
    private const val HIGHLIGHTS = 1
    private const val FILTER = 2

    /** Mehr Tempi passen nicht in die Zeile. */
    private const val MAX_TEMPI = 5

    /** Die Tempi für die Zeile unter den Knöpfen; ~ heißt wie in der Statistik: geschätzt. */
    private fun tempi(s: List<Schnellschlag>) = if (s.isEmpty()) "" else
        " Tempo: " + s.take(MAX_TEMPI).joinToString(", ") { "${if (it.geschaetzt) "~" else ""}${it.kmh.roundToInt()}" } + (if (s.size > MAX_TEMPI) " …" else "") + " km/h."

    /** Für den Dateinamen. */
    private fun name(w: Wertung, f: Punktfilter) = Filterwahl.worte(w, f).joinToString(" ").ifEmpty { "Auswahl" }.take(80)

    private fun merker(ctx: Context) = ctx.getSharedPreferences("export", Context.MODE_PRIVATE)

    /** So, wie zuletzt gewählt; gilt auch für „Clip“ in der Punkteliste. */
    fun regel(ctx: Context) = merker(ctx).run { Schnittregel(getInt("vorlauf", 2).toDouble(), getInt("nachlauf", 2).toDouble(), getBoolean("fehlaufschlaege", true)) }

    /** Welche Animationen dazukommen, siehe [Einlage]; gilt auch für „Clip“. Wer einen Ball mit „Beim Speichern dabei“ markiert hat, will ihn auch sehen. */
    fun animationen(ctx: Context, w: Wertung) = merker(ctx).getInt("animationen", Einlage.KEINE).let { if (it == Einlage.KEINE && w.baelle(nurMarkierte = true).isNotEmpty()) Einlage.MARKIERTE else it }

    fun uhr(s: Double) = s.roundToInt().let { "%d:%02d".format(it / 60, it % 60) }

    /** Die große Vorschau schließt sich mit „Zurück“ zuerst selbst. */
    private class Fenster(ctx: Context) : Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen) {
        lateinit var vorschau: Vorschau

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        @SuppressLint("GestureBackNavigation")
        override fun onBackPressed() { if (vorschau.gross) vorschau.gross = false else super.onBackPressed() }
    }

    /** punkt: Nummer des Punkts, der gerade zu sehen ist, oder -1. beiAenderung: Ein Highlight kam dazu oder fiel weg. */
    fun zeige(ctx: Context, e: Ergebnis, w: Wertung, bisher: Anzeige, punkt: Int, beiAenderung: () -> Unit = {}, speichere: (Wahl) -> Unit): Dialog = with(ctx) {
        val merker = merker(ctx)
        val dialog = Fenster(ctx)
        dialog.volumeControlStream = AudioManager.STREAM_MUSIC // die Lautstärketasten gelten der Vorschau
        val anzeige = bisher.kopie()
        val gezaehlt = w.zeilen.indices.filter { w.zeilen[it].gewertet != null }
        val gemerkt = w.favoriten // beim Öffnen; wer hier herausfällt, bleibt in der Liste stehen und kann zurück
        fun highlights() = "★ Highlights ${w.favoriten.size}"
        val hatPunkte = gezaehlt.isNotEmpty()
        var art = if (hatPunkte) merker.getInt("art", PUNKTE) else GANZ
        lateinit var filterwahl: Filterwahl
        val welche = listOfNotNull<Pair<String, () -> List<Int>?>>(
            "Alle ${gezaehlt.size}" to { null }, highlights() to { w.favoriten }, "Filter" to { w.finde(filterwahl.filter()) }, if (punkt >= 0) "Nur Punkt ${punkt + 1}" to { listOf(punkt) } else null,
        )

        var auswahl = 0
        var einzeln: Int? = null // nur diesen Punkt zeigt die Vorschau; gespeichert werden trotzdem alle gewählten
        var spieler: Int? = null
        var schlaege = Schnitt.Schlaege.ALLE
        var schnellste: Int? = null
        var regel = regel(ctx)
        val knappe = w.baelle(nurMarkierte = false).size
        val markierte = w.baelle(nurMarkierte = true).size
        var animationen = animationen(ctx, w)

        fun teile(punkte: List<Int>? = welche[auswahl].second()) = when (art) {
            PUNKTE -> Schnitt.ohnePausen(w.zeilen, e.ball, e.dauer, regel, punkte)
            SCHLAEGE -> Schnitt.schlaege(w.zeilen, e.ball, e.dauer, regel, spieler, punkte, schlaege, w.linkshaender, schnellste)
            else -> null
        }
        /** So viele Animationen kommen in diesen Teilen des Videos dazu. */
        fun filme(teile: List<ClosedFloatingPointRange<Double>>?) = Schnittfolge.aus(teile, e.fps, e.zeitenUs.size)?.let { f ->
            Einschub.plane(f.teile, w.einlagen(animationen).map { Einschub.Stelle(it.bild, it.nach) }).count { it.bilder == null }
        } ?: 0
        fun schlagname() = schnellste?.let { tempo(w, Tempowahl(schlaege, it)) } ?: schlagname(schlaege)
        fun zusatz() = when {
            art == GANZ -> "ballistic"
            auswahl == ALLE -> if (art == PUNKTE) "ohne Pausen" else schlagname()
            else -> when (auswahl) { HIGHLIGHTS -> "Highlights"; FILTER -> name(w, filterwahl.filter()); else -> "Punkt ${punkt + 1}" } + if (art == SCHLAEGE) " ${schlagname()}" else ""
        } + if (art == SCHLAEGE && spieler != null) " ${w.spieler(spieler!!)}" else ""

        val stand = text(13f, GRAU, "").apply { gravity = Gravity.CENTER; setPadding(px(18), px(2), px(18), px(4)) }
        val nurTeile = ArrayList<View>() // gilt nicht für das ganze Video
        val nurSchlaege = ArrayList<View>()
        lateinit var speichern: Button
        val neben = ArrayList<View>() // macht der großen Vorschau Platz
        lateinit var liste: Highlightliste
        val vorschau = Vorschau(ctx, e, w, anzeige, beiGross = { gross -> neben.forEach { it.visibility = if (gross) View.GONE else View.VISIBLE } }, beiPunkt = { liste.laeuft = it })
        dialog.vorschau = vorschau

        fun zeichne(weiter: Boolean = false) {
            nurTeile.forEach { it.visibility = if (art == GANZ) View.GONE else View.VISIBLE }
            nurSchlaege.forEach { it.visibility = if (art == SCHLAEGE) View.VISIBLE else View.GONE }
            filterwahl.visibility = if (art != GANZ && auswahl == FILTER) View.VISIBLE else View.GONE
            liste.visibility = if (art != GANZ && auswahl == HIGHLIGHTS && gemerkt.isNotEmpty()) View.VISIBLE else View.GONE
            if (liste.visibility == View.GONE) einzeln = null
            filterwahl.mitTempo = art == PUNKTE // sonst sucht schnellste die Schläge selbst aus
            val t = teile()
            val punkte = welche[auswahl].second()
            val schnell = when {
                art == SCHLAEGE && schnellste != null -> Schnellste.finde(w.zeilen, e.ball, schlaege, schnellste!!, spieler, punkte, w.linkshaender)
                art == PUNKTE && auswahl == FILTER -> filterwahl.filter().tempo(w.zeilen, punkte!!, e.ball, w.linkshaender)
                else -> emptyList()
            }
            val bilder = Schnittfolge.aus(t, e.fps, e.zeitenUs.size)
            val filme = filme(t)
            val dauer = t?.sumOf { it.endInclusive - it.start } ?: e.dauer
            val leer = t != null && t.isEmpty()
            vorschau.zeige(einzeln?.let { Schnittfolge.aus(teile(listOf(it)), e.fps, e.zeitenUs.size) } ?: bilder.takeIf { einzeln == null }, weiter)
            if (liste.visibility == View.VISIBLE) liste.zeige(einzeln, gemerkt.filter { filme(teile(listOf(it))) > 0 }.toSet())
            speichern.isEnabled = !leer
            speichern.alpha = if (leer) 0.4f else 1f
            speichern.text = if (leer) "Speichern" else "Speichern (${uhr(dauer + filme * KnapperBall.DAUER)})"
            stand.setTextColor(if (leer) GELB else GRAU)
            stand.text = when {
                leer && auswahl == HIGHLIGHTS && gemerkt.isEmpty() -> "Noch kein Highlight. Markiere einen Ballwechsel im Player mit „☆ Highlight“."
                leer && auswahl == HIGHLIGHTS && w.favoriten.isEmpty() -> "Kein Highlight mehr dabei. Mit ☆ kommt ein Ballwechsel wieder dazu."
                leer -> "Dazu gibt es in diesem Video nichts."
                t == null -> "Das ganze Video, ${uhr(dauer)}."
                else -> (if (auswahl == FILTER) "${punkte!!.size} von ${gezaehlt.size} Punkten${if (w.offen > 0) " (${w.offen} noch unsicher, siehe Punkteliste)" else ""}: " else "") + "${t.size} ${if (t.size == 1) "Abschnitt" else "Abschnitte"}, zusammen ${uhr(dauer)} von ${uhr(e.dauer)}." + tempi(schnell)
            } + if (filme == 0) { if (animationen == Einlage.KEINE || leer) "" else " Ohne Animation: Von den knappen Bällen ist hier keiner dabei." } else " Dazu ${if (filme == 1) "eine Animation" else "$filme Animationen"} nach dem Ballwechsel, die Vorschau zeigt sie nicht."
        }

        fun reihe(vararg v: View) = LinearLayout(ctx).apply { for (x in v) addView(x, nebeneinander(1f)) }
        fun an(s: String, gilt: Boolean, tu: (Boolean) -> Unit) = schalter(s) { b -> b.faerbe(!b.isSelected); tu(b.isSelected); zeichne() }.apply { faerbe(gilt) }

        val beide = w.reihe.map { w.spieler(it) }
        fun wer(i: Int) = if (i == 0) null else w.reihe[i - 1]
        filterwahl = Filterwahl(ctx, w) { zeichne() }

        val sekunden = listOf("0", "1", "2", "3", "4")
        val inhalt = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(12), 0, px(12), px(8))
            val reihe = auswahl(welche.map { it.first }) { auswahl = it; einzeln = null; zeichne() }
            addView(karte("Welche Ballwechsel?", reihe).also { nurTeile += it })
            liste = Highlightliste(ctx, w, gemerkt, spiele = { einzeln = it; zeichne(); vorschau.spieleAb() }, stern = { i ->
                w.setzeFavorit(w.zeilen[i], !w.zeilen[i].favorit)
                (reihe.getChildAt(HIGHLIGHTS) as Button).text = highlights()
                zeichne(weiter = true)
                beiAenderung()
            })
            addView(liste)
            addView(karte("Wessen Schläge?", auswahl(listOf("Beide") + beide) { spieler = wer(it); zeichne() }).also { nurSchlaege += it })
            addView(karte("Welche Schläge?", auswahl(Schnitt.Schlaege.entries.map { it.text }) { schlaege = Schnitt.Schlaege.entries[it]; zeichne() }).also { nurSchlaege += it })
            addView(karte("Nur die schnellsten? (nur mit verlässlichem Tempo)", auswahl(SCHNELLSTE.map { it.first }) { schnellste = SCHNELLSTE[it].second; zeichne() }).also { nurSchlaege += it })
            addView(filterwahl)
            addView(reihe(
                karte("Beginn: Sekunden vorher", auswahl(sekunden, regel.vorlauf.toInt()) { regel = regel.copy(vorlauf = it.toDouble()); zeichne() }),
                karte("Ende: Sekunden danach", auswahl(sekunden, regel.nachlauf.toInt()) { regel = regel.copy(nachlauf = it.toDouble()); zeichne() }),
            ).also { nurTeile += it })
            addView(karte("Aufschlagfehler", an("Verpasste erste Aufschläge zeigen", regel.fehlaufschlaege) { regel = regel.copy(fehlaufschlaege = it) }).also { nurTeile += it })
            if (knappe + markierte > 0) addView(karte("Knappe Bälle als Animation zeigen?", auswahl(listOf("Nein", if (knappe == 1) "Den einen" else "Alle $knappe", "★ Markierte $markierte"), animationen) { animationen = it; zeichne() }))
            addView(karte("Einblenden", LinearLayout(ctx).apply {
                isBaselineAligned = false
                for ((name, gilt, setze) in listOf<Triple<String, Boolean, (Boolean) -> Unit>>(
                    Triple("Spielstand", anzeige.stand) { anzeige.stand = it }, Triple("Platzkarte", anzeige.karte) { anzeige.karte = it }, Triple("Ballspur", anzeige.spur) { anzeige.spur = it },
                    Triple("Platzlinien", anzeige.linien) { anzeige.linien = it }, Triple("In/Out", anzeige.inOut) { anzeige.inOut = it },
                )) addView(an(name, gilt, setze), LinearLayout.LayoutParams(0, px(36), 1f).apply { marginEnd = px(4) })
            }))
        }
        speichern = knopf("Speichern") {
            merker.edit().putInt("vorlauf", regel.vorlauf.toInt()).putInt("nachlauf", regel.nachlauf.toInt()).putBoolean("fehlaufschlaege", regel.fehlaufschlaege).putInt("animationen", animationen)
                .apply { if (hatPunkte) putInt("art", art) }.apply()
            vorschau.beende()
            dialog.dismiss()
            speichere(Wahl(teile(), zusatz(), anzeige, w.einlagen(animationen)))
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
