package app.ballistic.probe

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Kamera
import app.ballistic.kern.Linse
import app.ballistic.kern.Platz
import app.ballistic.kern.Punktende
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Seite
import app.ballistic.kern.Szene
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

/**
 * Baut die Fenster am PC auf, prüft die Knöpfe (groß genug, nichts abgeschnitten) und legt Bilder nach build/outputs/fensterbilder. Das geht
 * in Sekunden; Video, System-Leisten und echtes Tippen prüft nur der Gerätetest.
 *   gradle :app:testDebugUnitTest
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w690dp-h360dp-land-xxhdpi") // was am S23 neben Kameraloch und Android-Tasten bleibt
@LooperMode(LooperMode.Mode.PAUSED)
class Fensterbilder {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val uri = Uri.parse("test://fenster")
    private val maengel = ArrayList<String>()
    private var schrift = 1f

    @Before
    fun beispiel() {
        val fps = 50.0; val n = (74 * 60 * fps).toInt()
        val k = Kamera.blickAuf(doubleArrayOf(0.3, -Platz.HALBE_LAENGE - 7, 3.0), doubleArrayOf(0.0, 1.0, 0.0), 75.0, 1920, 1080)
        val marken = ArrayList<Marke>(); val punkte = ArrayList<Punktvorschlag>()
        for (i in 0 until 86) {
            val t = 10.0 + 50 * i
            val seite = if ((i / 5 + 1) / 2 % 2 == 0) Seite.VORN else Seite.HINTEN; val y = if (seite == Seite.VORN) -1 else 1
            marken += Marke(false, t, 0.0, 12.0 * y, 2.7, "~154 km/h", "Aufschlag", "", 0.0, seite, true, 154.0)
            marken += Marke(true, t + 0.7, 1.0, -5.0 * y, 0.0, "IN", "1,2 ± 0,1 m im Feld", "IN", 2.0)
            marken += Marke(false, t + 1.4, 2.0, -12.0 * y, 1.0, "~104 km/h", "", "", 0.0, seite.andere, false, 104.0, true, i % 2 == 0)
            marken += Marke(true, t + 2.4, 4.21, 9.32 * y, 0.0, "OUT", "10 ± 4 cm im Aus", "OUT", 2.0, abstandM = -0.095, unsicherM = 0.041)
            punkte += Punktvorschlag(listOf(t), seite, if (i % 5 % 2 == 0) Haelfte.EINSTAND else Haelfte.VORTEIL, Punktende(if (i % 7 == 0) 0.55 else if (i % 3 == 0) 0.03 else 0.97, t + 2.4, "Ball des vorderen Spielers im Aus", 2))
        }
        val e = Ergebnis(uri, "Samstag Sandplatz.mp4", 1920, 1080, fps, LongArray(n) { (it * 1e6 / fps).toLong() }, DoubleArray(n) { Double.NaN }, DoubleArray(n) { Double.NaN }, k, Linse(0.0, 0.0, 1920, 1080), marken, "1920 × 1080\n\n", punkte = punkte)
        e.speichere(ctx)
        Wertung(ctx, e).run { nenne(Spielerpaar("Anna", "Ben")); ordneZu(0, true); frageErledigt() }
    }

    private fun alle(v: View): Sequence<View> = sequence { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(alle(v.getChildAt(i))) }
    private fun name(b: View) = b.contentDescription?.toString() ?: (b as? Button)?.text?.toString().orEmpty()
    private fun knopf(v: View, s: String) = alle(v).filterIsInstance<Button>().filter { it.isShown }.toList().let { l -> l.firstOrNull { name(it) == s } ?: l.firstOrNull { it.text.toString() == s } ?: error("Kein Knopf „$s“, da sind ${l.map(::name)}") }
    private fun ruhe() = shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
    private fun tippe(v: View, s: String) { knopf(v, s).performClick(); ruhe() }

    private fun bild(name: String, v: View) {
        val dp = v.resources.displayMetrics.density
        for (b in alle(v).filterIsInstance<Button>().filter { it.isShown }) {
            val wer = "$name, Schrift $schrift, „${name(b)}“"
            if (b.width < 40 * dp - 1 || b.height < 40 * dp - 1) maengel += "$wer: nur ${(b.width / dp).toInt()} × ${(b.height / dp).toInt()} dp"
            b.layout?.let { l ->
                if (l.height > b.height || (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } || b.text.isNotEmpty() && l.getLineEnd(l.lineCount - 1).let { minOf(it, b.text.length) } < b.text.length) maengel += "$wer: Text abgeschnitten"
                if (b.text.isNotEmpty() && b.textSize < 12.5f * dp) maengel += "$wer: Schrift nur ${b.textSize / dp} dp hoch"
            }
            val teil = Rect()
            var rollt = false; var p = b.parent; while (p is View) { if (p is ScrollView) rollt = true; p = p.parent }
            if (!rollt && (!b.getGlobalVisibleRect(teil) || teil.width() < b.width || teil.height() < b.height)) maengel += "$wer: ragt hinaus, sichtbar $teil"
        }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(System.getProperty("fensterbilder")!!, "$schrift").apply { mkdirs() }.resolve("$name.png").outputStream().use { Bitmap.createScaledBitmap(b, v.width / 2, v.height / 2, true).compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun dialog(): Dialog = ShadowDialog.getLatestDialog().also { check(it.isShowing) }
    private fun zeige(name: String, zu: Boolean = true): View { ruhe(); val d = dialog(); return d.window!!.decorView.also { bild(name, it); if (zu) { d.dismiss(); ruhe() } } }

    private fun durchgang(s: Float) {
        schrift = s
        RuntimeEnvironment.setFontScale(s)
        val a = Robolectric.buildActivity(VideoActivity::class.java, Intent().setData(uri)).setup().get()
        ruhe()
        val v = a.window.decorView
        bild("player", v)
        val l = alle(v).filterIsInstance<Punkteliste>().single()
        l.waehle(2); ruhe()
        bild("punkt", v)
        l.waehle(35); ruhe()
        bild("punkt_unsicher", v)
        l.markiere(35); l.wertung.setze(l.wertung.zeilen[35], Seite.HINTEN); l.frischeAuf(); ruhe()
        bild("punkt_angegeben", v)
        tippe(v, "Vorn steht der andere"); zeige("vertauschen")
        tippe(v, "Anzeige"); zeige("anzeige")
        tippe(v, "Mehr zur Punkteliste"); zeige("menue")
        fun menue(s: String, name: String) { tippe(v, "Mehr zur Punkteliste"); tippe(dialog().window!!.decorView, s); zeige(name) }
        menue("Neuer Satz oder Tiebreak ab Punkt 36", "satz")
        menue("Stand am Anfang oder Vorsprung", "anfang")
        menue("Alle meine Angaben verwerfen", "verwerfen")
        tippe(v, "Mehr zur Punkteliste")
        dialog().let { d -> alle(d.window!!.decorView).filterIsInstance<Button>().first { it.text.startsWith("Fehlenden Punkt") }.performClick() }
        zeige("fehlender_punkt")
        tippe(v, "Statistik"); val st = zeige("statistik", zu = false)
        tippe(st, "Platzierung"); zeige("statistik_platzierung", zu = false)
        tippe(st, "Teilen"); zeige("statistik_teilen"); ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { it.dismiss() }
        l.markiere(1); l.markiere(4)
        tippe(v, "Export"); val ex = zeige("export", zu = false)
        tippe(ex, "Kurzvideo"); zeige("export_kurz", zu = false)
        alle(ex).filterIsInstance<ScrollView>().first { it.isShown }.let { it.scrollTo(0, it.getChildAt(0).height) }; zeige("export_kurz_unten", zu = false)
        alle(ex).filterIsInstance<ScrollView>().first { it.isShown }.scrollTo(0, 0)
        tippe(ex, "Match-Highlights"); zeige("export_match", zu = false)
        tippe(ex, "Statistik 1. Satz"); zeige("export_match_tafel", zu = false)
        alle(ex).filterIsInstance<ScrollView>().first { it.isShown }.let { it.scrollTo(0, it.getChildAt(0).height) }; zeige("export_match_unten", zu = false)
        alle(ex).filterIsInstance<ScrollView>().first { it.isShown }.scrollTo(0, 0); tippe(ex, "1:30 min")
        tippe(ex, "Schlag für Schlag"); zeige("export_schlaege", zu = false)
        tippe(ex, "Highlights 3"); zeige("export_highlights", zu = false)
        tippe(ex, "Filter"); zeige("export_filter", zu = false)
        tippe(ex, "Groß"); zeige("export_gross")
        tippe(v, "Bericht"); zeige("bericht")
        tippe(v, "Filter"); val fi = zeige("filter", zu = false)
        tippe(fi, "Breakball"); tippe(fi, "Durchgehen"); bild("durchgehen", v)
        tippe(v, "Filter aus")
        menue("Spielernamen und Linkshänder", "namen")
        Ballfenster(a, l.wertung.erg, l.wertung, l.wertung.erg.marken[3]).show(); zeige("knapper_ball")
        tippe(v, "Punkte"); bild("player_ohne_liste", v)
        tippe(v, "Punkte")
        a.finish()
    }

    @Test fun `Player wie am S23`() = pruefe(1.15f, ::durchgang)
    @Test fun `Player mit grosser Schrift`() = pruefe(1.3f, ::durchgang)
    @Test fun `Start wie am S23`() = pruefe(1.15f, ::start)
    @Test fun `Start mit grosser Schrift`() = pruefe(1.3f, ::start)

    private fun start(s: Float) {
        schrift = s
        RuntimeEnvironment.setFontScale(s)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO)
        val m = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(40) { Thread.sleep(50); ruhe() }
        val v = m.window.decorView
        bild("start", v)
        tippe(v, "Aufnehmen"); bild("aufnehmen", v)
        tippe(v, "Technik"); bild("technik", v)
        // Mitten in der Aufnahme, mit erfundenen Werten
        val ende = java.util.concurrent.CountDownLatch(1)
        m.rekorder = object : MainActivity.Rekorder {
            override fun nimmAuf(kamera: String, korrektur: Double) = ende.await()
            override fun stand() = FpsTest.Stand(3759, 14, 97.3, "HEISS (Drosselung)", 38, heiss = true)
            override fun trenne() = Unit
            override fun stoppe() = ende.countDown()
        }
        tippe(v, "Aufnehmen"); tippe(v, "Aufnahme starten")
        repeat(10) { Thread.sleep(50); ruhe() }
        bild("aufnahme_heiss", v)
        for (t in alle(v).filterIsInstance<android.widget.TextView>().filter { it.isShown }) t.layout?.let { l -> if (l.height > t.height || (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } || l.lineCount > 0 && l.getLineEnd(minOf(l.lineCount, t.maxLines) - 1) < t.text.length) maengel += "Aufnahme, Schrift $schrift: abgeschnitten „${t.text}“" }
        ende.countDown()
        m.finish()

        // Fenster, zu denen im echten Leben ein Video gehört
        val a = Robolectric.buildActivity(VideoActivity::class.java, Intent().setData(uri)).setup().get()
        fun ruf(name: String, vararg p: Any) = VideoActivity::class.java.declaredMethods.first { it.name == name && it.parameterCount == p.size }.apply { isAccessible = true }.invoke(a, *p)
        val szene = Szene(1280, 720)
        ruf("zeigeKalibrierung", szene.leer, bitmap(szene.leer)); ruhe()
        bild("einpassen", a.window.decorView)
        alle(a.window.decorView).filterIsInstance<Button>().first { it.text.toString() == "Meine Punkte verwenden" }.visibility = View.VISIBLE; ruhe()
        bild("einpassen_punkte", a.window.decorView)
        ruf("bieteFortsetzen", Unterbrochen.Eintrag(uri, "Clubmeisterschaft Finale.mp4", 62, null)); ruhe()
        bild("fortsetzen", a.window.decorView)
        val f = Fortschritt(a, "Video wird ausgewertet", "Am schnellsten geht es, wenn du die App offen lässt, am besten am Ladegerät: Der Bildschirm wird von selbst dunkel. " +
            "Schaltest du ihn aus oder öffnest etwas anderes, geht es langsamer weiter. Nach einer Unterbrechung kannst du dort fortsetzen, wo es aufgehört hat.", with(Bausteine) { a.knopf("Abbrechen", art = Art.LINIE) { } })
        f.zeige("Bild 103970 von 167705 (KI-Chip)\n75 Bilder je Sekunde, noch etwa 14 min\nDer Energiesparmodus bremst", 62)
        a.setContentView(f); ruhe()
        bild("auswerten", a.window.decorView)
        a.finish()
    }

    /** Was ins Video gezeichnet wird, einmal so groß wie im Player neben der Punkteliste und einmal wie im gespeicherten Video. */
    @Test fun `Videobild`() {
        val k = Kamera.blickAuf(doubleArrayOf(0.3, -Platz.HALBE_LAENGE - 7, 3.0), doubleArrayOf(0.0, 1.0, 0.0), 75.0, 1920, 1080)
        val marken = ArrayList<Marke>()
        for (i in 0 until 9) {
            val y = if (i % 2 == 0) 1 else -1; val urteil = if (i == 8) "OUT" else if (i == 5) "?" else "IN"
            marken += Marke(false, 1.0 + 2 * i, 1.0, -12.0 * y, 1.0, "~87 km/h", if (i == 0) "Aufschlag" else if (i == 8) "Topspin" else "", "", 0.0, if (y > 0) Seite.VORN else Seite.HINTEN, i == 0, 87.0, true, if (i in setOf(0, 3, 6)) null else i % 4 < 2)
            marken += Marke(true, 2.0 + 2 * i, -3.0 + 0.8 * i, (6.5 + i % 4 * 1.2) * y, 0.0, urteil, "7 ± 4 cm im ${if (urteil == "OUT") "Aus" else "Feld"}", urteil, 2.0, if (y > 0) Seite.HINTEN else Seite.VORN)
        }
        val e = Ergebnis(uri, "Bild", 1920, 1080, 50.0, LongArray(1000) { it * 20_000L }, DoubleArray(1000) { Double.NaN }, DoubleArray(1000) { Double.NaN }, k, Linse(0.0, 0.0, 1920, 1080), marken, "", punkte = listOf(Punktvorschlag(listOf(1.0), Seite.VORN, Haelfte.EINSTAND, Punktende(0.97, 18.0, "Test", 9))))
        val anzeige = Anzeige(e, Wertung(ctx, e).punktbild(), spur = false)
        for ((b, h) in listOf(1080 to 607, 1920 to 1080)) {
            val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
            for ((name, t) in listOf("aus" to 18.1, "in" to 16.1)) {
                bild.eraseColor(android.graphics.Color.rgb(176, 104, 66))
                anzeige.zeichne(Canvas(bild), b, h, (t * 50).toInt())
                File(System.getProperty("fensterbilder")!!, "video").apply { mkdirs() }.resolve("${name}_$h.png").outputStream().use { bild.compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
        }
    }

    /** Titel im Kurzvideo: Er muss alles verdecken, solange er steht, und davor und danach nichts übrig lassen. Bei hochkant und breit passt alles hinein. */
    @Test fun `Titelkarten`() {
        val lang = Titelkarte(ctx, "Anna – Ben", "Zweitlängster Ballwechsel", listOf("18 Schläge", "+ Härtester Aufschlag, 194 km/h · Anna  + Knapper Ball  + Schnellste Vorhand, 132 km/h · Ben"))
        val kurz = Titelkarte(ctx, "", "Knapper Ball", listOf("In oder Out?", ""))
        val ganz = app.ballistic.kern.Kurzvideo.TITEL
        for ((b, h) in listOf(1920 to 1080, 1080 to 1920, 2340 to 1080)) for ((name, karte) in listOf("lang" to lang, "kurz" to kurz)) {
            val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
            val punkte = IntArray(b * h)
            for (t in listOf(-Wischkarte.ZU, -Wischkarte.ZU / 2, 0.0, 0.1, ganz - 0.1, ganz, ganz + Wischkarte.AUF / 2, ganz + Wischkarte.AUF)) {
                bild.eraseColor(android.graphics.Color.MAGENTA)
                karte.zeichne(Canvas(bild), b.toFloat(), h.toFloat(), t)
                bild.getPixels(punkte, 0, b, 0, 0, b, h)
                val frei = punkte.count { it == android.graphics.Color.MAGENTA } / punkte.size.toDouble()
                assertTrue("$name $b × $h bei $t s: $frei frei", if (t in 0.0..ganz) frei == 0.0 else if (t <= -Wischkarte.ZU || t >= ganz + Wischkarte.AUF) frei == 1.0 else frei in 0.1..0.9)
                File(System.getProperty("fensterbilder")!!, "titel").apply { mkdirs() }.resolve("${name}_${b}_${(1000 * t).toInt()}.png").outputStream().use { Bitmap.createScaledBitmap(bild, b / 3, h / 3, true).compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
        }
    }

    /** Statistik im Video: verdeckt alles, auch bei hochkant und breit, mit langen Namen und fünf Sätzen. */
    @Test fun `Statistiktafeln`() {
        val e = Ergebnis.lade(ctx, uri)!!
        val w = Wertung(ctx, e)
        val z = w.statistik().kurz
        assertTrue("${z.map { it.titel }}", z.size >= 6)
        val karten = listOf(
            "satz" to Statistikkarte.fuer(ctx, w, app.ballistic.kern.Statistiktafel(0, 1)), "match" to Statistikkarte.fuer(ctx, w, app.ballistic.kern.Statistiktafel(null, 1)),
            "lang" to Statistikkarte(ctx, "Match", listOf("Maximiliane Mustermann-Beispiel", "Bartholomäus Langename"), listOf(listOf(7, 6), listOf(3, 6), listOf(6, 7), listOf(6, 4), listOf(10, 8)), z, w.reihe, 8.0),
        )
        for ((b, h) in listOf(1920 to 1080, 1080 to 1920, 2340 to 1080)) for ((name, karte) in karten) {
            val bild = Bitmap.createBitmap(b, h, Bitmap.Config.ARGB_8888)
            val punkte = IntArray(b * h)
            for (t in listOf(0.0, 0.3, karte.steht - 0.1)) {
                bild.eraseColor(android.graphics.Color.MAGENTA)
                karte.zeichne(Canvas(bild), b.toFloat(), h.toFloat(), t)
                bild.getPixels(punkte, 0, b, 0, 0, b, h)
                assertTrue("$name $b × $h bei $t s", punkte.none { it == android.graphics.Color.MAGENTA })
                File(System.getProperty("fensterbilder")!!, "titel").apply { mkdirs() }.resolve("statistik_${name}_${b}_${(1000 * t).toInt()}.png").outputStream().use { Bitmap.createScaledBitmap(bild, b / 2, h / 2, true).compress(Bitmap.CompressFormat.PNG, 90, it) }
            }
        }
    }

    /** Der ganze Flug in der Zeitlupe: Er blendet sich ab dem Schlag ein, und eine kurze Lücke in der Ballspur bleibt geschlossen. */
    @Test fun `Ballspur der Zeitlupe`() {
        val k = Kamera.blickAuf(doubleArrayOf(0.3, -Platz.HALBE_LAENGE - 7, 3.0), doubleArrayOf(0.0, 1.0, 0.0), 75.0, 1920, 1080)
        val u = DoubleArray(100) { if (it in 40..44) Double.NaN else 500.0 + 9 * it }; val v = DoubleArray(100) { 700 - 14.0 * it + 0.13 * it * it }
        val e = Ergebnis(uri, "Bild", 1920, 1080, 50.0, LongArray(100) { it * 20_000L }, u, v, k, Linse(0.0, 0.0, 1920, 1080), emptyList(), "")
        fun gelb(bild: Int, wo: Int): Int {
            val b = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(40, 90, 60)) }
            Anzeige(e, spur = false).apply { flugAb = 20 }.zeichne(Canvas(b), 1920, 1080, bild)
            File(System.getProperty("fensterbilder")!!, "titel").apply { mkdirs() }.resolve("zeitlupe_$bild.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
            return android.graphics.Color.red(b.getPixel((500.0 + 9 * wo).toInt(), (700 - 14.0 * wo + 0.13 * wo * wo).toInt()))
        }
        assertTrue(gelb(19, 19) < 60) // vor dem Schlag nichts
        val halb = gelb(26, 23)
        assertTrue("$halb", halb in 80..200)
        for (wo in listOf(23, 42, 70)) assertTrue("$wo", gelb(75, wo) > 220) // auch in der Lücke
        assertTrue(gelb(75, 15) < 60)
    }

    private fun pruefe(s: Float, tu: (Float) -> Unit) {
        tu(s)
        assertTrue(maengel.distinct().joinToString("\n", "${maengel.size} Mängel:\n"), maengel.isEmpty())
    }
}
