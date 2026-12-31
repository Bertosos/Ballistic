package app.ballistic.probe.uhr

import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktende
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Seite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Punkte der Uhr auf Punkte im Video legen: an kleinen Beispielen und an nachgespielten Matches ([Nachspiel]) mit bekannter Wahrheit. */
class AbgleichTest {
    private class Zahl {
        var n = 0; var richtig = 0; var falschSicher = 0; var offen = 0
        fun dazu(ok: Boolean, sicher: Boolean) { n++; if (ok) richtig++ else if (sicher) falschSicher++; if (!sicher) offen++ }
        override fun toString() = "%5d Punkte: richtig %.2f %%, falsch ohne Hinweis %.2f %%, zum Ansehen %.1f %%".format(n, 100.0 * richtig / n, 100.0 * falschSicher / n, 100.0 * offen / n)
    }

    /** Mindestens so viele richtig und höchstens so viele falsch ohne „?“ [%], gemessen und etwas abgerundet. */
    private fun pruefe(name: String, f: Nachspiel.Fehler, richtig: Double, falsch: Double) {
        val alle = Zahl(); val vergessene = Zahl(); var alarm = 0; var erkannt = 0; var fehlt = 0; var ergaenzt = 0; var anfang = 0; var laeufe = 0
        for (match in Nachspiel.MATCHES.keys) for (saat in 1L..8) {
            val s = Nachspiel.von(match, saat, f)
            laeufe++
            val a = Abgleich.rechne(s.eingaben, s.video, Nachspiel.UHR, s.dauer) ?: error("$name, $match/$saat: kein Ergebnis")
            if (a.ichVornAmAnfang == s.punkte[0].ichVorn && a.anfang.punkte == listOf(0, 0)) anfang++
            val beim = a.paare.associateBy { it.video }
            for ((j, w) in s.wahr.withIndex()) {
                val p = beim[j]
                if (w == null) { alarm++; if (p == null) erkannt++; continue }
                val ok = p?.gewinner == w.gewinner
                alle.dazu(ok, p?.sicher ?: false)
                if (w.vergessen != null) vergessene.dazu(ok, p?.sicher ?: false)
            }
            val gesehen = s.wahr.filterNotNull().toSet()
            val verpasst = s.punkte.filter { it !in gesehen }
            fehlt += verpasst.size
            ergaenzt += verpasst.count { w -> a.nurUhr.any { it.t != null && it.t!! > w.t - 25 && it.t!! < w.ende + 25 && it.gewinner == w.gewinner } }
        }
        println("MESS $name: $alle, Fehlalarme erkannt $erkannt von $alarm, Übersehene ergänzt $ergaenzt von $fehlt\nMESS    davon vergessen: $vergessene")
        assertTrue("$name: Anfang nur $anfang von $laeufe", anfang >= laeufe - 1)
        assertTrue("$name: $alle", 100.0 * alle.richtig / alle.n >= richtig)
        assertTrue("$name: $alle", 100.0 * alle.falschSicher / alle.n <= falsch)
    }

    @Test fun `nichts vergessen`() = pruefe("nichts vergessen", Nachspiel.Fehler(vergisst = 0.0, vertippt = 0.0), 99.3, 0.1)
    @Test fun `alles gemischt`() = pruefe("alles gemischt", Nachspiel.Fehler(), 97.5, 1.2)
    @Test fun `der Reihe nach nachgetragen`() = pruefe("der Reihe nach", Nachspiel.Fehler(art = Nachspiel.Nachtrag.GLEICH_DER_REIHE_NACH), 98.0, 0.6)
    @Test fun `neuerer Punkt zuerst`() = pruefe("neuer zuerst", Nachspiel.Fehler(art = Nachspiel.Nachtrag.GLEICH_NEUER_ZUERST), 94.5, 1.2)
    @Test fun `erst Punkte danach`() = pruefe("später", Nachspiel.Fehler(art = Nachspiel.Nachtrag.SPAETER), 94.5, 1.2)
    @Test fun `zurueck und neu`() = pruefe("zurück und neu", Nachspiel.Fehler(art = Nachspiel.Nachtrag.ZURUECK_UND_NEU), 96.5, 1.0)
    @Test fun `nie nachgetragen`() = pruefe("nie", Nachspiel.Fehler(art = Nachspiel.Nachtrag.NIE), 93.0, 2.0)

    /** Ein Match von Hand: Alle 30 s ein Punkt von 6 s, ich schlage im ersten Spiel von vorn auf. x: Punkt für mich, o: Gegner. */
    private fun video(punkte: String) = punkte.mapIndexed { i, c ->
        Punktvorschlag(listOf(30.0 * i + 30), Seite.VORN, if (i % 2 == 0) Haelfte.EINSTAND else Haelfte.VORTEIL, Punktende(if (c == 'x') 0.9 else 0.1, 30.0 * i + 36, "Ball", 3))
    }
    private fun match(vararg e: Pair<Double, Art>) = (listOf(10.0 to Art.START_ICH) + e).mapIndexed { i, (t, a) -> Eingabe(i + 1, a.nr, 1_000_000L + t.toLong(), 1000 * (1_000_000L + t.toLong()) + 900) }
    private fun rechne(e: List<Eingabe>, v: List<Punktvorschlag>) = Abgleich.rechne(e, v, 1_000_000.0, 30.0 * v.size + 60).also { assertNotNull(it) }!!
    private fun Abgleich.text(v: List<Punktvorschlag>) = v.indices.joinToString("") { j -> paare.firstOrNull { it.video == j }?.let { p -> if (p.gewinner == Seite.VORN) "x" else "o" } ?: "-" }

