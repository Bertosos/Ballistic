package app.ballistic.kern

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

class KernTest {
    // ------------------------------------------------ gleiche Ergebnisse wie die Python-Vorlage
    private class Vorlage(val name: String, val fps: Double) {
        lateinit var kamera: Kamera
        val bilder = ArrayList<List<Kandidat>>()
        val spur = ArrayList<DoubleArray>()
        val ereignisse = ArrayList<List<String>>()
        val aufschlaege = ArrayList<List<String>>()
        val schein = ArrayList<String>()
        val nah = ArrayList<List<String>>()
        val gewinner = ArrayList<List<String>>()
        val verlaengert = ArrayList<List<String>>()
        val toene = ArrayList<Ton>()
        var schnitte = emptyList<Int>()
        var vermutet = emptyList<Int>()
    }

    /** Knalle zu einer Szene, mal so oft hintereinander, der Versatz und die Aufschläge, die dann übrig sind. */
    private class Ton(val knalle: Knalle, val versatz: String, val mal: Int, val gehoert: ArrayList<List<String>> = ArrayList())

    private fun zahl(s: String) = if (s == "-") Double.NaN else s.toDouble()
    private fun punkte(s: String) = s.split(";").filter { it.isNotEmpty() }.map { p -> p.split(",").map(::zahl).toDoubleArray() }

    private fun knalle(s: String) = punkte(s).let { l -> Knalle(DoubleArray(l.size) { l[it][0] }, DoubleArray(l.size) { l[it][1] }) }

    private fun szenen(): List<Vorlage> {
        val aus = ArrayList<Vorlage>()
        for (z in javaClass.getResource("/referenz.txt")!!.readText().lines()) {
            val (art, rest) = z.split(" ", limit = 2).let { if (it.size < 2) return@let listOf("", "") else it }
            when (art) {
                "szene" -> if (rest == "spielstand 1") return aus else rest.split(" ").let { aus += Vorlage(it[0], it[1].toDouble()) }
                "kamera" -> rest.split(" ").map { it.toDouble() }.toDoubleArray().let {
                    aus.last().kamera = Kamera(it[0], it.copyOfRange(1, 10), it.copyOfRange(10, 13), 1920, 1080)
                }
                "bild" -> rest.split("|").let { (n, k, s) ->
                    aus.last().bilder += Verknuepfung.vereine(punkte(n), punkte(k), emptyList())
                    aus.last().spur += punkte(s)[0]
                }
                "schnitte" -> rest.split("|").map { q -> q.split(",").filter { it.isNotEmpty() }.map { it.toInt() } }.let { (s, v) ->
                    aus.last().schnitte = s; aus.last().vermutet = v
                }
                "ereignis" -> aus.last().ereignisse += rest.split(" ")
                "aufschlag" -> aus.last().aufschlaege += rest.split(" ")
                "schein" -> aus.last().schein += rest
                "nah" -> aus.last().nah += rest.split(" ")
                "gewinner" -> aus.last().gewinner += rest.split(" ")
                "verlaengert" -> aus.last().verlaengert += rest.split(" ")
                "knalle" -> rest.split(" ").let { (k, v, mal) -> aus.last().toene += Ton(knalle(k), v, mal.toInt()) }
                "gehoert" -> aus.last().toene.last().gehoert += rest.split(" ")
            }
        }
        return aus
    }

    @Test
    fun `Spur und Ereignisse wie in Python`() {
        val alle = szenen()
        assertEquals(20, alle.size)
        for (s in alle) {
            val name = "${s.name} ${s.fps}"
            val spur = Verknuepfung.spur(s.bilder, s.fps, s.schnitte, minSchwerkraft = Verknuepfung.schwerkraftPx(s.kamera))
            for ((i, p) in s.spur.withIndex()) {
                assertEquals("$name Bild $i", p[0], spur.u[i], 2e-4)
                assertEquals("$name Bild $i", p[1], spur.v[i], 2e-4)
            }
            val a = Schlagauswertung(s.kamera)
            val ereignisse = a.werteAus(spur, s.fps, Verknuepfung.abschnitte(spur, s.fps, s.schnitte), s.schnitte, s.vermutet)
            assertEquals("$name: ${a.protokoll}", s.aufschlaege.size, a.aufschlaege.size)
            for ((e, k) in s.aufschlaege.zip(a.aufschlaege)) {
                val wo = "$name Aufschlag ${k.t}"
                assertEquals(wo, zahl(e[0]), k.t, 1e-3)
                assertEquals(wo, e[1] == "far", k.seite == Seite.HINTEN)
                assertEquals(wo, e[2] == "deuce", k.haelfte == Haelfte.EINSTAND)
                for ((q, x) in (k.ort + k.landung + k.tLandung).withIndex()) assertEquals(wo, zahl(e[3 + q]), x, 0.01)
                assertEquals(wo, zahl(e[9]), k.kmh, 0.1)
                assertEquals(wo, zahl(e[10]), k.kosten, 0.01)
                assertEquals(wo, e.drop(11), listOf(k.wurf, k.anflug, if (k.glatt) 1 else 0).map { it.toString() })
            }
            assertEquals("$name: ${a.protokoll}", s.ereignisse.size, ereignisse.size)
            for ((e, k) in s.ereignisse.zip(ereignisse)) {
                val wo = "$name ${beschreibe(k)}"
                assertEquals(wo, e[0] == "bounce", k.aufsprung)
                assertEquals(wo, zahl(e[1]), k.t, 0.003)
                for (q in 0..2) assertEquals(wo, zahl(e[2 + q]), k.ort[q], 0.03)
                assertEquals(wo, zahl(e[5]), k.kmh, 0.7)
                assertEquals(wo, zahl(e[6]), k.werte?.mittelKmh ?: Double.NaN, 0.7)
                k.urteil?.let { assertEquals(wo, zahl(e[7]), it.abstandM, 0.03) }
                val was = when { k.aufsprung -> k.feld; k.aufschlag -> "serve"; else -> "shot" }
                assertEquals(wo, e[8], mapOf("Aufschlagfeld Einstand" to "deuce", "Aufschlagfeld Vorteil" to "ad")[was] ?: was)
            }
            val suche = Gewinnersuche(s.kamera) { t, seite ->
                val e = s.nah.firstOrNull { Math.abs(zahl(it[0]) - t) < 0.02 && seite(it[1]) == seite }
                e?.let { zahl(it[2]).takeIf { x -> !x.isNaN() } } to e?.let { zahl(it[3]).takeIf { x -> !x.isNaN() } }
            }
            val punkte = Aufschlagsuche.punkte(a.aufschlaege, ereignisse.filter { !it.aufsprung && !it.aufschlag }.map { it.t to it.seite }, s.schnitte.map { it / s.fps })
            val nah = suche.finde(spur, s.fps, ereignisse, punkte, s.schnitte.map { it / s.fps })
            val stand = Spielstand.passe(nah.map { it.seite to it.haelfte }, nah.map { it.ende.vorn }, verdacht = nah.map(Spielstand::verdacht))
            assertEquals(name, s.gewinner.size, nah.size)
            for ((k, e) in s.gewinner.withIndex()) {
                val wo = "$name Punkt ${nah[k].t} ${nah[k].ende.grund}"
                assertEquals(wo, zahl(e[0]), nah[k].t, 1e-3)
                assertEquals(wo, zahl(e[1]), nah[k].ende.vorn, 0.01)
                assertEquals(wo, zahl(e[2]), nah[k].ende.t, 0.003)
                assertEquals(wo, seite(e[3]), stand[k].gewinner)
                assertEquals(wo, e.subList(4, 7), listOf(stand[k].spiel, stand[k].vorher.auf, stand[k].vorher.rueck).map { it.toString() })
                assertEquals(wo, e[7].replace('_', ' '), nah[k].ende.grund)
            }
            // Ohne erkannte Aufsprünge und mit einer Spur, die 0,35 s nach jedem Schlag abbricht: Den Rest verraten nur die Treffer im Bild
            val schlaege = ereignisse.filter { !it.aufsprung }
            val kurz = Spur(spur.u.copyOf(), spur.v.copyOf())
            for (i in kurz.u.indices) if (schlaege.withIndex().any { (k, h) -> i / s.fps > h.t + 0.35 && i / s.fps < (schlaege.getOrNull(k + 1)?.t ?: 1e9) }) { kurz.u[i] = Double.NaN; kurz.v[i] = Double.NaN }
            val lang = suche.finde(kurz, s.fps, schlaege, punkte, s.schnitte.map { it / s.fps }) { i -> if (spur.da(i)) listOf(doubleArrayOf(spur.u[i], spur.v[i])) else emptyList() }
            assertEquals(name, s.verlaengert.size, lang.size)
            for ((e, k) in s.verlaengert.zip(lang)) {
                assertEquals("$name verlängert ${k.t} ${k.ende.grund}", zahl(e[1]), k.ende.vorn, 0.02)
                assertEquals("$name verlängert ${k.t} ${k.ende.grund}", zahl(e[2]), k.ende.t, 0.003)
            }
        }
        // Darunter müssen Punkte sein, bei denen erst die Treffer den Aufsprung zeigen, sonst prüft das hier nichts
        assertTrue(alle.sumOf { s -> s.verlaengert.count { it[4] != "-" } } >= 5)
    }

    /** Geschnittene Videos: Fehlende Aufschläge kurz nach dem Schnitt, siehe [Aufschlagsuche.nachSchnitten]. */
    @Test
    fun `Fehlender Aufschlag nach einem Schnitt wie in Python`() {
        val alle = vorlage("schnittregel")
        assertEquals(300, alle.size)
        var ergaenzt = 0; var weg = 0
        for (z in alle) {
            val x = z.split("|")
            val k = x[0].split(" ").map { it.toDouble() }.toDoubleArray().let { Kamera(it[0], it.copyOfRange(1, 10), it.copyOfRange(10, 13), 1920, 1080) }
            fun teile(s: String) = s.split(";").filter { it.isNotEmpty() }.map { it.split(",") }
            fun haelfte(s: String) = if (s == "deuce") Haelfte.EINSTAND else Haelfte.VORTEIL
            val roh = teile(x[2])
            val stellen = roh.map { q ->
                Aufschlag(q[0].toDouble(), seite(q[1]), haelfte(q[2]), DoubleArray(3), DoubleArray(2), 0.0, 0.0, q[3].toDouble()).also { it.wurf = q[4].toInt(); it.anflug = q[5].toInt(); it.glatt = q[6] == "1" }
            }
            val n = x[4].toInt()
            val u = DoubleArray(n) { Double.NaN }; val v = DoubleArray(n) { Double.NaN }
            for (q in teile(x[5])) { u[q[0].toInt()] = q[1].toDouble(); v[q[0].toInt()] = q[2].toDouble() }
            val gewaehlt = stellen.indices.filter { roh[it][7] == "1" }.map { stellen[it] }.sortedBy { it.t }
            val ist = Aufschlagsuche(k).nachSchnitten(gewaehlt, stellen, Reihe(DoubleArray(n) { Math.round(it / 30.0 * 1e4) / 1e4 }, u, v),
                teile(x[3]).map { it[0].toDouble() to seite(it[1]) }, x[1].split(",").map { it.toDouble() }) { a -> stellen.indexOfFirst { it === a }.let { it < 0 || roh[it][8] == "1" } }
            assertEquals(z.substringAfter('|'), teile(x[6]).map { Triple(it[0].toDouble(), seite(it[1]), haelfte(it[2])) }, ist.map { Triple(it.t, it.seite, it.haelfte) })
            ergaenzt += ist.count { a -> gewaehlt.none { it === a } }; weg += gewaehlt.count { a -> ist.none { it === a } }
        }
        assertTrue("$ergaenzt ergänzt, $weg gestrichen", ergaenzt > 100 && weg > 100)
    }

    /** Wer schlägt nach jedem Schnitt auf, und von wo? Mit dem Standort der Spieler, siehe [Aufschlagsuche.nachSchnitten]. */
    @Test
    fun `Standort beim Aufschlag wie in Python`() {
        val alle = vorlage("standregel")
        assertEquals(300, alle.size)
        var erschlossen = 0; var gedreht = 0
        for (z in alle) {
            val x = z.split("|")
            val k = x[0].split(" ").map { it.toDouble() }.toDoubleArray().let { Kamera(it[0], it.copyOfRange(1, 10), it.copyOfRange(10, 13), 1920, 1080) }
            fun teile(s: String) = s.split(";").filter { it.isNotEmpty() }.map { it.split(",") }
            fun haelfte(s: String) = if (s == "deuce") Haelfte.EINSTAND else Haelfte.VORTEIL
            val roh = teile(x[2])
            val stellen = roh.map { q ->
                Aufschlag(q[0].toDouble(), seite(q[1]), haelfte(q[2]), doubleArrayOf(q[8].toDouble(), 0.0, 2.7), DoubleArray(2), 0.0, 100.0, q[3].toDouble()).also { it.wurf = q[4].toInt(); it.anflug = q[5].toInt(); it.glatt = q[6] == "1" }
            }
            val schnitte = x[1].split(",").map { it.toDouble() }
            val schlaege = teile(x[3]).map { it[0].toDouble() to seite(it[1]) }
            val orte = teile(x[4]).map { Triple(it[0].toDouble()..it[1].toDouble(), seite(it[2]), it[3].toDouble()) }
            val stand: Standort = { von, bis, wo -> orte.firstOrNull { (zeit, s, _) -> s == wo && (von + bis) / 2 >= zeit.start && (von + bis) / 2 < zeit.endInclusive }?.third }
            val n = x[5].toInt()
            val u = DoubleArray(n) { Double.NaN }; val v = DoubleArray(n) { Double.NaN }
            for (q in teile(x[6])) { u[q[0].toInt()] = q[1].toDouble(); v[q[0].toInt()] = q[2].toDouble() }
            val spur = Reihe(DoubleArray(n) { Math.round(it / 30.0 * 1e4) / 1e4 }, u, v)
            val gewaehlt = stellen.indices.filter { roh[it][7] == "1" }.map { stellen[it] }.sortedBy { it.t }
            val suche = Aufschlagsuche(k)
            val ist = suche.haelftenAmStand(suche.nachSchnitten(gewaehlt, stellen, spur, schlaege, schnitte, stand), stand, schnitte)
            val soll = teile(x[7])
            assertEquals(z.substringAfter('|'), soll.map { it.drop(1) }, ist.map { listOf(if (it.seite == Seite.HINTEN) "far" else "near", if (it.haelfte == Haelfte.EINSTAND) "deuce" else "ad", if (it.erschlossen) "1" else "0") })
            for ((e, a) in soll.zip(ist)) assertEquals(z.substringAfter('|'), e[0].toDouble(), a.t, 1e-5)
            erschlossen += ist.count { it.erschlossen }; gedreht += ist.count { a -> stellen.any { it.t == a.t && it.haelfte != a.haelfte } }
            // Alte Messdaten ohne Spielerkästen rechnen genau wie bisher
            fun wer(l: List<Aufschlag>) = l.map { listOf(it.t, it.seite, it.haelfte, it.erschlossen) }
            val ohne = suche.nachSchnitten(gewaehlt, stellen, spur, schlaege, schnitte)
            assertEquals(wer(ohne), wer(suche.haelftenAmStand(suche.nachSchnitten(gewaehlt, stellen, spur, schlaege, schnitte, { _, _, _ -> null }), { _, _, _ -> null }, schnitte)))
            assertTrue(ohne.none { it.erschlossen })
        }
        assertTrue("$erschlossen erschlossen, $gedreht Hälften geändert", erschlossen > 50 && gedreht > 100)
    }

    /**
     * Der ganze Weg aus Messdaten: Nach jedem Schnitt schlägt vorn auf, in einem Stück ist der Ball bis kurz vor dem Return nicht zu sehen.
     * Nur wenn die Spieler zu sehen sind, wird der Aufschlag erschlossen, und dann ohne Tempo und ohne In/Out. Alte Messdaten ohne Kästen rechnen wie bisher.
     */
    @Test
    fun `Erschlossener Aufschlag hat kein Tempo und kein Urteil`() {
        val s = szenen().first { it.name == "hoch" && it.fps == 60.0 }
        val pause = (1.6 * s.fps).toInt(); val stueck = pause + s.spur.size; val n = 7 * stueck; val ohneBall = 4
        fun bei(i: Int) = s.spur.getOrNull(i % stueck - pause)?.takeIf { !it[0].isNaN() }
        fun mensch(x: Double, y: Double) = s.kamera.projiziere(x, y, 0.0).let { f -> val h = f[1] - s.kamera.projiziere(x, y, 1.8)[1]; Kasten(f[0] - 0.2 * h, f[1] - h, 0.4 * h, h) }
        val leute = Bewegt(emptyList(), listOf(mensch(1.2, -12.2), mensch(-3.4, 12.8)), emptyList())
        fun messdaten(blind: IntRange, kaesten: Boolean) = Messdaten(s.fps, 1920, 1080, s.kamera, Linse(0.0, 0.0, 1920, 1080), false,
            List(n) { i -> listOfNotNull(bei(i).takeIf { i !in blind }) }, List(n) { if (kaesten && it % stueck < pause) leute else Bewegt.NICHTS }, (0 until 7).map { it * stueck + 1 }, emptyList(), null, emptyList(), emptyList())
        val ganz = messdaten(IntRange.EMPTY, true).werteAus()
        fun auf(e: Auswerter.Ergebnis) = e.punkte.flatMap { it.aufschlaege }
        assertEquals(List(7) { Seite.VORN to Haelfte.EINSTAND }, auf(ganz).map { it.seite to it.haelfte })
        assertTrue(auf(ganz).none { it.erschlossen })
        val von = ohneBall * stueck
        val echt = auf(ganz)[ohneBall].t
        val blind = von until rundeGanz((ganz.ereignisse.first { !it.aufsprung && it.t > echt && it.seite == Seite.HINTEN }.t - 0.1) * s.fps) // bis kurz vor dem Return
        val mit = messdaten(blind, true).werteAus()
        val q = auf(mit).single { it.erschlossen }
        assertEquals(Seite.VORN to Haelfte.EINSTAND, q.seite to q.haelfte)
        assertEquals(echt, q.t, 0.6)
        val e = mit.ereignisse.single { it.aufschlag && it.t == q.t }
        assertTrue("$e", e.kmh == 0.0 && e.werte == null && !e.tempoGilt)
        val danach = mit.ereignisse.first { it.t > q.t }
        assertTrue("kein In/Out", !danach.aufsprung)
        assertTrue(mit.protokoll.any { "erschlossen" in it })
        assertEquals(7, auf(mit).size)
        // Ohne Kästen wird nichts erschlossen, und alles ist wie ohne die neue Regel
        val alt = messdaten(blind, false)
        val ohne = alt.werteAus()
        assertTrue(auf(ohne).none { it.erschlossen })
        val a = Schlagauswertung(s.kamera)
        a.werteAus(ohne.spur, s.fps, Verknuepfung.abschnitte(ohne.spur, s.fps, alt.schnitte), alt.schnitte)
        assertEquals(a.aufschlaege.map { Triple(it.t, it.seite, it.haelfte) }, auf(ohne).map { Triple(it.t, it.seite, it.haelfte) })
    }

    /** Der Schnitt nach dem Punkt verrät, wann er zu Ende war, siehe [Gewinnersuche.beurteileAlle]. */
    @Test
    fun `Nachlauf bis zum Schnitt wie in Python`() {
        val alle = vorlage("nachlauf")
        assertEquals(80, alle.size)
        var anders = 0
        for (z in alle) {
            val (punkte, soll) = z.split("|")
            val l = punkte.split("#").map { p ->
                val (schlaege, aufschlaege, schnitt) = p.split("/")
                Gewinnersuche.Ballwechsel(schlaege.split(";").map { q ->
                    val (t, wo, echt, linie, netz) = q.split(":")
                    Schlagbild(t.toDouble(), seite(wo), echt == "1", if (linie == "-") null else linie.split(",").map { it.toDouble() }.toDoubleArray(), netz == "1")
                }, aufschlaege.toInt(), schnitt.toDoubleOrNull())
            }
            val ist = Gewinnersuche.beurteileAlle(l)
            for ((e, a) in soll.split(";").map { it.split("/") }.zip(ist)) {
                assertEquals(z, e[0].toDouble(), a.vorn, 2e-6)
                assertEquals(z, e[1].toDouble(), a.t, 1e-3)
                assertEquals(z, listOf(e[2].replace('_', ' '), e[3].toInt()), listOf(a.grund, a.schlaege))
            }
            anders += l.zip(ist).count { (p, e) -> Math.abs(Gewinnersuche.beurteile(p.schlaege, p.aufschlaege).vorn - e.vorn) > 1e-9 }
            // Ohne Schnitte, wie in eigenen Aufnahmen, zählt nur der Ball
            assertEquals(l.map { Gewinnersuche.beurteile(it.schlaege, it.aufschlaege).vorn }, Gewinnersuche.beurteileAlle(l.map { Gewinnersuche.Ballwechsel(it.schlaege, it.aufschlaege, null) }).map { it.vorn })
        }
        assertTrue("$anders geändert", anders > 200)
    }

    @Test
    fun `Schlagton rechnet wie in Python und verwirft, was nicht knallt`() {
        val alle = szenen().flatMap { s -> s.toene.map { s to it } }
        assertEquals(6, alle.size)
        assertTrue(alle.any { it.second.versatz != "-" })
        var verworfen = 0
        for ((s, t) in alle) {
            val n = s.spur.size
            fun oft(l: List<Int>) = (0 until t.mal).flatMap { k -> l.map { it + k * n } }
            val spur = Spur(DoubleArray(t.mal * n) { s.spur[it % n][0] }, DoubleArray(t.mal * n) { s.spur[it % n][1] })
            val schnitte = (oft(s.schnitte) + (1 until t.mal).map { it * n }).sorted()
            fun werteAus(ton: (List<Stueck>) -> Knalle?) = Schlagauswertung(s.kamera).let { a ->
                a to a.werteAus(spur, s.fps, Verknuepfung.abschnitte(spur, s.fps, schnitte), schnitte, oft(s.vermutet), ton).filter { it.aufschlag }
            }
            val (a, auf) = werteAus { t.knalle }
            val wo = "${s.name} ${s.fps} ${a.protokoll}"
            assertEquals(wo, t.versatz == "-", a.ton == null)
            a.ton?.let { ton ->
                val (versatz, zeugen, von) = t.versatz.split(",").map(::zahl)
                assertEquals(wo, versatz, ton.s, 0.0021) // ein Schritt im Raster
                assertEquals(wo, listOf(zeugen, von), listOf(ton.zeugen, ton.von).map { it.toDouble() })
            }
            assertEquals(wo, t.gehoert.size, auf.size)
            for ((soll, ist) in t.gehoert.zip(auf)) {
                assertEquals(wo, zahl(soll[0]), ist.t, 0.0025)
                assertEquals(wo, zahl(soll[1]), ist.kmh, 1.0)
            }
            val weniger = a.protokoll.sumOf { Regex("(\\d+) ohne Knall").find(it)?.groupValues?.get(1)?.toInt() ?: 0 }
            verworfen += weniger
            // Die App hört nur an den verlangten Stellen hin; heraus kommt dasselbe
            fun nur(l: List<Stueck>) = t.knalle.t.indices.filter { i -> l.any { t.knalle.t[i] in it } }.let { k ->
                Knalle(DoubleArray(k.size) { t.knalle.t[k[it]] }, DoubleArray(k.size) { t.knalle.anstieg[k[it]] }, gehoert = l)
            }
            val (b, ebenso) = werteAus(::nur)
            assertEquals(wo, a.protokoll, b.protokoll)
            assertEquals(wo, auf.map { it.t }, ebenso.map { it.t })
            // Fehlt an der Hälfte der Aufschläge der Ton, findet sie den Versatz trotzdem
            if (t.mal > 1) {
                val halb = werteAus { l -> nur(l.flatMap { st -> a.aufschlaege.map { it.t }.sorted().filterIndexed { i, x -> i % 2 == 0 && x in st }.map { max(st.start, it - 0.7)..min(st.endInclusive, it + 1.3) } }) }.first
                assertEquals("$wo ${halb.protokoll}", a.ton!!.s, halb.ton!!.s, 0.01)
                assertTrue("${halb.ton!!.von} von ${a.ton!!.von}", halb.ton!!.von in 4..a.ton!!.von * 2 / 3)
            }
            // Wo sie nicht hinhören konnte, bleibt der Aufschlag stehen
            if (weniger > 0) {
                val (ohne, stumm) = werteAus { null }
                val weg = ohne.aufschlaege.map { it.t }.filter { x -> a.aufschlaege.none { abs(it.t - x) < 0.3 } }
                assertEquals(wo, weniger, weg.size)
                val (c, behalten) = werteAus { l -> nur(l.flatMap { st -> weg.filter { it in st }.let { w -> if (w.isEmpty()) listOf(st) else listOf(st.start..w.first() - 0.5, w.last() + 0.9..st.endInclusive).filter { it.start < it.endInclusive } } }) }
                assertEquals("$wo ${c.protokoll}", stumm.size, behalten.size)
            }
        }
        assertTrue("$verworfen verworfen", verworfen >= 2)
    }

    @Test
    fun `Knalle und Versatz wie in Python`() {
        val alle = vorlage("versatz")
        assertEquals(200, alle.size)
        for (z in alle) {
            val (treffer, k, versatz, genau) = z.split("|")
            val t = punkte(treffer).map { it[0] to it[1] }
            val ist = Schlagton.versatz(knalle(k), t)
            assertEquals(z, versatz == "-", ist == null)
            if (ist == null) continue
            val (s, streuung, zeugen, von) = versatz.split(",").map(::zahl)
            assertEquals(z, s, ist.s, 1e-4)
            assertEquals(z, streuung, ist.streuung, 1e-6)
            assertEquals(z, listOf(zeugen, von), listOf(ist.zeugen, ist.von).map { it.toDouble() })
            for ((i, h) in t.withIndex()) {
                val soll = genau.split(";")[i].split(",").map(::zahl)
                val treffer = Schlagton.treffer(knalle(k), ist, h.first, h.second) { i % 2 == 0 }
                assertEquals(z, soll[0], treffer?.t ?: Double.NaN, 1e-6)
                assertEquals(z, soll.last(), treffer?.db ?: Double.NaN, 1e-9)
            }
        }
        val seiten = vorlage("hoerbar").map { it.split("|") }
        assertEquals(200, seiten.size)
        assertTrue(seiten.count { it[1] == "1" } in 40..160)
        for ((db, soll) in seiten) assertEquals(db, soll == "1", Schlagton.hoerbar(db.split(";").filter { it.isNotEmpty() }.map { zahl(it).takeIf { x -> !x.isNaN() } }))
        val (fps, zeiten, t, soll) = vorlage("bilder").single().split("|")
        fun reihe(s: String) = s.split(";").map { it.toDouble() }.toDoubleArray()
        val ist = Knalle(reihe(t), DoubleArray(reihe(t).size)).aufBilder(reihe(zeiten), fps.toDouble()).t
        assertTrue(ist.indices.all { abs(ist[it] - reihe(soll)[it]) < 1e-6 })
    }

    @Test
    fun `Knalle im Ton wie in Python`() {
        for (z in vorlage("ton")) {
            val rate = z.substringBefore(" ").toInt()
            val soll = knalle(z.substringAfter(" "))
            var r = 1L
            val x = FloatArray(3 * rate) { i ->
                r = (r * 1103515245 + 12345) and 0x7FFFFFFF
                val s = i / rate.toDouble()
                ((r / 0x7FFFFFFF.toDouble() - 0.5) * (0.002 + listOf(0.7 to 0.3, 0.72 to 0.6, 1.5 to 0.05, 2.2 to 0.4).sumOf { (c, a) -> if (s >= c) a * Math.exp((c - s) / 0.015) else 0.0 })).toFloat()
            }
            /** In Stücken von n Werten; ab Wert weg fehlen 0,2 s, wenn weg > 0. */
            fun hoere(n: Int, weg: Int = 0) = Tonhoerer(rate).also { h ->
                var i = 0
                while (i < x.size) {
                    if (weg > 0 && i / n == weg / n) { i += rate / 5 / n * n + n; continue }
                    h.hoere(x.copyOfRange(i, min(i + n, x.size)), min(n, x.size - i), 0.25 + i / rate.toDouble() + if (i / n % 2 == 1) 0.004 else 0.0)
                    i += n
                }
                assertEquals(weg > 0, h.luecke)
                assertEquals(3.25, h.ende, 0.005)
            }.knalle()
            for (n in listOf(1024, 777, x.size)) hoere(n).let { ist ->
                assertEquals(z, soll.t.size, ist.t.size)
                for (i in soll.t.indices) { assertEquals(z, soll.t[i], ist.t[i], 2e-5); assertEquals(z, soll.anstieg[i], ist.anstieg[i], 0.02) }
            }
            // Fehlt ein Stück Ton, bleiben die Zeiten danach richtig, und es fällt auf
            val luecke = hoere(1024, rate)
            for (t in soll.t) assertTrue("$t in ${luecke.t.toList()}", luecke.t.any { abs(it - t) < 0.006 })
        }
    }

    /** In v0.22.0 galt ein leiser Moment von 2 ms schon als stumme Aufnahme. Am S23 fielen so 180 von 284 Stellen aus. */
    @Test
    fun `Ein leiser Moment ist noch keine stumme Aufnahme`() {
        val rate = 48000
        fun luecke(pause: Double, laut: Double): Boolean {
            val z = java.util.Random(4)
            val x = FloatArray(2 * rate) { val t = it / rate.toDouble(); if (t in 1.0..1.0 + pause) 0f else (laut * z.nextGaussian()).toFloat() }
            return Tonhoerer(rate).apply { hoere(x, x.size, 0.0) }.luecke
        }
        assertEquals(listOf(false, false, false, true, true), listOf(0.0, 0.01, 0.05, 0.15, 0.6).map { luecke(it, 0.01) })
        assertTrue(!luecke(0.0, 9e-5)) // so leise wie eine Halle zwischen zwei Schlägen: um −90 dB
        assertTrue(luecke(0.0, 0.0))
    }

    /** Beide Aufschläge haben Drall zur Seite und werden bei 1,33 s getroffen. Beim ersten ist das zu finden, beim zweiten beginnt die passende Bahn erst mitten im Flug. */
    @Test
    fun `Kein Tempo, wenn das Treffen nicht zu sehen war`() {
        val (gefunden, unterwegs) = szenen().filter { it.name == "halle" }.map { s ->
            val spur = Spur(DoubleArray(s.spur.size) { s.spur[it][0] }, DoubleArray(s.spur.size) { s.spur[it][1] })
            val a = Schlagauswertung(s.kamera)
            a.werteAus(spur, s.fps, Verknuepfung.abschnitte(spur, s.fps)).single { it.aufschlag } to a.aufschlaege.single()
        }
        assertTrue(beschreibe(gefunden.first), abs(gefunden.second.t - 40 / 30.0) < 0.08 && gefunden.first.tempoGilt)
        assertEquals(105.0, gefunden.first.werte!!.abflugKmh, 12.0)
        assertTrue("${unterwegs.second.t}", unterwegs.second.t > 1.5 && unterwegs.second.unterwegs)
        assertTrue(beschreibe(unterwegs.first), !unterwegs.first.tempoGilt)
    }

    @Test
    fun `Ist das Treffen zu hören, zählt das Tempo doch`() {
        val (gut, spaet) = szenen().filter { it.name == "halle" }
        val reihe = listOf(gut, gut, gut, gut, spaet)
        val bilder = reihe.flatMap { it.spur }
        val anfang = reihe.indices.map { k -> reihe.take(k).sumOf { it.spur.size } }
        val spur = Spur(DoubleArray(bilder.size) { bilder[it][0] }, DoubleArray(bilder.size) { bilder[it][1] })
        fun werteAus(knalle: Knalle?) = Schlagauswertung(gut.kamera).let { a ->
            a to a.werteAus(spur, gut.fps, Verknuepfung.abschnitte(spur, gut.fps, anfang.drop(1)), anfang.drop(1)) { knalle }.filter { it.aufschlag }
        }
        val (stumm, ohne) = werteAus(null)
        assertEquals("${stumm.protokoll}", 5, ohne.size)
        assertTrue(!ohne.last().tempoGilt && ohne.last().t - anfang.last() / 30.0 > 1.5)
        val weg = stumm.aufschlaege.last().ort.let { o -> hypot2(o[0] - gut.kamera.zentrum[0], o[1] - gut.kamera.zentrum[1]) }
        // Beim letzten knallt es 0,2 s, bevor er im Bild erscheint
        val spaeter = 0.12 + weg / 343
        val (a, mit) = werteAus(Knalle(DoubleArray(5) { spaeter + if (it < 4) anfang[it] / 30.0 + 40 / 30.0 else ohne.last().t - 0.2 }, DoubleArray(5) { 25.0 }))
        assertEquals("${a.protokoll}", ohne.last().t - 0.2, mit.last().t, 0.01)
        assertTrue("${a.protokoll}", mit.last().tempoGilt && mit.last().kmh < ohne.last().kmh - 20)
        assertTrue(mit.take(4).all { it.tempoGilt && abs(it.kmh - 105) < 12 })
    }

    /** Im echten Match stand ein falscher Schlag des Rückschlägers 50 ms vor dem Aufschlag im Bild; gehört wurde der 24 ms vor ihm. */
    @Test
    fun `Was der gehörte Aufschlag überholt, ist kein Return`() {
        fun schlag(t: Double, seite: Int) = Flugstueck(t, t, t + 0.3, 9, seite, DoubleArray(7), DoubleArray(3), 0.0, DoubleArray(7)).let { Richtungsschlag(t, seite, it, arrayListOf(it), null) }
        for ((alt, neu) in listOf(10.0 to 9.9, 9.9 to 10.0)) {
            val schlaege = mutableListOf(schlag(9.0, -1), schlag(9.95, -1), schlag(9.96, 1), schlag(10.8, -1))
            val a = Aufschlag(alt, Seite.HINTEN, Haelfte.EINSTAND, doubleArrayOf(0.0, 12.0, 2.7), doubleArrayOf(0.0, -5.0), alt + 0.5, 150.0, 1.0)
            a.verschiebe(neu, schlaege)
            assertEquals(neu, a.t, 0.0)
            assertTrue(a.gehoert)
            assertEquals(listOf(9.0 to -1, 9.96 to 1, 10.8 to -1), schlaege.map { it.t to it.seite })
        }
    }

