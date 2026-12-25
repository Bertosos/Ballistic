package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Haelfte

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
        val dp = ctx.resources.displayMetrics.density
        fun px(d: Int) = (d * dp).toInt()
        val bisher = w.anfang
        val punkte = (bisher.punkte ?: listOf(0, 0)).toIntArray()
        val spiele = bisher.spiele.toIntArray()

        fun text(groesse: Float, farbe: Int = HELL) = TextView(ctx).apply { textSize = groesse; setTextColor(farbe) }
        val hinweis = text(13f).apply { setPadding(0, px(8), 0, 0); minLines = 2 }
        val immer = CheckBox(ctx).apply {
            text = "Jedes Spiel beginnt mit diesem Stand (Vorsprung)"
            textSize = 15f
            isChecked = bisher.vorsprung != null
        }
        val felder = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        fun zeige() {
            felder.removeAllViews()
            for (p in w.reihe) {
                val name = w.spieler(p)
                felder.addView(LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, px(3), 0, px(3))
                    addView(text(16f, Color.WHITE).apply {
                        text = name + if (p == aufschlag) "\nschlägt zuerst auf" else ""
                        setTypeface(typeface, Typeface.BOLD)
                        maxLines = 2
                        if (p == aufschlag) text = android.text.SpannableString(text).apply {
                            setSpan(android.text.style.RelativeSizeSpan(0.7f), name.length, length, 0)
                            setSpan(android.text.style.ForegroundColorSpan(Color.rgb(150, 162, 178)), name.length, length, 0)
                        }
                    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.5f))
                    for ((k, s) in PUNKTE.withIndex()) addView(Punkteliste.wahlknopf(ctx, s, punkte[p] == k, haken = false) {
                        punkte[p] = k
                        // Vorteil gibt es nur bei 40 beim anderen
                        if (k == VORTEIL) punkte[1 - p] = 3 else if (punkte[1 - p] == VORTEIL) { if (k < 3) punkte[1 - p] = 3 }
                        zeige()
                    }.apply { contentDescription = "$name $s" }, LinearLayout.LayoutParams(0, px(42), if (k == VORTEIL) 1.3f else 0.9f).apply { marginEnd = px(4) })
                    addView(text(13f).apply { text = "Spiele"; gravity = Gravity.END; setPadding(px(6), 0, px(6), 0) })
                    addView(Punkteliste.wahlknopf(ctx, "−", false) { spiele[p] = maxOf(0, spiele[p] - 1); zeige() }.apply { contentDescription = "$name ein Spiel weniger" }, LinearLayout.LayoutParams(px(36), px(42)))
                    addView(text(17f, Color.WHITE).apply { text = "${spiele[p]}"; gravity = Gravity.CENTER; contentDescription = "$name Spiele ${spiele[p]}" }, LinearLayout.LayoutParams(px(26), WRAP_CONTENT))
                    addView(Punkteliste.wahlknopf(ctx, "+", false) { spiele[p] = minOf(HOECHSTENS, spiele[p] + 1); zeige() }.apply { contentDescription = "$name ein Spiel mehr" }, LinearLayout.LayoutParams(px(36), px(42)))
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }
            immer.isEnabled = punkte.max() < VORTEIL && punkte.any { it > 0 }
            if (!immer.isEnabled) immer.isChecked = false
            val passt = (punkte.sum() % 2 == 0) == einstand
            hinweis.setTextColor(if (passt) HELL else GELB)
            hinweis.text = if (passt) "So steht es vor dem ersten Punkt bei ${Wertung.uhr(erster.punkt.t)}."
            else "Der erste erkannte Aufschlag kommt bei ${Wertung.uhr(erster.punkt.t)} von der ${if (einstand) "Einstandseite, also bei 0:0, 15:15, 30:0 …" else "Vorteilseite, also bei 15:0, 30:15 …"} Stimmt dein Stand, fehlt davor wohl ein Punkt."
        }
        zeige()
        val dialog = AlertDialog.Builder(ctx).setTitle("Wie steht es am Anfang des Videos?").setView(ScrollView(ctx).apply {
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(20), px(4), px(20), 0)
                addView(felder)
                addView(immer)
                addView(hinweis)
            })
        }).setPositiveButton("Übernehmen") { _, _ ->
            val p = punkte.toList()
            fertig(Anfangsstand(p, spiele.toList(), p.takeIf { immer.isChecked }, angegeben = true))
        }.setNeutralButton("Weiß ich nicht") { _, _ -> fertig(Anfangsstand(null, spiele.toList())) }.setNegativeButton("Abbrechen", null).show()
        dialog.window?.setLayout((ctx.resources.displayMetrics.widthPixels * BREITE).toInt().coerceAtMost(px(760)), WRAP_CONTENT)
    }

    /** „0:30“ oder „0:30 je Spiel“, der obere Spieler der Tafel zuerst; für die Knöpfe und den Bericht. */
    fun kurz(w: Wertung): String {
        val a = w.anfang
        val punkte = a.punkte?.let { p -> w.reihe.joinToString(":") { if (p[it] == VORTEIL) "AD" else PUNKTE[p[it]] } } ?: "?"
        return punkte + (if (a.spiele.any { it > 0 }) ", Spiele " + w.reihe.joinToString(":") { "${a.spiele[it]}" } else "") + if (a.vorsprung != null) ", jedes Spiel" else ""
    }

    private const val HOECHSTENS = 6 // bei 6:6 beginnt der Tiebreak
    private const val BREITE = 0.94 // Anteil des Bildschirms
    private val HELL = Color.rgb(215, 220, 228)
    private val GELB = Color.rgb(255, 200, 60)
}
