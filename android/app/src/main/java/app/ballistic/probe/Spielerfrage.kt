package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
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

    /** Bilder beider Spieler zeigen; ein Tipp ordnet die Namen zu. */
    fun werIstWer(ctx: Context, w: Wertung, fertig: () -> Unit) {
        val n = w.namen ?: return
        if (w.zeilen.isEmpty()) return
        val bilder = Spielersuche.bilder(ctx, w.uri, w.zeilen)
        val dp = ctx.resources.displayMetrics.density
        fun px(d: Int) = (d * dp).toInt()
        lateinit var dialog: AlertDialog
        fun knopf(links: String, rechts: String, linksIstA: Boolean) = Button(ctx).apply {
            text = "Links $links, rechts $rechts"
            isAllCaps = false
            setOnClickListener { w.ordneZu(0, linksIstA); dialog.dismiss(); fertig() }
        }
        fun gruppe(l: List<Bitmap>, wo: String) = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER
            if (l.isEmpty()) addView(TextView(ctx).apply { text = "Beim ersten Punkt $wo"; textSize = 15f; gravity = Gravity.CENTER })
            for (b in l) addView(ImageView(ctx).apply { setImageBitmap(b); adjustViewBounds = true; contentDescription = "Spieler $wo" },
                LinearLayout.LayoutParams(WRAP_CONTENT, px(BILD_DP)).apply { setMargins(px(2), 0, px(2), 0) })
        }
        dialog = AlertDialog.Builder(ctx).setTitle("Wer ist wer?").setView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(16), px(4), px(16), 0)
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(gruppe(bilder[0], "vorn"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(TextView(ctx).apply { setBackgroundColor(Color.GRAY) }, LinearLayout.LayoutParams(px(1), px(BILD_DP)).apply { setMargins(px(8), 0, px(8), 0) })
                addView(gruppe(bilder[1], "hinten"), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            })
            addView(LinearLayout(ctx).apply {
                setPadding(0, px(8), 0, 0)
                addView(knopf(n.a, n.b, true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(knopf(n.b, n.a, false), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }).setNegativeButton("Später", null).show()
    }

    private const val BILD_DP = 130
}
