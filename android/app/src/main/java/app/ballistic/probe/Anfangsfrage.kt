package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Haelfte
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.auswahl
import app.ballistic.probe.Bausteine.haken
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text

/** Fragt, wie es steht, wenn das Video beginnt: für jeden Spieler die Punkte antippen, dazu die Spiele. Geht auch als Vorsprung in jedem Spiel. */
@SuppressLint("SetTextI18n")
object Anfangsfrage {
    private val PUNKTE = listOf("0", "15", "30", "40", "Vorteil")
    private const val VORTEIL = 4

    /** fertig bekommt den Stand in der Reihenfolge von [app.ballistic.kern.Punktzeile.werVorn]. */
    fun frage(ctx: Context, w: Wertung, fertig: (Anfangsstand) -> Unit) {
        val erster = w.zeilen.firstOrNull { it.gewertet != null } ?: return
        val aufschlag = erster.spieler(erster.punkt.seite)
        val einstand = erster.punkt.haelfte == Haelfte.EINSTAND
        val bisher = w.anfang
        val punkte = (bisher.punkte ?: listOf(0, 0)).toIntArray()
        val spiele = bisher.spiele.toIntArray()

        val hinweis = ctx.text(16f, HELL, "")
        val immer = ctx.haken("Jedes Spiel beginnt mit diesem Stand (Vorsprung)", bisher.vorsprung != null)
        val felder = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        fun zeige() {
            felder.removeAllViews()
            for (p in w.reihe) {
                val name = w.spieler(p)
                felder.addView(LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(ctx.text(18f, HELL, name, fett = true).apply { includeFontPadding = false })
                        if (p == aufschlag) addView(ctx.text(14f, GRAU, "schlägt zuerst auf").apply { includeFontPadding = false })
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(ctx.text(15f, GRAU, "Spiele").apply { setPadding(0, 0, ctx.px(5), 0) })
                    addView(Zaehler(ctx, name, spiele[p], HOECHSTENS) { spiele[p] = it })
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(2) })
                felder.addView(ctx.auswahl(PUNKTE, punkte[p]) { k ->
                    punkte[p] = k
                    // Vorteil gibt es nur bei 40 beim anderen
                    if (k == VORTEIL) punkte[1 - p] = 3 else if (punkte[1 - p] == VORTEIL) { if (k < 3) punkte[1 - p] = 3 }
                    zeige()
                }.apply { for ((k, s) in PUNKTE.withIndex()) getChildAt(k).contentDescription = "$name $s" }, LinearLayout.LayoutParams(MATCH_PARENT, ctx.px(KNOPF_ENG)).apply { topMargin = ctx.px(4); bottomMargin = ctx.px(6) })
            }
            immer.isEnabled = punkte.max() < VORTEIL && punkte.any { it > 0 }
            immer.alpha = if (immer.isEnabled) 1f else 0.5f
            if (!immer.isEnabled) immer.isChecked = false
            val passt = (punkte.sum() % 2 == 0) == einstand
            hinweis.setTextColor(if (passt) GRAU else GELB)
            hinweis.text = if (passt) "So steht es vor dem ersten Punkt bei ${Wertung.uhr(erster.punkt.t)}."
            else "Der erste erkannte Aufschlag kommt bei ${Wertung.uhr(erster.punkt.t)} von der ${if (einstand) "Einstandseite, also bei 0:0, 15:15, 30:0 …" else "Vorteilseite, also bei 15:0, 30:15 …"} Stimmt dein Stand, fehlt davor wohl ein Punkt."
        }
        zeige()
        Blatt(ctx, "Wie steht es am Anfang?").apply {
            inhalt.addView(felder)
            inhalt.addView(immer)
            inhalt.addView(hinweis)
            antwort("Weiß ich nicht") { fertig(Anfangsstand(null, spiele.toList())) }
            antwort("Abbrechen")
            antwort("Übernehmen", haupt = true) {
                val p = punkte.toList()
                fertig(Anfangsstand(p, spiele.toList(), p.takeIf { immer.isChecked }, angegeben = true))
            }
        }.show()
    }

    /** „0:30“ oder „0:30 je Spiel“, der obere Spieler der Tafel zuerst; für die Knöpfe und den Bericht. */
    fun kurz(w: Wertung): String {
        val a = w.anfang
        val punkte = a.punkte?.let { p -> w.reihe.joinToString(":") { if (p[it] == VORTEIL) "AD" else PUNKTE[p[it]] } } ?: "?"
        return punkte + (if (a.spiele.any { it > 0 }) ", Spiele " + w.reihe.joinToString(":") { "${a.spiele[it]}" } else "") + if (a.vorsprung != null) " je Spiel" else ""
    }

    private const val HOECHSTENS = 6 // bei 6:6 beginnt der Tiebreak
}