    @Test fun `zwei auf einmal nachgetragen, der aeltere zuerst`() {
        val v = video("xoxx")
        val a = rechne(match(40.0 to Art.PUNKT_ICH, 99.0 to Art.PUNKT_GEGNER, 100.0 to Art.PUNKT_ICH, 130.0 to Art.PUNKT_ICH), v)
        assertEquals("xoxx", a.text(v))
        assertEquals("Nur der Punkt, nach dem schon weitergespielt wurde", listOf(1), a.paare.filter { it.nachgetragen }.map { it.video })
        assertTrue(a.nurVideo.isEmpty() && a.nurUhr.isEmpty())
    }

    @Test fun `zurueck und mit dem vergessenen neu eingegeben`() {
        val v = video("xoxx")
        // Der zweite fehlte; nach dem dritten gemerkt: zurück, dann beide
        val e = match(40.0 to Art.PUNKT_ICH, 99.0 to Art.PUNKT_ICH, 102.0 to Art.ZURUECK, 103.0 to Art.PUNKT_GEGNER, 104.0 to Art.PUNKT_ICH, 130.0 to Art.PUNKT_ICH)
        assertEquals("xoxx", rechne(e, v).text(v))
        assertEquals("Was schon da war, behält seine Zeit", listOf(40, 103, 99, 130), Uhrpunkt.aus(e).map { it.zeit.toInt() - 1_000_000 })
    }

    @Test fun `vertippt und verbessert`() =
        assertEquals(listOf(true to 40, false to 70), Uhrpunkt.aus(match(40.0 to Art.PUNKT_ICH, 70.0 to Art.PUNKT_ICH, 72.0 to Art.ZURUECK, 73.0 to Art.PUNKT_GEGNER)).map { it.ich to it.zeit.toInt() - 1_000_000 })

    @Test fun `vertippt und erst nach dem naechsten Punkt gemerkt`() {
        val e = match(40.0 to Art.PUNKT_GEGNER, 71.0 to Art.ZURUECK, 72.0 to Art.PUNKT_ICH, 73.0 to Art.PUNKT_GEGNER)
        assertEquals("Der falsche Druck ist nicht der Punkt danach", listOf(true to 40, false to 73), Uhrpunkt.aus(e).map { it.ich to it.zeit.toInt() - 1_000_000 })
    }

    @Test fun `Doppelfehler und zweiter Aufschlag`() {
        val u = Uhrpunkt.aus(match(35.0 to Art.FEHLER, 40.0 to Art.PUNKT_ICH, 65.0 to Art.FEHLER, 70.0 to Art.FEHLER, 100.0 to Art.PUNKT_ICH))
        assertEquals(listOf(true, true, false), u.map { it.zweiter })
        assertEquals(listOf(false, true, false), u.map { it.doppelfehler })
        assertEquals(listOf(true, false, true), u.map { it.ich })
    }

    @Test fun `wiederholter erster Aufschlag, Fehler zurueckgenommen`() {
        fun versuche(vararg t: Pair<Double, Art>) = Uhrpunkt.aus(match(*t)).map { it.versuch }
        assertEquals(listOf(null, false, null), versuche(40.0 to Art.PUNKT_ICH, 65.0 to Art.FEHLER, 66.0 to Art.ZURUECK, 75.0 to Art.PUNKT_ICH, 100.0 to Art.PUNKT_GEGNER))
        assertEquals("Erst nach dem Ballwechsel zurück: Das sagt nichts über den Aufschlag", listOf(null), versuche(35.0 to Art.FEHLER, 60.0 to Art.ZURUECK, 61.0 to Art.PUNKT_ICH))
        assertEquals("Danach doch ein Fehler", listOf(true), versuche(35.0 to Art.FEHLER, 36.0 to Art.ZURUECK, 45.0 to Art.FEHLER, 60.0 to Art.PUNKT_ICH))
        assertEquals("Punkt zurück und neu", listOf(null), versuche(40.0 to Art.PUNKT_ICH, 41.0 to Art.ZURUECK, 42.0 to Art.PUNKT_GEGNER))
        assertEquals("Doppelfehler zurück: Es bleibt der 2.", listOf(true), versuche(35.0 to Art.FEHLER, 45.0 to Art.FEHLER, 46.0 to Art.ZURUECK, 60.0 to Art.PUNKT_ICH))
        assertEquals("Bis vor den Punkt davor", listOf(null, null), versuche(40.0 to Art.PUNKT_ICH, 65.0 to Art.FEHLER, 66.0 to Art.ZURUECK, 67.0 to Art.ZURUECK, 68.0 to Art.PUNKT_GEGNER, 100.0 to Art.PUNKT_ICH))
    }

    @Test fun `im Video uebersehen`() {
        val ganz = video("xoxxo")
        val v = ganz.filterIndexed { i, _ -> i != 2 }
        val a = rechne(match(40.0 to Art.PUNKT_ICH, 70.0 to Art.PUNKT_GEGNER, 100.0 to Art.PUNKT_ICH, 130.0 to Art.PUNKT_ICH, 160.0 to Art.PUNKT_GEGNER), v)
        assertEquals("xoxo", a.text(v))
        val u = a.nurUhr.single()
        assertEquals(Seite.VORN, u.gewinner); assertEquals(Haelfte.EINSTAND, u.haelfte); assertEquals(Seite.VORN, u.seite)
        assertTrue("${u.t}", u.t!! in 80.0..100.0)
    }

    @Test fun `anderes Match und leere Listen`() {
        val v = video("xoxx")
        val e = match(40.0 to Art.PUNKT_ICH)
        assertEquals(null, Abgleich.rechne(e, v, 990_000.0, 180.0))
        assertEquals(null, Abgleich.rechne(e, emptyList(), 1_000_000.0, 180.0))
        assertEquals(null, Abgleich.rechne(match(), v, 1_000_000.0, 180.0))
    }
}
