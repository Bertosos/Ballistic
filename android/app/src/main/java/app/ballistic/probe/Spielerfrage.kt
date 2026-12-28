package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.ballistic.probe.Bausteine.AUF_GELB
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.HOCH
import app.ballistic.probe.Bausteine.RAND
import app.ballistic.probe.Bausteine.TIEF
import app.ballistic.probe.Bausteine.flaeche
import app.ballistic.probe.Bausteine.haken
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text

/** Fragt, wie die beiden Spieler heißen, mit welcher Hand sie spielen und wer auf den Bildern wer ist. */
@SuppressLint("SetTextI18n")
object Spielerfrage {
    private const val LAENGE = 14 // Buchstaben; mehr passt nicht in die Punkteliste

    /** Eingabefeld für eine Zeile. letztes: Danach ist die Tastatur fertig, sonst springt sie ins nächste. */
    internal fun eingabe(ctx: Context, was: String, s: String, letztes: Boolean) = EditText(ctx).apply {
        hint = was
        contentDescription = was
        setText(s)
        setSelection(text.length)
        // Quer gehalten würde die Tastatur sonst den ganzen Bildschirm füllen
        imeOptions = (if (letztes) EditorInfo.IME_ACTION_DONE else EditorInfo.IME_ACTION_NEXT) or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        maxLines = 1
        textSize = 22f
        typeface = Schrift.fett(ctx)
        setTextColor(HELL); setHintTextColor(GRAU)
        setPadding(ctx.px(12), 0, ctx.px(12), 0)
        fun rahme(an: Boolean) { background = ctx.flaeche(TIEF, if (an) GELB else RAND, if (an) 2f else 1.5f) }
        rahme(false)
        setOnFocusChangeListener { _, an -> rahme(an) }
    }

