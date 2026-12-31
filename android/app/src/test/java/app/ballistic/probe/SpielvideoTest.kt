package app.ballistic.probe

import android.content.Context
import android.net.Uri
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Welche Videos zu einem Spiel gehören und wann darin was war. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpielvideoTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val wien = ZoneId.of("Europe/Vienna")
    private fun ms(h: Int, m: Int, s: Int = 0) = LocalDateTime.of(2026, 12, 31, h, m, s).atZone(wien).toInstant().toEpochMilli()
    private fun teile(zeit: String, n: Int, letzter: Double = 300.0) = (1..n).map { Videodatei(Uri.parse("content://media/$zeit/$it"), "ballistic_20261231_${zeit}_%03d.mp4".format(it), null, if (it == n) letzter else 300.0) }

    @Test fun `findet alle Teile und die Aufnahmen nach einer Pause`() {
        val probe = teile("090000", 1, 60.0); val a = teile("101500", 6, 120.0); val b = teile("104500", 8); val abends = teile("180000", 3)
        val fremd = Videodatei(Uri.parse("content://media/x"), "20261231_102000.mp4", null, 50.0)
        val alle = (abends + b + fremd + probe + a).shuffled()
        val z = Aufnahme.zusammen(alle, a[2], wien)
        assertEquals("Der Reihe nach, ohne Probe und Abend", listOf(a, b).map { l -> l.map { it.name } }, z.map { x -> x.teile.map { it.name } })
        assertEquals(ms(10, 15), z[0].beginn); assertEquals(ms(10, 42), z[0].ende)
        assertEquals(listOf(abends.map { it.name }), Aufnahme.zusammen(alle, abends[0], wien).map { x -> x.teile.map { it.name } })
        assertTrue(Aufnahme.zusammen(alle, fremd, wien).isEmpty())
        assertEquals(listOf(3), Aufnahme.zusammen(a - a[2], a[0], wien)[0].fehlt)
        assertTrue("Neu installiert: Die App sieht ihre alten Videos nicht", Aufnahme.zusammen(emptyList(), a[0], wien).isEmpty())
    }

    @Test fun `aus Dateien ein Video, mit Uhrzeiten ueber die Pause hinweg`() {
        val ordner = File("../kern/src/test/resources/teile").canonicalFile
        fun datei(teil: Int, name: String) = Videodatei(Uri.fromFile(File(ordner, "teil_$teil.mp4")), name, null, 0.0)
        // Zwei Teile ab 10:15:00, dann Pause, eine neue Aufnahme ab 10:20:00
        val s = Spielvideo.aus(ctx, listOf(datei(0, "ballistic_20261231_101500_001.mp4"), datei(1, "ballistic_20261231_101500_002.mp4"), datei(2, "ballistic_20261231_102000_001.mp4")), wien)
        assertEquals("Spiel_20261231_101500.mp4", s.name)
        assertEquals(listOf(ms(10, 15), ms(10, 15, 1) + 564, ms(10, 20)), s.teile.map { it.beginn })
        assertEquals(1.0, s.stelle(ms(10, 15, 1))!!, 0.001)
        assertEquals("In der Pause: am Ende der Aufnahme davor", 2.064, s.stelle(ms(10, 18))!!, 0.001)
        assertEquals(2.064 + 0.3, s.stelle(ms(10, 20) + 300)!!, 0.001)
        assertEquals("Vor dem Video", -5.0, s.stelle(ms(10, 14, 55))!!, 0.001)
        val g = Spielvideo.lade(ctx, s.uri)!!
        assertEquals(s.teile.map { listOf(it.uri, it.name, it.beginn, it.ab, it.dauer) }, g.teile.map { listOf(it.uri, it.name, it.beginn, it.ab, it.dauer) })
        assertEquals(s.name, Videoquelle.name(ctx, s.uri))
        assertEquals("Noch einmal gewählt: dieselbe Auswertung", s.uri, Spielvideo.aus(ctx, listOf(datei(0, "a.mp4"), datei(1, "b.mp4"), datei(2, "c.mp4")), wien).uri)
        assertNull(Spielvideo.lade(ctx, Uri.parse("content://media/1")))
    }

    @Test fun `unbekannter Beginn`() {
        val ordner = File("../kern/src/test/resources/teile").canonicalFile
        val s = Spielvideo.aus(ctx, (0..1).map { Videodatei(Uri.fromFile(File(ordner, "teil_$it.mp4")), "Urlaub $it.mp4", null, 0.0) }, wien)
        assertEquals("Urlaub 0 und 1 weitere.mp4", s.name)
        assertNull(s.stelle(ms(10, 15)))
    }

    @Test fun `Dauer in Worten`() = assertEquals(listOf("1 min", "28 min", "1:08 Stunden", "2:00 Stunden"), listOf(20.0, 1680.0, 4080.0, 7200.0).map(Spielauswahl::lang))
}