    /** Ein Aufsprung in einer Lücke der Ballspur wurde im echten Match 7 m zu weit hinten vermutet: 133 statt 88 km/h. */
    @Test
    fun `Gegenprobe findet falsche Tempi`() {
        val kam = Kamera.blickAuf(doubleArrayOf(0.1, -18.2, 1.3), doubleArrayOf(0.0, 1.0, 0.0), 73.0, 1920, 1080)
        val zufall = Random(5)
        for ((v, ab) in listOf(24.0 to 2.2, 27.0 to 1.5, 31.0 to 0.8)) for (tiefe in listOf(11.4, 12.4)) {
            val p0 = doubleArrayOf(-1.4, -tiefe + 0.6, 1.1)
            val v0 = doubleArrayOf(2.5, v, ab)
            val raster = DoubleArray(400) { 0.005 * it }
            val flug = Flug.bahn(p0, v0, raster, 0.1)
            val l = raster.indices.first { flug[6 * it + 2] <= Platz.BALLRADIUS }
            val t = ArrayList<Double>(); val u = ArrayList<Double>(); val w = ArrayList<Double>()
            fun sieh(zeit: Double, x: Double, y: Double, z: Double) { val q = kam.projiziere(x, y, z); t += zeit; u += q[0] + zufall.nextDouble(-0.7, 0.7); w += q[1] + zufall.nextDouble(-0.7, 0.7) }
            // Anflug von schräg vorn, Schlag bei 1 s, drei Bilder verdeckt, dann der Flug bis kurz vor dem Aufsprung
            for (i in 24..29) { val d = i / 30.0 - 1; sieh(i / 30.0, p0[0] + 2 * d, p0[1] - 11 * d, p0[2] - 2.5 * d) }
            for (i in 33 until 60) { val d = i / 30.0 - 1; if (d < raster[l] - 0.02) flug.let { f -> val k = (d / 0.005).toInt(); sieh(i / 30.0, f[6 * k], f[6 * k + 1], f[6 * k + 2]) } }
            val spur = Reihe(t.toDoubleArray(), u.toDoubleArray(), w.toDoubleArray())
            val wahr = 3.6 * Math.sqrt(v0.sumOf { it * it })
            val richtig = Ziel(1 + raster[l], doubleArrayOf(flug[6 * l], flug[6 * l + 1], Platz.BALLRADIUS))
            val falsch = Ziel(richtig.t - 0.066, doubleArrayOf(richtig.ort[0] + 0.7, richtig.ort[1] + 7, Platz.BALLRADIUS))
            val probe = Gegenprobe(kam)
            for ((ziel, kmh) in listOf(richtig to wahr, falsch to 1.45 * wahr)) {
                val p = probe.tempo(spur, 1.0, -1, tiefe, p0, ziel, null)
                val wo = "$v m/s, Tiefe $tiefe, Aufsprung ${ziel.ort[1]}: ${p?.kmh} ± ${p?.unsicher} statt $wahr"
                assertTrue(wo, p != null && abs(p.kmh / wahr - 1) < 0.15)
                assertEquals(wo, ziel === richtig, probe.passt(kmh, false, p))
            }
        }
        val probe = Gegenprobe(kam)
        assertTrue("genau gesehen, nichts zum Vergleichen", probe.passt(90.0, true, null) && !probe.passt(90.0, false, null))
        assertTrue("genau gesehen, grob gleich", probe.passt(90.0, true, Gegenprobe.Tempo(70.0, 30.0)) && !probe.passt(90.0, true, Gegenprobe.Tempo(50.0, 5.0)))
        assertTrue("zu unsicher", !probe.passt(90.0, false, Gegenprobe.Tempo(90.0, 25.0)))
    }

    private fun seite(s: String) = if (s == "far") Seite.HINTEN else Seite.VORN
    private fun vorlage(art: String) = javaClass.getResource("/referenz.txt")!!.readText().lineSequence().filter { it.startsWith("$art ") }.map { it.substringAfter(' ') }.toList()

    @Test
    fun `Ende des Ballwechsels wie in Python`() {
        val alle = vorlage("kette")
        assertEquals(300, alle.size)
        for (z in alle) {
            val aufschlaege = z.substringBefore(' ').toInt()
            val (kette, vorn, t, grund, schlaege) = z.split(" ").drop(1)
            val falls = z.split(" ").drop(6)
            assertEquals(z, 2, falls.size)
            fun paar(s: String) = if (s == "-") null else s.split(",").map { it.toDouble() }.toDoubleArray()
            val e = Gewinnersuche.beurteile(kette.split(";").map { q ->
                val x = q.split("|")
                Schlagbild(x[0].toDouble(), seite(x[1]), x[2] == "1", paar(x[3]), x[4] == "1", paar(x[5]), x[6].toDoubleOrNull(), x[7].toDoubleOrNull())
            }, aufschlaege)
            assertEquals(z, vorn.toDouble(), e.vorn, 2e-6)
            assertEquals(z, t.toDouble(), e.t, 1e-9)
            assertEquals(z, grund.replace('_', ' '), e.grund)
            assertEquals(z, schlaege.toInt(), e.schlaege)
            for ((soll, wer) in falls.zip(listOf(Seite.VORN, Seite.HINTEN))) {
                val (t1, grund1, schlaege1, winner) = soll.split(";")
                val a = e.falls(wer)
                assertEquals(z, t1.toDouble(), a.t, 1e-9)
                assertEquals(z, listOf(grund1.replace('_', ' '), schlaege1.toInt()), listOf(a.grund, a.schlaege))
                assertEquals(z, winner.toDouble(), a.winner!!, 2e-6)
            }
        }
    }

    /** War vom letzten Ball weder Aufsprung noch Netz zu sehen, zählt, ob der Gegner danach noch etwas tat. */
    @Test
    fun `Rührt sich der Gegner noch, war der letzte Ball von vorn eher gut`() {
        fun vorn(vararg s: Schlagbild) = Gewinnersuche.beurteile(s.toList()).vorn
        val gut = doubleArrayOf(1.0, 0.05)
        val auf = Schlagbild(0.0, Seite.HINTEN, linie = gut); val offen = Schlagbild(1.2, Seite.VORN); val sicher = Schlagbild(1.2, Seite.VORN, linie = gut)
        val regung = Schlagbild(2.4, Seite.HINTEN, echt = false)
        assertTrue(vorn(auf, offen, regung) > vorn(auf, offen) + 0.1)
        assertEquals(vorn(auf, sicher), vorn(auf, sicher, regung), 1e-12)
    }

    @Test
    fun `Nachspiel nach dem Punkt wie in Python`() {
        val alle = vorlage("pause")
        assertEquals(50, alle.size)
        for (z in alle) {
            val (t, n) = z.split(" ")
            assertEquals(z, n.toInt(), Gewinnersuche.bisPause(t.split(";").filter { it.isNotEmpty() }.map { it.toDouble() }))
        }
    }

    @Test
    fun `Spielstand wie in Python`() {
        val alle = vorlage("stand")
        assertEquals(400, alle.size)
        for (z in alle) {
            val (punkte, anfang, wechselGesagt, soll, sicher) = z.split("|")
            val wechsel = wechselGesagt.substringBefore('/')
            val gesagt = if ('/' in wechselGesagt) zeichen(wechselGesagt.substringAfter('/')).map { it == 1 } else null
            val p = punkte.split(";").filter { it.isNotEmpty() }.map { it.split(",") }
            val ist = Spielstand.passe(p.map { seite(it[0]) to if (it[1] == "deuce") Haelfte.EINSTAND else Haelfte.VORTEIL }, p.map { it[2].toDouble() },
                if (anfang == "-") null else anfang.split(",").map { it.toInt() }.let { (a, b) -> Stand(a, b) }, if (wechsel == "-") null else zeichen(wechsel).map { it?.let { it == 1 } }, p.map { it[3].toDouble() }, gesagt)
            assertEquals(z, soll, ist.joinToString(";") { "${if (it.gewinner == Seite.HINTEN) "far" else "near"},${it.spiel},${it.vorher.auf},${it.vorher.rueck},${if (it.bekannt) 1 else 0},${if (it.zaehlt) 1 else 0},${it.fehlt}" })
            for ((e, k) in p.zip(ist)) if (e[2] == "1.0" || e[2] == "0.0") assertEquals("Feststehendes überstimmt: $z", e[2] == "1.0", k.gewinner == Seite.VORN)
            for ((e, k) in sicher.split(";").filter { it.isNotEmpty() }.zip(ist)) {
                assertEquals(z, e.substringBefore(',').toDouble(), k.wahrscheinlich, 2e-6)
                assertEquals(z, e.substringAfter(',').toDouble(), k.fehlalarm, 2e-6)
            }
        }
        // Die Fälle müssen auch vorkommen
        assertTrue(alle.count { z -> z.split("|")[3].split(";").any { it.split(",").getOrNull(5) == "0" } } > 40)
        assertTrue(alle.count { z -> z.split("|")[3].split(";").any { (it.split(",").getOrNull(6) ?: "0") != "0" } } > 40)
    }

    @Test
    fun `Spielstand mit Vorsprung in jedem Spiel wie in Python`() {
        val alle = vorlage("vorsprung")
        assertEquals(150, alle.size)
        for (z in alle) {
            val (kopf, punkte, anfang, soll, sicher) = z.split("|")
            fun paar(s: String) = if (s == "-") null else s.split(",").map { it.toInt() }.let { (x, y) -> Stand(x, y) }
            val p = punkte.split(";").filter { it.isNotEmpty() }.map { it.split(",") }
            val ist = Spielstand.passe(p.map { seite(it[0]) to if (it[1] == "deuce") Haelfte.EINSTAND else Haelfte.VORTEIL }, p.map { it[2].toDouble() },
                paar(anfang), vorsprung = paar(kopf.substringBefore('/')), sicher = kopf.endsWith("1"), vorne = if (p.any { it[3].isEmpty() }) null else p.map { it[3].toIntOrNull() })
            assertEquals(z, soll, ist.joinToString(";") { "${if (it.gewinner == Seite.HINTEN) "far" else "near"},${it.spiel},${it.vorher.auf},${it.vorher.rueck},${if (it.bekannt) 1 else 0},${if (it.zaehlt) 1 else 0},${it.fehlt},${it.vorn}" })
            for ((e, k) in sicher.split(";").filter { it.isNotEmpty() }.zip(ist)) {
                assertEquals(z, e.substringBefore(',').toDouble(), k.wahrscheinlich, 2e-6)
                assertEquals(z, e.substringAfter(',').toDouble(), k.fehlalarm, 2e-6)
            }
        }
    }

    private fun zeichen(s: String) = s.map { if (it == '?') null else it.digitToInt() }

    @Test
    fun `Seitenwechsel an der Kleidung wie in Python`() {
        val alle = vorlage("kleid")
        assertEquals(150, alle.size)
        for (z in alle) {
            val (hinten, vorn, beginn, gezeigt, wer) = z.split("|")
            val wechsel = z.substringAfterLast('|')
            fun farben(s: String) = s.split(";").filter { it.isNotEmpty() }.map { c -> if (c == "-") null else c.split(",").map { it.toDouble() }.toDoubleArray() }
            val s = Kleidung.seiten(farben(hinten), farben(vorn), zeichen(beginn).map { it == 1 }, if (gezeigt == "-") null else zeichen(gezeigt).map { it?.let { it == 1 } })
            assertEquals(z, zeichen(wer), s.vorn)
            assertEquals(z, zeichen(wechsel), s.gewechselt.map { b -> b?.let { if (it) 1 else 0 } })
        }
        assertTrue(alle.count { '1' in it.substringAfterLast('|') } > 40)
    }

    @Test
    fun `Körperseite des Balls wie in Python`() {
        val alle = vorlage("schlag")
        assertEquals(200, alle.size)
        for (z in alle) {
            val (kopf, ball, spieler, abstand, rechts) = z.split("|")
            val (fps, t, wo) = kopf.split(",")
            val u = ball.split(";").map(::zahl).toDoubleArray()
            val k = spieler.split(";").map { s -> if (s == "-") null else s.split(",").map { it.toDouble() }.let { (x, y, b, h) -> Kasten(x, y, b, h) } }
            val ist = Schlagart.abstand(Spur(u, u.copyOf()), { k[it] }, t.toDouble(), fps.toDouble())
            if (abstand == "-") assertEquals(z, null, ist) else assertEquals(z, abstand.toDouble(), ist!!, 1e-9) // die letzten Stellen hängen von der Reihenfolge beim Rechnen ab
            assertEquals(z, rechts, Schlagart.ballRechts(ist, seite(wo))?.let { if (it) "1" else "0" } ?: "-")
        }
    }

    @Test
    fun `Volley wie in Python`() {
        val alle = vorlage("volley")
        assertEquals(200, alle.size)
        for (z in alle) {
            val (kopf, fuesse, abstand, volley) = z.split("|")
            val (fps, t, aufsprung, flug) = kopf.split(",")
            val f = fuesse.split(";").map { it.toDoubleOrNull() }
            val ist = Schlagart.netzabstand({ f[it] }, f.size, t.toDouble(), fps.toDouble())
            assertEquals(z, abstand, ist?.toString() ?: "-")
            assertEquals(z, volley == "1", Schlagart.volley(aufsprung == "1", flug.toDoubleOrNull(), ist))
        }
    }

    @Test
    fun `Schulterdrehung und Ball unter den Füßen wie in Python`() {
        fun wert(x: String) = if (x == "-") null else x.toDouble()
        val drehungen = vorlage("drehung"); assertEquals(200, drehungen.size)
        for (z in drehungen) {
            val (seite, je, rechts, soll, haende) = z.split("|"); val (arten, unsicher) = z.split("|").drop(5)
            val s = Seite.entries.first { it.name.equals(if (seite == "near") "VORN" else "HINTEN", true) }
            val k = Kasten(0.0, 0.0, 1.0, 1.0); val l = je.split(";").map(::wert)
            val b = Blick(1.0, s, List(l.size) { it to k })
            l.forEachIndexed { i, d -> b.sieh(i) { d?.let { FloatArray(Koerper.WERTE).also { n -> n[62] = (it / 1.5 * 256).toFloat() } } } }
            assertEquals(z, wert(soll) ?: Double.NaN, b.haltung()!!.drehung!!, 1e-6)
            val r = when (rechts) { "-" -> null; else -> rechts == "1" }
            val (hr, hl) = haende.split(",").map { wert(it) ?: Double.NaN }
            fun haltung(h: Haende?) = Haltung(1.0, s, wert(soll) ?: if (h == null) Double.NaN else null, h) // Hände gibt es nur, wo niemand nach den Schultern gesehen hat
            assertEquals(z, arten, listOf(null, Haende(hr, hl)).flatMap { h -> listOf(false, true).map { Schlagart.aus(r, haltung(h), it)?.name?.lowercase() ?: "-" } }.joinToString(","))
            assertEquals(z, unsicher, listOf(null, Haende(hr, hl)).joinToString(",") { if (Schlagart.unsicher(r, haltung(it))) "1" else "0" })
        }
        val fuesse = vorlage("fuesse"); assertEquals(200, fuesse.size)
        for (z in fuesse) {
            val (seite, flug, hoehen, soll) = z.split("|")
            val h = hoehen.split(";").map { p -> p.split(",").let { (t, v) -> t.toDouble() to v.toDouble() } }
            assertEquals(z, soll == "1", Schlagart.unterDenFuessen(h, flug.toDouble(), if (seite == "near") Seite.VORN else Seite.HINTEN))
        }
    }

    @Test
    fun `Farbe des Oberteils wie in Python`() {
        val leer = YuvBild(400, 240)
        fun muster(z: Int, s: Int) = ((z / 10 * 37 + s / 14 * 53) % 160 + 40).toByte()
        for (z in 0 until 240) for (s in 0 until 400) leer.y[z * 400 + s] = muster(z / 2, s / 2)
        for (z in 0 until 120) for (s in 0 until 200) { leer.u[z * 200 + s] = muster(z + 3, s); leer.v[z * 200 + s] = muster(z, s + 5) }
        val alle = vorlage("farbe")
        assertEquals(40, alle.size)
        for (t in alle) {
            val (kasten, drehung, hemd, soll) = t.split(" ")
            val (x, y, b, h) = kasten.split(",").map { it.toDouble() }
            val (x0, y0, x1, y1) = hemd.split(",").map { it.toInt() }
            val bild = YuvBild(400, 240)
            leer.y.copyInto(bild.y); leer.u.copyInto(bild.u); leer.v.copyInto(bild.v)
            for (z in 2 * y0 until minOf(240, 2 * y1)) for (s in 2 * x0 until minOf(400, 2 * x1)) bild.y[z * 400 + s] = 30
            for (z in y0 until minOf(120, y1)) for (s in x0 until minOf(200, x1)) { bild.u[z * 200 + s] = 140.toByte(); bild.v[z * 200 + s] = 118 }
            val ist = Kleidung.farbe(bild, leer, Kasten(x, y, b, h), drehung.split(",").map { it.toDouble() }.toDoubleArray(), 420.0)
            assertEquals(t, soll, ist?.joinToString(",") ?: "-")
        }
    }

    // ------------------------------------------------ Punkteliste mit den Angaben des Nutzers
    private fun vorschlag(t: Double, h: Haelfte, vorn: Double, s: Seite = Seite.HINTEN, vararg weitere: Double) =
        Punktvorschlag(listOf(t) + weitere.toList(), s, h, Punktende(vorn, t + 5, "Test"))
    /** Punkt von hinten mit diesen Aufschlägen, letzter Schlag bei ende. */
    private fun bis(ende: Double, h: Haelfte, vorn: Double, vararg t: Double) = Punktvorschlag(t.toList(), Seite.HINTEN, h, Punktende(vorn, ende, "Test"))
    private val E = Haelfte.EINSTAND
    private val V = Haelfte.VORTEIL

    /** Spiel 1 (Aufschlag hinten) geht 4:0 an vorn, dann schlägt vorn auf. */
    private val zweiSpiele = listOf(vorschlag(10.0, E, 0.9), vorschlag(20.0, V, 0.9), vorschlag(30.0, E, 0.4), vorschlag(40.0, V, 0.9), vorschlag(50.0, E, 0.6, Seite.VORN), vorschlag(60.0, V, 0.95, Seite.VORN))

    @Test
    fun `Punkteliste zeigt Spielstand und Unsicheres`() {
        val z = Punktetafel.zeilen(zweiSpiele, emptyList())
        assertEquals(listOf("0:15", "0:30", "0:40", "Spiel", "15:0", "30:0"), z.map { it.stand })
        assertEquals(listOf(true, true, true, true, false, true), z.map { it.sicher }) // der dritte durch den Spielstand: Nach vier Punkten war Schluss
        assertTrue(z.none { it.bestaetigt })
        assertEquals(listOf(0.0..50.0, 50.0..Double.POSITIVE_INFINITY), Punktetafel.spiele(z))
        assertEquals("Vorteil hinten", Punktzeile.text(Stand(3, 4), Seite.VORN))
        assertEquals("Vorteil vorn", Punktzeile.text(Stand(4, 3), Seite.VORN))
        assertEquals("40:40", Punktzeile.text(Stand(3, 3), Seite.VORN))
    }

    @Test
    fun `Angaben des Nutzers gelten und bleiben nach neuer Auswertung`() {
        val a = listOf(Angabe(30.4, Seite.HINTEN, E, Seite.VORN), Angabe(60.0, Seite.VORN, V, Seite.HINTEN))
        for (v in listOf(zweiSpiele, zweiSpiele.map { p -> Punktvorschlag(p.aufschlaege.map { it + 0.6 }, p.seite, p.haelfte, p.ende) })) {
            val z = Punktetafel.zeilen(v, a)
            assertEquals(listOf("0:15", "0:30", "0:40", "Spiel", "15:0", "15:15"), z.map { it.stand })
            assertEquals(listOf(2, 5), z.indices.filter { z[it].bestaetigt })
            assertTrue(z[2].sicher && z[5].sicher)
        }
        // Widerspricht die Angabe dem Aufschlagwechsel, gilt sie trotzdem
        val z = Punktetafel.zeilen(zweiSpiele, listOf(Angabe(10.0, Seite.HINTEN, E, Seite.VORN), Angabe(20.0, Seite.HINTEN, V, Seite.HINTEN)))
        assertEquals(listOf(Seite.VORN, Seite.HINTEN), z.take(2).map { it.gewertet!!.gewinner })
        assertEquals(listOf("0:15", "15:15"), z.take(2).map { it.stand })
        assertEquals("15:0", z[4].stand) // neuer Aufschläger, also wieder bei null
    }

    /**
     * Eine neue Auswertung findet mehr Punkte, trennt zusammengezogene und nennt beim Aufschläger die richtige Seite. Alles, was der Nutzer
     * angegeben hat, bleibt an seinem Punkt, und was er selbst nachgetragen hat, steht danach nicht doppelt da.
     */
    @Test
    fun `Angaben bleiben erhalten, wenn eine neue Auswertung Punkte dazufindet`() {
        // Zwei Spiele, hinten schlägt auf, dann vorn, alle 20 s ein Punkt. Gewinner nach der Wahrheit des Nutzers
        val sieger = "HHVHVH" + "VVHVV"; val haelften = listOf(E, V, E, V, E, V, E, V, E, V, E)
        fun wo(i: Int) = if (i < 6) Seite.HINTEN else Seite.VORN
        fun wer(i: Int) = if (sieger[i] == 'V') Seite.VORN else Seite.HINTEN
        fun t(i: Int) = 20.0 * (i + 1)
        fun punkt(i: Int, seite: Seite = wo(i), um: Double = 0.0) = vorschlag(t(i) + um, haelften[i], 0.5, seite)
        // Alt: 2 und 8 fehlen, bei 4 gilt der Rückschläger als Aufschläger, bei 150 s ein Fehlalarm
        val alt = (sieger.indices - setOf(2, 8)).map { if (it == 4) punkt(it, Seite.VORN) else punkt(it) } + vorschlag(150.0, V, 0.5, Seite.HINTEN)
        val neu = sieger.indices.map { punkt(it, um = if (it % 2 == 0) 0.6 else -0.4) }
        val satz = Satzbeginn(Satzbeginn.Art.SATZ, listOf(4, 6))
        for (daneben in listOf(0.0, 1.4, -3.0, 3.0)) { // so ungenau trägt er die fehlenden Punkte nach
            val angaben = (sieger.indices - setOf(2, 8)).map { i -> Angabe(t(i), if (i == 4) Seite.VORN else wo(i), haelften[i], wer(i), gesehen = i < 6) }.map { a ->
                when (a.t) {
                    t(0) -> a.copy(aVorn = true, favorit = true); t(1) -> a.copy(winner = true); t(3) -> a.copy(zweiter = true); t(6) -> a.copy(beginn = satz, aVorn = false, gesehen = null); else -> a
                }
            } + listOf(2, 8).map { i -> Angabe(t(i) + daneben, wo(i), haelften[i], wer(i), eigen = true) } + Angabe(150.0, Seite.HINTEN, V, zaehlt = false)
            val vorher = Punktetafel.zeilen(alt, Punktetafel.rette(angaben, alt)).filter { it.gewertet != null }
            assertEquals("$daneben", 11, vorher.size)
            val gerettet = Punktetafel.rette(angaben, neu)
            assertEquals(angaben.size, gerettet.size)
            val z = Punktetafel.zeilen(neu, gerettet)
            assertEquals("$daneben: ${z.map { it.punkt.t }}", neu.map { it.t }, z.map { it.punkt.t }) // kein Punkt doppelt
            assertEquals(sieger.indices.map(::wer), z.map { it.gewertet!!.gewinner })
            assertTrue(z.all { it.bestaetigt && it.sicher })
            assertEquals(vorher.map { it.werVorn }, z.map { it.werVorn }) // Namen
            assertEquals(Punktetafel.saetze(vorher), Punktetafel.saetze(z)); assertEquals(satz, z[6].angabe!!.beginn)
            assertEquals(listOf(true, false, true), listOf(z[0].angabe!!.aVorn, z[6].angabe!!.aVorn, z[0].favorit))
            assertEquals(true to true, z[1].angabe!!.winner to z[3].angabe!!.zweiter)
            // Noch einmal öffnen ändert nichts mehr
            assertEquals(gerettet, Punktetafel.rette(gerettet, neu))
        }
        // Weiter weg nachgetragen ist es ein anderer Punkt: lieber doppelt, wo er es sieht und löschen kann, als still verschwunden
        val fern = Angabe(t(2) + 8, Seite.HINTEN, E, Seite.VORN, eigen = true)
        assertEquals(12, Punktetafel.zeilen(neu, Punktetafel.rette(listOf(fern), neu)).size)
        // Hat er zu dem erkannten Punkt selbst schon etwas gesagt, bleibt sein eigener daneben ebenfalls stehen
        val beide = listOf(Angabe(neu[2].t, Seite.HINTEN, E, Seite.VORN), Angabe(neu[2].t + 3, Seite.HINTEN, E, Seite.HINTEN, eigen = true))
        assertEquals(beide, Punktetafel.rette(beide, neu))
        // Kommen zwei Angaben für denselben neuen Punkt in Frage, bekommt ihn die nähere, nicht die erste in der Liste
        val weit = Angabe(neu[2].t + 3.9, Seite.HINTEN, E, Seite.HINTEN); val nah = Angabe(neu[2].t - 2, Seite.HINTEN, E, Seite.VORN, eigen = true)
        for (liste in listOf(listOf(weit, nah), listOf(nah, weit))) {
            val r = Punktetafel.rette(liste, neu)
            assertEquals(nah.copy(t = neu[2].t), r[liste.indexOf(nah)]); assertEquals(weit.copy(eigen = true), r[liste.indexOf(weit)])
        }
    }

    /** Im ganzen Match erkannte eine neue Auswertung zwei Aufschläge nicht mehr: Beide Punkte fehlten, und mit ihnen ein ganzes Spiel. */
    @Test
    fun `Angaben überstehen eine neue Auswertung, die den Aufschlag nicht mehr erkennt`() {
        val angaben = zweiSpiele.map { Angabe(it.t, it.seite, it.haelfte, Seite.VORN) } + Angabe(35.0, Seite.VORN, E, zaehlt = false)
        val vorher = Punktetafel.zeilen(zweiSpiele, angaben)
        val neu = zweiSpiele.filterIndexed { i, _ -> i != 1 } // der 2. Punkt fehlt
        assertEquals(5, Punktetafel.zeilen(neu, angaben).size)
        val gerettet = Punktetafel.rette(angaben, neu)
        val nachher = Punktetafel.zeilen(neu, gerettet)
        assertEquals(vorher.map { it.stand }, nachher.map { it.stand })
        assertEquals(vorher.map { it.punkt.t }, nachher.map { it.punkt.t })
        assertEquals(listOf(1), nachher.indices.filter { nachher[it].eigen })
        // Was schon passt, bleibt dasselbe Objekt, und ein Fehlalarm, den es nicht mehr gibt, kommt nicht wieder
        assertTrue(gerettet.zip(angaben).filterIndexed { i, _ -> i != 1 }.all { (a, b) -> a === b })
        // Nur der 1. Aufschlag ist weg, der 2. kurz danach noch da: derselbe Punkt, nicht zwei
        val spaeter = zweiSpiele.mapIndexed { i, p -> if (i == 1) vorschlag(p.t + 5, p.haelfte, 0.5, p.seite) else p }
        val eins = Punktetafel.zeilen(spaeter, Punktetafel.rette(angaben, spaeter))
        assertEquals(6, eins.size)
        assertTrue(eins[1].bestaetigt && !eins[1].eigen)
        // Findet die nächste Auswertung ihn wieder, ist alles wie vorher
        assertEquals(vorher.map { it.stand }, Punktetafel.zeilen(zweiSpiele, Punktetafel.rette(gerettet, zweiSpiele)).map { it.stand })
        assertEquals(angaben, Punktetafel.rette(angaben, emptyList()))
    }

    @Test
    fun `Fehlalarm und vergessener Punkt lassen sich berichtigen`() {
        val falsch = (zweiSpiele + vorschlag(35.0, E, 0.5, Seite.VORN)).sortedBy { it.t }
        val z = Punktetafel.zeilen(falsch, listOf(Angabe(35.0, Seite.VORN, E, zaehlt = false)))
        assertEquals(listOf("0:15", "0:30", "0:40", "zählt nicht", "Spiel", "15:0", "30:0"), z.map { it.stand })
        // Der Punkt bei 20 s fehlt: Die Aufschläge bei 10 und 30 s sehen dann aus wie einer mit Wiederholung
        val luecke = listOf(vorschlag(10.0, E, 0.4, Seite.HINTEN, 30.0)) + zweiSpiele.drop(3)
        assertEquals(4, luecke.size)
        val y = Punktetafel.zeilen(luecke, listOf(Angabe(20.0, Seite.HINTEN, V, Seite.VORN, eigen = true)))
        assertEquals(listOf(10.0, 20.0, 30.0, 40.0, 50.0, 60.0), y.map { it.punkt.t })
        assertEquals(listOf("0:15", "0:30", "0:40", "Spiel", "15:0", "30:0"), y.map { it.stand })
        assertTrue(y[1].eigen && y[1].bestaetigt && y[0].sicher)
        // Findet eine spätere Auswertung den Aufschlag selbst, steht er nicht doppelt da
        val spaeter = Punktetafel.zeilen(zweiSpiele, listOf(Angabe(20.7, Seite.HINTEN, V, Seite.VORN, eigen = true)))
        assertEquals(6, spaeter.size)
        assertTrue(spaeter[1].bestaetigt)
        val beide = Punktetafel.zeilen(zweiSpiele, listOf(Angabe(20.0, Seite.HINTEN, V, Seite.HINTEN), Angabe(20.7, Seite.HINTEN, V, eigen = true)))
        assertEquals(Seite.HINTEN, beide[1].gewertet!!.gewinner)
        assertTrue(beide[1].bestaetigt)
        val datei = Punktetafel.datei(y).trim().lines()
        assertEquals("2;20.00;hinten;vorteil;0.500;20.00;kein Vorschlag;0:1;vorn;0:30;vorn;1;0;;0;;0;;;0.00;0;;;;", datei[2])
        assertEquals(7, datei.size)
    }

    private val dunkel = doubleArrayOf(28.0, 130.0, 129.0)
    private val hell = doubleArrayOf(125.0, 124.0, 139.0)

    /** Hinten schlägt auf: 5 Punkte (4:1), Seitenwechsel, 5 Punkte (4:1). Dann schlägt vorn auf. gemessen: Ist die Kleidung zu sehen? */
    private fun mitWechsel(gemessen: Boolean) = List(12) { i ->
        val spiel = i / 5; val k = i % 5
        val p = vorschlag(10.0 * (i + 1), if (k % 2 == 0) E else V, if (k == 2) 0.9 else 0.1, if (spiel == 2) Seite.VORN else Seite.HINTEN)
        if (!gemessen) p else if (spiel == 0) p.mit(dunkel, hell) else p.mit(hell, dunkel)
    }

    @Test
    fun `Spieler bleiben nach dem Seitenwechsel dieselben`() {
        for (z in listOf(Punktetafel.zeilen(mitWechsel(true), emptyList()), Punktetafel.zeilen(mitWechsel(false), emptyList()))) {
            assertEquals(List(5) { 0 } + List(7) { 1 }, z.map { it.werVorn })
            assertEquals(listOf(5), z.indices.filter { z[it].wechsel })
            assertEquals(listOf(4, 9), z.indices.filter { z[it].stand == "Spiel" })
        }
        // Der sechste Punkt wurde übersehen: An der Kleidung ist trotzdem zu sehen, wer wo steht
        val luecke = mitWechsel(true).filterIndexed { i, _ -> i != 5 }
        assertEquals(List(5) { 0 } + List(6) { 1 }, Punktetafel.zeilen(luecke, emptyList()).map { it.werVorn })
        // Ein Fehlalarm, der nicht zählt, steht wie der Punkt davor
        val falsch = (mitWechsel(true) + vorschlag(55.0, E, 0.5, Seite.VORN)).sortedBy { it.t }
        val f = Punktetafel.zeilen(falsch, listOf(Angabe(55.0, Seite.VORN, E, zaehlt = false)))
        assertEquals(List(6) { 0 } + List(7) { 1 }, f.map { it.werVorn })
        assertEquals("zeit_s;seite;y;u;v\n10.00;hinten;28.0;130.0;129.0\n10.00;vorn;125.0;124.0;139.0", Punktetafel.farben(mitWechsel(true)).lines().take(3).joinToString("\n"))
    }

    @Test
    fun `Fehlender Punkt am Spielbeginn nach dem Seitenwechsel`() {
        val alle = mitWechsel(true)
        fun fehlt(p: List<Punktvorschlag>, t: Double) = Punktetafel.fehlender(Punktetafel.zeilen(p, emptyList()), t)
        // Der erste Punkt des zweiten Spiels fehlt: Die beiden stehen schon andersherum, obwohl es der Punkt davor noch anders zeigt
        val ohne = alle.filterIndexed { i, _ -> i != 5 }
        val f = fehlt(ohne, alle[5].t)
        assertEquals(Punktetafel.Fehlender(Seite.HINTEN, E, 1), f)
        // Dasselbe, wenn der Aufschlag danach von der anderen Seite kommt als davor
        assertEquals(Punktetafel.Fehlender(Seite.VORN, E, 1), fehlt(alle.filterIndexed { i, _ -> i != 10 }, alle[10].t))
        // Mitten im Spiel, vor dem ersten und ganz ohne Punkte
        assertEquals(Punktetafel.Fehlender(Seite.HINTEN, V, 0), fehlt(alle.filterIndexed { i, _ -> i != 3 }, alle[3].t))
        assertEquals(Punktetafel.Fehlender(Seite.HINTEN, E, 0), fehlt(alle.drop(1), alle[0].t))
        assertEquals(Punktetafel.Fehlender(Seite.HINTEN, E, 0), fehlt(emptyList(), 5.0))
        // Mit dem Punkt gibt der Nutzer an, wer aufschlägt. Das gilt für ihn, und die anderen stehen, wie sie standen
        val vorher = Punktetafel.zeilen(alle, emptyList())
        for (erster in 0..1) {
            val z = Punktetafel.zeilen(ohne, listOf(Angabe(alle[0].t, alle[0].seite, alle[0].haelfte, aVorn = erster == 0), Angabe(alle[5].t, f.seite, f.haelfte, eigen = true, aVorn = erster == 1)))
            assertEquals(vorher.map { it.werVorn }, z.map { it.werVorn })
            assertTrue(z[5].eigen && z[5].wechsel && z.none { it.fehltDavor > 0 })
        }
        // Auch wenn an der Kleidung nichts zu sehen ist
        val grau = Punktetafel.zeilen(mitWechsel(false).filterIndexed { i, _ -> i != 5 }, listOf(Angabe(alle[0].t, alle[0].seite, alle[0].haelfte, aVorn = true), Angabe(alle[5].t, f.seite, f.haelfte, eigen = true, aVorn = false)))
        assertEquals(vorher.map { it.werVorn }, grau.map { it.werVorn })
    }

