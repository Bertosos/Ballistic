package app.ballistic.kern

import java.io.Closeable
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Ballnetz: 9 x 288 x 512 Bytes hinein (3 Bilder, je Rot-, Grün-, Blau-Ebene 0..255), 3 x 288 x 512 Bytes heraus
 * (Wahrscheinlichkeit · 255). Bytes statt Kommazahlen, weil der KI-Chip so rechnet; die Normierung steckt im Modell.
 */
fun interface Ballnetz {
    fun rechne(eingabe: ByteArray): ByteArray

    /** Dasselbe Netz für ein kleineres Bild; null: gibt es hier nicht. Höhe und Breite durch 8 teilbar. */
    fun fuer(breite: Int, hoehe: Int): Ballnetz? = null
}

/** Rechnet wie [netz] und misst dabei die Zeit, für jede Bildgröße getrennt. */
class Netzuhr(private val netz: Ballnetz, private val groesse: String = "${Auswerter.B} × ${Auswerter.H}") : Ballnetz {
    private var ns = 0L
    private var zahl = 0
    private val andere = LinkedHashMap<String, Netzuhr?>()
    private val alle: List<Netzuhr> get() = listOf(this) + andere.values.filterNotNull()

    override fun rechne(eingabe: ByteArray): ByteArray {
        val t = System.nanoTime()
        return netz.rechne(eingabe).also { ns += System.nanoTime() - t; zahl++ }
    }

    override fun fuer(breite: Int, hoehe: Int): Ballnetz? = "$breite × $hoehe".let { g -> andere.getOrPut(g) { netz.fuer(breite, hoehe)?.let { Netzuhr(it, g) } } }

    /** Für den Bericht, etwa: 8,1 ms je Durchlauf (5297), davon 3026 zu 12,0 ms (512 × 192), 2271 zu 3,0 ms (192 × 144) */
    fun text(): String {
        val teile = alle.filter { it.zahl > 0 }
        fun ms(ns: Long, zahl: Int) = String.format(Locale.GERMANY, "%.1f ms", ns / 1e6 / max(1, zahl))
        return ms(teile.sumOf { it.ns }, teile.sumOf { it.zahl }) + " je Durchlauf (${teile.sumOf { it.zahl }})" +
            if (teile.size < 2) "" else ", davon " + teile.joinToString { "${it.zahl} zu ${ms(it.ns, it.zahl)} (${it.groesse})" }
    }
}

/** Zeilen [ab] bis ab + [hoehe] des Netzbilds. */
class Streifen(val ab: Int, val hoehe: Int) {
    companion object {
        private const val HOEHE = 192 // am S23 12,0 statt rund 14,2 ms; 224 Zeilen brächten fast nichts
        private const val HOCH = 6.0 // m über dem Netz
        private const val DARUEBER = 20 // Zeilen

        /** Darin fliegt der Ball fast immer: vom hohen Ball über dem Netz bis zur vorderen Grundlinie (Port von strip in windows.py). */
        fun fuer(kam: Kamera): Streifen {
            fun zeile(y: Double, z: Double) = (kam.projiziere(0.0, y, z)[1] - kam.hoehe / 2.0) * Auswerter.B / max(kam.breite, kam.hoehe) + Auswerter.H / 2
            val oben = max(0.0, zeile(0.0, HOCH) - DARUEBER)
            if (zeile(-Platz.HALBE_LAENGE, 0.0) - oben > HOEHE) return GANZ
            return Streifen(floor(min(oben, (Auswerter.H - HOEHE).toDouble()) / 8).toInt() * 8, HOEHE)
        }

        val GANZ = Streifen(0, Auswerter.H)
    }
}

/** Wie oft das Netz jedes Bild sieht. */
enum class Durchlaeufe {
    EINMAL,
    /** Einmal; Bilder ohne Ball noch bis zu zweimal in anderer Gesellschaft, wenn der Ball kurz davor oder danach zu sehen ist. */
    LUECKEN,
    DREIMAL,
}

