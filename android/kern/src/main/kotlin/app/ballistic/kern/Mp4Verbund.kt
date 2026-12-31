package app.ballistic.kern

import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/** Eine Datei, in der man überall lesen kann. */
interface Lesbar {
    val laenge: Long
    /** Wie viele Bytes ab dieser Stelle gelesen wurden; 0 oder −1 nur am Ende. */
    fun lies(ab: Long, ziel: ByteArray, von: Int, n: Int): Int
}

class Passtnicht(text: String) : Exception(text)

/**
 * Mehrere MP4-Dateien derselben Aufnahme, zu lesen wie eine einzige. Kopiert wird nichts: Neu ist nur das Inhaltsverzeichnis am Anfang
 * (moov), dahinter liegen die Teile, wie sie sind, in einem einzigen mdat. Bild und Ton bleiben in jedem Teil genau so zueinander, wie
 * sie aufgenommen sind; der nächste Teil beginnt, wo die Bilder des vorigen enden.
 */
class Mp4Verbund(teile: List<Lesbar>, namen: List<String> = teile.indices.map { "Teil ${it + 1}" }) : Lesbar {
    private val kopf: ByteArray
    private val beginn = LongArray(teile.size + 1) // so liegt jeder Teil in der gemeinsamen Datei
    /** Wann jeder Teil beginnt [s], und danach das Ende. */
    val zeiten: DoubleArray
    val bilder: Int
    override val laenge: Long

    init {
        require(teile.isNotEmpty())
        val gelesen = teile.mapIndexed { i, t -> Mp4Datei.lies(t, namen[i]) }
        val erste = gelesen[0]
        val bild = gelesen.mapIndexed { i, d -> d.spur("vide") ?: throw Passtnicht("${namen[i]} enthält kein Bild") }
        for ((i, b) in bild.withIndex()) if (!b.gleich(bild[0])) throw Passtnicht("${namen[i]} ist anders aufgenommen als ${namen[0]} (Auflösung oder Format)")
        val takt = bild[0].takt.toLong()
        val ab = LongArray(teile.size + 1)
        for ((i, b) in bild.withIndex()) ab[i + 1] = ab[i] + b.leer + b.dauern.sum()
        zeiten = DoubleArray(ab.size) { ab[it].toDouble() / takt }
        bilder = bild.sumOf { it.groessen.size }

        val ton = gelesen.map { d -> d.spur("soun")?.takeIf { it.groessen.isNotEmpty() } }
        val tonVorlage = ton.firstOrNull { it != null }
        for ((i, t) in ton.withIndex()) if (t != null && !t.gleich(tonVorlage!!)) throw Passtnicht("Der Ton von ${namen[i]} ist anders aufgenommen als der Rest")

        // Erst mit falschen Stellen bauen, um zu wissen, wie lang das Verzeichnis wird
        fun verzeichnis(versatz: LongArray): ByteArray {
            val dauer = ab.last() * erste.takt / takt
            val spuren = listOfNotNull(Spurbau(bild, ab, takt, versatz, erste.takt).box(dauer), tonVorlage?.let { v -> Spurbau(ton, LongArray(ab.size) { ab[it] * v.takt / takt }, v.takt.toLong(), versatz, erste.takt).box(dauer) })
            return box("moov", mitDauer(erste.mvhd, 12, dauer), *spuren.toTypedArray())
        }
        val davor = erste.ftyp.size + verzeichnis(LongArray(teile.size)).size + 16
        beginn[0] = davor.toLong()
        for ((i, t) in teile.withIndex()) beginn[i + 1] = beginn[i] + t.laenge
        laenge = beginn.last()
        kopf = erste.ftyp + verzeichnis(beginn) + ByteBuffer.allocate(16).putInt(1).put("mdat".toByteArray()).putLong(laenge - davor + 16).array()
        check(kopf.size == davor)
    }

    private val offen = teile
    override fun lies(ab: Long, ziel: ByteArray, von: Int, n: Int) = lies(offen, ab, ziel, von, n)

    /** Dasselbe mit neu geöffneten Teilen: Das Verzeichnis eines ganzen Matches zu lesen, dauert. */
    fun mit(offen: List<Lesbar>): Lesbar = object : Lesbar {
        init { require(offen.indices.all { offen[it].laenge == beginn[it + 1] - beginn[it] }) { "Die Dateien haben sich geändert" } }
        override val laenge = this@Mp4Verbund.laenge
        override fun lies(ab: Long, ziel: ByteArray, von: Int, n: Int) = lies(offen, ab, ziel, von, n)
    }

