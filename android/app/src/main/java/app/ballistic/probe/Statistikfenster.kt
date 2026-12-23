package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.ballistic.kern.Aufschlagort
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Platz
import app.ballistic.kern.Statistik
import app.ballistic.kern.Statistikwert
import app.ballistic.kern.Statistikzeile
import app.ballistic.kern.Zone
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.min

private val GRUND = Color.rgb(12, 24, 42)
private val GRAU = Color.rgb(150, 162, 178)
private val HELL = Color.rgb(215, 220, 228)
private val GEWONNEN = Color.rgb(0, 163, 208)
private val VERLOREN = Color.rgb(232, 121, 28)

/** Beide Spieler nebeneinander wie im Tennisfernsehen, daneben die Karte ihrer Aufschläge. Füllt den ganzen Bildschirm. */
@SuppressLint("SetTextI18n")
object Statistikfenster {
    /** spieleAb: Das Fenster ist zu, das Video soll ab dieser Zeit [s] laufen. */
    fun zeige(ctx: Context, wertung: Wertung, spieleAb: (Double) -> Unit): Dialog {
        val dp = ctx.resources.displayMetrics.density
        fun px(x: Int) = Math.round(x * dp)
        val dialog = Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen)
        val statistik = wertung.statistik()
        val reihe = wertung.reihe.map { it to wertung.spieler(it) }

        fun text(groesse: Float, farbe: Int, s: CharSequence, fett: Boolean = false) = TextView(ctx).apply {
            textSize = groesse
            setTextColor(farbe)
            text = s
            if (fett) typeface = Typeface.DEFAULT_BOLD
        }
        fun knopf(s: String, tu: () -> Unit) = Button(ctx).apply {
            text = s
            isAllCaps = false
            textSize = 14f
            minWidth = 0; minimumWidth = 0
            setPadding(px(12), 0, px(12), 0)
            setOnClickListener { tu() }
        }

        /** Reihe von Schaltern, von denen genau einer gilt. */
        fun auswahl(namen: List<String>, gewaehlt: (Int) -> Unit) = LinearLayout(ctx).apply {
            isBaselineAligned = false
            val schalter = namen.mapIndexed { i, s ->
                Button(ctx).apply {
                    text = s
                    isAllCaps = false
                    maxLines = 1
                    setAutoSizeTextTypeUniformWithConfiguration(8, 13, 1, TypedValue.COMPLEX_UNIT_SP)
                    setPadding(px(4), 0, px(4), 0)
                    stateListAnimator = null
                    setTextColor(Color.WHITE)
                    setOnClickListener { gewaehlt(i) }
                }
            }
            fun faerbe(an: Int) = schalter.forEachIndexed { i, b ->
                b.isSelected = i == an
                b.background = GradientDrawable().apply {
                    cornerRadius = 6 * dp
                    setColor(if (i == an) Anzeigetafel.BLAU else Color.TRANSPARENT)
                    setStroke(px(1), if (i == an) Anzeigetafel.BLAU else Anzeigetafel.STRICH)
                }
            }
            schalter.forEachIndexed { i, b ->
                b.setOnClickListener { faerbe(i); gewaehlt(i) }
                addView(b, LinearLayout.LayoutParams(0, px(36), 1f).apply { marginEnd = px(4) })
            }
            faerbe(0)
        }

        // ------------------------------------------------ links: Vergleich
        fun wert(w: Statistikwert, besser: Boolean, links: Boolean) = text(15f, if (besser) Color.WHITE else HELL, SpannableStringBuilder().apply {
            fun teil(s: String, vararg art: Any) { val a = length; append(s); art.forEach { setSpan(it, a, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) } }
            val gross = { teil(w.text, StyleSpan(if (besser) Typeface.BOLD else Typeface.NORMAL)) }
            val klein = { teil(w.zusatz, RelativeSizeSpan(0.72f), ForegroundColorSpan(GRAU)) }
            if (links) { gross(); if (w.zusatz.isNotEmpty()) { append("  "); klein() } } else { if (w.zusatz.isNotEmpty()) { klein(); append("  ") }; gross() }
        }).apply { gravity = if (links) Gravity.START else Gravity.END; maxLines = 1 }

