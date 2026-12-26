package app.ballistic.probe

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import app.ballistic.kern.Auswerter
import app.ballistic.kern.Ballnetz
import app.ballistic.kern.Durchlaeufe
import app.ballistic.kern.Kalibrierung
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Schnittfolge
import app.ballistic.kern.Standbild
import app.ballistic.kern.YuvBild
import app.ballistic.kern.Zwischenstand
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.flaeche
import app.ballistic.probe.Bausteine.haken
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.symbol
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Bausteine.zeichenknopf
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/** Ein vorhandenes Video am Handy auswerten und ansehen: Platz einpassen, auswerten, Player. */
class VideoActivity : Activity() {
    private lateinit var uri: Uri
    private val abbruch = AtomicBoolean(false)
    private var auftrag: Auftrag? = null // was gerade im Hintergrund an diesem Video arbeitet, samt Anzeige hier
    internal var dunkel: Dunkel? = null; private set // nur beim Auswerten
    private var sicht: Videobild? = null
    internal val spieler get() = sicht?.spieler
    internal var statistik: Dialog? = null
    internal var exportwahl: Dialog? = null
    internal var ballfenster: Ballfenster? = null
    internal val nachgezogen get() = sicht?.nachgezogen
    private val prefs by lazy { getSharedPreferences("platz", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.setBackgroundColor(Bausteine.TIEF)
        volumeControlStream = AudioManager.STREAM_MUSIC // die Lautstärketasten gelten hier immer dem Video
        uri = intent.data ?: return finish()
        val laeuft = Arbeitsdienst.laufend?.takeIf { it.uri == uri }
        if (laeuft?.art == Auftrag.Art.AUSWERTEN) return zeigeAuswerten(laeuft)
        if (intent.getBooleanExtra(FORTSETZEN, false)) Unterbrochen.zu(this, uri)?.let { return bieteFortsetzen(it) }
        val fertig = Ergebnis.lade(this, uri)
        if (fertig != null) {
            if (fertig.veraltet && Ergebnis.hatMessdaten(this, uri)) return frischeAuf(fertig)
            if (fertig.veraltet) Toast.makeText(this, "Die Auswertung wurde verbessert. Dafür: Bericht → Neu auswerten.", Toast.LENGTH_LONG).show()
            zeigePlayer(fertig)
            laeuft?.let(::zeigeSpeichern)
            return
        }
        if (Ergebnis.gibtEs(this, uri)) Toast.makeText(this, "Die Auswertung wurde verbessert. Bitte dieses Video neu auswerten.", Toast.LENGTH_LONG).show()
        bereiteVor()
    }

    /** Über eine Benachrichtigung geöffnet, während hier noch ein Video offen ist. */
    override fun onNewIntent(neu: Intent) {
        super.onNewIntent(neu)
        if (neu.data == null || neu.data == uri) return
        intent = neu
        recreate()
    }

    override fun onStart() {
        super.onStart()
        auftrag?.sichtbar = true
        dunkel?.hell()
        Arbeitsdienst.fertigGesehen(this)
    }

    override fun dispatchTouchEvent(e: MotionEvent) = dunkel?.schluckt(e) == true || super.dispatchTouchEvent(e)

    override fun onUserInteraction() {
        super.onUserInteraction()
        val d = dunkel
        if (d == null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else if (!d.an) d.hell()
    }

    override fun onPause() {
        spieler?.spiele(false)
        super.onPause()
    }

    override fun onStop() {
        auftrag?.sichtbar = false
        super.onStop()
    }

    override fun onDestroy() {
        abbruch.set(true)
        auftrag?.beiAenderung = null // die Arbeit selbst läuft weiter
        dunkel?.beende()
        super.onDestroy()
    }

    /** Lange Arbeit beginnen; null (mit Hinweis), wenn noch eine andere läuft. */
    private fun beginne(art: Auftrag.Art, tu: (Auftrag) -> Any): Auftrag? {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0) // geht auch ohne, dann nur ohne Meldung am Ende
        val a = Arbeitsdienst.starte(this, uri, art, dateiname(), tu)
        if (a == null) melde("Bitte noch warten", "Es läuft schon: ${Arbeitsdienst.laufend?.run { "${art.laeuft} ($name)" }}")
        return a
    }

    override fun setContentView(view: View) {
        view.haltAbstand()
        super.setContentView(view)
    }

    // ------------------------------------------------------------ kleine Bausteine
    /** Mitteilung, die man nur bestätigen kann. */
    private fun melde(titel: String, text: String) = Blatt.frage(this, titel, text, "OK", nein = null)

    private fun imHintergrund(tu: () -> Unit) = Thread {
        try {
            tu()
        } catch (t: Throwable) {
            if (!abbruch.get()) runOnUiThread { fehler(t) }
        }
    }.start()

    private fun fehler(t: Throwable) {
        if (isDestroyed) return
        val rest = Unterbrochen.zu(this, uri)?.let { "\n\nBis ${it.prozent} % ist alles gespeichert. Öffne das Video noch einmal, dann kannst du dort fortsetzen." }.orEmpty()
        Blatt.frage(this, "Das hat nicht geklappt", (t.message ?: t.toString()) + rest, "Zurück", nein = null, tu = ::finish).setOnCancelListener { finish() }
    }

    private fun dateiname(): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "Video"

    // ------------------------------------------------------------ Schritt 1: Platz einpassen
    private fun bereiteVor() = Unterbrochen.zu(this, uri)?.let(::bieteFortsetzen) ?: passeEin()

    /** Die letzte Auswertung dieses Videos ist nicht fertig geworden. */
    private fun bieteFortsetzen(u: Unterbrochen.Eintrag) {
        val bild = ImageView(this).apply { background = flaeche(Bausteine.FLAECHE); clipToOutline = true; scaleType = ImageView.ScaleType.CENTER_CROP }
        setContentView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(20), px(10), px(20), px(10))
            addView(FrameLayout(context).apply {
                addView(bild, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                addView(Platten(context, GELB).apply { text = "${u.prozent} %" }, FrameLayout.LayoutParams(px(104), px(62), Gravity.BOTTOM or Gravity.START).apply { setMargins(px(8), 0, 0, px(8)) })
            }, LinearLayout.LayoutParams(px(272), px(153)).apply { marginEnd = px(20) })
            addView(ScrollView(context).apply { addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(text(24f, HELL, "Die Auswertung wurde bei ${u.prozent} % unterbrochen.", fett = true))
                addView(text(17f, GRAU, u.name))
                addView(LinearLayout(context).apply {
                    isBaselineAligned = false
                    fun taste(k: Knopf, breit: Float) = addView(k.apply { setPadding(px(6), 0, px(6), 0); passendeSchrift(18f) }, LinearLayout.LayoutParams(0, px(54), breit).apply { if (childCount > 0) marginStart = px(8) })
                    taste(knopf("Fortsetzen", R.drawable.sym_start, Art.HAUPT) { if (modellDa()) macheWeiter(u) }, 1.1f)
                    taste(knopf("Von vorn beginnen", art = Art.LINIE) { passeEin() }, 1f)
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(14); bottomMargin = px(10) })
                addView(text(16f, GRAU, "Beim Fortsetzen gelten die Linien und Einstellungen von vorher."))
            }) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        })
        Thread { Videoeintrag.vorschaubild(applicationContext, uri, 1.0)?.let { b -> runOnUiThread { bild.setImageBitmap(b) } } }.start()
    }

    private fun passeEin() {
        val stand = Fortschritt(this, "Video wird gelesen", "Danach legst du die Linien auf den Platz.")
        setContentView(stand)
        imHintergrund {
            val bg = Dekoder(this, uri, null).use { d ->
                check(d.drehung % 180 == 0) { "Das Video ist hochkant aufgenommen. Bitte das Handy quer halten." }
                leererPlatz(d, abbruch) { p -> runOnUiThread { stand.zeige("Die App sucht den leeren Platz.", p) } }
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
        val text = text(18f, HELL, "")
        val zeichen = ImageView(this)
        /** gut: null, solange noch nichts feststeht */
        fun sage(s: String, gut: Boolean?) {
            text.text = s
            zeichen.setImageDrawable(symbol(if (gut == true) R.drawable.sym_haken else R.drawable.sym_linien, if (gut == true) Bausteine.GRUEN else GELB))
        }
        lateinit var ansicht: KalibrierAnsicht
        lateinit var los: Knopf
        lateinit var anpassen: Knopf
        lateinit var selbst: Knopf
        val swing = haken("SwingVision eingeblendet", prefs.getBoolean("swing", false))
        val gruendlich = haken("Gründlich (dauert 3×)", prefs.getBoolean("gruendlich", false))
        val doppel = haken("Doppel", prefs.getBoolean("doppel", false))
        /** Gelb ist, was als Nächstes dran ist. */
        fun stelle(bereit: Boolean) { los.isEnabled = bereit; los.art = if (bereit) Art.HAUPT else Art.FLACH; anpassen.art = if (bereit) Art.FLACH else Art.HAUPT }

        fun passeAn() {
            anpassen.isEnabled = false
            selbst.visibility = View.GONE
            ansicht.isEnabled = false
            sage("Linien werden gesucht …", null)
            val p = ansicht.punkte.mapValues { it.value.copyOf() }
            Thread {
                val r = runCatching { Kalibrierung.ausLinien(bg.grau(), p) }
                runOnUiThread {
                    anpassen.isEnabled = true
                    ansicht.isEnabled = true
                    val k = r.getOrNull()
                    val gut = k != null && k.passt && k.kamera.zentrum[2] in 0.5..15.0
                    ansicht.kalibrierung = if (gut) k else null
                    stelle(gut)
                    sage(if (k != null && gut) {
                        String.format(Locale.GERMANY, "Kamera %.1f m hoch, Linien auf %.1f Pixel genau. Liegen die grünen Linien richtig?", k.kamera.zentrum[2], k.fehlerPx)
                    } else {
                        selbst.visibility = View.VISIBLE
                        val grund = if (k == null) "Keine Platzlinien gefunden." else
                            String.format(Locale.GERMANY, "Nur %.0f %% der Linien gefunden, nötig sind %.0f %%.", 100 * k.deckung, 100 * Kalibrierung.MIN_DECKUNG)
                        "$grund Kreise genauer setzen oder so übernehmen."
                    }, gut)
                }
            }.start()
        }

        /** Ausweg, wenn die Linien zu blass sind: Die vier Punkte legen die Kamera allein fest. */
        fun nimmPunkte() {
            val k = runCatching { Kalibrierung.ausPunkten(bg.grau(), ansicht.punkte.mapValues { it.value.copyOf() }) }.getOrNull()
            if (k == null || k.kamera.zentrum[2] !in 0.5..15.0 || k.fehlerPx > bg.w / 100.0) {
                sage("$KEIN_PLATZ Bitte alle Kreise prüfen.", false)
                return
            }
            ansicht.kalibrierung = k
            stelle(true)
            selbst.visibility = View.GONE
            sage(String.format(Locale.GERMANY, "Deine Punkte gelten (Kamera %.1f m hoch). In/Out und Tempo sind damit ungenauer, vor allem hinten.", k.kamera.zentrum[2]), true)
        }

        ansicht = KalibrierAnsicht(this, b, startpunkte(bg.w, bg.h)) {
            stelle(false)
            sage("Gelbe Linien grob auf den Platz legen, dann „Linien anpassen“.", null)
        }
        anpassen = knopf("Linien anpassen", R.drawable.sym_linien) { passeAn() }
        selbst = knopf("Meine Punkte verwenden", art = Art.LINIE) { nimmPunkte() }.apply { visibility = View.GONE }
        los = knopf("Auswerten", R.drawable.sym_start) {
            val k = ansicht.kalibrierung ?: return@knopf
            if (!modellDa()) return@knopf
            merkePunkte(ansicht.punkte, bg.w, bg.h)
            prefs.edit().putBoolean("swing", swing.isChecked).putBoolean("gruendlich", gruendlich.isChecked).putBoolean("doppel", doppel.isChecked).apply()
            fun los(namen: Spielerpaar?) = werteAus(bg, k, swing.isChecked, gruendlich.isChecked, doppel.isChecked, namen)
            // Im Doppel stehen zwei auf jeder Seite, dafür reichen zwei Namen nicht
            if (doppel.isChecked) los(null) else Spielerfrage.namen(this, Wertung.namen(this, uri), "Auswerten", "Ohne Namen", ::los)
        }
        stelle(false)
        setContentView(LinearLayout(this).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(ansicht, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(px(12), px(6), px(12), px(6))
                    minimumHeight = px(62)
                    addView(zeichen, LinearLayout.LayoutParams(px(26), px(26)).apply { marginEnd = px(10) })
                    addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Bausteine.FLAECHE)
                setPadding(px(10), px(6), px(10), px(8))
                addView(ScrollView(context).apply { addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(21f, HELL, "Platz einpassen", fett = true))
                    for (h in listOf(swing, gruendlich, doppel)) addView(h, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                }) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                for (k in listOf(selbst, anpassen, los)) addView(k.apply { setPadding(px(6), 0, px(6), 0); passendeSchrift() }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF)).apply { topMargin = px(5) })
            }, LinearLayout.LayoutParams(px(236), MATCH_PARENT))
        })
        passeAn()
    }

    /** Ohne Ballmodell geht es nicht: dann anbieten, es zu laden. */
    private fun modellDa(): Boolean {
        if (Modell.vorhanden(this)) return true
        Blatt.frage(this, "Ballmodell fehlt", "Zum Auswerten braucht die App einmalig die Datei ${Modell.ZIP}.", "ZIP auswählen") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), MODELL)
        }
        return false
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val zip = data?.data
        if (requestCode != MODELL || resultCode != RESULT_OK || zip == null) return
        Thread {
            val (titel, meldung) = runCatching { Modell.importiere(this, zip) }
                .fold({ "Ballmodell geladen" to "Jetzt den Knopf noch einmal antippen." }, { "Das hat nicht geklappt" to (it.message ?: "Die Datei ist nicht lesbar.") })
            runOnUiThread { if (!isDestroyed) melde(titel, meldung) }
        }.start()
    }

    // ------------------------------------------------------------ Schritt 2: auswerten
    private fun werteAus(bg: YuvBild, k: Kalibrierung, swing: Boolean, gruendlich: Boolean, doppel: Boolean, namen: Spielerpaar?) {
        val app = applicationContext; val uri = uri; val name = dateiname()
        starteAuswerten(namen) { a, m, chip ->
            Unterbrochen.raeumeAuf(app, uri)
            werteVideoAus(app, uri, name, bg, k, m, chip, m.schnell, swing, gruendlich, doppel, a.abbruch, { a.hintergrundMs },
                Unterbrochen.stand(app, uri), Unterbrochen.zusatz(uri, name, namen), a::melde)
        }
    }

    private fun macheWeiter(u: Unterbrochen.Eintrag) {
        val app = applicationContext; val uri = uri
        starteAuswerten(u.namen) { a, m, chip -> setzeFort(app, uri, u.name, m, chip, a.abbruch, { a.hintergrundMs }, Unterbrochen.stand(app, uri), a::melde) }
    }

    private fun starteAuswerten(namen: Spielerpaar?, tu: (Auftrag, Modell, String) -> Ergebnis) {
        val app = applicationContext; val uri = uri
        val a = beginne(Auftrag.Art.AUSWERTEN) { a ->
            val e = Modell.lade(app).use { m -> tu(a, m, m.chip + if (m.hinweis.isEmpty()) "" else "\n(${m.hinweis})") }
            check(!a.abbruch.get()) { "abgebrochen" }
            e.speichere(app)
            Wertung(app, e).nenne(namen)
            Unterbrochen.stand(app, uri).loesche() // erst jetzt ist die Auswertung sicher
            e
        }
        if (a != null) zeigeAuswerten(a)
    }

    /** Fortschritt zeigen, danach den Player. Sieht niemand hin, wird es dunkel, die App bleibt aber offen: Nur so rechnen alle Kerne. */
    private fun zeigeAuswerten(a: Auftrag) {
        auftrag = a
        a.sichtbar = true
        val d = Dunkel(this)
        dunkel = d
        val stand = Fortschritt(this, a.art.laeuft, "Am schnellsten geht es, wenn du die App offen lässt, am besten am Ladegerät: Der Bildschirm wird von selbst dunkel. " +
            "Schaltest du ihn aus oder öffnest etwas anderes, geht es langsamer weiter. Nach einer Unterbrechung kannst du dort fortsetzen, wo es aufgehört hat.",
            knopf("Abbrechen", art = Art.LINIE) { a.abbruch.set(true); finish() })
        stand.zeige("Modell wird geladen …\nBeim ersten Mal dauert das bis zu einer Minute.", null)
        setContentView(FrameLayout(this).apply {
            addView(stand, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(d.decke, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        })
        d.hell()
        a.beiAenderung = {
            if (a.stand.isNotEmpty()) { stand.zeige(a.stand, a.prozent); d.melde(a.stand) }
            a.ergebnis?.let { r ->
                auftrag = null
                // Niemand sieht zu: Der Player darf den Bildschirm nicht wach halten, erst nach der nächsten Berührung wieder
                if (d.an) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                d.beende()
                dunkel = null
                // Abgebrochen, und trotzdem sieht noch jemand zu: gleich wieder geöffnet, oder Android hat nach sechs Stunden beendet
                if (a.abbruch.get()) { if (!isFinishing) recreate() } else r.fold({ zeigePlayer(it as Ergebnis) }, ::fehler)
            }
        }
        a.beiAenderung!!()
    }

    /** Mit einer älteren Fassung ausgewertet: aus den Messdaten neu rechnen. Klappt das nicht, bleibt die alte Auswertung. */
    private fun frischeAuf(alt: Ergebnis) {
        val stand = Fortschritt(this, "Auswertung wird auf den neuesten Stand gebracht")
        stand.zeige("Das kann eine Minute dauern.", null)
        setContentView(stand)
        Thread {
            val neu = runCatching {
                Ergebnis.frischeAuf(this, alt, abbruch) { s -> runOnUiThread { stand.zeige(s, null) } }
                    .also { check(!abbruch.get()) { "abgebrochen" }; it.speichere(this) }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (neu.isFailure) Toast.makeText(this, "Auffrischen hat nicht geklappt. Die alte Auswertung bleibt, neu geht es mit Bericht → Neu auswerten.", Toast.LENGTH_LONG).show()
                else if (neu.getOrThrow().tonGescheitert > 0) Toast.makeText(this, "Der Ton ließ sich nicht anhören, die Aufschläge sind deshalb ungenauer. Warum, steht im Bericht.", Toast.LENGTH_LONG).show()
                zeigePlayer(neu.getOrDefault(alt), frageNamen = neu.isSuccess)
            }
        }.start()
    }

    // ------------------------------------------------------------ Schritt 3: ansehen
    private fun zeigePlayer(e: Ergebnis, frageNamen: Boolean = false) {
        val wertung = Wertung(this, e)
        val anzeige = Anzeige(e, wertung.punktbild(), prefs.getBoolean("zeige_spur", true), prefs.getBoolean("zeige_karte", true), prefs.getBoolean("zeige_linien", false),
            prefs.getBoolean("zeige_inout", true), prefs.getBoolean("zeige_stand", true), prefs.getBoolean("zeige_nurpunkt", false))
        lateinit var video: TextureView
        lateinit var lupenKnopf: Knopf
        val einblendung = Einblendung(this, anzeige, e.breite, e.hoehe) { l ->
            val p = Einpassung(video.width, video.height, e.breite, e.hoehe, l)
            video.setTransform(Matrix().apply { setScale(l.faktor, l.faktor); postTranslate(p.x0, p.y0) })
            video.invalidate() // sonst bleibt ein angehaltenes Bild stehen, bis das nächste kommt
            lupenKnopf.isSelected = l.an
        }
        val bilder = e.zeitenUs.size
        val uhr = text(20f, HELL, "", fett = true)
        val bildzahl = text(14f, GRAU, "")
        val balken = SeekBar(this).apply { max = bilder - 1; contentDescription = "Stelle im Video" }
        lateinit var play: Knopf
        lateinit var liste: Punkteliste
        lateinit var stern: Knopf
        lateinit var animationsknopf: Knopf
        var tempo = 1.0
        var folge: Schnittfolge? = null // nur diese Punkte abspielen, siehe Filter in der Punkteliste

        fun zeigeSpiel(an: Boolean) {
            play.bild = if (an) R.drawable.sym_pause else R.drawable.sym_start
            play.contentDescription = if (an) "Anhalten" else "Abspielen"
        }

        /** Der Stern gehört zu dem Ballwechsel, der gerade zu sehen ist. */
        fun zeigeStern() {
            val an = wertung.zeilen.getOrNull(wertung.bei(einblendung.bild / e.fps))?.favorit == true
            stern.isSelected = an
            stern.bild = if (an) R.drawable.sym_sternvoll else R.drawable.sym_stern
        }

        /** Gelber Rand, solange im laufenden Punkt ein Ball knapp an der Linie war. */
        fun zeigeAnimationsknopf() {
            val art = if (wertung.knappe(wertung.bei(einblendung.bild / e.fps)).isNotEmpty()) Art.RUFT else Art.FLACH
            if (animationsknopf.art != art) animationsknopf.art = art
        }

        fun zeigeStand(i: Int) {
            einblendung.bild = i
            balken.progress = i
            uhr.text = Ergebnis.uhr(i / e.fps)
            bildzahl.text = "Bild ${i + 1}/$bilder"
            liste.stelleZeit(i / e.fps)
            zeigeStern()
            zeigeAnimationsknopf()
        }

        val rahmen = Videobild(this, e, einblendung, beiStart = { it.tempo = tempo; it.beschraenke(folge) }, beiBild = ::zeigeStand, beiPause = { zeigeSpiel(false) }, beiFehler = ::fehler)
        sicht = rahmen
        video = rahmen.video
        play = zeichenknopf("Abspielen", R.drawable.sym_start, Art.HAUPT, 28) { spieler?.let { it.spiele(!it.spielt); zeigeSpiel(it.spielt) } }
        fun schritt(d: Int) { spieler?.schritt(d); zeigeSpiel(false) }
        fun sekunde(d: Int) { spieler?.ruecke((d * e.fps).roundToInt()) }
        /** Anhalten und die Lupe auf den Aufsprung richten, im Bild mit dem kleinsten Zeitabstand. */
        fun nah(m: Marke) {
            spieler?.spiele(false)
            zeigeSpiel(false)
            spieler?.springe((m.t * e.fps).roundToInt())
            val kamera = e.kameraBei((m.t * e.fps).roundToInt())
            fun bild(x: Double) = kamera.projiziere(x, m.y).let { e.linse.verzerre(it[0], it[1]) }
            val q = bild(m.x)
            val meter = bild(m.x + 0.5)[0] - bild(m.x - 0.5)[0] // Bildpunkte je Meter dort
            // Rund 2 m Platz zeigen, ganz hinten etwas mehr, sonst wird es zu grob
            einblendung.lupe { stelle(q[0].toFloat(), q[1].toFloat(), (e.breite / (2.1 * meter)).toFloat().coerceIn(4f, 12f)) }
        }
        /** Vergrößert genau das Bild, das gerade zu sehen ist, um Ball oder Aufsprung herum; das Video bleibt, wo es ist. */
        fun lupe() {
            if (einblendung.lupe.an) return einblendung.lupe { aus() }
            val i = einblendung.bild
            // Ist der Ball kurz verdeckt, ist er dort, wo er in den Bildern daneben war
            val nah = (0..(0.15 * e.fps).toInt()).flatMap { listOf(i - it, i + it) }.firstOrNull { it in e.u.indices && !e.u[it].isNaN() }
            val auf = einblendung.aufsprungOrt()
            einblendung.lupe {
                if (nah != null) stelle(e.u[nah].toFloat(), e.v[nah].toFloat(), 4f)
                else if (auf != null) stelle(auf[0].toFloat(), auf[1].toFloat(), 4f)
                else stelle(e.breite / 2f, e.hoehe / 2f, 2.5f)
            }
        }
        /** Kurz vor den nächsten oder vorigen Aufsprung; mit Lupe genau dorthin. */
        fun aufsprung(d: Int) {
            val vorlauf = if (einblendung.lupe.an) 0.0 else 0.3
            val jetzt = einblendung.bild / e.fps + vorlauf
            val a = e.marken.filter { it.aufsprung }
            val m = (if (d > 0) a.firstOrNull { it.t > jetzt + 0.05 } else a.lastOrNull { it.t < jetzt - 0.05 }) ?: return
            if (einblendung.lupe.an) nah(m) else spieler?.springe(((m.t - vorlauf) * e.fps).toInt())
        }
        /** Knopf der unteren Reihe: Zeichen über dem Wort */
        fun unten(s: String, bild: Int, tu: () -> Unit) = knopf(s, bild, tu = tu).apply {
            untereinander = true
            compoundDrawablePadding = px(1)
            setPadding(px(1), 0, px(1), 0)
            passendeSchrift(15f)
        }
        lateinit var tempoKnopf: Knopf
        tempoKnopf = unten(tempoText(tempo), R.drawable.sym_uhr) {
            waehleTempo(tempoKnopf, tempo) {
                tempo = it
                spieler?.tempo = it
                tempoKnopf.text = tempoText(it)
                tempoKnopf.isSelected = it != 1.0
            }
        }.apply { tooltipText = "Tempo" }
        lupenKnopf = unten("Lupe", R.drawable.sym_lupe) { lupe() }
        balken.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, i: Int, vomNutzer: Boolean) { if (vomNutzer) spieler?.springe(i) }
            override fun onStartTrackingTouch(b: SeekBar) { spieler?.spiele(false); zeigeSpiel(false) }
            override fun onStopTrackingTouch(b: SeekBar) = liste.stelleZeit(b.progress / e.fps, rollen = true)
        })
        fun spieleAb(t: Double) {
            if (einblendung.lupe.an) einblendung.lupe { aus() }
            spieler?.springe((t * e.fps).roundToInt())
            spieler?.spiele(true)
            zeigeSpiel(true)
        }
        fun halte() { spieler?.spiele(false); zeigeSpiel(false) }
        /** Der knappe Ball, der gerade zu sehen ist, sonst der nächstgelegene des laufenden Punkts. Gibt es keinen, geht jeder andere, den man gerade sieht. */
        fun animation() {
            val jetzt = einblendung.bild / e.fps
            val zuSehen = e.marken.filter { it.aufsprung && jetzt >= it.t - 0.3 && jetzt < it.t + 1.5 && e.film(it) != null }
            val m = zuSehen.lastOrNull(e::knapp) ?: wertung.knappe(wertung.bei(jetzt)).minByOrNull { abs(it.t - jetzt) } ?: zuSehen.lastOrNull()
            if (m == null) Toast.makeText(this, if (wertung.baelle(nurMarkierte = false).isEmpty()) "In diesem Video war kein genau gemessener Ball knapp an der Linie." else "In diesem Ballwechsel war kein Ball knapp. Alle findest du in der Punkteliste mit Filter → Knapper Ball.", Toast.LENGTH_LONG).show()
            else { halte(); ballfenster = Ballfenster(this, e, wertung, m).apply { show() } }
        }
        animationsknopf = unten("Animation", R.drawable.sym_knapp) { animation() }
        liste = Punkteliste(this, wertung, ::spieleAb, zeit = { einblendung.bild / e.fps }, clip = { i ->
            halte()
            exportiere(e, anzeige, listOf(Schnitt.punkt(wertung.zeilen, i, e.ball, e.dauer, Exportfenster.regel(this))), "Punkt ${i + 1}", wertung.einlagen(Exportfenster.animationen(this, wertung)))
        }, beiAuswahl = { nur ->
            folge = nur?.let { Schnittfolge.aus(Schnitt.ohnePausen(wertung.zeilen, e.ball, e.dauer, Exportfenster.regel(this), it), e.fps, e.zeitenUs.size) }
            spieler?.beschraenke(folge)
        }) {
            anzeige.liste = wertung.punktbild()
            einblendung.invalidate()
            zeigeStern()
            zeigeAnimationsknopf()
        }
        val hatPunkte = e.punkte.isNotEmpty() || !e.veraltet
        liste.visibility = if (hatPunkte && prefs.getBoolean("zeige_punkte", true)) View.VISIBLE else View.GONE
        stern = unten("Highlight", R.drawable.sym_stern) {
            val i = wertung.bei(einblendung.bild / e.fps)
            if (i < 0) Toast.makeText(this, "Hier läuft noch kein Ballwechsel.", Toast.LENGTH_SHORT).show() else liste.markiere(i)
        }.apply { visibility = if (hatPunkte) View.VISIBLE else View.GONE }
        zeigeStern()
        // Solange die Liste zu ist, stehen beide Reihen nebeneinander, dann wird das Video höher
        val schritte = LinearLayout(this).apply {
            fun taste(k: Knopf) = addView(k.apply { setPadding(px(1), 0, px(1), 0) }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { if (childCount > 0) marginStart = px(4) })
            taste(zeichenknopf("Voriger Aufsprung", R.drawable.sym_aufzurueck, gross = 28) { aufsprung(-1) })
            taste(knopf("−1 s") { sekunde(-1) }.apply { passendeSchrift() })
            taste(knopf("−1") { schritt(-1) }.apply { passendeSchrift() })
            taste(play)
            taste(knopf("+1") { schritt(1) }.apply { passendeSchrift() })
            taste(knopf("+1 s") { sekunde(1) }.apply { passendeSchrift() })
            taste(zeichenknopf("Nächster Aufsprung", R.drawable.sym_aufvor, gross = 28) { aufsprung(1) })
        }
        val werkzeuge = LinearLayout(this).apply {
            val anzeigeknopf = unten("Anzeige", R.drawable.sym_anzeige) { waehleAnzeige(anzeige, einblendung) }
            for ((k, breit) in listOf(stern to 1.15f, lupenKnopf to 0.9f, animationsknopf to 1.2f, tempoKnopf to 0.8f, anzeigeknopf to 1f))
                addView(k, LinearLayout.LayoutParams(0, MATCH_PARENT, breit).apply { if (childCount > 0) marginStart = px(4) })
        }
        val tasten = LinearLayout(this).apply {
            isBaselineAligned = false
            setPadding(px(4), 0, px(4), px(4))
            addView(schritte); addView(werkzeuge)
        }
        lateinit var leiste: Leiste<Bereich>
        fun ordne() {
            val offen = liste.visibility == View.VISIBLE
            tasten.orientation = if (offen) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            schritte.layoutParams = if (offen) LinearLayout.LayoutParams(MATCH_PARENT, px(TASTE_DP)) else LinearLayout.LayoutParams(0, px(TASTE_DP), 1.2f)
            werkzeuge.layoutParams = if (offen) LinearLayout.LayoutParams(MATCH_PARENT, px(TASTE_DP)).apply { topMargin = px(4) } else LinearLayout.LayoutParams(0, px(TASTE_DP), 1f).apply { marginStart = px(4) }
            leiste.zeige(if (offen) Bereich.PUNKTE else null)
        }
        leiste = Leiste(this, Bereich.entries, null, ::finish) { b ->
            when (b) {
                Bereich.PUNKTE -> if (!hatPunkte) Blatt.frage(this, "Noch keine Punkte", "Dieses Video wurde mit einer älteren Fassung ausgewertet. Mit „Bericht → Neu auswerten“ bekommst du die Punkteliste.", "OK", nein = null)
                else {
                    val an = liste.visibility != View.VISIBLE
                    liste.visibility = if (an) View.VISIBLE else View.GONE
                    if (an) liste.stelleZeit(einblendung.bild / e.fps, rollen = true)
                    prefs.edit().putBoolean("zeige_punkte", an).apply()
                    ordne()
                }
                Bereich.STATISTIK -> { halte(); statistik = Statistikfenster.zeige(this, wertung) { t -> liste.filtere(null); spieleAb(t - 1) } }
                Bereich.EXPORT -> {
                    halte()
                    exportwahl = Exportfenster.zeige(this, e, wertung, anzeige, wertung.bei(einblendung.bild / e.fps), beiAenderung = liste::frischeAuf) { exportiere(e, it.anzeige, it.teile, it.zusatz, it.einlagen) }
                }
                Bereich.BERICHT -> zeigeBericht(e, wertung)
            }
        }
        if (!hatPunkte) leiste.knopf(Bereich.STATISTIK).visibility = View.GONE
        ordne()
        // Feste Breite: Sonst ordnete sich bei jedem Bild alles neu an
        val uhrbreite = maxOf(bildzahl.paint.measureText("Bild $bilder/$bilder"), uhr.paint.measureText(Ergebnis.uhr(bilder / e.fps))).toInt() + px(2)
        setContentView(LinearLayout(this).apply {
            addView(leiste, LinearLayout.LayoutParams(px(Leiste.BREITE), MATCH_PARENT))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(rahmen, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    isBaselineAligned = false
                    setPadding(0, 0, px(8), 0)
                    addView(balken, LinearLayout.LayoutParams(0, px(KNOPF_ENG), 1f))
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        for (t in listOf(uhr, bildzahl)) addView(t.apply { includeFontPadding = false; gravity = Gravity.END; maxLines = 1 }, LinearLayout.LayoutParams(uhrbreite, WRAP_CONTENT))
                    }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                addView(tasten, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(liste, LinearLayout.LayoutParams(px(LISTE_DP), MATCH_PARENT))
        })
        zeigeStand(0)
        if (wertung.ungeklaert) liste.frageWerIstWer()
        else if (wertung.neueBilder) { wertung.frageErledigt(); liste.frageWerIstWer(nurNeue = true) }
        else if (frageNamen && wertung.namen == null && e.punkte.any { it.hemdHinten != null || it.hemdVorn != null }) liste.nenne()
    }

    private fun waehleAnzeige(a: Anzeige, einblendung: Einblendung) {
        fun merke() {
            prefs.edit().putBoolean("zeige_spur", a.spur).putBoolean("zeige_karte", a.karte).putBoolean("zeige_linien", a.linien)
                .putBoolean("zeige_inout", a.inOut).putBoolean("zeige_stand", a.stand).putBoolean("zeige_nurpunkt", a.nurPunkt).apply()
            einblendung.invalidate()
        }
        Blatt(this, "Einblenden").apply {
            fun zeile(s: String, an: Boolean, setze: (Boolean) -> Unit) = inhalt.addView(haken(s, an) { setze(it); merke() }.apply { minimumHeight = px(KNOPF_ENG); minHeight = px(KNOPF_ENG) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            zeile("Spielstand", a.stand) { a.stand = it }
            zeile("Ballspur", a.spur) { a.spur = it }
            zeile("Platzkarte", a.karte) { a.karte = it }
            zeile("Platzlinien", a.linien) { a.linien = it }
            zeile("In/Out", a.inOut) { a.inOut = it }
            zeile("Platzkarte nur mit dem laufenden Ballwechsel", a.nurPunkt) { a.nurPunkt = it }
            antwort("OK", haupt = true)
        }.show()
    }

    /** Kleine Auswahl über dem Knopf: Das Bild, um das es geht, bleibt zu sehen. */
    private fun waehleTempo(ueber: View, jetzt: Double, gewaehlt: (Double) -> Unit) {
        lateinit var fenster: PopupWindow
        val b = px(56); val luft = px(5)
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = flaeche(Bausteine.FLAECHE, GELB, 2f)
            setPadding(px(8), px(5), px(8), px(8))
            addView(text(16f, GRAU, "Tempo"))
            for (reihe in TEMPI.chunked(3)) addView(LinearLayout(context).apply {
                isBaselineAligned = false
                for ((i, t) in reihe.withIndex()) addView(knopf(tempoText(t)) { fenster.dismiss(); gewaehlt(t) }.apply { isSelected = t == jetzt; setPadding(0, 0, 0, 0); passendeSchrift() },
                    LinearLayout.LayoutParams(b, px(KNOPF)).apply { if (i > 0) marginStart = luft; topMargin = luft })
            })
        }
        fenster = PopupWindow(inhalt, WRAP_CONTENT, WRAP_CONTENT, true)
        inhalt.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        fenster.elevation = px(8).toFloat()
        fenster.showAsDropDown(ueber, (ueber.width - inhalt.measuredWidth) / 2, -ueber.height - inhalt.measuredHeight - luft)
    }

    /** Video mit allem, was gerade eingeblendet ist, in die Galerie speichern. teile: nur diese Bereiche [s]; null: alles. */
    private fun exportiere(e: Ergebnis, a: Anzeige, teile: List<ClosedFloatingPointRange<Double>>?, zusatz: String, einlagen: List<Einlage>) {
        val app = applicationContext
        val kopie = a.kopie() // gezeichnet wird gleichzeitig auch auf dem Bildschirm
        beginne(Auftrag.Art.SPEICHERN) { j ->
            val start = SystemClock.elapsedRealtime()
            j.melde("0 %", 0)
            Export(app, e, kopie, j.abbruch, teile, zusatz, einlagen) { p ->
                j.melde("$p %, noch etwa ${(SystemClock.elapsedRealtime() - start) * (100 - p) / maxOf(p, 1) / 1000} s", p)
            }.schreibe()
        }?.let(::zeigeSpeichern)
    }

    private fun zeigeSpeichern(j: Auftrag) {
        auftrag = j
        j.sichtbar = true
        val zahl = Platten(this, GELB).apply { text = "0 %" }
        val rest = text(18f, HELL, "")
        val balken = Prozentbalken(this)
        val stand = Blatt(this, j.art.laeuft).apply {
            inhalt.addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(zahl, LinearLayout.LayoutParams(px(120), px(68)).apply { marginEnd = px(12) })
                addView(rest, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
            inhalt.addView(balken, LinearLayout.LayoutParams(MATCH_PARENT, px(9)).apply { topMargin = px(12); bottomMargin = px(12) })
            hinweis("Es geht auch bei ausgeschaltetem Bildschirm weiter.")
            antwort("Abbrechen") { j.abbruch.set(true) }
            setCancelable(false)
            show()
        }
        j.beiAenderung = {
            zahl.text = "${j.prozent} %"
            balken.prozent = j.prozent
            rest.text = j.stand.substringAfter(", ", "")
            j.ergebnis?.let { r ->
                auftrag = null
                stand.dismiss()
                val neu = r.getOrNull() as Uri?
                if (neu != null) gespeichert("Gespeichert", "Das Video liegt in der Galerie im Ordner „Ballistic“.", neu, "video/mp4", "Video teilen")
                else if (!j.abbruch.get()) melde(j.art.fehler, r.exceptionOrNull()?.let { it.message ?: it.toString() }.orEmpty())
            }
        }
    }

    private fun gespeichert(titel: String, text: String, was: Uri, art: String, teilen: String) = Blatt(this, titel).apply {
        hinweis(text, HELL, 17f)
        antwort("Teilen") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(art).putExtra(Intent.EXTRA_STREAM, was).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), teilen))
        }
        antwort("OK", haupt = true)
        show()
    }

    private fun tempoText(t: Double) = t.toString().removeSuffix(".0").replace('.', ',') + "×"

    private fun teileBericht(w: Wertung) =
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, w.bericht()), "Bericht teilen"))

    private fun waehleTeilen(e: Ergebnis, w: Wertung) {
        AlertDialog.Builder(this).setTitle("Teilen")
            .setItems(arrayOf("Bericht als Text", "Messdaten als Datei (ohne Bilder, zur Fehlersuche)")) { _, i ->
                if (i == 0) teileBericht(w) else runCatching { Ergebnis.messdatenAblegen(this, e.uri, e.name, w) }
                    .onSuccess { datei ->
                        AlertDialog.Builder(this).setTitle("Messdaten gespeichert").setMessage("Die Datei liegt im Ordner „Download/Ballistic“.")
                            .setPositiveButton("OK", null).setNeutralButton("Teilen") { _, _ ->
                                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, datei)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Messdaten teilen"))
                            }.show()
                    }
                    .onFailure {
                        AlertDialog.Builder(this).setTitle("Speichern hat nicht geklappt").setMessage(it.message ?: it.toString()).setPositiveButton("OK", null).show()
                    }
            }.show()
    }

    private fun zeigeBericht(e: Ergebnis, w: Wertung) {
        AlertDialog.Builder(this).setTitle(e.name).setMessage(w.bericht())
            .setPositiveButton("Schließen", null)
            .setNeutralButton("Teilen") { _, _ -> if (Ergebnis.hatMessdaten(this, e.uri)) waehleTeilen(e, w) else teileBericht(w) }
            .setNegativeButton("Neu auswerten") { _, _ -> spieler?.spiele(false); bereiteVor() }.show()
    }

    companion object {
        /** Zusatz beim Öffnen: gleich anbieten, die unterbrochene Auswertung fortzusetzen, auch wenn es noch eine ältere fertige gibt. */
        const val FORTSETZEN = "fortsetzen"
        const val KEIN_PLATZ = "Diese vier Punkte ergeben keinen Tennisplatz."

        private const val BG_BILDER = 31
        private const val LISTE_DP = 256
        private const val TASTE_DP = 50
        private const val MODELL = 1
        private val TEMPI = listOf(0.05, 0.1, 0.25, 0.5, 1.0, 2.0)

        /** Ungefähre Lage der Punkte, wenn noch nie eingepasst wurde (Anteil an Breite und Höhe). */
        private val VORGABE = linkedMapOf(
            "near_left_singles" to floatArrayOf(0.05f, 0.64f),
            "near_right_singles" to floatArrayOf(0.91f, 0.66f),
            "near_service_left" to floatArrayOf(0.263f, 0.532f),
            "near_service_right" to floatArrayOf(0.714f, 0.543f),
            "near_service_T" to floatArrayOf(0.486f, 0.538f),
        )

        /** Der leere Platz ohne Spieler aus gleichmäßig verteilten Bildern; gleicht ein verrutschtes Handy aus. */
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
            return Standbild.aus(bilder).bild
        }

        /** Ganzes Video durch die Auswertung schicken; meldet Fortschritt und gemessene Zeiten. Mit stand lässt sie sich nach einem Abbruch fortsetzen. */
        fun werteVideoAus(
            ctx: Context, uri: Uri, name: String, bg: YuvBild, k: Kalibrierung, netz: Ballnetz, chip: String, schnell: Boolean,
            swing: Boolean, gruendlich: Boolean, doppel: Boolean, abbruch: AtomicBoolean, hintergrundMs: () -> Long = { 0 },
            stand: Zwischenstand? = null, zusatz: String = "", fortschritt: (String, Int) -> Unit,
        ): Ergebnis = Dekoder(ctx, uri, null).use { d ->
            val zeiten = d.zeiten()
            val fps = (zeiten.size - 1) * 1e6 / (zeiten.last() - zeiten.first())
            // Auf dem KI-Chip ist Zeit genug, in Lücken der Ballspur öfter hinzusehen; bei vielen Bildern je Sekunde bringt das wenig
            val durchlaeufe = if (gruendlich) Durchlaeufe.DREIMAL else if (schnell && fps < 70) Durchlaeufe.LUECKEN else Durchlaeufe.EINMAL
            // SwingVision blendet oben rechts Karte und Tempo ein; dort nichts suchen
            val ausblenden = if (swing) intArrayOf((0.846 * bg.w).toInt(), 0, bg.w, (0.44 * bg.h).toInt()) else null
            val auftrag = Zwischenstand.Auftrag(fps, bg, k, ausblenden, durchlaeufe, doppel, zeiten.size, zusatz)
            // Lässt sich nichts sichern, etwa weil der Speicher voll ist, geht es ohne
            val z = stand?.takeIf { runCatching { it.beginne(auftrag) }.onFailure { Log.w("VideoActivity", "Kein Zwischenstand", it) }.isSuccess }
            fuehreAus(ctx, uri, name, d, zeiten, auftrag, netz, chip, abbruch, hintergrundMs, z, fortschritt)
        }

        /** Dort weitermachen, wo eine Auswertung abgebrochen ist, mit den Linien und Einstellungen von damals. */
        fun setzeFort(
            ctx: Context, uri: Uri, name: String, netz: Ballnetz, chip: String, abbruch: AtomicBoolean, hintergrundMs: () -> Long = { 0 },
            stand: Zwischenstand, fortschritt: (String, Int) -> Unit,
        ): Ergebnis = Dekoder(ctx, uri, null).use { d ->
            val zeiten = d.zeiten()
            val auftrag = checkNotNull(stand.auftrag()) { "Der Zwischenstand ist nicht mehr lesbar. Bitte von vorn beginnen." }
            check(auftrag.bilder == zeiten.size && auftrag.hintergrund.w == d.breite && auftrag.hintergrund.h == d.hoehe) { "Das Video hat sich seit der Unterbrechung geändert. Bitte von vorn beginnen." }
            fuehreAus(ctx, uri, name, d, zeiten, auftrag, netz, chip, abbruch, hintergrundMs, stand, fortschritt)
        }

        private fun fuehreAus(
            ctx: Context, uri: Uri, name: String, d: Dekoder, zeiten: LongArray, auftrag: Zwischenstand.Auftrag, netz: Ballnetz, chip: String,
            abbruch: AtomicBoolean, hintergrundMs: () -> Long, stand: Zwischenstand?, fortschritt: (String, Int) -> Unit,
        ): Ergebnis {
            val fps = auftrag.fps; val bg = auftrag.hintergrund; val k = auftrag.kal; val doppel = auftrag.doppel
            var netzNs = 0L
            var lesenNs = 0L
            val gemessen = Ballnetz { x -> val a = System.nanoTime(); netz.rechne(x).also { netzNs += System.nanoTime() - a } }
            fun auswerter() = Auswerter(fps, bg, k, gemessen, auftrag.ausblenden, auftrag.durchlaeufe, doppel, stand)
            val a = runCatching { auswerter() }.getOrElse { t ->
                Log.w("VideoActivity", "Zwischenstand unbrauchbar, von vorn", t)
                stand?.beginne(auftrag)
                auswerter()
            }
            val ab = a.weiterAb
            val start = SystemClock.elapsedRealtime()
            val bremsen = Bremsen(ctx)
            var n = 0 // in diesem Anlauf
            val ton = Tonspur(ctx, uri, zeiten, fps, abbruch) { p -> fortschritt("Der Ton wird angehört …\n$p %", 98) }
            val haltung = Haltungssuche(ctx, uri, zeiten, abbruch, d) { fortschritt(it, 98) }
            val r = a.use {
                if (ab > 0) d.springe(a.weiterZeit)
                while (true) {
                    if (abbruch.get()) { a.unterbrich(); error("abgebrochen") }
                    val t0 = System.nanoTime()
                    val o = d.naechstes()
                    if (o < 0) break
                    if (ab > 0 && d.zeitUs < a.weiterZeit) { d.zeige(o, false); continue } // vom Schlüsselbild bis zur Stelle
                    val t1 = System.nanoTime()
                    val b = a.leeresBild() // wartet, wenn die Auswertung nicht nachkommt
                    lesenNs -= System.nanoTime() - t1
                    d.kopiere(o, b)
                    lesenNs += System.nanoTime() - t0
                    a.bild(b, d.zeitUs)
                    n++
                    if (n % 10 == 0) {
                        bremsen.probe()
                        bremsen.zaehle(10, hintergrundMs())
                        val s = (SystemClock.elapsedRealtime() - start) / 1000.0
                        val rest = (zeiten.size - ab - n) * s / n
                        fortschritt(String.format(Locale.GERMANY, "Bild %d von %d (%s)\n%.0f Bilder je Sekunde, noch etwa %s", ab + n, zeiten.size, chip, n / s,
                            if (rest > 100) "${(rest / 60).roundToInt()} min" else "${rest.roundToInt()} s") +
                            if (bremsen.spart) "\nDer Energiesparmodus bremst" else "", (98L * (ab + n) / zeiten.size).toInt())
                    }
                }
                fortschritt("Flugbahnen werden berechnet …", 98)
                a.fertig(ton::hoere, haltung::sieh)
            }
            val alle = ab + n
            if (alle < zeiten.size) Log.w("VideoActivity", "$alle von ${zeiten.size} Bildern gelesen")
            n = maxOf(1, n)
            // Fehlt hier etwas, ist die Auswertung trotzdem gut; nur die Seitenwechsel sind dann nicht zu sehen
            val punkte = runCatching { Spielersuche.suche(ctx, uri, d, zeiten, r.messdaten!!, r.vorschlaege, bg, doppel, abbruch) { fortschritt(it, 99) } }
                .onFailure { if (abbruch.get()) throw it; Log.w("VideoActivity", "Spieler nicht verglichen", it) }.getOrDefault(r.vorschlaege)
            val s = (SystemClock.elapsedRealtime() - start) / 1000.0
            val kopf = String.format(
                Locale.GERMANY,
                "%s\n%d × %d, %.1f Bilder/s, %.1f s lang\nAusgewertet in %.1f s auf %s, App %s\n%.0f Bilder je Sekunde; Netz %.1f ms je Durchlauf (%d), je Bild: Lesen %.1f, Verkleinern %.1f, Bewegung %.1f, Kamera %.1f ms%s\n",
                name, bg.w, bg.h, fps, alle / fps, s, chip, Ergebnis.fassung(ctx), n / s, netzNs / 1e6 / maxOf(1, a.fensterzahl), a.fensterzahl, lesenNs / 1e6 / n,
                a.verkleinernNs / 1e6 / n, a.bewegungNs / 1e6 / n, a.lageNs / 1e6 / n,
                (if (ab > 0) "\nNach einer Unterbrechung ab ${Ergebnis.uhr(ab / fps)} fortgesetzt; die Zeiten gelten nur für den Rest" else "") +
                    (a.sicherungsfehler?.let { "\nZwischenspeichern ging nicht: ${it.message}" }.orEmpty()) +
                    bremsen.text() + listOf(ton.bericht, haltung.bericht).filter { it.isNotEmpty() }.joinToString("") { "\n" + it } +
                    (hintergrundMs() / 1000).let { if (it > 0) "\ndavon $it s im Hintergrund" + bremsen.vergleich() else "" },
            )
            return Ergebnis.aus(uri, name, bg.w, bg.h, fps, if (alle < zeiten.size) zeiten.copyOf(alle) else zeiten, k.kamera, k.linse, r, kopf)
                .also { it.punkte = punkte; if (ton.gescheitert) it.tonGescheitert = 1 }
        }
    }
}
