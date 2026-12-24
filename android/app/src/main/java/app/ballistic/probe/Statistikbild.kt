package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.GRUND
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Statistikfenster.namenszeile
import app.ballistic.probe.Statistikfenster.vergleiche
import java.util.Locale
import kotlin.concurrent.thread

/** Die Statistik als ein langes Bild im Hochformat zum Aufheben und Verschicken: Ergebnis, alle Werte und die Karten beider Spieler. */
@SuppressLint("SetTextI18n")
object Statistikbild {
    const val BREITE = 1080 // Pixel
    private const val DPI = 480 // damit das Bild von jedem Handy gleich aussieht: 360 dp breit

    /** satz: ab 0; null: das ganze Match. */
    fun zeichne(ctx: Context, wertung: Wertung, satz: Int?): Bitmap {
        val fest = ctx.createConfigurationContext(Configuration(ctx.resources.configuration).apply { densityDpi = DPI; fontScale = 1f })
        val v = baue(ContextThemeWrapper(fest, android.R.style.Theme_DeviceDefault_NoActionBar), wertung, satz)
        v.measure(MeasureSpec.makeMeasureSpec(BREITE, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        v.layout(0, 0, v.measuredWidth, v.measuredHeight)
        return Bitmap.createBitmap(BREITE, v.measuredHeight, Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
    }

    /** Legt das Bild in die Galerie und bietet an, es zu öffnen oder zu verschicken. fenster: Darüber erscheint die Meldung. */
    fun speichere(ctx: Context, wertung: Wertung, satz: Int?, fenster: Dialog) {
        val app = ctx.applicationContext
        val name = "Statistik ${wertung.erg.name.substringBeforeLast('.')}${satz?.let { " Satz ${it + 1}" }.orEmpty()}.png"
        fun fertig(r: Result<Uri>) {
            if (!fenster.isShowing) {
                Toast.makeText(app, if (r.isSuccess) "Das Bild liegt in der Galerie." else "Das Bild konnte nicht gespeichert werden.", Toast.LENGTH_LONG).show()
                return
            }
            val m = AlertDialog.Builder(ctx).setPositiveButton("OK", null)
            r.onSuccess { bild ->
                fun oeffne(i: Intent, titel: String) = ctx.startActivity(Intent.createChooser(i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), titel))
                m.setTitle("Bild gespeichert")
                    .setMessage("Das Bild liegt in der Galerie im Ordner „Ballistic“. Messenger verkleinern lange Bilder oft so stark, dass man sie nicht mehr lesen kann. Schick es dort als Datei oder Dokument.")
                    .setNegativeButton("Ansehen") { _, _ -> oeffne(Intent(Intent.ACTION_VIEW).setDataAndType(bild, "image/png"), "Bild ansehen") }
                    .setNeutralButton("Teilen") { _, _ -> oeffne(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, bild), "Bild teilen") }
            }.onFailure { m.setTitle("Speichern hat nicht geklappt").setMessage(it.message ?: it.toString()) }
            m.show()
        }
        // Ansichten zeichnet nur der Hauptthread; das Packen dauert länger und läuft daneben
        val bild = runCatching { zeichne(ctx, wertung, satz) }.getOrElse { return fertig(Result.failure(it)) }
        Toast.makeText(app, "Bild wird gespeichert …", Toast.LENGTH_SHORT).show()
        thread {
            val r = runCatching { Galerie.bild(app, name, bild) }
            Handler(Looper.getMainLooper()).post { fertig(r) }
        }
    }

    private fun baue(ctx: Context, wertung: Wertung, satz: Int?): View = with(ctx) {
        val statistik = wertung.statistik(satz)
        val reihe = wertung.reihe.map { it to wertung.spieler(it) }
        val seite = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(GRUND) }
        fun rand(oben: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(px(14), px(oben), px(14), 0) }

        seite.addView(text(22f, Color.WHITE, satz?.let { "Satz ${it + 1}" } ?: if (wertung.satzstaende.size > 1) "Ganzes Match" else "Statistik", fett = true), rand(18))
        seite.addView(text(12f, GRAU, wertung.erg.name.substringBeforeLast('.')).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE }, rand(2))
        seite.addView(ergebnis(ctx, wertung, reihe, satz), rand(12))
        seite.addView(namenszeile(reihe), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, px(20), 0, px(8)) })
        seite.addView(LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; vergleiche(statistik, reihe) }, rand())

        for ((p, name) in reihe) {
            val s = statistik.spieler[p]
            // Titel, wie viele von allen zu sehen waren, Karte und ihre Höhe
            val karten = listOf(
                Triple("Aufschläge", s.orte.size to s.aufschlaege, Aufschlagkarte(ctx) { }.apply { orte = s.orte } to 260),
                Triple("Wohin die Schläge gingen", s.platzierung.size to s.schlaege, Schlagkarte(ctx) { }.apply { stelle(s.platzierung, eigenesFeld = false) } to 320),
                Triple("Von wo sie geschlagen wurden", s.position.size to s.schlaege, Schlagkarte(ctx) { }.apply { stelle(s.position, eigenesFeld = true) } to 320),
            ).filter { it.second.first > 0 }
            if (karten.isEmpty()) continue
            seite.addView(text(15f, Color.WHITE, name.uppercase(Locale.GERMANY), fett = true).apply { setBackgroundColor(Anzeigetafel.SCHWARZ); setPadding(px(14), px(6), px(14), px(6)); maxLines = 1 },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(26) })
            for ((titel, zahl, karte) in karten) {
                seite.addView(text(13f, HELL, titel, fett = true).apply { gravity = Gravity.CENTER }, rand(14))
                seite.addView(text(11f, GRAU, "gesehen bei ${zahl.first} von ${zahl.second}").apply { gravity = Gravity.CENTER }, rand())
                seite.addView(karte.first, LinearLayout.LayoutParams(MATCH_PARENT, px(karte.second)).apply { setMargins(px(14), px(6), px(14), px(6)) })
                seite.addView(text(12f, HELL, Statistikfenster.legende(aufschlag = karte.first is Aufschlagkarte)).apply { gravity = Gravity.CENTER }, rand())
            }
        }
        seite.addView(text(11f, GRAU, Statistikfenster.HINWEIS), rand(26))
        seite.addView(text(11f, GRAU, "Aus dem Video ausgewertet mit Ballistic ${Ergebnis.fassung(ctx)}"), rand(8).apply { bottomMargin = px(18) })
        seite
    }

    /** Spiele je Satz; der Sieger eines Satzes steht hell. */
    private fun ergebnis(ctx: Context, wertung: Wertung, reihe: List<Pair<Int, String>>, satz: Int?) = with(ctx) {
        val saetze = wertung.satzstaende.let { if (satz == null) it else listOfNotNull(it.getOrNull(satz)) }
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = px(8).toFloat(); setColor(Anzeigetafel.SCHWARZ) }
            setPadding(px(14), px(8), px(10), px(8))
            for ((p, name) in reihe) addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, px(3), 0, px(3))
                addView(text(18f, Color.WHITE, name.uppercase(Locale.GERMANY), fett = true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                for (s in saetze) {
                    val vorn = s[p] > s[1 - p]
                    addView(text(22f, if (vorn) Color.WHITE else GRAU, "${s[p]}", fett = vorn).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(px(36), WRAP_CONTENT))
                }
            })
        }
    }
}
