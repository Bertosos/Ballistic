package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import app.ballistic.kern.Anlass
import app.ballistic.kern.Kurzplan
import app.ballistic.kern.Kurzszene
import app.ballistic.probe.Bausteine.FEIN
import app.ballistic.probe.Bausteine.FLAECHE
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.HOCH
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.flaeche
import app.ballistic.probe.Bausteine.haken
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Bausteine.zeichenknopf
import kotlin.math.roundToInt

/**
 * Die Szenen des Kurzvideos: Der Haken nimmt eine heraus oder dazu, Antippen spielt nur sie, der Tausch-Knopf nimmt die nächstbeste.
 * spiele: diese Szene, null: das ganze Kurzvideo. dabei: Haken gesetzt oder weg. tausche: gibt es nur, wo es mehrere zur Wahl gibt.
 */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Kurzliste(
    ctx: Context, private val w: Wertung, private val spiele: (Anlass?) -> Unit, private val dabei: (Anlass, Boolean) -> Unit, private val tausche: (Anlass) -> Unit,
) : LinearLayout(ctx) {
    private class Zeile(val feld: LinearLayout, val haken: CheckBox, val titel: TextView, val was: TextView, val tausch: Knopf)

    private val alle = ctx.knopf("Alles", R.drawable.sym_start, Art.LINIE) { spiele(null) }.apply { contentDescription = "Ganzes Kurzvideo abspielen"; setPadding(ctx.px(4), 0, ctx.px(4), 0); passendeSchrift() }
    private var still = false // Der Haken folgt dem Plan, nicht dem Nutzer

    private val zeilen: Map<Anlass, Zeile> = Anlass.entries.associateWith { a ->
        val haken = ctx.haken("", false) { if (!still) dabei(a, it) }.apply { setPadding(0, 0, 0, 0) }
        val titel = ctx.text(17f, HELL, "", fett = true).apply { includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val was = ctx.text(15f, GRAU, "").apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val tausch = ctx.zeichenknopf("${a.text}: nächste nehmen", R.drawable.sym_tausch, Art.NACKT) { tausche(a) }
        val feld = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.px(8), ctx.px(2), ctx.px(2), ctx.px(2))
            contentDescription = "Szene ${a.text}"
            setOnClickListener { spiele(a) }
            addView(haken, LayoutParams(ctx.px(40), ctx.px(KNOPF)))
            addView(LinearLayout(ctx).apply { orientation = VERTICAL; addView(titel); addView(was) }, LayoutParams(0, WRAP_CONTENT, 1f))
            addView(tausch, LayoutParams(ctx.px(KNOPF), ctx.px(KNOPF)))
        }
        Zeile(feld, haken, titel, was, tausch)
    }

    init {
        orientation = VERTICAL
        setPadding(ctx.px(6), ctx.px(5), ctx.px(6), ctx.px(2))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(16f, HELL, "Antippen spielt die Szene, die Pfeile nehmen die nächstbeste"), LayoutParams(0, WRAP_CONTENT, 1f))
            addView(alle, LayoutParams(ctx.px(100), ctx.px(KNOPF_ENG)))
        })
        for (z in zeilen.values) addView(z.feld, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(3) })
    }

    /** ersetzt: Das Highlight steht schon an seiner Stelle. langsam: Danach kommt eine Zeitlupe. */
    private fun worte(s: Kurzszene, an: Boolean, gewollt: Boolean, ersetzt: Boolean, langsam: Boolean): String {
        val z = w.zeilen[s.zeile]
        val schlag = w.erg.ball.getOrNull(s.stelle)
        return listOfNotNull(
            "Punkt ${s.zeile + 1}",
            when (s.anlass) {
                Anlass.AUFSCHLAG, Anlass.VORHAND, Anlass.RUECKHAND -> schlag?.kmh?.let { "${if (schlag.geschaetzt) "~" else ""}${it.roundToInt()} km/h" }
                Anlass.KNAPP -> "mit Animation"
                else -> z.schlaege?.let { "$it Schläge" }
            },
            if (!an && !gewollt) { if (ersetzt) "Highlight dafür" else "kein Platz mehr" } else if (s.ganz || s.anlass !in listOf(Anlass.LAENGSTER, Anlass.ZWEITER, Anlass.HIGHLIGHT)) null else "nur das Ende",
            if (langsam) "Zeitlupe" else null,
            Ergebnis.uhr(z.punkt.t).substringBefore(','),
        ).joinToString(" · ")
    }

    /** einzeln: Nur diese Szene zeigt die Vorschau. gewuenscht: was der Nutzer selbst an- oder abgewählt hat. mehrere: Hier gibt es etwas zu tauschen. */
    fun zeige(plan: Kurzplan, einzeln: Anlass?, gewuenscht: Map<Anlass, Boolean>, mehrere: (Anlass) -> Boolean) {
        val da = plan.auswahl.associateBy { it.first.anlass }
        still = true
        for ((a, z) in zeilen) {
            val (s, an) = da[a] ?: run { z.feld.visibility = GONE; null } ?: continue
            z.feld.visibility = VISIBLE
            z.haken.isChecked = an
            z.haken.contentDescription = "${a.text} ${if (an) "herausnehmen" else "dazunehmen"}"
            z.titel.text = "${s.titel} · ${Exportfenster.uhr(s.dauer)}"
            z.titel.alpha = if (an) 1f else 0.5f
            z.was.text = worte(s, an, a in gewuenscht, a == Anlass.ZWEITER && da[Anlass.HIGHLIGHT]?.second == true, an && plan.zeitlupen.any { it.first === s.lupe })
            z.tausch.visibility = if (mehrere(a)) VISIBLE else INVISIBLE
            z.feld.background = context.flaeche(if (a == einzeln) HOCH else FLAECHE, if (a == einzeln) GELB else FEIN, 2f)
        }
        still = false
        alle.isEnabled = plan.teile.isNotEmpty()
        alle.isSelected = einzeln == null
    }
}
