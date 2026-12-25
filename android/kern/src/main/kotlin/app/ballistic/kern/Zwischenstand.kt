package app.ballistic.kern

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * Sichert den Stand einer laufenden Auswertung in einem eigenen Ordner, damit sie nach einem Abbruch dort weitergeht und Bit für
 * Bit dasselbe liefert. Drei Dateien: "auftrag" (womit ausgewertet wird, einmal geschrieben), "verlauf" (Messwerte je Bild, wächst
 * nur an) und "stand" (wie weit der Verlauf gilt und was die Bildverarbeitung sich gemerkt hat). Der Stand wird als Ganzes
 * ersetzt; bricht es mitten im Schreiben ab, gilt der vorige.
 */
class Zwischenstand(private val ordner: File, /** So oft wird gesichert. */ val alleMs: Long = 60_000) {
    /** Womit ein Video ausgewertet wird. */
    class Auftrag(
        val fps: Double, val hintergrund: YuvBild, val kal: Kalibrierung, val ausblenden: IntArray?, val durchlaeufe: Durchlaeufe, val doppel: Boolean,
        /** Bilder im ganzen Video, für die Anzeige */ val bilder: Int, /** was die App sich dazu merken will */ val zusatz: String = "",
    )

    /** Ein Stand: Bilder bis [bis] sind gemessen, zum Fortsetzen braucht es das Video ab Bild [ab], also ab [abZeit]. */
    internal class Stand(val bis: Int, val ab: Int, val abZeit: Long, /** so oft wurde schon gesichert */ val stuecke: Int, val verlauf: DataInputStream, val zustand: DataInputStream) {
        fun schliesse() { verlauf.close(); zustand.close() }
    }

    private val auftragsdatei = File(ordner, "auftrag")
    private val verlaufsdatei = File(ordner, "verlauf")
    private val standdatei = File(ordner, "stand")
    private var laenge = 0L // so viel vom Verlauf gilt
    private var stuecke = 0

    /** Neue Auswertung: Was hier lag, gilt nicht mehr. */
    fun beginne(a: Auftrag) {
        loesche()
        ordner.mkdirs()
        ersetze(auftragsdatei) { d ->
            d.writeInt(FASSUNG)
            d.writeDouble(a.fps); d.writeInt(a.bilder); d.writeUTF(a.zusatz)
            d.writeInt(a.hintergrund.w); d.writeInt(a.hintergrund.h)
            for (e in listOf(a.hintergrund.y, a.hintergrund.u, a.hintergrund.v)) d.write(e)
            val k = a.kal.kamera; val l = a.kal.linse
            for (z in doubleArrayOf(k.f, *k.r, *k.t, l.k1, l.k2, a.kal.fehlerPx, a.kal.deckung)) d.writeDouble(z)
            d.writeInt(a.kal.punkte); d.writeBoolean(a.kal.vonHand)
            d.writeInt(a.ausblenden?.size ?: 0); a.ausblenden?.forEach(d::writeInt)
            d.writeUTF(a.durchlaeufe.name); d.writeBoolean(a.doppel)
        }
    }

    /** null, wenn hier nichts liegt oder es von einer Fassung stammt, die anders gerechnet hat. */
    fun auftrag(): Auftrag? = runCatching {
        DataInputStream(auftragsdatei.inputStream().buffered(PUFFER)).use { d ->
            check(d.readInt() == FASSUNG)
            val fps = d.readDouble(); val bilder = d.readInt(); val zusatz = d.readUTF()
            val b = YuvBild(d.readInt(), d.readInt())
            for (e in listOf(b.y, b.u, b.v)) d.readFully(e)
            val z = DoubleArray(17) { d.readDouble() }
            val kal = Kalibrierung(Kamera(z[0], z.copyOfRange(1, 10), z.copyOfRange(10, 13), b.w, b.h), Linse(z[13], z[14], b.w, b.h), z[15], d.readInt(), z[16], d.readBoolean())
            val aus = IntArray(d.readInt()) { d.readInt() }
            Auftrag(fps, b, kal, aus.takeIf { it.isNotEmpty() }, Durchlaeufe.valueOf(d.readUTF()), d.readBoolean(), bilder, zusatz)
        }
    }.getOrNull()

    /** So viele Bilder sind schon gemessen; 0, wenn nichts gesichert ist. */
    fun bis(): Int = runCatching { DataInputStream(standdatei.inputStream()).use { check(it.readInt() == FASSUNG); it.readInt() } }.getOrDefault(0)

    /** Wann zuletzt gesichert wurde (wie [File.lastModified]). */
    fun wann() = maxOf(standdatei.lastModified(), auftragsdatei.lastModified())

    fun loesche() { laenge = 0; stuecke = 0; ordner.deleteRecursively() }

