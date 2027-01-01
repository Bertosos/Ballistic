package app.ballistic.probe.uhr

import app.ballistic.core.Match
import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Angabe
import app.ballistic.kern.Punktetafel
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Seite
import app.ballistic.kern.Uhrteil
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Was von der Uhr in die Punkteliste kommt, an nachgespielten Matches ([Nachspiel]), und wie es wieder verschwindet. */
class UhrangabenTest {
    private val beginn = listOf((Nachspiel.UHR * 1000).toLong() + 800)
    private fun suche(s: Nachspiel, angaben: List<Angabe> = emptyList()) = Uhrangaben.suche(listOf(s.eingaben), beginn, s.video, angaben, s.dauer) ?: error("passt nicht")
    private fun Punktzeile.von(s: Nachspiel) = s.video.indexOfFirst { it.t in punkt.aufschlaege }.let { if (it < 0) null else s.wahr[it] }

    @Test fun `Spielstand und Spieler stimmen danach`() {
        var n = 0; var gewinner = 0; var spieler = 0; var falsch = 0; var fragen = 0; var vorher = 0; var stand = 0; var laeufe = 0
        for (match in Nachspiel.MATCHES.keys) for (saat in 1L..8) {
            val s = Nachspiel.von(match, saat, Nachspiel.Fehler(vergisst = 0.02, vertippt = 0.03, art = Nachspiel.Nachtrag.GLEICH_DER_REIHE_NACH))
            val u = suche(s)
            val z = Punktetafel.zeilen(s.video, u.auf(emptyList()), u.abgleich.anfang)
            laeufe++
            for (x in z) {
                val w = x.von(s) ?: continue
                n++
                if (x.gewertet?.gewinner == w.gewinner) gewinner++ else if (x.sicher) falsch++
                if ((x.werVorn == 0) == (w.ichVorn == s.punkte[0].ichVorn)) spieler++
            }
            fragen += z.count { !it.sicher }
            vorher += Punktetafel.zeilen(s.video, emptyList()).count { !it.sicher }
            // Der Stand am Ende, wie ihn die Uhr zeigt
            val m = Uhrpost.staende(s.eingaben).last()!!
            val t = Punktetafel.tafel(z, u.abgleich.anfang.spiele, null).last()
            val uhr = (m.sets.map { listOf(it.p1, it.p2) } + if (m.isOver) emptyList() else listOf(listOf(m.currentGames.p1, m.currentGames.p2))).map { if (u.abgleich.ichVornAmAnfang) it else it.reversed() }
            val liste = (t.saetze + listOf(t.spiele)).filterIndexed { i, x -> i < t.saetze.size || !m.isOver || x != listOf(0, 0) }
            if (liste == uhr) stand++
        }
        println("MESS Liste: $n Punkte, Gewinner richtig %.2f %%, falsch ohne ? %.2f %%, Spieler richtig %.2f %%, Fragezeichen je Match %.1f statt %.1f, Endstand wie an der Uhr $stand von $laeufe".format(100.0 * gewinner / n, 100.0 * falsch / n, 100.0 * spieler / n, 1.0 * fragen / laeufe, 1.0 * vorher / laeufe))
        assertTrue(gewinner >= 0.985 * n); assertTrue(spieler >= 0.97 * n); assertTrue(falsch <= 0.006 * n); assertTrue(fragen * 4 < vorher)
        assertTrue("$stand von $laeufe", stand >= 0.75 * laeufe)
    }

