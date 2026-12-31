package app.ballistic.probe.uhr

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import app.ballistic.probe.Aufnahmedienst
import app.ballistic.probe.FpsTest
import app.ballistic.probe.MainActivity
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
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

/** Die Aufnahme von der Uhr aus steuern, mit nachgemachter Kamera. Ob Garmin Connect das Bild wirklich weiterreicht, zeigt erst die echte Uhr. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w690dp-h360dp-land-xxhdpi")
class FernbedienungTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    private class Testfunk : Funk {
        var hoerer: Funk.Hoerer? = null
        override fun verbinde(hoerer: Funk.Hoerer) { this.hoerer = hoerer }
        override fun trenne() { hoerer = null }
    }

    private class Testkamera : Kamerazugriff {
        override var erlaubt = true
        override var laeuft = false
        override var wach = false
        override var beschaeftigt = false
        var stand: FpsTest.Stand? = null
        val getan = ArrayList<String>()
        var fertig: ((Result<Bitmap>) -> Unit)? = null
        override fun stand() = stand
        override fun schalte() { getan += "schalte"; laeuft = !laeuft; beschaeftigt = laeuft }
        override fun trenne() { getan += "trenne" }
        override fun standbild(fertig: (Result<Bitmap>) -> Unit) { getan += "bild"; this.fertig = fertig }
    }

    private fun stand(teil: Int, heiss: Boolean = false, frei: Long = 50) = FpsTest.Stand(10, teil, 119.9, "normal", frei, heiss)
    private fun ruhe() = shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500))
    private fun aus(a: Map<String, Any>) = listOf("r", "a", "t", "w").map { a[it] }

    /** Eine Seite, die sichtbar ist, und die Fernbedienung dazu */
    private fun aufbau(tu: (Testkamera, Fernbedienung, org.robolectric.android.controller.ActivityController<android.app.Activity>) -> Unit) {
        val k = Testkamera(); val f = Fernbedienung(ctx) {}
        val a = Robolectric.buildActivity(android.app.Activity::class.java).create()
        f.nimm(a.get(), k) {}
        a.start().resume()
        tu(k, f, a)
    }

    private var nr = 100
    private fun Fernbedienung.befiehl(b: Befehl, alter: Int = 1, n: Int = ++nr) = antworte(mapOf("b" to listOf(n, b.nr, 5000 - alter)), 5_000_000)

    @Test fun `Starten, neuer Teil und stoppen`() = aufbau { k, f, _ ->
        assertEquals(listOf(null, 0, 0, 0), aus(f.antworte(emptyMap<Any, Any>(), 5_000_000)))
        assertEquals(listOf(1, 1, 0, 0), aus(f.befiehl(Befehl.START)))
        assertEquals("solange keine Datei wächst, läuft es nicht", listOf(null, 1, 0, 0), aus(f.antworte(emptyMap<Any, Any>(), 5_000_000)))
        k.stand = stand(0)
        assertEquals(1, f.antworte(emptyMap<Any, Any>(), 0)["a"])
        k.stand = stand(1)
        assertEquals(listOf(null, 2, 1, 0), aus(f.antworte(emptyMap<Any, Any>(), 5_000_000)))
        assertEquals("läuft schon", listOf(1, 2, 1, 0), aus(f.befiehl(Befehl.START)))
        assertEquals(listOf("schalte"), k.getan)
        f.befiehl(Befehl.TEIL)
        assertEquals("beim Filmen kein Bild", Folge.BESCHAEFTIGT.nr, f.befiehl(Befehl.BILD)["r"])
        k.stand = stand(2, heiss = true); assertEquals(listOf(null, 2, 2, 1), aus(f.antworte(emptyMap<Any, Any>(), 0)))
        k.stand = stand(2, frei = 4); assertEquals(listOf(null, 2, 2, 2), aus(f.antworte(emptyMap<Any, Any>(), 0)))
        assertEquals(1, f.befiehl(Befehl.STOPP)["r"])
        k.stand = null
        assertEquals(listOf(1, 0, 0, 0), aus(f.befiehl(Befehl.STOPP)))
        assertEquals(Folge.KEIN_VIDEO.nr, f.befiehl(Befehl.TEIL)["r"])
        assertEquals(listOf("schalte", "trenne", "schalte"), k.getan)
    }

    @Test fun `Jeder Befehl gilt einmal und nur kurz`() = aufbau { k, f, _ ->
        for (alter in listOf(13, 600, 100_000, -13)) assertEquals("$alter s", listOf(Folge.ZU_SPAET.nr, 0, 0, 0), aus(f.befiehl(Befehl.START, alter)))
        assertTrue(k.getan.isEmpty())
        // Dreimal geschickt, weil die Antwort verloren ging
        val n = ++nr
        repeat(3) { assertEquals(mapOf("b" to n, "r" to 1), f.befiehl(Befehl.START, 11, n).filterKeys { it in setOf("b", "r") }) }
        assertEquals(listOf("schalte"), k.getan)
        // Gestoppt, dann kommt ein alter Start noch einmal an
        f.befiehl(Befehl.STOPP)
        assertEquals(Folge.ZU_SPAET.nr, f.befiehl(Befehl.START, 11, n)["r"])
        assertEquals(listOf("schalte", "schalte"), k.getan)
        assertFalse(k.laeuft)
        for (x in listOf<Any?>("x", 5, listOf(1, 2), listOf("a", null, 3), null)) assertEquals(0, f.antworte(mapOf("b" to x), 5_000_000)["a"])
        assertEquals(2, k.getan.size)
    }

    @Test fun `Was nicht geht, wird gesagt`() = aufbau { k, f, a ->
        k.beschaeftigt = true; assertEquals(Folge.BESCHAEFTIGT.nr, f.befiehl(Befehl.START)["r"])
        k.beschaeftigt = false; k.erlaubt = false; assertEquals(Folge.KEINE_KAMERA.nr, f.befiehl(Befehl.START)["r"])
        k.erlaubt = true
        a.pause().stop(); assertEquals("Bildschirm aus", Folge.NICHT_OFFEN.nr, f.befiehl(Befehl.START)["r"])
        k.wach = true; assertEquals("Bildschirm aus, aber der Dienst läuft", Folge.GUT.nr, f.befiehl(Befehl.START)["r"])
        k.schalte(); k.getan.clear(); k.wach = false
        a.start(); assertEquals(Folge.GUT.nr, f.befiehl(Befehl.START)["r"])
        a.stop(); assertEquals("stoppen geht immer", Folge.GUT.nr, f.befiehl(Befehl.STOPP)["r"])
        assertEquals(listOf("schalte", "schalte"), k.getan)
        a.destroy(); assertNull(f.kamera)
        assertEquals(Folge.NICHT_OFFEN.nr, f.befiehl(Befehl.BILD)["r"])
    }

    @Test fun `Das Kamerabild kommt als Benachrichtigung mit Bild`() = aufbau { k, f, _ ->
        val nm = ctx.getSystemService(NotificationManager::class.java)
        shadowOf(nm).setNotificationsEnabled(false)
        assertEquals(Folge.KEINE_MITTEILUNG.nr, f.befiehl(Befehl.BILD)["r"])
        shadowOf(nm).setNotificationsEnabled(true)
        assertEquals(listOf(1, 0, 0, 0), aus(f.befiehl(Befehl.BILD)))
        val b = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        k.fertig!!(Result.success(b))
        fun alle() = nm.activeNotifications.sortedBy { it.id }
        fun post() = alle().last().notification
        assertTrue(post().extras.getString(Notification.EXTRA_TITLE)!!, Regex("Kamerabild \\d\\d:\\d\\d:\\d\\d").matches(post().extras.getString(Notification.EXTRA_TITLE)!!))
        @Suppress("DEPRECATION") assertEquals(480, post().extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE)!!.width)
        assertTrue(nm.getNotificationChannel(post().channelId).importance >= NotificationManager.IMPORTANCE_DEFAULT)
        assertEquals("nicht dauerhaft, sonst reicht Garmin Connect sie nicht weiter", 0, post().flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_LOCAL_ONLY))
        f.befiehl(Befehl.BILD); k.fertig!!(Result.failure(IllegalStateException("Kamera 0 öffnet nicht")))
        assertEquals("Ging nicht. Schau am Handy nach.", post().extras.getString(Notification.EXTRA_TEXT))
        // Jedes ist eine neue Benachrichtigung, sonst zeigt die Uhr nur das erste
        val bisher = alle().map { it.id }
        assertEquals(2, bisher.toSet().size)
        f.befiehl(Befehl.BILD); k.fertig!!(Result.success(b))
        assertEquals("Höchstens das vorige bleibt daneben stehen", listOf(bisher[1]), alle().map { it.id }.dropLast(1))
        assertTrue(alle().last().id > bisher[1])
        assertEquals("Android fasst sie nicht zusammen", 2, alle().map { it.notification.group }.toSet().size)
    }

    @Test fun `Uhr und Handy meinen dasselbe`() {
        val s = File("../../garmin/versuch/source/Fernbedienung.mc").readText()
        fun zahlen(modul: String) = Regex("const ([A-Z_]+) = (\\d+);").findAll(s.substringAfter("module $modul {").substringBefore("\n}")).associate { it.groupValues[1] to it.groupValues[2].toInt() }
        assertEquals(Befehl.entries.associate { it.name to it.nr }, zahlen("Befehl"))
        assertEquals(Video.entries.associate { it.name to it.nr }, zahlen("Video"))
        assertEquals(Folge.entries.associate { it.name to it.nr }, zahlen("Folge"))
        assertEquals(Warnung.entries.associate { it.name to it.nr }, zahlen("Warnung"))
    }

    // ------------------------------------------------------------ mit der echten Seite „Aufnehmen“
    private fun alle(v: View): Sequence<View> = sequence { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(alle(v.getChildAt(i))) }
    private fun texte(v: View) = alle(v).filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()
    private fun tippe(v: View, s: String) { alle(v).filterIsInstance<Button>().first { it.text.toString() == s }.performClick(); ruhe() }

    private fun setzeDienst(d: Uhrdienst?) = Uhrdienst.Companion::class.java.enclosingClass.getDeclaredField("einer").apply { isAccessible = true }.set(null, d)
    @After fun raeumeAuf() = setzeDienst(null)

    private fun seite(schrift: Float) {
        RuntimeEnvironment.setFontScale(schrift)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        val funk = Testfunk(); val jetzt = 1_798_563_570_000L
        File(ctx.filesDir, "uhr").apply { mkdirs() }.resolve("7.uhr").writeText("1;1;100;100500;\n") // Die Uhr war schon einmal da
        val d = Uhrdienst(ctx, funk) { jetzt }
        setzeDienst(d)
        val r = object : MainActivity.Rekorder {
            var ende = CountDownLatch(1)
            @Volatile var laeuft = false
            val getan = java.util.Collections.synchronizedList(ArrayList<String>())
            override fun nimmAuf(kamera: String, korrektur: Double, art: app.ballistic.probe.Aufnahmeart) { getan += "auf $korrektur"; laeuft = true; ende.await(); laeuft = false }
            override fun stand() = if (laeuft) FpsTest.Stand(65, 3, 119.9, "normal", 80, heiss = false) else null
            override fun trenne() { getan += "teil" }
            override fun stoppe() = ende.countDown()
            override fun standbild(kamera: String, korrektur: Double): Bitmap { getan += "bild $korrektur"; return Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888) }
        }
        val c = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true); val m = c.get()
        m.rekorder = r
        fun warte(bis: () -> Boolean) { repeat(100) { if (!bis()) { Thread.sleep(20); ruhe() } }; assertTrue(bis()) }
        assertTrue("verbindet sich von selbst", d.an)
        val v = m.window.decorView
        tippe(v, "Aufnehmen")
        assertTrue("Garmin-Uhr nicht verbunden" in texte(v))
        funk.hoerer!!.garmin(true); funk.hoerer!!.uhr("fēnix 7S", true); ruhe()
        assertTrue("${texte(v)}", "Garmin-Uhr verbunden" in texte(v))
        bild("aufnehmen_$schrift", v)
        tippe(v, "−1 EV"); tippe(v, "Videos")

        // Dieselben Nachrichten, die der Code der Uhr-App schickt
        val befehle = Json.parseToJsonElement(javaClass.getResource("/uhr_nachrichten.json")!!.readText()).jsonObject.getValue("befehle").jsonArray.map { it.jsonObject }
        fun schicke(was: String): Map<String, Any> {
            val n = befehle.single { it.getValue("was").jsonPrimitive.content == was }
            fun wert(e: kotlinx.serialization.json.JsonElement): Any = if (e is JsonArray) e.map(::wert) else (e as JsonPrimitive).int
            // Die Uhrzeit aus der Datei passt nur zum ersten Befehl, und die Nummern müssen steigen
            val b = listOf(++nr, (wert(n.getValue("b")) as List<*>)[1], (jetzt / 1000).toInt())
            var a: Map<String, Any>? = null
            funk.hoerer!!.nachricht((n - "was").mapValues { wert(it.value) } + ("b" to b)) { a = it }
            ruhe()
            assertTrue("$a", a!!["ok"] is Int && a!!.values.all { it is Int })
            return a!!
        }
        fun frage(): Map<String, Any> { var a: Map<String, Any>? = null; funk.hoerer!!.nachricht(mapOf("v" to 1, "id" to 7, "e" to emptyList<Any>(), "s" to 5, "ms" to 6)) { a = it }; return a!! }
        assertEquals(1, schicke("Kamerabild")["r"])
        warte { shadowOf(ctx.getSystemService(NotificationManager::class.java)).size() == 1 }
        warte { "Bereit" in texte(v) }
        assertEquals(1, schicke("Video starten")["r"])
        warte { frage()["a"] == 2 }
        assertEquals(3, frage()["t"])
        warte { "Aufnahme läuft · Teil 3" in texte(v) }
        bild("aufnahme_von_der_uhr_$schrift", v)
        fun spielt(vararg art: Art) = funk.hoerer!!.nachricht(mapOf("v" to 1, "id" to 7, "e" to art.mapIndexed { i, x -> listOf(2 + i, x.nr, (jetzt / 1000).toInt() - 9 + i) }, "s" to (jetzt / 1000).toInt(), "ms" to 6)) {}
        spielt(Art.PUNKT_ICH, Art.PUNKT_ICH, Art.PUNKT_GEGNER)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(25))
        assertTrue("${texte(v)}", texte(v).any { it.startsWith("Aufnahme läuft · 01:05 · Teil 3\nSpielstand 30:15, 0:0\n") })
        bild("aufnahme_dunkel_$schrift", v)
        assertEquals(1, schicke("Neuer Teil")["r"])
        c.pause().stop()
        assertEquals("auch wenn der Bildschirm ausging", 1, schicke("Video stoppen")["r"])
        warte { frage()["a"] == 0 }
        // Noch einmal, ohne dass jemand das Handy anfasst
        r.ende = CountDownLatch(1)
        warte { Aufnahmedienst.stand == Aufnahmedienst.Stand.BEREIT }
        assertEquals(1, schicke("Video starten")["r"])
        warte { frage()["a"] == 2 }
        assertEquals(Aufnahmedienst.Stand.LAEUFT, Aufnahmedienst.stand)
        assertEquals(1, schicke("Video stoppen")["r"])
        warte { frage()["a"] == 0 && Aufnahmedienst.stand == Aufnahmedienst.Stand.BEREIT }
        c.restart().resume().windowFocusChanged(true)
        assertEquals(listOf("bild -1.0", "auf -1.0", "teil", "auf -1.0"), r.getan)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(70))
        assertTrue("${texte(v)}", texte(v).any { it.startsWith("Bereit, die Uhr kann das Video starten") })
        // Wer die App verlässt, will nicht, dass sie weiter wartet
        c.userLeaving().pause().stop(); assertNull(Aufnahmedienst.stand)
        assertEquals(Folge.NICHT_OFFEN.nr, schicke("Video starten")["r"])
        c.restart().resume(); assertEquals(Aufnahmedienst.Stand.BEREIT, Aufnahmedienst.stand)
        assertTrue(d.bericht(), listOf("Video starten: gemacht", "Kamerabild als Benachrichtigung geschickt").all { it in d.bericht() } && "Nichts Neues" !in d.bericht())

        // „Trennen“ gilt auch beim nächsten Start
        d.schalteAb(); ruhe()
        assertTrue(texte(v).none { it.startsWith("Garmin-Uhr") })
        c.pause().stop().restart().resume()
        assertFalse(d.an)
        m.finish()
    }

    private fun bild(name: String, v: View) {
        ruhe()
        for (b in alle(v).filterIsInstance<TextView>().filter { it.isShown }) b.layout?.let { l -> assertTrue("$name: „${b.text}“ abgeschnitten", l.height <= b.height && (0 until l.lineCount).all { l.getEllipsisCount(it) == 0 }) }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        File(System.getProperty("fensterbilder")!!, "uhr").apply { mkdirs() }.resolve("$name.png").outputStream().use { Bitmap.createScaledBitmap(b, v.width / 2, v.height / 2, true).compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `Seite wie am S23`() = seite(1.15f)
    @Test fun `Seite mit grosser Schrift`() = seite(1.3f)
}
