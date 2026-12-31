package app.ballistic.probe

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import app.ballistic.probe.Bausteine.FEIN
import app.ballistic.probe.Bausteine.FLAECHE
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.HOCH
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.RAND
import app.ballistic.probe.Bausteine.auswahl
import app.ballistic.probe.Bausteine.flaeche
import app.ballistic.probe.Bausteine.haken
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.symbol
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Bausteine.zeichenknopf
import app.ballistic.probe.uhr.uhrzeile // Garmin-Uhr
import java.util.concurrent.Executors

/**
 * Startbildschirm mit drei Seiten: ausgewertete Videos, Aufnahme und Technik. Unter Technik stehen die Kamera-Tests, die am Anfang zeigten,
 * was das Handy kann:
 *  - Welche Bildraten gibt das Gerät einer Drittanbieter-App wirklich?
 *  - Funktioniert 1/1000 s Belichtung bei 60 fps?
 *  - Geht Analyse-Stream + Videoaufnahme gleichzeitig?
 *  - Wird das Handy nach 30 min zu heiß?
 *  - Wie schnell läuft die Ballerkennung auf Prozessor und KI-Chip? (ModelBench)
 */
class MainActivity : Activity() {
    /** Was die Seite „Aufnehmen“ von der Kamera braucht; der Gerätetest setzt eine nachgemachte ein. */
    internal interface Rekorder {
        /** Kehrt erst zurück, wenn die Aufnahme zu Ende ist. */
        fun nimmAuf(kamera: String, korrektur: Double, art: Aufnahmeart)
        fun stand(): FpsTest.Stand?
        fun trenne()
        fun stoppe()
        /** für die Garmin-Uhr */ fun standbild(kamera: String, korrektur: Double): Bitmap = error("gibt es hier nicht")
    }

    internal var rekorder: Rekorder = object : Rekorder {
        override fun nimmAuf(kamera: String, korrektur: Double, art: Aufnahmeart) = tester().record(kamera, korrektur, art)
        override fun stand() = tester?.stand()
        override fun trenne() = tester().trenne()
        override fun stoppe() = tester().stopRecording.set(true)
        override fun standbild(kamera: String, korrektur: Double) = tester().standbild(kamera, korrektur)
    }

    /** Was die Garmin-Uhr auslösen darf */
    private val fuerDieUhr = object : app.ballistic.probe.uhr.Kamerazugriff {
        override val erlaubt get() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        override val laeuft get() = recording
        override val wach get() = Aufnahmedienst.stand != null
        override val beschaeftigt get() = busy
        override fun stand() = rekorder.stand()
        override fun schalte() { zeigeSeite(Startseite.AUFNEHMEN); recordButton.performClick() }
        override fun trenne() = neuerTeil()
        override fun standbild(fertig: (Result<Bitmap>) -> Unit) {
            val kamera = selectedCamera()
            zeigeSeite(Startseite.AUFNEHMEN)
            background {
                val b = runCatching { rekorder.standbild(kamera, -stufe.toDouble()) }
                runOnUiThread { fertig(b) }
            }
        }
    }

    private lateinit var out: TextView
    private lateinit var scroll: ScrollView
    private lateinit var cams: Spinner
    private var tester: FpsTest? = null
    private val bench by lazy { ModelBench(this) { log(it) } }
    private var busy = false
    @Volatile private var recording = false
    private lateinit var recordButton: Knopf
    private val buttons = mutableListOf<View>()