    /** Beide Namen und Linkshänder eingeben, vorbelegt mit bisher oder denen vom letzten Mal. fertig bekommt null, wenn es ohne Namen weitergehen soll. */
    fun namen(ctx: Context, bisher: Spielerpaar?, weiter: String, ohne: String, fertig: (Spielerpaar?) -> Unit) {
        val prefs = ctx.getSharedPreferences("spieler", Context.MODE_PRIVATE)
        fun feld(nr: Int, s: String?) = eingabe(ctx, "Spieler $nr", s ?: prefs.getString("name$nr", "").orEmpty(), letztes = nr == 2).apply {
            contentDescription = "Name Spieler $nr"
            filters = arrayOf(InputFilter.LengthFilter(LAENGE))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
        }
        fun hand(nr: Int, links: Boolean?) = ctx.haken("Linkshänder", links ?: prefs.getBoolean("links$nr", false)).apply { contentDescription = "Spieler $nr ist Linkshänder" }
        val a = feld(1, bisher?.a); val b = feld(2, bisher?.b)
        val linksA = hand(1, bisher?.linksA); val linksB = hand(2, bisher?.linksB)
        fun spalte(name: EditText, hand: CheckBox) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(name, LinearLayout.LayoutParams(MATCH_PARENT, ctx.px(52)))
            addView(hand)
        }
        // Neben der Tastatur ist wenig Platz: beide Felder nebeneinander, die Knöpfe oben
        val blatt = Blatt(ctx, "Wer spielt?", breit = null)
        blatt.inhalt.addView(LinearLayout(ctx).apply {
            addView(spalte(a, linksA), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = ctx.px(14) })
            addView(spalte(b, linksB), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(6) })
        blatt.hinweis("Höchstens $LAENGE Buchstaben. Danach zeigst du auf Bildern, wer wer ist.")
        blatt.antwort(ohne) { fertig(null) }.antwort("Abbrechen").antwort(weiter, haupt = true, schliesst = false) {
            val x = a.text.toString().trim(); val y = b.text.toString().trim()
            when {
                x.isEmpty() && y.isEmpty() -> { blatt.dismiss(); fertig(null) }
                x.isEmpty() || y.isEmpty() -> Toast.makeText(ctx, "Bitte beide Namen eingeben.", Toast.LENGTH_SHORT).show()
                x.equals(y, ignoreCase = true) -> Toast.makeText(ctx, "Bitte zwei verschiedene Namen eingeben.", Toast.LENGTH_SHORT).show()
                else -> {
                    prefs.edit().putString("name1", x).putString("name2", y).putBoolean("links1", linksA.isChecked).putBoolean("links2", linksB.isChecked).apply()
                    blatt.dismiss()
                    fertig(Spielerpaar(x, y, linksA.isChecked, linksB.isChecked))
                }
            }
        }.show()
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
        val wahl = Array(fragen.size) { i -> if (fragen[i].name in w.unklar) Bildwahl.UNKLAR else if (w.istA(fragen[i].zeile, fragen[i].seite) == true) Bildwahl.ERSTER else Bildwahl.ZWEITER }
        fun kachel(i: Int) = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val rand = ctx.px(3)
            setPadding(rand, rand, rand, rand)
            val bild = ImageView(ctx).apply { setImageBitmap(fragen[i].bild); scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(TIEF) } // ganz zeigen, nicht verzerren
            val zeile = ctx.text(17f, HELL, "", fett = true).apply { gravity = Gravity.CENTER; maxLines = 1; includeFontPadding = false; setAutoSizeTextTypeUniformWithConfiguration(10, 17, 1, TypedValue.COMPLEX_UNIT_SP) }
            val zeit = ctx.text(14f, GRAU, Wertung.uhr(fragen[i].zeile.punkt.t).substringBefore(',')).apply { gravity = Gravity.CENTER; includeFontPadding = false }
            addView(bild, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(zeit, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(2) })
            addView(zeile, LinearLayout.LayoutParams(MATCH_PARENT, ctx.px(24)))
            fun zeige() {
                val erster = wahl[i] == Bildwahl.ERSTER
                zeile.text = when (wahl[i]) { Bildwahl.ERSTER -> n.a; Bildwahl.ZWEITER -> n.b; Bildwahl.UNKLAR -> "?" }
                contentDescription = "Bild ${i + 1}: " + when (wahl[i]) { Bildwahl.ERSTER -> n.a; Bildwahl.ZWEITER -> "nicht ${n.a}"; Bildwahl.UNKLAR -> "nicht zu erkennen" }
                bild.alpha = if (wahl[i] == Bildwahl.UNKLAR) 0.25f else 1f
                background = if (erster) ctx.flaeche(GELB) else ctx.flaeche(HOCH, RAND)
                zeile.setTextColor(if (erster) AUF_GELB else HELL); zeit.setTextColor(if (erster) AUF_GELB else GRAU)
            }
            zeige()
            setOnClickListener { wahl[i] = Bildwahl.entries[(wahl[i].ordinal + 1) % 3]; zeige() }
        }
        val blatt = Blatt(ctx, "Auf welchen Bildern ist ${n.a}?", breit = null)
        blatt.hinweis((if (runde == 1) "Tippe alle an, auf denen ${n.a} zu sehen ist." else "Aus diesen Abschnitten fehlt noch ein Bild. Stimmen die Namen? Sonst antippen.") + " Zweimal tippen: nicht zu erkennen.")
        val spalten = ((ctx.resources.displayMetrics.widthPixels - ctx.px(130)) / ctx.px(KACHEL_B + 7)).coerceAtLeast(2) // Kameraloch, Android-Tasten und Rand abgezogen
        for (reihe in fragen.indices.chunked(spalten)) blatt.inhalt.addView(LinearLayout(ctx).apply {
            for (i in reihe) addView(kachel(i), LinearLayout.LayoutParams(ctx.px(KACHEL_B), ctx.px(KACHEL_H)).apply { setMargins(0, 0, ctx.px(7), ctx.px(7)) })
        })
        fun uebernimm() {
            w.merkeUnklar(fragen.indices.associate { fragen[it].name to (wahl[it] == Bildwahl.UNKLAR) })
            w.zeige(fragen.zip(wahl).filter { it.second != Bildwahl.UNKLAR }.map { (f, x) -> Triple(f.zeile, f.seite, x == Bildwahl.ERSTER) }, ersetze = runde == 1)
            blatt.dismiss()
            fertig()
            if (runde < RUNDEN) werIstWer(ctx, w, runde + 1, fertig)
        }
        blatt.antwort("Später").antwort("Fertig", haupt = true, schliesst = false) {
            if (runde > 1 || Bildwahl.ERSTER in wahl) uebernimm()
            else if (Bildwahl.ZWEITER !in wahl) Toast.makeText(ctx, "Auf mindestens einem Bild muss jemand zu erkennen sein.", Toast.LENGTH_SHORT).show()
            // Vielleicht hat er nur vergessen, etwas anzutippen; es kann aber auch wirklich überall der andere sein
            else Blatt.frage(ctx, "${n.a} ist auf keinem Bild?", "Dann ist auf ${if (fragen.size == 1) "dem Bild" else "allen Bildern"} ${n.b} zu sehen.", "Ja, überall ${n.b}", "Zurück") { uebernimm() }
        }.show()
    }

    private enum class Bildwahl { ZWEITER, ERSTER, UNKLAR }

    /** Es gibt keine Bilder, etwa weil die Spieler nie ganz zu sehen waren. */
    private fun ohneBilder(ctx: Context, w: Wertung, fertig: () -> Unit) {
        val n = w.namen ?: return
        Blatt(ctx, "Wer steht beim ersten Punkt vorn?").apply {
            for ((name, erster) in listOf(n.a to true, n.b to false)) eintrag(name, R.drawable.kreis_aus) { w.ordneZu(0, erster); fertig() }
            antwort("Später")
        }.show()
    }

    private const val KACHEL_B = 100
    private const val KACHEL_H = 132
    private const val RUNDEN = 3
}
