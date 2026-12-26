package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import app.ballistic.probe.Bausteine.FEIN
import app.ballistic.probe.Bausteine.FLAECHE
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Bausteine.zeichenknopf

/**
 * Frage oder Auswahl am rechten Rand in voller Höhe. Das Video daneben bleibt zu sehen: Meist braucht man es für die Antwort. Der Inhalt
 * lässt sich rollen, die Knöpfe darunter stehen immer da. breit: null heißt über die ganze Breite, dann stehen die Knöpfe oben neben dem
 * Titel, denn unten säße die Tastatur. schliessbar: Kreuz neben dem Titel, für Blätter ohne Knöpfe.
 */
internal class Blatt(ctx: Context, titel: String, private val breit: Int? = BREITE, schliessbar: Boolean = false) : Dialog(ctx, R.style.Schaltpult_Blatt) {
    val inhalt = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val rolle = ScrollView(ctx).apply { isFillViewport = true; addView(inhalt) }
    private val knoepfe = LinearLayout(ctx).apply { isBaselineAligned = false; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }

    init {
        val ueberschrift = ctx.text(21f, HELL, titel, fett = true).apply { setLineSpacing(0f, 0.95f) }
        setContentView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            // Gelbe Kante: Das liegt über allem und will eine Antwort
            background = LayerDrawable(arrayOf(ColorDrawable(GELB), ColorDrawable(FLAECHE))).apply { setLayerInset(1, ctx.px(3), 0, 0, 0) }
            setPadding(ctx.px(14), ctx.px(8), ctx.px(10), ctx.px(8))
            if (breit == null) addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ueberschrift, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(knoepfe, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.px(6) })
            else addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ueberschrift, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                if (schliessbar) addView(ctx.zeichenknopf("Schließen", R.drawable.sym_kreuz, Art.NACKT) { dismiss() }, LinearLayout.LayoutParams(ctx.px(KNOPF_ENG), ctx.px(KNOPF_ENG)))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.px(if (schliessbar) 0 else 5) })
            addView(rolle, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            if (breit != null) addView(knoepfe, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(6) })
        })
        window!!.run {
            setLayout(breit?.let { ctx.px(it) } ?: MATCH_PARENT, MATCH_PARENT)
            setGravity(Gravity.END or Gravity.FILL_VERTICAL)
            @Suppress("DEPRECATION")
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    fun hinweis(s: CharSequence, farbe: Int = GRAU, groesse: Float = 16f) = context.text(groesse, farbe, s).also { inhalt.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.px(6) }) }

    /** Knopf am Rand des Blatts, von links nach rechts. schliesst: Das Blatt geht vorher zu. */
    fun antwort(s: String, haupt: Boolean = false, schliesst: Boolean = true, tu: () -> Unit = {}) = apply {
        val erster = knoepfe.childCount == 0
        knoepfe.visibility = View.VISIBLE
        val k = context.knopf(s, art = if (haupt) Art.HAUPT else Art.LINIE) { if (schliesst) dismiss(); tu() }
        val luft = context.px(6)
        if (breit == null) knoepfe.addView(k.apply { minimumWidth = context.px(84) }, LinearLayout.LayoutParams(WRAP_CONTENT, context.px(KNOPF)).apply { marginStart = luft })
        else knoepfe.addView(k.apply { setPadding(context.px(4), 0, context.px(4), 0); passendeSchrift() }, LinearLayout.LayoutParams(0, context.px(KNOPF), s.length + 5f).apply { if (!erster) marginStart = luft })
    }

    /** Zeile eines Menüs: schließt das Blatt und tut es. gilt: Das ist gerade gewählt. */
    fun eintrag(s: String, bild: Int, gilt: Boolean = false, tu: () -> Unit) = apply { inhalt.addView(zeile(s, bild, gilt) { dismiss(); tu() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }

    private fun zeile(s: String, bild: Int, gilt: Boolean, tu: () -> Unit) = context.knopf(s, bild, Art.NACKT, tu).apply {
        bildfarbe = if (gilt) GELB else GRAU
        if (gilt && Build.VERSION.SDK_INT >= 30) stateDescription = "gewählt"
        linksbuendig = true
        maxLines = 3
        compoundDrawablePadding = context.px(11)
        setPadding(context.px(2), context.px(5), context.px(2), context.px(5))
        background = LayerDrawable(arrayOf(background, ColorDrawable(FEIN))).apply { setLayerGravity(1, Gravity.BOTTOM); setLayerHeight(1, maxOf(1, context.px(1))) }
    }

    override fun show() {
        super.show()
        // Oben anfangen, auch wenn unten etwas den Fokus bekommt
        rolle.scrollTo(0, 0)
    }

    companion object {
        const val BREITE = 304

        /** Rückfrage mit einer Antwort, die etwas tut, und einer, die nichts tut. */
        fun frage(ctx: Context, titel: String, text: String, ja: String, nein: String? = "Abbrechen", beiNein: () -> Unit = {}, tu: () -> Unit = {}) = Blatt(ctx, titel).apply {
            hinweis(text, HELL, 17f)
            if (nein != null) antwort(nein, tu = beiNein)
            antwort(ja, haupt = true, tu = tu)
            show()
        }
    }
}

/** Ein Eintrag der [Leiste]. */
internal interface Rubrik { val titel: String; val bild: Int }

/** Die Bereiche eines Videos. */
internal enum class Bereich(override val titel: String, override val bild: Int) : Rubrik {
    PUNKTE("Punkte", R.drawable.sym_punkte), STATISTIK("Statistik", R.drawable.sym_statistik), EXPORT("Export", R.drawable.sym_export), BERICHT("Bericht", R.drawable.sym_bericht)
}

/** Die Seiten des Startbildschirms. */
internal enum class Startseite(override val titel: String, override val bild: Int) : Rubrik {
    VIDEOS("Videos", R.drawable.sym_video), AUFNEHMEN("Aufnehmen", R.drawable.sym_kamera), TECHNIK("Technik", R.drawable.sym_technik)
}

/** Links am Rand immer dieselben Knöpfe an derselben Stelle, im Player und in den Fenstern darüber. zurueck: null, wo es kein Zurück gibt. */
@SuppressLint("ViewConstructor")
internal class Leiste<R : Rubrik>(ctx: Context, rubriken: List<R>, an: R?, zurueck: (() -> Unit)?, waehle: (R) -> Unit) : LinearLayout(ctx) {
    private val knoepfe = rubriken.associateWith { b ->
        ctx.knopf(b.titel, b.bild, Art.LEISTE) { waehle(b) }.apply { untereinander = true; bildgroesse = 24; setPadding(0, 0, 0, 0); passendeSchrift(15f) }
    }

    init {
        orientation = VERTICAL
        background = LayerDrawable(arrayOf(ColorDrawable(FEIN), ColorDrawable(Bausteine.GRUND))).apply { setLayerInset(1, 0, 0, maxOf(1, ctx.px(1)), 0) }
        setPadding(0, 0, maxOf(1, ctx.px(1)), 0)
        if (zurueck != null) addView(ctx.zeichenknopf("Zurück", R_ZURUECK, Art.NACKT, tu = zurueck), LayoutParams(MATCH_PARENT, 0, 0.75f))
        for (k in knoepfe.values) addView(k, LayoutParams(MATCH_PARENT, 0, 1f))
        zeige(an)
    }

    fun knopf(b: R) = knoepfe.getValue(b)
    fun zeige(an: R?) { for ((b, k) in knoepfe) k.isSelected = b == an }

    companion object {
        const val BREITE = 66
        private val R_ZURUECK = app.ballistic.probe.R.drawable.sym_heim // R ist hier die Rubrik
    }
}

/**
 * Fenster über dem Player, das ihn ganz verdeckt, mit derselben [Leiste] links. gehe öffnet einen anderen Bereich und schließt dieses
 * Fenster erst, wenn das neue gezeichnet ist (siehe [deckt]): Sonst wäre dazwischen kurz der Player zu sehen. Zurück und „Punkte“ führen
 * zum Player.
 */
internal open class Bereichsfenster(ctx: Context, bereich: Bereich, gehe: (Bereich) -> Unit) : Dialog(ctx, R.style.Schaltpult_Fenster) {
    private var verlassen = false // ein zweiter Tipper, bevor das neue Fenster da ist, soll nicht noch eins öffnen
    val leiste: Leiste<Bereich> = Leiste(ctx, Bereich.entries, bereich, ::dismiss) { b -> if (b != bereich && !verlassen) { verlassen = true; wechsle(b, gehe) } }

    private fun wechsle(b: Bereich, gehe: (Bereich) -> Unit) {
        raeumeDarunter()
        leiste.zeige(b)
        verdeckt()
        gehe(b)
    }

    /** Gleich liegt ein anderes Fenster darüber: anhalten, was hier läuft. */
    protected open fun verdeckt() = Unit

    private var darunter: (() -> Unit)? = null

    /**
     * raeume läuft einmal, sobald dieses Fenster alles darunter verdeckt, spätestens bevor es zugeht. Das gilt erst ab dem zweiten
     * fertigen Bild: Auf einem langsamen Gerät kann das erste noch unterwegs sein, wenn [NOCH_MS] um sind.
     */
    fun deckt(raeume: () -> Unit) {
        darunter = raeume
        val v = window!!.decorView
        fun nachBild(tu: () -> Unit) { v.viewTreeObserver.registerFrameCommitCallback { v.post(tu) }; v.invalidate() }
        nachBild { nachBild { v.postDelayed(::raeumeDarunter, NOCH_MS) } }
    }

    private fun raeumeDarunter() { darunter?.let { darunter = null; it() } }

    override fun dismiss() {
        raeumeDarunter()
        super.dismiss()
    }

    fun stelle(vararg spalten: Pair<View, Float>) = setContentView(LinearLayout(context).apply {
        setBackgroundColor(Bausteine.GRUND)
        haltAbstand()
        addView(leiste, LinearLayout.LayoutParams(context.px(Leiste.BREITE), MATCH_PARENT))
        for ((v, breit) in spalten) addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, breit))
    })

    private companion object { const val NOCH_MS = 200L } // vom fertigen Bild, bis Android es sicher zeigt
}
