package app.ballistic.probe

import android.app.Notification
import android.content.pm.ServiceInfo
import android.media.MediaFormat
import android.os.Looper
import android.util.Size
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.TextView
import java.time.Duration
import java.util.concurrent.CountDownLatch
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
import org.robolectric.shadows.ShadowPowerManager

/** Größe des Videos, dunkler Bildschirm und der Dienst dazu. Ob die Kamera dabei wirklich weiterläuft, prüft der Gerätetest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w690dp-h360dp-land-xxhdpi")
class AufnahmeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun ruhe(s: Long = 1) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(s))
    private fun alle(v: View): Sequence<View> = sequence { yield(v); if (v is ViewGroup) for (i in 0 until v.childCount) yieldAll(alle(v.getChildAt(i))) }

    @After fun raeumeAuf() = Aufnahmedienst.stelle(app, null)

    @Test fun `Wie groß eine Stunde wird`() {
        assertEquals(listOf(14, 8, 5), Aufnahmeart.entries.map { Math.round(it.gbJeStunde(hevc = true)).toInt() })
        assertEquals("so wie bisher", 27, Math.round(Aufnahmeart.VOLL.gbJeStunde(hevc = false)).toInt())
        assertEquals(6.9, Aufnahmeart.VOLL.stunden(96, hevc = true), 0.1)
        assertEquals(0.0, Aufnahmeart.VOLL.stunden(1, hevc = true), 0.0)
        for (a in Aufnahmeart.entries) for (h in listOf(true, false)) a.format(Size(1920, 1080), h).let { f ->
            assertEquals(if (h) "video/hevc" else "video/avc", f.getString(MediaFormat.KEY_MIME))
            assertEquals(a.bilder, f.getInteger(MediaFormat.KEY_FRAME_RATE))
            assertEquals(a != Aufnahmeart.VOLL, f.containsKey(MediaFormat.KEY_MAX_FPS_TO_ENCODER))
        }
    }

    private class Attrappe : MainActivity.Rekorder {
        var ende = CountDownLatch(1); var art: Aufnahmeart? = null
        override fun nimmAuf(kamera: String, korrektur: Double, art: Aufnahmeart) { this.art = art; ende.await() }
        override fun stand() = FpsTest.Stand(754, 3, 59.3, "normal", 80)
        override fun trenne() = Unit
        override fun stoppe() = ende.countDown()
    }

    @Test fun `Bei der Aufnahme wird es dunkel und danach darf der Bildschirm ausgehen`() {
        shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO)
        val c = Robolectric.buildActivity(MainActivity::class.java).setup().windowFocusChanged(true); val m = c.get(); val v = m.window.decorView
        val r = Attrappe(); m.rekorder = r
        fun warte(was: String, bis: () -> Boolean) { repeat(100) { if (!bis()) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() } }; assertTrue(was, bis()) }
        fun knopf(s: String) = alle(v).filterIsInstance<Button>().filter { it.isShown }.let { b -> b.firstOrNull { (it.contentDescription ?: it.text).startsWith(s) } ?: error("$s fehlt: ${b.map { it.contentDescription ?: it.text }.toList()}") }
        fun tippe(s: String) { knopf(s).performClick(); shadowOf(Looper.getMainLooper()).idle() }
        fun beruehre() { for (a in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) m.dispatchTouchEvent(MotionEvent.obtain(0, 0, a, v.width * 0.7f, v.height * 0.4f, 0)) }
        fun bleibtAn() = m.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        fun imDunkeln() = alle(m.dunkel.decke).filterIsInstance<TextView>().first().text.toString()

        tippe("Aufnehmen"); ruhe(100)
        assertFalse("ohne Aufnahme und ohne Uhr bleibt alles, wie es war", m.dunkel.an); assertTrue(bleibtAn()); assertNull(Aufnahmedienst.stand)
        tippe("60 klein"); tippe("Aufnahme starten")
        warte("Dienst") { Aufnahmedienst.stand == Aufnahmedienst.Stand.LAEUFT }
        assertEquals(Aufnahmedienst::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        assertEquals(Aufnahmeart.KLEIN, r.art)
        ruhe(15); beruehre(); m.onUserInteraction(); ruhe(15)
        assertFalse("erst 20 s nach dem letzten Tippen", m.dunkel.an); assertTrue(bleibtAn())
        ruhe(10)
        assertTrue(m.dunkel.an); assertFalse("jetzt darf er ausgehen", bleibtAn()); assertEquals(0f, m.window.attributes.screenBrightness)
        assertEquals("Aufnahme läuft · 12:34 · Teil 3\nTippen macht wieder hell", imDunkeln())
        // Aus und wieder an: erst hell, die Aufnahme läuft weiter
        c.pause().stop(); assertEquals(Aufnahmedienst.Stand.LAEUFT, Aufnahmedienst.stand)
        c.restart().resume().windowFocusChanged(true); assertFalse(m.dunkel.an); assertTrue(bleibtAn()); assertEquals(1, r.ende.count)
        // Nur dunkel, auf Wunsch: Dann geht auch die Lauter-Taste, und erst dann steht sie da
        fun taste() = alle(v).filterIsInstance<TextView>().any { it.isShown && it.text.toString() == "Lauter-Taste: neuer Teil" }
        assertFalse(taste()); alle(v).filterIsInstance<CheckBox>().single { it.isShown }.performClick(); assertTrue(taste()); ruhe(25)
        assertTrue(m.dunkel.an); assertTrue(bleibtAn())
        // Im Dunkeln zu Ende, etwa weil der Speicher voll ist: Nichts hält den Bildschirm mehr an
        r.stoppe(); warte("Ende") { Aufnahmedienst.stand == null }
        assertTrue(m.dunkel.an); assertFalse(bleibtAn()); assertEquals("Aufnahme beendet\nTippen macht wieder hell", imDunkeln())
        beruehre(); ruhe(60)
        assertFalse(m.dunkel.an); assertTrue(bleibtAn()); knopf("Aufnahme starten")
        // Die Wahl bleibt; wer die App schließt, beendet die Aufnahme
        r.ende = CountDownLatch(1); tippe("Aufnahme starten"); warte("Dienst") { Aufnahmedienst.stand != null }
        c.pause().stop().destroy()
        warte("Ende") { r.ende.count == 0L && Aufnahmedienst.stand == null }
        val neu = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        assertTrue(alle(neu.window.decorView).filterIsInstance<Button>().first { it.contentDescription?.startsWith("60 klein") == true }.isSelected)
        assertFalse(alle(neu.window.decorView).filterIsInstance<CheckBox>().first { it.text.startsWith("Bildschirm") }.isChecked)
        neu.finish()
    }

    @Test fun `Der Dienst hält die Kamera und den Prozessor wach`() {
        shadowOf(app).grantPermissions(android.Manifest.permission.CAMERA, android.Manifest.permission.RECORD_AUDIO)
        Aufnahmedienst.stelle(app, Aufnahmedienst.Stand.BEREIT)
        val c = Robolectric.buildService(Aufnahmedienst::class.java).create().startCommand(0, 1); val s = shadowOf(c.get())
        fun titel() = s.lastForegroundNotification.extras.getString(Notification.EXTRA_TITLE)
        assertEquals("Bereit zum Aufnehmen", titel())
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, c.get().foregroundServiceType)
        assertTrue("Garmin Connect soll sie nicht an die Uhr schicken", s.lastForegroundNotification.flags and Notification.FLAG_LOCAL_ONLY != 0)
        val wach = ShadowPowerManager.getLatestWakeLock()
        assertTrue(wach.isHeld)
        Aufnahmedienst.stelle(app, Aufnahmedienst.Stand.LAEUFT); ruhe(3 * 3600)
        assertTrue("Eine Aufnahme darf drei Stunden dauern", wach.isHeld && Aufnahmedienst.stand == Aufnahmedienst.Stand.LAEUFT)
        Aufnahmedienst.stelle(app, Aufnahmedienst.Stand.BEREIT); ruhe(2 * 3600 + 1)
        assertNull("vergessen: nach zwei Stunden ist Schluss", Aufnahmedienst.stand)
        assertFalse(wach.isHeld); assertTrue(s.isStoppedBySelf && s.isForegroundStopped)
    }
}