    private fun lies(teile: List<Lesbar>, ab: Long, ziel: ByteArray, von: Int, n: Int): Int {
        if (ab >= laenge) return -1
        if (n == 0) return 0
        if (ab < kopf.size) return min(n, kopf.size - ab.toInt()).also { kopf.copyInto(ziel, von, ab.toInt(), ab.toInt() + it) }
        var i = teile.size - 1
        while (beginn[i] > ab) i--
        val m = min(n.toLong(), beginn[i + 1] - ab).toInt()
        val k = teile[i].lies(ab - beginn[i], ziel, von, m)
        if (k <= 0) throw java.io.IOException("Teil ${i + 1} ist kürzer als vorher")
        return k
    }

    /** Eine Spur aus den Spuren aller Teile. null: Dieser Teil hat sie nicht. */
    private class Spurbau(val teile: List<Mp4Datei.Spur?>, val ab: LongArray, val takt: Long, val versatz: LongArray, val filmtakt: Int) {
        fun box(filmdauer: Long): ByteArray {
            val vorlage = teile.first { it != null }!!
            val stts = Lauf(); val stsz = Zahlen(); val stss = Zahlen(); val stsc = Zahlen(); val co64 = Zahlen(); val versetzt = Lauf()
            val hatVersatz = teile.any { it?.versetzt != null }
            val nurSchluessel = teile.all { it == null || it.schluessel == null }
            var erstes = Long.MIN_VALUE // so beginnt das erste Bild, in der Zeit aller Teile
            var jetzt = 0L // dort beginnt das nächste
            var spaet = 0 // so viel später wird höchstens gezeigt als dekodiert
            var n = 0; var stueck = 0; var jeStueck = -1
            for ((k, t) in teile.withIndex()) {
                if (t == null) continue
                var soll = ab[k] + t.leer - t.vorlauf
                if (erstes == Long.MIN_VALUE) { erstes = soll; jetzt = soll }
                for (i in t.groessen.indices) {
                    if (n > 0) { // wie lange das vorige dauert, sagt erst das nächste
                        val d = max(0L, soll - jetzt)
                        stts.dazu(d.toInt()); jetzt += d
                    }
                    stsz.int(t.groessen[i])
                    if (hatVersatz) (t.versetzt?.get(i) ?: 0).let { versetzt.dazu(it); spaet = max(spaet, it) }
                    soll += t.dauern[i]
                    n++
                }
                if (!nurSchluessel) (t.schluessel ?: IntArray(t.groessen.size) { it + 1 }).forEach { stss.int(n - t.groessen.size + it) }
                for ((i, o) in t.stellen.withIndex()) {
                    stueck++
                    if (t.jeStueck[i] != jeStueck) { jeStueck = t.jeStueck[i]; stsc.int(stueck).int(jeStueck).int(1) }
                    co64.long(o + versatz[k])
                }
                if (k == teile.indexOfLast { it != null }) { stts.dazu(t.dauern.last()); jetzt = soll }
            }
            val dauer = jetzt - erstes
            fun film(x: Long) = x * filmtakt / takt
            val elst = Zahlen().apply {
                if (erstes > 0) { int(2).int(film(erstes).toInt()).int(-1).int(0x10000) } else int(1)
                int(film(dauer + spaet + min(0L, erstes) + takt / filmtakt).toInt()).int(max(0L, -erstes).toInt()).int(0x10000)
            }
            val stbl = box("stbl", vorlage.stsd,
                box("stts", kopf(0), stts.box()),
                *(if (hatVersatz) arrayOf(box("ctts", kopf(if (versetzt.negativ) 1 else 0), versetzt.box())) else emptyArray()),
                *(if (nurSchluessel) emptyArray() else arrayOf(box("stss", kopf(0), zahl(stss.n), stss.aus()))),
                box("stsz", kopf(0), zahl(0), zahl(n), stsz.aus()),
                box("stsc", kopf(0), zahl(stsc.n / 3), stsc.aus()),
                box("co64", kopf(0), zahl(stueck), co64.aus()))
            return box("trak", mitDauer(vorlage.tkhd, 16, filmdauer), box("edts", box("elst", kopf(0), elst.aus())),
                box("mdia", mitDauer(vorlage.mdhd, 12, dauer), vorlage.hdlr, box("minf", *vorlage.minf.toTypedArray(), stbl)))
        }
    }

    /** Gleiche Werte hintereinander stehen in MP4 nur einmal da. */
    private class Lauf {
        private val z = Zahlen(); private var wert = 0; private var anzahl = 0; private var laeufe = 0
        var negativ = false; private set
        fun dazu(x: Int) { if (anzahl > 0 && x == wert) { anzahl++; return }; schreibe(); wert = x; anzahl = 1; if (x < 0) negativ = true }
        private fun schreibe() { if (anzahl > 0) { z.int(anzahl).int(wert); laeufe++ } }
        fun box(): ByteArray { schreibe(); anzahl = 0; return zahl(laeufe) + z.aus() }
    }

