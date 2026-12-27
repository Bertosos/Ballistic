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

/** Eine Szene zum Antippen mit Haken davor. name: für Bedienungshilfen; tausche: null, wo es nichts zu tauschen gibt. */
@SuppressLint("ViewConstructor")
internal class Szenenzeile(ctx: Context, private val name: String, spiele: () -> Unit, dabei: (Boolean) -> Unit, tausche: (() -> Unit)? = null) : LinearLayout(ctx) {
    private var still = false // Der Haken folgt dem Plan, nicht dem Nutzer
    private val haken: CheckBox = ctx.haken("", false) { if (!still) dabei(it) }.apply { setPadding(0, 0, 0, 0) }
    private val titel: TextView = ctx.text(17f, HELL, "", fett = true).apply { includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val was: TextView = ctx.text(15f, GRAU, "").apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val tausch: Knopf? = tausche?.let { ctx.zeichenknopf("$name: nächste nehmen", R.drawable.sym_tausch, Art.NACKT) { it() } }
    var tauschbar = false
        set(ja) { field = ja; tausch?.visibility = if (ja) VISIBLE else INVISIBLE }

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.px(8), ctx.px(2), ctx.px(2), ctx.px(2))
        contentDescription = "Szene $name"
        setOnClickListener { spiele() }
        addView(haken, LayoutParams(ctx.px(40), ctx.px(KNOPF)))
        addView(LinearLayout(ctx).apply { orientation = VERTICAL; addView(titel); addView(was) }, LayoutParams(0, WRAP_CONTENT, 1f))
        tausch?.let { addView(it, LayoutParams(ctx.px(KNOPF), ctx.px(KNOPF))) }
    }

    /** an: kommt ins Video; gewaehlt: Nur diese Szene zeigt die Vorschau. */
    fun zeige(oben: String, unten: String, an: Boolean, gewaehlt: Boolean) {
        still = true
        haken.isChecked = an
        still = false
        haken.contentDescription = "$name ${if (an) "herausnehmen" else "dazunehmen"}"
        titel.text = oben
        titel.alpha = if (an) 1f else 0.5f
        was.text = unten
        background = context.flaeche(if (gewaehlt) HOCH else FLAECHE, if (gewaehlt) GELB else FEIN, 2f)
    }
}

/**
 * Die Szenen des Kurzvideos: Der Haken nimmt eine heraus oder dazu, Antippen spielt nur sie, der Tausch-Knopf nimmt die nächstbeste.
 * spiele: diese Szene, null: das ganze Kurzvideo. dabei: Haken gesetzt oder weg. tausche: gibt es nur, wo es mehrere zur Wahl gibt.
 */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Kurzliste(
    ctx: Context, private val w: Wertung, private val spiele: (Anlass?) -> Unit, private val dabei: (Anlass, Boolean) -> Unit, private val tausche: (Anlass) -> Unit,
) : LinearLayout(ctx) {
    private val alle = ctx.knopf("Alles", R.drawable.sym_start, Art.LINIE) { spiele(null) }.apply { contentDescription = "Ganzes Kurzvideo abspielen"; setPadding(ctx.px(4), 0, ctx.px(4), 0); passendeSchrift() }
    private val zeilen: Map<Anlass, Szenenzeile> = Anlass.entries.associateWith { a -> Szenenzeile(ctx, a.text, { spiele(a) }, { dabei(a, it) }) { tausche(a) } }

    init {
        orientation = VERTICAL
        setPadding(ctx.px(6), ctx.px(5), ctx.px(6), ctx.px(2))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(16f, HELL, "Antippen spielt die Szene, die Pfeile nehmen die nächstbeste"), LayoutParams(0, WRAP_CONTENT, 1f))
            addView(alle, LayoutParams(ctx.px(100), ctx.px(KNOPF_ENG)))
        })
        for (z in zeilen.values) addView(z, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(3) })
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
            if (!an && !gewollt) { if (ersetzt) "Highlight dafür" else "kein Platz mehr" } else if (s.ganz || s.anlass !in listOf(Anlass.LAENGSTER, Anlass.ZWEITER, Anlass.HIGHLIGHT, Anlass.BREAK)) null else "nur das Ende",
            if (langsam) "Zeitlupe" else null,
            Ergebnis.uhr(z.punkt.t).substringBefore(','),
        ).joinToString(" · ")
    }

    /** einzeln: Nur diese Szene zeigt die Vorschau. gewuenscht: was der Nutzer selbst an- oder abgewählt hat. mehrere: Hier gibt es etwas zu tauschen. */
    fun zeige(plan: Kurzplan, einzeln: Anlass?, gewuenscht: Map<Anlass, Boolean>, mehrere: (Anlass) -> Boolean) {
        val da = plan.auswahl.associateBy { it.first.anlass }
        for ((a, z) in zeilen) {
            val (s, an) = da[a] ?: run { z.visibility = GONE; null } ?: continue
            z.visibility = VISIBLE
            z.zeige("${s.titel} · ${Exportfenster.uhr(s.dauer)}", worte(s, an, a in gewuenscht, a == Anlass.ZWEITER && da[Anlass.HIGHLIGHT]?.second == true, an && plan.zeitlupen.any { it.first === s.lupe }), an, a == einzeln)
            z.tauschbar = mehrere(a)
        }
        alle.isEnabled = plan.teile.isNotEmpty()
        alle.isSelected = einzeln == null
    }
}
