package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.ballistic.kern.Aufschlagort
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Platz
import app.ballistic.kern.Schlagart
import app.ballistic.kern.Schlagort
import app.ballistic.kern.Statistik
import app.ballistic.kern.Statistikwert
import app.ballistic.kern.Statistikzeile
import app.ballistic.kern.Zone
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.GRUND
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.auswahl
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.nebeneinander
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

private val GEWONNEN = Color.rgb(0, 163, 208)
private val VERLOREN = Color.rgb(232, 121, 28)

/** Beide Spieler nebeneinander wie im Tennisfernsehen, daneben Karten ihrer Aufschläge und Schläge. Füllt den ganzen Bildschirm. */
@SuppressLint("SetTextI18n")
object Statistikfenster {
    /** spieleAb: Das Fenster ist zu, das Video soll ab dieser Zeit [s] laufen. */
    fun zeige(ctx: Context, wertung: Wertung, spieleAb: (Double) -> Unit): Dialog = with(ctx) {
        fun px(x: Int) = ctx.px(x)
        val dialog = Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        val saetze = (wertung.saetze.maxOrNull() ?: 0) + 1
        var satz: Int? = null // null: ganzes Match
        var statistik = wertung.statistik()
        val reihe = wertung.reihe.map { it to wertung.spieler(it) }

        // ------------------------------------------------ links: Vergleich
        val tabelle = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), px(6), px(14), px(16))
        }
        fun fuelle() {
            tabelle.removeAllViews()
            tabelle.vergleiche(statistik, reihe)
            tabelle.addView(text(11f, GRAU, "$HINWEIS Das änderst du in der Punkteliste mit ⋮.").apply { setPadding(0, px(14), 0, 0) })
        }

        // ------------------------------------------------ rechts: Karten
        fun zurStelle(t: Double) { dialog.dismiss(); spieleAb(t) }
        val aufschlagkarte = Aufschlagkarte(ctx) { zurStelle(it.t) }
        val schlagkarte = Schlagkarte(ctx) { zurStelle(it.t) }
        val zahl = text(11f, GRAU, "").apply { gravity = Gravity.CENTER }
        var wer = 0
        var art = 0
        var karte = 0
        var hand: Schlagart? = null
        var nurVolleys = false
        lateinit var versuche: View
        lateinit var haende: View
        val legende = text(12f, HELL, "").apply { gravity = Gravity.CENTER }
        fun zeichne() {
            val s = statistik.spieler[reihe[wer].first]
            aufschlagkarte.orte = s.orte.filter { art == 0 || it.zweiter == (art == 2) }
            val orte = (if (karte == 1) s.platzierung else s.position).filter { (hand == null || it.art == hand) && (!nurVolleys || it.volley) }
            schlagkarte.stelle(orte, eigenesFeld = karte == 2)
            aufschlagkarte.visibility = if (karte == 0) View.VISIBLE else View.GONE
            schlagkarte.visibility = if (karte == 0) View.GONE else View.VISIBLE
            versuche.visibility = aufschlagkarte.visibility
            haende.visibility = schlagkarte.visibility
            legende.text = legende(aufschlag = karte == 0)
            zahl.text = when {
                karte == 0 -> if (s.aufschlaege == 0) "Kein Aufschlag in diesem Video" else "Aufsprung gesehen: ${s.orte.size} von ${s.aufschlaege} · Antippen zeigt ihn"
                s.schlaege == 0 -> "Kein Schlag in diesem Video"
                hand != null || nurVolleys -> {
                    val alle = if (nurVolleys) s.volleys else if (hand == Schlagart.VORHAND) s.vorhand.ja else s.vorhand.von - s.vorhand.ja
                    "${hand?.text ?: "Volley"}: ${if (karte == 1) "Aufsprung gesehen" else "Treffpunkt bekannt"} bei ${orte.size} von $alle"
                }
                karte == 1 -> "Wohin: Aufsprung gesehen bei ${s.platzierung.size} von ${s.schlaege} Schlägen, ohne Aufschläge"
                else -> "Von wo: Treffpunkt bekannt bei ${s.position.size} von ${s.schlaege} Schlägen, ohne Aufschläge"
            }
        }
        val rechts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(2), px(8), px(6))
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(auswahl(listOf("Aufschlag", "Platzierung", "Position")) { karte = it; zeichne() }, nebeneinander(1f))
                addView(knopf("Teilen") {
                    val was = satz?.let { "Satz ${it + 1}" } ?: "Ganzes Match"
                    AlertDialog.Builder(ctx).setTitle(if (saetze > 1) "$was teilen" else "Statistik teilen").setItems(arrayOf("Als Bild", "Als Text")) { _, i ->
                        if (i == 0) Statistikbild.speichere(ctx, wertung, satz, dialog)
                        else startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, (satz?.let { "${it + 1}. Satz · " } ?: "") + statistik.text(reihe)), "Statistik teilen"))
                    }.show()
                })
                addView(knopf("Schließen") { dialog.dismiss() })
            })
            addView(LinearLayout(ctx).apply {
                addView(auswahl(reihe.map { it.second }) { wer = it; zeichne() }, nebeneinander(1f))
                versuche = auswahl(listOf("Alle", "1.", "2.")) { art = it; zeichne() }
                addView(versuche, nebeneinander(1f).apply { marginStart = px(6) })
                haende = auswahl(listOf("Alle") + Schlagart.entries.map { it.text } + "Volley") { hand = Schlagart.entries.getOrNull(it - 1); nurVolleys = it > Schlagart.entries.size; zeichne() }
                addView(haende, nebeneinander(1.7f).apply { marginStart = px(6) })
            })
            for (k in listOf(aufschlagkarte, schlagkarte)) addView(k, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(legende)
            addView(zahl)
        }
        fuelle()
        zeichne()

        dialog.setContentView(LinearLayout(ctx).apply {
            setBackgroundColor(GRUND)
            haltAbstand()
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                addView(namenszeile(reihe))
                if (saetze > 1) addView(auswahl(listOf("Ganzes Match") + List(saetze) { "Satz ${it + 1}" }) {
                    satz = if (it == 0) null else it - 1
                    statistik = wertung.statistik(satz)
                    fuelle()
                    zeichne()
                }.apply { setPadding(px(14), px(6), px(10), 0) })
                addView(ScrollView(ctx).apply { addView(tabelle) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(rechts, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.1f))
        })
        dialog.show()
        dialog
    }

    /** Beide Namen außen, wie die Werte darunter. */
    internal fun Context.namenszeile(reihe: List<Pair<Int, String>>) = LinearLayout(this).apply {
        setBackgroundColor(Anzeigetafel.SCHWARZ)
        setPadding(px(14), px(6), px(14), px(6))
        reihe.forEachIndexed { i, (_, n) ->
            addView(text(15f, Color.WHITE, n.uppercase(Locale.GERMANY), fett = true).apply { gravity = if (i == 0) Gravity.START else Gravity.END; maxLines = 1 },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    /** Alle Werte beider Spieler untereinander. reihe: Spieler von links nach rechts mit ihren Namen. */
    internal fun LinearLayout.vergleiche(statistik: Statistik, reihe: List<Pair<Int, String>>) {
        addView(context.text(12f, GRAU, statistik.kopf).apply { gravity = Gravity.CENTER })
        for (g in statistik.gruppen) {
            addView(context.text(13f, HELL, g.titel, fett = true).apply { gravity = Gravity.CENTER; setPadding(0, px(12), 0, px(2)) })
            g.zeilen.forEach { addView(vergleich(context, it, reihe)) }
        }
    }
    private fun View.px(x: Int) = context.px(x)

    private fun wert(ctx: Context, w: Statistikwert, besser: Boolean, links: Boolean) = ctx.text(15f, if (besser) Color.WHITE else HELL, SpannableStringBuilder().apply {
        fun teil(s: String, vararg art: Any) { val a = length; append(s); art.forEach { setSpan(it, a, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
        val gross = { teil(w.text, StyleSpan(if (besser) Typeface.BOLD else Typeface.NORMAL)) }
        val klein = { teil(w.zusatz, RelativeSizeSpan(0.72f), ForegroundColorSpan(GRAU)) }
        if (links) { gross(); if (w.zusatz.isNotEmpty()) { append("  "); klein() } } else { if (w.zusatz.isNotEmpty()) { klein(); append("  ") }; gross() }
    }).apply { gravity = if (links) Gravity.START else Gravity.END; maxLines = 1 }

    private fun vergleich(ctx: Context, z: Statistikzeile, reihe: List<Pair<Int, String>>) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, px(5), 0, px(5))
        val (a, b) = reihe.map { it.first }
        contentDescription = "${z.titel}: ${reihe.joinToString(", ") { (s, n) -> "$n ${z.werte[s].text}" }}"
        addView(LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(wert(ctx, z.werte[a], z.besser(a), true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(ctx.text(12f, GRAU, z.titel).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.5f))
            addView(wert(ctx, z.werte[b], z.besser(b), false), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        })
        addView(Balken(ctx, z, a, b), LinearLayout.LayoutParams(MATCH_PARENT, px(4)).apply { topMargin = px(3) })
    }

    /** Was die Zeichen auf den Karten heißen. aufschlag: auf der [Aufschlagkarte], sonst auf der [Schlagkarte]. */
    internal fun legende(aufschlag: Boolean): CharSequence = if (aufschlag) erklaere(Triple("●", GEWONNEN, "Punkt gewonnen"), Triple("○", VERLOREN, "verloren"), Triple("×", GRAU, "Fehler"))
    else erklaere(Triple("●", farbeFuer(Schlagart.VORHAND), "Vorhand"), Triple("●", farbeFuer(Schlagart.RUECKHAND), "Rückhand"), Triple("●", GRAU, "nicht erkannt"))
        .append("\n").append(erklaere(Triple("●", HELL, "Punkt gewonnen"), Triple("○", HELL, "verloren"), Triple("×", HELL, "Fehler")))

    private fun erklaere(vararg zeichen: Triple<String, Int, String>) = SpannableStringBuilder().apply {
        for ((i, z) in zeichen.withIndex()) {
            val von = length
            append(z.first)
            setSpan(ForegroundColorSpan(z.second), von, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), von, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(" ${z.third}")
            if (i < zeichen.lastIndex) append("    ")
        }
    }

    internal const val HINWEIS = "Die Länge eines Ballwechsels zählt alle Schläge mit dem Aufschlag und ist ungefähr. " +
        "Ein Ass zählt erst, wenn du den Punkt in der Punkteliste als Winner angibst, denn meist ging nur der Return daneben. Tempo heißt: gleich nach dem Schlag, wie vom Radar am Platz; Aufschlagfehler zählen dabei nicht. " +
        "~ heißt, dass es meist nur geschätzt ist. Schläge, deren Tempo nicht glaubwürdig zu messen war, fehlen dabei. Beim Ø ist der höhere Wert nur hervorgehoben, wenn der Unterschied kein Zufall sein dürfte. " +
        "Vorhand oder Rückhand erkennt die App daran, wie die Schultern beim Ausholen gedreht sind, und sonst daran, auf welcher Körperseite der Ball beim Treffen ist; das ist unsicherer. Ist beides nicht eindeutig, bleibt es offen; diese Schläge zählen nur unter „Schläge im Ballwechsel“ und „Übrige“. " +
        "Volley heißt: vorn am Netz aus der Luft getroffen, auch als Schmetterball. " +
        "Einen wiederholten Aufschlag (Netzroller) hält die App für einen Fehler."

    /** Zwei Balken von der Mitte nach außen; der bessere Wert leuchtet. */
    private class Balken(ctx: Context, private val z: Statistikzeile, private val links: Int, private val rechts: Int) : View(ctx) {
        private val farbe = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(c: Canvas) {
            val mitte = width / 2f
            val luecke = height / 4f
            val lang = mitte - luecke
            val groesste = z.werte.mapNotNull { it.menge }.maxOrNull() ?: return
            for ((s, nach) in listOf(links to -1, rechts to 1)) {
                val w = z.werte[s]
                farbe.color = Anzeigetafel.GRAU
                balken(c, mitte + nach * luecke, nach * lang)
                val anteil = w.menge?.let { if (w.anteil) it else if (groesste > 0) it / groesste else 0.0 } ?: continue
                farbe.color = if (z.besser(s)) GEWONNEN else Anzeigetafel.STRICH
                if (anteil > 0) balken(c, mitte + nach * luecke, (nach * lang * anteil).toFloat())
            }
        }

        private fun balken(c: Canvas, von: Float, lang: Float) = c.drawRoundRect(min(von, von + lang), 0f, maxOf(von, von + lang), height.toFloat(), height / 2f, height / 2f, farbe)
    }
}

/** Karte mit Punkten zum Antippen. Gewonnen: Punkt, verloren: Ring, Fehler: Kreuz. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
abstract class Ortskarte<T>(ctx: Context, private val angetippt: (T) -> Unit) : View(ctx) {
    protected var eintraege: List<T> = emptyList()
    protected val dp = resources.displayMetrics.density
    protected val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
    protected val flaeche = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val linie = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 2 * dp }
    protected val teiler = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Anzeigetafel.STRICH; strokeWidth = dp; pathEffect = DashPathEffect(floatArrayOf(4 * dp, 4 * dp), 0f)
    }
    private val zeichen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    /** Wo dieser Eintrag in der Ansicht liegt. */
    internal abstract fun ort(o: T): FloatArray

    protected fun text(c: Canvas, s: String, x: Float, grundlinie: Float, groesse: Float, farbe: Int, fett: Boolean = false) {
        schrift.textSize = groesse * sp
        schrift.color = farbe
        schrift.typeface = if (fett) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        c.drawText(s, x, grundlinie, schrift)
    }

    /** farbe null: gewonnen blau, verloren orange, Fehler grau. */
    protected fun marke(c: Canvas, o: T, drin: Boolean, gewonnen: Boolean, r: Float, farbe: Int? = null) {
        val (x, y) = ort(o)
        if (!drin) {
            zeichen.color = farbe ?: GRAU
            zeichen.strokeWidth = 2 * dp
            c.drawLine(x - 0.8f * r, y - 0.8f * r, x + 0.8f * r, y + 0.8f * r, zeichen)
            c.drawLine(x - 0.8f * r, y + 0.8f * r, x + 0.8f * r, y - 0.8f * r, zeichen)
            return
        }
        flaeche.color = Anzeigetafel.SCHWARZ // Rand, damit sich Nachbarn abheben
        c.drawCircle(x, y, r + 2 * dp, flaeche)
        if (gewonnen) { flaeche.color = farbe ?: GEWONNEN; c.drawCircle(x, y, r, flaeche) }
        else { zeichen.color = farbe ?: VERLOREN; zeichen.strokeWidth = 2.5f * dp; c.drawCircle(x, y, r - dp, zeichen) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action != MotionEvent.ACTION_UP) return true
        fun weit(o: T) = ort(o).let { hypot(it[0] - e.x, it[1] - e.y) }
        eintraege.minByOrNull(::weit)?.takeIf { weit(it) < 28 * dp }?.let(angetippt)
        return true
    }
}

/** Aufschlagfelder aus der Sicht des Aufschlägers, darin jeder Aufschlag an seinem Aufsprung und je Zone die Verteilung. */
class Aufschlagkarte(ctx: Context, angetippt: (Aufschlagort) -> Unit) : Ortskarte<Aufschlagort>(ctx, angetippt) {
    var orte: List<Aufschlagort>
        get() = eintraege
        set(neu) { eintraege = neu; contentDescription = "Karte mit ${neu.size} Aufschlägen"; invalidate() }

    /** Ort auf dem Bildschirm; was weiter draußen aufkam, steht am Rand. Breiter als in echt, damit die Zahlen je Zone Platz haben. */
    private fun x(x: Double) = (width / 2 * (1 + x.coerceIn(-RAND + 0.2, RAND - 0.2) / RAND)).toFloat()
    private fun y(y: Double) = (OBEN_SP * sp + (height - (OBEN_SP + UNTEN_SP) * sp) * (1 - y.coerceIn(0.0, TIEFE - 0.2) / TIEFE)).toFloat()
    override fun ort(o: Aufschlagort) = floatArrayOf(x(o.x), y(o.y))

    override fun onDraw(c: Canvas) {
        val b = Platz.EINZEL; val t = Platz.AUFSCHLAGLINIE
        flaeche.color = Anzeigetafel.GRAU
        c.drawRect(x(-b), y(t), x(b), y(0.0), flaeche)
        for (i in listOf(-2, -1, 1, 2)) c.drawLine(x(i * b / 3), y(0.0), x(i * b / 3), y(t), teiler)
        c.drawRect(x(-b), y(t), x(b), y(0.0), linie)
        c.drawLine(x(0.0), y(0.0), x(0.0), y(t), linie)
        linie.strokeWidth = 4 * dp
        c.drawLine(x(-b) - 8 * dp, y(0.0), x(b) + 8 * dp, y(0.0), linie) // Netz
        linie.strokeWidth = 2 * dp
        for (h in Haelfte.entries) {
            val s = if (h == Haelfte.EINSTAND) -1 else 1
            text(c, if (h == Haelfte.EINSTAND) "bei Einstand" else "bei Vorteil", x(s * b / 2), 12 * sp, 11f, GRAU)
            val drin = orte.filter { it.haelfte == h && it.drin }
            for (z in Zone.entries) {
                val um = x(s * b * (2 - z.ordinal + 0.5) / 3)
                text(c, z.text, um, y(0.0) + 14 * sp, 10f, GRAU)
                val hier = drin.filter { it.zone == z }
                if (hier.isEmpty()) continue
                text(c, "${Math.round(100.0 * hier.size / drin.size)} %", um, y(0.0) - 17 * sp, 13f, Color.WHITE, fett = true)
                text(c, "${hier.count { it.gewonnen }}/${hier.size} gew.", um, y(0.0) - 5 * sp, 9f, HELL)
            }
        }
        for (o in orte.sortedBy { it.drin }) marke(c, o, o.drin, o.gewonnen, 5 * dp)
    }

    private companion object {
        const val RAND = 4.9 // m; so weit ist neben der Mitte
        const val TIEFE = 8.0 // und so weit hinter dem Netz zu sehen
        const val OBEN_SP = 16f // Platz für die Beschriftung
        const val UNTEN_SP = 18f
    }
}

/**
 * Eine Platzhälfte aus der Sicht des Spielers, der Gegner ist oben: wohin seine Schläge gingen (Netz unten) oder von wo er sie
 * schlug (Netz oben). Links steht die Verteilung nach der Tiefe, am offenen Rand die nach links, Mitte und rechts.
 */
class Schlagkarte(ctx: Context, angetippt: (Schlagort) -> Unit) : Ortskarte<Schlagort>(ctx, angetippt) {
    private var eigenes = false
    val orte: List<Schlagort> get() = eintraege

    fun stelle(orte: List<Schlagort>, eigenesFeld: Boolean) {
        eintraege = orte
        eigenes = eigenesFeld
        contentDescription = "Karte mit ${orte.size} Schlägen"
        invalidate()
    }

    private val links get() = LINKS_SP * sp
    private fun x(x: Double) = (links + (width - links) / 2 * (1 + x.coerceIn(-RAND + 0.2, RAND - 0.2) / RAND)).toFloat()
    /** tief: Abstand vom Netz [m] */
    private fun y(tief: Double): Float {
        val h = height - (ZAHL_SP + NETZ_SP) * sp
        val f = tief.coerceIn(0.0, TIEFE - 0.2) / TIEFE
        return (if (eigenes) NETZ_SP * sp + h * f else ZAHL_SP * sp + h * (1 - f)).toFloat()
    }
    override fun ort(o: Schlagort) = floatArrayOf(x(o.x), y(abs(o.y)))

    override fun onDraw(c: Canvas) {
        val b = Platz.EINZEL; val d = Platz.DOPPEL; val t = Platz.AUFSCHLAGLINIE; val g = Platz.HALBE_LAENGE
        fun rechteck(x0: Double, y0: Double, x1: Double, y1: Double, p: Paint) = c.drawRect(x(x0), minOf(y(y0), y(y1)), x(x1), maxOf(y(y0), y(y1)), p)
        flaeche.color = Anzeigetafel.GRAU
        rechteck(-b, 0.0, b, g, flaeche)
        for (i in listOf(-1, 1)) c.drawLine(x(i * b / 3), y(0.0), x(i * b / 3), y(TIEFE), teiler)
        rechteck(-d, 0.0, d, g, linie)
        rechteck(-b, 0.0, b, g, linie)
        c.drawLine(x(-b), y(t), x(b), y(t), linie)
        c.drawLine(x(0.0), y(0.0), x(0.0), y(t), linie)
        linie.strokeWidth = 4 * dp
        c.drawLine(x(-d) - 8 * dp, y(0.0), x(d) + 8 * dp, y(0.0), linie) // Netz
        linie.strokeWidth = 2 * dp
        c.drawLine(links, y(t), x(-d), y(t), teiler)
        if (eigenes) c.drawLine(links, y(g), x(-d), y(g), teiler)

        for (o in orte.sortedBy { it.drin }) marke(c, o, o.drin, o.gewonnen, 4 * dp, farbeFuer(o.art))

        // Wohin: nur, was im Feld war. Von wo: alle.
        val zaehlt = if (eigenes) orte else orte.filter { it.drin }
        if (zaehlt.isEmpty()) return
        fun anteil(l: List<Schlagort>) = "${Math.round(100.0 * l.size / zaehlt.size)} %"
        val rand = if (eigenes) height - 4 * sp else 13 * sp
        for ((k, l) in zaehlt.groupBy { ((it.x + b) / (2 * b / 3)).toInt().coerceIn(0, 2) }) text(c, anteil(l), x((k - 1) * 2 * b / 3), rand, 13f, Color.WHITE, fett = true)
        val stufen = if (eigenes) listOf(Triple(0.0, t, "am Netz"), Triple(t, g, "im Feld"), Triple(g, TIEFE, "dahinter")) else listOf(Triple(0.0, t, "kurz"), Triple(t, TIEFE, "lang"))
        for ((von, bis, name) in stufen) {
            val um = y((von + minOf(bis, if (eigenes) TIEFE else g)) / 2)
            text(c, anteil(zaehlt.filter { abs(it.y) >= von && (abs(it.y) < bis || bis == TIEFE) }), links / 2, um, 13f, Color.WHITE, fett = true)
            text(c, name, links / 2, um + 12 * sp, 10f, GRAU)
        }
    }

    private companion object {
        const val RAND = 7.2 // m; so weit ist neben der Mitte
        const val TIEFE = 15.5 // und so weit hinter dem Netz zu sehen
        const val LINKS_SP = 50f // Platz für die Zahlen
        const val ZAHL_SP = 18f
        const val NETZ_SP = 4f
    }
}
