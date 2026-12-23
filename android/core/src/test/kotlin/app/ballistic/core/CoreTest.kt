package app.ballistic.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val NAMES = MatchConfig(player1 = "Anna", player2 = "Ben")

private fun Match.wonBy(player: Int, points: Int) = (1..points).fold(this) { m, _ -> m.point(player) }

/** Spiele abwechselnd durchbringen, bis der Satzstand erreicht ist. */
private fun Match.games(vararg winners: Int) = winners.fold(this) { m, w -> m.wonBy(w, 4) }

class CourtTest {
    @Test
    fun `Aufschlagfelder liegen diagonal`() {
        val farDeuce = Court.serviceBox(Side.FAR, CourtHalf.DEUCE)
        assertTrue(farDeuce.xMax == 0.0 && farDeuce.yMin == 0.0)
        val nearDeuce = Court.serviceBox(Side.NEAR, CourtHalf.DEUCE)
        assertTrue(nearDeuce.xMin == 0.0 && nearDeuce.yMax == 0.0)
    }

    @Test
    fun `Linie gehoert zum Feld`() {
        val box = Court.serviceBox(Side.FAR, CourtHalf.DEUCE)
        assertTrue(Court.callBall(-1.0, 6.40, box).isIn)
        val out = Court.callBall(-1.0, 6.45, box)
        assertFalse(out.isIn)
        assertEquals(-0.05, out.distanceM, 1e-9)
        assertTrue(Court.callBall(0.0, -11.885, Court.halfCourt(Side.NEAR)).isIn)
    }

    @Test
    fun `Aufschlagzonen`() {
        assertEquals(ServeZone.T, Court.serveZone(0.3))
        assertEquals(ServeZone.BODY, Court.serveZone(-2.0))
        assertEquals(ServeZone.WIDE, Court.serveZone(4.0))
    }
}

class MatchTest {
    @Test
    fun `Art des letzten Punkts nachtragen aendert den Stand nicht`() {
        val m = Match(NAMES).fault().point(0, atMs = 42)
        assertTrue(PointEnd.ACE in m.annotationOptions)
        val ace = m.annotateLastPoint(PointEnd.ACE)
        assertEquals(m.scoreText(), ace.scoreText())
        assertEquals(PointEnd.ACE, ace.points.last().end)
        assertEquals(2, ace.points.last().serveNumber)
        assertEquals(42, ace.points.last().atMs)
        assertEquals(m.actions.size, ace.actions.size)
    }

    @Test
    fun `Rueckschlaeger kann kein Ass schlagen`() {
        val m = Match(NAMES).point(1)
        assertFalse(PointEnd.ACE in m.annotationOptions)
        assertFailsWith<IllegalArgumentException> { m.annotateLastPoint(PointEnd.ACE) }
    }

    @Test
    fun `nach Aufschlagfehlern gibt es nichts nachzutragen`() {
        assertTrue(Match(NAMES).annotationOptions.isEmpty())
        assertTrue(Match(NAMES).point(0).fault().annotationOptions.isEmpty())
        assertTrue(Match(NAMES).fault().fault().annotationOptions.isEmpty())
    }

    @Test
    fun `Anzeigetafel zeigt AD nur beim Fuehrenden`() {
        val deuce = Match(NAMES).wonBy(0, 3).wonBy(1, 3)
        assertEquals("40" to "40", deuce.pointLabel(0) to deuce.pointLabel(1))
        val ad = deuce.point(1)
        assertEquals("40" to "AD", ad.pointLabel(0) to ad.pointLabel(1))
        val back = ad.point(0)
        assertEquals("40" to "40", back.pointLabel(0) to back.pointLabel(1))
    }

    @Test
    fun `Satzergebnis mit Tiebreakpunkten`() {
        val sixAll = Match(NAMES).games(0, 1, 0, 1, 0, 1, 0, 1, 0, 1, 0, 1)
        assertTrue(sixAll.inTiebreak)
        val set = sixAll.wonBy(1, 4).wonBy(0, 7)
        assertEquals(SetResult(Score(7, 6), Score(7, 4), false), set.setResults.single())
        assertEquals("7:6 (4) 0:0, 0:0", set.resultText())
    }

    @Test
    fun `Match-Tiebreak steht mit seinen Punkten im Ergebnis`() {
        val m = Match(NAMES.copy(finalSet = FinalSetMode.MATCH_TIEBREAK))
            .games(0, 0, 0, 0, 0, 0).games(1, 1, 1, 1, 1, 1).wonBy(1, 3).wonBy(0, 10)
        assertEquals(0, m.winner)
        assertEquals("6:0 0:6 10:3", m.resultText())
        assertFailsWith<IllegalStateException> { m.point(0) }
        assertFalse(assertNotNull(m.undo()).isOver)
    }

    @Test
    fun `Punktevorsprung`() {
        assertEquals(listOf(0, 1, 0, -1), Match(NAMES).point(0).point(1).point(1).pointLead())
    }
}