    private lateinit var leiste: Leiste<Startseite>
    private lateinit var seiten: Map<Startseite, View>
    private lateinit var videos: LinearLayout
    private lateinit var uhr: Platten
    private lateinit var aufnahmestand: TextView
    private lateinit var messwerte: TextView
    private lateinit var warnfeld: TextView
    private lateinit var belichtung: LinearLayout
    private var stufe = 0 // Belichtung um so viele Stufen dunkler
    private lateinit var platz: TextView
    private val gemerkt by lazy { getSharedPreferences("aufnahme", MODE_PRIVATE) }
    private var art: Aufnahmeart
        get() = Aufnahmeart.entries.firstOrNull { it.name == gemerkt.getString("art", null) } ?: Aufnahmeart.VOLL
        set(a) = gemerkt.edit().putString("art", a.name).apply()
    /** Darf der Bildschirm bei der Aufnahme ganz ausgehen? Sonst wird er nur schwarz. */
    private var darfAus: Boolean
        get() = gemerkt.getBoolean("bildschirm_aus", true)
        set(an) = gemerkt.edit().putBoolean("bildschirm_aus", an).apply()
    internal lateinit var dunkel: Dunkel; private set
    private var seite = Startseite.VIDEOS
    private var sichtbar = false
    private var verlassen = false // über Home oder in eine andere App, nicht bloß Bildschirm aus
    private val meldungen = ArrayDeque<String>() // die letzten Zeilen aus dem Protokoll, für die Seite „Aufnehmen“
    private val leser = Executors.newSingleThreadExecutor()
    @Volatile private var durchgang = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Statusleiste.beobachte(this)
        app.ballistic.probe.uhr.Uhrdienst.von(this).bediene(this, fuerDieUhr) // Garmin-Uhr
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        seiten = mapOf(Startseite.VIDEOS to videoseite(), Startseite.AUFNEHMEN to aufnahmeseite(), Startseite.TECHNIK to technikseite())
        leiste = Leiste(this, Startseite.entries, null, null, ::zeigeSeite)
        // Bis die Uhr das Video startet, bleibt er länger hell: So lange wird das Handy ausgerichtet
        dunkel = Dunkel(this, { when (Aufnahmedienst.stand) { null -> null; Aufnahmedienst.Stand.BEREIT -> 3 * Dunkel.nachMs; Aufnahmedienst.Stand.LAEUFT -> Dunkel.nachMs } }) { an ->
            if (an) sageImDunkeln(rekorder.stand())
            halteAn()
        }
        setContentView(FrameLayout(this).apply { addView(LinearLayout(context).apply {
            addView(leiste, LinearLayout.LayoutParams(px(LEISTE_DP), MATCH_PARENT))
            addView(FrameLayout(context).apply { seiten.values.forEach { addView(it, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) } }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            haltAbstand()
        }); addView(dunkel.decke, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)) })
        zeigeSeite(Startseite.VIDEOS)

