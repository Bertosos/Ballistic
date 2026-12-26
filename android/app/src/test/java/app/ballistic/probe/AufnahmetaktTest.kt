package app.ballistic.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wie am S23: 120 Bilder je Sekunde in der Datei, aber nur zu jedem zweiten eine Meldung der Kamera. */
class AufnahmetaktTest {
    private val kamera = FpsTest.Stamps(); private val video = FpsTest.Stamps()
    private val takt = FpsTest.Aufnahmetakt(kamera, video)

    private fun nimmAuf(von: Double, bis: Double) {
        for (i in Math.round(von * 120) until Math.round(bis * 120)) { val t = i * 1_000_000_000L / 120; video.t += t; if (i % 2 == 0L) kamera.t += t }
    }

    @Test fun `zaehlt die Bilder der Datei`() {
        assertNull(takt.rate(0))
        nimmAuf(0.0, 10.0)
        assertEquals(120.0, takt.rate(0)!!, 0.5)
        val s = takt.bericht(1).replace(',', '.')
        assertTrue(s, s.startsWith("  [1 min] Video: 120.0 fps gemessen (1200 Bilder"))
    }

    @Test fun `bleibt nach dem Leeren stehen, aber nicht ewig`() {
        nimmAuf(0.0, 60.0)
        takt.leere(0)
        assertTrue(video.t.isEmpty() && kamera.t.isEmpty())
        assertEquals(120.0, takt.rate(100_000_000)!!, 0.5)
        assertNull(takt.rate(2_500_000_000)) // kommt nichts mehr, steht auch keine Zahl mehr da
        nimmAuf(60.0, 60.5)
        assertEquals(120.0, takt.rate(2_600_000_000)!!, 0.5)
    }
}
