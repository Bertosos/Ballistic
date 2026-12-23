package app.ballistic.kern

import java.io.Closeable
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Ballnetz: 9 x 288 x 512 Bytes hinein (3 Bilder, je Rot-, Grün-, Blau-Ebene 0..255), 3 x 288 x 512 Bytes heraus
 * (Wahrscheinlichkeit · 255). Bytes statt Kommazahlen, weil der KI-Chip so rechnet; die Normierung steckt im Modell.
 */
fun interface Ballnetz {
    fun rechne(eingabe: ByteArray): ByteArray
}

/**
 * Bild für Bild füttern, am Ende die Spur und alle Ereignisse abholen (Port von pipeline.py). Netz und
 * Bewegungserkennung laufen auf eigenen Threads neben dem Lesen des Videos; danach [close] aufrufen.
 */
class Auswerter(
    private val fps: Double,
    hintergrund: YuvBild,
    private val kal: Kalibrierung,
    private val netz: Ballnetz,
    ausblenden: IntArray? = null,
    private val jedesBildDreimal: Boolean = false,
    private val doppel: Boolean = false,
) : Closeable {
    class Ergebnis(
        val spur: Spur, val ereignisse: List<Ereignis>, val protokoll: List<String>, val schnitte: List<Int>,
        /** Kameradrehung je Bild gegen die Kalibrierung; null, wenn die Kamera stillstand. */
        val lagen: List<DoubleArray>? = null,
        val punkte: List<Punktbeginn> = emptyList(),
    )

    private val w = hintergrund.w
    private val h = hintergrund.h
    private val abstand = max(1, rundeGanz(fps / 30)) // Bildabstand im Netz-Fenster wie im Trainingsmaterial
    private val massstab = B.toDouble() / max(w, h)
    private val versatzX = B / 2.0 - massstab * w / 2
    private val versatzY = H / 2.0 - massstab * h / 2

    /** Ein Bild unterwegs; frei, sobald Netz und Bewegungserkennung fertig sind. */
    private inner class Unterwegs(val bild: YuvBild) {
        private var offen = 2
        fun fertig() {
            val frei = synchronized(this) { --offen == 0 }
            if (frei) { synchronized(freieBilder) { freieBilder += bild }; platz.release() }
        }
    }

    private val platz = Semaphore(3 * abstand + 8) // so viele Bilder höchstens gleichzeitig im Speicher
    private val freieBilder = ArrayList<YuvBild>()
    private val netzfaden = Executors.newSingleThreadExecutor()
    private val bewegungsfaden = Executors.newSingleThreadExecutor()
    @Volatile private var fehler: Throwable? = null
    private var n = 0

    // nur im Netz-Thread
    private val eingaben = HashMap<Int, ByteArray>()
    private val halten = HashMap<Int, Unterwegs>()
    private val freieEingaben = ArrayList<ByteArray>()
    private val treffer = HashMap<Int, ArrayList<DoubleArray>>()
    private val kandidaten = ArrayList<List<DoubleArray>>()
    private val fenster = ByteArray(9 * B * H)
    private val maske = ByteArray(B * H)
    private val stapel = IntArray(B * H)
    private val spalten = Stuetzstellen(B, w, versatzX)
    private val zeilen = Stuetzstellen(H, h, versatzY)
    @Volatile var fensterzahl = 0; private set
    @Volatile var verkleinernNs = 0L; private set
    @Volatile var bewegungNs = 0L; private set

    // nur im Bewegungs-Thread
    private val bewegung = Bewegung(hintergrund, ausblenden, fps)
    private val bewegt = ArrayList<Bewegt>()
    private val unterschied = ArrayList<Double>()
    private val stark = ArrayList<Double>()
    private val block = ArrayList<Double>()
    private val verfolger = Kameraverfolger(Bezugsbild(hintergrund, kal.kamera.f, kal.linse), fps)
    private val linien = Linienkontrolle(fps)
    private var gedreht = DoubleArray(3) // Stellung, für die der Hintergrund gerade gilt
    private var klein: IntArray? = null
    private var klein2: IntArray? = null
    private val bloecke = DoubleArray((BLOCK_X + 1) * (BLOCK_Y + 1)) // je ein Rand für die Rundung

    /** Leeres Bild zum Befüllen holen (Speicher wird wiederverwendet); wartet, wenn die Auswertung nicht nachkommt. */
    fun leeresBild(): YuvBild {
        while (!platz.tryAcquire(100, TimeUnit.MILLISECONDS)) pruefe()
        pruefe()
        return synchronized(freieBilder) { freieBilder.removeLastOrNull() } ?: YuvBild(w, h)
    }

    private fun pruefe() { fehler?.let { throw IllegalStateException(it.message ?: it.toString(), it) } }

    private fun auf(faden: java.util.concurrent.ExecutorService, tu: () -> Unit) = faden.submit {
        if (fehler == null) try { tu() } catch (t: Throwable) { fehler = t }
    }

    /** Nächstes Bild (aus [leeresBild]); es gehört danach dem Auswerter. */
    fun bild(b: YuvBild) {
        pruefe()
        val i = n++
        val u = Unterwegs(b)
        auf(netzfaden) { netzschritt(i, u) }
        auf(bewegungsfaden) {
            val t = System.nanoTime()
            folge(i, b)
            val r = bewegung.bild(b)
            if (r != null) bewegt += r else if (i == 0) bewegt += Bewegt.NICHTS
            miss(b)
            bewegungNs += System.nanoTime() - t
            u.fertig()
        }
    }

    /** Kamerabewegung messen und den Hintergrund nachführen, sonst gälte jede Kante als Spieler. */
    private fun folge(i: Int, b: YuvBild) {
        if (i % verfolger.takt != 0) return
        verfolger.bild(i, b)
        val w1 = verfolger.jetzt
        if (Drehung.weite(Drehung.relativ(gedreht, w1), kal.kamera.f, w, h) > 3) {
            gedreht = w1
            bewegung.drehe(w1, kal.kamera.f)
        }
        if (i % (10 * verfolger.takt) == 0) linien.messung(i, kal.deckungIn(b.grau(), kal.kamera.gedreht(w1)))
    }

    private fun netzschritt(i: Int, u: Unterwegs) {
        halten[i] = u
        val t = System.nanoTime()
        eingaben[i] = netzeingabe(u.bild, freieEingaben.removeLastOrNull() ?: ByteArray(3 * B * H))
        verkleinernNs += System.nanoTime() - t
        if (jedesBildDreimal) {
            if (i >= 2 * abstand) {
                rechne(listOf(i - 2 * abstand, i - abstand, i))
                freieEingaben += eingaben.remove(i - 2 * abstand)!!
            }
        } else if (eingaben.size == 3 * abstand) {
            val erst = i - 3 * abstand + 1
            for (o in 0 until abstand) rechne(List(3) { erst + o + it * abstand })
            leere()
        }
        abschliessen(i - 3 * abstand - 1)
    }

    fun fertig(): Ergebnis {
        auf(netzfaden) {
            if (!jedesBildDreimal && eingaben.size >= 3) {
                val ids = eingaben.keys.sorted()
                for (k in 0..ids.size - 3 step 3) rechne(ids.subList(k, k + 3))
                if (ids.size % 3 != 0) rechne(ids.takeLast(3))
            }
            leere()
            abschliessen(n - 1)
        }.get()
        bewegungsfaden.submit { }.get()
        pruefe()
        while (bewegt.size < n) bewegt += Bewegt.NICHTS

        val schnitte = schnitte()
        val kand = List(n) { Verknuepfung.vereine(kandidaten[it], bewegt[it].baelle, bewegt[it].spieler) }
        val amSpieler = bewegt.map { it.amSpieler }
        val roh = Verknuepfung.spur(kand, fps, schnitte, Verknuepfung.schwerkraftPx(kal.kamera), amSpieler)
        Verknuepfung.fuelleAmSpieler(roh, amSpieler, fps, schnitte)
        val lagen = verfolger.jeBild(n)
        val zurueck = lagen?.map { Drehung.matrix(Drehung.minus(it)) }
        val daneben = linien.daneben(n)
        val gerade = Spur(roh.u.copyOf(), roh.v.copyOf())
        for (i in 0 until n) if (gerade.da(i)) {
            var p = kal.linse.entzerre(gerade.u[i], gerade.v[i])
            if (zurueck != null) p = Drehung.punkt(p[0], p[1], zurueck[i], kal.kamera.f, w, h)
            if (daneben.any { i in it }) p = doubleArrayOf(Double.NaN, Double.NaN)
            gerade.u[i] = p[0]; gerade.v[i] = p[1]
        }
        val a = Schlagauswertung(kal.kamera, doppel) { t, seite -> spielerY(t, seite, zurueck) }
        val vermutet = Aufschlagsuche.vermuteteSchnitte(unterschied.toDoubleArray(), block.toDoubleArray(), schnitte)
        val ereignisse = a.werteAus(gerade, fps, Verknuepfung.abschnitte(gerade, fps, schnitte), schnitte, vermutet)
        fun uhr(i: Int) = String.format(Locale.GERMANY, "%d:%04.1f", (i / fps).toInt() / 60, i / fps % 60)
        val hinweise = lagen?.let { l -> verfolger.rucke(l).map { (i, px) -> "Kamera bewegt bei ${uhr(i)} (${rundeGanz(px)} Pixel), ausgeglichen" } }.orEmpty() +
            daneben.map { "Von ${uhr(it.first)} bis ${uhr(it.last)} passen die Linien nicht zum Platz (Kamera versetzt?): nicht ausgewertet" }
        return Ergebnis(roh, ereignisse, hinweise + a.protokoll, schnitte, lagen, Aufschlagsuche.punkte(a.aufschlaege))
    }

    /** Threads beenden; wartet, bis das Netz nicht mehr benutzt wird. */
    override fun close() {
        if (fehler == null) fehler = IllegalStateException("beendet")
        netzfaden.shutdown()
        bewegungsfaden.shutdown()
        netzfaden.awaitTermination(1, TimeUnit.MINUTES)
        bewegungsfaden.awaitTermination(1, TimeUnit.MINUTES)
    }

    private fun leere() {
        freieEingaben += eingaben.values
        eingaben.clear()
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

    /** Auf 512 x 288 verkleinern (bilinear, wie im Trainingsmaterial). Gemittelt wird vor der Farbumrechnung. */
    private fun netzeingabe(b: YuvBild, z: ByteArray): ByteArray {
        val n = B * H
        val wc = w / 2
        val cMax = wc - 1; val czMax = h / 2 - 1
        for (y in 0 until H) {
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

    private fun rechne(ids: List<Int>) {
        for ((k, i) in ids.withIndex()) eingaben.getValue(i).copyInto(fenster, k * 3 * B * H)
        val heat = netz.rechne(fenster)
        fensterzahl++
        for ((k, i) in ids.withIndex()) {
            val ab = k * B * H
            for (s in maske.indices) maske[s] = if (heat[ab + s] < 0) 1 else 0 // Byte < 0 heißt >= 128, also über 0,5
            for (s in maske.indices) {
                if (maske[s] == 0.toByte()) continue
                var tiefe = 0
                stapel[tiefe++] = s
                maske[s] = 0
                var g = 0.0; var gu = 0.0; var gv = 0.0
                while (tiefe > 0) {
                    val p = stapel[--tiefe]
                    val x = p % B; val y = p / B
                    val f = (heat[ab + p].toInt() and 255) / 255.0
                    g += f; gu += f * x; gv += f * y
                    for (q in max(0, y - 1)..min(H - 1, y + 1)) for (r in max(0, x - 1)..min(B - 1, x + 1)) {
                        if (maske[q * B + r] != 0.toByte()) { maske[q * B + r] = 0; stapel[tiefe++] = q * B + r }
                    }
                }
                treffer.getOrPut(i) { ArrayList() } += doubleArrayOf((gu / g - versatzX) / massstab, (gv / g - versatzY) / massstab, g)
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
    private fun miss(b: YuvBild) {
        val s = max(1, w / 320)
        val bz = w / s; val hz = h / s
        val z = klein2 ?: IntArray(bz * hz)
        for (r in 0 until hz) for (c in 0 until bz) {
            var g = 0
            for (y in r * s until (r + 1) * s step 2) for (x in c * s until (c + 1) * s step 2) g += b.y[y * w + x].toInt() and 255
            z[r * bz + c] = g
        }
        val f = 255.0 / 219 / (((s + 1) / 2) * ((s + 1) / 2)) // Helligkeit auf 0..255 gestreckt
        var summe = 0L
        var viele = 0
        bloecke.fill(0.0)
        klein?.let { k ->
            for (r in 0 until hz) {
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
        klein2 = klein
        klein = z
    }

    /** Schnitt = einzelner Ausreißer im Mittel und im Anteil stark geänderter Felder (siehe find_cuts in pipeline.py). */
    private fun schnitte(): List<Int> {
        fun um(d: List<Double>, k: Int) = median(d.subList(max(0, k - 15), min(d.size, k + 16)).toDoubleArray())
        val d = unterschied
        return d.indices.filter { k ->
            val m = um(d, k); val n = um(stark, k)
            d[k] > max(4 * m, m + 1.0) && stark[k] > max(3 * n, n + 0.006) && d[k] >= d.subList(max(0, k - 3), min(d.size, k + 4)).max()
        }
    }

    /** Längsposition des Spielers aus dem Fußpunkt seines Kastens, Median über 0,4 s. */
    private fun spielerY(t: Double, seite: Seite, zurueck: List<DoubleArray>?): Double? {
        val y = ArrayList<Double>()
        for (i in max(0, rundeGanz((t - 0.2) * fps))..min(bewegt.size - 1, rundeGanz((t + 0.2) * fps))) for (k in bewegt[i].spieler) {
            var p = kal.linse.entzerre(k.x + k.b / 2, k.y + k.h)
            if (zurueck != null) p = Drehung.punkt(p[0], p[1], zurueck[i], kal.kamera.f, w, h)
            val o = kal.kamera.aufHoehe(p[0], p[1], 0.0)
            if ((o[1] > 0) == (seite == Seite.HINTEN) && Math.abs(o[0]) < 9 && Math.abs(o[1]) > 3 && Math.abs(o[1]) < 19) y += o[1]
        }
        return if (y.isEmpty()) null else median(y.toDoubleArray())
    }

    companion object {
        const val B = 512
        const val H = 288
        private const val BLOCK_X = 45 // Blöcke je Zeile und Spalte wie in pipeline.py
        private const val BLOCK_Y = 26
    }
}
