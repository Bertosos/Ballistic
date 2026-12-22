package app.ballistic.probe

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Ballnetz
import app.ballistic.kern.Kalibrierung
import app.ballistic.kern.YuvBild
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Ein vorhandenes Video am Handy auswerten und ansehen: Platz einpassen, auswerten, Player. */
class VideoActivity : Activity() {
    private lateinit var uri: Uri
    private val abbruch = AtomicBoolean(false)
    private var spieler: Abspieler? = null
    private val prefs by lazy { getSharedPreferences("platz", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.setBackgroundColor(Color.BLACK)
        uri = intent.data ?: return finish()
        val fertig = Ergebnis.lade(this, uri)
        if (fertig != null) zeigePlayer(fertig) else bereiteVor()
    }

    override fun onPause() {
        spieler?.spiele(false)
        super.onPause()
    }

    override fun onDestroy() {
        abbruch.set(true)
        super.onDestroy()
    }

    // ------------------------------------------------------------ kleine Bausteine
    private fun knopf(text: String, tu: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { tu() }
    }

    private fun zeile(vararg v: View) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(12, 4, 12, 4)
        v.forEach { addView(it) }
    }

    private fun hinweis(s: String) = TextView(this).apply { text = s; setTextColor(Color.WHITE); textSize = 15f; setPadding(20, 8, 20, 8) }

    private fun imHintergrund(tu: () -> Unit) = Thread {
        try {
            tu()
        } catch (t: Throwable) {
            if (!abbruch.get()) runOnUiThread { fehler(t) }
        }
    }.start()

    private fun fehler(t: Throwable) {
        if (isDestroyed) return
        AlertDialog.Builder(this).setTitle("Das hat nicht geklappt").setMessage(t.message ?: t.toString())
            .setPositiveButton("Zurück") { _, _ -> finish() }.setOnCancelListener { finish() }.show()
    }

    private fun dateiname(): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "Video"