    @Test
    fun `Anzeigetafel zählt Spiele je Spieler`() {
        val z = Punktetafel.zeilen(mitWechsel(true), emptyList())
        val tafel = Punktetafel.tafel(z)
        fun bei(t: Double) = tafel.last { it.ab <= t }.let { "${it.spiele.joinToString(":")} ${it.punkte?.joinToString(":")} Aufschlag ${it.aufschlag} vorn ${it.vorn}" }
        // Hinten (Spieler 1) schlägt auf. Während des Punkts steht der alte Stand, kurz danach der neue
        assertEquals("0:0 0:0 Aufschlag 1 vorn 0", bei(0.0))
        assertEquals("0:0 0:0 Aufschlag 1 vorn 0", bei(15.5))
        assertEquals("0:0 0:15 Aufschlag 1 vorn 0", bei(17.0))
        assertEquals("0:0 15:40 Aufschlag 1 vorn 0", bei(50.0))
        // Spiel für Spieler 1; dann schlägt Spieler 0 auf, nach dem Seitenwechsel ebenfalls von hinten
        assertEquals("0:1 0:0 Aufschlag 0 vorn 0", bei(57.0))
        assertEquals("0:1 0:0 Aufschlag 0 vorn 1", bei(60.0))
        assertEquals("0:1 15:0 Aufschlag 0 vorn 1", bei(68.0))
        assertEquals("1:1 0:0 Aufschlag 1 vorn 1", bei(107.0))
        assertEquals(z.indices.flatMap { listOf(it to false, it to true) }, tafel.map { it.zeile to it.danach })
        // Stand es vor dem Video schon 4:5, endet mit dem ersten Spiel der Satz
        assertEquals(listOf(listOf(4, 6)), Punktetafel.tafel(z, listOf(4, 5)).first { it.zeile == 4 && it.danach }.saetze)
        assertEquals("1:0", Punktetafel.tafel(z, listOf(4, 5)).last().spiele.joinToString(":"))
        // Vorteil und unbekannter Anfang
        val einstand = List(7) { i -> vorschlag(10.0 * (i + 1), if (i % 2 == 0) E else V, if (i in 0..2) 0.02 else 0.98) }
        assertEquals("AD:40", Punktetafel.tafel(Punktetafel.zeilen(einstand, emptyList())).last().punkte!!.joinToString(":"))
        assertEquals(null, Punktetafel.tafel(Punktetafel.zeilen(einstand.take(2), emptyList(), Anfangsstand(null))).last().punkte)
    }

    /** Ein einzelner Aufschlag, auf den nichts folgt, von der Seite, die gerade nicht aufschlägt. */
    private val fehlalarm = Punktvorschlag(listOf(45.0), Seite.VORN, E, Punktende(0.5, 45.0, "kein Schlag danach", 1))

    @Test
    fun `Fehlalarm von der anderen Seite beendet kein Spiel`() {
        val p = listOf(vorschlag(10.0, E, 0.9), vorschlag(20.0, V, 0.1), vorschlag(30.0, E, 0.9), fehlalarm, vorschlag(60.0, V, 0.1), vorschlag(70.0, E, 0.9), vorschlag(80.0, V, 0.9), vorschlag(90.0, E, 0.9, Seite.VORN))
        val z = Punktetafel.zeilen(p, emptyList())
        assertEquals(listOf("0:15", "15:15", "15:30", "wohl kein Punkt", "30:30", "30:40", "Spiel", "15:0"), z.map { it.stand })
        assertTrue(z[3].verworfen && z[3].fehlalarm > 0.9 && z[3].sicher && z.none { it.fehltDavor > 0 })
        assertEquals(listOf(0.0..90.0, 90.0..Double.POSITIVE_INFINITY), Punktetafel.spiele(z))
        // War es doch einer, sagt es der Nutzer: Dann fehlt davor und danach etwas
        val doch = Punktetafel.zeilen(p, listOf(Angabe(45.0, Seite.VORN, E, Seite.VORN)))
        assertTrue(!doch[3].verworfen && doch[3].bestaetigt && doch.any { it.fehltDavor > 0 })
        // Nur ein Highlight oder ein Bild macht noch keinen Punkt daraus
        assertTrue(Punktetafel.zeilen(p, listOf(Angabe(45.0, Seite.VORN, E, favorit = true, aVorn = true)))[3].run { verworfen && favorit })
    }

    @Test
    fun `Übersehener Punkt fällt auf`() {
        // Nach 0:30 kommt noch einmal ein Aufschlag auf dieselbe Hälfte
        val z = Punktetafel.zeilen(listOf(vorschlag(10.0, E, 0.95), vorschlag(20.0, V, 0.95), vorschlag(30.0, E, 0.05), vorschlag(50.0, E, 0.95), vorschlag(60.0, V, 0.05)), emptyList())
        assertEquals(listOf(0, 0, 0, 1, 0), z.map { it.fehltDavor })
        assertEquals(1, z.map { it.gewertet!!.spiel }.distinct().size)
    }

    @Test
    fun `Fehlt der letzte Punkt eines Spiels, bleibt der Stand bis zum nächsten Aufschlag stehen`() {
        // Hinten führt 40:0, vorn holt einen Punkt; der letzte fehlt im Video, dann schlägt vorn auf
        val p = listOf(0.05, 0.05, 0.05, 0.9999).mapIndexed { i, vorn -> vorschlag(10.0 * (i + 1), if (i % 2 == 0) E else V, vorn) } + vorschlag(80.0, E, 0.95, Seite.VORN)
        for (vorsprung in listOf(null, listOf(0, 0))) {
            val t = Punktetafel.tafel(Punktetafel.zeilen(p, emptyList()), vorsprung = vorsprung)
            fun bei(s: Double) = t.last { it.ab <= s }.let { "${it.spiele.joinToString(":")} ${it.punkte?.joinToString(":")} Aufschlag ${it.aufschlag}" }
            assertEquals("0:0 0:40 Aufschlag 1", bei(39.0))
            assertEquals("0:0 15:40 Aufschlag 1", bei(70.0))
            assertEquals("0:1 0:0 Aufschlag 0", bei(79.0))
        }
    }

    @Test
    fun `Jedes Spiel beginnt mit einem Vorsprung`() {
        val m = Match(gemessen = false, listOf(0, 2)).apply { satz(4, 3) }
        val z = Punktetafel.zeilen(m.punkte, emptyList(), Anfangsstand(listOf(0, 2), vorsprung = listOf(0, 2), angegeben = true))
        val tafel = Punktetafel.tafel(z, vorsprung = listOf(0, 2))
        assertEquals(m.wahr, z.map { it.werVorn })
        assertTrue(z.all { it.gewertet!!.bekannt && it.fehltDavor == 0 })
        assertEquals("4:3", tafel.last().spiele.joinToString(":"))
        for (t in tafel.filter { !it.danach && (it.zeile == 0 || z[it.zeile].gewertet!!.spiel != z[it.zeile - 1].gewertet!!.spiel) }) assertEquals(listOf("0", "30"), t.punkte)
        // Nach dem letzten Punkt eines Spiels (etwa bei 40:15) steht nicht sofort 30:0 da, sondern erst zum nächsten Aufschlag
        val enden = tafel.filter { it.danach && z[it.zeile].gewertet!!.nachher.vorbei }
        assertEquals(7, enden.size)
        for (t in enden) assertEquals(listOf("", ""), t.punkte)
        // Ohne die Angabe passt nichts zusammen
        assertTrue(Punktetafel.zeilen(m.punkte, emptyList()).map { it.werVorn } != m.wahr)
        // Mit Namen gehört er zum Namen, egal wer vorn beginnt: Der erste Name ist hier Spieler 1. Ein Bild vom Anfang genügt, und wenn
        // die Kleidung zu sehen ist, eins von irgendwo
        val mitFarben = Match(gemessen = true, listOf(0, 2)).apply { satz(4, 3) }.punkte
        for ((i, punkte) in listOf(0 to m.punkte, 0 to mitFarben, 9 to mitFarben, m.punkte.size - 1 to mitFarben)) {
            val y = Punktetafel.zeilen(punkte, listOf(punkte[i].run { Angabe(t, seite, haelfte, aVorn = m.wahr[i] == 1) }), Anfangsstand(listOf(2, 0), vorsprung = listOf(2, 0), angegeben = true))
            assertEquals(z.map { it.stand }, y.map { it.stand })
            assertEquals(m.wahr, y.map { it.werVorn })
        }
    }

    @Test
    fun `Vorsprung gilt auch nach Tiebreak und neuem Satz`() {
        val m = Match(gemessen = true, listOf(0, 2)).apply { satz(6, 6); tiebreak(List(7) { 0 }); satz(1, 2) }
        val z = Punktetafel.zeilen(m.punkte, emptyList(), Anfangsstand(listOf(0, 2), vorsprung = listOf(0, 2), angegeben = true))
        val t = Punktetafel.tafel(z, vorsprung = listOf(0, 2))
        assertEquals(listOf(listOf(7, 6)) to listOf(1, 2), t.last().let { it.saetze to it.spiele })
        assertEquals(m.wahr, z.map { it.werVorn })
        // Bei 6:6 beginnt der Tiebreak bei 0:0, der nächste Satz wieder mit dem Vorsprung
        assertEquals(listOf("0", "0"), t.first { it.spiele == listOf(6, 6) }.punkte)
        assertEquals(listOf("0", "30"), t.first { it.saetze.size == 1 && !it.danach }.punkte)
        // Ein von Hand begonnener Satz
        val n = Match(gemessen = true, listOf(0, 2)).apply { satz(2, 1); satz(1, 1) }
        val start = n.punkte.size - Match(gemessen = true, listOf(0, 2)).apply { satz(1, 1) }.punkte.size
        val y = Punktetafel.zeilen(n.punkte, listOf(beginn(n.punkte[start], Satzbeginn.Art.SATZ)), Anfangsstand(listOf(0, 2), vorsprung = listOf(0, 2), angegeben = true))
        assertEquals(listOf(listOf(2, 1)) to listOf(1, 1), Punktetafel.tafel(y, vorsprung = listOf(0, 2)).last().let { it.saetze to it.spiele })
        assertTrue(y.all { it.fehltDavor == 0 })
    }

    @Test
    fun `Stand am Anfang gehört dem Spieler und nicht dem Aufschläger`() {
        // Das Video beginnt bei 15:30 aus Sicht von Spieler 0; Spieler 1 schlägt auf
        val p = mitWechsel(true).drop(3)
        fun ab(a: Anfangsstand, vararg an: Angabe) = Punktetafel.zeilen(p, an.toList(), a)
        val z = ab(Anfangsstand(listOf(1, 2), angegeben = true))
        assertEquals(Stand(2, 1), z[0].gewertet!!.vorher)
        assertEquals(listOf("40:15", "Spiel"), z.take(2).map { it.stand })
        for (i in listOf(0, 1, 4, 8)) for (ersterIst in 0..1) {
            val wer = Punktetafel.zeilen(mitWechsel(true), emptyList())[i + 3].werVorn
            val a = Anfangsstand(listOf(1, 2), angegeben = true).let { if (ersterIst == 0) it else it.umgekehrt }
            assertEquals("Bild bei $i", z.map { it.stand }, ab(a, Angabe(p[i].t, p[i].seite, p[i].haelfte, aVorn = wer == ersterIst)).map { it.stand })
        }
        // Passt der Stand nicht zur Hälfte, fehlt wohl ein Punkt; ohne Angabe wäre er unbekannt
        assertEquals(1, ab(Anfangsstand(listOf(1, 1), angegeben = true))[0].fehltDavor)
        assertFalse(ab(Anfangsstand(listOf(1, 1)))[0].gewertet!!.bekannt)
    }

    @Test
    fun `Gezeigte Bilder entscheiden, wer wo steht`() {
        // Ohne Kleidung steht der Spieler nach dem ersten Spiel auf der anderen Seite; die Bilder sagen: nein, erst nach dem zweiten
        val p = mitWechsel(false)
        fun bild(i: Int, aVorn: Boolean) = Angabe(p[i].t, p[i].seite, p[i].haelfte, aVorn = aVorn)
        assertEquals(List(5) { 0 } + List(7) { 1 }, Punktetafel.zeilen(p, emptyList()).map { it.werVorn })
        val z = Punktetafel.zeilen(p, listOf(bild(1, false), bild(7, true), bild(11, true)))
        assertEquals(List(5) { 0 } + List(7) { 1 }, z.map { it.werVorn }) // passt schon
        val anders = Punktetafel.zeilen(mitWechsel(true), listOf(bild(1, true), bild(3, true), bild(5, true), bild(11, false)))
        assertEquals(listOf(0, 0, 0, 1), listOf(1, 3, 5, 11).map { anders[it].werVorn })
    }

    /** Ein langes Spiel mit Aufschlag von hinten, dann schlägt vorn auf. Die Kleidung ist nicht zu messen. */
    private val langesSpiel = listOf(0.2, 0.7, 0.5, 0.05, 0.55, 0.3, 0.75, 0.7, 0.02, 0.8, 0.6, 0.75, 0.95).mapIndexed { i, p ->
        vorschlag(10.0 * (i + 1), if (i == 0 || i % 2 == 1) E else V, p, if (i < 9) Seite.HINTEN else Seite.VORN)
    }

    @Test
    fun `Gewinner antippen vertauscht die Spieler nicht`() {
        // Gezeigt ist nur auf dem fünften Punkt, dass Ben vorn steht. Am Anfang weiß die App es nur aus dem Spielstand
        fun an(i: Int) = langesSpiel[i].run { Angabe(t, seite, haelfte) }
        val bild = an(4).copy(aVorn = false)
        val vorher = Punktetafel.zeilen(langesSpiel, listOf(bild))
        assertEquals(List(13) { false }, Punktetafel.aVorn(vorher))
        // Mit dem ersten Punkt für vorn liest sich der Anfang als ein ganzes Spiel, danach hätten die beiden gewechselt
        val getippt = listOf(bild, an(0).copy(gewinner = Seite.VORN))
        assertTrue(Punktetafel.aVorn(Punktetafel.zeilen(langesSpiel, getippt))!![0]) // das war der Fehler
        for (i in langesSpiel.indices) for (g in Seite.entries) {
            val neu = listOf(bild).filter { it.t != langesSpiel[i].t } + (if (i == 4) bild else an(i)).copy(gewinner = g)
            val z = Punktetafel.zeilen(langesSpiel, Punktetafel.ohneTausch(langesSpiel, vorher, neu))
            assertEquals("Punkt ${i + 1} an $g", List(13) { false }, Punktetafel.aVorn(z))
            assertEquals(g, z[i].gewertet!!.gewinner)
            assertTrue(z[i].bestaetigt && z.count { it.bestaetigt } == 1)
        }
        // Kippt niemand, kommt nichts dazu; ohne Namen gibt es nichts festzuhalten
        val harmlos = listOf(bild, an(0).copy(gewinner = Seite.HINTEN))
        assertEquals(harmlos, Punktetafel.ohneTausch(langesSpiel, vorher, harmlos))
        val ohneNamen = listOf(an(0).copy(gewinner = Seite.VORN))
        assertEquals(ohneNamen, Punktetafel.ohneTausch(langesSpiel, Punktetafel.zeilen(langesSpiel, emptyList()), ohneNamen))
        // Was die Kleidung zeigt, ändert sich dadurch nicht: Gesehenes, das dazu passt, zählt nicht extra
        val p = mitWechsel(true)
        fun auf(i: Int) = p[i].run { Angabe(t, seite, haelfte) }
        val z = Punktetafel.zeilen(p, listOf(auf(0).copy(aVorn = true), auf(7).copy(gewinner = Seite.VORN, gesehen = false)))
        assertEquals(List(5) { 0 } + List(7) { 1 }, z.map { it.werVorn })
        assertTrue(Punktetafel.datei(z).trim().lines().run { first().endsWith(";gesehen_angabe") && this[1].endsWith(";1;;;") && this[8].endsWith(";;;;0") })
    }

    /** Fünf Spiele nach den Regeln. Die Hemden sind sich ähnlich, schwanken stark und sind oft gar nicht zu messen, wie auf Sand in Sonne und Schatten. */
    private fun schlechtZuSehen(saat: Long): List<Punktvorschlag> {
        val z = java.util.Random(saat)
        val hemden = listOf(doubleArrayOf(85.0, 131.0, 133.0), doubleArrayOf(110.0, 134.0, 141.0))
        fun hemd(wer: Int, da: Double) = if (z.nextDouble() > da) null else DoubleArray(3) { hemden[wer][it] + z.nextGaussian() * (if (it == 0) 16 else 6) }
        val aus = ArrayList<Punktvorschlag>()
        var vorn = 0; var auf = 1
        for (spiel in 0 until 5) {
            val p = intArrayOf(0, 0)
            while (max(p[0], p[1]) < 4 || abs(p[0] - p[1]) < 2) {
                val sieger = z.nextInt(2)
                val ball = if (sieger == vorn) 0.5 + z.nextDouble() * 0.45 else 0.5 - z.nextDouble() * 0.45
                val v = vorschlag(10.0 * (aus.size + 1), if (p.sum() % 2 == 0) E else V, ball, if (auf == vorn) Seite.VORN else Seite.HINTEN)
                aus += v.mit(hemd(1 - vorn, 0.85), hemd(vorn, 0.65))
                p[sieger]++
            }
            auf = 1 - auf
            if (spiel % 2 == 0) vorn = 1 - vorn
        }
        return aus
    }

    @Test
    fun `Gewinner antippen vertauscht auch niemanden, wo die Kleidung schwer zu messen ist`() {
        for (saat in listOf(2L, 4L, 9L)) {
            val p = schlechtZuSehen(saat)
            fun an(i: Int) = p[i].run { Angabe(t, seite, haelfte) }
            val bild = an(4).copy(aVorn = true)
            val zeilen = Punktetafel.zeilen(p, listOf(bild))
            val vorher = Punktetafel.aVorn(zeilen)!!
            var kippte = 0
            for (i in p.indices) for (g in Seite.entries) {
                val neu = (if (i == 4) emptyList() else listOf(bild)) + (if (i == 4) bild else an(i)).copy(gewinner = g, gesehen = vorher[i])
                if (Punktetafel.aVorn(Punktetafel.zeilen(p, neu)) != vorher) kippte++
                assertEquals("Match $saat, Punkt ${i + 1} an $g", vorher, Punktetafel.aVorn(Punktetafel.zeilen(p, Punktetafel.ohneTausch(p, zeilen, neu))))
            }
            assertTrue("Match $saat prüft nichts: $kippte", kippte >= 4)
        }
    }

    @Test
    fun `Neue Bilder berichtigen auch, was beim Antippen zu sehen war`() {
        val p = mitWechsel(true)
        fun an(i: Int) = p[i].run { Angabe(t, seite, haelfte) }
        // Die Namen waren vertauscht: In Wahrheit steht zuerst Anna vorn, nach fünf Punkten Ben
        val z = Punktetafel.zeilen(p, listOf(an(1).copy(gesehen = false), an(3).copy(aVorn = false), an(8).copy(gesehen = true), an(11).copy(gesehen = true)))
        val bisher = Punktetafel.aVorn(z)!!
        assertEquals(List(5) { false } + List(7) { true }, bisher)
        assertEquals(mapOf(1 to true, 8 to false, 11 to false), Punktetafel.gesehenNach(z, bisher, mapOf(2 to true, 7 to false)))
        // Ein Bild gilt nur bis zum nächsten Seitenwechsel; sonst entscheidet, was die meisten zeigen
        assertEquals(mapOf(1 to false, 8 to false, 11 to true), Punktetafel.gesehenNach(z, bisher, mapOf(2 to false, 7 to false, 10 to true)))
        assertEquals(mapOf(1 to true, 8 to false, 11 to false), Punktetafel.gesehenNach(z, bisher, mapOf(2 to true, 4 to true)))
        assertEquals(mapOf(1 to false, 8 to true, 11 to true), Punktetafel.gesehenNach(z, bisher, mapOf(2 to false, 4 to true)))
        assertEquals(mapOf(1 to false, 8 to true, 11 to true), Punktetafel.gesehenNach(z, bisher, emptyMap()))
    }

    /**
     * Spielt ein Match nach den Regeln durch. Spieler 0 beginnt vorn, Spieler 1 schlägt zuerst auf. Merkt sich, wer wirklich wo stand.
     * vorsprung: Mit so vielen Punkten beginnt jedes Spiel.
     */
    private inner class Match(private val gemessen: Boolean, private val vorsprung: List<Int> = listOf(0, 0)) {
        val punkte = ArrayList<Punktvorschlag>()
        val wahr = ArrayList<Int>() // je Punkt: Wer stand vorn?
        private var vorn = 0
        private var auf = 1
        private var spiele = 0

        private fun punkt(aufschlaeger: Int, h: Haelfte, sieger: Int) {
            val p = vorschlag(20.0 * (punkte.size + 1), h, if (sieger == vorn) 0.9 else 0.1, if (aufschlaeger == vorn) Seite.VORN else Seite.HINTEN)
            punkte += if (!gemessen) p else if (vorn == 0) p.mit(dunkel, hell) else p.mit(hell, dunkel)
            wahr += vorn
        }
        private fun ende() { auf = 1 - auf; if (++spiele % 2 == 1) vorn = 1 - vorn }

        /** Ohne Vorsprung 4:1; der dritte Punkt geht an den Verlierer. verloren: andere, ab 0 gezählt. */
        fun spiel(sieger: Int, verloren: Set<Int> = setOf(2)) {
            val p = vorsprung.toIntArray(); var k = 0
            while (max(p[0], p[1]) < 4 || abs(p[0] - p[1]) < 2) { val s = if (k++ in verloren) 1 - sieger else sieger; punkt(auf, if (p.sum() % 2 == 0) E else V, s); p[s]++ }
            ende()
        }
        fun satz(a: Int, b: Int) { spiele = 0; val m = min(a, b); repeat(m) { spiel(0); spiel(1) }; repeat(abs(a - b)) { spiel(if (a > b) 0 else 1) } }
        /** sieger: je Punkt */
        fun tiebreak(sieger: List<Int>) {
            for ((k, s) in sieger.withIndex()) {
                if (k > 0 && k % 6 == 0) vorn = 1 - vorn
                punkt(if ((k + 1) / 2 % 2 == 0) auf else 1 - auf, if (k % 2 == 0) E else V, s)
            }
            ende()
        }
    }

    @Test
    fun `Tiebreak bei 6 zu 6, danach beginnt der nächste Satz`() {
        val tb = List(10) { it % 2 } + listOf(0, 0) // 5:5, dann 7:5 für Spieler 0
        for (gemessen in listOf(true, false)) {
            val m = Match(gemessen).apply { satz(6, 6); tiebreak(tb); satz(3, 6) }
            val z = Punktetafel.zeilen(m.punkte, emptyList())
            assertEquals(m.wahr, z.map { it.werVorn })
            val tafel = Punktetafel.tafel(z)
            assertEquals(listOf(listOf(7, 6), listOf(3, 6)), tafel.last().saetze)
            // Aufschläger zuerst: Spieler 1 beginnt und verliert, dann schlägt Spieler 0 zweimal auf
            assertEquals(listOf("TB 0:1", "TB 1:1", "TB 2:1", "TB 2:2", "TB 2:3"), z.subList(60, 65).map { it.stand })
            assertEquals("Spiel", z[71].stand)
            // Anzeigetafel zählt je Spieler; vor dem 8. Punkt steht es 4:3
            assertEquals(listOf("4", "3"), tafel.first { it.zeile == 67 && !it.danach }.punkte)
            assertEquals(listOf(6, 6), tafel.first { it.zeile == 67 && !it.danach }.spiele)
            val saetze = Punktetafel.saetze(z)
            assertEquals(listOf(72, 45), listOf(saetze.count { it == 0 }, saetze.count { it == 1 }))
            assertEquals(1 + 12 + 9, z.filter { it.gewertet != null }.distinctBy { it.gewertet!!.spiel }.size)

            // Statistik je Satz; der Tiebreak ist kein Aufschlagspiel und hat keine Breakbälle
            fun s(satz: Int?) = Statistik.aus(z, emptyList(), nur = satz?.let { n -> saetze.indices.filter { saetze[it] == n }.toSet() })
            assertEquals(listOf(117, 72, 45), listOf(s(null), s(0), s(1)).map { it.punkte })
            assertEquals(12, s(0).spieler.sumOf { it.aufschlagspiele.von })
            assertEquals(9, s(1).spieler.sumOf { it.aufschlagspiele.von })
            assertEquals(6 * 4 + 6 + 7, s(0).spieler[0].punkte.ja)
        }
    }

    @Test
    fun `Tiebreak auch, wenn das Video bei 6 zu 6 beginnt oder darin endet`() {
        val m = Match(true).apply { tiebreak(listOf(0, 0, 1)) }
        val z = Punktetafel.zeilen(m.punkte, emptyList(), Anfangsstand(spiele = listOf(6, 6)))
        assertEquals(listOf("TB 0:1", "TB 2:0", "TB 2:1"), z.map { it.stand })
        val ende = Punktetafel.tafel(z, listOf(6, 6)).last()
        assertEquals(listOf(listOf("2", "1"), listOf(6, 6)), listOf(ende.punkte, ende.spiele))
        assertEquals(1, ende.aufschlag) // der 4. Punkt gehört wieder dem, der begonnen hat
    }

    private fun beginn(p: Punktvorschlag, art: Satzbeginn.Art, davor: List<Int>? = null) = Angabe(p.t, p.seite, p.haelfte, beginn = Satzbeginn(art, davor))

    @Test
    fun `Match-Tiebreak bis 10 ist ein eigener Satz`() {
        val tb = List(16) { it / 2 % 2 } + listOf(0, 0) // 8:8, dann 10:8 für Spieler 0; bei 8:6 geht es weiter
        for (gemessen in listOf(true, false)) {
            val m = Match(gemessen).apply { satz(6, 4); satz(3, 6); tiebreak(tb); satz(2, 1) }
            val start = 50 + 45
            fun zeilen(vararg a: Angabe) = Punktetafel.zeilen(m.punkte, a.toList())
            val z = zeilen(beginn(m.punkte[start], Satzbeginn.Art.MATCH_TIEBREAK))
            assertEquals(m.wahr, z.map { it.werVorn })
            assertEquals(z.size, z.count { it.gewertet != null })
            val tafel = Punktetafel.tafel(z)
            assertEquals(listOf(listOf(6, 4), listOf(3, 6), listOf(10, 8)), tafel.last().saetze)
            assertEquals(listOf(2, 1), tafel.last().spiele)
            // Schon ab dem ersten Punkt und bis zum Schluss läuft kein gewöhnliches Spiel
            assertEquals((start until start + 18).toList(), tafel.filter { !it.danach && it.matchTiebreak }.map { it.zeile })
            tafel.first { it.zeile == start + 14 && !it.danach }.let { assertEquals(listOf(0, 0) to listOf("8", "6"), it.spiele to it.punkte) }
            assertEquals("Spiel", z[start + 17].stand)
            assertEquals(listOf(50, 45, 18, 15), Punktetafel.saetze(z).groupBy { it }.values.map { it.size })
            // Satzball ist erst bei 9:8, nicht schon bei 6 Punkten; Aufschlagspiel ist es keines
            assertEquals(listOf(start + 17), Punktfilter(satz = 2, lagen = setOf(Lage.SATZBALL)).finde(z))
            assertEquals(0, Statistik.aus(z, emptyList(), nur = (start until start + 18).toSet()).spieler.sumOf { it.aufschlagspiele.von })
            // Ohne die Angabe sind es lauter kaputte Spiele
            assertTrue(Punktetafel.tafel(zeilen()).last().saetze != tafel.last().saetze)
            // Endet das Video darin, steht der Zwischenstand da
            val halb = Punktetafel.tafel(Punktetafel.zeilen(m.punkte.take(start + 9), listOf(beginn(m.punkte[start], Satzbeginn.Art.MATCH_TIEBREAK)))).last()
            assertEquals(listOf(true, listOf("5", "4"), 2), listOf(halb.matchTiebreak, halb.punkte, halb.saetze.size))
        }
    }

    @Test
    fun `Tiebreak von Hand entscheidet den Satz, auch wenn ein Spiel fehlt`() {
        val m = Match(true).apply { satz(6, 6); tiebreak(List(10) { it % 2 } + listOf(0, 0)); satz(1, 1) }
        val punkte = m.punkte.filterIndexed { i, _ -> i !in 20..24 } // das fünfte Spiel fehlt ganz
        fun saetze(vararg a: Angabe) = Punktetafel.tafel(Punktetafel.zeilen(punkte, a.toList())).last().let { it.saetze + listOf(it.spiele) }
        assertEquals(listOf(listOf(7, 6), listOf(1, 1)), saetze(beginn(punkte[55], Satzbeginn.Art.TIEBREAK)))
        assertTrue(saetze() != listOf(listOf(7, 6), listOf(1, 1)))
        // Auch bei 4:4 in einem kurzen Satz, und als erstes im Video
        val kurz = Match(true).apply { satz(4, 4); tiebreak(List(7) { 1 }); satz(1, 0) }
        val k = Punktetafel.tafel(Punktetafel.zeilen(kurz.punkte, listOf(beginn(kurz.punkte[40], Satzbeginn.Art.TIEBREAK)))).last()
        assertEquals(listOf(listOf(4, 5)) to listOf(1, 0), k.saetze to k.spiele)
        val nur = Match(true).apply { tiebreak(List(7) { 0 }); satz(0, 1) }
        val n = Punktetafel.tafel(Punktetafel.zeilen(nur.punkte, listOf(beginn(nur.punkte[0], Satzbeginn.Art.TIEBREAK)))).last()
        assertEquals(listOf(listOf(1, 0)) to listOf(0, 1), n.saetze to n.spiele)
    }

    @Test
    fun `Seitenwechsel kurz vor dem Ende eines Tiebreaks`() {
        // So wenige Punkte nach dem Wechsel hält die Kleidung für Ausreißer
        for (gemessen in listOf(true, false)) for (danach in listOf(true, false)) for (sieger in 0..1) {
            fun match(tb: List<Int>, bis: Int) {
                val m = Match(gemessen).apply { satz(6, 4); satz(3, 6); tiebreak(tb.map { it xor sieger }); if (danach) satz(2, 1) }
                val z = Punktetafel.zeilen(m.punkte, listOf(beginn(m.punkte[95], if (bis == 7) Satzbeginn.Art.TIEBREAK else Satzbeginn.Art.MATCH_TIEBREAK)))
                assertEquals("$tb", m.wahr, z.map { it.werVorn })
                val ergebnis = (if (bis == 7) listOf(1, 0) else listOf(tb.count { it == 0 }, tb.count { it == 1 })).let { if (sieger == 0) it else it.reversed() }
                assertEquals(listOf(listOf(6, 4), listOf(3, 6), ergebnis), Punktetafel.tafel(z).last().saetze)
            }
            for (gegen in 0..5) match(List(gegen) { 1 } + List(7) { 0 }, 7)
            for (gegen in 0..8) match(List(gegen) { 1 } + List(10) { 0 }, 10)
        }
        // Von selbst erkannt
        val m = Match(true).apply { satz(6, 6); tiebreak(List(7) { 0 }); satz(2, 1) }
        assertEquals(listOf(listOf(7, 6)) to listOf(2, 1), Punktetafel.tafel(Punktetafel.zeilen(m.punkte, emptyList())).last().let { it.saetze to it.spiele })
    }

    @Test
    fun `Neuer Satz von Hand, auch mit berichtigtem Ergebnis`() {
        // Bei 5:3 und 40:15 hört die Kamera auf, dann beginnt der nächste Satz
        val m = Match(true).apply { satz(5, 3); satz(6, 2); satz(1, 0) }
        val punkte = m.punkte.filterIndexed { i, _ -> i != 39 }
        val neu = m.punkte[40]
        fun tafel(vararg a: Angabe) = Punktetafel.tafel(Punktetafel.zeilen(punkte, a.toList())).last().let { it.saetze + listOf(it.spiele) }
        assertEquals(listOf(listOf(5, 3), listOf(6, 2), listOf(1, 0)), tafel(beginn(neu, Satzbeginn.Art.SATZ)))
        assertEquals(listOf(listOf(6, 3), listOf(6, 2), listOf(1, 0)), tafel(beginn(neu, Satzbeginn.Art.SATZ, listOf(6, 3))))
        assertEquals(listOf(6, 3), tafel()[0]) // sonst zählt das erste Spiel des neuen Satzes noch zum alten
        // Wo ohnehin ein Satz beginnt, entsteht kein leerer; das Ergebnis lässt sich auch dort berichtigen
        val z = Punktetafel.zeilen(punkte, listOf(beginn(neu, Satzbeginn.Art.SATZ)))
        assertEquals(listOf(39, 40, 5), Punktetafel.saetze(z).groupBy { it }.values.map { it.size })
        val dritter = punkte[79]
        assertEquals(listOf(listOf(5, 3), listOf(6, 2), listOf(1, 0)), tafel(beginn(neu, Satzbeginn.Art.SATZ), beginn(dritter, Satzbeginn.Art.SATZ)))
        assertEquals(listOf(listOf(5, 3), listOf(7, 5), listOf(1, 0)), tafel(beginn(neu, Satzbeginn.Art.SATZ), beginn(dritter, Satzbeginn.Art.SATZ, listOf(7, 5))))
        // Zählt der erste Punkt des Satzes doch nicht, beginnt er mit dem nächsten
        val ohne = Punktetafel.zeilen(punkte, listOf(beginn(neu, Satzbeginn.Art.SATZ).copy(zaehlt = false)))
        assertEquals(listOf(null, Satzbeginn.Art.SATZ), listOf(39, 40).map { ohne[it].beginn?.art })
        assertEquals(1, Punktetafel.saetze(ohne)[40])
        // Erkennt eine neue Auswertung den Aufschlag nicht mehr, bleibt der Satzbeginn stehen
        val weg = punkte.filter { it !== neu }
        val gerettet = Punktetafel.rette(listOf(beginn(neu, Satzbeginn.Art.SATZ)), weg)
        assertEquals(listOf(5, 3), Punktetafel.tafel(Punktetafel.zeilen(weg, gerettet)).last().saetze[0])
        assertTrue(Punktetafel.datei(z).lines()[40].endsWith(";satz;;") && Punktetafel.datei(Punktetafel.zeilen(punkte, listOf(beginn(neu, Satzbeginn.Art.SATZ, listOf(6, 3))))).lines()[40].endsWith(";satz;6:3;"))
    }