        fun vergleich(z: Statistikzeile) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, px(5), 0, px(5))
            val (a, b) = reihe.map { it.first }
            contentDescription = "${z.titel}: ${reihe.joinToString(", ") { (s, n) -> "$n ${z.werte[s].text}" }}"
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(wert(z.werte[a], z.besser(a), true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(text(12f, GRAU, z.titel).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.5f))
                addView(wert(z.werte[b], z.besser(b), false), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            })
            addView(Balken(ctx, z, a, b), LinearLayout.LayoutParams(MATCH_PARENT, px(4)).apply { topMargin = px(3) })
        }

        val tabelle = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14), 0, px(14), px(16))
            for (g in statistik.gruppen) {
                addView(text(13f, HELL, g.titel, fett = true).apply { gravity = Gravity.CENTER; setPadding(0, px(12), 0, px(2)) })
                g.zeilen.forEach { addView(vergleich(it)) }
            }
            addView(text(11f, GRAU, HINWEIS).apply { setPadding(0, px(14), 0, 0) })
        }
        val namen = LinearLayout(ctx).apply {
            setBackgroundColor(Anzeigetafel.SCHWARZ)
            setPadding(px(14), px(6), px(14), px(6))
            reihe.forEachIndexed { i, (_, n) ->
                addView(text(15f, Color.WHITE, n.uppercase(Locale.GERMANY), fett = true).apply { gravity = if (i == 0) Gravity.START else Gravity.END; maxLines = 1 },
                    LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }
        }

        // ------------------------------------------------ rechts: Aufschläge
        val karte = Aufschlagkarte(ctx) { dialog.dismiss(); spieleAb(it.t) }
        val zahl = text(11f, GRAU, "")
        var wer = 0
        var art = 0
        fun zeichne() {
            val s = statistik.spieler[reihe[wer].first]
            karte.orte = s.orte.filter { art == 0 || it.zweiter == (art == 2) }
            zahl.text = if (s.aufschlaege == 0) "Kein Aufschlag in diesem Video" else "Aufsprung gesehen: ${s.orte.size} von ${s.aufschlaege} · Antippen zeigt ihn"
        }
        val rechts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(6), px(8), px(6))
            addView(LinearLayout(ctx).apply {
                addView(auswahl(reihe.map { it.second }) { wer = it; zeichne() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.2f).apply { marginEnd = px(6) })
                addView(auswahl(listOf("Alle", "1.", "2.")) { art = it; zeichne() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            })
            addView(karte, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(text(12f, HELL, SpannableStringBuilder().apply {
                for ((zeichen, farbe, name) in listOf(Triple("●", GEWONNEN, "Punkt gewonnen"), Triple("○", VERLOREN, "verloren"), Triple("×", GRAU, "Fehler"))) {
                    val i = length
                    append(zeichen)
                    setSpan(ForegroundColorSpan(farbe), i, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(StyleSpan(Typeface.BOLD), i, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    append(" $name    ")
                }
            }).apply { gravity = Gravity.CENTER })
            addView(zahl.apply { gravity = Gravity.CENTER })
        }
        zeichne()

        dialog.setContentView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(GRUND)
            haltAbstand()
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(14), 0, px(6), 0)
                addView(text(14f, HELL, statistik.kopf), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(knopf("Teilen") {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, statistik.text(reihe)), "Statistik teilen"))
                })
                addView(knopf("Schließen") { dialog.dismiss() })
            })
            addView(LinearLayout(ctx).apply {
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(namen)
                    addView(ScrollView(ctx).apply { addView(tabelle) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
                addView(rechts, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        })
        dialog.show()
        return dialog
    }

    private const val HINWEIS = "Die Länge eines Ballwechsels zählt alle Schläge mit dem Aufschlag und ist ungefähr. " +
        "Ass heißt: kein Rückschlag erkannt. ~ heißt, dass das Tempo meist nur geschätzt ist. " +
        "Einen wiederholten Aufschlag (Netzroller) hält die App für einen Fehler. Das änderst du in der Punkteliste mit ⋮."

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

/** Aufschlagfelder aus der Sicht des Aufschlägers, darin jeder Aufschlag an seinem Aufsprung und je Zone die Verteilung. */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Aufschlagkarte(ctx: Context, private val angetippt: (Aufschlagort) -> Unit) : View(ctx) {
    var orte: List<Aufschlagort> = emptyList()
        set(neu) { field = neu; contentDescription = "Karte mit ${neu.size} Aufschlägen"; invalidate() }

    private val dp = resources.displayMetrics.density
    private val sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
    private val flaeche = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linie = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE; strokeWidth = 2 * dp }
    private val teiler = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Anzeigetafel.STRICH; strokeWidth = dp; pathEffect = DashPathEffect(floatArrayOf(4 * dp, 4 * dp), 0f)
    }
    private val zeichen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val schrift = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    /** Ort auf dem Bildschirm; was weiter draußen aufkam, steht am Rand. Breiter als in echt, damit die Zahlen je Zone Platz haben. */
    private fun x(x: Double) = (width / 2 * (1 + x.coerceIn(-RAND + 0.2, RAND - 0.2) / RAND)).toFloat()
    private fun y(y: Double) = (OBEN_SP * sp + (height - (OBEN_SP + UNTEN_SP) * sp) * (1 - y.coerceIn(0.0, TIEFE - 0.2) / TIEFE)).toFloat()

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

        fun text(s: String, um: Double, grundlinie: Float, groesse: Float, farbe: Int, fett: Boolean = false) {
            schrift.textSize = groesse * sp
            schrift.color = farbe
            schrift.typeface = if (fett) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            c.drawText(s, x(um), grundlinie, schrift)
        }
        for (h in Haelfte.entries) {
            val s = if (h == Haelfte.EINSTAND) -1 else 1
            text(if (h == Haelfte.EINSTAND) "bei Einstand" else "bei Vorteil", s * b / 2, 12 * sp, 11f, GRAU)
            val drin = orte.filter { it.haelfte == h && it.drin }
            for (z in Zone.entries) {
                val um = s * b * (2 - z.ordinal + 0.5) / 3
                text(z.text, um, y(0.0) + 14 * sp, 10f, GRAU)
                val hier = drin.filter { it.zone == z }
                if (hier.isEmpty()) continue
                text("${Math.round(100.0 * hier.size / drin.size)} %", um, y(0.0) - 17 * sp, 13f, Color.WHITE, fett = true)
                text("${hier.count { it.gewonnen }}/${hier.size} gew.", um, y(0.0) - 5 * sp, 9f, HELL)
            }
        }
        val r = 5 * dp
        for (o in orte.sortedBy { it.drin }) {
            val px = x(o.x); val py = y(o.y)
            if (!o.drin) {
                zeichen.color = GRAU
                zeichen.strokeWidth = 2 * dp
                c.drawLine(px - 0.8f * r, py - 0.8f * r, px + 0.8f * r, py + 0.8f * r, zeichen)
                c.drawLine(px - 0.8f * r, py + 0.8f * r, px + 0.8f * r, py - 0.8f * r, zeichen)
                continue
            }
            flaeche.color = Anzeigetafel.SCHWARZ // Rand, damit sich Nachbarn abheben
            c.drawCircle(px, py, r + 2 * dp, flaeche)
            if (o.gewonnen) { flaeche.color = GEWONNEN; c.drawCircle(px, py, r, flaeche) }
            else { zeichen.color = VERLOREN; zeichen.strokeWidth = 2.5f * dp; c.drawCircle(px, py, r - dp, zeichen) }
        }
    }

    /** Wo dieser Aufschlag in der Ansicht liegt. */
    internal fun ort(o: Aufschlagort) = floatArrayOf(x(o.x), y(o.y))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action != MotionEvent.ACTION_UP) return true
        fun weit(o: Aufschlagort) = ort(o).let { hypot(it[0] - e.x, it[1] - e.y) }
        orte.minByOrNull(::weit)?.takeIf { weit(it) < 28 * dp }?.let(angetippt)
        return true
    }

    private companion object {
        const val RAND = 4.9 // m; so weit ist neben der Mitte
        const val TIEFE = 8.0 // und so weit hinter dem Netz zu sehen
        const val OBEN_SP = 16f // Platz für die Beschriftung
        const val UNTEN_SP = 18f
    }
}
