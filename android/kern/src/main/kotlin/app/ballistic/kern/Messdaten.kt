package app.ballistic.kern

import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Alles, was die Bildverarbeitung aus einem Video gemessen hat. [werteAus] macht daraus Ballspur, Schläge und Aufsprünge, ohne
 * das Video noch einmal zu brauchen. [text] und [lies] schreiben und lesen es als Datei: So lässt sich am PC genau nachstellen,
 * was am Handy herauskam. Bilder oder Ton sind nicht enthalten, vom Ton nur, wann es wie laut knallt. Gerechnet wird schon am Handy mit den Werten, wie sie in der
 * Datei stehen (auf 1/1000 Pixel gerundet); sonst könnte eine knappe Entscheidung beim Nachstellen anders ausgehen.
 */
class Messdaten(
    val fps: Double, val w: Int, val h: Int, val kamera: Kamera, val linse: Linse, val doppel: Boolean,
    netz: List<List<DoubleArray>>, bewegt: List<Bewegt>,
    val schnitte: List<Int>, val vermutet: List<Int>,
    lagen: List<DoubleArray>?,
    /** Bild und Pixel */ val rucke: List<Pair<Int, Double>>,
    /** Hier passen die Linien nicht zum Platz. */ val daneben: List<IntRange>,
    /** null: Video ohne Ton oder Messdaten aus der Zeit vor 0.21.0 */ knalle: Knalle? = null,
    /** Körperhaltung bei den Schlägen, bei denen das Gelenknetz schon hingesehen hat */ haltungen: List<Haltung> = emptyList(),
) {
    /** je Bild: Bälle laut Netz */
    val netz = netz.map { runde(it, 1000.0) }
    val bewegt = bewegt.map { Bewegt(runde(it.baelle, 1000.0), it.spieler, runde(it.amSpieler, 1000.0)) }
    /** Kameradrehung je Bild gegen die Kalibrierung; null, wenn die Kamera stillstand. */
    val lagen = lagen?.let { runde(it, 1e6) }

    val knalle = knalle?.gerundet()
    val haltungen = haltungen.map { Haltung(Math.round(it.t * 1e4) / 1e4, it.seite, it.drehung?.let(::runde), it.haende?.run { Haende(runde(rechts), runde(links)) }, it.ueberall) }.sortedWith(compareBy({ it.t }, { it.seite }))
    private fun runde(x: Double) = if (x.isNaN()) x else Math.round(x * 1e3) / 1e3

    /** Dieselben Messdaten mit dem, was erst die Auswertung am Ton und an der Körperhaltung nachgesehen hat. */
    fun mit(knalle: Knalle?, haltungen: List<Haltung>) = Messdaten(fps, w, h, kamera, linse, doppel, netz, bewegt, schnitte, vermutet, lagen, rucke, daneben, knalle, haltungen)

    private fun runde(l: List<DoubleArray>, fein: Double) = l.map { p -> DoubleArray(p.size) { Math.round(p[it] * fein) / fein } }

    /**
     * hoere: an diesen Stellen (in der Zeit der Ballspur) in den Ton des Videos hineinhören; null: ging nicht, dann zählt, was schon da ist.
     * sieh: bei diesen Schlägen die Körperhaltung ansehen; für die, die im Ergebnis fehlen, gilt weiter, was schon da ist.
     */
    fun werteAus(hoere: (List<Stueck>) -> Knalle? = { null }, sieh: (List<Blick>) -> List<Haltung> = { emptyList() }): Auswerter.Ergebnis {
        val n = netz.size
        val kand = List(n) { Verknuepfung.vereine(netz[it], bewegt[it].baelle, bewegt[it].spieler) }
        val amSpieler = bewegt.map { it.amSpieler }
        val roh = Verknuepfung.spur(kand, fps, schnitte, Verknuepfung.schwerkraftPx(kamera), amSpieler)
        Verknuepfung.fuelleAmSpieler(roh, amSpieler, fps, schnitte)
        val zurueck = lagen?.map { Drehung.matrix(Drehung.minus(it)) }
        fun entzerrt(i: Int, u: Double, v: Double) = linse.entzerre(u, v).let { p -> if (zurueck == null) p else Drehung.punkt(p[0], p[1], zurueck[i], kamera.f, w, h) }
        val gerade = Spur(roh.u.copyOf(), roh.v.copyOf())
        for (i in 0 until n) if (gerade.da(i)) {
            val p = if (daneben.any { i in it }) doubleArrayOf(Double.NaN, Double.NaN) else entzerrt(i, gerade.u[i], gerade.v[i])
            gerade.u[i] = p[0]; gerade.v[i] = p[1]
        }
        val a = Schlagauswertung(kamera, doppel, standorte(zurueck)) { t, seite -> spielerY(t, seite, zurueck) }
        var gehoert = knalle
        val ereignisse = a.werteAus(gerade, fps, Verknuepfung.abschnitte(gerade, fps, schnitte), schnitte, vermutet) { stellen -> (hoere(stellen)?.gerundet() ?: knalle).also { gehoert = it } }
        val spieler = HashMap<Int, Map<Seite, Kasten>>()
        fun kasten(i: Int, seite: Seite) = spieler.getOrPut(i) { spieler(i) }[seite]
        val gemerkt = HashMap<Pair<Int, Seite>, Kasten?>()
        fun schlaegt(i: Int, seite: Seite) = gemerkt.getOrPut(i to seite) { schlaeger(i, seite) }
        for (e in ereignisse) if (!e.aufsprung && !e.aufschlag) e.rechts = Schlagart.ballRechts(Schlagart.abstand(roh, { schlaegt(it, e.seite) }, e.t, fps), e.seite)
        fun uhr(i: Int) = String.format(Locale.GERMANY, "%d:%04.1f", (i / fps).toInt() / 60, i / fps % 60)
        val hinweise = rucke.map { (i, px) -> "Kamera bewegt bei ${uhr(i)} (${rundeGanz(px)} Pixel), ausgeglichen" } +
            daneben.map { "Von ${uhr(it.first)} bis ${uhr(it.last)} passen die Linien nicht zum Platz (Kamera versetzt?): nicht ausgewertet" }
        val punkte = Aufschlagsuche.punkte(a.aufschlaege, ereignisse.filter { !it.aufsprung && !it.aufschlag }.map { it.t to it.seite }, schnitte.map { it / fps })
        val vorschlaege = Gewinnersuche(kamera, doppel) { t, seite -> spielerNah(t, seite, gerade, zurueck) }
            .finde(gerade, fps, ereignisse, punkte, schnitte.map { it / fps }) { i -> if (daneben.any { i in it }) emptyList() else netz[i].map { entzerrt(i, it[0], it[1]) } }
        fun imPunkt(e: Ereignis) = !e.aufsprung && !e.aufschlag && vorschlaege.any { e.t > it.aufschlaege.last() && e.t < it.ende.t + 0.05 }
        // Zwischen den Punkten spielen sie sich die Bälle am Netz zu, das sind keine Volleys
        for ((k, e) in ereignisse.withIndex()) if (imPunkt(e)) {
            val vor = (k - 1 downTo 0).firstOrNull { !ereignisse[it].aufsprung } ?: continue
            val flug = if (ereignisse[vor].aufschlag || ereignisse[vor].seite == e.seite) null else e.t - ereignisse[vor].t
            val aufsprung = (vor + 1 until k).any { ereignisse[it].seite == e.seite }
            // Ist der Spieler nicht zu sehen, hilft der Treffpunkt aus der Flugbahn
            val netzabstand = Schlagart.netzabstand({ i -> kasten(i, e.seite)?.let { fuesse(i, it, zurueck) } }, n, e.t, fps) ?: Math.abs(e.ort[1]).takeIf { it > 0 }
            e.volley = Schlagart.volley(aufsprung || flug != null && netzabstand != null && Schlagart.unterDenFuessen(hoehen(gerade, e, flug, netzabstand), flug, e.seite), flug, netzabstand)
        }
        val schlaege = ereignisse.filter(::imPunkt)
        fun zu(l: List<Haltung>, e: Ereignis) = l.filter { it.seite == e.seite && Math.abs(it.t - e.t) < DERSELBE_S }.minByOrNull { Math.abs(it.t - e.t) }
        // Vorn ist der Spieler so groß, dass ihn die Bewegung verrät; hinten hilft oft nur, die ganze Platzbreite abzusuchen
        fun streifen(e: Ereignis) = if (e.seite == Seite.VORN) null else Koerper.streifen(kamera) { p ->
            val q = lagen?.getOrNull(rundeGanz(e.t * fps))?.let { Drehung.punkt(p[0], p[1], Drehung.matrix(it), kamera.f, w, h) } ?: p
            linse.verzerre(q[0], q[1])
        }
        val neu = schlaege.filter { zu(haltungen, it)?.offen != false }.mapNotNull { e ->
            Koerper.blick(e.t, e.seite, fps, n, Koerper.amBall(kamera, roh, e.t, fps, e.seite, e.ort[1]) { entzerrt(it, roh.u[it], roh.v[it]) }, streifen(e)) { schlaegt(it, e.seite) }
        }
        val gesehen = if (neu.isEmpty()) emptyList() else sieh(neu).filter { it.drehung != null }
        val aus = if (gehoert === knalle && gesehen.isEmpty()) this else mit(gehoert, ergaenzt(gesehen))
        for (e in schlaege) e.haltung = zu(aus.haltungen, e)
        return Auswerter.Ergebnis(roh, ereignisse, hinweise + a.protokoll, schnitte, lagen, punkte, vorschlaege, aus)
    }

    /** Was neu angesehen ist, ersetzt die Hände einer alten Auswertung und ihr „niemand zu erkennen“. */
    private fun ergaenzt(neu: List<Haltung>) =
        haltungen.filter { h -> !h.offen || neu.none { it.seite == h.seite && Math.abs(it.t - h.t) < DERSELBE_S } } + neu

    /** Zeit zum Schlag e [s] und Höhe des Balls über den Füßen des Spielers in Körperhöhen, seit dem Schlag des Gegners. */
    private fun hoehen(ball: Spur, e: Ereignis, flug: Double, netzabstand: Double): List<Pair<Double, Double>> {
        val y = if (e.seite == Seite.HINTEN) netzabstand else -netzabstand
        val fuss = kamera.projiziere(0.0, y, 0.0)[1]; val hoch = fuss - kamera.projiziere(0.0, y, 1.8)[1]
        return (max(0, rundeGanz((e.t - flug) * fps))..min(ball.groesse - 1, rundeGanz(e.t * fps))).filter { ball.da(it) }.map { it / fps - e.t to (fuss - ball.v[it]) / hoch }
    }

    /** Abstand der Füße vom Netz [m] in Bild i. */
    private fun fuesse(i: Int, k: Kasten, zurueck: List<DoubleArray>?): Double {
        val p = linse.entzerre(k.x + k.b / 2, k.y + k.h).let { p -> if (zurueck == null) p else Drehung.punkt(p[0], p[1], zurueck[i], kamera.f, w, h) }
        return Math.abs(kamera.aufHoehe(p[0], p[1], 0.0)[1])
    }

    /** Längsposition des Spielers aus dem Fußpunkt seines Kastens, Median über 0,4 s. */
    private fun spielerY(t: Double, seite: Seite, zurueck: List<DoubleArray>?): Double? {
        val y = ArrayList<Double>()
        for (i in max(0, rundeGanz((t - 0.2) * fps))..min(bewegt.size - 1, rundeGanz((t + 0.2) * fps))) for (k in bewegt[i].spieler) {
            var p = linse.entzerre(k.x + k.b / 2, k.y + k.h)
            if (zurueck != null) p = Drehung.punkt(p[0], p[1], zurueck[i], kamera.f, w, h)
            val o = kamera.aufHoehe(p[0], p[1], 0.0)
            if ((o[1] > 0) == (seite == Seite.HINTEN) && Math.abs(o[0]) < 9 && Math.abs(o[1]) > 3 && Math.abs(o[1]) < 19) y += o[1]
        }
        return if (y.isEmpty()) null else median(y.toDoubleArray())
    }

    /** Wo stand der Spieler einer Seite quer? Median über alle Bilder dazwischen, in denen er ganz zu sehen ist (für [Aufschlagsuche.nachSchnitten]). */
    private fun standorte(zurueck: List<DoubleArray>?): Standort {
        val gemerkt = HashMap<Int, DoubleArray>()
        fun quer(i: Int) = gemerkt.getOrPut(i) {
            val aus = DoubleArray(2) { Double.NaN }; val hoch = DoubleArray(2)
            for (k in bewegt[i].spieler) {
                fun ecke(u: Double, v: Double) = linse.entzerre(u, v).let { p -> if (zurueck == null) p else Drehung.punkt(p[0], p[1], zurueck[i], kamera.f, w, h) }
                val a = ecke(k.x, k.y); val b = ecke(k.x + k.b, k.y + k.h)
                val o = kamera.aufHoehe((a[0] + b[0]) / 2, b[1], 0.0)
                if (Math.abs(o[0]) > 9 || Math.abs(o[1]) <= HINTER || Math.abs(o[1]) >= 19) continue
                if (!Kleidung.ganzerMensch(k, b[1] - kamera.projiziere(o[0], o[1], 1.8)[1])) continue
                val s = if (o[1] > 0) 1 else 0
                if (k.h > hoch[s]) { hoch[s] = k.h; aus[s] = o[0] }
            }
            aus
        }
        return { von, bis, seite ->
            val x = (max(0, rundeGanz(von * fps))..min(bewegt.size - 1, rundeGanz(bis * fps))).map { quer(it)[if (seite == Seite.HINTEN) 1 else 0] }.filter { !it.isNaN() }
            if (x.size >= max(3.0, STAND_S * fps)) median(x.toDoubleArray()) else null
        }
    }

    /** Kleinster Abstand Ball - Spieler in Körperhöhen und |y| seiner Füße um die Zeit t (siehe player_reach in pipeline.py). */
    private fun spielerNah(t: Double, seite: Seite, ball: Spur, zurueck: List<DoubleArray>?): Pair<Double?, Double?> {
        val weg = ArrayList<Double>(); val y = ArrayList<Double>()
        for (i in max(0, ((t - 0.2) * fps).toInt()) until min(bewegt.size, ((t + 0.2) * fps).toInt() + 2)) for (k in bewegt[i].spieler) {
            fun ecke(u: Double, v: Double) = linse.entzerre(u, v).let { p -> if (zurueck == null) p else Drehung.punkt(p[0], p[1], zurueck[i], kamera.f, w, h) }
            val a = ecke(k.x, k.y); val b = ecke(k.x + k.b, k.y + k.h)
            val fuss = kamera.aufHoehe((a[0] + b[0]) / 2, b[1], 0.0)
            if (Math.abs(fuss[0]) >= 9 || Math.abs(fuss[1]) >= 19 || (fuss[1] > 0) != (seite == Seite.HINTEN)) continue
            if (Math.abs(fuss[1]) > 3) y += Math.abs(fuss[1])
            if (i < max(0, ((t - 0.13) * fps).toInt()) || i >= ((t + 0.13) * fps).toInt() + 2 || !ball.da(i)) continue
            weg += hypot2(maxOf(a[0] - ball.u[i], 0.0, ball.u[i] - b[0]), maxOf(a[1] - ball.v[i], 0.0, ball.v[i] - b[1])) / (b[1] - a[1])
        }
        return weg.minOrNull() to (if (y.isEmpty()) null else median(y.toDoubleArray()))
    }

    /** Beide Spieler in Bild i, soweit sie ganz zu sehen sind. */
    fun spieler(i: Int): Map<Seite, Kasten> {
        val zurueck = lagen?.let { Drehung.matrix(Drehung.minus(it[i])) }
        fun gerade(u: Double, v: Double) = linse.entzerre(u, v).let { p -> if (zurueck == null) p else Drehung.punkt(p[0], p[1], zurueck, kamera.f, w, h) }
        val aus = HashMap<Seite, Kasten>()
        for (k in bewegt[i].spieler) {
            val a = gerade(k.x, k.y); val b = gerade(k.x + k.b, k.y + k.h)
            val o = kamera.aufHoehe((a[0] + b[0]) / 2, b[1], 0.0)
            if (Math.abs(o[0]) > 9 || Math.abs(o[1]) <= 3 || Math.abs(o[1]) >= 19) continue
            if (!Kleidung.ganzerMensch(k, b[1] - kamera.projiziere(o[0], o[1], 1.8)[1])) continue
            val seite = if (o[1] > 0) Seite.HINTEN else Seite.VORN
            if (k.h > (aus[seite]?.h ?: 0.0)) aus[seite] = k
        }
        return aus
    }

    /**
     * Der Spieler, der in Bild i schlägt. Vorn genügt er auch mit weitem Ausfallschritt, oder wenn unten die Beine fehlen: Für die
     * Körperseite des Balls und die Haltung reicht das, für seinen Standort nicht. Der Kasten geht dann bis zu den Füßen.
     */
    fun schlaeger(i: Int, seite: Seite): Kasten? {
        spieler(i)[seite]?.let { return it }
        if (seite == Seite.HINTEN) return null
        val zurueck = lagen?.let { Drehung.matrix(Drehung.minus(it[i])) }
        return bewegt[i].spieler.mapNotNull { k ->
            // Wo stünde jemand mit 1,80 m, dessen Kopf hier ist, und wie groß wäre er im Bild?
            val kopf = linse.entzerre(k.x + k.b / 2, k.y).let { p -> if (zurueck == null) p else Drehung.punkt(p[0], p[1], zurueck, kamera.f, w, h) }
            val o = kamera.vorne(kopf[0], kopf[1], 1.8)?.takeIf { Math.abs(it[0]) <= 9 && it[1] > -19 && it[1] < -3 } ?: return@mapNotNull null
            val soll = kamera.projiziere(o[0], o[1], 0.0)[1] - kopf[1]
            val unten = k.y + k.h > (1 - AM_RAND) * h
            val hoch = if (unten) max(k.h, soll) else k.h
            val gut = if (unten) k.h > MIN_SICHTBAR * h else k.h > 0.6 * soll && k.h < 1.45 * soll
            if (gut && k.b < 1.1 * hoch) k.b * k.h to Kasten(k.x, k.y, k.b, hoch) else null
        }.maxByOrNull { it.first }?.second
    }

    /**
     * In welchen Bildern um einen Aufschlag zur Zeit t sind die Spieler gut zu sehen? Je Seite höchstens [ANSICHTEN], gleichmäßig
     * verteilt und nie über einen Schnitt hinweg: Davor steht vielleicht noch der andere dort.
     */
    fun ansichten(t: Double): Map<Seite, List<Pair<Int, Kasten>>> {
        val auf = rundeGanz(t * fps)
        val von = maxOf(0, ((t - 0.9) * fps).toInt(), schnitte.filter { it <= auf }.maxOrNull() ?: 0)
        val bis = minOf(bewegt.size - 1, ((t + 1.2) * fps).toInt(), (schnitte.filter { it > auf }.minOrNull() ?: bewegt.size) - 1)
        val alle = (von..bis).map { it to spieler(it) }
        return Seite.entries.associateWith { s ->
            val da = alle.mapNotNull { (i, k) -> k[s]?.let { i to it } }
            if (da.size <= ANSICHTEN) da else List(ANSICHTEN) { da[it * (da.size - 1) / (ANSICHTEN - 1)] }
        }
    }

    /** Kopfzeilen "Name Werte", nach der Zeile "bilder" je Bild: Netz;bewegte Bälle;am Spieler;Spieler x,y,b,h;Kameradrehung. */
    fun text(): String = buildString { schreibe(this) }

    /** Wie [text], aber gleich in eine Datei: Bei einem ganzen Match sind es über 30 MB. */
    fun schreibe(aus: Appendable) = with(aus) {
        fun zahlen(d: DoubleArray) = d.joinToString(" ")
        append(KENNUNG).append('\n')
        append("video $fps $w $h ${if (doppel) 1 else 0}\n")
        append("kamera ${kamera.f} ${zahlen(kamera.r)} ${zahlen(kamera.t)}\n")
        append("linse ${linse.k1} ${linse.k2}\n")
        append("schnitte ${schnitte.joinToString(" ")}\n")
        append("vermutet ${vermutet.joinToString(" ")}\n")
        append("rucke ${rucke.joinToString(" ") { (i, px) -> "$i,$px" }}\n")
        append("daneben ${daneben.joinToString(" ") { "${it.first},${it.last}" }}\n")
        knalle?.let { k -> append("knalle ab${Math.round(k.ab * 10)}"); for (i in k.t.indices) append(" ${Math.round(k.t[i] * 1e4)},${Math.round(k.anstieg[i] * 10)}"); append('\n')
            k.gehoert?.let { l -> append("gehoert"); for (s in l) append(" ${Math.round(s.start * 1e4)},${Math.round(s.endInclusive * 1e4)}"); append('\n') }
        }
        /** Ein Wert mehr: auf der ganzen Platzbreite gesucht. */
        fun haltung(name: String, werte: (Haltung) -> List<Double>?) {
            val l = haltungen.mapNotNull { q -> werte(q)?.let { q to it } }
            if (l.isEmpty()) return
            append(name); for ((q, w) in l) append(" ${Math.round(q.t * 1e4)},${if (q.seite == Seite.VORN) 1 else 0},${w.joinToString(",") { if (it.isNaN()) "" else "${Math.round(it * 1e3)}" }}${if (q.ueberall) ",1" else ""}"); append('\n')
        }
        haltung("haltung") { q -> q.haende?.run { listOf(rechts, links) } } // bis 0.31
        haltung("schultern") { q -> q.drehung?.let { listOf(it) } }
        append("bilder ${netz.size}\n")
        for (i in netz.indices) {
            liste(netz[i], 1000.0); append(';')
            liste(bewegt[i].baelle, 1000.0); append(';')
            liste(bewegt[i].amSpieler, 1000.0); append(';')
            liste(bewegt[i].spieler.map { doubleArrayOf(it.x, it.y, it.b, it.h) }, 1.0); append(';')
            lagen?.let { liste(listOf(it[i]), 1e6) }
            append('\n')
        }
        Unit
    }

    /** Punkte durch Leerzeichen, Zahlen durch Komma getrennt, ganze Zahlen in 1/fein: schnell und kurz. */
    private fun Appendable.liste(l: List<DoubleArray>, fein: Double) {
        for ((k, p) in l.withIndex()) {
            if (k > 0) append(' ')
            for (j in p.indices) { if (j > 0) append(','); append(Math.round(p[j] * fein).toString()) }
        }
    }

    companion object {
        const val ANSICHTEN = 8
        private const val AM_RAND = 0.0075; private const val MIN_SICHTBAR = 0.046 // Bildhöhen; so nah am unteren Rand ist der Spieler abgeschnitten, und so viel von ihm muss zu sehen sein
        const val KENNUNG = "ballistic-messdaten 1"
        private const val HINTER = 8.0 // m vom Netz; so weit hinten warten beide auf den Aufschlag
        private const val STAND_S = 0.15 // s; so lange muss der Spieler dafür zu sehen sein
        private const val DERSELBE_S = 0.1 // so weit kann eine neue Fassung einen Schlag verschieben, ohne dass noch einmal hingesehen wird

        fun lies(zeilen: Sequence<String>): Messdaten {
            val z = zeilen.iterator()
            require(z.next() == KENNUNG) { "keine Messdaten dieser Fassung" }
            fun kopf(name: String): List<String> {
                val t = z.next().trim().split(" ")
                require(t[0] == name) { "$name fehlt" }
                return t.drop(1)
            }
            fun paare(name: String) = kopf(name).map { it.split(",") }
            val (fps, w, h, doppel) = kopf("video")
            val k = kopf("kamera").map { it.toDouble() }.toDoubleArray()
            val (k1, k2) = kopf("linse")
            val schnitte = kopf("schnitte").map { it.toInt() }
            val vermutet = kopf("vermutet").map { it.toInt() }
            val rucke = paare("rucke").map { (i, px) -> i.toInt() to px.toDouble() }
            val daneben = paare("daneben").map { (a, b) -> a.toInt()..b.toInt() }
            var t = z.next().trim().split(" ")
            val knalle = if (t[0] != "knalle") null else {
                val ab = t.getOrNull(1)?.takeIf { it.startsWith("ab") }
                val l = t.drop(if (ab == null) 1 else 2).map { it.split(",") }
                t = z.next().trim().split(" ")
                val gehoert = if (t[0] != "gehoert") null else t.drop(1).map { s -> s.split(",").let { (a, b) -> a.toLong() / 1e4..b.toLong() / 1e4 } }.also { t = z.next().trim().split(" ") }
                // 0.21.0 merkte sich nur die lauten
                Knalle(DoubleArray(l.size) { l[it][0].toLong() / 1e4 }, DoubleArray(l.size) { l[it][1].toLong() / 10.0 }, ab?.drop(2)?.toInt()?.div(10.0) ?: Schlagton.LAUT, gehoert)
            }
            fun haltung(name: String, werte: (List<Double>) -> Pair<Double?, Haende?>) = if (t[0] != name) emptyList() else t.drop(1).map { it.split(",") }.map { q ->
                val (drehung, haende) = werte(q.drop(2).map { if (it.isEmpty()) Double.NaN else it.toLong() / 1e3 })
                Haltung(q[0].toLong() / 1e4, if (q[1] == "1") Seite.VORN else Seite.HINTEN, drehung, haende, haende == null && q.size > 3)
            }.also { t = z.next().trim().split(" ") }
            val haltungen = haltung("haltung") { null to Haende(it[0], it[1]) } + haltung("schultern") { it[0] to null }
            require(t[0] == "bilder") { "bilder fehlt" }
            val n = t[1].toInt()
            fun liste(s: String, fein: Double) = if (s.isEmpty()) emptyList() else s.split(" ").map { p -> p.split(",").map { it.toLong() / fein }.toDoubleArray() }
            val netz = ArrayList<List<DoubleArray>>(n); val bewegt = ArrayList<Bewegt>(n); val lagen = ArrayList<DoubleArray>()
            repeat(n) {
                val t = z.next().split(";")
                netz += liste(t[0], 1000.0)
                bewegt += Bewegt(liste(t[1], 1000.0), liste(t[3], 1.0).map { (x, y, b, hh) -> Kasten(x, y, b, hh) }, liste(t[2], 1000.0))
                lagen += liste(t[4], 1e6)
            }
            return Messdaten(
                fps.toDouble(), w.toInt(), h.toInt(), Kamera(k[0], k.copyOfRange(1, 10), k.copyOfRange(10, 13), w.toInt(), h.toInt()),
                Linse(k1.toDouble(), k2.toDouble(), w.toInt(), h.toInt()), doppel == "1",
                netz, bewegt, schnitte, vermutet, lagen.ifEmpty { null }, rucke, daneben, knalle, haltungen,
            )
        }
    }
}
