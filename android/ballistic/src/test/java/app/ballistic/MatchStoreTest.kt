package app.ballistic

import app.ballistic.core.Match
import app.ballistic.core.MatchConfig
import app.ballistic.core.PointEnd
import app.ballistic.ui.MatchFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MatchStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `speichern laden loeschen`() {
        val store = MatchStore(folder.root)
        val match = Match(MatchConfig(player1 = "Anna")).point(0, PointEnd.ACE, atMs = 5_000).fault(atMs = 6_000)
        store.save(MatchEntry("a", 1_000, match))
        store.save(MatchEntry("b", 2_000, Match()))

        val loaded = store.load()
        assertEquals(listOf("b", "a"), loaded.entries.map { it.id })
        val a = loaded.entries.last()
        assertEquals(match.scoreText(), a.match.scoreText())
        assertEquals(2, a.match.serveNumber)
        assertEquals(6_000, a.lastInputMs)

        store.delete("b")
        assertEquals(listOf("a"), store.load().entries.map { it.id })
    }

    @Test
    fun `kaputte Datei wird gemeldet und bleibt liegen`() {
        val broken = folder.newFile("x.json").apply { writeText("{ kein Match") }
        val loaded = MatchStore(folder.root).load()
        assertTrue(loaded.entries.isEmpty())
        assertEquals(1, loaded.unreadable)
        assertTrue(broken.exists())
    }

    @Test
    fun `Format wird aus den Regeln wiedererkannt`() {
        for (format in MatchFormat.entries) {
            assertEquals(format, MatchFormat.of(format.rules.copy(noAd = true, player1 = "Anna", firstServer = 1)))
        }
    }
}