    // ------------------------------------------------------------ Schritt 1: Platz einpassen
    private fun bereiteVor() {
        val text = hinweis("Video wird gelesen …")
        setContentView(FrameLayout(this).apply { addView(text, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER)) })
        imHintergrund {
            val bg = Dekoder(this, uri, null).use { d ->
                check(d.drehung % 180 == 0) { "Das Video ist hochkant aufgenommen. Bitte das Handy quer halten." }
                leererPlatz(d, abbruch) { p -> runOnUiThread { text.text = "Video wird gelesen … $p %" } }
            }
            val b = bitmap(bg)
            runOnUiThread { if (!isDestroyed) zeigeKalibrierung(bg, b) }
        }
    }

    private fun startpunkte(w: Int, h: Int): Map<String, DoubleArray> = VORGABE.mapValues { (n, p) ->
        doubleArrayOf(prefs.getFloat("$n.x", p[0]).toDouble() * w, prefs.getFloat("$n.y", p[1]).toDouble() * h)
    }

    private fun merkePunkte(p: Map<String, DoubleArray>, w: Int, h: Int) = prefs.edit().apply {
        for ((n, q) in p) { putFloat("$n.x", (q[0] / w).toFloat()); putFloat("$n.y", (q[1] / h).toFloat()) }
    }.apply()

    private fun zeigeKalibrierung(bg: YuvBild, b: Bitmap) {
        val text = hinweis("")
        lateinit var ansicht: KalibrierAnsicht
        lateinit var los: Button
        lateinit var anpassen: Button
        fun haken(name: String, merker: String) = CheckBox(this).apply {
            this.text = name
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean(merker, false)
        }
        val swing = haken("SwingVision-Einblendung", "swing")
        val gruendlich = haken("Gründlich (dauert 3×)", "gruendlich")
        val doppel = haken("Doppel", "doppel")

        fun passeAn() {
            anpassen.isEnabled = false
            ansicht.isEnabled = false
            text.text = "Linien werden gesucht …"
            val p = ansicht.punkte.mapValues { it.value.copyOf() }
            Thread {
                val r = runCatching { Kalibrierung.ausLinien(bg.grau(), p) }
                runOnUiThread {
                    anpassen.isEnabled = true
                    ansicht.isEnabled = true
                    val k = r.getOrNull()
                    val gut = k != null && k.fehlerPx < 2 && k.kamera.zentrum[2] in 0.5..15.0
                    ansicht.kalibrierung = if (gut) k else null
                    los.isEnabled = gut
                    text.text = if (k != null && gut) {
                        String.format(Locale.GERMANY, "Kamera %.1f m hoch, Linien auf %.1f Pixel genau. Liegen die grünen Linien richtig?", k.kamera.zentrum[2], k.fehlerPx)
                    } else {
                        "Linien nicht gefunden. Zieh die 5 Kreise auf die Linienkreuzungen, dann „Linien anpassen“."
                    }
                }
            }.start()
        }

        ansicht = KalibrierAnsicht(this, b, startpunkte(bg.w, bg.h)) {
            los.isEnabled = false
            text.text = "Gelbe Linien grob auf den Platz legen, dann „Linien anpassen“."
        }
        anpassen = knopf("Linien anpassen") { passeAn() }
        los = knopf("Auswerten ▶") {
            val k = ansicht.kalibrierung ?: return@knopf
            if (!Modell.vorhanden(this)) {
                AlertDialog.Builder(this).setTitle("Modell fehlt")
                    .setMessage("Bitte einmal im Hauptmenü „KI-Test: Modelle laden (ZIP)“ antippen und ballistic-ki-test.zip auswählen.")
                    .setPositiveButton("OK", null).show()
                return@knopf
            }
            merkePunkte(ansicht.punkte, bg.w, bg.h)
            prefs.edit().putBoolean("swing", swing.isChecked).putBoolean("gruendlich", gruendlich.isChecked).putBoolean("doppel", doppel.isChecked).apply()
            werteAus(bg, k, swing.isChecked, gruendlich.isChecked, doppel.isChecked)
        }.apply { isEnabled = false }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text)
            addView(ansicht, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(zeile(anpassen, los, swing, gruendlich, doppel))
        })
        passeAn()
    }

    // ------------------------------------------------------------ Schritt 2: auswerten
    private fun werteAus(bg: YuvBild, k: Kalibrierung, swing: Boolean, gruendlich: Boolean, doppel: Boolean) {
        val text = hinweis("Modell wird geladen …")
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(text, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(knopf("Abbrechen") { finish() }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        })
        imHintergrund {
            val e = Modell(this).use { m ->
                werteVideoAus(this, uri, dateiname(), bg, k, m, m.chip, swing, gruendlich, doppel, abbruch) { s -> runOnUiThread { text.text = s } }
            }
            e.speichere(this)
            runOnUiThread { if (!isDestroyed) zeigePlayer(e) }
        }
    }

    // ------------------------------------------------------------ Schritt 3: ansehen
    private fun zeigePlayer(e: Ergebnis) {
        val einblendung = Einblendung(this, e)
        val uhr = hinweis("")
        val balken = SeekBar(this).apply { max = e.zeitenUs.size - 1 }
        lateinit var play: Button
        var tempo = 1.0

        fun zeigeStand(i: Int) {
            einblendung.bild = i
            balken.progress = i
            uhr.text = String.format(Locale.GERMANY, "%.2f s  Bild %d/%d", i / e.fps, i + 1, e.zeitenUs.size)
        }

        val video = TextureView(this)
        video.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, b: Int, h: Int) {
                val s = Abspieler(this@VideoActivity, e.uri, e.zeitenUs, Surface(st),
                    beiBild = { }, // die Anzeige folgt dem Bild, das wirklich zu sehen ist (onSurfaceTextureUpdated)
                    beiPause = { runOnUiThread { play.text = "▶" } },
                    beiFehler = { runOnUiThread { fehler(it) } })
                s.tempo = tempo
                spieler = s
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, b: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                spieler?.beende()
                spieler = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                val k = e.zeitenUs.binarySearch(st.timestamp / 1000)
                zeigeStand(if (k >= 0) k else spieler?.bild?.coerceAtLeast(0) ?: 0)
            }
        }
        play = knopf("▶") {
            spieler?.let { it.spiele(!it.spielt); play.text = if (it.spielt) "⏸" else "▶" }
        }
        fun schritt(d: Int) { spieler?.schritt(d); play.text = "▶" }
        /** Kurz vor den nächsten oder vorigen Aufsprung. */
        fun aufsprung(d: Int) {
            val vorlauf = 0.3
            val jetzt = einblendung.bild / e.fps + vorlauf
            val a = e.marken.filter { it.aufsprung }.map { it.t }
            val t = (if (d > 0) a.firstOrNull { it > jetzt + 0.05 } else a.lastOrNull { it < jetzt - 0.05 }) ?: return
            spieler?.springe(((t - vorlauf) * e.fps).toInt())
        }
        lateinit var tempoKnopf: Button
        tempoKnopf = knopf("1×") {
            AlertDialog.Builder(this).setTitle("Tempo").setItems(TEMPI.map { tempoText(it) }.toTypedArray()) { _, i ->
                tempo = TEMPI[i]
                spieler?.tempo = tempo
                tempoKnopf.text = tempoText(tempo)
            }.show()
        }
        balken.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, i: Int, vomNutzer: Boolean) { if (vomNutzer) spieler?.springe(i) }
            override fun onStartTrackingTouch(b: SeekBar) { spieler?.spiele(false); play.text = "▶" }
            override fun onStopTrackingTouch(b: SeekBar) = Unit
        })
        val rahmen = object : FrameLayout(this) {
            override fun onMeasure(bm: Int, hm: Int) { // Video im richtigen Seitenverhältnis
                val b = MeasureSpec.getSize(bm); val h = MeasureSpec.getSize(hm)
                setMeasuredDimension(b, h)
                val m = minOf(b.toFloat() / e.breite, h.toFloat() / e.hoehe)
                for (i in 0 until childCount) getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec((m * e.breite).toInt(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((m * e.hoehe).toInt(), MeasureSpec.EXACTLY),
                )
            }
        }
        for (v in listOf(video, einblendung)) rahmen.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rahmen, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(balken, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(zeile(
                knopf("⏮ Aufsprung") { aufsprung(-1) }, knopf("−1") { schritt(-1) }, play, knopf("+1") { schritt(1) },
                knopf("Aufsprung ⏭") { aufsprung(1) }, tempoKnopf,
                knopf("Linien") { einblendung.linien = !einblendung.linien }, knopf("Bericht") { zeigeBericht(e) }, uhr,
            ))
        })
    }

    private fun tempoText(t: Double) = t.toString().removeSuffix(".0").replace('.', ',') + "×"

    private fun zeigeBericht(e: Ergebnis) {
        AlertDialog.Builder(this).setTitle(e.name).setMessage(e.bericht)
            .setPositiveButton("Schließen", null)
            .setNeutralButton("Teilen") { _, _ ->
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, e.bericht), "Bericht teilen"))
            }
            .setNegativeButton("Neu auswerten") { _, _ -> spieler?.spiele(false); bereiteVor() }.show()
    }

    companion object {
        private const val BG_BILDER = 31
        private val TEMPI = listOf(0.05, 0.1, 0.25, 0.5, 1.0, 2.0)

        /** Ungefähre Lage der 5 Punkte, wenn noch nie eingepasst wurde (Anteil an Breite und Höhe). */
        private val VORGABE = linkedMapOf(
            "near_left_singles" to floatArrayOf(0.05f, 0.64f),
            "near_right_singles" to floatArrayOf(0.91f, 0.66f),
            "near_service_left" to floatArrayOf(0.263f, 0.532f),
            "near_service_right" to floatArrayOf(0.714f, 0.543f),
            "near_service_T" to floatArrayOf(0.486f, 0.538f),
        )

        /** Median über gleichmäßig verteilte Bilder: der leere Platz ohne Spieler. */
        fun leererPlatz(d: Dekoder, abbruch: AtomicBoolean, fortschritt: (Int) -> Unit): YuvBild {
            val z = d.zeiten()
            check(z.size >= 30) { "Das Video ist zu kurz." }
            val bilder = ArrayList<YuvBild>()
            for (k in 0 until BG_BILDER) {
                if (abbruch.get()) error("abgebrochen")
                val ziel = z[((z.size - 1L) * k / (BG_BILDER - 1)).toInt()]
                d.springe(ziel)
                while (true) {
                    val o = d.naechstes()
                    if (o < 0) break
                    if (d.zeitUs >= ziel) { bilder += YuvBild(d.breite, d.hoehe).also { d.kopiere(o, it) }; break }
                    d.zeige(o, false)
                }
                fortschritt(100 * (k + 1) / BG_BILDER)
            }
            return YuvBild.median(bilder)
        }

        /** Ganzes Video durch die Auswertung schicken; meldet Fortschritt und gemessene Zeiten. */
        fun werteVideoAus(
            ctx: Context, uri: Uri, name: String, bg: YuvBild, k: Kalibrierung, netz: Ballnetz, chip: String,
            swing: Boolean, gruendlich: Boolean, doppel: Boolean, abbruch: AtomicBoolean, fortschritt: (String) -> Unit,
        ): Ergebnis = Dekoder(ctx, uri, null).use { d ->
            val zeiten = d.zeiten()
            val fps = (zeiten.size - 1) * 1e6 / (zeiten.last() - zeiten.first())
            var netzNs = 0L
            var lesenNs = 0L
            val gemessen = Ballnetz { x -> val a = System.nanoTime(); netz.rechne(x).also { netzNs += System.nanoTime() - a } }
            // SwingVision blendet oben rechts Karte und Tempo ein; dort nichts suchen
            val ausblenden = if (swing) intArrayOf((0.846 * bg.w).toInt(), 0, bg.w, (0.44 * bg.h).toInt()) else null
            val a = Auswerter(fps, bg, k, gemessen, ausblenden, gruendlich, doppel)
            val start = SystemClock.elapsedRealtime()
            var n = 0
            while (true) {
                if (abbruch.get()) error("abgebrochen")
                val t0 = System.nanoTime()
                val o = d.naechstes()
                if (o < 0) break
                val b = a.leeresBild()
                d.kopiere(o, b)
                lesenNs += System.nanoTime() - t0
                a.bild(b)
                n++
                if (n % 10 == 0) {
                    val s = (SystemClock.elapsedRealtime() - start) / 1000.0
                    fortschritt(String.format(Locale.GERMANY, "Bild %d von %d (%s)\n%.0f Bilder je Sekunde, noch etwa %.0f s", n, zeiten.size, chip, n / s, (zeiten.size - n) * s / n))
                }
            }
            fortschritt("Flugbahnen werden berechnet …")
            val r = a.fertig()
            val s = (SystemClock.elapsedRealtime() - start) / 1000.0
            val kopf = String.format(
                Locale.GERMANY,
                "%s\n%d × %d, %.1f Bilder/s, %.1f s lang\nAusgewertet in %.1f s auf %s: Netz %.1f ms je Durchlauf (%d), Lesen %.1f ms und Rest %.1f ms je Bild\n",
                name, bg.w, bg.h, fps, n / fps, s, chip, netzNs / 1e6 / maxOf(1, a.fensterzahl), a.fensterzahl, lesenNs / 1e6 / n,
                (s * 1e9 - netzNs - lesenNs) / 1e6 / n,
            )
            Ergebnis.aus(uri, name, bg.w, bg.h, fps, if (n < zeiten.size) zeiten.copyOf(n) else zeiten, k, r, kopf)
        }
    }
}