    @Test
    fun `Satz geht weiter, bis der nächste von Hand beginnt`() {
        // Ohne Tiebreak bis 8:6
        val m = Match(true).apply { satz(8, 6); satz(0, 1) }
        fun tafel(p: List<Punktvorschlag>, vararg a: Angabe) = Punktetafel.tafel(Punktetafel.zeilen(p, a.toList()))
        fun saetze(p: List<Punktvorschlag>, vararg a: Angabe) = tafel(p, *a).last().let { it.saetze + listOf(it.spiele) }
        val weiter = beginn(m.punkte[60], Satzbeginn.Art.WEITER); val neu = beginn(m.punkte[70], Satzbeginn.Art.SATZ)
        assertEquals(listOf(listOf(8, 6), listOf(0, 1)), saetze(m.punkte, weiter, neu))
        assertTrue(saetze(m.punkte, neu) != listOf(listOf(8, 6), listOf(0, 1)))
        // Satzball gibt es dort nur mit einem Spiel Vorsprung
        assertEquals(listOf(69), Punktfilter(satz = 0, lagen = setOf(Lage.SATZBALL)).finde(Punktetafel.zeilen(m.punkte, listOf(weiter, neu))).filter { it >= 60 })
        // Zwei Spiele zu viel gezählt: Der Satz war bei 6:3 noch nicht aus
        val lang = Match(true).apply { satz(8, 3); satz(1, 0) }.punkte
        assertEquals(listOf(listOf(6, 3), listOf(3, 0)), saetze(lang))
        assertEquals(listOf(listOf(6, 4), listOf(1, 0)), saetze(lang, beginn(lang[45], Satzbeginn.Art.WEITER), beginn(lang[55], Satzbeginn.Art.SATZ, listOf(6, 4))))
        // Mitten im Satz sagt die Angabe nichts: Sonst nähme er kein Ende mehr, wenn sich die Zählung später ändert
        assertEquals(saetze(lang), saetze(lang, beginn(lang[20], Satzbeginn.Art.WEITER)))
    }

    @Test
    fun `Filter findet Breakbälle, Satzbälle, Druckpunkte und die längsten Ballwechsel`() {
        val z = Punktetafel.zeilen(spielMitBreak, listOf(alsAss, Angabe(30.0, Seite.HINTEN, E, favorit = true)))
        assertEquals(listOf("15:0", "15:15", "15:30", "15:40", "Spiel", "0:15"), z.map { it.stand })
        fun f(filter: Punktfilter) = filter.finde(z)
        assertEquals((0..5).toList(), f(Punktfilter()))
        assertEquals(listOf(4), f(Punktfilter(lagen = setOf(Lage.BREAKBALL))))
        assertEquals(listOf(3, 4), f(Punktfilter(lagen = setOf(Lage.DRUCK)))) // bei 15:30 und 15:40
        assertEquals(listOf(5), f(Punktfilter(aufschlaeger = 0)))
        assertEquals(listOf(0, 5), f(Punktfilter(gewinner = 1)))
        assertEquals(listOf(0, 2, 4, 5), f(Punktfilter(eroeffnungen = setOf(Eroeffnung.ERSTER))))
        assertEquals(listOf(0, 1), f(Punktfilter(eroeffnungen = setOf(Eroeffnung.ASS, Eroeffnung.DOPPELFEHLER))))
        assertEquals(listOf(2, 3), f(Punktfilter(abSchlaege = 5)))
        assertEquals(listOf(3), f(Punktfilter(laengste = 1)))
        assertEquals(listOf(2, 3), f(Punktfilter(laengste = 2)))
        assertEquals(listOf(2), f(Punktfilter(laengste = 1, eroeffnungen = setOf(Eroeffnung.ERSTER)))) // der längste unter diesen
        assertEquals(listOf(2), f(Punktfilter(favoriten = true)))
        assertTrue(f(Punktfilter(lagen = setOf(Lage.SPIELBALL, Lage.SATZBALL))).isEmpty())
        // Steht es 4:5, ist der Breakball zugleich Satzball für den Rückschläger; bei 5:4 für den Aufschläger nicht
        assertEquals(listOf(4), Punktfilter(lagen = setOf(Lage.SATZBALL)).finde(z, listOf(5, 4)))
        assertTrue(Punktfilter(lagen = setOf(Lage.SATZBALL)).finde(z, listOf(4, 5)).isEmpty())

        val m = Match(true).apply { satz(6, 1); satz(0, 1) }
        val y = Punktetafel.zeilen(m.punkte, emptyList())
        assertEquals((35..39).toList(), Punktfilter(satz = 1).finde(y))
        assertEquals(listOf(34), Punktfilter(lagen = setOf(Lage.SATZBALL)).finde(y))
        assertEquals(7 + 1, Punktfilter(lagen = setOf(Lage.SPIELBALL, Lage.BREAKBALL)).finde(y).size) // je Spiel einer
        assertTrue(Punktfilter(satz = 1, lagen = setOf(Lage.SATZBALL)).finde(y).isEmpty())
    }

    @Test
    fun `Schläge nach Art aussuchen`() {
        fun b(t: Double, wo: Seite, rechts: Boolean? = null, volley: Boolean = false) = Ballkontakt(false, t, wo, 0.0, 0.0, rechts = rechts, volley = volley)
        val z = Punktetafel.zeilen(listOf(bis(24.0, E, 0.1, 10.0, 20.0)), emptyList())
        val ball = listOf(aufschlag(10.0, Seite.HINTEN, 150.0), aufschlag(20.0, Seite.HINTEN, 150.0), b(21.0, Seite.VORN, true), b(22.0, Seite.HINTEN, true, true), b(23.0, Seite.VORN, false), b(24.0, Seite.HINTEN))
        fun s(w: Schnitt.Schlaege, spieler: Int? = null, fehler: Boolean = true) =
            Schnitt.schlaege(z, ball, 100.0, Schnittregel(0.0, -0.5, fehler), spieler, null, w, listOf(false, true)).map { it.start }
        assertEquals(listOf(10.0, 20.0), s(Schnitt.Schlaege.AUFSCHLAG))
        assertEquals(listOf(20.0), s(Schnitt.Schlaege.AUFSCHLAG, fehler = false))
        assertEquals(listOf(21.0), s(Schnitt.Schlaege.RETURN))
        assertEquals(listOf(21.0), s(Schnitt.Schlaege.VORHAND))
        assertEquals(listOf(22.0, 23.0), s(Schnitt.Schlaege.RUECKHAND)) // der hintere ist Linkshänder
        assertEquals(listOf(22.0), s(Schnitt.Schlaege.VOLLEY, 1))
        assertTrue(s(Schnitt.Schlaege.VOLLEY, 0).isEmpty())
        val (vorn, hinten) = Statistik.aus(z, ball).spieler
        assertEquals(listOf(0, 1), listOf(vorn.volleys, hinten.volleys))
        assertEquals(listOf(Quote(), Quote(1, 1)), listOf(vorn.volleyPunkte, hinten.volleyPunkte))
    }

    @Test
    fun `Die schnellsten Schläge ohne Messfehler`() {
        val A = Schnitt.Schlaege.AUFSCHLAG; val VH = Schnitt.Schlaege.VORHAND
        /** Aufschlag von hinten, Vorhand vorn, Vorhand hinten, jeder mit Aufsprung. */
        fun wechsel(t: Double, vararg kmh: Double, aus: Boolean = false, geschaetzt: Boolean = false, flug: Double = 0.6, hoehe: Double = 1.0) = listOf(
            aufschlag(t, Seite.HINTEN, kmh[0], geschaetzt), Ballkontakt(true, t + flug, Seite.VORN, 1.0, -5.0, aus = aus),
            Ballkontakt(false, t + 2, Seite.VORN, 1.0, -12.0, kmh = kmh[1], rechts = true, hoehe = hoehe), Ballkontakt(true, t + 2.8, Seite.HINTEN, 1.0, 9.0),
            Ballkontakt(false, t + 4, Seite.HINTEN, 1.0, 12.0, kmh = kmh[2], rechts = true), Ballkontakt(true, t + 4.8, Seite.VORN, 1.0, -9.0),
        )
        fun p(t: Double, h: Haelfte) = Punktvorschlag(listOf(t), Seite.HINTEN, h, Punktende(0.02, t + 4, "Test", 3))
        val z = Punktetafel.zeilen(List(6) { p(10.0 + 20 * it, if (it % 2 == 0) E else V) }, listOf(Angabe(110.0, Seite.HINTEN, V, zaehlt = false)))
        val b = wechsel(10.0, 150.0, 90.0, 85.0) + wechsel(30.0, 210.0, 95.0, 80.0, aus = true) + wechsel(50.0, 160.0, 174.0, 88.0, geschaetzt = true, hoehe = 3.4) +
            wechsel(70.0, 196.0, 110.0, 70.0, flug = 1.7) +
            wechsel(90.0, 140.0, 80.0, 100.0).let { it.take(1) + Ballkontakt(false, 90.45, Seite.HINTEN, 1.0, 12.0, kmh = 170.0, rechts = true) + it.drop(1) } +
            wechsel(110.0, 199.0, 199.0, 199.0)
        fun f(w: Schnitt.Schlaege, n: Int = 99, wer: Int? = null, nur: List<Int>? = null, jePunkt: Boolean = false) =
            Schnellste.finde(z, b, w, n, wer, nur, jePunkt = jePunkt).map { it.kmh }
        // Nicht: im Aus, zu lange unterwegs, kein Punkt; bei 140 folgt gleich ein doppelt gezählter Schlag statt des Aufsprungs
        assertEquals(listOf(160.0, 150.0), f(A))
        // Nicht: 174 mit Treffpunkt in 3,4 m Höhe und 170 kurz nach dem eigenen Aufschlag
        assertEquals(listOf(110.0, 100.0, 95.0, 90.0, 88.0, 85.0, 80.0, 80.0, 70.0), f(VH))
        // Nach vier Punkten ist das erste Spiel vorbei und die Seiten sind gewechselt: Die 100 von hinten sind vom selben Spieler
        assertEquals(listOf(110.0, 100.0), f(VH, 2, 0))
        assertEquals(listOf(88.0, 85.0), f(VH, 2, 1))
        assertEquals(listOf(90.0, 85.0), f(VH, nur = listOf(0)))
        assertEquals(listOf(110.0, 100.0, 95.0, 90.0, 88.0), f(VH, jePunkt = true))
        assertEquals(listOf(10.0, 50.0), Schnitt.schlaege(z, b, 200.0, Schnittregel(0.0, 0.0), welche = A, schnellste = 5).map { it.start })

        fun punkte(filter: Punktfilter) = filter.finde(z, ball = b)
        assertEquals(listOf(0, 2), punkte(Punktfilter(tempo = Tempowahl(A, 5))))
        assertEquals(listOf(3, 4), punkte(Punktfilter(tempo = Tempowahl(VH, 2))))
        assertEquals(listOf(2), punkte(Punktfilter(tempo = Tempowahl(VH, 1, 1))))
        assertTrue(punkte(Punktfilter(aufschlaeger = 0, tempo = Tempowahl(A, 5))).isEmpty())
        val g = Statistik.aus(z, b).gruppen.first { it.titel == "Tempo" }.zeilen.associate { q -> q.titel to q.werte.map { it.text } }
        assertEquals(listOf(listOf("–", "~160 km/h"), listOf("110 km/h", "88 km/h"), null), listOf("Schnellster Aufschlag", "Schnellste Vorhand", "Schnellste Rückhand").map { g[it] })
    }

    @Test
    fun `Schnittfolge zählt die Ausschnitte wie das geschnittene Video`() {
        val f = Schnittfolge.aus(listOf(0.1..0.3, 1.0..1.0, 2.0..9.0), 10.0, 25)!!
        assertEquals(listOf(1..3, 10..10, 20..24), f.teile) // am Ende des Videos ist Schluss
        val bilder = f.teile.flatten()
        assertEquals(bilder.size, f.laenge)
        assertEquals(bilder, List(f.laenge) { f.bild(it) })
        assertEquals(List(f.laenge) { it }, bilder.map { f.stelle(it) })
        // Abspielen von vorn trifft jedes Bild genau einmal
        assertEquals(bilder + -1, generateSequence(1) { if (it < 0) null else f.nach(it) }.toList())
        assertEquals(listOf(0, 0, 1, 2, 2), listOf(0, 3, 4, 11, 99).map { f.teil(it) })
        assertEquals(listOf(0, 3, 4, 8), listOf(0, 7, 15, 99).map { f.stelle(it) }) // daneben: das nächste Bild danach, am Ende das letzte
        assertEquals(listOf(1, 24), listOf(-5, 99).map { f.bild(it) })
        assertEquals(listOf(0 until 25), Schnittfolge.aus(null, 10.0, 25)!!.teile)
        assertNull(Schnittfolge.aus(emptyList(), 10.0, 25))
    }

    @Test
    fun `Seitenwechsel lassen sich berichtigen`() {
        // Kein Wechsel an der erkannten Stelle: Dann geht das Spiel weiter, und danach stehen beide andersherum
        val nein = Punktetafel.zeilen(mitWechsel(true), listOf(Angabe(60.0, Seite.HINTEN, E, wechsel = false)))
        assertEquals(List(12) { 0 }, nein.map { it.werVorn })
        assertTrue(!nein[5].bestaetigt && nein[4].gewertet!!.spiel == nein[5].gewertet!!.spiel)
        // Mit einem Wechsel, den niemand sehen konnte
        val ja = Punktetafel.zeilen(mitWechsel(false), listOf(Angabe(110.0, Seite.VORN, E, wechsel = true)))
        assertEquals(List(5) { 0 } + List(5) { 1 } + List(2) { 0 }, ja.map { it.werVorn })
        assertEquals("15:0", ja[10].stand.takeIf { ja[10].gewertet!!.aufschlaeger } ?: "15:0")
        // Zu einem bestätigten Gewinner dazu
        val beides = Punktetafel.zeilen(mitWechsel(true), listOf(Angabe(60.0, Seite.HINTEN, E, Seite.VORN, wechsel = true)))
        assertTrue(beides[5].bestaetigt && beides[5].wechsel && beides[5].stand == "0:15")
    }

    private fun aufschlag(t: Double, s: Seite, kmh: Double, geschaetzt: Boolean = false) = Ballkontakt(false, t, s, 0.0, 0.0, true, kmh, geschaetzt)
    private fun schlag(t: Double, s: Seite, kmh: Double? = 80.0) = Ballkontakt(false, t, s, 0.0, 0.0, false, kmh)
    private fun aufsprung(t: Double, x: Double, y: Double) = Ballkontakt(true, t, if (y > 0) Seite.HINTEN else Seite.VORN, x, y)

    /** Hinten (Spieler 1) schlägt auf: Ass, Doppelfehler, zwei verlorene Ballwechsel, Break. Dann ein Punkt mit Aufschlag von vorn. */
    private val spielMitBreak = run {
        fun p(vorn: Double, schlaege: Int, h: Haelfte, vararg t: Double, s: Seite = Seite.HINTEN) =
            Punktvorschlag(t.toList(), s, h, Punktende(vorn, t.last() + schlaege - 1, "Test", schlaege))
        listOf(p(0.02, 1, E, 10.0), p(0.98, 1, V, 20.0, 26.0), p(0.98, 5, E, 30.0), p(0.98, 10, V, 40.0, 46.0), p(0.98, 3, E, 60.0), p(0.02, 1, E, 70.0, s = Seite.VORN))
    }
    /** Ein Ass zählt erst, wenn der Nutzer es angibt. */
    private val alsAss = Angabe(10.0, Seite.HINTEN, E, Seite.HINTEN, winner = true)
    private val baelle = listOf(
        aufschlag(10.0, Seite.HINTEN, 150.0), aufsprung(10.6, 1.3, -5.0),
        aufschlag(20.0, Seite.HINTEN, 180.0, true), aufschlag(26.0, Seite.HINTEN, 110.0), aufsprung(26.7, -2.0, -7.0),
        aufschlag(30.0, Seite.HINTEN, 140.0), aufsprung(30.6, 3.9, -6.9), schlag(31.0, Seite.VORN), schlag(32.0, Seite.HINTEN, 90.0), schlag(33.0, Seite.VORN, null),
        schlag(34.0, Seite.HINTEN, 100.0), schlag(35.5, Seite.VORN, 200.0), // nach dem Punkt
        aufschlag(46.0, Seite.HINTEN, 100.0), schlag(47.0, Seite.VORN), aufsprung(47.5, 0.0, 5.0),
    )

    @Test
    fun `Statistik je Spieler`() {
        assertEquals(listOf(0, 0), Statistik.aus(Punktetafel.zeilen(spielMitBreak, emptyList()), baelle).spieler.map { it.asse })
        val z = Punktetafel.zeilen(spielMitBreak, listOf(alsAss))
        val s = Statistik.aus(z, baelle)
        val (a, b) = s.spieler
        assertEquals(listOf(0, 1), s.spieler.map { it.asse })
        assertEquals(listOf(0, 1), s.spieler.map { it.doppelfehler })
        assertEquals(listOf(Quote(3, 5), Quote(1, 3), Quote(0, 2), Quote(0, 1), Quote(0, 1)), listOf(b.ersterDrin, b.punkteErster, b.punkteZweiter, b.breakAbgewehrt, b.aufschlagspiele))
        assertEquals(listOf(Quote(1, 1), Quote(0, 1), Quote(0, 0), Quote(2, 3), Quote(2, 2)), listOf(a.ersterDrin, a.punkteErster, a.punkteZweiter, a.returnErster, a.returnZweiter))
        assertEquals(Quote(1, 1), a.breakGenutzt)
        assertEquals(listOf(Quote(4, 6), Quote(2, 6)), s.spieler.map { it.punkte })
        assertEquals(listOf(4, 1), s.spieler.map { it.serie })
        // Der letzte Punkt endet angeblich mit einem einzelnen Aufschlag im Aus: Das kann nicht stimmen, die Länge ist unbekannt
        assertEquals(listOf(Quote(2, 3), Quote(1, 1), Quote(1, 1)), a.laengen.toList())
        assertEquals(10, s.laengster)
        // Nur Aufschläge, mit denen gespielt wurde: ohne den Fehler mit 180 und den Doppelfehler mit 110
        assertEquals(listOf(145.0, 100.0), listOf(b.tempoErster.mittel, b.tempoZweiter.mittel))
        assertEquals(150.0, b.schnellste[Schnitt.Schlaege.AUFSCHLAG]?.kmh)
        assertEquals(95.0, b.tempoSchlaege.mittel!!, 1e-9)
        assertEquals(80.0, a.tempoSchlaege.mittel!!, 1e-9)
        val zeile = s.gruppen.first().zeilen.first { it.titel == "1. Aufschlag im Feld" }
        assertEquals(listOf("100 % 1/1", "60 % 3/5"), zeile.werte.map { "${it.text} ${it.zusatz}" })
        assertTrue(zeile.besser(0) && !zeile.besser(1))
        assertTrue(s.text(listOf(1 to "Anna", 0 to "Ben")).startsWith("Statistik: Anna | Ben\n6 Punkte, davon 1 unsicher · längster Ballwechsel 10 Schläge\n\nAufschlag\n  Asse: 1 | 0\n  Doppelfehler: 1 | 0"))
    }

    @Test
    fun `Abschlaghöhe wie in Python`() {
        val zeilen = vorlage("abschlag").map { it.split("|") }
        val paare = zeilen.map { (kopf, spur, soll) ->
            val w = kopf.split(" ").map { it.toDouble() }.toDoubleArray(); val p = punkte(spur)
            val k = Kamera(w[0], w.copyOfRange(1, 10), w.copyOfRange(10, 13), 1920, 1080)
            val seite = if (w[15] > 0) Seite.HINTEN else Seite.VORN
            fun hoehe(u: (Int) -> DoubleArray, linse: Linse = Linse(0.0, 0.0, 1920, 1080), lagen: List<DoubleArray>? = null) =
                Abschlaghoehe.aus(DoubleArray(p.size) { u(it)[0] }, DoubleArray(p.size) { u(it)[1] }, w[13], k, linse, lagen, w[14], seite)
            val ist = hoehe({ p[it] })
            // Mit Verzeichnung und gedrehter Kamera sieht das Bild anders aus, die Höhe bleibt
            val linse = Linse(-0.05, 0.01, 1920, 1080); val lagen = List(p.size) { doubleArrayOf(0.004, -0.003 + 1e-5 * it, 0.002) }
            val anders = hoehe({ i -> if (p[i][0].isNaN()) p[i] else Drehung.punkt(p[i][0], p[i][1], Drehung.matrix(lagen[i]), k.f, 1920, 1080).let { linse.verzerre(it[0], it[1]) } }, linse, lagen)
            assertEquals(ist ?: Double.NaN, anders ?: Double.NaN, 2e-3)
            zahl(soll) to (ist ?: Double.NaN)
        }
        for ((soll, ist) in paare) assertEquals(soll, ist, 2e-4)
        assertEquals(36, paare.size)
        assertTrue(paare.count { it.first.isNaN() } in 3..18)
    }

    @Test
    fun `Mittlere Abschlaghöhe je Spieler`() {
        fun mit(vararg hoehen: Pair<Double, Double>) = Statistik.aus(Punktetafel.zeilen(spielMitBreak, emptyList()), baelle.map { b ->
            Ballkontakt(b.aufsprung, b.t, b.seite, b.x, b.y, b.aufschlag, b.kmh, abschlaghoehe = hoehen.toMap()[b.t])
        })
        fun zeile(s: Statistik) = s.gruppen.first { it.titel == "Aufschlag" }.zeilen.firstOrNull { it.titel == "Mittlere Abschlaghöhe" }
        assertNull(zeile(mit())) // nirgends messbar
        // Auch der Fehler bei 20 s zählt mit; der eine Ausreißer nach unten ändert wenig
        val s = mit(10.0 to 2.74, 20.0 to 2.71, 26.0 to 2.05, 30.0 to 2.78, 46.0 to 2.8)
        assertEquals(listOf(null, 2.74), s.spieler.map { it.abschlaghoehe })
        val z = zeile(s)!!
        assertEquals(listOf("–", "2,7 m"), z.werte.map { it.text })
        assertTrue(!z.besser(0) && !z.besser(1))
        assertEquals("~2,8 m", zeile(mit(10.0 to 2.84))!!.werte[1].text) // aus einem einzigen
        assertTrue("Mittlere Abschlaghöhe" !in s.kurz.map { it.titel })
    }

    /** winner: wie sicher es ein Winner war, wenn vorn oder hinten gewonnen hat. */
    private fun ende(t: Double, h: Haelfte, vorn: Double, winnerVorn: Double, winnerHinten: Double, s: Seite = Seite.HINTEN, schlaege: Int = 5) =
        Punktvorschlag(listOf(t), s, h, Punktende(vorn, Ausgang(t + 4, "falls vorn", schlaege, winnerVorn), Ausgang(t + 6, "falls hinten", schlaege, winnerHinten)))

    @Test
    fun `Winner und Fehler je Spieler`() {
        // Hinten (Spieler 1) schlägt auf: Winner hinten, Fehler vorn, Ball von vorn kommt nicht zurück, Fehler hinten, Aufschlag kommt nicht zurück
        val p = listOf(ende(10.0, E, 0.02, 0.9, 0.8), ende(20.0, V, 0.02, 0.9, 0.1), ende(30.0, E, 0.98, 0.9, 0.1), ende(40.0, V, 0.98, 0.1, 0.9), ende(50.0, E, 0.02, 0.1, 0.9, schlaege = 1))
        fun zeilen(vararg a: Angabe) = Punktetafel.zeilen(p, a.toList())
        val W = Abschluss.WINNER; val F = Abschluss.FEHLER
        assertEquals(listOf(W, F, null, F, null), zeilen().map { it.abschluss })
        val s = Statistik.aus(zeilen(), emptyList())
        assertEquals(listOf(0, 1), s.spieler.map { it.winner })
        assertEquals(listOf(1, 1), s.spieler.map { it.fehler })
        assertEquals("5 Punkte, davon 1 unsicher · 2 mal offen, ob Winner oder Fehler · längster Ballwechsel 5 Schläge", s.kopf)
        val zeile = s.gruppen.first { it.titel == "Punkte" }.zeilen.last()
        assertEquals("Fehler (ohne Doppelfehler)", zeile.titel)
        // Der Nutzer sagt es: Der letzte war ein Ass oder ein Fehler beim Return, und der dritte ist auch klar
        assertEquals(Abschluss.ASS to 1, zeilen(Angabe(50.0, Seite.HINTEN, E, Seite.HINTEN, winner = true)).last().run { abschluss to schlaege })
        val z = zeilen(Angabe(30.0, Seite.HINTEN, E, Seite.VORN, winner = true), Angabe(50.0, Seite.HINTEN, E, Seite.HINTEN, winner = false))
        assertEquals(listOf(W, F, W, F, F), z.map { it.abschluss })
        assertEquals(listOf(5, 5, 5, 5, 2), z.map { it.schlaege })
        assertEquals(listOf(1 to 2, 1 to 1), Statistik.aus(z, emptyList()).run { spieler.map { it.winner to it.fehler } })
        // Gewann doch der andere, gilt auch der Grund für ihn
        val anders = zeilen(Angabe(10.0, Seite.HINTEN, E, Seite.VORN), Angabe(40.0, Seite.HINTEN, V, Seite.HINTEN))
        assertEquals(listOf("falls vorn" to 14.0, "falls hinten" to 46.0), listOf(anders[0], anders[3]).map { it.ausgang.grund to it.ausgang.t })
        assertEquals(listOf(null, W), listOf(anders[0], anders[3]).map { it.abschluss })
        assertEquals(listOf(0), Punktfilter(abschluesse = setOf(W)).finde(zeilen()))
        assertEquals(listOf(1), Punktfilter(abschluesse = setOf(F), gewinner = 1).finde(zeilen()))
        assertTrue(Punktetafel.datei(z).lines()[3].endsWith(";winner;1;0.00;0;;;;"))
    }

    @Test
    fun `Doppelfehler ist kein Winner des Rückschlägers`() {
        val p = listOf(Punktvorschlag(listOf(10.0, 20.0), Seite.HINTEN, E, Punktende(0.98, Ausgang(20.0, "Fehler hinten: aus", 1, 0.02), Ausgang(20.0, "", 1, 0.9))))
        assertEquals(Abschluss.DOPPELFEHLER, Punktetafel.zeilen(p, emptyList()).single().abschluss)
        assertEquals(Abschluss.WINNER, Punktetafel.zeilen(p, listOf(Angabe(10.0, Seite.HINTEN, E, Seite.VORN, winner = true))).single().abschluss)
        // Auswertung einer älteren Fassung: Das Ende ist nicht bekannt
        val alt = Punktetafel.zeilen(listOf(Punktvorschlag(listOf(10.0), Seite.HINTEN, E, Punktende(0.02, 14.0, "Fehler vorn: aus", 4))), emptyList())
        assertEquals(null to 4, alt.single().run { abschluss to schlaege })
        assertTrue("Winner" !in Statistik.aus(alt, emptyList()).text(listOf(0 to "A", 1 to "B")))
    }

    @Test
    fun `Mittleres Tempo geht auf, und nur klare Unterschiede sind hervorgehoben`() {
        // Ein langer Ballwechsel: vorn schlägt zweimal Vorhand, einmal Rückhand und zweimal unerkannt, hinten nur unerkannt
        fun ballwechsel(vorn: List<Double>, hinten: Double): Statistik {
            val arten = listOf(true, true, false, null, null)
            val ball = ArrayList<Ballkontakt>()
            ball += aufschlag(10.0, Seite.HINTEN, 120.0)
            for ((i, kmh) in vorn.withIndex()) {
                ball += Ballkontakt(false, 11.0 + 2 * i, Seite.VORN, 0.0, 0.0, false, kmh, rechts = arten[i])
                ball += schlag(12.0 + 2 * i, Seite.HINTEN, hinten + i)
            }
            val punkt = Punktvorschlag(listOf(10.0), Seite.HINTEN, E, Punktende(0.98, 20.0, "Test", 11))
            return Statistik.aus(Punktetafel.zeilen(listOf(punkt), emptyList()), ball)
        }
        val s = ballwechsel(listOf(100.0, 90.0, 80.0, 60.0, 70.0), 78.0)
        val (a, b) = s.spieler
        assertEquals(listOf(80.0, 95.0, 80.0, 65.0), listOf(a.tempoSchlaege, a.tempoVorhand, a.tempoRueckhand, a.tempoOffen).map { it.mittel })
        assertEquals(listOf(5, 2, 1, 2), listOf(a.tempoSchlaege, a.tempoVorhand, a.tempoRueckhand, a.tempoOffen).map { it.anzahl })
        assertEquals(b.tempoSchlaege.mittel, b.tempoOffen.mittel)
        fun zeile(q: Statistik, titel: String) = q.gruppen.flatMap { it.zeilen }.first { it.titel == titel }
        assertEquals(listOf("40 % 2/5", "–"), zeile(s, "Art nicht erkannt").werte.map { "${it.text} ${it.zusatz}".trim() })
        // Gleich viel; danach streuen die Schläge zu sehr für den Unterschied; danach ist er klar
        for ((q, besser) in listOf(s to null, ballwechsel(listOf(100.0, 90.0, 80.0, 60.0, 70.0), 74.0) to null, ballwechsel(listOf(100.0, 101.0, 99.0, 98.0, 102.0), 74.0) to 0)) {
            val z = zeile(q, "Schläge im Ballwechsel Ø")
            assertEquals(besser, (0..1).firstOrNull { z.besser(it) })
        }
        assertTrue(zeile(s, "1. Aufschlag Ø").run { !besser(0) && !besser(1) }) // nur einer hat aufgeschlagen
    }

    @Test
    fun `Aufschlagorte vom Aufschläger aus gesehen`() {
        val o = Statistik.aus(Punktetafel.zeilen(spielMitBreak, emptyList()), baelle).spieler[1].orte
        assertEquals(listOf(10.0, 26.0, 30.0), o.map { it.t }) // bei 20 und 46 s ist kein Aufsprung im Aufschlagfeld zu sehen
        assertEquals(listOf(-1.3 to 5.0, 2.0 to 7.0, -3.9 to 6.4), o.map { it.x to it.y }) // der dritte war drin, also gilt die Linie
        assertEquals(listOf(Zone.MITTE, Zone.KOERPER, Zone.AUSSEN), o.map { it.zone })
        assertEquals(listOf(false, true, false), o.map { it.zweiter })
        assertEquals(listOf(true, false, true), o.map { it.drin })
        assertEquals(listOf(true, false, false), o.map { it.gewonnen })
        val vorn = Statistik.aus(Punktetafel.zeilen(listOf(vorschlag(10.0, V, 0.9, Seite.VORN)), emptyList()), listOf(aufschlag(10.0, Seite.VORN, 120.0), aufsprung(10.6, 3.0, 5.0)))
        assertEquals(listOf(3.0 to 5.0), vorn.spieler[0].orte.map { it.x to it.y })
    }

    @Test
    fun `Statistik folgt den Angaben des Nutzers`() {
        fun mit(vararg a: Angabe) = Statistik.aus(Punktetafel.zeilen(spielMitBreak, a.toList()), baelle).spieler[1]
        // Netzroller wiederholt: Der zweite Versuch war noch einmal ein erster Aufschlag
        val netz = mit(Angabe(40.0, Seite.HINTEN, V, zweiter = false))
        assertEquals(listOf(Quote(4, 5), Quote(1, 4), Quote(0, 1)), listOf(netz.ersterDrin, netz.punkteErster, netz.punkteZweiter))
        // Das Ass war keins
        fun ass(vararg a: Angabe) = Statistik.aus(Punktetafel.zeilen(spielMitBreak.take(1), a.toList()), baelle).spieler[1].run { listOf(asse, laengen[0], punkte) }
        assertEquals(listOf(1, Quote(1, 1), Quote(1, 1)), ass(alsAss))
        assertEquals(listOf(0, Quote(1, 1), Quote(1, 1)), ass()) // vermutlich ein Fehler beim Return
        assertEquals(listOf(0, Quote(0, 0), Quote(0, 1)), ass(Angabe(10.0, Seite.HINTEN, E, Seite.VORN)))
        // Zählt nicht; von Hand hinzugefügt, der Aufschlag davor ist unbekannt
        assertEquals(0, mit(Angabe(20.0, Seite.HINTEN, V, zaehlt = false)).doppelfehler)
        val eigen = Statistik.aus(Punktetafel.zeilen(emptyList(), listOf(Angabe(15.0, Seite.HINTEN, E, Seite.HINTEN, eigen = true))), baelle).spieler[1]
        assertEquals(listOf(Quote(0, 0), Quote(1, 1), Quote(0, 0)), listOf(eigen.ersterDrin, eigen.punkte, eigen.laengen[0]))
        val nichts = Statistik.aus(emptyList(), emptyList())
        assertEquals(0, nichts.punkte)
        assertTrue(nichts.gruppen.flatMap { it.zeilen }.none { z -> z.besser(0) || z.besser(1) })
    }

    @Test
    fun `Schlagorte vom Schläger aus gesehen`() {
        fun s(t: Double, x: Double, y: Double) = Ballkontakt(false, t, if (y > 0) Seite.HINTEN else Seite.VORN, x, y, kmh = 80.0)
        fun aus(t: Double, x: Double, y: Double) = Ballkontakt(true, t, if (y > 0) Seite.HINTEN else Seite.VORN, x, y, aus = true)
        // Hinten schlägt auf. Vorn: Return angeblich im Aus, aber es ging weiter; zuletzt ein Ball ins Aus
        val punkt = listOf(bis(14.0, E, 0.02, 10.0))
        val ball = listOf(aufschlag(10.0, Seite.HINTEN, 150.0), aufsprung(10.6, 1.3, -5.0), s(11.0, 2.0, -12.5), aus(12.0, 4.3, 8.0), s(12.5, 3.0, 13.0), aufsprung(13.4, -1.0, -9.0),
            s(14.0, -2.0, -11.0), aus(15.0, 0.5, 12.5), s(20.0, 1.0, 12.0), aufsprung(20.8, 1.0, -3.0))
        val (vorn, hinten) = Statistik.aus(Punktetafel.zeilen(punkt, emptyList()), ball).spieler
        fun orte(l: List<Schlagort>) = l.map { listOf(it.t, it.x, it.y, it.drin, it.gewonnen) }
        assertEquals(listOf(listOf(11.0, 2.0, -12.5, true, false), listOf(14.0, -2.0, -11.0, false, false)), orte(vorn.position))
        assertEquals(listOf(listOf(11.0, 4.3, 8.0, true, false), listOf(14.0, 0.5, 12.5, false, false)), orte(vorn.platzierung))
        assertEquals(listOf(listOf(12.5, -3.0, -13.0, true, true)), orte(hinten.position)) // von hinten gesehen; der Schlag bei 20 s war nach dem Punkt
        assertEquals(listOf(listOf(12.5, 1.0, 9.0, true, true)), orte(hinten.platzierung))
        assertEquals(listOf(2, 1), listOf(vorn.schlaege, hinten.schlaege))
    }