    internal fun lies(): Stand? {
        laenge = 0; stuecke = 0
        if (!standdatei.exists()) return null
        val z = DataInputStream(standdatei.inputStream().buffered(PUFFER))
        try {
            check(z.readInt() == FASSUNG) { "Zwischenstand einer anderen Fassung" }
            val bis = z.readInt(); val ab = z.readInt(); val abZeit = z.readLong()
            val gilt = z.readLong(); val zahl = z.readInt()
            check(verlaufsdatei.length() >= gilt) { "Zwischenstand unvollständig" }
            RandomAccessFile(verlaufsdatei, "rw").use { it.setLength(gilt) } // was danach kam, gehört zu keinem Stand
            laenge = gilt; stuecke = zahl
            return Stand(bis, ab, abZeit, zahl, DataInputStream(verlaufsdatei.inputStream().buffered(PUFFER)), z)
        } catch (t: Throwable) {
            z.close()
            throw t
        }
    }

    internal fun schreibe(bis: Int, ab: Int, abZeit: Long, teile: List<Teilstand>) {
        ordner.mkdirs()
        val neu = RandomAccessFile(verlaufsdatei, "rw").use { f ->
            f.seek(laenge)
            for (t in teile) f.write(t.verlauf)
            f.fd.sync() // auch wenn gleich der Akku leer ist
            f.filePointer
        }
        ersetze(standdatei) { d ->
            d.writeInt(FASSUNG); d.writeInt(bis); d.writeInt(ab); d.writeLong(abZeit); d.writeLong(neu); d.writeInt(stuecke + 1)
            for (t in teile) d.write(t.zustand)
        }
        laenge = neu; stuecke++
    }

    private fun ersetze(datei: File, tu: (DataOutputStream) -> Unit) {
        val neu = File(datei.path + ".neu")
        FileOutputStream(neu).use { f -> DataOutputStream(f.buffered(PUFFER)).let { tu(it); it.flush() }; f.fd.sync() }
        check(neu.renameTo(datei)) { "Zwischenstand lässt sich nicht speichern" }
    }

    private companion object {
        /** Erhöhen, wenn sich die Bildverarbeitung oder der Aufbau der Dateien ändert: Alt und Neu lassen sich nicht mischen. */
        const val FASSUNG = 4
        const val PUFFER = 1 shl 16
    }
}

/** Was ein Thread der Auswertung zu einem Stand beiträgt. */
internal class Teilstand(val verlauf: ByteArray, val zustand: ByteArray)

/** Eine Liste, die nur wächst; gesichert wird jedes Mal nur, was seit dem letzten Mal dazukam. */
internal class Verlauf<T>(private val liste: MutableList<T>, private val schreibe: DataOutputStream.(T) -> Unit, private val lies: DataInputStream.() -> T) {
    private var gesichert = 0

    fun sichere(d: DataOutputStream) {
        d.writeInt(liste.size - gesichert)
        for (k in gesichert until liste.size) d.schreibe(liste[k])
        gesichert = liste.size
    }

    fun ergaenze(d: DataInputStream) {
        repeat(d.readInt()) { liste += d.lies() }
        gesichert = liste.size
    }
}

/** Alles, was ein Thread der Auswertung sich merkt: wachsende Listen und sein Zustand nach dem letzten Bild. */
internal class Gedaechtnis(private val listen: List<Verlauf<*>>, private val schreibe: (DataOutputStream) -> Unit, private val lies: (DataInputStream) -> Unit) {
    fun sichere(): Teilstand {
        fun bytes(tu: (DataOutputStream) -> Unit) = ByteArrayOutputStream(1 shl 16).also { tu(DataOutputStream(it)) }.toByteArray()
        return Teilstand(bytes { d -> listen.forEach { it.sichere(d) } }, bytes(schreibe))
    }

    fun ergaenze(d: DataInputStream) = listen.forEach { it.ergaenze(d) }
    fun stelleHer(d: DataInputStream) = lies(d)
}

internal fun DataOutputStream.punkt(p: DoubleArray) { writeInt(p.size); for (x in p) writeDouble(x) }
internal fun DataInputStream.punkt() = DoubleArray(readInt()) { readDouble() }
internal fun DataOutputStream.punkte(l: List<DoubleArray>) { writeInt(l.size); for (p in l) punkt(p) }
internal fun DataInputStream.punkte(): List<DoubleArray> = List(readInt()) { punkt() }
internal fun DataOutputStream.kaesten(l: List<Kasten>) { writeInt(l.size); for (k in l) { writeDouble(k.x); writeDouble(k.y); writeDouble(k.b); writeDouble(k.h) } }
internal fun DataInputStream.kaesten(): List<Kasten> = List(readInt()) { Kasten(readDouble(), readDouble(), readDouble(), readDouble()) }
