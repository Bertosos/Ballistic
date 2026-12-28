package app.ballistic.probe

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class VorspannTest {
    @Test fun `Tag der Aufnahme aus dem Dateinamen`() {
        fun tag(name: String) = Vorspann.ausName(name)?.toString()
        assertEquals("2026-12-27", tag("VN20261227_161513.mp4"))
        assertEquals("2026-12-22", tag("Komplettes Match 2026_12_22-00.11.19.445-00.20.52.593.mp4"))
        assertEquals("2026-12-22", tag("12-22-2026-Alle Punkte.mp4"))
        assertEquals("2026-12-22", tag("Halle 22.12.2026.mp4"))
        assertEquals("2026-06-05", tag("Sand 05.06.2026.mp4")) // mit Punkten steht der Tag vorn
        assertEquals("2026-05-05", tag("05-05-2026.mp4"))
        assertEquals(null, tag("05-06-2026.mp4")) // Mai oder Juni?
        assertEquals("2026-08-09", tag("ballistic_20260809_101112.mp4"))
        for (n in listOf("Halle.mp4", "20261340.mp4", "Match 120261227.mp4", "19991231.mp4", "Finale 2026 1080p60.mp4")) assertEquals(n, null, tag(n))
    }

    @Test fun `Tag der Aufnahme aus dem Video`() {
        val wien = ZoneId.of("Europe/Vienna")
        assertEquals(LocalDate.of(2026, 12, 22), Vorspann.ausVideo("20261222T171500.000Z", wien))
        assertEquals(LocalDate.of(2026, 7, 2), Vorspann.ausVideo("20260701T223000.000Z", wien)) // In Wien ist es schon nach Mitternacht
        assertEquals(null, Vorspann.ausVideo("19040101T000000.000Z", wien))
        assertEquals(null, Vorspann.ausVideo("", wien))
    }

    @Test fun `Was leer ist, fehlt`() {
        assertEquals("Anna gegen Ben · 22. Dezember 2026 · Wien", Vorspann("Anna", "Ben", "22. Dezember 2026", "Wien").zeile)
        assertEquals("Wien", Vorspann("", "", "", "Wien").zeile)
        assertEquals("Anna gegen Ben", Vorspann("Anna", "Ben", "", "").zeile)
    }
}