    @Test fun `ein Teil mitten im Match beginnt mit dem Stand von der Uhr`() {
        var richtig = 0; var laeufe = 0
        for (match in Nachspiel.MATCHES.keys) for (saat in 1L..4) for (ab in listOf(20, 47)) {
            val s = Nachspiel.von(match, saat, Nachspiel.Fehler(vergisst = 0.0, vertippt = 0.0))
            val los = s.punkte[ab].t - 8; val bis = s.punkte.getOrNull(ab + 25)?.t?.minus(5) ?: s.dauer
            val j = s.video.indices.filter { s.video[it].t > los && s.video[it].ende.t < bis }
            val v = j.map { s.video[it].run { Punktvorschlag(aufschlaege.map { t -> t - los }, seite, haelfte, app.ballistic.kern.Punktende(ende.vorn, ende.t - los, ende.grund, ende.schlaege)) } }
            val u = Uhrangaben.suche(listOf(s.eingaben), beginn.map { it + (1000 * los).toLong() }, v, emptyList(), bis - los) ?: error("$match/$saat ab $ab passt nicht")
            val davor = s.punkte.take(ab).fold(Uhrpost.staende(s.eingaben.take(1)).single()!!) { m: Match, p -> m.point(if (p.ich) 0 else 1) }
            laeufe++
            val soll = listOf(davor.currentGames.p1, davor.currentGames.p2).let { if (s.punkte[ab].ichVorn) it else it.reversed() }
            if (u.abgleich.anfang.spiele == soll && u.abgleich.ichVornAmAnfang == s.punkte[ab].ichVorn) richtig++
        }
        println("MESS Teil mitten im Match: Anfang richtig $richtig von $laeufe")
        assertTrue("$richtig von $laeufe", richtig >= 0.9 * laeufe)
    }

    @Test fun `Netzroller an der Uhr nichts gedrueckt`() {
        for ((knopf, mindestens) in listOf(1.0 to 96.5, 0.95 to 95.5, 0.9 to 94.5, 0.6 to 93.0)) {
            var n = 0; var richtig = 0; var vorher = 0; var netz = 0; var netzRichtig = 0; var drei = 0; var dreiRichtig = 0; var geglaubt = 0; var laeufe = 0
            for (match in Nachspiel.MATCHES.keys) for (saat in 1L..12) {
                val s = Nachspiel.von(match, saat, Nachspiel.Fehler(vergisst = 0.02, vertippt = 0.03, art = Nachspiel.Nachtrag.GLEICH_DER_REIHE_NACH, knopf = knopf, netz = 0.05))
                val u = suche(s); laeufe++
                if (u.glaubtFehlern) geglaubt++
                val nurFehler = Punktetafel.zeilen(s.video, u.auf(emptyList()).map { a -> a.copy(zweiter = a.zweiter.takeIf { it == true }) }, u.abgleich.anfang).associateBy { it.punkt.t }
                for (x in Punktetafel.zeilen(s.video, u.auf(emptyList()), u.abgleich.anfang)) {
                    val w = x.von(s) ?: continue
                    val soll = w.zweiter != null
                    n++
                    if (x.zweiter == soll) richtig++
                    if (nurFehler[x.punkt.t]?.zweiter == soll) vorher++
                    if (w.netz != null && !soll) { netz++; if (x.zweiter == false) netzRichtig++ }
                    if (x.punkt.aufschlaege.size == 3) { drei++; if (x.zweiter == soll) dreiRichtig++ }
                }
            }
            println("MESS Netzroller, Fehler zu %.0f %% gedrückt: 1. oder 2. richtig %.1f %% statt %.1f %%, Netzroller $netzRichtig von $netz, drei Aufschläge $dreiRichtig von $drei, der Uhr geglaubt $geglaubt von $laeufe".format(100 * knopf, 100.0 * richtig / n, 100.0 * vorher / n))
            assertTrue("Netz, zu lang, dann der 2.: $dreiRichtig von $drei", drei > 20 && dreiRichtig >= 0.99 * drei)
            assertTrue(100.0 * richtig / n >= mindestens); assertTrue("Schlechter als ohne", richtig >= vorher - 0.003 * n)
        }
    }

    @Test fun `Highlight gibt dem richtigen Punkt den Stern`() {
        var n = 0; var richtig = 0; var daneben = 0
        for (match in Nachspiel.MATCHES.keys) for (saat in 1L..8) {
            val s = Nachspiel.von(match, saat); val r = java.util.Random(saat)
            val nach = (2 until s.punkte.size step 7).associateWith { 3.5 + 12 * r.nextDouble() }
            val ohne = suche(s)
            val u = Uhrangaben.suche(listOf(s.mitHighlights(nach)), beginn, s.video, emptyList(), s.dauer)!!
            assertEquals("Der Abgleich bleibt derselbe", ohne.abgleich.paare.map { listOf(it.video, it.uhr, it.gewinner, it.zweiter) }, u.abgleich.paare.map { listOf(it.video, it.uhr, it.gewinner, it.zweiter) })
            val sterne = Punktetafel.zeilen(s.video, u.auf(emptyList()), u.abgleich.anfang).filter { it.favorit }
            val soll = nach.keys.map { s.punkte[it] }
            fun Punktzeile.ist(p: Nachspiel.Punkt) = if (eigen) punkt.t in p.t - 5..p.ende + 1 else von(s) == p
            n += soll.size; richtig += soll.count { p -> sterne.any { it.ist(p) } }; daneben += sterne.count { z -> soll.none { z.ist(it) } }
        }
        println("MESS Highlights: $richtig von $n beim richtigen Punkt, $daneben woanders")
        assertTrue("$richtig von $n, $daneben", richtig >= 0.95 * n && daneben <= 0.05 * n)
    }

