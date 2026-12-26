package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Fragt, wie die beiden Spieler heißen, mit welcher Hand sie spielen und wer auf den Bildern wer ist. */
@SuppressLint("SetTextI18n")
object Spielerfrage {
    private const val LAENGE = 14 // Buchstaben; mehr passt nicht in die Punkteliste

    /** Beide Namen und Linkshänder eingeben, vorbelegt mit bisher oder denen vom letzten Mal. fertig bekommt null, wenn es ohne Namen weitergehen soll. */
    fun namen(ctx: Context, bisher: Spielerpaar?, weiter: String, ohne: String, fertig: (Spielerpaar?) -> Unit) {
        val dp = ctx.resources.displayMetrics.density
        val prefs = ctx.getSharedPreferences("spieler", Context.MODE_PRIVATE)
        fun feld(nr: Int, s: String?) = EditText(ctx).apply {
            hint = "Spieler $nr"
            contentDescription = "Name Spieler $nr"
            filters = arrayOf(InputFilter.LengthFilter(LAENGE))
            setText(s ?: prefs.getString("name$nr", ""))
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            // Quer gehalten würde die Tastatur sonst den ganzen Bildschirm füllen
            imeOptions = (if (nr == 1) EditorInfo.IME_ACTION_NEXT else EditorInfo.IME_ACTION_DONE) or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            maxLines = 1
        }
        fun hand(nr: Int, links: Boolean?) = CheckBox(ctx).apply {
            text = "Linkshänder"
            contentDescription = "Spieler $nr ist Linkshänder"
            isChecked = links ?: prefs.getBoolean("links$nr", false)
        }
        val a = feld(1, bisher?.a); val b = feld(2, bisher?.b)
        val linksA = hand(1, bisher?.linksA); val linksB = hand(2, bisher?.linksB)
        fun spalte(name: EditText, hand: CheckBox) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(hand)
        }
        val dialog = AlertDialog.Builder(ctx).setTitle("Wer spielt?")
            .setView(ScrollView(ctx).apply { addView(LinearLayout(ctx).apply { // Neben der Tastatur ist wenig Platz
                setPadding((20 * dp).toInt(), 0, (20 * dp).toInt(), 0)
                addView(spalte(a, linksA), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = (12 * dp).toInt() })
                addView(spalte(b, linksB), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }) })
            .setPositiveButton(weiter, null).setNeutralButton(ohne) { _, _ -> fertig(null) }.setNegativeButton("Abbrechen", null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val x = a.text.toString().trim(); val y = b.text.toString().trim()
            when {
                x.isEmpty() && y.isEmpty() -> { dialog.dismiss(); fertig(null) }
                x.isEmpty() || y.isEmpty() -> Toast.makeText(ctx, "Bitte beide Namen eingeben.", Toast.LENGTH_SHORT).show()
                x.equals(y, ignoreCase = true) -> Toast.makeText(ctx, "Bitte zwei verschiedene Namen eingeben.", Toast.LENGTH_SHORT).show()
                else -> {
                    prefs.edit().putString("name1", x).putString("name2", y).putBoolean("links1", linksA.isChecked).putBoolean("links2", linksB.isChecked).apply()
                    dialog.dismiss()
                    fertig(Spielerpaar(x, y, linksA.isChecked, linksB.isChecked))
                }
            }
        }
    }

    /**
     * Bilder aus dem ganzen Video zeigen; der Nutzer tippt alle an, auf denen der erste der beiden Namen zu sehen ist. Daran richtet
     * sich, wer bei welchem Punkt wo steht. Das geht beliebig oft; was zuletzt galt, ist angekreuzt. runde ab 2: nur Abschnitte, aus
     * denen er noch kein Bild zugeordnet hat, etwa weil die App erst durch seine Antworten einen Seitenwechsel gefunden hat. War jemand
     * nicht zu erkennen, zeigt sie dann ein anderes Bild oder fragt nicht mehr.
     */
    fun werIstWer(ctx: Context, w: Wertung, runde: Int = 1, fertig: () -> Unit) {
        val n = w.namen ?: return
        if (w.zeilen.isEmpty()) return
        val fragen = Spielersuche.fragen(ctx, w.uri, w.zeilen, alle = runde == 1, w.unklar)
        if (fragen.isEmpty()) { if (runde == 1) ohneBilder(ctx, w, fertig); return }
        val dp = ctx.resources.displayMetrics.density
        fun px(d: Int) = (d * dp).toInt()
        val wahl = Array(fragen.size) { i -> if (fragen[i].name in w.unklar) Bildwahl.UNKLAR else if (w.istA(fragen[i].zeile, fragen[i].seite) == true) Bildwahl.ERSTER else Bildwahl.ZWEITER }
        fun kachel(i: Int) = TextView(ctx).apply {
            val bild = BitmapDrawable(ctx.resources, fragen[i].bild)
            val rand = GradientDrawable()
            background = LayerDrawable(arrayOf(ColorDrawable(Color.BLACK), bild, rand)).apply {
                // Ganz zeigen, nicht verzerren
                val faktor = minOf(px(KACHEL_B).toFloat() / fragen[i].bild.width, px(KACHEL_H).toFloat() / fragen[i].bild.height)
                setLayerSize(1, (fragen[i].bild.width * faktor).toInt(), (fragen[i].bild.height * faktor).toInt())
                setLayerGravity(1, Gravity.CENTER)
            }
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            textSize = 12f
            maxLines = 2
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            setShadowLayer(4 * dp, 0f, 0f, Color.BLACK)
            fun zeige() {
                val zeit = Wertung.uhr(fragen[i].zeile.punkt.t).substringBefore(',')
                text = zeit + "\n" + when (wahl[i]) { Bildwahl.ERSTER -> "✓ ${n.a}"; Bildwahl.ZWEITER -> n.b; Bildwahl.UNKLAR -> "?" }
                setTextColor(if (wahl[i] == Bildwahl.ERSTER) Color.WHITE else Color.LTGRAY)
                contentDescription = "Bild ${i + 1}: " + when (wahl[i]) { Bildwahl.ERSTER -> n.a; Bildwahl.ZWEITER -> "nicht ${n.a}"; Bildwahl.UNKLAR -> "nicht zu erkennen" }
                rand.setColor(if (wahl[i] == Bildwahl.UNKLAR) 0xAA000000.toInt() else Color.TRANSPARENT)
                rand.setStroke(px(if (wahl[i] == Bildwahl.ERSTER) 4 else 1), if (wahl[i] == Bildwahl.ERSTER) Anzeigetafel.BLAU else Color.GRAY)
            }
            zeige()
            setOnClickListener { wahl[i] = Bildwahl.entries[(wahl[i].ordinal + 1) % 3]; zeige() }
        }
        val dialog = AlertDialog.Builder(ctx).setTitle("Auf welchen Bildern ist ${n.a}?").setView(ScrollView(ctx).apply {
            isScrollbarFadingEnabled = false
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(20), 0, px(20), 0)
                addView(TextView(ctx).apply {
                    text = (if (runde == 1) "Tippe alle an, auf denen ${n.a} zu sehen ist." else "Aus diesen Abschnitten fehlt noch ein Bild. Stimmen die Namen? Sonst antippen.") + " Zweimal tippen: nicht zu erkennen."
                    textSize = 13f
                    setPadding(0, 0, 0, px(6))
                })
                val spalten = ((ctx.resources.displayMetrics.widthPixels * BREITE - px(56)) / px(KACHEL_B + 6)).toInt().coerceAtLeast(2)
                for (reihe in fragen.indices.chunked(spalten)) addView(LinearLayout(ctx).apply {
                    isBaselineAligned = false
                    for (i in reihe) addView(kachel(i), LinearLayout.LayoutParams(px(KACHEL_B), px(KACHEL_H)).apply { setMargins(0, 0, px(6), px(6)) })
                })
            })
        }).setPositiveButton("Fertig", null).setNegativeButton("Später", null).show()
        dialog.window?.setLayout((ctx.resources.displayMetrics.widthPixels * BREITE).toInt(), WRAP_CONTENT)
        fun uebernimm() {
            w.merkeUnklar(fragen.indices.associate { fragen[it].name to (wahl[it] == Bildwahl.UNKLAR) })
            w.zeige(fragen.zip(wahl).filter { it.second != Bildwahl.UNKLAR }.map { (f, x) -> Triple(f.zeile, f.seite, x == Bildwahl.ERSTER) }, ersetze = runde == 1)
            dialog.dismiss()
            fertig()
            if (runde < RUNDEN) werIstWer(ctx, w, runde + 1, fertig)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (runde > 1 || Bildwahl.ERSTER in wahl) uebernimm()
            else if (Bildwahl.ZWEITER !in wahl) Toast.makeText(ctx, "Auf mindestens einem Bild muss jemand zu erkennen sein.", Toast.LENGTH_SHORT).show()
            // Vielleicht hat er nur vergessen, etwas anzutippen; es kann aber auch wirklich überall der andere sein
            else AlertDialog.Builder(ctx).setTitle("${n.a} ist auf keinem Bild?").setMessage("Dann ist auf ${if (fragen.size == 1) "dem Bild" else "allen Bildern"} ${n.b} zu sehen.")
                .setPositiveButton("Ja, überall ${n.b}") { _, _ -> uebernimm() }.setNegativeButton("Zurück", null).show()
        }
    }

    private enum class Bildwahl { ZWEITER, ERSTER, UNKLAR }

    /** Es gibt keine Bilder, etwa weil die Spieler nie ganz zu sehen waren. */
    private fun ohneBilder(ctx: Context, w: Wertung, fertig: () -> Unit) {
        val n = w.namen ?: return
        AlertDialog.Builder(ctx).setTitle("Wer steht beim ersten Punkt vorn?").setItems(arrayOf(n.a, n.b)) { _, i -> w.ordneZu(0, i == 0); fertig() }
            .setNegativeButton("Später", null).show()
    }

    private const val KACHEL_B = 86
    private const val KACHEL_H = 112
    private const val BREITE = 0.92 // Anteil des Bildschirms
    private const val RUNDEN = 3
}
