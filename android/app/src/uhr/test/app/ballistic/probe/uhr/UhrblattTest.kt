package app.ballistic.probe.uhr

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import app.ballistic.kern.Kamera
import app.ballistic.kern.Linse
import app.ballistic.kern.Platz
import app.ballistic.kern.Seite
import app.ballistic.probe.Ergebnis
import app.ballistic.probe.Punkteliste
import app.ballistic.probe.VideoActivity
import app.ballistic.probe.Wertung
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** Von der Punkteliste aus die Punkte der Uhr übernehmen und wieder entfernen, an einem nachgespielten Match. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w690dp-h360dp-land-xxhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
class UhrblattTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val uri = Uri.parse("test://uhr")
    private val s = Nachspiel.von("halle_21min", 3)
    private val beginnt = Instant.ofEpochSecond(Nachspiel.UHR.toLong()).atZone(ZoneId.systemDefault())

    @Before fun video() {
        // Der Dienst lebt so lange wie die App, hier also länger als ein Test
        Uhrdienst::class.java.getDeclaredField("einer").apply { isAccessible = true }.set(null, null)
        lege("ballistic_${beginnt.format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))}_001.mp4")
    }

    private fun lege(name: String) {
        val fps = 10.0; val n = (s.dauer * fps).toInt()
        val k = Kamera.blickAuf(doubleArrayOf(0.3, -Platz.HALBE_LAENGE - 7, 3.0), doubleArrayOf(0.0, 1.0, 0.0), 75.0, 1920, 1080)
        Ergebnis(uri, name, 1920, 1080, fps, LongArray(n) { (it * 1e6 / fps).toLong() }, DoubleArray(n) { Double.NaN }, DoubleArray(n) { Double.NaN }, k, Linse(0.0, 0.0, 1920, 1080), emptyList(), "1920 × 1080\n\n", punkte = s.video).speichere(ctx)
    }

    private fun schreibe(e: List<Eingabe>) = File(ctx.filesDir, "uhr").apply { mkdirs() }.resolve("7.uhr").writeText(e.joinToString("") { "${it.nr};${it.art};${it.zeit};${it.angekommen};\n" })

    private fun alle(v: View): Sequence<View> = sequence { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(alle(v.getChildAt(i))) }
    private fun ruhe() = shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
    private fun tippe(v: View, s: String) { alle(v).filterIsInstance<Button>().first { it.isShown && (it.text.toString() == s || it.contentDescription == s) }.performClick(); ruhe() }
    private fun dialog(): Dialog = ShadowDialog.getShownDialogs().last { it.isShowing }
    private fun text(v: View) = alle(v).filterIsInstance<TextView>().filter { it.isShown }.joinToString("\n") { it.text }

    private fun bild(name: String, v: View) {
        for (b in alle(v).filterIsInstance<Button>().filter { it.isShown && it.layout != null }) assertTrue("$name: „${b.text}“ ist abgeschnitten", b.layout.height <= b.height && (0 until b.layout.lineCount).none { b.layout.getEllipsisCount(it) > 0 })
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(System.getProperty("fensterbilder")!!, "uhr").apply { mkdirs() }.resolve("$name.png").outputStream().use { Bitmap.createScaledBitmap(b, v.width / 2, v.height / 2, true).compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    /** Öffnet das Blatt aus dem Menü der Punkteliste und wartet auf den Abgleich. */
    private fun oeffne(v: View): View {
        tippe(v, "Mehr zur Punkteliste")
        tippe(dialog().window!!.decorView, "Punkte von der Garmin-Uhr")
        repeat(200) { if (text(dialog().window!!.decorView).contains("Vergleicht")) { Thread.sleep(50); ruhe() } }
        return dialog().window!!.decorView
    }

    private fun starte(schrift: Float): Pair<View, Punkteliste> {
        RuntimeEnvironment.setFontScale(schrift)
        val v = Robolectric.buildActivity(VideoActivity::class.java, Intent().setData(uri)).setup().get().also { ruhe() }.window.decorView
        return v to alle(v).filterIsInstance<Punkteliste>().single()
    }

    private fun durchgang(schrift: Float) {
        schreibe(s.eingaben)
        val (v, l) = starte(schrift)
        val vorher = l.wertung.offen
        // Etwas Eigenes, das der Uhr widerspricht
        val z = l.wertung.zeilen[30]; val meiner = z.gewertet?.gewinner?.andere ?: Seite.VORN
        l.wertung.setze(z, meiner)
        val eigene = l.wertung.alleAngaben
        var b = oeffne(v)
        bild("uebernehmen_$schrift", b)
        assertTrue(text(b), "zugeordnet" in text(b) && "Beim ersten Punkt stehst du ${if (s.punkte[0].ichVorn) "vorn" else "hinten"}" in text(b))
        assertFalse(text(b).contains("Entfernen"))
        tippe(b, "Übernehmen")
        assertTrue("${l.wertung.offen} von $vorher", l.wertung.offen * 3 < vorher)
        assertEquals(meiner, l.wertung.alleAngaben.single { it.t == z.punkt.t }.gewinner)
        assertEquals("Gespeichert", l.wertung.alleAngaben, Wertung(ctx, l.wertung.erg).alleAngaben)
        bild("liste_$schrift", v)
        l.waehle(l.wertung.zeilen.indexOfFirst { it.angabe?.uhr?.sicher == true && it.gewertet != null }); ruhe()
        assertTrue(text(l), "von deiner Uhr." in text(l))
        for ((was, wo) in listOf("ergaenzt" to l.wertung.zeilen.indexOfFirst { it.eigen }, "fraglich" to l.wertung.zeilen.indexOfFirst { !it.eigen && it.gewertet != null && it.angabe?.uhr?.sicher == false }, "ungezaehlt" to l.wertung.zeilen.indexOfFirst { it.angabe?.zaehlt == false && it.angabe?.uhr?.sicher == false }))
            if (wo >= 0) { l.waehle(wo); ruhe(); bild("${was}_$schrift", v); assertTrue(text(l), "Uhr" in text(l)) }
        // Den Fraglichen bestätigen: Dann ist er sicher und gehört dem Nutzer
        val f = l.wertung.zeilen.indexOfFirst { !it.eigen && it.gewertet != null && it.angabe?.uhr?.sicher == false }
        val nochOffen = l.wertung.offen
        l.wertung.setze(l.wertung.zeilen[f], l.wertung.zeilen[f].gewertet!!.gewinner); l.frischeAuf(); ruhe()
        assertTrue(l.wertung.zeilen[f].sicher); assertEquals(nochOffen - 1, l.wertung.offen)
        b = oeffne(v)
        bild("entfernen_$schrift", b)
        tippe(b, "Entfernen")
        assertFalse(Uhrangaben.da(l.wertung.alleAngaben))
        assertEquals("Nur Eigenes bleibt", eigene.size + 1, l.wertung.alleAngaben.size)
        assertEquals(app.ballistic.kern.Anfangsstand(), l.wertung.anfang)
    }

    @Test fun `Uebernehmen und entfernen`() = durchgang(1.15f)
    @Test fun `Mit grosser Schrift`() = durchgang(1.3f)

    @Test fun `Noch nichts von der Uhr`() {
        val b = oeffne(starte(1.15f).first)
        bild("nichts", b)
        assertTrue(text(b), "noch nichts da" in text(b)); assertFalse(text(b).contains("Übernehmen"))
    }

    @Test fun `Das Match gehoert zu einem anderen Video`() {
        schreibe(s.eingaben.map { it.copy(zeit = it.zeit - 90_000, angekommen = it.angekommen - 90_000_000) })
        val b = oeffne(starte(1.15f).first)
        bild("passt_nicht", b)
        assertTrue(text(b), "passt kein Match" in text(b) && "Das Video begann am" in text(b) && "An der Uhr gezählt" in text(b))
    }

    @Test fun `Beginn des Videos unbekannt`() {
        schreibe(s.eingaben); lege("Samstag Sandplatz.mp4")
        val b = oeffne(starte(1.15f).first)
        assertTrue(text(b), "Wann das Video begann, steht nicht darin." in text(b))
    }
}