    private class Zahlen {
        private var b = ByteBuffer.allocate(1024)
        var n = 0; private set
        private fun platz(k: Int) { if (b.remaining() < k) { b.flip(); b = ByteBuffer.allocate(b.capacity() * 2).put(b) } }
        fun int(x: Int) = apply { platz(4); b.putInt(x); n++ }
        fun long(x: Long) = apply { platz(8); b.putLong(x); n++ }
        fun aus(): ByteArray = b.array().copyOf(b.position())
    }

    private companion object {
        fun zahl(x: Int): ByteArray = ByteBuffer.allocate(4).putInt(x).array()
        fun kopf(fassung: Int) = zahl(fassung shl 24)
        fun box(art: String, vararg inhalt: ByteArray): ByteArray {
            val n = 8 + inhalt.sumOf { it.size }
            return ByteBuffer.allocate(n).putInt(n).put(art.toByteArray()).apply { inhalt.forEach { put(it) } }.array()
        }

        /** In mvhd, mdhd und tkhd steht die Dauer hinter zwei Zeiten; stelle: im Kopf der alten Fassung mit 32 Bit, ab dem Ende von Fassung und Merkern. */
        fun mitDauer(box: ByteArray, stelle: Int, dauer: Long): ByteArray = box.copyOf().also {
            val b = ByteBuffer.wrap(it)
            if (it[8].toInt() == 1) b.putLong(12 + stelle + 8, dauer) else b.putInt(12 + stelle, min(dauer, 0xFFFFFFFEL).toInt())
        }
    }
}

/** Das Inhaltsverzeichnis einer MP4-Datei, so weit es zum Aneinanderhängen gebraucht wird. */
internal class Mp4Datei private constructor(val ftyp: ByteArray, val mvhd: ByteArray, /** je Sekunde */ val takt: Int, private val spuren: List<Spur>) {
    fun spur(art: String) = spuren.firstOrNull { it.art == art }

    class Spur(
        val art: String, val tkhd: ByteArray, val mdhd: ByteArray, val hdlr: ByteArray, /** ohne stbl */ val minf: List<ByteArray>, val stsd: ByteArray, val takt: Int,
        /** So viel später beginnt sie als der Film, und so viel wird vorn übersprungen */ val leer: Long, val vorlauf: Long,
        val groessen: IntArray, val dauern: IntArray, /** Anzeige nach dem Dekodieren */ val versetzt: IntArray?, /** Nummern ab 1; null: jedes */ val schluessel: IntArray?,
        val stellen: LongArray, val jeStueck: IntArray,
    ) {
        /** Lässt sich mit denselben Einstellungen dekodieren. */
        fun gleich(o: Spur) = takt == o.takt && kennung.contentEquals(o.kennung)

        /** Beschreibung ohne die Datenrate, die in jedem Teil anders ist. */
        private val kennung: ByteArray by lazy {
            val e = Bereich(stsd, 16, stsd.size).kinder().first()
            // Bild: Kopf mit Breite und Höhe und die Einstellungen des Encoders; Ton: Kanäle und Abtastrate
            if (art == "vide") e.art.toByteArray() + e.b.copyOfRange(e.von + 24, e.von + 28) + e.ab(78).kinder().filter { it.art == "avcC" || it.art == "hvcC" }.flatMap { it.inhalt().toList() }.toByteArray()
            else e.art.toByteArray() + e.b.copyOfRange(e.von + 16, e.von + 28)
        }
    }

    /** Ein Kasten: b[von, bis), ohne die 8 Bytes mit Länge und Art davor. */
    private class Bereich(val b: ByteArray, val von: Int, val bis: Int, val art: String = "", private val anfang: Int = von) {
        fun int(k: Int) = ByteBuffer.wrap(b).getInt(von + k)
        fun long(k: Int) = ByteBuffer.wrap(b).getLong(von + k)
        fun ganz() = b.copyOfRange(anfang, bis)
        fun inhalt() = b.copyOfRange(von, bis)
        fun ab(k: Int) = Bereich(b, von + k, bis, art)
        fun kinder(): List<Bereich> {
            val l = ArrayList<Bereich>(); var p = von
            while (p + 8 <= bis) {
                val n = ByteBuffer.wrap(b).getInt(p).let { if (it == 0) bis - p else it }
                if (n < 8 || p + n > bis) break
                l += Bereich(b, p + 8, p + n, String(b, p + 4, 4, Charsets.ISO_8859_1), p)
                p += n
            }
            return l
        }
        fun kind(a: String) = kinder().firstOrNull { it.art == a }
    }