/**
 * Bild für Bild füttern, am Ende die Spur und alle Ereignisse abholen (Port von pipeline.py). Verkleinern, Netz, Kameralage,
 * Bewegungserkennung und Schnittsuche laufen auf eigenen Threads neben dem Lesen des Videos, damit der KI-Chip nie auf den
 * Prozessor wartet; danach [close] aufrufen.
 */
class Auswerter(
    private val fps: Double,
    hintergrund: YuvBild,
    private val kal: Kalibrierung,
    private val netz: Ballnetz,
    ausblenden: IntArray? = null,
    private val durchlaeufe: Durchlaeufe = Durchlaeufe.EINMAL,
    private val doppel: Boolean = false,
    /** Hier wird unterwegs gesichert; liegt dort schon ein Stand, geht es ab [weiterAb] weiter. */
    private val zwischenstand: Zwischenstand? = null,
) : Closeable {
    class Ergebnis(
        val spur: Spur, val ereignisse: List<Ereignis>, val protokoll: List<String>, val schnitte: List<Int>,
        /** Kameradrehung je Bild gegen die Kalibrierung; null, wenn die Kamera stillstand. */
        val lagen: List<DoubleArray>? = null,
        val punkte: List<Punktbeginn> = emptyList(),
        /** Zu jedem Punkt, wer ihn nach der Ballbahn gewonnen hat. */
        val vorschlaege: List<Punktvorschlag> = emptyList(),
        /** Woraus alles berechnet wurde; damit lässt sich die Auswertung ohne Video wiederholen. */
        val messdaten: Messdaten? = null,
    )

    private val w = hintergrund.w
    private val h = hintergrund.h
    private val abstand = max(1, rundeGanz(fps / 30)) // Bildabstand im Netz-Fenster wie im Trainingsmaterial
    private val massstab = B.toDouble() / max(w, h)
    private val versatzX = B / 2.0 - massstab * w / 2
    private val streifennetz: Ballnetz
    private val streifen: Streifen
    init {
        val s = if (durchlaeufe == Durchlaeufe.DREIMAL) Streifen.GANZ else Streifen.fuer(kal.kamera) // gründlich heißt überall
        val n = if (s.hoehe < H) netz.fuer(B, s.hoehe) else null
        streifennetz = n ?: netz; streifen = if (n == null) Streifen.GANZ else s
    }
    private val kleinnetz = if (durchlaeufe == Durchlaeufe.LUECKEN) netz.fuer(KLEIN_B, KLEIN_H) else null
    private val hoch = streifen.hoehe
    private val versatzY = H / 2.0 - massstab * h / 2 - streifen.ab

    /** Ein Bild unterwegs; frei, sobald Netz, Bewegungserkennung und Schnittsuche fertig sind. */
    private inner class Unterwegs(val bild: YuvBild) {
        private var offen = 3
        fun fertig() {
            val frei = synchronized(this) { --offen == 0 }
            if (frei) { synchronized(freieBilder) { freieBilder += bild }; platz.release() }
        }
    }

    // nur im Netz-Thread
    private val wahl = if (durchlaeufe == Durchlaeufe.DREIMAL) null else Fensterwahl(fps, w, durchlaeufe == Durchlaeufe.LUECKEN) { a, mitte -> rechne(List(3) { a + it * abstand }, mitte) }
    private val platz = Semaphore((wahl?.vorrat ?: (5 * abstand)) + 8) // so viele Bilder höchstens gleichzeitig im Speicher
    private val freieBilder = ArrayList<YuvBild>()
    private val kleinfaden = Executors.newSingleThreadExecutor() // reicht jedes Bild verkleinert an den Netz-Thread weiter
    private val netzfaden = Executors.newSingleThreadExecutor()
    private val lagefaden = Executors.newSingleThreadExecutor() // kostet je Bild so viel wie die Bewegungserkennung, deshalb getrennt
    private val bewegungsfaden = Executors.newSingleThreadExecutor()
    private val schnittfaden = Executors.newSingleThreadExecutor()
    private val helfer = Zeilenhelfer(3)
    @Volatile private var fehler: Throwable? = null
    private var n = 0

    /** Nummer und Zeit des ersten Bilds, das [bild] braucht. Mehr als 0 nur, wenn eine unterbrochene Auswertung weitergeht. */
    var weiterAb = 0; private set
    var weiterZeit = 0L; private set
    private var bekannt = 0 // die Bilder davor sind schon gemessen; manche braucht das Netz trotzdem noch einmal
    private val schreibfaden = Executors.newSingleThreadExecutor()
    private val zeiten = ArrayList<Long>() // ab Bild weiterAb
    private var geschrieben: Future<*>? = null
    private var gesichertNs = System.nanoTime()
    /** Warum nicht mehr gesichert wird, etwa weil der Speicher voll ist. Die Auswertung selbst läuft weiter. */
    @Volatile var sicherungsfehler: Throwable? = null; private set

    private val freieEingaben = ArrayList<ByteArray>() // gemeinsam, nur unter Sperre

    // nur im Netz-Thread
    private val eingaben = HashMap<Int, ByteArray>()
    private val halten = HashMap<Int, Unterwegs>()
    private val treffer = HashMap<Int, ArrayList<DoubleArray>>()
    private val kandidaten = ArrayList<List<DoubleArray>>()
    private var geprueft = 0 // Bilder davor braucht kein Fenster mehr
    private var frei = 0
    private val fenster = ByteArray(9 * B * hoch)
    private val kleinfenster = ByteArray(9 * KLEIN_B * KLEIN_H)
    private val maske = ByteArray(B * hoch)
    private val stapel = IntArray(B * hoch)
    private val spalten = Stuetzstellen(B, w, versatzX)
    private val zeilen = Stuetzstellen(hoch, h, versatzY)
    /** So oft lief das Netz, davon [kleinzahl]-mal nur auf einem kleinen Ausschnitt. */
    @Volatile var fensterzahl = 0; private set
    @Volatile var kleinzahl = 0; private set
    @Volatile var verkleinernNs = 0L; private set
    @Volatile var lageNs = 0L; private set
    @Volatile var bewegungNs = 0L; private set

    // nur im Lage-Thread
    private val verfolger = Kameraverfolger(Bezugsbild(hintergrund, kal.kamera.f, kal.linse), fps, linien = kal::passtIn)
    private val linien = Linienkontrolle(fps)

    // nur im Bewegungs-Thread
    private val bewegung = Bewegung(hintergrund, ausblenden, fps, helfer, kal.kamera)
    private val bewegt = ArrayList<Bewegt>()
    private var gedreht = DoubleArray(3) // Stellung, für die der Hintergrund gerade gilt

    // nur im Schnitt-Thread
    private val unterschied = ArrayList<Double>()
    private val stark = ArrayList<Double>()
    private val block = ArrayList<Double>()
    private val starkUnten = ArrayList<Double>() // dasselbe nur dort, wo die Spieler sind, siehe [Aufschlagsuche.spruenge]
    private val blockUnten = ArrayList<Double>()
    private val abstaende = ArrayList<Double>() // Zeit seit dem Bild davor
    private var vorigeZeit = Long.MIN_VALUE
    private val oben = Aufschlagsuche.obenAmPlatz(kal.kamera) / h // Anteil der Bildhöhe
    private var klein: IntArray? = null
    private var klein2: IntArray? = null
    private val bloecke = DoubleArray((BLOCK_X + 1) * (BLOCK_Y + 1)) // je ein Rand für die Rundung

    // Jedes gehört dem Thread, der auch die Daten hat
    private val netzgedaechtnis = Gedaechtnis(listOf(Verlauf(kandidaten, { punkte(it) }, { punkte() })), { d ->
        d.writeInt(geprueft); d.writeInt(treffer.size)
        for ((i, l) in treffer) { d.writeInt(i); d.punkte(l) }
        wahl?.sichere(d)
    }, { d ->
        geprueft = d.readInt()
        repeat(d.readInt()) { treffer[d.readInt()] = ArrayList(d.punkte()) }
        wahl?.stelleHer(d)
    })
    private val bewegungsgedaechtnis = Gedaechtnis(
        listOf(Verlauf(bewegt, { punkte(it.baelle); kaesten(it.spieler); punkte(it.amSpieler) }, { Bewegt(punkte(), kaesten(), punkte()) })),
        { it.punkt(gedreht); bewegung.sichere(it) }, { gedreht = it.punkt(); bewegung.stelleHer(it, gedreht) },
    )
    private val schnittgedaechtnis = Gedaechtnis(
        listOf(unterschied, stark, block, starkUnten, blockUnten, abstaende).map { l -> Verlauf(l, { writeDouble(it) }, { readDouble() }) },
        { d -> d.writeLong(vorigeZeit); d.writeInt(klein?.size ?: 0); klein?.forEach(d::writeInt) },
        { d -> vorigeZeit = d.readLong(); klein = IntArray(d.readInt()) { d.readInt() }.takeIf { it.isNotEmpty() } },
    )

    init {
        zwischenstand?.lies()?.let { s ->
            try {
                val alle = listOf(verfolger.gedaechtnis, linien.gedaechtnis, bewegungsgedaechtnis, schnittgedaechtnis, netzgedaechtnis)
                repeat(s.stuecke) { for (g in alle) g.ergaenze(s.verlauf) }
                for (g in alle) g.stelleHer(s.zustand)
                frei = kandidaten.size
                check(kandidaten.size == s.ab && unterschied.size == s.bis) { "Zwischenstand passt nicht zusammen" }
                n = s.ab; weiterAb = s.ab; weiterZeit = s.abZeit; bekannt = s.bis
            } finally { s.schliesse() }
        }
    }

    /** Hier aufhören: Alles sichern, was bis jetzt gemessen ist, und warten, bis es geschrieben ist. Danach nur noch [close]. */
    fun unterbrich() {
        sichereDanach()
        runCatching { geschrieben?.get() }
    }

    /** Sichern, sobald der vorige Stand geschrieben ist. */
    private fun sichereDanach() {
        runCatching { geschrieben?.get() }
        sichere()
    }

    /** Leeres Bild zum Befüllen holen (Speicher wird wiederverwendet); wartet, wenn die Auswertung nicht nachkommt. */
    fun leeresBild(): YuvBild {
        while (!platz.tryAcquire(100, TimeUnit.MILLISECONDS)) pruefe()
        pruefe()
        return synchronized(freieBilder) { freieBilder.removeLastOrNull() } ?: YuvBild(w, h)
    }

    private fun pruefe() { fehler?.let { throw IllegalStateException(it.message ?: it.toString(), it) } }

    /** Das Ergebnis ist null, wenn schon etwas schiefgegangen ist. */
    private fun <T : Any> auf(faden: ExecutorService, tu: () -> T): Future<T?> = faden.submit(Callable {
        if (fehler != null) null else try { tu() } catch (t: Throwable) { fehler = t; null }
    })

    /** Nächstes Bild (aus [leeresBild]) und seine Zeit im Video; es gehört danach dem Auswerter. */
    fun bild(b: YuvBild, zeit: Long = n.toLong()) {
        pruefe()
        val i = n++
        zeiten += zeit
        val u = Unterwegs(b)
        auf(kleinfaden) {
            val t = System.nanoTime()
            val e = netzeingabe(b, synchronized(freieEingaben) { freieEingaben.removeLastOrNull() } ?: ByteArray(3 * B * hoch))
            verkleinernNs += System.nanoTime() - t
            auf(netzfaden) { netzschritt(i, u, e) }
        }
        if (i < bekannt) { u.fertig(); u.fertig(); return } // Schnittsuche und Bewegungserkennung kennen es schon
        auf(schnittfaden) { vergleiche(b, zeit); u.fertig() }
        // Die Bewegungserkennung hält das Bild fest, bis sie die Lage dazu hat
        val lage = if (i % verfolger.takt == 0) auf(lagefaden) { miss(i, b) } else null
        auf(bewegungsfaden) {
            val w1 = lage?.get()
            val t = System.nanoTime()
            if (w1 != null) folge(w1)
            val r = bewegung.bild(b)
            if (r != null) bewegt += r else if (i == 0) bewegt += Bewegt.NICHTS
            bewegungNs += System.nanoTime() - t
            u.fertig()
        }
        if (zwischenstand != null && System.nanoTime() - gesichertNs > zwischenstand.alleMs * 1_000_000) sichere()
    }

    /** Den Stand nach dem letzten Bild sichern. Jeder Thread legt seinen Teil beiseite, sobald er so weit ist; die Bilder laufen weiter. */
    private fun sichere() {
        val z = zwischenstand ?: return
        if (n < bekannt || n == weiterAb || sicherungsfehler != null || geschrieben?.isDone == false) return
        gesichertNs = System.nanoTime()
        val bis = n
        val netz = auf(kleinfaden) { auf(netzfaden) { kandidaten.size to netzgedaechtnis.sichere() } }
        val lage = auf(lagefaden) { listOf(verfolger.gedaechtnis.sichere(), linien.gedaechtnis.sichere()) }
        val bewegung = auf(bewegungsfaden) { bewegungsgedaechtnis.sichere() }
        val schnitt = auf(schnittfaden) { schnittgedaechtnis.sichere() }
        val zeit = zeiten.toLongArray()
        geschrieben = schreibfaden.submit {
            val (ab, netzteil) = netz.get()?.get() ?: return@submit
            val teile = (lage.get() ?: return@submit) + (bewegung.get() ?: return@submit) + (schnitt.get() ?: return@submit) + netzteil
            try { z.schreibe(bis, ab, zeit.getOrElse(ab - weiterAb) { zeit.last() + 1 }, teile) } catch (t: Throwable) { sicherungsfehler = t }
        }
    }

    /** Kameralage in Bild i. */
    private fun miss(i: Int, b: YuvBild): DoubleArray {
        val t = System.nanoTime()
        verfolger.bild(i, b)
        val w1 = verfolger.jetzt
        if (i % (10 * verfolger.takt) == 0) linien.messung(i, kal.deckungIn(b.grau(), kal.kamera.gedreht(w1)))
        lageNs += System.nanoTime() - t
        return w1
    }

    /** Den Hintergrund der Kamera nachführen, sonst gälte jede Kante als Spieler. */
    private fun folge(w1: DoubleArray) {
        if (Drehung.weite(Drehung.relativ(gedreht, w1), kal.kamera.f, w, h) <= 3) return
        gedreht = w1
        bewegung.drehe(w1, kal.kamera.f)
    }

    private fun netzschritt(i: Int, u: Unterwegs, eingabe: ByteArray) {
        halten[i] = u
        eingaben[i] = eingabe
        if (i < bekannt) return // lag beim Sichern schon bereit
        if (wahl == null) {
            if (i >= 2 * abstand) rechne(List(3) { i - (2 - it) * abstand })
            geprueft = i - 2 * abstand + 1
        } else { wahl.bild(i); geprueft = wahl.geprueft }
        raeume()
    }

    /** Alles freigeben, was kein Fenster mehr braucht. */
    private fun raeume() {
        while (frei < geprueft) eingaben.remove(frei++)?.let { synchronized(freieEingaben) { freieEingaben += it } }
        abschliessen(geprueft - 1)
    }

    /** hoere: siehe [Messdaten.werteAus]; aus dem Ton kommt die genaue Trefferzeit der Aufschläge. */
    fun fertig(hoere: (List<Stueck>) -> Knalle? = { null }, sieh: (List<Blick>) -> List<Haltung> = { emptyList() }): Ergebnis {
        sichereDanach()
        kleinfaden.submit { }.get() // danach liegt alles beim Netz-Thread
        auf(netzfaden) {
            if (wahl != null) {
                val rest = (wahl.schluss() until n).toList()
                for (k in 0..rest.size - 3 step 3) rechne(rest.subList(k, k + 3))
                if (rest.size % 3 != 0) eingaben.keys.sorted().takeLast(3).let { if (it.size == 3) rechne(it) }
            }
            geprueft = n
            raeume()
        }.get()
        bewegungsfaden.submit { }.get()
        schnittfaden.submit { }.get()
        pruefe()
        while (bewegt.size < n) bewegt += Bewegt.NICHTS

        val schnitte = schnitte()
        val lagen = verfolger.jeBild(n)
        val m = Messdaten(
            fps, w, h, kal.kamera, kal.linse, doppel, kandidaten, bewegt, schnitte,
            Aufschlagsuche.vermuteteSchnitte(unterschied.toDoubleArray(), block.toDoubleArray(), schnitte),
            lagen, lagen?.let { verfolger.rucke(it) }.orEmpty(), linien.daneben(n),
        )
        return m.werteAus(hoere, sieh)
    }

    /** Threads beenden; wartet, bis das Netz nicht mehr benutzt wird. */
    override fun close() {
        if (fehler == null) fehler = IllegalStateException("beendet")
        for (f in listOf(kleinfaden, netzfaden, lagefaden, bewegungsfaden, schnittfaden, schreibfaden)) { // der Reihe nach: Der erste füttert den zweiten
            f.shutdown()
            f.awaitTermination(1, TimeUnit.MINUTES)
        }
        helfer.close()
    }

    /** Je Zielpixel die beiden Nachbarn im Vollbild und das Gewicht des zweiten (0..256); -1 = außerhalb. */
    private inner class Stuetzstellen(n: Int, quelle: Int, versatz: Double) {
        val a = IntArray(n); val b = IntArray(n); val g = IntArray(n)
        init {
            for (i in 0 until n) {
                val q = (i - versatz) / massstab
                val k = floor(q).toInt()
                g[i] = rundeGanz((q - k) * 256)
                if (k < -1 || k >= quelle) { a[i] = -1; continue }
                a[i] = max(k, 0); b[i] = min(k + 1, quelle - 1)
            }
        }
    }

    /** Auf 512 Spalten verkleinern (bilinear, wie im Trainingsmaterial), nur der Streifen. Gemittelt wird vor der Farbumrechnung. */
    private fun netzeingabe(b: YuvBild, z: ByteArray): ByteArray {
        val n = B * hoch
        if (Nativ.an && w <= Nativ.BREIT) {
            Nativ.netzeingabe(b.y, b.u, b.v, w, h, spalten.a, spalten.b, spalten.g, zeilen.a, zeilen.b, zeilen.g, B, hoch, z)
            return z
        }
        val wc = w / 2
        val cMax = wc - 1; val czMax = h / 2 - 1
        for (y in 0 until hoch) {
            val za = zeilen.a[y]
            if (za < 0) { for (k in 0..2) z.fill(0, k * n + y * B, k * n + y * B + B); continue }
            val zb = zeilen.b[y]; val gy = zeilen.g[y]
            val ra = za * w; val rb = zb * w
            val ca = min(za shr 1, czMax) * wc; val cb = min(zb shr 1, czMax) * wc
            for (x in 0 until B) {
                val i = y * B + x
                val xa = spalten.a[x]
                if (xa < 0) { z[i] = 0; z[n + i] = 0; z[2 * n + i] = 0; continue }
                val xb = spalten.b[x]; val gx = spalten.g[x]
                val g11 = gx * gy; val g10 = (gx shl 8) - g11; val g01 = (gy shl 8) - g11; val g00 = 65536 - g11 - g10 - g01
                fun misch(e: ByteArray, o: Int, u: Int, l: Int, r: Int) = (g00 * (e[o + l].toInt() and 255) + g10 * (e[o + r].toInt() and 255) +
                    g01 * (e[u + l].toInt() and 255) + g11 * (e[u + r].toInt() and 255) + 32768) shr 16
                val l = min(xa shr 1, cMax); val r = min(xb shr 1, cMax)
                val p = YuvBild.rgb(misch(b.y, ra, rb, xa, xb), misch(b.u, ca, cb, l, r), misch(b.v, ca, cb, l, r))
                z[i] = (p shr 16).toByte(); z[n + i] = (p shr 8).toByte(); z[2 * n + i] = p.toByte()
            }
        }
        return z
    }

    /** mitte: Nur um diese Stelle im Video herum hinsehen, wenn das Netz das kann. */
    private fun rechne(ids: List<Int>, mitte: DoubleArray? = null) {
        val n = B * hoch
        if (mitte == null || kleinnetz == null) {
            for ((k, i) in ids.withIndex()) eingaben.getValue(i).copyInto(fenster, k * 3 * n)
            lies(streifennetz.rechne(fenster), ids, 0, 0, B, hoch)
        } else {
            val b = KLEIN_B; val h = KLEIN_H
            // Das Netz halbiert dreimal: Nur auf Achterschritten sieht es dasselbe wie im ganzen Bild
            fun ab(m: Double, laenge: Int, ganz: Int) = 8 * rundeGanz((m - laenge / 2).coerceIn(0.0, (ganz - laenge).toDouble()) / 8)
            val x = ab(mitte[0] * massstab + versatzX, b, B); val y = ab(mitte[1] * massstab + versatzY, h, hoch)
            for ((k, i) in ids.withIndex()) {
                val e = eingaben.getValue(i)
                for (farbe in 0..2) for (z in 0 until h) { val von = farbe * n + (y + z) * B + x; e.copyInto(kleinfenster, ((3 * k + farbe) * h + z) * b, von, von + b) }
            }
            kleinzahl++
            lies(kleinnetz.rechne(kleinfenster), ids, x, y, b, h)
        }
        fensterzahl++
    }

    /** Flecken über 50 % sind Bälle. heat: je Bild b x h Werte, links oben bei (x0, y0) im Streifen. */
    private fun lies(heat: ByteArray, ids: List<Int>, x0: Int, y0: Int, b: Int, h: Int) {
        for ((k, i) in ids.withIndex()) {
            val ab = k * b * h
            maske.fill(0, 0, b * h) // 1: schon gezählt
            var s = -1
            while (true) {
                s = Nativ.suche(heat, ab + s + 1, ab + b * h, 128) - ab // oberstes Bit gesetzt heißt >= 128, also über 0,5
                if (s == b * h) break
                if (maske[s] != 0.toByte()) continue
                var tiefe = 0
                stapel[tiefe++] = s
                maske[s] = 1
                var g = 0.0; var gu = 0.0; var gv = 0.0
                while (tiefe > 0) {
                    val p = stapel[--tiefe]
                    val x = p % b; val y = p / b
                    val f = (heat[ab + p].toInt() and 255) / 255.0
                    g += f; gu += f * x; gv += f * y
                    for (q in max(0, y - 1)..min(h - 1, y + 1)) for (r in max(0, x - 1)..min(b - 1, x + 1)) {
                        val o = q * b + r
                        if (heat[ab + o] < 0 && maske[o] == 0.toByte()) { maske[o] = 1; stapel[tiefe++] = o }
                    }
                }
                val u = (gu / g + x0 - versatzX) / massstab; val v = (gv / g + y0 - versatzY) / massstab
                treffer.getOrPut(i) { ArrayList() } += doubleArrayOf(u, v, g)
                wahl?.ball(i, u, v)
            }
        }
    }

    /** Bilder bis j sind von allen Fenstern gesehen: Doppelte zusammenfassen, Lage verfeinern, Bild freigeben. */
    private fun abschliessen(j: Int) {
        while (kandidaten.size <= j) {
            val i = kandidaten.size
            val b = halten.remove(i)!!
            val summen = ArrayList<DoubleArray>()
            for ((u, v, s) in treffer.remove(i).orEmpty().sortedByDescending { it[2] }) {
                val o = summen.firstOrNull { hypot2(u - it[0] / it[2], v - it[1] / it[2]) < 6 }
                if (o == null) summen += doubleArrayOf(u * s, v * s, s)
                else { o[0] += u * s; o[1] += v * s; o[2] += s }
            }
            kandidaten += summen.map { Bewegung.verfeinere(b.bild, it[0] / it[2], it[1] / it[2]) }
            b.fertig()
        }
    }

    /** Änderung zum vorigen Bild auf 320 Spalten verkleinert: Mittel, Anteil stark geänderter Felder und am stärksten geänderter Block. */
    private fun vergleiche(b: YuvBild, zeit: Long) {
        val s = max(1, w / 320)
        val bz = w / s; val hz = h / s
        val z = klein2 ?: IntArray(bz * hz)
        if (Nativ.an && w <= Nativ.BREIT) Nativ.felder(b.y, w, s, z, bz, hz)
        else for (r in 0 until hz) for (c in 0 until bz) {
            var g = 0
            for (y in r * s until (r + 1) * s step 2) for (x in c * s until (c + 1) * s step 2) g += b.y[y * w + x].toInt() and 255
            z[r * bz + c] = g
        }
        val f = 255.0 / 219 / (((s + 1) / 2) * ((s + 1) / 2)) // Helligkeit auf 0..255 gestreckt
        var summe = 0L
        var viele = 0; var vieleUnten = 0
        val abZeile = ceil(oben * hz).toInt()
        bloecke.fill(0.0)
        klein?.let { k ->
            for (r in 0 until hz) {
                if (r == abZeile) vieleUnten = viele // bis hier waren sie darüber
                val y = r * BLOCK_Y / hz.toDouble()
                val oben = y.toInt(); val gy = min(1.0, (oben + 1 - y) * hz / BLOCK_Y) // so viel der Zeile liegt noch im oberen Block
                for (c in 0 until bz) {
                    val d = Math.abs(z[r * bz + c] - k[r * bz + c])
                    summe += d
                    if (d * f > 25) viele++
                    val x = c * BLOCK_X / bz.toDouble()
                    val links = x.toInt(); val gx = min(1.0, (links + 1 - x) * bz / BLOCK_X)
                    val i = oben * (BLOCK_X + 1) + links
                    bloecke[i] += gy * gx * d; bloecke[i + 1] += gy * (1 - gx) * d
                    bloecke[i + BLOCK_X + 1] += (1 - gy) * gx * d; bloecke[i + BLOCK_X + 2] += (1 - gy) * (1 - gx) * d
                }
            }
        }
        unterschied += summe * f / z.size
        stark += viele.toDouble() / z.size
        block += bloecke.max() * f * BLOCK_X * BLOCK_Y / z.size
        starkUnten += (viele - vieleUnten).toDouble() / z.size
        var hoechster = 0.0
        for (i in ceil(oben * BLOCK_Y).toInt() * (BLOCK_X + 1) until bloecke.size) hoechster = max(hoechster, bloecke[i])
        blockUnten += hoechster * f * BLOCK_X * BLOCK_Y / z.size
        abstaende += if (vorigeZeit == Long.MIN_VALUE) 0.0 else (zeit - vorigeZeit).toDouble()
        vorigeZeit = zeit
        klein2 = klein
        klein = z
    }

    /**
     * Schnitt = einzelner Ausreißer im Mittel und im Anteil stark geänderter Felder (siehe find_cuts in pipeline.py). Dazu kommen
     * die [Aufschlagsuche.spruenge], die davon zu wenig ändern.
     */
    private fun schnitte(): List<Int> {
        fun um(d: List<Double>, k: Int) = median(d.subList(max(0, k - 15), min(d.size, k + 16)).toDoubleArray())
        val d = unterschied
        val grob = d.indices.filter { k ->
            val m = um(d, k); val n = um(stark, k)
            d[k] > max(4 * m, m + 1.0) && stark[k] > max(3 * n, n + 0.006) && d[k] >= d.subList(max(0, k - 3), min(d.size, k + 4)).max()
        }
        val fein = Aufschlagsuche.spruenge(starkUnten.toDoubleArray(), blockUnten.toDoubleArray(), abstaende.toDoubleArray())
        return (grob + fein.filter { k -> grob.none { abs(it - k) <= 5 } }).sorted()
    }

    companion object {
        const val B = 512
        const val H = 288
        /** Ausschnitt für Lücken der Ballspur im selben Maßstab, siehe [Fensterwahl] */
        const val KLEIN_B = 192
        const val KLEIN_H = 144
        private const val BLOCK_X = 45 // Blöcke je Zeile und Spalte wie in pipeline.py
        private const val BLOCK_Y = 26
    }
}