    @Test
    fun `Vorhand und Rückhand je Spieler, auch nach dem Seitenwechsel und für Linkshänder`() {
        assertEquals(listOf(Schlagart.VORHAND, Schlagart.RUECKHAND, Schlagart.RUECKHAND, Schlagart.VORHAND), listOf(true to false, true to true, false to false, false to true).map { (r, l) -> Schlagart.aus(r, null, l) })
        assertEquals(null, Schlagart.aus(null, null, true))
        fun s(t: Double, wo: Seite, rechts: Boolean?, kmh: Double) = Ballkontakt(false, t, wo, 1.0, if (wo == Seite.VORN) -12.0 else 12.0, kmh = kmh, rechts = rechts)
        val punkte = listOf(bis(14.0, E, 0.02, 10.0), bis(34.0, V, 0.02, 30.0))
        val ball = listOf(aufschlag(10.0, Seite.HINTEN, 150.0), s(11.0, Seite.VORN, true, 80.0), s(12.0, Seite.HINTEN, true, 90.0), s(13.0, Seite.VORN, false, 60.0), s(14.0, Seite.HINTEN, null, 70.0),
            aufschlag(30.0, Seite.HINTEN, 150.0), s(31.0, Seite.VORN, true, 100.0), aufsprung(31.8, 0.0, 9.0), s(34.0, Seite.HINTEN, false, 50.0))
        val gewechselt = Punktetafel.zeilen(punkte, listOf(Angabe(30.0, Seite.HINTEN, V, wechsel = true)))
        val (a, b) = Statistik.aus(gewechselt, ball, listOf(false, true)).spieler // Spieler 1 ist Linkshänder und steht erst hinten, dann vorn
        assertEquals(listOf(Quote(1, 3), Quote(0, 2)), listOf(a.vorhand, b.vorhand))
        assertEquals(listOf(80.0, 55.0, null, 95.0), listOf(a.tempoVorhand, a.tempoRueckhand, b.tempoVorhand, b.tempoRueckhand).map { it.mittel })
        assertEquals(listOf(Schlagart.RUECKHAND, null, Schlagart.RUECKHAND), b.position.map { it.art })
        val anteil = Statistik.aus(gewechselt, ball, listOf(false, true)).gruppen.last().zeilen
        assertEquals(listOf("Vorhand 33 % 1/3 0 % 0/2", "Rückhand 67 % 2/3 100 % 2/2", "Art nicht erkannt 0 % 0/3 33 % 1/3"), anteil.map { z -> z.titel + z.werte.joinToString("") { " ${it.text} ${it.zusatz}" } })
        assertTrue(anteil.none { it.besser(0) || it.besser(1) }) // mehr Vorhände sind weder gut noch schlecht
        assertEquals(listOf(Schlagart.RUECKHAND), b.platzierung.map { it.art })
        assertEquals(listOf(Quote(1, 3), Quote(2, 2)), Statistik.aus(gewechselt, ball).spieler.map { it.vorhand }) // beide Rechtshänder
    }

    @Test
    fun `Schnitt nach Wunsch`() {
        val punkte = listOf(bis(23.0, E, 0.9, 10.0, 20.0), bis(50.0, V, 0.9, 50.0))
        val ball = listOf(schlag(10.0, Seite.HINTEN), schlag(12.0, Seite.VORN), schlag(20.0, Seite.HINTEN), aufsprung(20.6, 1.0, -5.0), schlag(21.0, Seite.VORN), schlag(23.0, Seite.HINTEN),
            schlag(50.0, Seite.HINTEN), aufsprung(50.7, 1.0, -5.0))
        val z = Punktetafel.zeilen(punkte, listOf(Angabe(50.0, Seite.HINTEN, V, favorit = true)))
        assertEquals(listOf(false, true), z.map { it.favorit })
        fun teile(r: Schnittregel, nur: List<Int>? = null) = Schnitt.ohnePausen(z, ball, 100.0, r, nur)
        assertEquals(listOf(10.0..10.5, 20.0..24.0, 50.0..51.0), teile(Schnittregel(0.0, 0.0)))
        assertEquals(listOf(19.0..26.0, 49.0..53.0), teile(Schnittregel(1.0, 2.0, fehlaufschlaege = false)))
        assertEquals(listOf(48.0..53.0), teile(Schnittregel(), listOf(1)))
        assertTrue(teile(Schnittregel(), emptyList()).isEmpty())

        // Schlag für Schlag: bis zum Aufsprung oder zum Rückschlag, sonst höchstens 2 s; der zugespielte Ball bei 12 s fehlt
        fun s(r: Schnittregel, spieler: Int? = null, nur: List<Int>? = null) = Schnitt.schlaege(z, ball, 100.0, r, spieler, nur)
        assertEquals(listOf(10.0..12.0, 20.0..20.6, 21.0..25.0, 50.0..50.7), s(Schnittregel(0.0, 0.0)))
        assertEquals(listOf(20.0..20.6, 23.0..25.0, 50.0..50.7), s(Schnittregel(0.0, 0.0, fehlaufschlaege = false), spieler = 1))
        assertEquals(listOf(20.0..24.0), s(Schnittregel(1.0, 1.0), spieler = 0))
        assertEquals(listOf(49.0..51.7), s(Schnittregel(1.0, 1.0), nur = listOf(1)))
    }

    @Test
    fun `Kurzvideo aus den besten Szenen`() {
        // Punkt k beginnt bei 100 k. Schläge alle 2 s, der Aufsprung je 0,7 s danach; der erste Schlag ist der Aufschlag von hinten
        fun punkt(k: Int, n: Int) = Punktvorschlag(listOf(100.0 * k), Seite.HINTEN, if (k % 2 == 1) E else V, Punktende(0.02, 100.0 * k + 2 * (n - 1), "Test", n))
        fun ball(k: Int, n: Int, kmh: Double, vorhand: Double? = null, rueckhand: Double? = null, knapp: Boolean = false) = (0 until n).flatMap { i ->
            val t = 100.0 * k + 2 * i; val hinten = i % 2 == 0
            val v = when (i) { 0 -> kmh; 1 -> vorhand; 2 -> rueckhand; else -> null }
            listOf(Ballkontakt(false, t, if (hinten) Seite.HINTEN else Seite.VORN, 1.0, if (hinten) 12.0 else -12.0, i == 0, v, rechts = if (i == 1) true else if (i == 2) false else null, hoehe = 1.0),
                Ballkontakt(true, t + 0.7, if (hinten) Seite.VORN else Seite.HINTEN, 1.0, if (hinten) -5.0 else 9.0, knapp = knapp && i == n - 1))
        }
        val laengen = listOf(4, 21, 3, 9, 5, 4)
        val p = laengen.mapIndexed { k, n -> punkt(k + 1, n) }
        val b = ball(1, 4, 150.0, vorhand = 120.0) + ball(2, 21, 140.0) + ball(3, 3, 180.0) + ball(4, 9, 130.0) + ball(5, 5, 120.0, rueckhand = 110.0) + ball(6, 4, 125.0, knapp = true)
        fun video(vararg a: Angabe, ball: List<Ballkontakt> = b) = Kurzvideo(Punktetafel.zeilen(p, a.toList()), ball, 1000.0, weiter = 2.0)
        fun Kurzplan.punkte() = szenen.associate { it.anlass to it.zeile + 1 }
        fun geprueft(q: Kurzplan, hoechstens: Double) = q.also {
            assertTrue("${it.dauer}", it.dauer <= hoechstens + 1e-9)
            assertTrue(it.teile.zipWithNext().all { (x, y) -> x.endInclusive < y.start })
            for (s in it.szenen) assertTrue(it.teile.any { t -> s.teil.start >= t.start && s.teil.endInclusive <= t.endInclusive })
        }

        val lang = geprueft(video().plane(90.0), 90.0)
        assertEquals(mapOf(Anlass.LAENGSTER to 2, Anlass.AUFSCHLAG to 3, Anlass.KNAPP to 6, Anlass.ZWEITER to 4, Anlass.VORHAND to 1, Anlass.RUECKHAND to 5), lang.punkte())
        assertEquals(listOf(200.0), lang.szenen.filter { it.anlass == Anlass.LAENGSTER }.map { it.teil.endInclusive - 42 }) // das Ende ist immer dabei
        assertTrue(lang.szenen.first { it.anlass == Anlass.LAENGSTER }.run { !ganz && dauer <= Kurzvideo.LANG + 2 })
        assertTrue(video().plane(100.0).szenen.first { it.anlass == Anlass.LAENGSTER }.run { !ganz && dauer > Kurzvideo.LANG + 2 }) // länger, weil noch Platz war
        // Die Animation läuft nach dem Aufsprung, solange dieser Punkt zu sehen ist
        val (stelle, nach) = lang.animationen.single()
        assertEquals(606.7, b[stelle].t, 1e-9)
        assertTrue(nach > 606.7 && lang.teile.any { nach in it })

        // In einer Minute passen der zweitlängste und die Rückhand nicht mehr
        val kurz = geprueft(video().plane(60.0), 60.0)
        assertEquals(setOf(Anlass.LAENGSTER, Anlass.AUFSCHLAG, Anlass.KNAPP, Anlass.VORHAND), kurz.punkte().keys)
        assertEquals(listOf(Anlass.ZWEITER, Anlass.RUECKHAND), kurz.auswahl.filter { !it.dabei }.map { it.szene.anlass })

        // Ein Highlight ersetzt den zweitlängsten
        val mit = geprueft(video(Angabe(500.0, Seite.HINTEN, E, favorit = true)).plane(90.0), 90.0)
        assertEquals(5, mit.punkte()[Anlass.HIGHLIGHT])
        assertFalse(Anlass.ZWEITER in mit.punkte())

        // Tauschen: Alles andere bleibt genau, wie es war, nur die Zeit ändert sich
        fun List<Szenenwahl>.mit(a: Anlass, tu: (Szenenwahl) -> Szenenwahl) = map { if (it.szene.anlass == a) tu(it) else it }
        fun Kurzvideo.getauscht(q: Kurzplan, a: Anlass) = stelleZusammen(q.auswahl.mit(a) { it.copy(szene = naechste(q.auswahl, a)!!) }, q.titel)
        fun Kurzplan.ohne(a: Anlass) = auswahl.filter { it.szene.anlass != a }
        assertNull(video().naechste(lang.auswahl, Anlass.AUFSCHLAG)) // Hier sind alle sechs Punkte schon dabei
        val luft = video().stelleZusammen(lang.auswahl.mit(Anlass.VORHAND) { it.copy(dabei = false) }.mit(Anlass.RUECKHAND) { it.copy(dabei = false) })
        val anders = video().getauscht(luft, Anlass.AUFSCHLAG)
        assertEquals(listOf(3, 1), listOf(luft, anders).map { it.punkte()[Anlass.AUFSCHLAG] })
        assertEquals(luft.ohne(Anlass.AUFSCHLAG), anders.ohne(Anlass.AUFSCHLAG))
        // Der längste Ballwechsel: Der zweitlängste ist schon dabei, also kommt der dritte. Einmal rundherum ist es wieder der erste
        val dritter = video().getauscht(luft, Anlass.LAENGSTER)
        assertEquals(listOf(5, 4), listOf(Anlass.LAENGSTER, Anlass.ZWEITER).map { dritter.punkte()[it] })
        assertEquals("Langer Ballwechsel", dritter.szenen.first { it.anlass == Anlass.LAENGSTER }.titel)
        assertEquals(2, generateSequence(luft) { video().getauscht(it, Anlass.LAENGSTER) }.drop(1).map { it.punkte()[Anlass.LAENGSTER] }.take(5).toList().last { it == 2 })
        assertNull(video().naechste(lang.auswahl, Anlass.KNAPP)) // davon gibt es nur einen
        // Abwählen und dazunehmen, wenn es dann auch länger wird als gewünscht
        assertEquals(kurz.punkte() - Anlass.LAENGSTER, video().stelleZusammen(kurz.auswahl.mit(Anlass.LAENGSTER) { it.copy(dabei = false) }).punkte())
        assertTrue(video().stelleZusammen(kurz.auswahl.map { it.copy(dabei = true) }).run { dauer > 60 && szenen.size == 6 })
        // Neuer Vorschlag mit anderer Länge: Worüber der Nutzer entschieden hat, das bleibt
        val fest = anders.auswahl.filter { it.szene.anlass == Anlass.AUFSCHLAG } + lang.auswahl.first { it.szene.anlass == Anlass.LAENGSTER }.copy(dabei = false)
        video().plane(60.0, fest).let { q -> assertEquals(1, q.punkte()[Anlass.AUFSCHLAG]); assertFalse(Anlass.LAENGSTER in q.punkte()); assertEquals(4, q.punkte()[Anlass.ZWEITER]) }

        // Titel zählen mit: je Teil einer. Wer eine nächstbeste nimmt, bekommt keinen falschen Titel
        val titel = geprueft(video().plane(120.0, titel = TITEL), 120.0)
        assertEquals(titel.teile.sumOf { it.endInclusive - it.start } + KnapperBall.DAUER + titel.teile.size * TITEL, titel.dauer, 1e-9)
        assertEquals(titel.szenen.sortedBy { it.teil.start }.map { listOf(it.anlass) }, titel.gruppen.map { g -> g.map { it.anlass } }) // hier liegt jede Szene für sich
        assertEquals(listOf("Schnellste Vorhand", "Längster Ballwechsel", "Härtester Aufschlag", "Zweitlängster Ballwechsel", "Schnellste Rückhand", "Knapper Ball"), titel.gruppen.map { it.first().titel })
        assertEquals("Harter Aufschlag", anders.szenen.first { it.anlass == Anlass.AUFSCHLAG }.titel)
        // Ohne den zweitlängsten ist beim Tauschen er der nächste, und so heißt er dann auch
        video().getauscht(video().stelleZusammen(luft.auswahl.mit(Anlass.ZWEITER) { it.copy(dabei = false) }), Anlass.LAENGSTER).let { assertEquals("Zweitlängster Ballwechsel", it.szenen.first { x -> x.anlass == Anlass.LAENGSTER }.titel) }
        // Zwei Szenen im selben Punkt: ein Teil, ein Titel, das Wichtigere zuerst
        val eins = video(ball = b.map { if (it.t == 302.0) Ballkontakt(false, it.t, it.seite, it.x, it.y, false, 160.0, rechts = true, hoehe = 1.0) else it }).plane(90.0, titel = TITEL)
        assertEquals(listOf(Anlass.AUFSCHLAG, Anlass.VORHAND), eins.gruppen.single { it.size > 1 }.map { it.anlass })

        // Zeitlupe: der Aufschlag und der Schlag, der einen Ballwechsel gewann, jeweils nach der Szene; ein Fehler nicht
        assertTrue(titel.zeitlupen.isEmpty())
        fun langsam(winner: Boolean, laenge: Double = 90.0) = geprueft(video(Angabe(200.0, Seite.HINTEN, E, winner = winner)).plane(laenge, titel = TITEL, zeitlupe = true), laenge)
        val gewonnen = langsam(true); val vergeben = langsam(false)
        assertEquals(gewonnen.teile.sumOf { it.endInclusive - it.start + TITEL } + KnapperBall.DAUER + gewonnen.zeitlupen.sumOf { it.first.dauer(30.0) }, gewonnen.dauer, 1e-9)
        gewonnen.zeitlupen.first { it.first.schlag == 240.0 }.let { (l, ab) ->
            assertEquals(listOf(239.7, 241.1), listOf(l.von, l.bis).map { Math.round(it * 10) / 10.0 })
            assertTrue(ab > l.bis && gewonnen.teile.any { ab in it })
            assertEquals(2 * (l.bis - l.von), l.dauer(30.0), 1e-9) // halb so schnell; mit 120 Bildern je Sekunde ein Drittel
            assertEquals(3 * (l.bis - l.von), l.dauer(120.0), 1e-9)
        }
        assertTrue(gewonnen.zeitlupen.any { it.first.schlag == 300.0 } && vergeben.zeitlupen.none { it.first.schlag == 240.0 })
        assertEquals(gewonnen.zeitlupen.size, gewonnen.zeitlupen.map { it.first.schlag }.distinct().size)
        assertEquals(kurz.punkte().keys - Anlass.VORHAND - Anlass.RUECKHAND, langsam(true, 60.0).punkte().keys - Anlass.VORHAND - Anlass.RUECKHAND) // nur Füller dürfen weichen
        // Auf Wunsch gibt es sie zu jedem Schlag, auch zu dem Fehler, der den längsten Ballwechsel beendete, und auf Wunsch zu keinem
        video(Angabe(200.0, Seite.HINTEN, E, winner = false)).let { v ->
            val mitFehler = v.stelleZusammen(vergeben.auswahl.mit(Anlass.LAENGSTER) { it.copy(langsam = true) }, titel = TITEL)
            assertEquals(vergeben.zeitlupen.map { it.first.schlag } + 240.0, mitFehler.zeitlupen.map { it.first.schlag }.sortedBy { it == 240.0 })
            assertEquals(vergeben.dauer + 2 * 1.4, mitFehler.dauer, 0.11)
            assertTrue(v.stelleZusammen(vergeben.auswahl.map { it.copy(langsam = false) }).zeitlupen.isEmpty())
        }

        // Auch um einen einzelnen Schlag ist der ganze Ballwechsel zu sehen, sonst fehlt die Szene lieber
        for (q in listOf(lang, kurz, titel, gewonnen)) assertTrue(q.szenen.filter { it.anlass !in listOf(Anlass.LAENGSTER, Anlass.KNAPP) }.all { it.ganz })

        // Jeder Punkt kommt nur einmal vor, auch wenn vom längsten Ballwechsel sonst nur das Ende zu sehen wäre und die schnellste Vorhand an seinem
        // Anfang fiel: Dann ist er ganz zu sehen und heißt nach beidem
        fun Ballkontakt.schnell(rechts: Boolean) = Ballkontakt(false, t, seite, x, y, false, 170.0, rechts = rechts, hoehe = 1.0)
        fun Kurzplan.je(punkt: Int) = teile.filter { it.start < 100.0 * punkt + 90 && it.endInclusive > 100.0 * punkt - 5 }
        val mitten = video(ball = b.map { if (it.t == 202.0) it.schnell(true) else if (it.t == 504.0) it.schnell(false) else if (it.t == 502.0) it.schnell(true) else it })
        for (l in listOf(60.0, 90.0, 200.0)) geprueft(mitten.plane(l, titel = TITEL, zeitlupe = true), l).let { q -> for (k in 1..6) assertTrue("Punkt $k bei $l s: ${q.teile}", q.je(k).size <= 1) }
        mitten.stelleZusammen(mitten.plane(200.0).auswahl.map { it.copy(dabei = it.szene.anlass in listOf(Anlass.LAENGSTER, Anlass.VORHAND)) }).let { q ->
            val eine = q.je(2).single()
            assertEquals(listOf(true, true), listOf(eine.start < 200.0, eine.endInclusive > 240.7))
            assertEquals(listOf(Anlass.LAENGSTER, Anlass.VORHAND), q.gruppen.single().map { it.anlass })
            assertTrue(q.szenen.all { it.ganz })
        }
        val knappLang = video(ball = b.map { if (it.t == 206.7) Ballkontakt(true, it.t, it.seite, it.x, it.y, knapp = true) else it }.filter { !it.knapp || it.t < 300 })
        knappLang.plane(60.0, titel = TITEL).let { q ->
            assertEquals(listOf(2, 2), listOf(Anlass.LAENGSTER, Anlass.KNAPP).map { a -> q.auswahl.first { it.szene.anlass == a }.szene.zeile + 1 })
            assertEquals(1, q.je(2).size)
            // Die Animation kommt nach dem Ballwechsel, nicht mitten hinein
            if (q.animationen.isNotEmpty()) assertTrue(q.animationen.single().second > 240.7)
        }
        // Schnellste Vorhand und Rückhand im selben Punkt: eine Szene, eine Zeitlupe. Beim Tauschen kommt ein Punkt, der noch nicht dabei ist
        val beide = video(ball = b.map { if (it.t == 502.0) it.schnell(true) else if (it.t == 504.0) it.schnell(false) else it })
        beide.plane(200.0, titel = TITEL, zeitlupe = true).let { q ->
            assertEquals(listOf(Anlass.VORHAND, Anlass.RUECKHAND), q.gruppen.single { g -> g[0].zeile == 4 }.map { it.anlass })
            assertEquals(1, q.zeitlupen.count { it.first.schlag in 500.0..510.0 })
            assertEquals(1, beide.mitZeitlupe(q.auswahl, true).count { it.langsam && it.szene.zeile == 4 })
            val vorhand = beide.naechste(q.auswahl, Anlass.VORHAND)
            assertTrue("${vorhand?.zeile}", vorhand == null || q.szenen.none { it.anlass != Anlass.VORHAND && it.zeile == vorhand.zeile })
        }

        // Nach dem letzten Schlag läuft jede Szene so lange weiter wie gewünscht. Wer das ändert, behält seine Szenen
        val ende = Kurzvideo(Punktetafel.zeilen(p, listOf(Angabe(200.0, Seite.HINTEN, E, winner = true))), b, 1000.0, weiter = 5.0)
        geprueft(ende.plane(120.0, titel = TITEL, zeitlupe = true), 120.0).let { q ->
            for (s in q.szenen) assertEquals("${s.titel}", 5.0, s.teil.endInclusive - b.last { !it.aufsprung && it.t < s.teil.endInclusive }.t, 1e-9)
            assertTrue(q.zeitlupen.isNotEmpty() && (q.zeitlupen.map { it.second } + q.animationen.map { it.second }).all { ab -> q.teile.any { abs(it.endInclusive - ab) < 1e-9 } })
            val laenger = Kurzvideo(Punktetafel.zeilen(p, listOf(Angabe(200.0, Seite.HINTEN, E, winner = true))), b, 1000.0, weiter = 8.0).run { stelleZusammen(mitDiesemEnde(q.auswahl), TITEL) }
            assertEquals(q.punkte(), laenger.punkte())
            assertEquals(q.teile.map { it.start to it.endInclusive + 3 }, laenger.teile.map { it.start to it.endInclusive })
            assertEquals(q.szenen.map { it.ganz }, laenger.szenen.map { it.ganz })
        }

        // Ohne knappen Ball und Tempo bleibt, was es gibt; ohne Punkte nichts
        val ohne = video(ball = b.filter { !it.knapp }.map { Ballkontakt(it.aufsprung, it.t, it.seite, it.x, it.y, it.aufschlag) }).plane(90.0)
        assertEquals(setOf(Anlass.LAENGSTER, Anlass.ZWEITER), ohne.punkte().keys)
        assertTrue(ohne.animationen.isEmpty())
        assertTrue(Kurzvideo(emptyList(), emptyList(), 100.0).plane(90.0).run { teile.isEmpty() && auswahl.isEmpty() })
    }

    @Test
    fun `Break im Kurzvideo und Match-Highlights Satz für Satz`() {
        // 6:4 und 3:6 mit je einem Break; im ersten Spiel wehrt der Aufschläger drei Breakbälle ab
        val m = Match(true).apply {
            spiel(1, setOf(0, 1, 2)); spiel(0); repeat(3) { spiel(1); spiel(0) }; spiel(0); spiel(0)
            repeat(3) { spiel(1); spiel(0) }; spiel(1); spiel(1); spiel(1)
        }
        val lang = mapOf(10 to 20, 15 to 9, 20 to 12, 25 to 11, 30 to 10, 35 to 8, 47 to 7, 60 to 30, 92 to 5) // Schläge je Punkt, sonst 3
        val p = m.punkte.mapIndexed { i, x -> Punktvorschlag(x.aufschlaege, x.seite, x.haelfte, Punktende(x.ende.vorn, x.ende.t, "Test", lang[i] ?: 3), x.hemdHinten, x.hemdVorn) }
        fun video(p: List<Punktvorschlag>, vararg a: Angabe) = Punktetafel.zeilen(p, a.toList()).let { z -> z to Kurzvideo(z, emptyList(), 3000.0) }
        val stern = p[70].run { Angabe(t, seite, haelfte, favorit = true) }
        val (z, v) = video(p, stern)
        val saetze = Punktetafel.saetze(z)
        assertEquals(listOf(53, 45), listOf(saetze.count { it == 0 }, saetze.count { it == 1 }))

        val plan = v.planeMatch(zeiten = Tafelzeiten(TITEL, 10.0, 12.0))
        fun Kurzplan.punkte(satz: Int) = szenen.filter { saetze[it.zeile] == satz }.associate { it.zeile to listOf(it.titel) + it.weitere }
        val erster = mapOf(
            3 to listOf("Breakball"), 4 to listOf("Breakball"), 10 to listOf("Längster Ballwechsel"), 20 to listOf("Zweitlängster Ballwechsel"), 25 to listOf("Langer Ballwechsel"),
            47 to listOf("Breakball"), 52 to listOf("Satzball"),
        )
        plan.punkte(0).let { da ->
            for ((i, soll) in erster) assertEquals("Punkt $i in $da", soll, da[i])
            assertEquals(4, da.values.count { it == listOf("Breakball") }) // alle abgewehrten und das Break: Der Titel verrät nicht, wie es ausgeht
            val breakbaelle = plan.szenen.filter { it.titel == "Breakball" && saetze[it.zeile] == 0 }
            assertEquals(listOf("abgewehrt", "abgewehrt", "abgewehrt", "Break"), breakbaelle.map { it.ausgang.single() })
            assertTrue(breakbaelle.all { s -> s.chance == z[s.zeile].run { spieler(gewertet!!.seite.andere) } })
            assertEquals(listOf("Satzgewinn"), plan.szenen.single { it.zeile == 52 }.ausgang)
            assertEquals(z[52].run { spieler(gewertet!!.gewinner) }, plan.szenen.single { it.zeile == 52 }.chance)
            assertTrue(15 !in da && 30 !in da) // dafür gab es schon drei längere
        }
        plan.punkte(1).let { da ->
            assertEquals(listOf("Längster Ballwechsel"), da[60])
            assertEquals("Highlight", da[70]!![0])
            assertEquals(listOf("Break"), plan.szenen.filter { saetze[it.zeile] == 1 }.flatMap { it.ausgang }.filter { it == "Break" })
            assertEquals("Satzball", da[97]!![0])
            assertEquals("Satzgewinn", plan.szenen.single { it.zeile == 97 }.ausgang[0])
        }
        // Auch abgewehrte Satzbälle: Sonst wüsste man bei jedem, dass der Satz gleich zu Ende ist
        val baelle = Punktfilter(lagen = setOf(Lage.SATZBALL)).finde(z)
        assertEquals(baelle, plan.szenen.filter { s -> (listOf(s.titel) + s.weitere).any { it == "Satzball" } }.map { it.zeile })
        for (t in plan.szenen.flatMap { listOf(it.titel) + it.weitere }) assertTrue(t, t !in listOf("Break", "Satzgewinn", "abgewehrt"))
        // Zur Wahl stehen noch mehr Ballwechsel, in der Reihenfolge des Matches
        assertEquals(plan.auswahl.map { it.szene.zeile }.sorted(), plan.auswahl.map { it.szene.zeile })
        assertEquals(listOf(false, false), listOf(15, 30).map { i -> plan.auswahl.first { it.szene.zeile == i }.dabei })

        // Nach jedem Satz seine Statistik, am Ende die des Matches
        val ersteTeile = plan.teile.count { it.start < p[53].t - 2 }
        assertEquals(listOf(0 to ersteTeile, 1 to plan.teile.size, null to plan.teile.size), plan.tafeln.map { it.satz to it.nach })
        assertTrue(plan.teile.zipWithNext().all { (x, y) -> x.endInclusive < y.start })
        assertEquals(plan.szenen.size, plan.gruppen.sumOf { it.size })
        assertEquals(plan.teile.sumOf { it.endInclusive - it.start + TITEL } + 10 + 10 + 12, plan.dauer, 1e-9)
        assertTrue(v.planeMatch(zeiten = Tafelzeiten(titel = TITEL)).tafeln.isEmpty())

        // Abwählen und dazunehmen; ohne Szene aus einem Satz fehlt auch seine Statistik
        val anders = v.planeMatch(mapOf(10 to false, 15 to true), TAFELN)
        assertEquals(listOf(false, true), listOf(10, 15).map { i -> anders.szenen.any { it.zeile == i } })
        assertEquals(listOf(1, null), v.planeMatch(saetze.indices.filter { saetze[it] == 0 }.associateWith { false }, TAFELN).tafeln.map { it.satz })
        assertTrue(v.planeMatch(saetze.indices.associateWith { false }, TAFELN).run { teile.isEmpty() && tafeln.isEmpty() && dauer == 0.0 })

        // Nur ein Satz: eine Statistik genügt. Dicht aufeinander folgende Punkte sind ein Teil, auch dann bleiben die Sätze getrennt
        val (_, eins) = video(p.take(53))
        assertEquals(listOf<Int?>(null), eins.planeMatch(zeiten = TAFELN).tafeln.map { it.satz })
        val eng = p.mapIndexed { i, x -> Punktvorschlag(listOf(6.0 * i + 5), x.seite, x.haelfte, Punktende(x.ende.vorn, 6.0 * i + 8, "Test", lang[i] ?: 3), x.hemdHinten, x.hemdVorn) }
        val (_, dicht) = video(eng, eng[53].run { Angabe(t, seite, haelfte, favorit = true) })
        dicht.planeMatch(zeiten = TAFELN).let { q ->
            assertTrue(q.teile.zipWithNext().all { (x, y) -> x.endInclusive < y.start } && q.teile.size < q.szenen.size)
            assertEquals(q.szenen.size, q.gruppen.sumOf { it.size })
            assertTrue(q.gruppen.all { g -> g.map { saetze[it.zeile] }.distinct().size == 1 })
            assertEquals(q.gruppen.count { g -> saetze[g[0].zeile] == 0 }, q.tafeln[0].nach)
        }

        // Im Kurzvideo: das Break mit den meisten Schlägen, und der zweitlängste Ballwechsel ist ein anderer
        val kurz = v.plane(90.0)
        assertEquals(47, kurz.szenen.first { it.anlass == Anlass.BREAK }.zeile)
        val (_, w) = video(p.mapIndexed { i, x -> if (i == 47) Punktvorschlag(x.aufschlaege, x.seite, x.haelfte, Punktende(x.ende.vorn, x.ende.t, "Test", 25), x.hemdHinten, x.hemdVorn) else x })
        w.plane(90.0).let { q -> assertEquals(listOf(60, 47, 10), listOf(Anlass.LAENGSTER, Anlass.BREAK, Anlass.ZWEITER).map { a -> q.auswahl.first { it.szene.anlass == a }.szene.zeile }) }

        // Die Tafel im Video zeigt genau diese Zeilen
        val zweiter = p.mapIndexed { i, x -> if (i in listOf(1, 6)) Punktvorschlag(listOf(x.t - 5, x.t), x.seite, x.haelfte, x.ende, x.hemdHinten, x.hemdVorn) else x }
        assertEquals(Statistik.KURZ, Statistik.aus(video(zweiter).first, emptyList()).kurz.map { it.titel })
        assertTrue(Kurzvideo(emptyList(), emptyList(), 100.0).planeMatch(zeiten = TAFELN).run { teile.isEmpty() && auswahl.isEmpty() && tafeln.isEmpty() })
    }

    @Test
    fun `Highlights laufen zu Ende und die Tafel verrät nichts`() {
        // Drei Schläge je Punkt, der letzte 3 s nach dem Aufschlag; die App glaubt, er sei schon mit dem ersten entschieden.
        // Zwischen dem zweiten und dem dritten Punkt ist geschnitten: Der nächste Aufschlag kommt 3,2 s nach dem letzten Schlag
        val beginn = listOf(10.0, 40.0, 46.2, 80.0)
        val p = beginn.mapIndexed { i, t -> Punktvorschlag(listOf(t), Seite.HINTEN, if (i % 2 == 0) E else V, Punktende(0.02, t, "Test", 3)) }
        val b = beginn.flatMap { t ->
            listOf(Ballkontakt(false, t, Seite.HINTEN, 1.0, 12.0, true, 150.0), aufsprung(t + 0.6, 1.0, -5.0), schlag(t + 1.5, Seite.VORN), aufsprung(t + 2.2, 1.0, 5.0), schlag(t + 3, Seite.HINTEN), aufsprung(t + 3.8, 1.0, -8.0))
        }
        val z = Punktetafel.zeilen(p, beginn.mapIndexed { i, t -> Angabe(t, Seite.HINTEN, if (i % 2 == 0) E else V, favorit = true) })
        fun runde(x: Double) = Math.round(x * 10) / 10.0
        val v = Kurzvideo(z, b, 100.0)
        assertEquals(listOf(8.5 to 18.0, 38.5 to 45.0, 44.7 to 54.2, 78.5 to 88.0), v.match.map { runde(it.teil.start) to runde(it.teil.endInclusive) })
        // Zeitlupe und Animation unterbrechen keinen Ballwechsel, sie kommen am Ende der Szene. Liegen zwei dicht beieinander, sind sie ein Teil,
        // und die Zeitlupe zur ersten kommt, bevor die zweite beginnt
        val q = v.planeMatch(zeitlupe = true, knappe = listOf(b.size - 1), langsam = mapOf(0 to true, 1 to true, 2 to true, 3 to false))
        assertEquals(listOf(8.5 to 18.0, 38.5 to 54.2, 78.5 to 88.0), q.teile.map { runde(it.start) to runde(it.endInclusive) })
        assertEquals(listOf(10.0 to 18.0, 40.0 to 44.7, 46.2 to 54.2), q.zeitlupen.map { (l, ab) -> runde(l.schlag) to runde(ab) })
        assertEquals(listOf(b.size - 1 to 88.0), q.animationen)

        // Der neue Stand steht erst nach dem letzten Schlag da, sonst schon 1,5 s nach dem Aufschlag; spätestens wenn die nächste Szene beginnt
        val tafel = Punktetafel.tafel(z); val ab = Schnitt.spannend(z, b, tafel)
        fun List<Double>.von(danach: Boolean) = tafel.indices.filter { tafel[it].danach == danach }.map { runde(this[it]) }
        assertEquals(listOf(11.5, 41.5, 47.7, 81.5), tafel.map { it.ab }.von(true))
        assertEquals(listOf(14.5, 44.5, 50.7, 84.5), ab.von(true))
        assertEquals(listOf(0.0, 38.0, 44.2, 78.0), tafel.map { it.ab }.von(false))
        assertEquals(listOf(0.0, 38.0, 44.5, 78.0), ab.von(false)) // sonst stünde der neue Stand schon vor dem letzten Schlag da
    }