    private val s = Nachspiel.von("halle_21min", 3)

    @Test fun `Highlight laesst sich wieder entfernen und nimmt dem Nutzer keinen Stern`() {
        val k = suche(s).abgleich.paare.map { it.video }.filter { s.wahr[it] != null }.let { listOf(it[4], it[9]) }
        val e = s.mitHighlights(k.associate { s.punkte.indexOf(s.wahr[it]) to 5.0 })
        val seins = s.video[k[1]].run { Angabe(t, seite, haelfte, favorit = true) }
        val u = Uhrangaben.suche(listOf(e), beginn, s.video, listOf(seins), s.dauer)!!
        assertEquals(k.map { s.video[it].t }.toSet(), u.highlights)
        val neu = u.auf(listOf(seins))
        assertEquals(listOf(true, false), k.map { j -> neu.single { it.t == s.video[j].t }.run { assertTrue(favorit); uhr!!.stern } })
        assertEquals(listOf(seins), Uhrangaben.ohne(neu))
        // Nur der erste Teil wurde gefilmt: Ein Highlight von später gehört zu keinem Punkt darin
        val bis = s.video[k[0]].t - 5
        assertEquals(emptySet<Double>(), Uhrangaben.suche(listOf(e), beginn, s.video.filter { it.ende.t < bis }, emptyList(), bis - 20)?.highlights ?: emptySet<Double>())
    }

    @Test fun `Pause zwischen zwei Aufnahmen`() {
        // Nach dem 40. Punkt wurde das Video 7 min lang angehalten: Die Uhr lief weiter, im gemeinsamen Video fehlt die Zeit
        val naht = (s.punkte[39].ende + s.punkte[40].t) / 2; val pause = 420
        val spaeter = s.eingaben.map { e -> if (e.zeit - Nachspiel.UHR > naht) e.copy(zeit = e.zeit + pause, angekommen = e.angekommen + 1000 * pause) else e }
        val los = beginn[0]
        fun stelle(ms: Long): Double { val t = (ms - los) / 1000.0; return if (t < naht) t else if (t < naht + pause) naht else t - pause }
        val eng = Uhrangaben.ohnePausen(spaeter, ::stelle, los)
        assertEquals(s.eingaben.map { it.nr }, eng.map { it.nr })
        assertTrue(eng.zip(s.eingaben).all { (a, b) -> kotlin.math.abs(a.zeit - b.zeit) <= 1 })
        val soll = suche(s).abgleich; val ist = Uhrangaben.suche(listOf(eng), beginn, s.video, emptyList(), s.dauer)!!.abgleich
        assertEquals(soll.paare.map { it.video to it.gewinner }, ist.paare.map { it.video to it.gewinner })
        assertTrue("Ohne das passt die zweite Hälfte nicht", (Uhrangaben.suche(listOf(spaeter), beginn, s.video, emptyList(), s.dauer)?.abgleich?.paare?.count { it.sicher } ?: 0) < 0.8 * soll.paare.size)
        assertEquals("Beginn unbekannt", spaeter, Uhrangaben.ohnePausen(spaeter, ::stelle, null))
        // Für den Nutzer gilt die Uhrzeit, wie er sie erlebt hat, also mit der Pause
        val g = Uhrangaben.gezaehlt(spaeter, eng, los / 1000.0, s.dauer)!!
        assertEquals(listOf(Uhrpunkt.aus(s.eingaben).size.toLong(), spaeter[1].zeit), listOf(g.punkte.toLong(), g.von))
        assertTrue("${g.bis}", g.bis > s.eingaben.last().zeit + pause - 60)
    }

