package app.ballistic.kern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class KernTest {
    // ------------------------------------------------ gleiche Ergebnisse wie die Python-Vorlage
    private class Vorlage(val name: String, val fps: Double) {
        lateinit var kamera: Kamera
        val bilder = ArrayList<List<Kandidat>>()
        val spur = ArrayList<DoubleArray>()
        val ereignisse = ArrayList<List<String>>()
    }

    private fun zahl(s: String) = if (s == "-") Double.NaN else s.toDouble()
    private fun punkte(s: String) = s.split(";").filter { it.isNotEmpty() }.map { p -> p.split(",").map(::zahl).toDoubleArray() }

    private fun szenen(): List<Vorlage> {
        val aus = ArrayList<Vorlage>()
        for (z in javaClass.getResource("/referenz.txt")!!.readText().lines()) {
            val (art, rest) = z.split(" ", limit = 2).let { if (it.size < 2) return@let listOf("", "") else it }
            when (art) {
                "szene" -> rest.split(" ").let { aus += Vorlage(it[0], it[1].toDouble()) }
                "kamera" -> rest.split(" ").map { it.toDouble() }.toDoubleArray().let {
                    aus.last().kamera = Kamera(it[0], it.copyOfRange(1, 10), it.copyOfRange(10, 13), 1920, 1080)
                }
                "bild" -> rest.split("|").let { (n, k, s) ->
                    aus.last().bilder += Verknuepfung.vereine(punkte(n), punkte(k), emptyList())
                    aus.last().spur += punkte(s)[0]
                }
                "ereignis" -> aus.last().ereignisse += rest.split(" ")
            }
        }
        return aus
    }

    @Test
    fun `Spur und Ereignisse wie in Python`() {
        val alle = szenen()
        assertEquals(4, alle.size)
        for (s in alle) {
            val name = "${s.name} ${s.fps}"
            val spur = Verknuepfung.spur(s.bilder, s.fps, minSchwerkraft = Verknuepfung.schwerkraftPx(s.kamera))
            for ((i, p) in s.spur.withIndex()) {
                assertEquals("$name Bild $i", p[0], spur.u[i], 2e-4)
                assertEquals("$name Bild $i", p[1], spur.v[i], 2e-4)
            }
            val a = Schlagauswertung(s.kamera)
            val ereignisse = a.werteAus(spur, s.fps, Verknuepfung.abschnitte(spur, s.fps))
            assertEquals("$name: ${a.protokoll}", s.ereignisse.size, ereignisse.size)
            for ((e, k) in s.ereignisse.zip(ereignisse)) {
                val wo = "$name ${beschreibe(k)}"
                assertEquals(wo, e[0] == "bounce", k.aufsprung)
                assertEquals(wo, zahl(e[1]), k.t, 0.003)
                for (q in 0..2) assertEquals(wo, zahl(e[2 + q]), k.ort[q], 0.03)
                assertEquals(wo, zahl(e[5]), k.kmh, 0.7)
                assertEquals(wo, zahl(e[6]), k.werte?.mittelKmh ?: Double.NaN, 0.7)
                k.urteil?.let { assertEquals(wo, zahl(e[7]), it.abstandM, 0.03) }
            }
        }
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
    fun `Fehler im Netz kommt beim Aufrufer an`() {
        val a = Auswerter(60.0, szene.leer, Kalibrierung(kamera, Linse(0.0, 0.0, W, H), 0.5, 100, 1.0), { error("Netz kaputt") })
        val f = runCatching { a.use { repeat(200) { i -> a.bild(a.leeresBild().also { szene.zeichne(it, i / 60.0) }) }; a.fertig() } }.exceptionOrNull()
        assertEquals("Netz kaputt", f?.message)
    }

    private companion object {
        const val W = 1280
        const val H = 720
        val VERRUTSCHT = doubleArrayOf(0.035, -0.008, 0.03)
        val PUNKTE = listOf("near_left_singles", "near_right_singles", "near_service_left", "near_service_right", "near_service_T")
    }
}