    @Test
    fun `Erster und zweiter Aufschlag`() {
        val p = listOf(Punktvorschlag(listOf(10.0), Seite.VORN, E, Punktende(0.9, 12.0, "")), Punktvorschlag(listOf(20.0, 25.0), Seite.VORN, V, Punktende(0.9, 27.0, "")),
            Punktvorschlag(listOf(30.0, 35.0, 40.0), Seite.VORN, E, Punktende(0.9, 42.0, "")))
        fun art(vararg a: Angabe) = Punktetafel.aufschlaege(Punktetafel.zeilen(p, a.toList()))
        assertEquals(listOf(10.0 to false, 20.0 to false, 25.0 to true, 30.0 to false, 35.0 to null, 40.0 to null), art())
        assertEquals(listOf(25.0 to false, 40.0 to true), art(Angabe(20.0, Seite.VORN, V, zweiter = false), Angabe(30.0, Seite.VORN, E, zweiter = true)).let { listOf(it[2], it[5]) })
    }

    @Test
    fun `Schnitt ohne Pausen verliert keinen Punkt`() {
        val punkte = listOf(vorschlag(10.0, E, 0.9, Seite.HINTEN, 30.0), vorschlag(50.0, V, 0.9), vorschlag(56.0, E, 0.9), vorschlag(120.0, V, 0.5))
        val ball = listOf(10.0, 30.0, 31.0, 32.0, 36.5, 39.0, 45.0).mapIndexed { i, t -> schlag(t, if (i % 2 == 0) Seite.HINTEN else Seite.VORN) } +
            List(5) { schlag(80.0 + it, Seite.VORN) } + List(5) { schlag(100.0 + it, Seite.VORN, null) } + schlag(120.0, Seite.HINTEN)
        val z = Punktetafel.zeilen(punkte, listOf(Angabe(120.0, Seite.HINTEN, V, zaehlt = false)))
        // Fehlaufschlag; Punkt bis zum letzten Schlag vor der Pause; zwei Punkte kurz nacheinander; Ballwechsel ohne Aufschlag.
        // Zugespielte Bälle ohne messbares Tempo und was nicht zählt, bleiben weg.
        assertEquals(listOf(8.0..12.5, 28.0..42.0, 48.0..64.0, 76.0..87.0), Schnitt.ohnePausen(z, ball, 200.0))
        // Ein Schlag, dessen Tempo nur nicht glaubwürdig ist, gehört trotzdem zum Ballwechsel
        assertEquals(96.0..107.0, Schnitt.ohnePausen(z, ball + List(5) { Ballkontakt(false, 100.0 + it, Seite.VORN, 0.0, 0.0, verworfen = true) }, 200.0).last())
        assertEquals(listOf(28.0..42.0, 48.0..55.5, 54.0..64.0), z.indices.take(3).map { Schnitt.punkt(z, it, ball, 200.0) })
        assertEquals(54.0..60.0, Schnitt.punkt(z, 2, ball, 60.0))
        assertEquals(listOf(1.0..5.0, 7.0..8.0), Schnitt.verbinde(listOf(7.0..8.0, 1.0..3.0, 4.0..5.0, 2.0..2.5), 1.5))
    }

    @Test
    fun `Ansichten der Spieler um den Aufschlag`() {
        val kam = kamera
        /** Kasten eines Menschen, der an dieser Stelle steht. */
        fun mensch(x: Double, y: Double, breit: Double = 0.4): Kasten {
            val f = kam.projiziere(x, y, 0.0); val o = kam.projiziere(x, y, 1.8); val h = f[1] - o[1]
            return Kasten(Math.rint(f[0] - breit * h / 2), Math.rint(o[1]), Math.rint(breit * h), Math.rint(h))
        }
        val hinten = mensch(1.0, 11.8); val vorn = mensch(-1.0, -9.0)
        val halb = vorn.let { Kasten(it.x, it.y + 0.6 * it.h, it.b, 0.4 * it.h) } // nur die Beine
        val m = Messdaten(30.0, 1920, 1080, kam, Linse(0.0, 0.0, 1920, 1080), false, List(300) { emptyList() },
            List(300) { i -> Bewegt(emptyList(), if (i < 130) listOf(vorn) else listOf(hinten, if (i % 2 == 0) vorn else halb), emptyList()) },
            listOf(130), emptyList(), null, emptyList(), emptyList())
        assertEquals(setOf(Seite.HINTEN, Seite.VORN), m.spieler(200).keys)
        assertEquals(setOf(Seite.HINTEN), m.spieler(201).keys)
        val a = m.ansichten(150 / 30.0) // der Schnitt bei Bild 130 liegt mitten im Fenster
        assertEquals(Messdaten.ANSICHTEN, a.getValue(Seite.HINTEN).size)
        assertEquals(130 to 186, a.getValue(Seite.HINTEN).let { it.first().first to it.last().first })
        assertTrue(a.getValue(Seite.VORN).all { it.first % 2 == 0 && it.second.h == vorn.h })
    }

    /** Für die Körperseite des Balls genügt vorn auch, wer im Ausfallschritt steht oder unten aus dem Bild ragt. */
    @Test
    fun `Wer schlägt, muss nicht ganz zu sehen sein`() {
        val fuss = kamera.projiziere(1.0, -9.0, 0.0); val kopf = kamera.projiziere(1.0, -9.0, 1.8); val h = fuss[1] - kopf[1]
        val aufrecht = Kasten(kopf[0] - 0.2 * h, kopf[1], 0.4 * h, h)
        val schritt = Kasten(kopf[0] - 0.5 * h, kopf[1], h, 0.95 * h)
        val arm = Kasten(kopf[0] - 0.1 * h, kopf[1], 0.2 * h, 0.3 * h)
        // Dicht vor der Kamera: Die Füße liegen unter dem Bildrand
        val y = (-120 downTo -185).map { it / 10.0 }.first { kamera.projiziere(0.0, it, 0.0)[1] > 1.1 * H && kamera.projiziere(0.0, it, 1.8)[1] < 0.8 * H }
        val oben = kamera.projiziere(0.0, y, 1.8); val ganz = kamera.projiziere(0.0, y, 0.0)[1] - oben[1]
        val beinlos = Kasten(oben[0] - 0.4 * ganz, oben[1], 0.8 * ganz, H - oben[1]) // mit ausgestrecktem Schläger
        val hinten = kamera.projiziere(0.0, 11.8, 1.8).let { o -> (kamera.projiziere(0.0, 11.8, 0.0)[1] - o[1]).let { Kasten(o[0] - 0.6 * it, o[1], 1.2 * it, it) } }
        val bilder = listOf(listOf(aufrecht), listOf(schritt), listOf(arm), listOf(beinlos), listOf(hinten), listOf(arm, schritt))
        val m = Messdaten(30.0, W, H, kamera, Linse(0.0, 0.0, W, H), false, List(bilder.size) { emptyList() }, bilder.map { Bewegt(emptyList(), it, emptyList()) },
            emptyList(), emptyList(), null, emptyList(), emptyList())
        assertEquals(listOf(true, false, false, false, false, false), bilder.indices.map { Seite.VORN in m.spieler(it) })
        fun masse(k: Kasten?) = k?.let { listOf(it.x, it.y, it.b, it.h) }
        assertEquals(masse(aufrecht), masse(m.schlaeger(0, Seite.VORN)))
        assertEquals(masse(schritt), masse(m.schlaeger(1, Seite.VORN)))
        assertEquals(null, m.schlaeger(2, Seite.VORN))
        val k = m.schlaeger(3, Seite.VORN)!!
        assertEquals(ganz, k.h, 0.02 * ganz) // bis zu den Füßen verlängert
        assertEquals(beinlos.y, k.y, 0.0)
        assertEquals(null, m.schlaeger(4, Seite.HINTEN)) // hinten nur, wer ganz zu sehen ist
        assertEquals(masse(schritt), masse(m.schlaeger(5, Seite.VORN)))
    }

    @Test
    fun `Scheinschläge verdrängen dieselben Aufschläge wie in Python`() {
        var faelle = 0; var verdraengt = 0
        for (s in szenen().filter { it.schein.isNotEmpty() }) {
            for (z in s.schein) {
                val (gemeldet, ball, bleibt) = z.split("|")
                val spur = s.spur.toMutableList()
                for ((i, u, v) in punkte(ball)) spur[i.toInt()] = doubleArrayOf(u, v)
                val reihe = Reihe(DoubleArray(spur.size) { it / s.fps }, DoubleArray(spur.size) { spur[it][0] }, DoubleArray(spur.size) { spur[it][1] })
                val schlaege = gemeldet.split(";").filter { it.isNotEmpty() }.map { it.split(",") }.map { (t, q) -> t.toDouble() to if (q == "far") Seite.HINTEN else Seite.VORN }
                val soll = bleibt.split(" ").filter { it.isNotEmpty() }.map { it.toDouble() }
                val ist = Aufschlagsuche(s.kamera).finde(reihe, schlaege, s.schnitte.map { it / s.fps }, s.vermutet.map { it / s.fps }).map { it.t }
                assertEquals("${s.name} $gemeldet: $ist", soll.size, ist.size)
                for ((a, b) in soll.zip(ist)) assertEquals("${s.name} $gemeldet", a, b, 1e-3)
                faelle++; if (soll.size < s.aufschlaege.size) verdraengt++
            }
        }
        assertTrue("$verdraengt von $faelle", faelle == 150 && verdraengt in 5..100)
    }

    @Test
    fun `Punkte beginnen mit dem ersten Aufschlag von einer Seite`() {
        fun a(t: Double, h: Haelfte, s: Seite = Seite.HINTEN) = Aufschlag(t, s, h, DoubleArray(3), DoubleArray(2), t + 0.6, 120.0, 0.0)
        val e = Haelfte.EINSTAND; val v = Haelfte.VORTEIL
        val p = Aufschlagsuche.punkte(listOf(a(1.0, e), a(7.0, e), a(17.0, v), a(30.0, e), a(40.0, e, Seite.VORN)))
        assertEquals(listOf(2, 1, 1, 1), p.map { it.aufschlaege.size })
        assertEquals(listOf(1.0, 17.0, 30.0, 40.0), p.map { it.t })
    }

    @Test
    fun `Nach einem Ballwechsel beginnt ein neuer Punkt, auch wenn einer übersehen wurde`() {
        fun a(t: Double, h: Haelfte = Haelfte.EINSTAND) = Aufschlag(t, Seite.HINTEN, h, DoubleArray(3), DoubleArray(2), t + 0.6, 120.0, 0.0)
        fun schlaege(n: Int, takt: Double = 1.4) = List(n) { 1.0 + takt * (it + 1) to if (it % 2 == 0) Seite.VORN else Seite.HINTEN }
        fun punkte(b: Double, s: List<Pair<Double, Seite>>, schnitte: List<Double> = emptyList()) = Aufschlagsuche.punkte(listOf(a(1.0), a(b)), s, schnitte).size
        assertEquals(2, punkte(14.0, schlaege(4))) // letzter Schlag bei 6,6 s, dann Pause
        assertEquals(1, punkte(14.0, schlaege(3))) // so viel wird auch nach einem Fehlaufschlag noch geschlagen
        assertEquals(1, punkte(10.0, schlaege(4))) // eher ein hoher Schlag im selben Ballwechsel
        assertEquals(2, punkte(10.0, schlaege(4), listOf(8.0))) // außer es wurde geschnitten
        assertEquals(1, punkte(10.0, schlaege(4), listOf(4.0))) // ein Schnitt mitten im Ballwechsel sagt nichts
        assertEquals(1, punkte(14.0, schlaege(4).map { it.first to Seite.VORN })) // nur eine Seite: Bälle auftippen, zuspielen
        assertEquals(1, punkte(25.0, schlaege(4, 3.0))) // zu lange Pausen: kein Ballwechsel
    }

    @Test
    fun `Versteckter Schnitt ist ein Sprung in einem einzigen Bild`() {
        val r = Random(0)
        val d = DoubleArray(300) { 1 + 0.1 * r.nextDouble() }
        val block = DoubleArray(300) { 8 + r.nextDouble() }
        block[100] = 60.0 // nur die Spieler springen: ein Bild lang
        for (i in 180 until 190) block[i] = 60.0 // schnelle Bewegung über mehrere Bilder ist kein Schnitt
        d[250] = 80.0; block[250] = 80.0 // schon als sicherer Schnitt bekannt
        assertEquals(listOf(100), Aufschlagsuche.vermuteteSchnitte(d, block, listOf(250)))
    }

    /** Nur die Spieler springen, die Kamera steht. Ausgewürfelte Verläufe, auch mit ausgelassenen Bildern. */
    @Test
    fun `Schnitt bei stehender Kamera wie in Python`() {
        fun reihe(s: String) = s.split(",").filter { it.isNotEmpty() }.map { it.toDouble() }.toDoubleArray()
        var schnitte = 0
        val alle = vorlage("spruenge")
        assertEquals(60, alle.size)
        for (z in alle) {
            val (stark, block, abstand, soll) = z.split("|")
            val ist = Aufschlagsuche.spruenge(reihe(stark), reihe(block), if (abstand == "-") null else reihe(abstand))
            assertEquals(z, reihe(soll).map { it.toInt() }, ist)
            schnitte += ist.size
        }
        assertTrue("$schnitte", schnitte > 40)
        val oben = vorlage("oben").associate { it.substringBefore(' ') to it.substringAfter(' ').toDouble() }
        for ((name, soll) in oben) {
            val kam = szenen().first { it.name.startsWith(name) }.kamera
            assertEquals(name, soll, Aufschlagsuche.obenAmPlatz(kam), 0.01)
        }
        assertEquals(3, oben.size)
    }

    @Test
    fun `Ein dritter Aufschlag nach einem Schnitt ist der naechste Punkt`() {
        fun punkte(vararg t: Double, schnitte: List<Double> = emptyList()) = Aufschlagsuche.punkte(
            t.map { Aufschlag(it, Seite.HINTEN, Haelfte.EINSTAND, DoubleArray(3), DoubleArray(2), it + 0.6, 120.0, 0.0) }, emptyList(), schnitte).map { it.aufschlaege.size }
        assertEquals(listOf(3), punkte(1.0, 10.0, 20.0)) // der erste Versuch wurde wiederholt
        assertEquals(listOf(2, 1), punkte(1.0, 10.0, 20.0, schnitte = listOf(15.0)))
        assertEquals(listOf(2), punkte(1.0, 10.0, schnitte = listOf(5.0))) // auch vor dem 2. Aufschlag wird geschnitten
    }

    @Test
    fun `Flecken am nahen Spieler verlaengern nur die Spur`() {
        val ball = Array(40) { doubleArrayOf(600.0 + 9 * it, 300 + 0.15 * (it - 20) * (it - 20)) }
        val s = Spur(DoubleArray(40) { if (it in 25..32) Double.NaN else ball[it][0] }, DoubleArray(40) { if (it in 25..32) Double.NaN else ball[it][1] })
        val stoerung = listOf(doubleArrayOf(620.0, 420.0), doubleArrayOf(655.0, 390.0)) // Arm und Schläger
        val nah = List(40) { stoerung + if (it in 25..32) listOf(doubleArrayOf(ball[it][0] + 0.4, ball[it][1] + 0.4)) else emptyList() }
        Verknuepfung.fuelleAmSpieler(s, nah, 60.0)
        for (i in 0 until 40) assertEquals("Bild $i", 0.0, hypot2(s.u[i] - ball[i][0], s.v[i] - ball[i][1]), 1.0)
        val leer = Spur(DoubleArray(40) { Double.NaN }, DoubleArray(40) { Double.NaN })
        Verknuepfung.fuelleAmSpieler(leer, nah, 60.0)
        assertEquals(0, leer.anzahl())
    }

    @Test
    fun `Flecken am nahen Spieler helfen gegen falsche Spur`() {
        val ball = Array(24) { doubleArrayOf(600.0 - 4 * it, 460 - 26 * it + 0.7 * it * it) }
        val hinten = Array(24) { doubleArrayOf(690.0 - 5 * it, 320 - 9 * it + 0.6 * it * it) } // Schläger des hinteren Spielers
        val kand = List(24) {
            Verknuepfung.vereine(if (it in setOf(6, 7, 11, 12, 13)) listOf(ball[it]) else emptyList(), if (it in 9..17) listOf(hinten[it]) else emptyList(), emptyList())
        }
        val s = Verknuepfung.spur(kand, 30.0, amSpieler = List(24) { listOf(doubleArrayOf(ball[it][0] + 0.4, ball[it][1] + 0.4)) })
        for (i in 4 until 18) assertEquals("Bild $i", 0.0, hypot2(s.u[i] - ball[i][0], s.v[i] - ball[i][1]), 1.0)
    }

    /** Gerechneter Aufschlag mit 190 km/h aus 2,4 m Kamerahöhe: Er wird im Bild schnell langsamer, und vor dem hinteren Spieler fehlt er einmal. */
    @Test
    fun `Schneller Aufschlag bei 30 Bildern je Sekunde`() {
        val ball = listOf(957.7 to 366.7, 904.3 to 407.3, 864.7 to 438.6, 834.1 to 463.9, null, 789.9 to 503.2, 773.5 to 519.1, null, null, null, null).map { p -> listOfNotNull(p?.let { doubleArrayOf(it.first, it.second) }) }
        val s = Verknuepfung.spur(ball.map { Verknuepfung.vereine(it, emptyList(), emptyList()) }, 30.0)
        assertEquals(ball.map { it.isNotEmpty() }, ball.indices.map { s.da(it) })
        val bewegung = Verknuepfung.spur(ball.map { Verknuepfung.vereine(emptyList(), it, emptyList()) }, 30.0)
        assertEquals(0, bewegung.anzahl()) // was nur die Bewegungserkennung sah, muss weiter genau passen
    }

    @Test
    fun `Schuh des nahen Spielers wird nicht zum Ball`() {
        val schuh = Array(30) { doubleArrayOf(1100.0 - 20 * it, 770 + 0.3 * (it - 20) * (it - 20)) }
        val kand = List(30) {
            val netz = if (it < 12) listOf(doubleArrayOf(300.0 + 12 * it, 200 + 0.7 * (it - 6) * (it - 6))) else emptyList()
            Verknuepfung.vereine(netz, if (it in 15..17) listOf(schuh[it]) else emptyList(), emptyList())
        }
        val s = Verknuepfung.spur(kand, 30.0, amSpieler = List(30) { if (it >= 18) listOf(schuh[it]) else emptyList() })
        assertTrue((0 until 12).all { s.da(it) } && (13 until 30).none { s.da(it) })
    }

    @Test
    fun `Langsame Flecken am Spieler verderben keine gute Spur`() {
        val v = doubleArrayOf(244.0, Double.NaN, 246.0, 248.0, 250.0, 254.0, 257.0, 262.0, 266.0, 272.0, 279.0, 289.0)
        val kand = List(v.size) { Verknuepfung.vereine(if (it >= 3) listOf(doubleArrayOf(666.0, v[it])) else emptyList(), emptyList(), emptyList()) }
        val s = Verknuepfung.spur(kand, 30.0, amSpieler = List(v.size) { if (it == 0 || it == 2) listOf(doubleArrayOf(666.0, v[it])) else emptyList() })
        for (i in 3 until v.size) assertEquals("Bild $i", v[i], s.v[i], 1e-6)
    }

    @Test
    fun `Einzelner falscher Punkt faellt weg, Knicke bleiben`() {
        val t = DoubleArray(16) { it / 30.0 }
        val suche = Flugsuche(kamera)
        // Aufschlag fliegt vor dem Kopf vorbei, in Bild 6 liegt der Treffer daneben
        val auf = suche.bereinige(Reihe(t, DoubleArray(16) { 594 + 1.2 * it + 0.12 * it * it - if (it == 6) 3.0 else 0.0 },
            DoubleArray(16) { 245 + 1.5 * it + 0.42 * it * it + if (it == 6) 3.8 else 0.0 }))
        assertEquals(listOf(6), (0 until 16).filter { auf.u[it].isNaN() })
        for (z in 0..10) { // Aufsprung zwischen zwei Bildern
            val x0 = 7.5 + z / 10.0
            val r = suche.bereinige(Reihe(t, DoubleArray(16) { 600 + 5.0 * it }, DoubleArray(16) { 360 + (if (it < x0) 12.0 else -8.0) * (it - x0) }))
            assertTrue("Aufsprung bei $x0", r.u.none { it.isNaN() })
        }
    }

    // ------------------------------------------------ Kalibrierung an einem gezeichneten Platz
    private val szene = Szene(W, H)
    private val kamera = szene.kamera

    @Test
    fun `Kalibrierung findet Kamera aus groben Punkten`() {
        val linse = Linse(0.04, 0.0, W, H)
        val grob = listOf("near_left_singles", "near_right_singles", "near_service_left", "near_service_right", "near_service_T", "far_service_T")
            .withIndex().associate { (i, n) ->
                val q = Platz.PUNKTE.getValue(n)
                val p = kamera.projiziere(q[0], q[1])
                val d = linse.verzerre(p[0], p[1])
                n to doubleArrayOf(d[0] + if (i % 2 == 0) 5 else -5, d[1] + if (i % 3 == 0) 4 else -4)
            }
        val k = Kalibrierung.ausLinien(szene.platz(linse).grau(), grob)
        assertTrue("Linienfehler ${k.fehlerPx}, Deckung ${k.deckung}", k.fehlerPx < 0.6 && k.passt)
        for (i in 0..2) assertEquals("Position $i", kamera.zentrum[i], k.kamera.zentrum[i], 0.12)
        for ((n, q) in Platz.PUNKTE) {
            val a = kamera.projiziere(q[0], q[1]); val b = k.kamera.projiziere(q[0], q[1])
            if (a[0] in 0.0..W.toDouble()) assertEquals(n, 0.0, hypot2(a[0] - b[0], a[1] - b[1]), 1.5)
        }
    }

    @Test
    fun `Verrutschte Kalibrierung wird erkannt`() {
        val grob = listOf("near_left_singles", "near_right_singles", "near_service_left", "near_service_right", "near_service_T")
            .associateWith { n ->
                val q = Platz.PUNKTE.getValue(n)
                kamera.projiziere(q[0], q[1]).let { doubleArrayOf(it[0] + 30, it[1] - 30) }
            }
        val k = runCatching { Kalibrierung.ausLinien(szene.leer.grau(), grob) }.getOrNull() ?: return
        assertTrue("Deckung ${k.deckung}", !k.passt)
    }

    // ------------------------------------------------ Bildverarbeitung
    private fun leer(zufall: Random) = YuvBild(W, H).also { b ->
        for (i in b.y.indices) b.y[i] = (90 + zufall.nextInt(-3, 4)).toByte()
        b.u.fill(128.toByte()); b.v.fill(128.toByte())
    }

    @Test
    fun `Bewegter gelber Ball wird genau gefunden`() {
        val z = Random(1)
        val bew = Bewegung(leer(z))
        var gefunden = 0
        for (i in 0 until 8) {
            val r = bew.bild(leer(z).also { Szene.ball(it, 300.0 + 25 * i, 400.0 + 9 * i, 7.0) })
            if (i < 2) { assertEquals(null, r); continue }
            val baelle = r!!.baelle
            assertTrue(r.spieler.isEmpty())
            assertEquals(1, baelle.size)
            assertEquals(300.0 + 25 * (i - 1), baelle[0][0], 1.0)
            assertEquals(400.0 + 9 * (i - 1), baelle[0][1], 1.0)
            gefunden++
        }
        assertEquals(6, gefunden)
    }

    /** Handy um 4 Pixel nachgesackt: Die Kante eines hellen Fensters weicht dauerhaft ab und verdeckt den Ball. */
    @Test
    fun `Verrutschte Kante gilt nach drei Sekunden nicht mehr als Spieler`() {
        val z = Random(4)
        fun fenster(rand: Int) = leer(z).also { b ->
            for (y in 200 until 500) for (x in rand until rand + 200) b.y[y * W + x] = (200 + z.nextInt(-3, 4)).toByte()
        }
        val fps = 30.0
        val bew = Bewegung(fenster(400), fps = fps)
        val treffer = HashMap<Int, Bewegt>()
        for (i in 0 until 130) bew.bild(fenster(404).also { if (i % 20 in 5..14) Szene.ball(it, 330.0 + 12 * (i % 20 - 5), 300.0, 7.0) })
            ?.let { treffer[i - 1] = it }
        val vorher = treffer.getValue(29)
        val nachher = treffer.getValue(109)
        assertTrue("anfangs gilt die Kante als Spieler", vorher.spieler.any { it.x in 390.0..410.0 && it.h > 250 })
        assertTrue("danach nicht mehr", nachher.spieler.none { it.h > 100 })
        // Bild 111 (Ball bei 402) liegt genau auf der alten Kante
        assertEquals(1, treffer.getValue(111).baelle.size)
        assertTrue(treffer.getValue(31).baelle.isEmpty())
    }

    /** Der Spieler wartet auf den 2. Aufschlag: Oben wiegt er sich, die Füße stehen länger als 3 s still. */
    @Test
    fun `Wartender Spieler bleibt samt Füßen ein Spieler`() {
        val z = Random(5)
        val bew = Bewegung(leer(z), fps = 30.0)
        var letztes = Bewegt.NICHTS
        for (i in 0 until 200) {
            val b = leer(z)
            val x0 = 600 + (i / 4 % 2) * 8
            for (y in 200 until 350) for (x in x0 until x0 + 100) b.y[y * W + x] = 30
            for (y in 350 until 500) for (x in 610 until 690) b.y[y * W + x] = 30
            bew.bild(b)?.let { letztes = it }
        }
        assertTrue(letztes.spieler.any { it.h > 280 && it.y + it.h > 490 })
    }

    /** Kasten eines Menschen, der bei (x, y) auf dem Boden steht. */
    private fun mensch(x: Double, y: Double, groesse: Double): Kasten {
        val f = kamera.projiziere(x, y, 0.0); val k = kamera.projiziere(x, y, groesse)
        val h = f[1] - k[1]
        return Kasten(f[0] - 0.2 * h, k[1], 0.4 * h, h)
    }

    @Test
    fun `Ob ein Kasten ein Mensch sein kann, sagen seine Füße`() {
        for (x in listOf(-4.0, 0.0, 4.0)) for (y in listOf(-9.0, -5.0, 6.0, 12.0)) {
            assertTrue("Spieler bei $x, $y", kamera.menschMoeglich(mensch(x, y, 1.9)))
            assertTrue("Aufschläger bei $x, $y", kamera.menschMoeglich(mensch(x, y, 2.8)))
            assertTrue("zu groß bei $x, $y", !kamera.menschMoeglich(mensch(x, y, 4.0)))
        }
        val breit = mensch(0.0, -9.0, 1.9)
        assertTrue("zu breit", !kamera.menschMoeglich(Kasten(breit.x - breit.h, breit.y, 2.5 * breit.h, breit.h)))
        assertTrue("Fenster über dem Horizont", !kamera.menschMoeglich(Kasten(100.0, 0.0, 200.0, 40.0)))
        assertTrue("Füße nicht im Bild", kamera.menschMoeglich(Kasten(300.0, 200.0, 200.0, H - 200.0)))
        assertTrue("breit wie das halbe Bild", !kamera.menschMoeglich(Kasten(100.0, 200.0, 0.5 * W, H - 200.0)))
    }

    /** Die Sonne kommt heraus: Der Platz bleibt heller, und mitten darin läuft jemand. Sonst bliebe alles zusammen ein einziger Kasten. */
    @Test
    fun `Nach einem Lichtwechsel ist nur noch der Spieler ein Spieler`() {
        val z = Random(7)
        val dunkel = List(5) { leer(z) }
        val hell = List(5) { leer(z).also { b -> for (y in 100 until 640) for (x in 150 until 1130) b.y[y * W + x] = (150 + z.nextInt(-3, 4)).toByte() } }
        fun laeuft(i: Int) = mensch(-1.0 + 1.5 * sin(i / 60.0), -11.7, 1.9)
        fun nachher(kam: Kamera?): List<Kasten> {
            val bew = Bewegung(dunkel[0], fps = 30.0, kamera = kam)
            var letztes = Bewegt.NICHTS
            for (i in 0..300) { // vor Ablauf von 10 s, danach löst sich die Fläche auch ohne Kamera auf
                val q = (if (i < 20) dunkel else hell)[i % 5]
                val b = YuvBild(W, H).also { q.y.copyInto(it.y); q.u.copyInto(it.u); q.v.copyInto(it.v) }
                val k = laeuft(i)
                for (y in k.y.toInt() until (k.y + k.h).toInt()) for (x in k.x.toInt() until (k.x + k.b).toInt()) b.y[y * W + x] = 30
                bew.bild(b)?.let { letztes = it }
            }
            return letztes.spieler.filter { it.h >= 100 }
        }
        val soll = laeuft(298) // die Kästen sind bis zu drei Bilder alt
        assertTrue("ohne Kamera bliebe die Fläche", nachher(null).any { it.b > 900 })
        val alle = nachher(kamera)
        assertEquals(alle.joinToString { "%.0f,%.0f %.0fx%.0f".format(it.x, it.y, it.b, it.h) }, 1, alle.size)
        val k = alle.single()
        for ((s, e) in listOf(soll.x to k.x, soll.y to k.y, soll.b to k.b, soll.h to k.h)) assertEquals(s, e, 20.0)
    }

    /**
     * Jemand steht dicht vor der Kamera und wird zum Hintergrund. Danach weicht der leere Platz dort ab, so groß wie ein Mensch, und weil
     * immer ein Spieler durchläuft, war er geschützt. Im Match verschwand der hintere Spieler so 94 s lang darin.
     */
    @Test
    fun `Falsch gelernter Hintergrund löst sich auf, obwohl ein Spieler darin läuft`() {
        val z = Random(7)
        val bilder = List(5) { leer(z) }
        val dicht = mensch(0.0, -12.0, 2.6).let { Kasten(it.x - 0.1 * it.h, it.y, it.b + 0.2 * it.h, it.h) }
        fun laeuft(i: Int) = mensch(1.8 * (1 - abs(i / 90.0 % 4 - 2)), -9.0, 1.7) // hin und her quer durch die Fläche, nie länger als 3 s draußen
        val bew = Bewegung(bilder[0], fps = 30.0, kamera = kamera)
        val weg = 150
        fun flaeche(b: Bewegt) = b.spieler.any { it.h > 0.9 * dicht.h && it.b > 0.9 * dicht.b }
        val steht = ArrayList<Int>()
        var letztes = Bewegt.NICHTS
        for (i in 0..weg + 600) {
            val b = YuvBild(W, H).also { val q = bilder[i % 5]; q.y.copyInto(it.y); q.u.copyInto(it.u); q.v.copyInto(it.v) }
            val (k, wert) = if (i < weg) dicht to 200 else laeuft(i) to 30
            if (i >= 10) for (y in k.y.toInt() until (k.y + k.h).toInt()) for (x in k.x.toInt() until (k.x + k.b).toInt()) b.y[y * W + x] = wert.toByte()
            bew.bild(b)?.let { letztes = it; if (i > weg + 4 && flaeche(it)) steht += i - weg }
        }
        assertTrue("$steht", steht.contains(240)) // nach 8 s steht sie noch, sonst prüft das hier nichts
        assertTrue("$steht", steht.last() in 290..400)
        val soll = laeuft(weg + 598); val alle = letztes.spieler.filter { it.h >= 60 }
        assertEquals(alle.joinToString { "%.0f,%.0f %.0fx%.0f".format(it.x, it.y, it.b, it.h) }, 1, alle.size)
        val k = alle.single()
        for ((s, e) in listOf(soll.x to k.x, soll.y to k.y, soll.b to k.b, soll.h to k.h)) assertEquals(s, e, 20.0)
    }

    /** Die Spielerkästen gelten vier Bilder lang; ein Fuß kommt in der Zeit seitlich heraus. */
    @Test
    fun `Ausfallschritt des nahen Spielers ist kein Ball`() {
        val z = Random(6)
        val bew = Bewegung(leer(z), fps = 30.0)
        val schuhe = ArrayList<Bewegt>()
        for (i in 0 until 40) {
            val b = leer(z)
            for (y in 200 until 500) for (x in 600 until 700) b.y[y * W + x] = 30
            if (i >= 21) Szene.ball(b, 690.0 + 10 * (i - 21), 480.0, 5.0) // Kasten zuletzt bei Bild 20
            bew.bild(b)?.let { if (i - 1 in 21..23) schuhe += it }
        }
        assertTrue(schuhe.all { it.baelle.isEmpty() })
        assertTrue(schuhe.last().amSpieler.isNotEmpty())
    }

    @Test
    fun `Ein Schnitt beendet den Punkt, auch wenn der nächste Aufschlag fehlt`() {
        var geprueft = 0
        for (s in szenen().filter { it.schnitte.isEmpty() }) {
            val spur = Verknuepfung.spur(s.bilder, s.fps, s.schnitte, minSchwerkraft = Verknuepfung.schwerkraftPx(s.kamera))
            val a = Schlagauswertung(s.kamera)
            val ereignisse = a.werteAus(spur, s.fps, Verknuepfung.abschnitte(spur, s.fps, s.schnitte), s.schnitte, s.vermutet)
            val punkte = Aufschlagsuche.punkte(a.aufschlaege)
            val von = punkte.firstOrNull()?.aufschlaege?.last()?.t ?: continue
            val schlaege = ereignisse.filter { !it.aufsprung && it.t > von - 0.05 }
            fun ende(schnitte: List<Double>) = Gewinnersuche(s.kamera).finde(spur, s.fps, ereignisse, punkte, schnitte).first().ende
            val ganz = ende(emptyList())
            if (ganz.schlaege < 3) continue
            val schnitt = (schlaege[1].t + schlaege[2].t) / 2
            val kurz = ende(listOf(von - 0.5, schnitt)) // der erste liegt vor dem Punkt
            assertEquals("${s.name} ${s.fps}", 2, kurz.schlaege)
            assertTrue("${s.name} ${s.fps}: ${kurz.t}", kurz.t <= schnitt && schnitt < ganz.t)
            geprueft++
        }
        assertTrue("$geprueft", geprueft >= 3)
    }