    companion object {
        private const val GROESSTES = 200_000_000L // Verzeichnis; größer ist es nur in einer kaputten Datei

        fun lies(d: Lesbar, name: String): Mp4Datei {
            fun hole(ab: Long, n: Int): ByteArray {
                val z = ByteArray(n); var da = 0
                while (da < n) { val k = d.lies(ab + da, z, da, n - da); if (k <= 0) throw Passtnicht("$name ist unvollständig"); da += k }
                return z
            }
            var ftyp: ByteArray? = null; var moov: ByteArray? = null
            var p = 0L
            while (p + 8 <= d.laenge && (ftyp == null || moov == null)) {
                val k = ByteBuffer.wrap(hole(p, 8))
                var n = k.getInt().toLong() and 0xFFFFFFFFL
                val art = String(k.array(), 4, 4, Charsets.ISO_8859_1)
                if (n == 1L) n = ByteBuffer.wrap(hole(p + 8, 8)).getLong() else if (n == 0L) n = d.laenge - p
                if (n < 8 || p + n > d.laenge) break
                if (art == "ftyp" || art == "moov") { if (n > GROESSTES) break; hole(p, n.toInt()).let { if (art == "ftyp") ftyp = it else moov = it } }
                p += n
            }
            val film = moov?.let { Bereich(it, 8, it.size) } ?: throw Passtnicht("$name ist keine fertige MP4-Datei")
            val mvhd = film.kind("mvhd") ?: throw Passtnicht("$name ist beschädigt")
            val takt = mvhd.int(if (mvhd.b[mvhd.von].toInt() == 1) 20 else 12)
            val spuren = try { film.kinder().filter { it.art == "trak" }.mapNotNull { spur(it, takt) } } catch (e: RuntimeException) { throw Passtnicht("$name ist beschädigt") }
            if (spuren.none { it.art == "vide" && it.groessen.isNotEmpty() }) throw Passtnicht("$name enthält kein Bild")
            return Mp4Datei(ftyp ?: throw Passtnicht("$name ist keine MP4-Datei"), mvhd.ganz(), takt, spuren)
        }

        private fun spur(trak: Bereich, filmtakt: Int): Spur? {
            val mdia = trak.kind("mdia")!!
            val art = mdia.kind("hdlr")!!.let { String(it.b, it.von + 8, 4, Charsets.ISO_8859_1) }
            if (art != "vide" && art != "soun") return null
            val mdhd = mdia.kind("mdhd")!!
            val takt = mdhd.int(if (mdhd.b[mdhd.von].toInt() == 1) 20 else 12)
            val minf = mdia.kind("minf")!!
            val stbl = minf.kind("stbl")!!
            val stsd = stbl.kind("stsd")!!
            if (stsd.int(4) != 1) return null

            val sz = stbl.kind("stsz")!!
            val n = sz.int(8)
            val groessen = sz.int(4).let { alle -> IntArray(n) { if (alle != 0) alle else sz.int(12 + 4 * it) } }
            fun laeufe(b: Bereich): IntArray {
                val aus = IntArray(n); var i = 0
                for (k in 0 until b.int(4)) repeat(b.int(8 + 8 * k)) { if (i < n) aus[i++] = b.int(12 + 8 * k) }
                return aus
            }
            val stellen = stbl.kind("co64")?.let { c -> LongArray(c.int(4)) { c.long(8 + 8 * it) } } ?: stbl.kind("stco")!!.let { c -> LongArray(c.int(4)) { c.int(8 + 4 * it).toLong() and 0xFFFFFFFFL } }
            val sc = stbl.kind("stsc")!!
            val jeStueck = IntArray(stellen.size)
            for (k in 0 until sc.int(4)) {
                val bis = if (k + 1 < sc.int(4)) sc.int(8 + 12 * (k + 1)) - 1 else stellen.size
                for (s in sc.int(8 + 12 * k) - 1 until bis) jeStueck[s] = sc.int(12 + 12 * k)
            }
            require(jeStueck.sum() == n)

            var leer = 0L; var vorlauf = 0L
            trak.kind("edts")?.kind("elst")?.let { e ->
                val lang = e.b[e.von].toInt() == 1
                for (k in 0 until e.int(4)) {
                    val o = 8 + k * if (lang) 20 else 12
                    val dauer = if (lang) e.long(o) else e.int(o).toLong() and 0xFFFFFFFFL
                    val ab = if (lang) e.long(o + 8) else e.int(o + 4).toLong()
                    if (ab < 0) leer += dauer * takt / filmtakt else { vorlauf = ab; break }
                }
            }
            return Spur(art, trak.kind("tkhd")!!.ganz(), mdhd.ganz(), mdia.kind("hdlr")!!.ganz(), minf.kinder().filter { it.art != "stbl" }.map { it.ganz() }, stsd.ganz(), takt, leer, vorlauf,
                groessen, laeufe(stbl.kind("stts")!!), stbl.kind("ctts")?.let(::laeufe), stbl.kind("stss")?.let { s -> IntArray(s.int(4)) { s.int(8 + 4 * it) } }, stellen, jeStueck)
        }
    }
}