class StatsTest {
    @Test
    fun `Gruppen ohne Daten entfallen`() {
        val plain = MatchStats.of(Match(NAMES).point(0)).groups()
        assertEquals(listOf("Aufschlag", "Return", "Punkte"), plain.map { it.title })
        assertFalse(plain.first().rows.any { it.label == "Breakbälle abgewehrt" })

        val rich = Match(NAMES).point(1, PointEnd.WINNER, shots = listOf(Shot(0, Stroke.SERVE, speedKmh = 160.0), Shot(1)))
        assertEquals(
            listOf("Aufschlag", "Return", "Punkte", "Winner und Fehler", "Ballwechsel", "Tempo"),
            MatchStats.of(rich).groups().map { it.title },
        )
    }

    @Test
    fun `bei Fehlern ist weniger besser`() {
        val m = Match(NAMES).point(0, PointEnd.ACE).fault().fault()
        val rows = MatchStats.of(m).groups().first().rows.associateBy { it.label }
        assertEquals(true to false, rows.getValue("Asse").let { it.isBetter(0) to it.isBetter(1) })
        assertEquals(false to true, rows.getValue("Doppelfehler").let { it.isBetter(0) to it.isBetter(1) })
    }

    @Test
    fun `Text zum Teilen`() {
        val text = Match(NAMES).point(0, PointEnd.ACE).fault().fault().shareText()
        assertTrue(text.startsWith("Anna – Ben\n0:0, 15:15\n"), text)
        assertTrue("Asse: 1 – 0" in text, text)
        assertTrue("1. Aufschlag im Feld: 50 % (1/2) – –" in text, text)
    }
}

class AnnouncerTest {
    private fun say(m: Match, input: (Match) -> Match) = Announcer.afterInput(m, input(m))

    @Test
    fun `Stand des Aufschlaegers zuerst`() {
        val m = Match(NAMES.copy(firstServer = 1))
        assertEquals("Null 15.", say(m) { it.point(0) })
        assertEquals("15 beide.", say(m.point(0)) { it.point(1) })
        assertEquals("30 15.", say(m.point(0).point(1)) { it.point(1) })
    }

    @Test
    fun `Einstand Vorteil Spiel`() {
        val m = Match(NAMES).wonBy(0, 3).wonBy(1, 2)
        assertEquals("Einstand.", say(m) { it.point(1) })
        assertEquals("Vorteil Ben.", say(m.point(1)) { it.point(1) })
        assertEquals("Spiel Anna. Anna führt 1 zu 0. Seitenwechsel.", say(m) { it.point(0) })
    }

    @Test
    fun `Aufschlagfehler`() {
        val m = Match(NAMES)
        assertEquals("Fehler. Zweiter Aufschlag.", say(m) { it.fault() })
        assertEquals("Doppelfehler. Null 15.", say(m.fault()) { it.fault() })
        assertEquals("Zurückgenommen. Null beide. Zweiter Aufschlag.", Announcer.afterUndo(m.fault()))
    }

    @Test
    fun `Tiebreak Satz und Sieg`() {
        val m = Match(NAMES.copy(finalSet = FinalSetMode.MATCH_TIEBREAK))
        val almost = m.games(0, 0, 0, 0, 0).wonBy(0, 3)
        assertEquals("Spiel und Satz Anna, 6 zu 0.", say(almost) { it.point(0) })
        val almost2 = almost.point(0).games(1, 1, 1, 1, 1).wonBy(1, 3)
        assertEquals("Spiel und Satz Ben, 6 zu 0. Match-Tiebreak.", say(almost2) { it.point(1) })
        val tb = almost2.point(1).wonBy(1, 2)
        assertEquals("2 zu 1 für Ben.", say(tb) { it.point(0) })
        assertEquals("Spiel, Satz und Sieg Ben. 0 zu 6, 6 zu 0, 10 zu 0.", say(tb.wonBy(1, 7)) { it.point(1) })
    }
}

class ClickDecoderTest {
    private fun ClickDecoder.click(t: Long) { onDown(t); onUp(t + 60) }
    private fun ClickDecoder.fire(): RemoteCommand? = deadline?.let { onDeadline(it) }

    @Test
    fun `ein bis drei Klicks`() {
        val d = ClickDecoder()
        d.click(0)
        assertNull(d.onDeadline(300)) // noch innerhalb der Wartezeit
        assertEquals(RemoteCommand.POINT_PLAYER1, d.fire())
        d.click(2_000); d.click(2_250)
        assertEquals(RemoteCommand.POINT_PLAYER2, d.fire())
        d.click(4_000); d.click(4_250); d.click(4_500)
        assertEquals(RemoteCommand.FAULT, d.fire())
        d.click(6_000); d.click(6_250); d.click(6_500); d.click(6_750)
        assertNull(d.fire()) // vertippt: lieber nichts zählen
        assertNull(d.deadline)
    }

    @Test
    fun `langer Druck nimmt zurueck und zaehlt nicht als Klick`() {
        val d = ClickDecoder()
        d.onDown(0)
        assertEquals(RemoteCommand.UNDO, d.onDeadline(700))
        d.onUp(900)
        assertNull(d.deadline)
    }

    @Test
    fun `Ausloeser mit zwei Tasten je Druck ist ein Klick`() {
        val d = ClickDecoder()
        d.onDown(0); d.onDown(5); d.onUp(60); d.onUp(65) // verschachtelt
        assertEquals(RemoteCommand.POINT_PLAYER1, d.fire())
        d.onDown(2_000); d.onUp(2_050); d.onDown(2_060); d.onUp(2_110) // nacheinander
        assertEquals(RemoteCommand.POINT_PLAYER1, d.fire())
    }
}