    @Test
    fun `Lage wird im Vollbild verfeinert`() {
        val b = leer(Random(2)).also { Szene.ball(it, 641.0, 333.0, 5.0) }
        val p = Bewegung.verfeinere(b, 637.5, 335.5)
        assertEquals(641.0, p[0], 0.4)
        assertEquals(333.0, p[1], 0.4)
        val leer = Bewegung.verfeinere(leer(Random(3)), 637.5, 335.5)
        assertEquals(637.5, leer[0], 0.0)
    }

    /** Ganze Kette: gezeichneter Ball fliegt nach dem Flugmodell, das "Netz" sucht den gelben Fleck. */
    @Test
    fun `Vom Bild bis zum Aufsprung`() {
        val fps = 60.0
        val a = Auswerter(fps, szene.leer, Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 1.0), Szene.GELB_NETZ)
        val r = a.use {
            for (i in 0 until szene.bilder(fps)) a.bild(a.leeresBild().also { szene.zeichne(it, i / fps) })
            a.fertig()
        }
        val e = r.ereignisse
        assertEquals(null, r.lagen) // Kamera stand still
        assertEquals(listOf(false, true), e.map { it.aufsprung })
        assertEquals(null, szene.pruefeAufsprung(e[1].t, e[1].ort[0], e[1].ort[1]))
        assertEquals(szene.abflugKmh, e[0].kmh, 9.0)
        assertEquals(2.6, Abschlaghoehe.aus(r.spur.u, r.spur.v, fps, kamera, Linse(0.0, 0.0, W, H), r.lagen, e[0].t, e[0].seite)!!, 0.1)
    }

    /** Vom Bild bis zur Farbe der Hemden, so wie die App nach der Auswertung noch einmal ins Video sieht. */
    @Test
    fun `Farben der Spieler aus den Bildern`() {
        val fps = 60.0
        val mit = Szene(W, H, menschen = true)
        val a = Auswerter(fps, mit.leer, Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 1.0), Szene.GELB_NETZ)
        val r = a.use {
            for (i in 0 until mit.bilder(fps)) a.bild(a.leeresBild().also { mit.zeichne(it, i / fps) })
            a.fertig()
        }
        assertEquals(null, mit.pruefeAufsprung(r.ereignisse[1].t, r.ereignisse[1].ort[0], r.ereignisse[1].ort[1])) // sie stören den Ball nicht
        val m = r.messdaten!!
        val ansichten = m.ansichten(r.vorschlaege.single().t)
        val bild = YuvBild(W, H)
        for ((s, soll) in listOf(Seite.HINTEN to Szene.HEMD_HINTEN, Seite.VORN to Szene.HEMD_VORN)) {
            val farben = ansichten.getValue(s).mapNotNull { (i, k) -> mit.zeichne(bild, i / fps); Kleidung.farbe(bild, mit.leer, k, m.lagen?.get(i), m.kamera.f) }
            assertTrue("$s: ${farben.size} Bilder", farben.size >= 5)
            for (e in 0..2) assertEquals("$s, Kanal $e", soll[e].toDouble(), Kleidung.mitte(farben)!![e], 3.0)
        }
    }

    /** Das Handy rutscht zwischen zwei Punkten weg; Aufsprung und Tempo müssen danach trotzdem stimmen. */
    @Test
    fun `Verrutschte Kamera wird ausgeglichen`() {
        val fps = 60.0
        val schief = Szene(W, H, VERRUTSCHT)
        val a = Auswerter(fps, szene.leer, Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 1.0), Szene.GELB_NETZ)
        val r = a.use {
            repeat(36) { a.bild(a.leeresBild().also { b -> szene.zeichne(b, 0.0) }) }
            for (i in 0 until szene.bilder(fps)) a.bild(a.leeresBild().also { schief.zeichne(it, i / fps) })
            a.fertig()
        }
        assertTrue(Drehung.weite(VERRUTSCHT, kamera.f, W, H) > 40)
        val rest = Drehung.weite(Drehung.relativ(VERRUTSCHT, r.lagen!!.last()), kamera.f, W, H)
        assertTrue("Kamera auf $rest Pixel genau verfolgt", rest < 0.8)
        assertEquals(listOf(false, true), r.ereignisse.map { it.aufsprung })
        assertEquals(null, szene.pruefeAufsprung(r.ereignisse[1].t - 36 / fps, r.ereignisse[1].ort[0], r.ereignisse[1].ort[1]))
        assertEquals(szene.abflugKmh, r.ereignisse[0].kmh, 9.0)
        assertTrue(r.protokoll.joinToString("\n"), r.protokoll.any { it.startsWith("Kamera bewegt bei 0:00,") })
    }

    /** Ein nachgebautes ONNX-Gerüst: Maße an Ein- und Ausgang ersetzt, Zwischenergebnisse weg, alles andere Byte für Byte wie vorher. */
    @Test
    fun `Netzdatei fuer eine andere Bildgroesse`() {
        fun zahl(z: Long): ByteArray { var r = z; val a = ArrayList<Byte>(); while (r >= 128) { a += (r and 127 or 128).toByte(); r = r shr 7 }; a += r.toByte(); return a.toByteArray() }
        fun feld(nr: Int, inhalt: ByteArray) = zahl((nr shl 3 or 2).toLong()) + zahl(inhalt.size.toLong()) + inhalt
        fun wert(name: String, vararg masse: Long) = feld(1, name.toByteArray()) + feld(2, feld(1, byteArrayOf(8, 2) + feld(2, masse.fold(ByteArray(0)) { a, m -> a + feld(1, byteArrayOf(8) + zahl(m)) })))
        val gewichte = feld(5, ByteArray(5000) { (it * 7).toByte() }); val knoten = feld(1, "Conv".toByteArray())
        fun datei(h: Long, b: Long, zwischen: Boolean) = byteArrayOf(8, 8) + feld(7, knoten + feld(2, "netz".toByteArray()) + gewichte +
            feld(11, wert("input", 1, 9, h, b)) + feld(12, wert("heat", 1, 3, h, b)) + (if (zwischen) feld(13, wert("bn_2", 1, 64, h, b)) else ByteArray(0))) + feld(8, byteArrayOf(16, 21))
        assertArrayEquals(datei(144, 192, false), Netzdatei.mitGroesse(datei(288, 512, true), 192, 144))
        assertTrue(runCatching { Netzdatei.mitGroesse(datei(288, 512, true), 190, 144) }.isFailure)
        assertTrue(runCatching { Netzdatei.mitGroesse(datei(288, 512, true).copyOf(3000), 192, 144) }.isFailure)
    }

    /** Jedes Bild ist an seiner Helligkeit zu erkennen; so lässt sich mitschreiben, welche Bilder das Netz wann sieht. */
    @Test
    fun `Netz sieht nur dort erneut hin, wo der Ball kurz fehlt`() {
        val n = Auswerter.B * Auswerter.H
        fun fenster(fps: Double, art: Durchlaeufe, zahl: Int, ball: (List<Int>, Int) -> Boolean): Pair<List<List<Int>>, List<Boolean>> {
            val gesehen = ArrayList<List<Int>>()
            val netz = Ballnetz { e ->
                val ids = List(3) { k -> val g = e[(3 * k + 1) * n + n / 2 + Auswerter.B / 2].toInt() and 255; (0 until 200).first { YuvBild.rgb(16 + it, 128, 128) and 255 == g } }
                gesehen += ids
                ByteArray(3 * n).also { z -> for (k in 0..2) if (ball(ids, k)) z[k * n + n / 2 + Auswerter.B / 2] = -1 }
            }
            fun bild(b: YuvBild, i: Int) = b.also { it.y.fill((16 + i).toByte()); it.u.fill(-128); it.v.fill(-128) }
            val a = Auswerter(fps, bild(YuvBild(W, H), 0), Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 1.0), netz, durchlaeufe = art)
            return a.use { for (i in 0 until zahl) a.bild(bild(a.leeresBild(), i)); gesehen to a.fertig().messdaten!!.netz.map { it.isNotEmpty() } }
        }
        for ((fps, d) in listOf(30.0 to 1, 60.0 to 2)) {
            // Ball in den Bildern 60 bis 80; Bild 70 erkennt das Netz nur, wenn es das erste des Fensters ist, Bild 75 nie
            fun ball(ids: List<Int>, k: Int) = ids[k] in 60..80 && ids[k] != 75 && (ids[k] != 70 || k == 0)
            val (oft, da) = fenster(fps, Durchlaeufe.LUECKEN, 121, ::ball)
            assertEquals(emptyList<List<Int>>(), oft.filter { (x, y, z) -> z != 120 && (y - x != d || z - y != d) })
            assertEquals(oft.size, oft.toSet().size)
            assertEquals((0..120).toSet(), oft.flatten().toSet())
            assertEquals(((60..80) - 75).toList(), da.indices.filter { da[it] })
            assertEquals(3, oft.count { 75 in it }) // vergeblich, aber alle Möglichkeiten versucht
            assertEquals(1, oft.count { 20 in it }) // weit weg vom Ball
            assertTrue("${oft.size} Fenster", oft.size <= 121 * 2 / 3)
            val (einmal, nur) = fenster(fps, Durchlaeufe.EINMAL, 121, ::ball)
            assertEquals(121 / 3, einmal.size) // für das letzte Bild allein lohnt es nicht
            assertEquals(19, nur.count { it }) // auch Bild 70 fehlt
            assertEquals(121 - 2 * d, fenster(fps, Durchlaeufe.DREIMAL, 121, ::ball).first.size)
        }
    }

    /** Die C-Schleifen müssen Bit für Bit dasselbe liefern; hier mit Rauschen, Spielern, Ausblendung und verrutschter Kamera. */
    @Test
    fun `C rechnet genau wie Kotlin`() {
        org.junit.Assume.assumeTrue("kein C-Übersetzer", File("/usr/bin/cc").exists())
        assertTrue("libballistic.so nicht geladen", Nativ.an)
        val fps = 30.0
        val gerade = Szene(W, H, menschen = true); val schief = Szene(W, H, VERRUTSCHT, menschen = true)
        fun messdaten(): String {
            val z = Random(8)
            val a = Auswerter(fps, gerade.leer, Kalibrierung(kamera, Linse(-0.01, 0.002, W, H), 0.5, 100, 1.0), Szene.GELB_NETZ, intArrayOf(1101, 0, W, 301), Durchlaeufe.LUECKEN)
            return a.use {
                for (i in 0 until 130) a.bild(a.leeresBild().also { b ->
                    (if (i < 40) gerade else schief).zeichne(b, i % 40 / fps)
                    for (e in listOf(b.y, b.u, b.v)) for (k in 0 until 200_000) { val o = z.nextInt(e.size); e[o] = (e[o] + z.nextInt(-9, 10)).toByte() }
                })
                a.fertig().messdaten!!.text()
            }
        }
        val c = messdaten()
        try { Nativ.an = false; assertEquals(messdaten(), c) } finally { Nativ.an = true }
        assertTrue(c.lines().count { it.substringAfter(';').length > 20 } > 60) // es war auch etwas zu sehen
    }

    /** Solange die Kamera steht, wird kaum gemessen; jeder Ruck ab einem Pixel fällt trotzdem gleich auf. Kleinere sieht spätestens die Messung nach 1 s. */
    @Test
    fun `Kameralage nur bei Bedarf`() {
        val f = kamera.f
        val start = VERRUTSCHT
        val bild = YuvBild(W, H)
        /** Szene um w gedreht, dazu Rauschen, wechselnde Helligkeit und jemand, der durchs Bild läuft. */
        fun zeichne(w: DoubleArray, i: Int, vorn: Boolean = false): YuvBild {
            Drehung.zurueck(szene.leer, DoubleArray(3) { -w[it] }, f).y.copyInto(bild.y)
            val z = Random(i)
            for (o in bild.y.indices) bild.y[o] = ((bild.y[o].toInt() and 255) + z.nextInt(-4, 5) + i % 6).coerceIn(0, 255).toByte()
            val x = 60 + 47 * (i % 20)
            for (y in (if (vorn) 60 else 400) until H) bild.y.fill(200.toByte(), y * W + x, y * W + x + if (vorn) 300 else 80)
            return bild
        }
        val bezug = Bezugsbild(szene.leer, f)
        val probe = Ruheprobe(bezug)
        assertFalse(probe.still(szene.leer)) // noch nichts gemerkt
        probe.merke(zeichne(start, 1), start)
        for (i in 2..6) assertTrue("Bild $i: ${probe.weg(zeichne(start, i))}", probe.still(zeichne(start, i)))
        for (px in listOf(1.0, 3.0, 10.0, 30.0, 80.0)) for (achse in 0..2) {
            val w = DoubleArray(3) { start[it] + if (it == achse) px / f else 0.0 }
            assertFalse("$px Pixel um Achse $achse: ${probe.weg(zeichne(w, 7))}", probe.still(zeichne(w, 7)))
        }

        // 6 s Ruhe, ab 2 s geht jemand dicht vor der Kamera vorbei, danach ein Ruck von 1,5 Pixel, zuletzt neigt sich das Handy langsam
        val v = Kameraverfolger(bezug, 10.0); val immer = Kameraverfolger(bezug, 10.0, immerVoll = true)
        fun lage(i: Int) = DoubleArray(3) { start[it] + if (it != 0) 0.0 else (if (i < 60) 0.0 else 1.5 + maxOf(0, i - 80) * 0.02) / f }
        var vorher = 0
        for (i in 0 until 140) {
            val b = zeichne(lage(i), i, vorn = i in 20 until 40)
            v.bild(i, b); immer.bild(i, b)
            if (i == 19) assertTrue("${v.volle} von 20 voll", v.volle <= 10)
            if (i == 59) { assertTrue("${v.volle} von 60 voll", v.volle <= 40); vorher = v.volle }
            if (i == 64) assertEquals("Ruck von 1,5 Pixel nicht gleich bemerkt", vorher + 5, v.volle)
        }
        // Die Szene hat wenig Struktur, dort streut schon jede volle Messung; schlechter darf es nicht werden
        val l = v.jeBild(140)!!
        fun daneben(l: List<DoubleArray>) = (0 until 140).filter { it !in 57..63 }.maxOf { Drehung.weite(Drehung.relativ(lage(it), l[it]), f, W, H) }
        val soll = daneben(immer.jeBild(140)!!)
        assertTrue("${daneben(l)} statt $soll Pixel daneben", daneben(l) < soll + 0.1 && soll < 2)
    }

    /**
     * In einem Video gingen nach drei Minuten Flutlichter an, und die Kamera kippte. Davor war das Bild dem Standbild so unähnlich,
     * dass die Stellung als unbekannt galt und nichts ausgewertet wurde.
     */
    @Test
    fun `In anderem Licht entscheiden die Platzlinien, wohin die Kamera zeigt`() {
        val f = kamera.f
        val kal = Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 0.9)
        /** Flecken wie Schatten und Lichter, in Kacheln von s Pixeln. */
        fun flecken(samen: Int, s: Int): IntArray { val z = Random(samen); val k = IntArray((W / s + 1) * (H / s + 1)) { z.nextInt(-45, 46) }; return IntArray(W * H) { k[it / W / s * (W / s + 1) + it % W / s] } }
        fun bild(anteil: Double, samen: Int, mitLinien: Boolean = true): YuvBild {
            val a = flecken(1, 12); val b = flecken(samen, 12)
            val aus = YuvBild(W, H); szene.leer.u.copyInto(aus.u); szene.leer.v.copyInto(aus.v)
            for (i in aus.y.indices) {
                val l = szene.leer.y[i].toInt() and 255
                aus.y[i] = (if (mitLinien && l > 180) l else (90 + anteil * a[i] + (1 - anteil) * b[i]).toInt()).coerceIn(0, 255).toByte()
            }
            return aus
        }
        val bezug = Bezugsbild(bild(1.0, 1), f)
        val abend = Drehung.zurueck(bild(ABENDLICHT, 2), DoubleArray(3) { -VERRUTSCHT[it] }, f)
        val fremd = bild(0.0, 3, mitLinien = false)
        val fund = bezug.finde(abend)
        assertTrue("Ähnlichkeit ${fund.aehnlich}", fund.aehnlich in 0.25..0.45 && !fund.gefunden)
        assertTrue(kal.passtIn(abend, VERRUTSCHT) && !kal.passtIn(abend, DoubleArray(3) { VERRUTSCHT[it] + if (it == 0) 15 / f else 0.0 }) && !kal.passtIn(fremd, DoubleArray(3)))
        fun lagen(b: YuvBild, linien: ((YuvBild, DoubleArray) -> Boolean)?) = Kameraverfolger(bezug, 10.0, linien = linien).also { v -> for (i in 0 until 12) v.bild(i, b) }.jeBild(12)
        assertEquals(null, lagen(abend, null))
        val w = lagen(abend, kal::passtIn)!!.last()
        assertTrue("${Drehung.weite(Drehung.relativ(VERRUTSCHT, w), f, W, H)} Pixel daneben", Drehung.weite(Drehung.relativ(VERRUTSCHT, w), f, W, H) < 2.5)
        assertEquals(null, lagen(fremd, kal::passtIn))
    }

    /** Abgebrochen wird mitten im Ballwechsel, beim Verrutschen der Kamera und kurz vor Schluss, auch hart ohne Vorwarnung. */
    @Test
    fun `Nach einem Abbruch geht es weiter, als wäre nichts gewesen`() {
        val fps = 30.0; val zahl = 155
        val gerade = Szene(W, H, menschen = true); val schief = Szene(W, H, VERRUTSCHT, menschen = true)
        fun bild(b: YuvBild, i: Int) {
            (if (i < 40) gerade else schief).zeichne(b, i % 40 / fps)
            val z = Random(i)
            for (e in listOf(b.y, b.u, b.v)) repeat(20_000) { val o = z.nextInt(e.size); e[o] = (e[o] + z.nextInt(-9, 10)).toByte() }
            // Eine Tasche steht neu da: Sie wird erst nach 3 s zum Hintergrund, und bis dahin ist zweimal abgebrochen worden
            if (i >= 45) for (y in 560 until 640) {
                b.y.fill(210.toByte(), y * W + 1100, y * W + 1160)
                for (e in listOf(b.u, b.v)) e.fill(-128, y / 2 * W / 2 + 550, y / 2 * W / 2 + 580)
            }
        }
        val kal = Kalibrierung(kamera, Linse(0.01, -0.002, W, H), 0.5, 100, 1.0)
        val ordner = File.createTempFile("stand", "").also { it.delete() }
        try {
            for (art in Durchlaeufe.entries) {
                fun neu(z: Zwischenstand?) = Auswerter(fps, gerade.leer, kal, Szene.GELB_NETZ, intArrayOf(1101, 0, W, 301), art, zwischenstand = z)
                val ganz = neu(null).use { a -> for (i in 0 until zahl) a.bild(a.leeresBild().also { bild(it, i) }); a.fertig().messdaten!!.text() }
                val tasche = Messdaten.lies(ganz.lineSequence()).bewegt.map { b -> b.spieler.any { it.x in 1050.0..1110.0 && it.b < 120 } }
                assertTrue("$art: " + tasche.indices.filter { tasche[it] }, tasche[100] && !tasche[150])
                val stand = { ms: Long -> Zwischenstand(ordner, ms) }
                stand(0).beginne(Zwischenstand.Auftrag(fps, gerade.leer, kal, null, art, false, zahl))
                assertEquals(0, stand(0).bis())
                var weiter = 0
                for ((k, bis) in listOf(31, 44, 71, 118, zahl).withIndex()) {
                    // Beim ersten und dritten Mal hart: Es gilt, was bis dahin nebenbei gesichert wurde
                    val hart = k % 2 == 0
                    neu(stand(if (hart) 0 else 60_000)).use { a ->
                        assertEquals("$art, Teil $k", weiter, stand(0).bis())
                        assertTrue("$art: Bild ${a.weiterAb} statt kurz vor $weiter", a.weiterAb in weiter - 25..weiter)
                        assertEquals(1000L * a.weiterAb - (if (a.weiterAb == weiter && weiter > 0) 999 else 0), a.weiterZeit)
                        for (i in a.weiterAb until bis) a.bild(a.leeresBild().also { bild(it, i) }, 1000L * i)
                        if (bis == zahl) assertEquals("$art", ganz, a.fertig().messdaten!!.text()) else if (!hart) a.unterbrich()
                        assertEquals(null, a.sicherungsfehler)
                    }
                    weiter = stand(0).bis()
                    assertTrue("$art, Teil $k: bis $weiter von $bis gesichert", if (hart && bis < zahl) weiter in 1..bis else weiter == bis)
                    File(ordner, "verlauf").appendBytes(ByteArray(777) { 1 }) // mitten im nächsten Schreiben ausgegangen
                }
            }
        } finally { ordner.deleteRecursively() }
    }

    @Test
    fun `Zwischenstand merkt sich, womit ausgewertet wurde`() {
        val ordner = File.createTempFile("stand", "").also { it.delete() }
        try {
            val z = Zwischenstand(ordner)
            assertEquals(null, z.auftrag())
            val kal = Kalibrierung(kamera, Linse(0.03, -0.01, W, H), 0.7, 321, 0.8, vonHand = true)
            z.beginne(Zwischenstand.Auftrag(29.97, szene.leer, kal, intArrayOf(1, 2, 3, 4), Durchlaeufe.LUECKEN, true, 4321, "Anna & Ben"))
            val a = Zwischenstand(ordner).auftrag()!!
            assertTrue(a.hintergrund.y.contentEquals(szene.leer.y) && a.hintergrund.u.contentEquals(szene.leer.u) && a.hintergrund.v.contentEquals(szene.leer.v))
            assertTrue(a.kal.kamera.r.contentEquals(kamera.r) && a.kal.kamera.t.contentEquals(kamera.t) && a.ausblenden.contentEquals(intArrayOf(1, 2, 3, 4)))
            assertEquals(listOf(29.97, kamera.f, 0.03, -0.01, 0.7, 0.8), a.kal.run { listOf(a.fps, this.kamera.f, linse.k1, linse.k2, fehlerPx, deckung) })
            assertEquals(listOf(321, true, Durchlaeufe.LUECKEN, true, 4321, "Anna & Ben"), listOf(a.kal.punkte, a.kal.vonHand, a.durchlaeufe, a.doppel, a.bilder, a.zusatz))
            // Von einer anderen Fassung: gilt nicht
            val datei = File(ordner, "auftrag"); val b = datei.readBytes(); b[3]++; datei.writeBytes(b)
            assertEquals(null, z.auftrag())
            z.loesche()
            assertTrue(!ordner.exists())
        } finally { ordner.deleteRecursively() }
    }

    /** Ein voller Speicher darf die Auswertung nicht kosten. */
    @Test
    fun `Ohne Platz zum Sichern geht die Auswertung trotzdem zu Ende`() {
        val datei = File.createTempFile("voll", "") // ein Ordner lässt sich hier nicht anlegen
        try {
            val a = Auswerter(30.0, szene.leer, Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 1.0), Szene.GELB_NETZ, zwischenstand = Zwischenstand(File(datei, "x"), 0))
            a.use {
                repeat(20) { i -> a.bild(a.leeresBild().also { szene.zeichne(it, i / 30.0) }) }
                assertEquals(20, a.fertig().spur.groesse)
            }
            assertTrue(a.sicherungsfehler != null)
        } finally { datei.delete() }
    }

    @Test
    fun `Standbild bleibt scharf, wenn die Kamera verrutscht und absackt`() {
        val vorher = szene.leer
        val nachher = List(7) { Szene(W, H, DoubleArray(3) { c -> VERRUTSCHT[c] * (1 - 0.03 * it) }).leer }
        val bilder = MutableList(31) { if (it < 9) vorher else nachher[(it - 9) * 7 / 22] }
        val grob = PUNKTE.associateWith { n -> val q = Platz.PUNKTE.getValue(n); Szene(W, H, DoubleArray(3) { VERRUTSCHT[it] * 0.9 }).kamera.projiziere(q[0], q[1]) }
        val einfach = Kalibrierung.ausLinien(YuvBild.median(bilder).grau(), grob)
        val s = Standbild.aus(bilder)
        val k = Kalibrierung.ausLinien(s.bild.grau(), grob)
        assertTrue("Deckung ${k.deckung}, ohne Ausgleich ${einfach.deckung}", k.deckung > 0.85 && k.deckung > einfach.deckung)
        assertEquals(3.0, k.kamera.zentrum[2], 0.1)
        assertTrue(s.verschiebung.joinToString(), s.verschiebung.take(9).all { it > 30 } && s.verschiebung.drop(9).all { it < 12 })
    }

    @Test
    fun `Eigene Punkte reichen, wenn keine Linien zu finden sind`() {
        val leer = YuvBild(W, H).also { it.y.fill(80) }
        val grob = PUNKTE.withIndex().associate { (i, n) -> val q = Platz.PUNKTE.getValue(n); n to kamera.projiziere(q[0], q[1]).also { it[i % 2] += 1.0 } }
        assertTrue(runCatching { Kalibrierung.ausLinien(leer.grau(), grob) }.isFailure)
        val k = Kalibrierung.ausPunkten(leer.grau(), grob)
        assertTrue(k.vonHand && !k.passt)
        assertEquals(3.0, k.kamera.zentrum[2], 0.25)
    }

    @Test
    fun `Versetzte Kamera faellt an den Linien auf`() {
        val l = Linienkontrolle(30.0)
        // 60 Messungen im Abstand von 1 s: ein einzelner Aussetzer (Spieler) und ab 40 s eine versetzte Kamera
        for (i in 0 until 60) l.messung(30 * i, if (i == 12) 0.2 else if (i < 40) 0.8 else 0.25)
        assertEquals(listOf(1185..1799), l.daneben(1800))
        val blass = Linienkontrolle(30.0)
        for (i in 0 until 60) blass.messung(30 * i, if (i < 40) 0.3 else 0.05)
        assertEquals(emptyList<IntRange>(), blass.daneben(1800))
    }

    @Test
    fun `Messdaten aus der Datei ergeben dieselbe Auswertung`() {
        val z = Random(5)
        val s = szenen().first { it.name.contains("aufschlag") || it.aufschlaege.isNotEmpty() }
        val n = s.spur.size
        val m = Messdaten(
            s.fps, 1920, 1080, s.kamera, Linse(0.03, -0.01, 1920, 1080), false,
            List(n) { i -> listOfNotNull(s.spur[i].takeIf { !it[0].isNaN() }?.let { doubleArrayOf(it[0] + z.nextDouble(-0.3, 0.3), it[1]) }) },
            List(n) { i -> if (i % 5 > 0) Bewegt.NICHTS else Bewegt(listOf(doubleArrayOf(z.nextDouble(1920.0), 200.0)), listOf(Kasten(800.0, 420.0, 60.0, 130.0)), emptyList()) },
            s.schnitte, s.vermutet, List(n) { doubleArrayOf(it * 1e-7, 0.0, -1e-5) }, listOf(40 to 12.345678901), listOf(3..7),
            Knalle(doubleArrayOf(1.23456789, 2.5), doubleArrayOf(12.345, 30.0)),
        )
        val datei = m.text()
        val gehoert = Messdaten.lies(m.mit(Knalle(doubleArrayOf(7.0), doubleArrayOf(9.6), 9.0, listOf(1.0..3.00004, 6.5..8.5)), emptyList()).text().lineSequence()).knalle!!
        assertEquals(listOf(1.0..3.0, 6.5..8.5), gehoert.gehoert)
        assertTrue(gehoert.t.toList() == listOf(7.0) && gehoert.anstieg.toList() == listOf(9.6) && gehoert.ab == 9.0)
        // 0.21.0 merkte sich nur die lauten Knalle und schrieb das nicht dazu
        assertEquals(12.0, Messdaten.lies(datei.replace("knalle ab90", "knalle").lineSequence()).knalle!!.ab, 0.0)
        // Messdaten von früher haben keine Zeile mit Knallen, ein stilles Video hat eine leere
        val zeile = datei.lineSequence().filter { !it.startsWith("knalle") }.joinToString("\n")
        assertNull(Messdaten.lies(zeile.lineSequence()).knalle)
        assertEquals(zeile, m.mit(null, emptyList()).text())
        assertEquals(0, Messdaten.lies(m.mit(Knalle(DoubleArray(0), DoubleArray(0)), emptyList()).text().lineSequence()).knalle!!.t.size)
        val g = Messdaten.lies(datei.lineSequence())
        assertEquals(datei, g.text())
        val a = m.werteAus(); val b = g.werteAus()
        assertTrue("${a.protokoll}", a.ereignisse.size >= 2)
        assertEquals(a.protokoll, b.protokoll)
        assertTrue(a.spur.u.contentEquals(b.spur.u) && a.spur.v.contentEquals(b.spur.v))
        assertEquals(a.punkte.map { it.t }, b.punkte.map { it.t })
        assertEquals(a.punkte.size, a.vorschlaege.size)
        assertEquals(a.ereignisse.map { it.rechts }, b.ereignisse.map { it.rechts })
        assertEquals(a.vorschlaege.map { it.ende.vorn to it.ende.grund }, b.vorschlaege.map { it.ende.vorn to it.ende.grund })
    }

    @Test
    fun `Vorhand und Rückhand an der Schulterdrehung`() {
        // Deutlich gedreht zählt der Ball nicht, sonst müssen beide passen; ist niemand zu erkennen, entscheidet er allein
        for ((d, rechts, links) in listOf(
            Triple(0.5, List(3) { Schlagart.VORHAND }, List(3) { Schlagart.RUECKHAND }), Triple(-0.5, List(3) { Schlagart.RUECKHAND }, List(3) { Schlagart.VORHAND }),
            Triple(0.1, listOf(Schlagart.VORHAND, null, null), listOf(Schlagart.RUECKHAND, null, null)),
            Triple(Double.NaN, listOf(Schlagart.VORHAND, Schlagart.RUECKHAND, null), listOf(Schlagart.RUECKHAND, Schlagart.VORHAND, null)),
        )) for ((soll, hand) in listOf(rechts to false, links to true)) assertEquals("$d $hand", soll, listOf(true, false, null).map { Schlagart.aus(it, Haltung(1.0, Seite.VORN, d), hand) })
        assertEquals(Schlagart.RUECKHAND, Schlagart.aus(false, null, false)) // noch nicht angesehen
        assertEquals(listOf(false, false, true), listOf(true, false, null).map { Schlagart.unsicher(it, null) })

        // 12, 9 und 6 Bilder vor dem Treffer bei 30 Bildern je Sekunde, bei 60 dieselben Zeiten; fehlt der Kasten, gilt der nächste
        val k = Kasten(100.0, 50.0, 40.0, 100.0)
        assertEquals(listOf(48, 51, 54), Koerper.blick(2.0, Seite.VORN, 30.0, 500) { k }!!.bilder.map { it.first })
        assertEquals(listOf(96, 102, 108), Koerper.blick(2.0, Seite.VORN, 60.0, 500) { k }!!.bilder.map { it.first })
        Koerper.blick(2.0, Seite.VORN, 30.0, 500) { i -> Kasten(i.toDouble(), 0.0, 1.0, 1.0).takeIf { i % 20 == 10 } }!!.bilder.let { assertEquals(listOf(50.0, 50.0, 50.0), it.map { (_, q) -> q!!.x }) }
        assertNull(Koerper.blick(2.0, Seite.VORN, 30.0, 500) { i -> k.takeIf { i > 80 } })
        assertEquals(List(3) { null }, Koerper.blick(2.0, Seite.VORN, 30.0, 500, k) { null }!!.bilder.map { it.second }) // der Ball verrät, wo er steht
        assertNull(Koerper.blick(0.25, Seite.VORN, 30.0, 500, k) { k }) // nur ein Bild davor

        // Vorn liegt die Schulter hinten, die näher an der Kamera ist; ein Ausreißer zählt nicht, ein einzelnes Bild genügt nicht
        fun netz(d: Double) = FloatArray(Koerper.WERTE).also { it[5 * 12 + 2] = (d / 1.5 * 256).toFloat() }
        fun haltung(s: Seite, je: List<Double?>) = Blick(1.0, s, List(je.size) { it to k }).run { je.forEachIndexed { i, d -> sieh(i) { q -> assertTrue(q === k); d?.let(::netz) } }; haltung()!!.drehung!! }
        assertEquals(0.5, haltung(Seite.VORN, listOf(-0.5, 0.9, -0.6)), 1e-6)
        assertEquals(-0.55, haltung(Seite.HINTEN, listOf(-0.5, null, -0.6)), 1e-6)
        assertTrue(haltung(Seite.VORN, listOf(null, 0.5, null)).isNaN())
        // Endet das Video früher, ist der Schlag nicht angesehen; das ist etwas anderes, als niemanden zu erkennen
        fun teil(vararg je: Double?) = Blick(1.0, Seite.HINTEN, List(3) { it to k }).run { je.forEachIndexed { i, d -> sieh(i) { d?.let(::netz) } }; haltung() }
        for (h in listOf(teil(), teil(0.5), teil(null, null), teil(0.5, null))) assertNull(h)
        assertEquals(0.5, teil(0.5, 0.5)!!.drehung!!, 1e-6)
    }

    /** Ohne Kasten sucht der Blick den Spieler neben dem Ball, wie `test_look_uses_the_box_and_searches_at_the_ball_without_one` in Python. */
    @Test
    fun `Spieler neben dem Ball gesucht`() {
        /** Gelenknetz, das genau einen Menschen sieht: Mitte (500, 400), h Pixel hoch. */
        fun sieh(amBall: Kasten?, h: Double): Pair<Blick, List<Kasten>> {
            val b = Blick(1.0, Seite.HINTEN, List(3) { it to null }, amBall); val rufe = ArrayList<Kasten>()
            for (k in 0..2) b.sieh(k) { a ->
                rufe += a
                val kante = 1.5 * a.h; val u = a.x + a.b / 2; val v = a.y + a.h / 2
                if (Math.abs(500 - u) > 0.3 * kante || Math.abs(400 - v) > 0.3 * kante || h !in 0.3 * kante..0.95 * kante) null else FloatArray(Koerper.WERTE).also { n ->
                    for (p in 0..32) { n[5 * p] = ((500 - u) / kante * 256 + 128).toFloat(); n[5 * p + 1] = ((400 - v) / kante * 256 + 128).toFloat() }
                    val halb = (h / 1.12 / 2 / kante * 256).toFloat()
                    n[1] -= halb; for (p in 27..32) n[5 * p + 1] += halb
                    n[5 * 12 + 2] = (0.4 * h / kante * 256).toFloat()
                }
            }
            return b to rufe
        }
        val (b, rufe) = sieh(Koerper.mensch(560.0, 395.0, 110.0), 100.0) // Ball rechts neben ihm, Größe nur ungefähr bekannt
        assertEquals(0.4, b.haltung()!!.drehung!!, 1e-5)
        assertTrue("${rufe.size} Läufe", rufe.size <= 6)
        rufe.last().let { assertEquals(500.0, it.x, 0.01); assertEquals(350.0, it.y, 0.01); assertEquals(100.0, it.h, 0.01) } // beim nächsten Bild gleich an der Stelle
        for ((stelle, h) in listOf(Koerper.mensch(560.0, 395.0, 250.0) to 100.0, Koerper.mensch(560.0, 395.0, 110.0) to 300.0, null to 100.0)) assertTrue(sieh(stelle, h).first.haltung()!!.drehung!!.isNaN())

        // Neben dem Ball ist ein Mensch so groß, wie die Kamera es sagt; ohne brauchbaren Treffpunkt steht er an der Grundlinie
        val kam = szenen().first().kamera
        for ((s, y) in listOf(Seite.HINTEN to 12.0, Seite.VORN to -12.0)) {
            val ball = kam.projiziere(1.0, y, 1.0); val fuss = kam.projiziere(1.0, y, 0.0)[1]; val kopf = kam.projiziere(1.0, y, 1.8)[1]
            val (hoch, tiefer) = Koerper.nebenBall(kam, ball, s, y)!!
            assertEquals(fuss - kopf, hoch, 1e-6); assertEquals((fuss + kopf) / 2, ball[1] + tiefer, 1e-6)
            assertEquals(Koerper.nebenBall(kam, ball, s, 0.0), Koerper.nebenBall(kam, ball, s, -y))
        }
    }

    @Test
    fun `Breite Suche wie in Python`() {
        fun zahlen(s: String) = if (s.isEmpty()) emptyList() else s.split(";").map { q -> q.split(",").map { it.toDouble() } }
        fun leute(s: String) = zahlen(s).map { (sicher, x, y, b, h) -> Mensch(sicher, x, y, b, h) }
        fun streifen(s: String) = zahlen(s).single().let { (x1, x2, y, h) -> Streifen(x1, x2, y, h) }
        fun werte(m: Mensch) = listOf(m.sicher, m.x, m.y, m.b, m.h)
        val gesucht = vorlage("streifen"); assertEquals(100, gesucht.size)
        for (z in gesucht) {
            val (s, kacheln, gefunden, soll) = z.split("|")
            val k = streifen(s).kacheln()
            assertEquals(z, zahlen(kacheln).size, k.size)
            zahlen(kacheln).zip(k) { (x, y, kante), q -> assertEquals(z, x, q.x, 1e-9); assertEquals(z, y, q.y, 1e-9); assertEquals(z, kante, q.kante, 1e-9) }
            assertEquals(z, leute(soll).map(::werte), streifen(s).leute(leute(gefunden)).map(::werte))
        }
        assertTrue(gesucht.count { it.split("|")[1].split(";").size > 1 } > 20 && gesucht.count { it.split("|")[3].contains(";") } > 20)
        val verfolgt = vorlage("verfolgt"); assertEquals(200, verfolgt.size)
        for (z in verfolgt) {
            val (s, ball, bilder, soll) = z.split("|")
            assertEquals(z, if (soll == "-") null else soll.split(",").map { it.toIntOrNull() }, streifen(s).verfolge(bilder.split("/").map(::leute), ball.toDoubleOrNull()))
        }
        assertTrue(verfolgt.count { it.endsWith("|-") } in 20..150)
    }

    /** Ohne Kasten und ohne Ball wird hinten die ganze Platzbreite abgesucht, wie `test_look_searches_the_whole_width` in Python. */
    @Test
    fun `Spieler auf der ganzen Platzbreite gesucht`() {
        val s = Streifen(300.0, 1020.0, 400.0, 60.0); val k = Kasten(690.0, 370.0, 20.0, 60.0)
        // Einer schaut zu, der andere läuft und holt aus
        fun zuschauer() = Mensch(0.8, 400.0, 400.0, 20.0, 60.0)
        fun laeufer(i: Int) = Mensch(0.6, 700.0 + 25 * i, 405.0, 20.0, 58.0)
        fun sieh(amBall: Kasten? = null, kasten: Kasten? = null, streifen: Streifen? = s, finder: (Int) -> List<Mensch>?): Pair<Haltung, Int> {
            val b = Blick(1.0, Seite.HINTEN, List(3) { it to kasten }, amBall, streifen); var gerufen = 0
            for (i in 0..2) b.sieh(i, { q -> assertTrue(q === s); gerufen++; finder(i) }) { a ->
                val x = a.x + a.b / 2
                if (kasten == null && a.h != 60.0 && a.h != 58.0) null else FloatArray(Koerper.WERTE).also { it[5 * 12 + 2] = ((if (x < 500) -0.5 else 0.4) / 1.5 * 256).toFloat() }
            }
            return b.haltung()!! to gerufen
        }
        sieh { listOf(zuschauer(), laeufer(it)) }.let { (h, n) -> assertEquals(0.4, h.drehung!!, 1e-6); assertTrue(h.ueberall && !h.offen); assertEquals(3, n) }
        // Der Ball entscheidet, wenn er im Streifen ist; gefunden wird neben ihm niemand, weil er zu groß geschätzt ist
        sieh(Koerper.mensch(390.0, 400.0, 200.0)) { listOf(zuschauer(), laeufer(it)) }.let { (h, _) -> assertEquals(-0.5, h.drehung!!, 1e-6) }
        // Im Kasten erkannt: nicht gesucht
        sieh(kasten = k) { error("gesucht") }.let { (h, n) -> assertEquals(0.4, h.drehung!!, 1e-6); assertEquals(0, n); assertFalse(h.ueberall) }
        // Nur in einem Bild, in gar keinem; ohne Finder lohnt es sich später noch einmal
        sieh { i -> if (i == 1) listOf(laeufer(1)) else emptyList() }.let { (h, _) -> assertTrue(h.drehung!!.isNaN() && h.ueberall && !h.offen) }
        sieh { emptyList() }.let { (h, _) -> assertTrue(h.drehung!!.isNaN() && h.ueberall && !h.offen) }
        sieh { null }.let { (h, _) -> assertTrue(h.drehung!!.isNaN() && !h.ueberall && h.offen) }
        sieh(streifen = null) { error("gesucht") }.let { (h, _) -> assertTrue(h.drehung!!.isNaN() && !h.ueberall && h.offen) }
        assertFalse(Haltung(1.0, Seite.VORN, Double.NaN).offen) // vorn wird nicht gesucht, also auch nicht noch einmal
        // Mit Streifen genügt die Zeit des Schlags
        Koerper.blick(2.0, Seite.HINTEN, 30.0, 500, null, s) { null }!!.let { assertEquals(listOf(48, 51, 54), it.bilder.map { b -> b.first }); assertTrue(it.streifen === s) }
        assertNull(Koerper.blick(0.25, Seite.HINTEN, 30.0, 500, null, s) { null })

        // Der Streifen liegt auf der Grundlinie, auch wenn die Linse verzerrt und die Kamera sich gedreht hat
        for (kam in szenen().map { it.kamera }.distinctBy { it.f to it.t.toList() }) {
            val w = Koerper.streifen(kam) { it }
            assertEquals(kam.projiziere(-10.0, 12.5, 0.9)[0], w.x1, 1e-6); assertEquals(kam.projiziere(10.0, 12.5, 0.9)[0], w.x2, 1e-6)
            assertEquals(kam.projiziere(0.0, 12.5, 0.0)[1] - kam.projiziere(0.0, 12.5, 1.8)[1], w.h, 1e-6)
            assertTrue("${w.kacheln().size} Kacheln", w.kacheln().size == 2)
            val v = Koerper.streifen(kam) { p -> doubleArrayOf(p[0] + 30, p[1] - 12) }
            assertEquals(w.x1 + 30, v.x1, 1e-6); assertEquals(w.y - 12, v.y, 1e-6); assertEquals(w.h, v.h, 1e-6)
        }
    }

    @Test
    fun `Eingabe und Ausgabe des Personenfinders`() {
        // Blau, Grün, Rot nacheinander von 0 bis 255; rechts neben dem Bild grau
        val b = YuvBild(W, H); b.y.fill(81); b.u.fill(90); b.v.fill(-16) // rot
        val k = Kachel(W.toDouble(), 300.0, 500.0)
        val e = java.nio.FloatBuffer.allocate(3 * Personen.KANTE * Personen.KANTE)
        Personen.ausschnitt(b, k, e)
        assertEquals(0, e.position())
        fun farbe(x: Int, z: Int) = List(3) { c -> e.get((c * Personen.KANTE + z) * Personen.KANTE + x) }
        for ((ist, soll) in farbe(100, 200).zip(listOf(0f, 0f, 255f)) + farbe(300, 200).zip(listOf(114f, 114f, 114f))) assertEquals(soll, ist, 3f)

        val n = java.nio.FloatBuffer.allocate(85 * Personen.STELLEN)
        fun setze(stelle: Int, vararg w: Float) = w.forEachIndexed { i, v -> n.put(85 * stelle + i, v) }
        setze(52 * 52 + 7 * 26 + 5, 0.25f, 0.5f, Math.log(2.0).toFloat(), Math.log(4.0).toFloat(), 0.8f, 0.5f) // Schritt 16, Spalte 5, Zeile 7
        setze(52 * 52 + 26 * 26 + 2 * 13 + 1, 0f, 0f, 0f, 0f, 0.9f, 0.1f, 0.9f) // ein Fahrrad
        setze(3, 0f, 0f, 0f, 0f, 0.3f, 0.4f) // zu unsicher
        val m = Personen.lies(n, k).single(); val f = 500.0 / 416
        assertEquals(0.4, m.sicher, 1e-6)
        assertEquals(W - 250 + 5.25 * 16 * f, m.x, 1e-3); assertEquals(50 + 7.5 * 16 * f, m.y, 1e-3); assertEquals(32 * f, m.b, 1e-3); assertEquals(64 * f, m.h, 1e-3)
        assertEquals(3549, Personen.STELLEN)
    }

    @Test
    fun `Ausschnitt für das Gelenknetz`() {
        // Der Ausschnitt ist ein Quadrat von anderthalb Kastenhöhen um den Spieler, neben dem Bild schwarz, vergrößert wie verkleinert
        for (hoehe in listOf(60.0, 400.0)) {
            val b = YuvBild(W, H); b.y.fill(126); b.u.fill(-128); b.v.fill(-128)
            val m = Kasten(W - 0.35 * hoehe, 100.0, 0.4 * hoehe, hoehe) // Mitte 0,15 Höhen vor dem rechten Rand
            fun fleck(u: Double, v: Double) { for (y in (v - 0.03 * hoehe).toInt()..(v + 0.03 * hoehe).toInt()) for (x in (u - 0.03 * hoehe).toInt()..(u + 0.03 * hoehe).toInt()) { b.y[y * W + x] = 81; b.u[y / 2 * W / 2 + x / 2] = 90; b.v[y / 2 * W / 2 + x / 2] = -16 } }
            fleck(m.x + m.b / 2 - 0.3 * hoehe, m.y + m.h / 2 + 0.2 * hoehe) // rot, links unter der Mitte
            val e = java.nio.FloatBuffer.allocate(3 * Koerper.KANTE * Koerper.KANTE)
            Koerper.ausschnitt(b, m, e)
            fun farbe(x: Double, y: Double) = (128 + (x / 1.5 * 256)).toInt().let { u -> (128 + (y / 1.5 * 256)).toInt().let { v -> List(3) { c -> e.get(3 * (v * 256 + u) + c) } } }
            for ((o, soll) in listOf((-0.3 to 0.2) to listOf(1f, 0f, 0f), (-0.3 to -0.2) to List(3) { 0.5f }, (0.1 to 0.2) to List(3) { 0.5f }, (0.2 to 0.2) to List(3) { 0f }))
                farbe(o.first, o.second).zip(soll).forEach { (ist, s) -> assertEquals("$hoehe $o", s, ist, 0.03f) }
        }
    }

    /** Messdaten mit mehreren Ballwechseln, in denen die Spieler rund um jeden Schlag zu sehen sind, und beide Spielerkästen. */
    private fun ballwechsel(s: Vorlage, imBild: ClosedFloatingPointRange<Double>): Pair<Messdaten, Bewegt> {
        val n = s.spur.size
        fun mensch(x: Double, y: Double) = s.kamera.projiziere(x, y, 0.0).let { f -> val h = f[1] - s.kamera.projiziere(x, y, 1.8)[1]; Kasten(f[0] - 0.2 * h, f[1] - h, 0.4 * h, h) }
        fun messdaten(leute: List<Bewegt>) = Messdaten(s.fps, 1920, 1080, s.kamera, Linse(0.0, 0.0, 1920, 1080), false, List(n) { i -> listOfNotNull(s.spur[i].takeIf { !it[0].isNaN() }) }, leute, s.schnitte, s.vermutet, null, emptyList(), emptyList())
        val treffer = messdaten(List(n) { Bewegt.NICHTS }).werteAus().ereignisse.filter { !it.aufsprung }.map { rundeGanz(it.t * s.fps) }
        val leute = Bewegt(emptyList(), listOf(mensch(0.5, -12.5), mensch(-0.5, 12.5)), emptyList())
        val m = messdaten(List(n) { i -> if (treffer.any { i in it + rundeGanz(imBild.start * s.fps)..it + rundeGanz(imBild.endInclusive * s.fps) }) leute else Bewegt.NICHTS })
        return m to leute
    }

    private fun imBallwechsel(r: Auswerter.Ergebnis) = r.ereignisse.filter { e -> !e.aufsprung && !e.aufschlag && r.vorschlaege.any { e.t > it.aufschlaege.last() && e.t < it.ende.t + 0.05 } }

    /** Angesehen wird jeder Schlag im Ballwechsel, aber nur einmal: Das Ergebnis steht danach in den Messdaten. */
    @Test
    fun `Schläge im Ballwechsel werden angesehen, und nur einmal`() {
        val s = szenen().first { it.aufschlaege.size >= 3 }
        // Zu sehen sind die Spieler erst kurz nach jedem Schlag: Für die Seite des Balls davor ist das zu spät, für die Haltung gilt der nächste Kasten
        val (m, leute) = ballwechsel(s, 0.27..0.35)
        val ohne = m.werteAus()
        var gefragt = emptyList<Blick>()
        val r = m.werteAus(sieh = { b -> gefragt = b; b.mapIndexed { i, q -> Haltung(q.t, q.seite, if (i == 1) Double.NaN else 0.123456 + 0.1 * i, ueberall = i == 1) } })
        val schlaege = imBallwechsel(r)
        assertTrue("${gefragt.size} angesehen", gefragt.size >= 2)
        assertEquals(schlaege.map { it.t to it.seite }, gefragt.map { it.t to it.seite })
        for (b in gefragt) assertTrue(b.bilder.all { (i, k) -> (k == null || k === leute.spieler[if (b.seite == Seite.VORN) 0 else 1]) && i < b.t * s.fps })
        assertEquals(schlaege.indices.map { if (it == 1) Double.NaN else Math.round(123.456 + 100 * it) / 1e3 }, schlaege.map { it.haltung!!.drehung })
        assertTrue(r.ereignisse.filter { it !in schlaege }.all { it.haltung == null })
        assertEquals(ohne.ereignisse.map { listOf(it.t, it.seite, it.rechts, it.volley) }, r.ereignisse.map { listOf(it.t, it.seite, it.rechts, it.volley) }) // sonst ändert sich nichts
        val g = Messdaten.lies(r.messdaten!!.text().lineSequence())
        assertEquals(r.messdaten!!.text(), g.text())
        val w = g.werteAus(sieh = { error("${it.size} noch einmal angesehen") })
        assertEquals(r.ereignisse.map { it.haltung?.drehung }, w.ereignisse.map { it.haltung?.drehung })
        assertEquals(m.text(), ohne.messdaten!!.text()) // ging es nicht, bleibt alles, wie es war, und beim nächsten Mal wird wieder gefragt
    }

    /** Bis 0.44 blieb hinten oft „niemand zu erkennen“: Mit der breiten Suche lohnt sich dort ein zweiter Blick, aber nur einer. */
    @Test
    fun `Wo hinten niemand erkannt wurde, wird noch einmal gesucht`() {
        val (m, _) = ballwechsel(szenen().first { it.aufschlaege.size >= 3 }, 0.27..0.35)
        val alt = Messdaten.lies(m.werteAus(sieh = { b -> b.map { Haltung(it.t, it.seite, Double.NaN) } }).messdaten!!.text().lineSequence())
        var gefragt = emptyList<Blick>()
        val r = alt.werteAus(sieh = { b -> gefragt = b; b.mapIndexed { i, q -> Haltung(q.t, q.seite, if (i == 0) 0.3 else Double.NaN, ueberall = true) } })
        val (hinten, vorn) = imBallwechsel(r).partition { it.seite == Seite.HINTEN }
        assertTrue("${hinten.size} hinten, ${vorn.size} vorn", hinten.size >= 2 && vorn.isNotEmpty())
        assertEquals(hinten.map { it.t }, gefragt.map { it.t })
        assertTrue(gefragt.all { it.seite == Seite.HINTEN && it.streifen != null })
        assertEquals(hinten.indices.map { if (it == 0) 0.3 else Double.NaN }, hinten.map { it.haltung!!.drehung })
        assertTrue(vorn.all { it.haltung!!.drehung!!.isNaN() && !it.haltung!!.ueberall })
        val neu = r.messdaten!!
        assertEquals(alt.haltungen.size, neu.haltungen.size) // ersetzt, nicht dazu
        val g = Messdaten.lies(neu.text().lineSequence())
        assertEquals(neu.text(), g.text()); assertEquals(neu.haltungen.map { it.ueberall }, g.haltungen.map { it.ueberall })
        g.werteAus(sieh = { error("${it.size} noch einmal angesehen") })
        assertEquals(alt.text(), alt.werteAus(sieh = { emptyList() }).messdaten!!.text()) // ist das Video weg, bleibt es, wie es war
    }

    /** Messdaten bis 0.31 kennen bei manchen Schlägen die Hände statt der Schultern. Ist das Video weg, darf keine Schlagart anders werden. */
    @Test
    fun `Alte Auswertung ohne Video bleibt wie mit 0_31, mit Video zählen die Schultern`() {
        val s = szenen().first { it.aufschlaege.size >= 3 }
        val laeufe = listOf(-0.3..0.3, 0.27..0.35).map { im -> // einmal verrät der Ball etwas, einmal nicht
            val text = ballwechsel(s, im).first.text()
            val schlaege = imBallwechsel(Messdaten.lies(text.lineSequence()).werteAus())
            assertTrue("${schlaege.size} Schläge", schlaege.size >= 4)
            val werte = listOf(200 to -200, -150 to 40, 50 to 100, null to 300, null to null)
            fun ort(e: Ereignis) = "${Math.round(e.t * 1e4)},${if (e.seite == Seite.VORN) 1 else 0}"
            val zeile = "haltung " + schlaege.withIndex().joinToString(" ") { (i, e) -> werte[i % 5].let { (r, l) -> "${ort(e)},${r ?: ""},${l ?: ""}" } }
            val alt = Messdaten.lies(text.replace("\nbilder ", "\n$zeile\nbilder ").lineSequence())
            assertTrue(zeile in alt.text().lines())

            // Die Regel von 0.31: zuerst der Ball, sonst die Schlaghand außerhalb der Zweifelzone
            fun frueher(i: Int, rechts: Boolean?, links: Boolean): Schlagart? {
                if (rechts != null) return if (rechts != links) Schlagart.VORHAND else Schlagart.RUECKHAND
                val hand = (if (links) werte[i % 5].second?.let { -it } else werte[i % 5].first) ?: return null
                return if (hand >= 80) Schlagart.VORHAND else if (hand <= -20) Schlagart.RUECKHAND else null
            }
            fun wieFrueher(r: Auswerter.Ergebnis, welche: (Int) -> Boolean = { true }) = imBallwechsel(r).forEachIndexed { i, e -> if (welche(i)) {
                for (links in listOf(false, true)) assertEquals("Schlag $i, links $links", frueher(i, e.rechts, links), Schlagart.aus(e.rechts, e.haltung, links))
            } }
            var gefragt = 0
            val ohne = alt.werteAus(sieh = { gefragt = it.size; emptyList() })
            wieFrueher(ohne)
            imBallwechsel(ohne).forEach { assertEquals(it.rechts == null, Schlagart.unsicher(it.rechts, it.haltung)) }
            assertEquals(schlaege.size, gefragt); assertEquals(alt.text(), ohne.messdaten!!.text()) // nächstes Mal wird wieder gefragt

            // Mit Video: Schlag 0 deutlich gedreht, bei Schlag 1 niemand zu erkennen, die übrigen nicht angesehen
            val mit = alt.werteAus(sieh = { b -> listOf(Haltung(b[0].t, b[0].seite, -0.5), Haltung(b[1].t, b[1].seite, Double.NaN, ueberall = true)) })
            wieFrueher(mit) { it > 1 }
            val neu = imBallwechsel(mit)
            assertEquals(listOf(false, true).map { Schlagart.aus(neu[1].rechts, null, it) }, listOf(false, true).map { Schlagart.aus(neu[1].rechts, neu[1].haltung, it) }) // nur der Ball
            assertEquals(listOf(Schlagart.RUECKHAND, Schlagart.VORHAND), listOf(false, true).map { Schlagart.aus(neu[0].rechts, neu[0].haltung, it) })
            assertEquals(listOf(false, true), neu.take(2).map { Schlagart.unsicher(it.rechts, it.haltung) })
            val gelesen = Messdaten.lies(mit.messdaten!!.text().lineSequence())
            assertEquals(mit.messdaten!!.text(), gelesen.text())
            assertEquals(listOf("haltung" to schlaege.size - 2, "schultern" to 2), gelesen.text().lines().filter { it.startsWith("haltung") || it.startsWith("schultern") }.map { it.substringBefore(' ') to it.split(" ").size - 1 })
            val nochmal = gelesen.werteAus(sieh = { gefragt = it.size; emptyList() })
            assertEquals(schlaege.size - 2, gefragt)
            wieFrueher(nochmal) { it > 1 }
            schlaege.count { it.rechts != null }
        }
        assertTrue("$laeufe", laeufe[0] > 0 && laeufe[1] == 0)
    }

    @Test
    fun `Animation zu einem knappen Ball wie in Python`() {
        val zeilen = javaClass.getResource("/referenz.txt")!!.readText().lines().filter { it.startsWith("nahaufnahme ") || it.startsWith("einstellung ") }
        var film: KnapperBall? = null
        var bilder = 0
        for (z in zeilen) {
            val q = z.substringAfter(' ').split("|")
            val w = q[0].split(" ").map { if (it == "-") Double.NaN else it.toDouble() }.toDoubleArray()
            if (z.startsWith("nahaufnahme")) {
                val k = Kamera(w[0], w.copyOfRange(1, 10), w.copyOfRange(10, 13), 1920, 1080)
                val p = doubleArrayOf(w[13], w[14], 0.0334)
                fun flug(v: DoubleArray, spin: Double, von: Double, bis: Double) = Flugbahn(10.0, p, v, spin, von, bis, Reihe(DoubleArray(0), DoubleArray(0), DoubleArray(0)))
                film = KnapperBall(flug(w.copyOfRange(15, 18), w[18], 9.7, 10.0), k, w[19], w[20], q[1], aufschlag = w[21] > 0)
                assertEquals(q.subList(2, 5), listOf(film.titel, film.urteil, film.text))
                assertArrayEquals(w.copyOfRange(22, 26), doubleArrayOf(film.richtung, *film.mass, film.luecke), 1e-6)
                continue
            }
            val e = film!!.bei(w[0])
            val ist = doubleArrayOf(e.videoS ?: Double.NaN, e.deckkraft, *e.kamera.r, *e.kamera.zentrum, e.linse, *(e.ball ?: DoubleArray(3) { Double.NaN }), e.dicht, e.spurVon, e.spurBis, e.spur, e.abdruck, e.ring, e.urteil)
            assertArrayEquals("bei ${w[0]} s", w.copyOfRange(1, w.size), ist, 2e-4)
            bilder++
        }
        assertEquals(280, bilder)
    }

    @Test
    fun `Animation aus einer gespeicherten Auswertung`() {
        val kamera = Kamera.blickAuf(doubleArrayOf(0.3, -18.2, 1.6), doubleArrayOf(0.0, 1.0, 0.0), 74.0, 1920, 1080)
        val linse = Linse(-0.08, 0.01, 1920, 1080)
        val p = doubleArrayOf(4.2, -9.0, Platz.BALLRADIUS)
        fun flug(v: DoubleArray) = Flugbahn(5.0, p, v, 0.1, 4.0, 6.0, Reihe(DoubleArray(0), DoubleArray(0), DoubleArray(0)))
        val vor = flug(doubleArrayOf(2.0, -20.0, -5.5)); val nach = flug(doubleArrayOf(1.5, -13.0, 4.0))
        val fps = 50.0
        val lagen = List(400) { doubleArrayOf(0.004 * sin(it / 30.0), 0.01, -0.002) } // die Kamera steht anders als beim Kalibrieren und wackelt
        fun spur(gesehen: (Double) -> Boolean): Pair<DoubleArray, DoubleArray> {
            val u = DoubleArray(400) { Double.NaN }; val v = u.copyOf()
            for (i in u.indices) {
                val t = i / fps
                if (t !in 4.5..5.5 || !gesehen(t)) continue
                val o = (if (t <= 5.0) vor else nach).zustand(t)
                val q = kamera.gedreht(lagen[i]).projiziere(o[0], o[1], o[2]).let { linse.verzerre(it[0], it[1]) }
                u[i] = q[0]; v[i] = q[1]
            }
            return u to v
        }
        fun film(von: Double = 4.4, gesehen: (Double) -> Boolean = { true }) = spur(gesehen).let { (u, v) -> KnapperBall.aus(u, v, fps, kamera, linse, lagen, 5.0, 4.2, -9.0, von, -0.085, 0.04, "OUT", false) }
        val f = film()!!
        for (t in listOf(4.7, 4.9, 5.0)) assertArrayEquals(vor.zustand(t).copyOf(3), f.ort(t), 0.03)
        assertArrayEquals(p, f.ort(5.2), 1e-9) // was danach kommt, ändert nichts mehr
        assertEquals(Math.atan2(-20.0, 2.0), f.richtung, 0.01)
        // Beim Übergang liegt der gezeichnete Ball genau auf dem echten: gleiche Kamera, gleiche Linse
        val e = f.bei(1.5)
        val i = rundeGanz(e.videoS!! * fps)
        val soll = vor.zustand(i / fps).let { o -> kamera.gedreht(lagen[i]).projiziere(o[0], o[1], o[2]) }
        assertArrayEquals(soll, e.kamera.projiziere(e.ball!![0], e.ball!![1], e.ball!![2]), 3.0)
        assertNull(film(gesehen = { it > 4.95 })) // davor zu selten zu sehen
        assertNull(film(von = 4.93))
        assertNotNull(film(gesehen = { it <= 5.0 })) // danach nicht mehr zu sehen
    }

    @Test
    fun `Knappe Bälle finden und nach dem Ballwechsel zeigen`() {
        assertTrue(KnapperBall.knapp(Seite.VORN, -0.3, 0.1, false) && !KnapperBall.knapp(Seite.VORN, 0.31, 0.05, false) && !KnapperBall.knapp(Seite.HINTEN, 0.05, 0.05, false))
        assertTrue(KnapperBall.genau(Seite.VORN, 0.1, false) && !KnapperBall.genau(Seite.VORN, 0.11, false))
        for (s in Seite.entries) assertTrue(KnapperBall.knapp(s, -0.08, 0.15, true) && !KnapperBall.knapp(s, 0.0, 0.16, true) && !KnapperBall.knapp(s, 0.31, 0.05, true))
        fun knapp(t: Double) = Ballkontakt(true, t, Seite.VORN, 4.0, -9.0, knapp = true)
        val z = Punktetafel.zeilen(listOf(bis(24.0, E, 0.1, 10.0, 20.0), bis(43.0, E, 0.1, 40.0), bis(61.0, E, 0.1, 60.0)), emptyList())
        val ball = listOf(
            aufschlag(10.0, Seite.HINTEN, 150.0), knapp(10.6), aufschlag(20.0, Seite.HINTEN, 150.0), aufsprung(20.6, 1.0, -5.0), schlag(21.4, Seite.VORN), schlag(23.0, Seite.HINTEN), knapp(24.0),
            knapp(32.0), aufschlag(40.0, Seite.HINTEN, 150.0), knapp(40.6), schlag(41.5, Seite.VORN), aufschlag(60.0, Seite.HINTEN, 150.0), aufsprung(60.6, 1.0, -5.0),
        )
        assertEquals(listOf(listOf(1, 6), listOf(9), emptyList()), z.indices.map { Schnitt.knappe(z, it, ball) }) // der bei 32 s fiel zwischen den Punkten
        assertEquals(listOf(0, 1), Punktfilter(knapp = true).finde(z, ball = ball))
        assertEquals(listOf(0, 1, 2), Punktfilter().finde(z, ball = ball))

        assertEquals(11.6, Schnitt.einschub(z, ball, 10.6), 1e-9) // Fehlversuch: vor dem zweiten Aufschlag
        assertEquals(25.0, Schnitt.einschub(z, ball, 24.0), 1e-9)
        assertEquals(44.0, Schnitt.einschub(z, ball, 40.6), 1e-9) // erst nach dem Ballwechsel
        assertEquals(6.0, Schnitt.einschub(z, ball, 5.0), 1e-9)
        assertEquals(39.5, Schnitt.einschub(z, ball, 39.0), 1e-9) // nie in den nächsten Aufschlag hinein

        fun plan(teile: List<IntRange>, vararg s: Pair<Int, Int>) = Einschub.plane(teile, s.map { Einschub.Stelle(it.first, it.second) }).map { it.bilder ?: it.ball }
        assertEquals(listOf<Any>(0..99), plan(listOf(0..99)))
        assertEquals(listOf<Any>(0..50, 0, 51..99), plan(listOf(0..99), 40 to 50))
        assertEquals(listOf<Any>(0..99, 0), plan(listOf(0..99), 90 to 130)) // endet der Teil vorher, dann an seinem Ende
        assertEquals(listOf<Any>(0..50, 1, 0, 51..99, 200..220, 2, 221..299), plan(listOf(0..99, 200..299), 40 to 50, 30 to 50, 210 to 220, 150 to 160)) // gleiche Stelle: der frühere zuerst
        assertEquals(listOf<Any>(20..60, 0, 10..30, 0), plan(listOf(20..60, 10..30), 25 to 70)) // kommt der Ball in zwei Teilen vor, läuft sie zweimal
    }

    @Test
    fun `Auftippen vor dem Aufschlag ist kein Aufsprung`() {
        val kam = Kamera.blickAuf(doubleArrayOf(0.1, -18.2, 1.6), doubleArrayOf(0.0, 1.0, 0.0), 73.0, 1920, 1080)
        val a = Schlagauswertung(kam)
        fun spur(ort: DoubleArray, an: DoubleArray, ab: DoubleArray, fps: Double, saat: Int = 1, weg: ClosedFloatingPointRange<Double>? = null): Reihe {
            val z = java.util.Random(saat.toLong()); val n = (2 * fps).toInt()
            val t = DoubleArray(n) { it / fps + 0.01 }; val u = DoubleArray(n) { Double.NaN }; val v = u.copyOf()
            for (i in 0 until n) { val d = t[i] - 1; if (abs(d) > 0.3 || weg?.contains(t[i]) == true) continue; val w = if (d < 0) an else ab
                val p = kam.projiziere(ort[0] + w[0] * d, ort[1] + w[1] * d, Platz.BALLRADIUS + w[2] * d - Flug.G / 2 * d * d)
                u[i] = p[0] + z.nextGaussian() * 0.75; v[i] = p[1] + z.nextGaussian() * 0.75 }
            return Reihe(t, u, v)
        }
        val ort = doubleArrayOf(-1.6, -11.7, Platz.BALLRADIUS)
        val hand = doubleArrayOf(0.3, 0.2, -4.6) to doubleArrayOf(0.2, -0.2, 3.4)
        for (fps in listOf(30.0, 60.0, 120.0)) for (saat in 1..5) {
            assertTrue(a.ausDerHand(spur(ort, hand.first, hand.second, fps, saat), 1.0, ort))
            for ((an, ab) in listOf(doubleArrayOf(1.0, -15.0, -6.5) to doubleArrayOf(0.8, -10.0, 4.5), doubleArrayOf(0.5, -8.0, -9.0) to doubleArrayOf(0.4, -5.0, 5.5),
                doubleArrayOf(-4.0, -13.0, -6.0) to doubleArrayOf(-3.0, -9.0, 4.0))) assertFalse(a.ausDerHand(spur(ort, an, ab, fps, saat), 1.0, ort)) // Bälle des Gegners
        }
        assertFalse(a.ausDerHand(spur(ort, hand.first, hand.second, 30.0, weg = 0.88..0.999), 1.0, ort)) // kurz davor verdeckt: im Zweifel ein Aufsprung
        for (y in listOf(-6.0, 11.7)) doubleArrayOf(-1.6, y, Platz.BALLRADIUS).let { assertFalse(a.ausDerHand(spur(it, hand.first, hand.second, 30.0), 1.0, it)) } // mitten im Feld, hinten
    }

    @Test
    fun `Fehler im Netz kommt beim Aufrufer an`() {
        val a = Auswerter(60.0, szene.leer, Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 1.0), { error("Netz kaputt") })
        val f = runCatching { a.use { repeat(200) { i -> a.bild(a.leeresBild().also { szene.zeichne(it, i / 60.0) }) }; a.fertig() } }.exceptionOrNull()
        assertEquals("Netz kaputt", f?.message)
    }

    private companion object {
        const val W = 1280
        const val H = 720
        const val TITEL = 2.0 // s
        val TAFELN = Tafelzeiten(TITEL, 10.0, 12.0)
        val VERRUTSCHT = doubleArrayOf(0.035, -0.008, 0.03)
        const val ABENDLICHT = 0.27 // so viel bleibt von den Schatten und Lichtern übrig
        val PUNKTE = listOf("near_left_singles", "near_right_singles", "near_service_left", "near_service_right", "near_service_T")
    }
}