        val version = packageManager.getPackageInfo(packageName, 0).versionName
        log("Ballistic Kamera-Test v$version. Tipp: draußen bei Tageslicht testen, Handy auf dem Stativ.\n")
        meldungen.clear()
        zeigeAufnahme(null)
        if (RECHTE.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) requestPermissions(RECHTE, 1)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) loadCameras()
    }

    private fun zeigeSeite(s: Startseite) {
        for ((k, v) in seiten) v.visibility = if (k == s) View.VISIBLE else View.GONE
        leiste.zeige(s)
        seite = s
        richteDienst()
    }

    /** Wartet die Seite darauf, dass die Uhr das Video startet? */
    private fun wartet(): Boolean {
        var uhr = false
        uhr = app.ballistic.probe.uhr.Uhrdienst.von(this).gewollt // Garmin-Uhr
        return uhr && seite == Startseite.AUFNEHMEN && !verlassen && !isDestroyed && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }

    /** Mit dem [Aufnahmedienst] bleibt die Kamera auch bei dunklem und ausgeschaltetem Bildschirm verfügbar. Nach jeder Änderung rufen. */
    private fun richteDienst() {
        val vorher = Aufnahmedienst.stand
        Aufnahmedienst.stelle(this, if (recording) Aufnahmedienst.Stand.LAEUFT else if (wartet()) Aufnahmedienst.Stand.BEREIT else null)
        if (Aufnahmedienst.stand == vorher) return
        if (!dunkel.an) dunkel.hell() else { halteAn(); sageImDunkeln(null) }
    }

    /** Hängt das Handy hoch oben, sieht niemand hin: Dann darf der Bildschirm ausgehen, sobald er dunkel ist. Wann, steht in den Einstellungen des Handys. */
    private fun halteAn() {
        // Im Dunkeln und kein Dienst: Die Aufnahme ist zu Ende, und niemand hat seitdem getippt
        val aus = dunkel.an && (darfAus || Aufnahmedienst.stand == null)
        if (aus) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun sageImDunkeln(s: FpsTest.Stand?) = dunkel.melde(when {
        !recording -> if (Aufnahmedienst.stand == null) "Aufnahme beendet" else "Bereit, die Uhr kann das Video starten"
        s == null -> "Kamera wird geöffnet …"
        else -> buildString {
            append("Aufnahme läuft · ${dauer(s.sekunden)} · Teil ${maxOf(1, s.teil)}")
            app.ballistic.probe.uhr.Uhrdienst.von(this@MainActivity).spielstand()?.let { append("\nSpielstand $it") } // Garmin-Uhr
        }
    })

    override fun dispatchTouchEvent(e: android.view.MotionEvent) = dunkel.schluckt(e) || super.dispatchTouchEvent(e)

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (!dunkel.an) dunkel.hell()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        verlassen = true
        richteDienst()
    }

    override fun onStop() {
        sichtbar = false
        super.onStop()
    }

    // ------------------------------------------------------------ Videos
    private fun videoseite() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14), px(5), px(8), px(5))
            addView(text(24f, HELL, "Videos", fett = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(knopf("Video auswerten", R.drawable.sym_plus, Art.HAUPT) { pick(PICK_VIDEO, "video/*") }.also { buttons += it }, LinearLayout.LayoutParams(WRAP_CONTENT, px(KNOPF)))
        })
        videos = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(ScrollView(context).apply { addView(videos) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    }

    override fun onStart() {
        super.onStart()
        sichtbar = true; verlassen = false
        zeigeVideos()
        richteDienst()
        dunkel.hell()
        verfolge()
    }

    /** Unterbrochene Auswertungen zuerst, dann alle fertigen. Gelesen wird nebenbei, Zeile für Zeile. */
    private fun zeigeVideos() {
        val nr = ++durchgang
        leser.execute {
            val offen = Unterbrochen.alle(this)
            var erste = true
            // Meist liegt alles bereit und kommt auf einmal: Dann bleibt die Liste stehen, wo sie war. Sonst wächst sie nach und nach
            val fertig = ArrayList<() -> View>()
            var zuletzt = SystemClock.elapsedRealtime()
            fun zeige() {
                val neu = fertig.toList(); val ersetze = erste
                fertig.clear(); erste = false; zuletzt = SystemClock.elapsedRealtime()
                runOnUiThread {
                    if (nr != durchgang || isDestroyed) return@runOnUiThread
                    if (ersetze) videos.removeAllViews()
                    for (v in neu) videos.addView(v(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                }
            }
            for (u in offen) fertig += { unterbrochen(u) }
            var n = 0
            for (e in Videoeintrag.alle(this)) {
                if (nr != durchgang) return@execute
                val b = e.bild(this)
                fertig += { videozeile(e, b) }
                n++
                if (SystemClock.elapsedRealtime() - zuletzt > 400) zeige()
            }
            if (n == 0 && offen.isEmpty()) fertig += {
                text(18f, GRAU, "Hier stehen deine ausgewerteten Videos. Nimm ein Match auf oder wähle ein Video, das schon auf dem Handy ist.").apply { setPadding(px(14), px(16), px(14), 0) }
            }
            zeige()
            // Eben erst abgebrochen: Der Stand wird noch geschrieben
            if (Arbeitsdienst.laufend?.abbruch?.get() == true) videos.postDelayed({ if (nr == durchgang && !isDestroyed) zeigeVideos() }, 500)
        }
    }

    private fun unterbrochen(u: Unterbrochen.Eintrag) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = flaeche(HOCH)
        setPadding(px(10), px(7), px(8), px(7))
        addView(Platten(context, GELB).apply { text = "${u.prozent} %" }, LinearLayout.LayoutParams(px(72), px(44)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(18f, HELL, "Auswertung unterbrochen", fett = true))
            addView(text(15f, GRAU, u.name).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(12); marginEnd = px(8) })
        addView(knopf("Fortsetzen", R.drawable.sym_start, Art.LINIE) { if (!busy) oeffneVideo(u.uri, fortsetzen = true) }.apply { contentDescription = "Auswertung fortsetzen (${u.prozent} %)" }, LinearLayout.LayoutParams(WRAP_CONTENT, px(KNOPF)))
        addView(zeichenknopf("Unterbrochene Auswertung von ${u.name} verwerfen", R.drawable.sym_eimer, Art.NACKT) {
            Blatt.frage(context, "Unterbrochene Auswertung verwerfen?", "„${u.name}“ ist zu ${u.prozent} % ausgewertet. Danach geht es nur wieder von vorn. Das Video selbst bleibt auf dem Handy.", "Verwerfen") {
                entferne { Unterbrochen.stand(this@MainActivity, u.uri).loesche(); true }
            }
        }, LinearLayout.LayoutParams(px(KNOPF), px(KNOPF)).apply { marginStart = px(4) })
    }.let { v -> FrameLayout(this).apply { setPadding(px(8), px(1), px(8), px(5)); addView(v) } }

    private fun videozeile(e: Videoeintrag, b: Bitmap?) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(14), px(6), px(8), px(6))
        minimumHeight = px(64)
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF), null, android.graphics.drawable.ColorDrawable(Color.WHITE))
        contentDescription = e.name
        setOnClickListener { if (!busy) oeffneVideo(e.uri) }
        addView(ImageView(context).apply {
            background = flaeche(FLAECHE, ecke = 4f)
            clipToOutline = true
            if (b != null) { setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP }
            else { setImageDrawable(symbol(R.drawable.sym_video, GRAU, 28)); scaleType = ImageView.ScaleType.CENTER }
        }, LinearLayout.LayoutParams(px(96), px(54)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(19f, HELL, e.name, fett = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            addView(text(16f, GRAU, e.text).apply { maxLines = 2 })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(12); marginEnd = px(10) })
        if (e.dauer > 0) addView(text(16f, GRAU, e.laenge))
        addView(zeichenknopf("${e.name} aus der Liste entfernen", R.drawable.sym_eimer, Art.NACKT) { frageEntfernen(e) }, LinearLayout.LayoutParams(px(KNOPF), px(KNOPF)).apply { marginStart = px(6) })
    }

    private fun frageEntfernen(e: Videoeintrag) {
        if (Arbeitsdienst.laufend?.uri == e.uri) {
            Blatt.frage(this, "Wird gerade ausgewertet", "„${e.name}“ lässt sich entfernen, sobald die Auswertung fertig oder abgebrochen ist.", "OK", nein = null)
            return
        }
        Blatt.frage(this, "Aus der Liste entfernen?", "„${e.name}“\n\nDie Auswertung wird gelöscht, auch deine Angaben, Namen und Highlights dazu. Das lässt sich nicht rückgängig machen.\n\nDas Video selbst bleibt auf dem Handy, du kannst es jederzeit neu auswerten.", "Entfernen") {
            entferne {
                Ergebnis.entferne(this, e.uri).also { weg ->
                    // Den Zugriff braucht nur noch, wer das Video noch einmal auswählt, und der bekommt ihn dann wieder
                    if (weg) runCatching { contentResolver.releasePersistableUriPermission(e.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                }
            }
        }
    }

    /** Nacheinander mit dem Lesen der Liste, damit nichts wieder entsteht, was eben gelöscht wurde. loesche: Hat es geklappt? */
    private fun entferne(loesche: () -> Boolean) {
        durchgang++ // Wer gerade liest, hört auf
        leser.execute {
            val weg = loesche()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (!weg) Blatt.frage(this, "Nicht entfernt", "Die Auswertung ließ sich nicht löschen. Starte die App neu und versuche es noch einmal.", "OK", nein = null)
                zeigeVideos()
            }
        }
    }

    // ------------------------------------------------------------ Aufnehmen
    private fun aufnahmeseite() = LinearLayout(this).apply {
        cams = Spinner(context).apply {
            background = LayerDrawable(arrayOf(flaeche(FLAECHE, RAND), symbol(R.drawable.sym_ab, HELL))).apply { setLayerSize(1, px(22), px(22)); setLayerGravity(1, Gravity.END or Gravity.CENTER_VERTICAL); setLayerInsetEnd(1, px(10)) }
            setPadding(px(8), 0, px(34), 0); minimumHeight = px(KNOPF); contentDescription = "Kamera"; tooltipText = "Kamera" }
        val ev = listOf("automatisch", "−1 EV", "−2 EV")
        belichtung = auswahl(ev) { stufe = it }
        recordButton = knopf("Aufnahme starten", R.drawable.sym_kamera, Art.HAUPT) {
            if (recording) {
                rekorder.stoppe()
            } else if (!busy) {
                val korrektur = -stufe.toDouble()
                val kamera = selectedCamera(); val art = art
                background {
                    recording = true
                    runOnUiThread { setBusy(true); richteDienst(); verfolge() } // jetzt lässt sie sich stoppen
                    try {
                        rekorder.nimmAuf(kamera, korrektur, art)
                    } finally {
                        recording = false
                        runOnUiThread { zeigeAufnahme(null); richteDienst(); if (isDestroyed) tester?.shutdown() }
                    }
                }
            }
        }.apply { textSize = 21f; bildgroesse = 24 }
        buttons += recordButton; buttons += cams
        for (i in ev.indices) buttons += belichtung.getChildAt(i)
        val arten = auswahl(Aufnahmeart.entries.map { "${it.text}\n${Math.round(it.gbJeStunde())} GB/h" }, art.ordinal) { art = Aufnahmeart.entries[it]; zeigePlatz() }
        for (i in Aufnahmeart.entries.indices) buttons += (arten.getChildAt(i) as Knopf).zweizeilig().apply { contentDescription = "${Aufnahmeart.entries[i].text}, ${Math.round(Aufnahmeart.entries[i].gbJeStunde())} GB je Stunde" }
        platz = text(16f, GRAU, "")
        addView(ScrollView(context).apply {
            isFillViewport = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(12), px(8), px(12), px(8))
                addView(cams, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF_ENG)))
                addView(text(16f, GRAU, "Belichtung, bei grellem Licht −1\u00a0EV"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = px(6) })
                addView(belichtung, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF_ENG)).apply { topMargin = px(1) })
                addView(text(16f, GRAU, "Bilder je Sekunde und Speicher"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = px(6) })
                addView(arten, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(1) })
                addView(platz, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2) })
                addView(View(context), LinearLayout.LayoutParams(0, 0, 1f))
                // Bei ausgeschaltetem Bildschirm kommt der Tastendruck nicht an
                val taste = text(16f, HELL, "Lauter-Taste: neuer Teil").apply {
                    setCompoundDrawables(symbol(R.drawable.sym_lauter, HELL, 24), null, null, null); compoundDrawablePadding = px(10); gravity = Gravity.CENTER_VERTICAL
                    visibility = if (darfAus) View.GONE else View.VISIBLE
                }
                addView(haken("Bildschirm darf ausgehen", darfAus) { darfAus = it; taste.visibility = if (it) View.GONE else View.VISIBLE; halteAn() }.apply { textSize = 16f; minHeight = px(KNOPF_ENG); minimumHeight = px(KNOPF_ENG) })
                addView(uhrzeile(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) // Garmin-Uhr
                addView(taste, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
            })
        }, LinearLayout.LayoutParams(0, MATCH_PARENT, 0.7f))
        addView(View(context).apply { setBackgroundColor(FEIN) }, LinearLayout.LayoutParams(maxOf(1, px(1)), MATCH_PARENT))
        aufnahmestand = text(20f, HELL, "", fett = true).apply { gravity = Gravity.CENTER; compoundDrawablePadding = px(8) }
        uhr = Platten(context, HELL, einzeln = true)
        warnfeld = text(18f, Bausteine.AUF_GELB, "", fett = true).apply { gravity = Gravity.CENTER; background = flaeche(GELB); setPadding(px(8), px(4), px(8), px(4)); includeFontPadding = false }
        messwerte = text(17f, HELL, "").apply { gravity = Gravity.CENTER; maxLines = 3 }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(16), px(12), px(16), px(12))
            addView(aufnahmestand, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(uhr, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = px(6); bottomMargin = px(6) })
            addView(messwerte, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(warnfeld, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
            addView(recordButton, LinearLayout.LayoutParams(MATCH_PARENT, px(60)).apply { topMargin = px(8) })
        }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
    }

    private fun zeigeAufnahme(s: FpsTest.Stand?) {
        val laeuft = recording
        aufnahmestand.text = if (!laeuft) "Bereit" else if (s == null) "Kamera wird geöffnet …" else "Aufnahme läuft · Teil ${maxOf(1, s.teil)}"
        aufnahmestand.setCompoundDrawables(if (laeuft) symbol(R.drawable.punkt, Bausteine.HELLROT, 14) else null, null, null, null)
        uhr.text = dauer(s?.sekunden ?: 0)
        uhr.alpha = if (laeuft) 1f else 0.45f
        val warnung = when {
            s == null -> null
            s.heiss -> "Zu heiß, Android bremst. Handy in den Schatten!"
            s.freiGb < KNAPP_GB -> "Speicher fast voll. Unter 2 GB endet die Aufnahme."
            else -> null
        }
        messwerte.text = if (s != null) (s.rate?.let { "%.1f Bilder/s · ".format(java.util.Locale.GERMANY, it) } ?: "") + "Temperatur ${if (s.heiss) "zu hoch" else s.waerme} · ${s.freiGb} GB frei"
        else meldungen.joinToString("\n").ifEmpty { "Handy quer aufs Stativ, hinter die Grundlinie und möglichst hoch." }
        warnfeld.text = warnung.orEmpty()
        warnfeld.visibility = if (warnung == null) View.GONE else View.VISIBLE
        recordButton.text = if (laeuft) "Aufnahme stoppen" else "Aufnahme starten"
        recordButton.bild = if (laeuft) R.drawable.sym_stopp else R.drawable.sym_kamera
        recordButton.art = if (laeuft) Art.STOPP else Art.HAUPT
        if (!laeuft) zeigePlatz()
    }

    private fun dauer(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)

    private fun zeigePlatz() {
        val frei = FpsTest.freiGb(); val h = art.stunden(frei)
        platz.text = "$frei GB frei, reicht für ${if (h >= 10) "${h.toInt()}" else String.format(java.util.Locale.GERMANY, "%.1f", Math.floor(2 * h) / 2).removeSuffix(",0")} Stunden"
    }

    private val folge = Runnable { verfolge() }

    private fun verfolge() {
        uhr.removeCallbacks(folge)
        if (!recording || isDestroyed || !sichtbar) return // bei ausgeschaltetem Bildschirm sieht es niemand
        val s = rekorder.stand()
        if (dunkel.an) sageImDunkeln(s) else zeigeAufnahme(s)
        uhr.postDelayed(folge, if (dunkel.an) 1000 else 500)
    }

    // ------------------------------------------------------------ Technik
    private fun technikseite() = LinearLayout(this).apply {
        fun taste(s: String, art: Art = Art.FLACH, tu: () -> Unit) = knopf(s, art = art, tu = tu).apply { setPadding(px(6), 0, px(6), 0); passendeSchrift() }.also { buttons += it }
        fun LinearLayout.paar(a: Knopf, b: Knopf) = addView(LinearLayout(context).apply {
            isBaselineAligned = false
            addView(a, LinearLayout.LayoutParams(0, px(KNOPF), 1f)); addView(b, LinearLayout.LayoutParams(0, px(KNOPF), 1f).apply { marginStart = px(5) })
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(5) })
        addView(ScrollView(context).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(10), px(3), px(10), px(10))
                paar(taste("Ballmodell laden (ZIP)") { pick(PICK_MODELS, "*/*") }, taste("KI-Test starten") {
                    if (Modell.vorhanden(this@MainActivity)) background(needsCamera = false) { bench.run() }
                    else log("Bitte zuerst „Ballmodell laden (ZIP)“ antippen und ${Modell.ZIP} auswählen.")
                })
                // Versuch, lässt sich wieder ausbauen: siehe „Garmin-Uhr“ in build.gradle.kts
                addView(taste("Garmin-Uhr (Versuch)", Art.LINIE) { app.ballistic.probe.uhr.Uhrfenster(this@MainActivity).show() }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF)).apply { topMargin = px(5) })
                addView(text(16f, GRAU, "Kamera-Tests, je 10 s"), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = px(8) })
                paar(taste("Fähigkeiten auslesen") { background { log(CameraReport.build(this@MainActivity)) } }, taste("Alle nacheinander") {
                    background {
                        log(CameraReport.build(this@MainActivity))
                        tester().mikrofon()
                        for (mode in FpsTest.Mode.entries) tester().run(selectedCamera(), mode, 10)
                        log("\n✓ Fertig. Bitte \"Bericht teilen\" und den Text zurückschicken.")
                    }
                })
                addView(taste("Mikrofon: welche Abtastrate?", Art.LINIE) { background { tester().mikrofon() } }.apply { linksbuendig = true; setPadding(px(10), 0, px(6), 0) }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF)).apply { topMargin = px(5) })
                for (mode in FpsTest.Mode.entries) addView(taste(mode.title, Art.LINIE) { background { tester().run(selectedCamera(), mode, 10) } }.apply { linksbuendig = true; maxLines = 2; setPadding(px(10), px(5), px(6), px(5)) },
                    LinearLayout.LayoutParams(MATCH_PARENT, px(58)).apply { topMargin = px(5) }) // zwei Zeilen mit Luft
            })
        }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
        addView(View(context).apply { setBackgroundColor(FEIN) }, LinearLayout.LayoutParams(maxOf(1, px(1)), MATCH_PARENT))
        out = text(15f, HELL, "").apply { setTextIsSelectable(true); setPadding(px(12), px(4), px(12), px(8)) }
        scroll = ScrollView(context).apply { addView(out) }
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(12), px(8), px(10), px(4))
                addView(text(20f, HELL, "Protokoll", fett = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(knopf("Bericht teilen", R.drawable.sym_teilen) { share() }, LinearLayout.LayoutParams(WRAP_CONTENT, px(KNOPF)))
            })
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) loadCameras()
        else log("Ohne Kamera-Berechtigung geht nur „Video auswerten“.")
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) log("Ohne Mikrofon-Berechtigung wird ohne Ton aufgenommen.")
    }

    private var cameraIds: List<String> = emptyList()

    private fun loadCameras() {
        val list = CameraReport.backCameras(this)
        cameraIds = list.map { it.id }
        cams.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, list.map { it.label })
    }

    private fun selectedCamera(): String = cameraIds.getOrElse(cams.selectedItemPosition) { "0" }

    private fun tester(): FpsTest = tester ?: FpsTest(this) { log(it) }.also { tester = it }

    private fun pick(wofuer: Int, art: String) {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(art).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, wofuer == PICK_VIDEO)
        startActivityForResult(pick, wofuer)
    }

    private fun oeffneVideo(uri: Uri, fortsetzen: Boolean = false) = startActivity(
        Intent(this, VideoActivity::class.java).setData(uri).putExtra(VideoActivity.FORTSETZEN, fortsetzen).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == PICK_MODELS && resultCode == RESULT_OK && uri != null) {
            background(needsCamera = false) {
                Modell.importiere(this, uri)
                log("✓ Ballmodell geladen.")
            }
        }
        val uris = data?.clipData?.let { c -> List(c.itemCount) { c.getItemAt(it).uri } }?.filterNotNull()?.ifEmpty { null } ?: listOfNotNull(uri)
        if (requestCode == PICK_VIDEO && resultCode == RESULT_OK && uris.isNotEmpty()) {
            // Zugriff behalten, damit sich das Video auch später noch ansehen lässt
            for (u in uris) runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            Spielauswahl.nimm(this, uris, ::oeffneVideo) { pick(PICK_VIDEO, "video/*") }
        }
    }

    /** Lauter-Taste (auch die eines Bluetooth-Auslösers) beginnt während der Aufnahme einen neuen Teil. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP || !recording) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) neuerTeil()
        return true
    }

    private fun neuerTeil() {
        rekorder.trenne()
        log("  – neuer Teil –")
    }

    private fun background(needsCamera: Boolean = true, block: () -> Unit) {
        if (busy) return
        if (needsCamera && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(RECHTE, 1)
            return
        }
        setBusy(true)
        if (getSystemService(PowerManager::class.java).isPowerSaveMode) {
            log("⚠ Der Energiesparmodus ist an. Er bremst das Handy: Für Aufnahmen und Messungen bitte ausschalten.")
        }
        Thread {
            try {
                block()
            } catch (t: Throwable) {
                log("Fehler: $t")
            } finally {
                runOnUiThread { setBusy(false) }
            }
        }.start()
    }

    private fun setBusy(b: Boolean) {
        busy = b
        for (v in buttons) (!b || v === recordButton && recording).let { an -> v.isEnabled = an; if (v !is Knopf) v.alpha = if (an) 1f else 0.4f }
        videos.alpha = if (b) 0.4f else 1f
    }

    private fun log(s: String) = runOnUiThread {
        out.append(s + "\n")
        s.lines().map { it.trim() }.filterTo(meldungen) { it.isNotEmpty() }
        while (meldungen.size > 3) meldungen.removeFirst()
        if (!recording) zeigeAufnahme(null)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun share() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Ballistic Kamera-Test")
            putExtra(Intent.EXTRA_TEXT, out.text.toString())
        }
        startActivity(Intent.createChooser(send, "Bericht teilen"))
    }

    override fun onDestroy() {
        durchgang++
        leser.shutdown()
        if (recording) rekorder.stoppe() else tester?.shutdown()
        richteDienst()
        dunkel.beende()
        super.onDestroy()
    }

    private companion object {
        val RECHTE = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        const val LEISTE_DP = 84
        const val KNAPP_GB = 5
        const val PICK_MODELS = 2
        const val PICK_VIDEO = 3
    }
}