    @Test fun `Gezaehlt wird nur, was in die Zeit des Videos faellt`() {
        val e = listOf(1, 2, 3, 2, 4, 5, 2, 8).mapIndexed { i, art -> Eingabe(i + 1, art, 1000L + 100 * i, 0) } // Start 1000, dann alle 100 s
        fun g(beginn: Double, dauer: Double) = Uhrangaben.gezaehlt(e, e, beginn, dauer)?.run { listOf(punkte.toLong(), von, bis) }
        assertEquals(listOf(4L, 1100L, 1600L), g(990.0, 700.0))
        assertEquals("Teil 2 des Spiels", listOf(2L, 1200L, 1300L), g(1150.0, 160.0))
        assertEquals("kurz nach dem Ende gedrückt", listOf(1L, 1100L, 1100L), g(1050.0, 35.0))
        assertEquals("vorher und nachher", listOf(null, null), listOf(g(100.0, 500.0), g(1650.0, 500.0)))
        assertEquals("nur ein Fehler ist noch kein Punkt", null, g(1390.0, 5.0))
    }

    @Test fun `was der Nutzer selbst angibt, geht vor und bleibt nach dem Entfernen`() {
        val p = suche(s).abgleich.paare
        fun angabe(k: Int) = s.video[p[k].video].run { Angabe(t, seite, haelfte) }
        val eigene = listOf(
            angabe(3).copy(gewinner = p[3].gewinner.andere, gesehen = null), // widerspricht der Uhr
            angabe(5).copy(favorit = true),
            angabe(8).copy(zweiter = true, wechsel = false),
            angabe(10).copy(zaehlt = false),
        )
        val u = suche(s, eigene)
        val neu = u.auf(eigene)
        fun bei(k: Int) = neu.single { it.t == angabe(k).t }
        assertEquals(p[3].gewinner.andere, bei(3).gewinner); assertNull(bei(3).uhr?.sicher)
        assertTrue(bei(5).favorit); assertEquals(p[5].gewinner, bei(5).gewinner)
        assertEquals(true, bei(8).zweiter); assertEquals(false, bei(8).wechsel); assertTrue(bei(8).uhr!!.run { !wechsel && !zweiter })
        assertEquals(eigene[3], bei(10))
        assertEquals("Entfernt", eigene.toSet(), Uhrangaben.ohne(neu).toSet())
        assertEquals("Noch einmal übernommen", neu.toSet(), suche(s, neu).auf(neu).toSet())
        assertTrue(Uhrangaben.da(neu) && !Uhrangaben.da(eigene))
    }

    @Test fun `in der Messdaten-Datei nur, wenn etwas von der Uhr kam`() {
        val ohne = Punktetafel.datei(Punktetafel.zeilen(s.video, emptyList())).trim().lines()
        val mit = Punktetafel.datei(Punktetafel.zeilen(s.video, suche(s).auf(emptyList()))).trim().lines()
        assertTrue(ohne[0].endsWith(";gesehen_angabe")); assertTrue(mit[0].endsWith(";gesehen_angabe;uhr"))
        assertEquals(setOf(ohne[0].count { it == ';' }), ohne.map { z -> z.count { it == ';' } }.toSet())
        assertEquals(setOf(ohne[0].count { it == ';' } + 1), mit.map { z -> z.count { it == ';' } }.toSet())
        assertTrue(mit[1], Regex(";[01]w?z?[vh]?[ea]?s?$").containsMatchIn(mit[1]))
    }

    @Test fun `Anfangsstand des Nutzers bleibt`() {
        val u = suche(s)
        val meiner = Anfangsstand(listOf(1, 0), listOf(2, 1), angegeben = true)
        assertNull(u.anfang(meiner, schonUebernommen = false))
        assertEquals(u.abgleich.anfang, u.anfang(Anfangsstand(), false))
        assertEquals("Vorsprung kennt die Uhr nicht", listOf(1, 0), u.anfang(Anfangsstand(vorsprung = listOf(1, 0)), false)!!.vorsprung)
    }

