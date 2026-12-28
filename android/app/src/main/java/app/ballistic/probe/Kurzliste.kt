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
 * Eine Szene zum Antippen mit Haken davor und der Uhr für die Zeitlupe dahinter. name: für Bedienungshilfen; tausche: null, wo es nichts zu tauschen
 * gibt; tauschname, tauschbild: was dieser Knopf tut.
 */
@SuppressLint("ViewConstructor")
internal class Szenenzeile(
    ctx: Context, private val name: String, spiele: () -> Unit, dabei: (Boolean) -> Unit, langsam: (Boolean) -> Unit, tausche: (() -> Unit)? = null,
    tauschname: String = "$name: nächste nehmen", tauschbild: Int = R.drawable.sym_tausch,
) : LinearLayout(ctx) {
    private var still = false // Der Haken folgt dem Plan, nicht dem Nutzer
    private val haken: CheckBox = ctx.haken("", false) { if (!still) dabei(it) }.apply { setPadding(0, 0, 0, 0) }
    private val titel: TextView = ctx.text(17f, HELL, "", fett = true).apply { includeFontPadding = false; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val was: TextView = ctx.text(15f, GRAU, "").apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val uhr: Knopf = ctx.zeichenknopf("", R.drawable.sym_uhr, Art.NACKT) { langsam(!laeuftLangsam) }
    private var laeuftLangsam = false
    private val tausch: Knopf? = tausche?.let { ctx.zeichenknopf(tauschname, tauschbild, Art.NACKT) { it() } }
    var tauschbar = false
        set(ja) { field = ja; tausch?.visibility = if (ja) VISIBLE else INVISIBLE }

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(ctx.px(8), ctx.px(2), ctx.px(2), ctx.px(2))
        contentDescription = "Szene $name"
        setOnClickListener { spiele() }
        addView(haken, LayoutParams(ctx.px(40), ctx.px(KNOPF)))
        addView(LinearLayout(ctx).apply { orientation = VERTICAL; addView(titel); addView(was) }, LayoutParams(0, WRAP_CONTENT, 1f))
        addView(uhr, LayoutParams(ctx.px(KNOPF_ENG), ctx.px(KNOPF_ENG)))
        tausch?.let { addView(it, LayoutParams(ctx.px(KNOPF_ENG), ctx.px(KNOPF))) }
    }

    /** an: kommt ins Video; langsam: danach mit Zeitlupe, null: geht hier nicht; gewaehlt: Nur diese Szene zeigt die Vorschau. */
    fun zeige(oben: String, unten: String, an: Boolean, langsam: Boolean?, gewaehlt: Boolean) {
        laeuftLangsam = langsam == true
        uhr.visibility = if (langsam == null) INVISIBLE else VISIBLE
        uhr.isSelected = laeuftLangsam
        uhr.contentDescription = "$name ${if (laeuftLangsam) "ohne" else "mit"} Zeitlupe"
        uhr.tooltipText = uhr.contentDescription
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
 * Die Szenen des Kurzvideos: Der Haken nimmt eine heraus oder dazu, Antippen spielt nur sie, die Uhr zeigt ihren Schlag danach in Zeitlupe, der
 * Tausch-Knopf nimmt die nächstbeste. spiele: diese Szene, null: das ganze Kurzvideo. dabei, langsam: an oder aus. tausche: gibt es nur, wo es
 * mehrere zur Wahl gibt.
 */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Kurzliste(
    ctx: Context, private val w: Wertung, private val spiele: (Anlass?) -> Unit, private val dabei: (Anlass, Boolean) -> Unit, private val langsam: (Anlass, Boolean) -> Unit,
    private val tausche: (Anlass) -> Unit,
) : LinearLayout(ctx) {
    private val alle = ctx.knopf("Alles", R.drawable.sym_start, Art.LINIE) { spiele(null) }.apply { contentDescription = "Ganzes Kurzvideo abspielen"; setPadding(ctx.px(4), 0, ctx.px(4), 0); passendeSchrift() }
    private val zeilen: Map<Anlass, Szenenzeile> = Anlass.entries.associateWith { a -> Szenenzeile(ctx, a.text, { spiele(a) }, { dabei(a, it) }, { langsam(a, it) }, { tausche(a) }) }

    init {
        orientation = VERTICAL
        setPadding(ctx.px(6), ctx.px(5), ctx.px(6), ctx.px(2))
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(ctx.text(16f, HELL, "Antippen spielt die Szene. Uhr: Zeitlupe danach, Pfeile: nächstbeste"), LayoutParams(0, WRAP_CONTENT, 1f))
            addView(alle, LayoutParams(ctx.px(100), ctx.px(KNOPF_ENG)))
        })
        for (z in zeilen.values) addView(z, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(3) })
    }

    /** warumNicht: Die App hat sie weggelassen. schon: Dieser Punkt steht weiter oben und kommt trotzdem nur einmal vor. */
    private fun worte(s: Kurzszene, warumNicht: String?, schon: Boolean): String {
        val z = w.zeilen[s.zeile]
        val schlag = w.erg.ball.getOrNull(s.stelle)
        return listOfNotNull(
            if (schon) null else (if (s.ganz || s.anlass !in listOf(Anlass.LAENGSTER, Anlass.ZWEITER, Anlass.HIGHLIGHT, Anlass.BREAK)) "" else "letzte ") + Exportfenster.uhr(s.dauer),
            if (warumNicht != null) null else if (schon) "gleicher Punkt wie oben (${s.zeile + 1})" else "Punkt ${s.zeile + 1}",
            warumNicht ?: when (s.anlass) {
                Anlass.AUFSCHLAG, Anlass.VORHAND, Anlass.RUECKHAND -> schlag?.kmh?.let { "${if (schlag.geschaetzt) "~" else ""}${it.roundToInt()} km/h" }
                Anlass.KNAPP -> "mit Animation"
                else -> z.schlaege?.let { "$it Schläge" }
            },
        ).plus(s.ausgang).joinToString(" · ")
    }

    /** einzeln: Nur diese Szene zeigt die Vorschau. angefasst: Darüber hat der Nutzer selbst entschieden. mehrere: Hier gibt es etwas zu tauschen. */
    fun zeige(plan: Kurzplan, einzeln: Anlass?, angefasst: Set<Anlass>, mehrere: (Anlass) -> Boolean) {
        val da = plan.auswahl.associateBy { it.szene.anlass }
        val gezeigt = HashSet<Int>()
        for ((a, z) in zeilen) {
            val (s, an, langsam) = da[a] ?: run { z.visibility = GONE; null } ?: continue
            z.visibility = VISIBLE
            val warumNicht = if (an || a in angefasst) null else if (a == Anlass.ZWEITER && da[Anlass.HIGHLIGHT]?.dabei == true) "Highlight dafür" else "kein Platz mehr"
            z.zeige(s.titel, worte(s, warumNicht, an && !gezeigt.add(s.zeile)), an, if (s.lupe == null) null else langsam, a == einzeln)
            z.tauschbar = mehrere(a)
        }
        alle.isEnabled = plan.teile.isNotEmpty()
        alle.isSelected = einzeln == null
    }
}
