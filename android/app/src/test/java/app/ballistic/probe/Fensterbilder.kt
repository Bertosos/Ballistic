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
import app.ballistic.kern.Flugbahn
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Kamera
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Linse
import app.ballistic.kern.Platz
import app.ballistic.kern.Punktende
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Reihe
import app.ballistic.kern.Seite
import app.ballistic.kern.Szene
import app.ballistic.kern.Zeitlupe
import java.io.File
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        val u = DoubleArray(n) { Double.NaN }; val v = DoubleArray(n) { Double.NaN }
        for (i in 0 until 86) {
            val t = 10.0 + 50 * i
            val seite = if ((i / 5 + 1) / 2 % 2 == 0) Seite.VORN else Seite.HINTEN; val y = if (seite == Seite.VORN) -1 else 1
            marken += Marke(false, t, 0.0, 12.0 * y, 2.7, "~154 km/h", "Aufschlag", "", 0.0, seite, true, 154.0)
            // Rund um das Treffen ist der Ball zu sehen; wer die ersten fünf Punkte aufschlägt, trifft höher
            k.projiziere(0.3, 11.75 * y, if (i / 5 % 2 == 0) 2.92 else 2.64).let { p -> for (j in -8..8) (t * fps).toInt().let { u[it + j] = p[0]; v[it + j] = p[1] } }
            marken += Marke(true, t + 0.7, 1.0, -5.0 * y, 0.0, "IN", "1,2 ± 0,1 m im Feld", "IN", 2.0)
            marken += Marke(false, t + 1.4, 2.0, -12.0 * y, 1.0, "~104 km/h", "", "", 0.0, seite.andere, false, 104.0, true, i % 2 == 0)
            marken += Marke(true, t + 2.4, 4.21, 9.32 * y, 0.0, "OUT", "10 ± 4 cm im Aus", "OUT", 2.0, abstandM = -0.095, unsicherM = 0.041)
            punkte += Punktvorschlag(listOf(t), seite, if (i % 5 % 2 == 0) Haelfte.EINSTAND else Haelfte.VORTEIL, Punktende(if (i % 7 == 0) 0.55 else if (i % 3 == 0) 0.03 else 0.97, t + 2.4, "Ball des vorderen Spielers im Aus", 2))
        }
        val e = Ergebnis(uri, "Samstag Sandplatz.mp4", 1920, 1080, fps, LongArray(n) { (it * 1e6 / fps).toLong() }, u, v, k, Linse(0.0, 0.0, 1920, 1080), marken, "1920 × 1080\n\n", punkte = punkte)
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

    private fun dialog(): Dialog = ShadowDialog.getShownDialogs().last { it.isShowing } // Darüber kann schon eins zugegangen sein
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
        alle(st).first { it.contentDescription?.startsWith("Mittlere Abschlaghöhe") == true }.let { z ->
            check(z.contentDescription == "Mittlere Abschlaghöhe: Anna 2,9 m, Ben 2,6 m") { "${z.contentDescription}" }
            z.requestRectangleOnScreen(android.graphics.Rect(0, 0, z.width, z.height), true); ruhe()
        }
        zeige("statistik_abschlag", zu = false)
        tippe(st, "Platzierung"); zeige("statistik_platzierung", zu = false)
        tippe(st, "Teilen"); zeige("statistik_teilen"); ShadowDialog.getShownDialogs().filter { it.isShowing }.forEach { it.dismiss() }
        l.markiere(1); l.markiere(4)
        tippe(v, "Export"); val ex = zeige("export", zu = false)
        tippe(ex, "Kurzvideo"); zeige("export_kurz", zu = false)
        // Eine Szene tauschen, eine mit Zeitlupe: Alle anderen Zeilen bleiben, wie sie sind
        fun zeilen() = alle(ex).filter { it.isShown && it.contentDescription?.startsWith("Szene ") == true }.associate { z -> z.contentDescription.toString() to alle(z).joinToString("|") { "${(it as? android.widget.TextView)?.text} ${it.contentDescription}" } }
        val vorher = zeilen()
        tippe(ex, "Härtester Aufschlag: nächste nehmen"); tippe(ex, "Längster Ballwechsel mit Zeitlupe")
        val nachher = zeilen()
        assertEquals(setOf("Szene Härtester Aufschlag", "Szene Längster Ballwechsel"), vorher.keys.filterTo(HashSet()) { vorher[it] != nachher[it] })
        zeige("export_kurz_geaendert", zu = false)
        alle(ex).filterIsInstance<ScrollView>().first { it.isShown }.let { it.scrollTo(0, it.getChildAt(0).height) }; zeige("export_kurz_unten", zu = false)
        alle(ex).filterIsInstance<ScrollView>().first { it.isShown }.scrollTo(0, 0)
        fun gleichLang() { // auf dem Knopf und in der Vorschau
            val texte = alle(ex).filterIsInstance<android.widget.TextView>().filter { it.isShown }.map { it.text.toString() }.toList()
            assertEquals(texte.first { it.startsWith("Speichern (") }.substringAfter("(").trim(')'), texte.first { " / " in it }.substringAfter(" / "))
        }
        tippe(ex, "Ganzes Kurzvideo abspielen"); gleichLang()
        // Einstellungen: Ein längerer Titel macht nur das Video länger, die Szenen bleiben
        fun lang() = alle(ex).filterIsInstance<Button>().first { it.isShown && it.text.startsWith("Speichern (") }.text.toString().substringAfter("(").trim(')').split(":").let { 60 * it[0].toInt() + it[1].toInt() }
        val szenen = zeilen(); val vorhin = lang(); val titel = alle(ex).filter { it.isShown && it.contentDescription?.startsWith("Szene ") == true }.count { z -> alle(z).filterIsInstance<android.widget.CheckBox>().single().isChecked }
        /** In der Zeile mit dieser Überschrift. */
        fun stelle(was: String, wert: String, vorher: () -> Unit = {}) {
            tippe(ex, "Einstellungen: Zeiten für Szenen, Titel und Statistik"); vorher()
            val blatt = dialog().window!!.decorView
            val zeile = alle(blatt).filterIsInstance<android.widget.TextView>().single { it.text.toString() == was }.parent as View
            tippe(zeile, wert); tippe(blatt, "Fertig"); gleichLang()
        }
        stelle("So lange steht ein Titel", "4") { zeige("export_einstellungen", zu = false) }
        assertEquals(szenen, zeilen())
        assertTrue("$vorhin s, dann ${lang()} s mit $titel Szenen", lang() - vorhin in 2..(1.5 * titel).toInt() + 1)
        assertEquals(4f, ctx.getSharedPreferences("export", android.content.Context.MODE_PRIVATE).getFloat("titelzeit", 0f))
        stelle("So lange steht ein Titel", "2,5")
        // Szenen 3 s länger: wieder dieselben, und jeder andere Eintrag bleibt
        val dabei = alle(ex).filterIsInstance<android.widget.CheckBox>().filter { it.isShown && it.isChecked }.map { name(it) }.toList()
        stelle("Ende: Sekunden nach dem letzten Schlag", "8")
        assertTrue("$vorhin s, dann ${lang()} s mit $titel Szenen", lang() - vorhin in 3..3 * titel + 1)
        assertEquals(dabei, alle(ex).filterIsInstance<android.widget.CheckBox>().filter { it.isShown && it.isChecked }.map { name(it) }.toList())
        stelle("Ende: Sekunden nach dem letzten Schlag", "5")
        assertEquals(szenen, zeilen()); assertEquals(vorhin, lang())

        // Vorspann: Beim ersten Mal fragt die App. Bricht man ab, bleibt er aus
        fun vorspann() = alle(ex).single { it.contentDescription == "Szene Vorspann" }
        fun worte(v: View) = alle(v).filterIsInstance<android.widget.TextView>().map { it.text.toString() }.filter { it.isNotEmpty() }.toList()
        fun haken(s: String) { alle(ex).filterIsInstance<android.widget.CheckBox>().single { it.isShown && name(it) == s }.performClick(); ruhe() }
        fun feld(s: String) = alle(dialog().window!!.decorView).filterIsInstance<android.widget.EditText>().single { it.contentDescription == s }
        assertEquals(listOf("Vorspann", "Wer gegen wen, Datum und Ort"), worte(vorspann()))
        haken("Vorspann dazunehmen"); tippe(dialog().window!!.decorView, "Abbrechen")
        assertEquals(vorhin, lang()); assertEquals("Vorspann dazunehmen", name(alle(vorspann()).filterIsInstance<android.widget.CheckBox>().single()))
        haken("Vorspann dazunehmen")
        assertEquals(listOf("Anna", "Ben", ""), listOf("Spieler 1", "Spieler 2", "Ort").map { feld(it).text.toString() })
        feld("Datum").setText("22. Dezember 2026"); feld("Ort").setText("Tennishalle Musterstadt"); zeige("export_vorspann_frage", zu = false)
        tippe(dialog().window!!.decorView, "Fertig")
        assertEquals(listOf("Vorspann", "Anna gegen Ben · 22. Dezember 2026 · Tennishalle Musterstadt"), worte(vorspann()))
        gleichLang(); assertEquals(vorhin + 5, lang())
        zeige("export_vorspann", zu = false)
        assertEquals(Vorspann("Anna", "Ben", "22. Dezember 2026", "Tennishalle Musterstadt"), Wertung(ctx, Ergebnis.lade(ctx, uri)!!).vorspann)
        stelle("So lange steht der Vorspann", "3"); assertEquals(vorhin + 3, lang()); stelle("So lange steht der Vorspann", "5")
        haken("Vorspann herausnehmen"); assertEquals(vorhin, lang())
        haken("Vorspann dazunehmen"); assertEquals(vorhin + 5, lang()) // fragt nicht noch einmal
        tippe(ex, "Match-Highlights"); gleichLang(); zeige("export_match", zu = false)
        // Nur in der Liste steht, wie es ausging
        assertTrue(alle(ex).filter { it.isShown && it.contentDescription?.startsWith("Szene Punkt") == true }.map { worte(it) }.any { (oben, unten) -> "Break" !in oben.split(" + ") && unten.startsWith("Break · ") })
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

    @Test fun `Ganzes Spiel wie am S23`() = pruefe(1.15f, ::spielauswahl)
    @Test fun `Ganzes Spiel mit grosser Schrift`() = pruefe(1.3f, ::spielauswahl)

    private fun spielauswahl(s: Float) {
        schrift = s
        RuntimeEnvironment.setFontScale(s)
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get(); ruhe()
        val zone = java.time.ZoneId.of("Europe/Vienna")
        fun teile(zeit: String, n: Int) = (1..n).map { Videodatei(Uri.parse("content://media/$zeit/$it"), "ballistic_20261231_${zeit}_%03d.mp4".format(it), null, 300.0) }
        val eins = teile("101500", 6); val zwei = teile("104800", 8)
        var gewaehlt = emptyList<String>(); var einzeln = 0
        fun frage(alle: List<Videodatei>) = Spielauswahl.frage(a, eins[2], Aufnahme.zusammen(alle, eins[2], zone), 59.4, zone, { l -> gewaehlt = l.map { it.name } }) { einzeln++ }.show()
        frage(eins)
        tippe(zeige("spiel_eine", zu = false), "Zusammen auswerten")
        assertEquals(eins.map { it.name }, gewaehlt)
        frage(eins + zwei.filter { it.name != "ballistic_20261231_104800_003.mp4" })
        val v = zeige("spiel_zwei", zu = false)
        alle(v).filterIsInstance<android.widget.CheckBox>().first().performClick(); ruhe()
        tippe(zeige("spiel_zwei_ab", zu = false), "Zusammen auswerten")
        assertEquals(7, gewaehlt.size); assertTrue(gewaehlt.all { "104800" in it })
        frage(eins); tippe(zeige("spiel_eine", zu = false), "Nur diesen Teil")
        assertEquals(1, einzeln)
    }

    private fun start(s: Float) {
        schrift = s
        RuntimeEnvironment.setFontScale(s)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO)
        val m = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true).get()
        repeat(40) { Thread.sleep(50); ruhe() }
        val v = m.window.decorView
        bild("start", v)
        tippe(v, "Aufnehmen"); bild("aufnehmen", v)
        tippe(v, "Technik"); bild("technik", v)
        // Mitten in der Aufnahme, mit erfundenen Werten
        val ende = java.util.concurrent.CountDownLatch(1)
        m.rekorder = object : MainActivity.Rekorder {
            override fun nimmAuf(kamera: String, korrektur: Double, art: Aufnahmeart) = ende.await()
            override fun stand() = FpsTest.Stand(3759, 14, 97.3, "HEISS (Drosselung)", 38, heiss = true)
            override fun trenne() = Unit
            override fun stoppe() = ende.countDown()
        }
        tippe(v, "Aufnehmen"); tippe(v, "Aufnahme starten")
        repeat(10) { Thread.sleep(50); ruhe() }
        bild("aufnahme_heiss", v)
        for (t in alle(v).filterIsInstance<android.widget.TextView>().filter { it.isShown }) t.layout?.let { l -> if (l.height > t.height || (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } || l.lineCount > 0 && l.getLineEnd(minOf(l.lineCount, t.maxLines) - 1) < t.text.length) maengel += "Aufnahme, Schrift $schrift: abgeschnitten „${t.text}“" }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(25))
        assertTrue(m.dunkel.an); bild("aufnahme_dunkel", v)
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

        // Aus der Liste entfernen: erst nach der Rückfrage, dann aber alles, was dazu gespeichert ist
        val zuletzt = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun warte() = repeat(10) { Thread.sleep(50); ruhe() }
        fun gespeichert() = ctx.filesDir.walk().filter { it.isFile && it.path.contains(Ergebnis.kennung(uri)) }.map { it.parentFile!!.name }.toSet()
        warte()
        val liste = zuletzt.window.decorView
        val entfernen = "Samstag Sandplatz.mp4 aus der Liste entfernen"
        assertTrue("${gespeichert()}", gespeichert().containsAll(setOf("auswertungen", "wertungen", "uebersicht")))
        tippe(liste, entfernen); zeige("entfernen", zu = false); tippe(dialog().window!!.decorView, "Abbrechen"); warte()
        assertTrue(Ergebnis.lade(ctx, uri) != null)
        tippe(liste, entfernen); tippe(dialog().window!!.decorView, "Entfernen"); warte()
        assertEquals(emptySet<String>(), gespeichert())
        assertTrue(alle(liste).filterIsInstance<android.widget.TextView>().any { it.isShown && it.text.startsWith("Hier stehen deine ausgewerteten Videos") })
        bild("start_leer", liste)
        zuletzt.finish()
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
        val ganz = app.ballistic.kern.Tafelzeiten.VORGABE.titel
        fun vorspann(a: String, b: String, datum: String, ort: String) = Titelkarte.vorspann(ctx, Vorspann(a, b, datum, ort), ganz)
        val karten = listOf("lang" to lang, "kurz" to kurz, "satzball" to Titelkarte(ctx, "1. Satz · Anna 5:4 Ben", "Satzball", listOf("Chance für Anna", "+ Zweitlängster Ballwechsel")),
            "vorspann" to vorspann("Anna", "Ben", "22. Dezember 2026", "Tennishalle Musterstadt"), "vorspann_lang" to vorspann("Maximiliane Mustermann-Beispiel", "Bartholomäus Langename", "Samstag, 22. Dezember 2026", "Tennishalle Musterstadt, Platz 12"),
            "vorspann_ohne" to vorspann("", "", "22. Dezember 2026", ""))
        for ((b, h) in listOf(1920 to 1080, 1080 to 1920, 2340 to 1080)) for ((name, karte) in karten) {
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
            "satz" to Statistikkarte.fuer(ctx, w, app.ballistic.kern.Statistiktafel(0, 1, 10.0)), "match" to Statistikkarte.fuer(ctx, w, app.ballistic.kern.Statistiktafel(null, 1, 12.0)),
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

    private fun erfunden(): Ergebnis {
        val k = Kamera.blickAuf(doubleArrayOf(0.3, -Platz.HALBE_LAENGE - 7, 3.0), doubleArrayOf(0.0, 1.0, 0.0), 75.0, 1920, 1080)
        val u = DoubleArray(400) { if (it in 41..43) Double.NaN else 500.0 + 9 * it }; val v = DoubleArray(400) { 700 - 14.0 * it + 0.13 * it * it }
        return Ergebnis(uri, "Bild", 1920, 1080, 50.0, LongArray(400) { it * 20_000L }, u, v, k, Linse(0.0, 0.0, 1920, 1080), emptyList(), "")
    }

    /** Ein Bild mit falschen Farben unter mehreren ändert den Belag nicht. */
    @Test fun `Farben des Platzes`() {
        val gruen = Platzfarben(floatArrayOf(74f, 128f, 96f), floatArrayOf(52f, 96f, 74f)); val lila = Platzfarben(floatArrayOf(150f, 70f, 170f), floatArrayOf(130f, 50f, 150f))
        for (wo in 0..4) Platzfarben.mitte(List(5) { if (it == wo) lila else gruen }).let { assertEquals(gruen.innen.toList() + gruen.aussen.toList(), it.innen.toList() + it.aussen.toList()) }
        assertEquals(gruen.innen.toList(), Platzfarben.mitte(listOf(gruen)).innen.toList())
    }

    /** Die Ballspur in der Zeitlupe: Sie blendet sich ab dem Schlag ein und sieht dann genauso aus wie im Player. */
    @Test fun `Ballspur der Zeitlupe`() {
        val e = erfunden()
        fun bild(bild: Int, schlag: Int, spur: Boolean = false, lupenspur: Boolean = true) = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).also {
            it.eraseColor(android.graphics.Color.rgb(40, 90, 60))
            Anzeige(e, spur = spur, lupenspur = lupenspur).zeichne(Canvas(it), 1920, 1080, bild, schlag = schlag)
            File(System.getProperty("fensterbilder")!!, "titel").apply { mkdirs() }.resolve("zeitlupe_${bild}_$schlag.png").outputStream().use { f -> it.compress(Bitmap.CompressFormat.PNG, 90, f) }
        }
        fun gelb(b: Bitmap, wo: Int) = android.graphics.Color.red(b.getPixel((500.0 + 9 * wo).toInt(), (700 - 14.0 * wo + 0.13 * wo * wo).toInt()))
        assertTrue(gelb(bild(19, 20), 19) < 60) // vor dem Schlag nichts
        val halb = gelb(bild(26, 20), 24)
        assertTrue("$halb", halb in 80..200)
        val spaeter = bild(50, 20)
        assertTrue(spaeter.sameAs(bild(50, -1, spur = true)))
        assertTrue(gelb(spaeter, 48) > 200 && gelb(spaeter, 42) > 120) // auch in der Lücke
        assertTrue(bild(50, 20, spur = true, lupenspur = false).sameAs(bild(50, -1)))
    }

    /** Ball der Animation: sauber gelb mit weißer Naht, weiche Kante, maßstäblich groß, dreht sich im Flug und liegt beim Aufsprung immer gleich. */
    @Test fun `Tennisball der Animation`() {
        val blick = Kamera.blickAuf(doubleArrayOf(0.3, -14.0, 2.0), doubleArrayOf(0.0, 0.0, 0.5), 60.0, 1920, 1080).r
        val grund = android.graphics.Color.rgb(74, 128, 96)
        val ball = Tennisball()
        fun bild(r: Float, bisAuf: Double, deckkraft: Double = 1.0, x: Float = 150f) = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).also { it.eraseColor(grund); ball.male(Canvas(it), x, 150f, r, blick, 1.3, bisAuf, deckkraft) }
        val gross = bild(120f, 0.0)
        val reihe = Bitmap.createBitmap(1800, 600, Bitmap.Config.ARGB_8888)
        Canvas(reihe).let { c ->
            for (i in 0..5) c.drawBitmap(bild(120f, 0.004 * i), 300f * i, 0f, null)
            for ((i, r) in listOf(3.3f, 6f, 10f, 16f, 25f, 40f).withIndex()) c.drawBitmap(bild(r, 0.0), 300f * i, 300f, null)
        }
        File(System.getProperty("fensterbilder")!!, "titel").apply { mkdirs() }.resolve("tennisball.png").outputStream().use { f -> reihe.compress(Bitmap.CompressFormat.PNG, 90, f) }
        fun punkte(b: Bitmap) = IntArray(300 * 300).also { b.getPixels(it, 0, 300, 0, 0, 300, 300) }
        fun rot(c: Int) = c shr 16 and 255
        fun gruen(c: Int) = c shr 8 and 255
        fun blau(c: Int) = c and 255
        for (r in listOf(3.3f, 10f, 40f, 120f)) {
            val p = punkte(bild(r, 0.0))
            val flaeche = p.count { it != grund }
            assertTrue("$r: $flaeche", flaeche / (Math.PI * r * r) in 0.95..(1 + 2.6 / r).pow(2)) // so groß wie gemessen, nur die Kante ist weicher
        }
        val innen = punkte(gross).filterIndexed { i, _ -> kotlin.math.hypot(i % 300 - 149.5, i / 300 - 149.5) < 110 }
        val weiss = innen.count { blau(it) > 170 }
        assertTrue("$weiss von ${innen.size}", weiss in innen.size / 25..innen.size / 4)
        assertTrue(innen.filter { blau(it) < 120 }.let { g -> g.size > innen.size / 2 && g.all { rot(it) > 140 && gruen(it) > 140 && kotlin.math.abs(rot(it) - gruen(it)) < 25 } }) // keine dunklen Flecken, kein Grün
        assertTrue(gross.sameAs(bild(120f, 0.0)) && gross.sameAs(bild(120f, -0.2))) // nach dem Aufsprung dreht er sich nicht weiter
        assertTrue(!gross.sameAs(bild(120f, 0.004)))
        assertTrue(punkte(bild(120f, 0.0, 0.0)).all { it == grund })
        assertTrue(!bild(3.3f, 0.0).sameAs(bild(3.3f, 0.0, x = 150.4f))) // gleitet auch zwischen den Bildpunkten
        val ab = System.nanoTime(); repeat(20) { ball.male(Canvas(gross), 150f, 150f, 25f, blick, 1.3, 0.01 * it, 1.0) }
        println("Tennisball mit 25 Punkten Halbmesser: ${(System.nanoTime() - ab) / 20 / 1000} µs")
    }

    /** Der Ablauf in der Vorschau: gleich lang wie geplant, und jede Stelle des Balkens führt zu ihrem Bild und zurück. */
    @Test fun `Ablauf der Vorschau`() {
        val e = erfunden()
        val lupe = Zeitlupe(1.4, 1.7, 2.4)
        val leer = Reihe(DoubleArray(0), DoubleArray(0), DoubleArray(0))
        val film = KnapperBall(Flugbahn(5.0, doubleArrayOf(4.21, -9.32, Platz.BALLRADIUS), doubleArrayOf(2.0, -20.0, -5.5), 0.0, 4.7, 5.0, leer), e.kamera, -0.1, 0.04, "OUT")
        fun titel(s: String) = Titelkarte(ctx, "", s, emptyList(), steht = 1.4)
        val tafel = object : Wischkarte(ctx, 6.0) { override fun inhalt(c: Canvas, b: Float, h: Float, t: Double) = Unit }
        val bereiche = listOf(50..149, 200..299)
        val mit = Ablauf(ctx, e, bereiche, listOf(Einlage(lupe, 85, 149), Einlage(film, 250, 260)), listOf(listOf(titel("A")), listOf(titel("B")), listOf(tafel)))
        // Titel, 2 s, Zeitlupe, Titel, 61 Bilder, Animation, 39 Bilder, Tafel
        assertEquals(listOf(50..149, 70..120, 200..260, 260..260, 261..299, 299..299), mit.strecken.map { it.bilder })
        assertEquals(listOf(listOf(1.4), listOf(), listOf(1.4), listOf<Double?>(null), listOf(), listOf(6.0)), mit.strecken.map { it.halte })
        assertEquals(listOf(1.0, 0.5, 1.0, 1.0, 1.0, 1.0), mit.strecken.map { it.tempo })
        assertEquals(listOf(0, 0, 1, 1, 1, 1), mit.teile.map { it.bereich })
        assertEquals(1.4 + 2 + 51 / 25.0 + 1.4 + 2 + KnapperBall.DAUER + 6, mit.dauer, 1e-9)
        assertTrue(mit.schlusskarte === tafel)
        val nichts = Halt(0, 0)
        for ((k, t) in mit.teile.withIndex()) for (i in t.strecke.bilder) {
            val zeit = mit.zeit(Ort(k, i), Halt(t.halte.size, 0), 0.0, 0)
            val o = mit.ort(zeit + 1e-3)
            if (!t.steht) assertEquals(listOf(k, i), listOf(o.strecke, o.bild))
        }
        // In einem Halt: das Bild, vor dem er steht, und die Zeit läuft mit
        assertEquals(listOf(2, 200), mit.ort(1.4 + 2 + 51 / 25.0 + 0.5).let { listOf(it.strecke, it.bild) })
        assertEquals(listOf(3, 260), mit.ort(mit.teile[3].beginn - 3).let { listOf(it.strecke, it.bild) })
        assertEquals(listOf(0.0, 0.5, 1.4), listOf(nichts, Halt(0, 1_000_000_000), Halt(1, 0)).map { mit.zeit(Ort(0, 50), it, 0.0, 1_500_000_000) })
        assertEquals(mit.teile[3].beginn - KnapperBall.DAUER + 2, mit.zeit(Ort(3, 260), Halt(0, 1), 2.0, 99_000_000_000), 1e-9)
        // Eine andere Auswahl: Was gerade zu sehen ist, bleibt, solange es das noch gibt
        val ohne = Ablauf(ctx, e, bereiche, emptyList(), emptyList())
        val zweiter = Ablauf(ctx, e, listOf(200..299), emptyList(), emptyList())
        fun von(o: Ort, zu: Ablauf) = zu.entspricht(mit, o).let { listOf(it.strecke, it.bild) }
        assertEquals(listOf(listOf(1, 90), listOf(0, 90), listOf(3, 260), listOf(1, 260), listOf(0, 200), listOf(4, 299)),
            listOf(von(Ort(1, 90), mit), von(Ort(1, 90), ohne), von(Ort(3, 260), mit), von(Ort(3, 260), ohne), von(Ort(1, 90), zweiter), von(Ort(5, 299), mit)))
        assertNull(ohne.schlusskarte)
        assertEquals(4.0, ohne.dauer, 1e-9)
    }

    private fun pruefe(s: Float, tu: (Float) -> Unit) {
        tu(s)
        assertTrue(maengel.distinct().joinToString("\n", "${maengel.size} Mängel:\n"), maengel.isEmpty())
    }
}