    @Test fun `waehlt das richtige Match und den richtigen Beginn`() {
        val anderes = Nachspiel.von("sand_17min", 2).eingaben.map { it.copy(zeit = it.zeit - 9000, angekommen = it.angekommen - 9_000_000) }
        val alle = (anderes + s.eingaben).mapIndexed { i, e -> e.copy(nr = i + 1) }
        val m = Uhrangaben.matches(alle)
        assertEquals(2, m.size)
        val u = Uhrangaben.suche(m, listOf(beginn[0] - 300_000, beginn[0]), s.video, emptyList(), s.dauer)!!
        assertEquals(m[1], u.match); assertEquals(Nachspiel.UHR, u.beginn, 1.5)
        assertNull("Nur eine falsche Uhrzeit", Uhrangaben.suche(m, listOf(beginn[0] - 300_000), s.video, emptyList(), s.dauer))
        assertNull(Uhrangaben.suche(m, emptyList(), s.video, emptyList(), s.dauer))
        assertEquals("Neu gestartet, ohne einen Punkt zu zählen", 1, Uhrangaben.matches(listOf(alle[0].copy(art = Art.START_ICH.nr)) + s.eingaben).size)
    }

    @Test fun `Uhr und Handy gehen verschieden`() {
        fun e(vararg spaeter: Long) = spaeter.mapIndexed { i, d -> Eingabe(i + 1, Art.PUNKT_ICH.nr, 1000L + i, 1000 * (1000L + i) + d) }
        assertEquals(1600L, Uhrangaben.voraus(e(5000, 1600, 90_000)))
        assertEquals("Alles erst später angekommen", 0L, Uhrangaben.voraus(e(600_000, 500_000)))
    }

    @Test fun `zaehlt der erste nach dem Wechsel nicht, wechseln sie vor dem naechsten`() {
        val u = suche(s); val neu = u.auf(emptyList())
        val i = neu.indices.filter { neu[it].wechsel == true && neu[it].uhr?.sicher == true && !neu[it].eigen }.first { k -> neu[k].t > s.video[20].t }
        val a = Punktetafel.zeilen(s.video, neu, u.abgleich.anfang)
        val b = Punktetafel.zeilen(s.video, neu.mapIndexed { k, x -> if (k == i) x.copy(gewinner = null, zaehlt = false, uhr = x.uhr!!.copy(sicher = null)) else x }, u.abgleich.anfang)
        assertEquals(a.filter { it.punkt.t > neu[i].t }.map { it.werVorn }, b.filter { it.punkt.t > neu[i].t }.map { it.werVorn })
    }

    @Test fun `Kurzform zum Speichern`() {
        for (x in listOf(true, false, null)) for (w in listOf(true, false)) for (z in listOf(true, false)) for (s in Seite.entries + null) for (h in app.ballistic.kern.Haelfte.entries + null) for (stern in listOf(true, false)) Uhrteil(x, w, z, s, h, stern).let { assertEquals(it, Uhrteil.aus(it.text)) }
    }

    @Test fun `wann das Video begann`() {
        val wien = ZoneId.of("Europe/Vienna")
        val t = 1_798_643_701_000L // 30.12.2026, 16:15:01 in Wien
        assertEquals(t, Videobeginn.ausName("20261230_161501.mp4", wien))
        assertEquals(t, Videobeginn.ausName("ballistic_20261230_161501_001.mp4", wien))
        assertEquals(t, Videobeginn.ausName("VID_20261230_161501~2.mp4", wien))
        assertNull("Der Name nennt den Beginn der ganzen Aufnahme", Videobeginn.ausName("ballistic_20261230_161501_004.mp4", wien))
        assertNull(Videobeginn.ausName("Samstag Sandplatz.mp4", wien))
        assertEquals(t, Videobeginn.ausVideo("20261230T151501.000Z"))
        assertNull(Videobeginn.ausVideo("19040101T000000.000Z"))
        // Eigene Aufnahme, Teil 4: Eintrag vom Anfang, im Video steht das Ende
        assertEquals(listOf(t), Videobeginn.ordne(null, t, t + 300_500, eigenes = true, dauer = 300.0))
        assertEquals(listOf(t, t + 60_000), Videobeginn.ordne(t, null, t + 60_000, eigenes = false, dauer = 60.0))
        assertEquals(emptyList<Long>(), Videobeginn.ordne(null, null, null, eigenes = false, dauer = 60.0))
    }
}
