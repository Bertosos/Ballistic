package app.ballistic.probe.uhr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Verbindung zur Garmin-Uhr, ohne Garmin und ohne Uhr. Die Nachrichten stammen aus garmin/pruefen/nachrichten.js, also aus dem Code der Uhr-App. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w690dp-h360dp-land-xxhdpi")
class UhrTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val daten: JsonObject by lazy { Json.parseToJsonElement(javaClass.getResource("/uhr_nachrichten.json")!!.readText()).jsonObject }

    /** So, wie Garmins Paket sie liefert: Listen, Maps und ganze Zahlen. */
    private fun nachricht(p: JsonObject): Map<Any, Any> = mapOf("v" to p.getValue("v").jsonPrimitive.int, "id" to p.getValue("id").jsonPrimitive.int, "s" to p.getValue("s").jsonPrimitive.int, "ms" to p.getValue("ms").jsonPrimitive.int,
        "e" to p.getValue("e").jsonArray.map { z -> z.jsonArray.map { it.jsonPrimitive.int } })
    private fun post() = daten.getValue("post").jsonArray.map { it.jsonObject }
    private fun ordner() = File(ctx.filesDir, "uhr")

    @Test fun `Zwei Matches mit Funkloechern kommen vollstaendig und mit demselben Stand an`() {
        var u = Uhrpost(ordner())
        for ((i, p) in post().withIndex()) {
            if (i % 20 == 19) u = Uhrpost(ordner()) // App beendet und neu gestartet
            val a = u.empfange(nachricht(p), p.getValue("jetzt").jsonPrimitive.long)!!.an
            assertEquals(mapOf("ok" to p.getValue("ok").jsonPrimitive.int, "ms" to p.getValue("ms").jsonPrimitive.int, "s" to (p.getValue("jetzt").jsonPrimitive.long / 1000).toInt()), a)
        }
        val soll = daten.getValue("eingaben").jsonArray.map { it.jsonArray }
        for (h in listOf(u.heft!!, Uhrpost(ordner()).heft!!)) {
            assertEquals(soll.map { z -> z.take(3).map { it.jsonPrimitive.long } }, h.eingaben.map { listOf(it.nr.toLong(), it.art.toLong(), it.zeit) })
            assertEquals(0, h.fehlen)
        }
        assertEquals(soll.map { it[3].jsonPrimitive.content }, Uhrpost.staende(u.heft!!.eingaben).map { it?.kurz })
        assertEquals(Art.START_GEGNER.nr, Uhrpost.match(u.heft!!.eingaben).first().art)
        assertTrue("${u.heft!!.versatz}", u.heft!!.versatz!! in 3000..5000) // Das Handy geht 3 s vor, übertragen wird in 1 s
    }

    @Test fun `Doppeltes zaehlt einmal, Unsinn wird nicht beantwortet`() {
        val u = Uhrpost(ordner())
        val e = listOf(listOf(1, 1, 100), listOf(2, 2, 110))
        val gut = mapOf("v" to 1, "id" to 7, "e" to e, "s" to 111, "ms" to -5)
        assertEquals(2, u.empfange(gut, 111_500)!!.neu.size)
        assertEquals(0, u.empfange(gut, 121_500)!!.neu.size)
        assertEquals(mapOf("ok" to 2, "ms" to -5, "s" to 121), u.empfange(gut, 121_500)!!.an)
        for (x in listOf(null, "hallo", 5, emptyMap<Any, Any>(), gut - "id", gut - "e", gut + ("v" to 2), gut + ("e" to listOf(listOf(3, 2))), gut + ("e" to listOf(listOf(0, 2, 3))), gut + ("e" to listOf(listOf(3, null, 3))), gut + ("e" to listOf(listOf(3, 2.5, 3))), gut + ("e" to "x"))) assertNull("$x", u.empfange(x, 0))
        assertEquals(2, u.heft!!.eingaben.size)
        // Als Long geht es auch, und eine Lücke fällt auf
        assertEquals(1, u.empfange(gut + ("e" to listOf(listOf(5L, 3L, 120L))), 122_000)!!.neu.size)
        assertEquals(2, u.heft!!.fehlen)
        // Neu aufgespielte Uhr-App: Ihre Nummern beginnen wieder bei 1
        assertEquals(mapOf("ok" to 1, "ms" to -5, "s" to 130), u.empfange(gut + ("id" to 8) + ("e" to listOf(listOf(1, 10, 130))), 130_000)!!.an)
        assertEquals(1, u.heft!!.eingaben.size)
    }

    @Test fun `Mitten im Schreiben abgebrochen`() {
        val gut = mapOf("v" to 1, "id" to 7, "e" to listOf(listOf(1, 1, 100), listOf(2, 2, 110)), "s" to 111, "ms" to 1)
        Uhrpost(ordner()).empfange(gut, 111_500)
        val f = File(ordner(), "7.uhr")
        for (weg in 1..4) {
            f.writeText("1;1;100;111500;\n2;2;110;111500;\n".dropLast(weg))
            val u = Uhrpost(ordner())
            val da = if (weg == 1) 2 else 1 // Nur der Zeilenumbruch fehlt: Die Zeile ist vollständig
            assertEquals(da, u.heft!!.eingaben.size)
            assertEquals(2, u.empfange(gut + ("e" to listOf(listOf(2, 2, 110), listOf(3, 3, 120))), 125_000)!!.neu.size + da - 1)
            assertEquals(listOf(1, 2, 3), Uhrpost(ordner()).heft!!.eingaben.map { it.nr })
        }
    }

    @Test fun `Die Kennung ist die der Uhr-App`() {
        val m = File("../../garmin/versuch/manifest.xml").readText()
        assertEquals(Garminfunk.KENNUNG, Regex("application id=\"(\\w+)\"").find(m)!!.groupValues[1])
        val arten = File("../../garmin/versuch/source/Eingaben.mc").readText()
        assertEquals(Art.entries.associate { it.name to it.nr }, Regex("const ([A-Z_]+) = (\\d+);").findAll(arten.substringBefore("class Eingaben")).associate { it.groupValues[1] to it.groupValues[2].toInt() })
    }

    // ------------------------------------------------------------ Fenster
    private class Testfunk : Funk {
        var hoerer: Funk.Hoerer? = null
        val gesendet = ArrayList<Map<String, Any>>()
        override fun verbinde(hoerer: Funk.Hoerer) { this.hoerer = hoerer }
        override fun trenne() { hoerer = null }
    }

    private fun alle(v: View): Sequence<View> = sequence { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(alle(v.getChildAt(i))) }
    private fun texte(v: View) = alle(v).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()
    private fun ruhe() = shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
    private fun tippe(v: View, s: String) { alle(v).filterIsInstance<Button>().first { it.text.toString() == s }.performClick(); ruhe() }
    private fun bild(name: String, v: View) {
        ruhe()
        for (b in alle(v).filterIsInstance<TextView>().filter { it.isShown }) b.layout?.let { l ->
            assertTrue("$name: „${b.text}“ abgeschnitten", l.height <= b.height && (0 until l.lineCount).all { l.getEllipsisCount(it) == 0 && l.getLineWidth(it) <= b.width + 1 })
            if (Regex("[\\d:]+").matches(b.text)) assertEquals("$name: „${b.text}“ umbrochen", 1, l.lineCount)
            if (b is Button) assertTrue("$name: Knopf „${b.text}“ zu klein", b.height >= 40 * v.resources.displayMetrics.density)
        }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File(System.getProperty("fensterbilder")!!, "uhr").apply { mkdirs() }.resolve("$name.png").outputStream().use { Bitmap.createScaledBitmap(b, v.width / 2, v.height / 2, true).compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun durchgang(schrift: Float) {
        RuntimeEnvironment.setFontScale(schrift)
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val funk = Testfunk()
        var jetzt = 0L
        val d = Uhrdienst(ctx, funk) { jetzt }
        val f = Uhrfenster(a, d); f.show()
        val v = f.window!!.decorView
        bild("leer_$schrift", v)
        assertTrue("Garmin Connect antwortet noch nicht" in texte(v))
        funk.hoerer!!.garmin(false); funk.hoerer!!.meldung("Die App Garmin Connect ist nicht auf diesem Handy", fehler = true)
        bild("ohne_garmin_$schrift", v)
        tippe(v, "Neu verbinden")
        val alt = funk.hoerer!!
        alt.garmin(true); alt.uhr("fēnix 7S", true)
        bild("bereit_$schrift", v)
        val p = post()
        val zeichne = d.geaendert.single()
        for ((i, x) in p.withIndex()) {
            if (i < 5 || i == p.lastIndex) d.geaendert += zeichne else d.geaendert -= zeichne // jedes Mal neu zu zeichnen dauert am PC zu lang
            jetzt = x.getValue("jetzt").jsonPrimitive.long
            alt.nachricht(nachricht(x)) { funk.gesendet += it }
            if (i == MITTEN) { zeichne(); bild("mitten_$schrift", v) }
        }
        assertEquals(p.size, funk.gesendet.size)
        bild("ende_$schrift", v)
        val soll = daten.getValue("eingaben").jsonArray.last().jsonArray[3].jsonPrimitive.content
        assertTrue("$soll fehlt: ${texte(v)}", soll in texte(v))
        assertTrue(d.bericht().let { "Letztes Match" in it && soll in it && "fēnix 7S verbunden" in it })
        alt.uhr("fēnix 7S", false)
        bild("weg_$schrift", v)
        tippe(v, "Trennen")
        assertFalse(d.an)
        val zahl = d.nachrichten
        alt.nachricht(nachricht(p[0])) { error("nach dem Trennen keine Antwort") }
        assertEquals(zahl, d.nachrichten)
        f.dismiss(); ruhe()
        a.finish()
    }

    @Test fun `Fenster wie am S23`() = durchgang(1.15f)
    @Test fun `Fenster mit grosser Schrift`() = durchgang(1.3f)

    private companion object { const val MITTEN = 40 }

    /** Beim ersten Versuch liefen am Anfang alte Spielstände durch, während das neue Match schon begonnen hatte. */
    @Test fun `Nachgeholtes ist als alt zu erkennen`() {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val funk = Testfunk()
        var jetzt = 10_000_600L
        val d = Uhrdienst(ctx, funk) { jetzt }
        val f = Uhrfenster(a, d); f.show(); ruhe()
        val v = f.window!!.decorView
        fun schicke(vararg e: List<Int>) { funk.hoerer!!.nachricht(mapOf("v" to 1, "id" to 7, "e" to e.toList(), "s" to (jetzt / 1000 - 1).toInt(), "ms" to 1)) {}; ruhe() }
        funk.hoerer!!.garmin(true); funk.hoerer!!.uhr("fēnix 7S", true)
        schicke(listOf(1, 1, 7600), listOf(2, 2, 7660))
        val alt = "Nachgeholt: Das ist der Stand von ${Uhrdienst.zeit("HH:mm", 7_660_000)} Uhr."
        assertTrue("${texte(v)}", alt in texte(v) && "15 : 0" in texte(v))
        bild("nachgeholt_1.15", v)
        schicke(listOf(3, 10, 9998), listOf(4, 3, 9999))
        assertTrue("${texte(v)}", texte(v).none { it.startsWith("Nachgeholt") } && "0 : 15" in texte(v))
        assertTrue(d.bericht(), "Handy 1,6 s voraus" in d.bericht())
        f.dismiss(); ruhe(); a.finish()
    }

    /** Garmins echtes Paket auf einem Handy ohne Garmin Connect: Hinweis statt Absturz. */
    @Test fun `Ohne Garmin Connect`() {
        val d = Uhrdienst(ctx, Garminfunk(ctx))
        d.verbinde(); ruhe()
        assertEquals("Die App Garmin Connect ist nicht auf diesem Handy", d.fehler)
        assertFalse(d.garmin)
        d.trenne(); d.verbinde(); ruhe(); d.trenne()
    }
}
