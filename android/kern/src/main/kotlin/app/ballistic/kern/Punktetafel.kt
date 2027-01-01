package app.ballistic.kern

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Von Hand festgelegt: Was mit einem Punkt beginnt. davor: So endete der Satz davor, Spiele je Spieler (siehe [Punktzeile.werVorn]);
 * null: wie gezählt.
 */
data class Satzbeginn(val art: Art, val davor: List<Int>? = null) {
    enum class Art(val text: String, /** Punkte bis zum Sieg im Tiebreak */ internal val ziel: Int? = null) {
        SATZ("Neuer Satz"),
        /** Entscheidet den laufenden Satz, auch wenn es nach der Zählung nicht 6:6 steht. */ TIEBREAK("Tiebreak bis 7", 7),
        /** Ein eigener Satz */ MATCH_TIEBREAK("Match-Tiebreak bis 10", 10),
        /** Hier beginnt weder ein Satz noch ein Tiebreak, obwohl es nach der Zählung so weit wäre. Beides kommt dann erst wieder auf Ansage. */
        WEITER("Satz geht normal weiter"),
    }
}

/**
 * Garmin-Uhr. sicher: Von ihr kommt, wer gewann und ob der Punkt zählt; false: bitte ansehen, null: Das sagt der Nutzer. Ebenso wechsel und
 * zweiter. seite, haelfte: Von dort wurde nach ihrer Zählung aufgeschlagen, und das Video sah es anders. stern: Auch das Highlight kommt
 * von ihr.
 */
data class Uhrteil(val sicher: Boolean? = null, val wechsel: Boolean = false, val zweiter: Boolean = false, val seite: Seite? = null, val haelfte: Haelfte? = null, val stern: Boolean = false) {
    /** Kurzform zum Speichern */
    val text get() = listOfNotNull(sicher?.let { if (it) "1" else "0" }, if (wechsel) "w" else null, if (zweiter) "z" else null, seite?.let { if (it == Seite.VORN) "v" else "h" }, haelfte?.let { if (it == Haelfte.EINSTAND) "e" else "a" }, if (stern) "s" else null).joinToString("")

    companion object {
        fun aus(s: String) = Uhrteil(if ('1' in s) true else if ('0' in s) false else null, 'w' in s, 'z' in s, if ('v' in s) Seite.VORN else if ('h' in s) Seite.HINTEN else null,
            if ('e' in s) Haelfte.EINSTAND else if ('a' in s) Haelfte.VORTEIL else null, 's' in s)
    }
}

/**
 * Was der Nutzer zu einem Punkt sagt. t: Zeit des 1. Aufschlags; danach findet sich der Punkt auch nach einer neuen Auswertung
 * wieder. eigen: von ihm hinzugefügt, weil der Aufschlag nicht erkannt wurde. wechsel: Haben die Spieler vor diesem Punkt die
 * Seiten gewechselt? zweiter: Lief der Punkt mit dem 2. Aufschlag? null: wie erkannt. favorit: als Highlight markiert. winner:
 * Endete der Punkt mit einem unerreichbaren Ball des Gewinners und nicht mit einem Fehler des anderen? null: wie erkannt. aVorn:
 * Auf einem Bild von diesem Punkt hat er gezeigt, ob der erste der beiden Namen vorn steht. beginn: Mit diesem Punkt beginnt ein
 * Satz oder ein Tiebreak; null: wie gezählt. gesehen: Stand der erste der beiden Namen vorn, als der Nutzer einen Gewinner antippte?
 * Dabei bleibt es, auch wenn sich der Spielstand nun anders liest (siehe [Punktetafel.ohneTausch]). uhr: was davon nicht
 * der Nutzer sagt, sondern seine Garmin-Uhr.
 */
data class Angabe(
    val t: Double, val seite: Seite, val haelfte: Haelfte, val gewinner: Seite? = null, val zaehlt: Boolean = true, val eigen: Boolean = false,
    val wechsel: Boolean? = null, val zweiter: Boolean? = null, val favorit: Boolean = false,
    val winner: Boolean? = null, val aVorn: Boolean? = null, val beginn: Satzbeginn? = null, val gesehen: Boolean? = null, val uhr: Uhrteil? = null,
) {
    /** Steht der erste der beiden Namen vorn? Das Bild geht vor. */
    val vornIstA get() = aVorn ?: gesehen

    /** Was er über den Punkt sagt, setzt voraus, dass es einer war. Ein Highlight oder ein Bild geht auch ohne. */
    val istPunkt get() = gewinner != null || eigen || wechsel != null || zweiter != null || winner != null || beginn != null

    /** Sagt sie überhaupt etwas? */
    val leer get() = gewinner == null && zaehlt && !eigen && wechsel == null && zweiter == null && !favorit && winner == null && aVorn == null && beginn == null && gesehen == null
}

/**
 * Wie es beim ersten Punkt des Videos steht, je Spieler: zuerst der erste der beiden Namen (siehe [Angabe.aVorn]). Hat der Nutzer
 * noch niemanden zugeordnet, ist das der, der beim ersten Punkt vorn steht.
 * punkte: gewonnene Punkte in diesem Spiel, 4 heißt Vorteil; null: unbekannt. spiele: gewonnene Spiele davor; bei 6:6 kommt ein
 * Tiebreak. vorsprung: Mit so vielen Punkten beginnt jedes Spiel, nur im Tiebreak nicht. angegeben: vom Nutzer. Passt der Stand
 * dann nicht zum ersten Aufschlag, fehlt ein Punkt davor; sonst gälte er als unbekannt.
 */
data class Anfangsstand(val punkte: List<Int>? = listOf(0, 0), val spiele: List<Int> = listOf(0, 0), val vorsprung: List<Int>? = null, val angegeben: Boolean = false) {
    /** Dasselbe, wenn die beiden in der anderen Reihenfolge dastehen. */
    val umgekehrt get() = copy(punkte = punkte?.reversed(), spiele = spiele.reversed(), vorsprung = vorsprung?.reversed())
}

/** Womit ein Punkt endete. Ob ein Fehler erzwungen war, ist nicht zu erkennen. */
enum class Abschluss(val text: String) { WINNER("Winner"), FEHLER("Fehler"), ASS("Ass"), DOPPELFEHLER("Doppelfehler") }

/** Eine Zeile der Punkteliste: Vorschlag, Angabe des Nutzers und der Spielstand aus allen Punkten zusammen. */
class Punktzeile(
    val punkt: Punktvorschlag, val angabe: Angabe?, /** null: zählt nicht */ val gewertet: Gewertet?,
    /** So wahrscheinlich ist der Aufschlag ein Fehlalarm der Erkennung. */ val fehlalarm: Double = 0.0,
    /** So viele Punkte fehlen wohl direkt davor. */ val fehltDavor: Int = 0,
    /** Welcher der beiden Spieler vorn steht: 0 ist der, der beim ersten Punkt vorn war. */ val werVorn: Int = 0,
    /** Vor diesem Punkt wurden die Seiten gewechselt. */ val wechsel: Boolean = false,
    /** Das beginnt hier von Hand; sagt es der Nutzer zu einem Punkt, der nicht zählt, gilt es für den nächsten. */ val beginn: Satzbeginn? = null,
) {
    val bestaetigt get() = angabe?.gewinner != null
    val eigen get() = angabe?.eigen == true

    /** Nicht der Nutzer, sondern der Spielstand sagt, dass das kein Punkt war. Gibt der Nutzer einen Gewinner an, zählt er doch. */
    val verworfen get() = gewertet == null && angabe?.zaehlt != false

    /** Lief der Punkt mit dem 2. Aufschlag? null: unbekannt, weil der Nutzer ihn ohne die Fehlversuche davor hinzugefügt hat. */
    val zweiter: Boolean? get() = angabe?.zweiter ?: if (eigen && punkt.offen) null else punkt.aufschlaege.size > 1

    val favorit get() = angabe?.favorit == true

    /** War der i-te erkannte Aufschlag ein zweiter? null: unbekannt. Nach mehr als zwei gab es eine Wiederholung: Welcher war dann der erste? */
    fun zweiterVersuch(i: Int): Boolean? {
        val n = punkt.aufschlaege.size
        return if (i == n - 1 && (n < 3 || angabe?.zweiter != null)) zweiter else if (i == 0) false else null
    }

    /** So endete der Punkt, passend zu dem, der ihn gewonnen hat. */
    val ausgang: Ausgang get() = punkt.ende.falls(gewertet?.gewinner ?: punkt.ende.gewinner)

    /** Mit dem Aufschlag zu Ende, und der 2. war es: Dann passt auch der Gewinner dazu. */
    val doppelfehler: Boolean get() = gewertet != null && ausgang.schlaege == 1 && passt && !gewertet.aufschlaeger && zweiter == true && angabe?.winner != true

    /**
     * null: unklar. Kommt ein Ball nicht zurück, war er ein Winner, oder der letzte Schlag des anderen wurde übersehen. Vorn passiert
     * das kaum, dort sind Spieler und Ball groß. Hinten fehlte an zwei echten Videos jeder vierte Fehler am Ende, und keiner der
     * vermuteten Winner von vorn war einer. Die bleiben deshalb offen, bis der Nutzer sie angibt. Ebenso Asse: In einem ganzen Match
     * wurden vier vermutet, und jedes Mal war es ein Fehler beim Return.
     */
    val abschluss: Abschluss? get() {
        val g = gewertet ?: return null
        val w = angabe?.winner
        return when {
            doppelfehler -> Abschluss.DOPPELFEHLER
            schlaege == 1 -> Abschluss.ASS
            ausgang.schlaege == 1 && w == null -> null
            w != null -> if (w) Abschluss.WINNER else Abschluss.FEHLER
            else -> ausgang.winner?.let { if (it <= 0.5) Abschluss.FEHLER else if (g.gewinner == Seite.HINTEN) Abschluss.WINNER else null }
        }
    }

    /**
     * Schläge des Ballwechsels mit Aufschlag und letztem Schlag, ungefähr; 0 beim Doppelfehler, 1 beim bestätigten Ass, null: unbekannt. Ein
     * einzelner Aufschlag im Aus wäre kein Punkt, sondern es käme ein zweiter: Dann wurde der Rest übersehen.
     */
    val schlaege: Int? get() = when {
        gewertet == null -> null
        doppelfehler -> 0
        ausgang.schlaege == 1 && !(passt && gewertet.aufschlaeger) -> null
        ausgang.schlaege == 1 && angabe?.winner != true -> 2 // der Return war der Fehler
        else -> ausgang.schlaege.takeIf { it > 0 }
    }
    private val passt get() = punkt.ende.gewinner == gewertet!!.gewinner

    /** Spieler 0 oder 1, der bei diesem Punkt auf dieser Seite steht. */
    fun spieler(s: Seite) = if (s == Seite.VORN) werVorn else 1 - werVorn

    /**
     * Über alle möglichen Spielstände deutlich der wahrscheinlichste Gewinner, oder der Nutzer hat es gesagt. Muss der Spielstand
     * irgendeinen Punkt eines Spiels umdrehen, werden damit alle unsicher, die es gewesen sein können.
     */
    val sicher get() = if (angabe?.uhr?.sicher == false) false else when {
        gewertet == null -> !verworfen || fehlalarm >= SICHER
        else -> bestaetigt || (1 - fehlalarm) * gewertet.wahrscheinlich >= SICHER
    }

    /** Stand nach dem Punkt, Aufschläger zuerst. */
    val stand get() = stand(::wer)

    /** Mit anderen Bezeichnungen als vorn und hinten, etwa Namen. */
    fun stand(wer: (Seite) -> String) = when {
        gewertet == null -> if (verworfen) "wohl kein Punkt" else "zählt nicht"
        !gewertet.bekannt -> "?"
        gewertet.nachher.vorbei -> "Spiel"
        else -> text(gewertet.nachher, gewertet.seite, wer)
    }

    companion object {
        internal val ZAHL = listOf("0", "15", "30", "40")
        private const val SICHER = 0.9 - 1e-9

        fun text(s: Stand, auf: Seite, wer: (Seite) -> String = ::wer) = when {
            s.tiebreak -> "TB ${s.auf}:${s.rueck}"
            s.auf == 4 -> "Vorteil ${wer(auf)}"
            s.rueck == 4 -> "Vorteil ${wer(auf.andere)}"
            else -> "${ZAHL[s.auf]}:${ZAHL[s.rueck]}"
        }

        fun wer(s: Seite) = if (s == Seite.VORN) "vorn" else "hinten"
    }
}

/** Spielstand nach Spielern statt nach Seiten, wie auf einer Anzeigetafel. Spieler 0 stand beim ersten Punkt vorn. */
class Tafelstand(
    val ab: Double, // gilt von dieser Zeit [s] an
    val zeile: Int, // in der Punkteliste
    val danach: Boolean, // Stand nach diesem Punkt, sonst davor
    val vorn: Int, // dieser Spieler steht vorn
    val aufschlag: Int, // dieser schlägt auf
    val saetze: List<List<Int>>, // beendete Sätze
    val spiele: List<Int>,
    val punkte: List<String>?, // null: unbekannt; leer: Das Spiel ist aus, das nächste beginnt mit einem Vorsprung
    val matchTiebreak: Boolean = false,
    val aufAnsage: Boolean = false, // der Satz endet erst, wo der Nutzer es sagt
)

object Punktetafel {
    private const val TAUSCH = 6 // so oft höchstens nachsehen, ob noch jemand woanders steht; an echten Matches genügte zweimal
    private const val DERSELBE = 1.5 // s; so weit kann ein Aufschlag nach einer neuen Auswertung verschoben sein

    private const val GLEICH_DANEBEN = 4.0 // s; so kurz nach einem Aufschlag beginnt kein anderer Punkt

    private fun gehoert(a: Angabe, p: Punktvorschlag) = p.hatAufschlag(a.t, a.seite)

    /** Gehört ein Aufschlag zur Zeit t schon zu diesem Punkt? */
    fun Punktvorschlag.hatAufschlag(t: Double, von: Seite) = von == seite && aufschlaege.any { abs(it - t) < DERSELBE }

    /**
     * Angaben zu Punkten, deren Aufschlag eine neue Auswertung nicht mehr erkennt. Ist vom selben Punkt noch der andere Versuch da,
     * gehören sie dorthin, sonst bleibt der Punkt als hinzugefügter stehen. Ohne das fehlte er, und der Spielstand stimmte nicht mehr.
     * Beginnt gleich daneben ein Punkt, zu dem der Nutzer noch nichts gesagt hat, ist es derselbe: Galt vorher der Rückschläger als
     * Aufschläger, oder trug der Nutzer den Punkt ungefähr nach, stünde er sonst doppelt da.
     */
    fun rette(angaben: List<Angabe>, vorschlaege: List<Punktvorschlag>): List<Angabe> {
        if (vorschlaege.isEmpty()) return angaben
        val frei = vorschlaege.filterTo(ArrayList()) { p -> angaben.none { gehoert(it, p) } }
        fun abstand(a: Angabe, p: Punktvorschlag) = p.aufschlaege.minOf { abs(it - a.t) }
        val lose = angaben.indices.filter { i -> angaben[i].zaehlt && vorschlaege.none { gehoert(angaben[i], it) } }
        val daneben = HashMap<Int, Punktvorschlag>()
        lose.flatMap { i -> frei.map { p -> Triple(i, p, abstand(angaben[i], p)) } }
            .filter { (i, p, d) -> d < GLEICH_DANEBEN && (!angaben[i].eigen || p.seite == angaben[i].seite) }
            .sortedBy { it.third }.forEach { (i, p, _) -> if (i !in daneben && p in frei) { daneben[i] = p; frei -= p } }
        return angaben.mapIndexed { i, a ->
            daneben[i]?.let { p -> return@mapIndexed a.copy(t = p.t, seite = p.seite, haelfte = p.haelfte) }
            if (i !in lose || a.eigen || !(a.istPunkt || a.favorit)) return@mapIndexed a
            val p = frei.filter { it.seite == a.seite && it.haelfte == a.haelfte && abstand(a, it) < Aufschlagsuche.NAECHSTER }.minByOrNull { abstand(a, it) }
            if (p == null) a.copy(eigen = true) else { frei -= p; a.copy(t = p.t) }
        }
    }

    @Volatile private var gemerkt = emptyList<Pair<List<List<Any?>>, Kleidung.Seiten>>()

    /** Dauert bei einem ganzen Match länger als alles andere, ändert sich aber nicht, wenn der Nutzer nur einen Gewinner angibt. */
    private fun kleidung(hinten: List<DoubleArray?>, vorn: List<DoubleArray?>, beginnt: List<Boolean>, bilder: List<Boolean?>): Kleidung.Seiten {
        val frage = listOf(hinten, vorn, beginnt, bilder)
        return gemerkt.firstOrNull { it.first == frage }?.second ?: Kleidung.seiten(hinten, vorn, beginnt, bilder).also { gemerkt = (listOf(frage to it) + gemerkt).take(4) }
    }

    /**
     * Die Kleidung ordnet alle Punkte so ein, wie der Nutzer sie auf Bildern gezeigt und beim Antippen gesehen hat. Gesehenes erfährt sie
     * nur, wo sie es anders sieht: Sonst ändert eine Angabe zum Gewinner nichts an ihr, und sie ist nicht neu zu rechnen. Von einem Punkt
     * zu wissen, ordnet vielleicht die daneben anders ein, deshalb mehrmals.
     */
    private fun kleidung(bilder: List<Boolean?>, gesehen: List<Boolean?>, rechne: (List<Boolean?>) -> Kleidung.Seiten): Kleidung.Seiten {
        var gezeigt = bilder
        repeat(3) {
            val k = rechne(gezeigt)
            val bezug = bilder.indices.firstOrNull { bilder[it] != null && k.vorn[it] != null }?.let { (k.vorn[it] == 0) == bilder[it] }
            val fehlt = gesehen.indices.filter { i -> gesehen[i] != null && gezeigt[i] == null && (bezug == null || k.vorn[i] == null || ((k.vorn[i] == 0) == bezug) != gesehen[i]) }
            if (fehlt.isEmpty()) return k
            gezeigt = gezeigt.mapIndexed { i, b -> if (i in fehlt) gesehen[i] else b }
        }
        return rechne(bilder.mapIndexed { i, b -> b ?: gesehen[i] })
    }

    /** Welcher Spieler (siehe [Punktzeile.werVorn]) ist auf den meisten dieser Bilder der erste der beiden Namen? Sie zeigen je Punkt, ob er vorn steht. */
    fun werIstA(bilder: List<Pair<Punktzeile, Boolean>>): Int? =
        if (bilder.isEmpty()) null else if (bilder.count { (z, aVorn) -> (z.werVorn == 0) == aVorn } * 2 >= bilder.size) 0 else 1

    /** Steht der erste der beiden Namen vorn, je Zeile? null: noch nicht zugeordnet. */
    fun aVorn(zeilen: List<Punktzeile>): List<Boolean>? = werIstA(zeilen.mapNotNull { z -> z.angabe?.aVorn?.let { z to it } })?.let { a -> zeilen.map { it.werVorn == a } }

    /**
     * neu: Angaben, nachdem der Nutzer etwas zum Gewinner eines Punkts gesagt hat; zeilen: wie die Liste davor aussah. Liest sich der
     * Spielstand damit anders, etwa als Ende eines Spiels, folgte daraus oft ein Seitenwechsel, und die Namen sprangen hin und her. Dazu
     * hat er aber nichts gesagt: Jeder bleibt, wo er stand. An drei Matches mit bekanntem Ergebnis war der Spielstand danach nie schlechter.
     */
    fun ohneTausch(vorschlaege: List<Punktvorschlag>, zeilen: List<Punktzeile>, neu: List<Angabe>, anfang: Anfangsstand = Anfangsstand()): List<Angabe> {
        val vorher = aVorn(zeilen) ?: return neu
        var angaben = neu
        repeat(TAUSCH) {
            val z = zeilen(vorschlaege, angaben, anfang)
            val jetzt = aVorn(z)
            if (jetzt == null || jetzt.size != vorher.size) return angaben // selbst hinzugefügte Punkte
            val gekippt = z.indices.filter { jetzt[it] != vorher[it] && z[it].angabe?.gesehen != vorher[it] }
            if (gekippt.isEmpty()) return angaben
            val alt = gekippt.mapNotNull { z[it].angabe }
            angaben = angaben.filter { a -> alt.none { it === a } } + gekippt.map { i -> (z[i].angabe ?: z[i].punkt.run { Angabe(t, seite, haelfte) }).copy(gesehen = vorher[i]) }
        }
        return angaben
    }

    /**
     * Der Nutzer ordnet Bilder neu zu. Waren die Namen bis dahin vertauscht, hat er sie auch beim Antippen der Gewinner falsch gesehen
     * ([Angabe.gesehen]). Es entscheidet das nächste neue Bild, zu dem kein Seitenwechsel dazwischen liegt; ohne ein solches, ob die
     * meisten neuen Bilder den Namen widersprechen. aVorn: Stand nach der bisherigen Zuordnung der erste Name vorn, je Zeile. bilder: je
     * Nummer der Zeile, was das neue Bild zeigt. Heraus kommt je Zeile, was dort jetzt als gesehen gilt.
     */
    fun gesehenNach(zeilen: List<Punktzeile>, aVorn: List<Boolean>, bilder: Map<Int, Boolean>): Map<Int, Boolean> {
        val anders = bilder.filter { (i, b) -> aVorn[i] != b }.keys
        fun ohneWechsel(i: Int, j: Int) = (min(i, j)..max(i, j)).all { zeilen[it].werVorn == zeilen[i].werVorn }
        return zeilen.indices.filter { zeilen[it].angabe?.gesehen != null }.associateWith { i ->
            val nah = bilder.keys.filter { ohneWechsel(i, it) }.minByOrNull { abs(it - i) }
            zeilen[i].angabe!!.gesehen!! xor if (nah != null) nah in anders else anders.size * 2 > bilder.size
        }
    }

    /** Was der Nutzer als [Satzbeginn] angibt, geht vor. */
    fun zeilen(vorschlaege: List<Punktvorschlag>, angaben: List<Angabe>, anfang: Anfangsstand = Anfangsstand()): List<Punktzeile> {
        val punkte = vorschlaege.toMutableList()
        // Ein eigener Punkt zwischen zwei Aufschlägen trennt sie: Der spätere gehört dann zum übernächsten Punkt
        for (a in angaben.filter { it.eigen && vorschlaege.none { p -> gehoert(it, p) } }) {
            val i = punkte.indexOfFirst { it.t < a.t && it.aufschlaege.last() > a.t }
            if (i >= 0) {
                val p = punkte[i]
                val (vor, nach) = p.aufschlaege.partition { it < a.t }
                punkte[i] = Punktvorschlag(vor, p.seite, p.haelfte, offen(vor.last()))
                punkte.add(i + 1, Punktvorschlag(nach, p.seite, p.haelfte, p.ende, p.hemdHinten, p.hemdVorn))
            }
            punkte += Punktvorschlag(listOf(a.t), a.seite, a.haelfte, offen(a.t))
            punkte.sortBy { it.t }
        }
        val sagt = arrayOfNulls<Angabe>(punkte.size)
        // Hinzugefügte zuerst: Wird ihr Aufschlag später doch erkannt, gilt, was der Nutzer zu dem erkannten sagt
        for (a in angaben.sortedBy { !it.eigen }) {
            val i = punkte.indices.filter { gehoert(a, punkte[it]) }.minByOrNull { q -> punkte[q].aufschlaege.minOf { abs(it - a.t) } } ?: continue
            sagt[i] = a
        }
        // Wo die Uhr mitzählte, weiß sie besser, von wo aufgeschlagen wurde
        for (i in punkte.indices) sagt[i]?.uhr?.let { u -> if (u.seite != null || u.haelfte != null) punkte[i] = punkte[i].run { Punktvorschlag(aufschlaege, u.seite ?: seite, u.haelfte ?: haelfte, ende, hemdHinten, hemdVorn) } }
        val zaehlen = punkte.indices.filter { sagt[it]?.zaehlt != false }
        val beginnt = zaehlen.indices.map { k -> punkte[zaehlen[k]].haelfte == Haelfte.EINSTAND && (k == 0 || punkte[zaehlen[k]].seite == punkte[zaehlen[k - 1]].seite) }
        val bilder = zaehlen.map { sagt[it]?.aVorn }
        val kleidung = kleidung(bilder, zaehlen.map { sagt[it]?.gesehen }) { gezeigt -> kleidung(zaehlen.map { punkte[it].hemdHinten }, zaehlen.map { punkte[it].hemdVorn }, beginnt, gezeigt) }
        val gesagt = zaehlen.map { sagt[it]?.wechsel }.toMutableList()
        // Zählt der erste Punkt nach dem Seitenwechsel doch nicht, wurde vor dem nächsten gewechselt
        for (i in punkte.indices) if (i !in zaehlen && sagt[i]?.uhr?.wechsel == true && sagt[i]?.wechsel == true) zaehlen.indexOfFirst { it > i }.let { k -> if (k >= 0) gesagt[k] = gesagt[k] != true }
        val bild = zaehlen.map { sagt[it]?.vornIstA?.let { a -> if (a) 0 else 1 } }
        val beginn = arrayOfNulls<Satzbeginn>(zaehlen.size)
        for (i in punkte.indices) sagt[i]?.beginn?.let { b -> val k = zaehlen.indexOfFirst { it >= i }; if (k >= 0) beginn[k] = b }
        val stand = Zaehlung(
            zaehlen.map { punkte[it].seite to punkte[it].haelfte },
            zaehlen.map { i -> when (sagt[i]?.gewinner) { Seite.VORN -> 1.0; Seite.HINTEN -> 0.0; null -> punkte[i].ende.vorn.coerceIn(1e-3, 1 - 1e-3) } },
            kleidung.gewechselt.mapIndexed { k, w -> gesagt[k + 1] ?: w }, gesagt, kleidung.vorn,
            zaehlen.map { i -> if (sagt[i]?.istPunkt == true) 0.0 else Spielstand.verdacht(punkte[i]) }, beginn.asList(),
            anfang, bild,
        ).zaehle()
        val vorn = werVorn(stand, gesagt, kleidung.vorn, bild).vorn
        var k = -1 // zuletzt gezählter Punkt; wer nicht zählt, steht wie dabei
        return punkte.indices.map { i ->
            val zaehlt = sagt[i]?.zaehlt != false
            if (zaehlt) k++
            val g = if (zaehlt) stand[k] else null
            Punktzeile(punkte[i], sagt[i], g?.takeIf { it.zaehlt }, g?.fehlalarm ?: 0.0, g?.fehlt ?: 0, vorn.getOrElse(max(k, 0)) { 0 }, zaehlt && k > 0 && vorn[k] != vorn[k - 1], if (zaehlt) beginn[k] else null)
        }
    }

    /**
     * Zählt die Punkte und erkennt dabei Tiebreaks: Steht es 6:6, gehören die nächsten Punkte dazu, bis er gewonnen ist. Dort
     * wechselt der Aufschlag nach dem ersten und dann nach jedem zweiten Punkt; [Spielstand] hält das für lauter neue Spiele.
     * Wo der Nutzer einen Satz oder Tiebreak beginnen lässt (beginn, je Punkt), fängt die Zählung neu an.
     * auf, vorn, gewechselt, verdacht: siehe [Spielstand.passe]; gesagt, kleidung, bild: siehe [werVorn].
     */
    private class Zaehlung(
        private val auf: List<Pair<Seite, Haelfte>>, private val vorn: List<Double>, private val gewechselt: List<Boolean?>,
        private val gesagt: List<Boolean?>, private val kleidung: List<Int?>, private val verdacht: List<Double>,
        private val beginn: List<Satzbeginn?>, private val anfang: Anfangsstand, private val bild: List<Int?>,
    ) {
        private val n = auf.size
        private val fest = gesagt.drop(1).map { it != null }

        fun zaehle(): List<Gewertet> {
            val neu = beginn.indices.filter { beginn[it] != null && beginn[it]!!.art != Satzbeginn.Art.WEITER }
            var stand = emptyList<Gewertet>()
            for ((k, bis) in (listOf(0) + neu + n).distinct().zipWithNext()) {
                val ziel = beginn[k]?.art?.ziel
                stand = if (ziel != null) mitTiebreak(stand, k, bis, ziel) else stand + if (k in neu) neuerSatz(stand, k, bis) else beginne(bis)
                while (true) stand = mitTiebreak(stand, tiebreak(stand) ?: break, bis, Stand(0, 0, true).ziel)
            }
            return stand
        }

        private val zugeordnet = bild.any { it != null }
        private fun seiten(stand: List<Gewertet>) = werVorn(stand, gesagt, kleidung, bild)

        /** Vom ersten Punkt an. Beginnt es für die beiden nicht gleich, ist zu klären, wer dabei vorn steht. */
        private fun beginne(bis: Int): List<Gewertet> {
            fun ab(steht: Int?) = spiele(0, bis, 0, steht, anfang.punkte, anfang.angegeben)
            if (!zugeordnet) return ab(0)
            if (anfang.vorsprung != null || anfang.punkte == null || anfang.punkte[0] == anfang.punkte[1]) return ab(null)
            return (0..1).map { it to ab(it) }.let { l -> l.firstOrNull { (steht, s) -> seiten(s).erster == steht } ?: l[0] }.second
        }

        /**
         * Lauter gewöhnliche Spiele. spiel: Nummer des ersten. steht: Dieser Spieler steht bei Punkt k vorn; null: offen. punkte: wie es
         * dabei steht, null: unbekannt. Spieler zählen hier wie in [Anfangsstand].
         */
        private fun spiele(k: Int, bis: Int, spiel: Int, steht: Int?, punkte: List<Int>? = anfang.vorsprung ?: listOf(0, 0), angegeben: Boolean = false): List<Gewertet> {
            if (k == bis) return emptyList()
            // Ohne Vorsprung ist nur wichtig, wie es beim ersten Punkt für den Aufschläger steht. An langen Matches gemessen, weiß dann die
            // Kleidung besser als der Spielstand, wer wo steht: Eine falsch gezählte Zahl von Spielen vertauschte alle Punkte danach.
            val erster = if (anfang.vorsprung != null || steht == null) 0 else if (auf[k].first == Seite.VORN) steht else 1 - steht
            fun stand(p: List<Int>) = Stand(p[erster], p[1 - erster])
            val vorne = if (anfang.vorsprung == null) null else (k until bis).map { bild[it] ?: if (it == k) steht else null }
            return Spielstand.passe(auf.subList(k, bis), vorn.subList(k, bis), punkte?.let(::stand), gewechselt.subList(k, bis - 1), verdacht.subList(k, bis), fest.subList(k, bis - 1),
                anfang.vorsprung?.let(::stand), angegeben, vorne).map { it.abSpiel(spiel) }
        }

        /** Der Nutzer lässt hier einen Satz beginnen, oft weil sich die App verzählt hat. Wer dann wo steht, weiß nur die Kleidung. */
        private fun neuerSatz(stand: List<Gewertet>, k: Int, bis: Int): List<Gewertet> {
            val spiel = neuesSpiel(stand)
            val s = if (kleidung[k] == null) null else seiten(stand + Gewertet(auf[k].first, true, spiel, Stand(0, 0), true, 1.0))
            return spiele(k, bis, spiel, s?.let { it.vorn[k] xor it.erster })
        }

        private fun neuesSpiel(davor: List<Gewertet>) = (davor.lastOrNull { it.zaehlt }?.spiel ?: -1) + 1

        /** Bei welchem Punkt steht es 6:6, ohne dass er schon als Tiebreak zählt? */
        private fun tiebreak(stand: List<Gewertet>): Int? {
            val seiten = seiten(stand); val wer = seiten.vorn
            val zaehlen = stand.indices.filter { stand[it].zaehlt }
            val saetze = Satzzaehler(if (seiten.erster == 0) anfang.spiele else anfang.spiele.reversed(), zaehlen.firstOrNull()?.let { beginn[it] })
            for ((i, k) in zaehlen.withIndex()) {
                // Was gleich danach kommt, gehört schon dazu: Ständig andere Aufschläger sehen sonst wie Fehlalarme aus
                if (saetze.spiele == listOf(6, 6) && !saetze.aufAnsage && !stand[k].vorher.tiebreak) return if (i == 0) 0 else zaehlen[i - 1] + 1
                val naechster = zaehlen.getOrNull(i + 1)
                saetze.nach(stand[k], wer[k], naechster?.let { stand[it] }, naechster?.let { beginn[it] })
            }
            return null
        }

        /** Von Punkt k an ein Tiebreak bis ziel, danach wieder Spiele. */
        private fun mitTiebreak(stand: List<Gewertet>, k: Int, bis: Int, ziel: Int): List<Gewertet> {
            val davor = stand.subList(0, k)
            val spiel = neuesSpiel(davor)
            // Wer wo steht, hängt nur davon ab, der wievielte Punkt es ist; wie lange der Tiebreak dauert, zeigt sich erst danach
            val seiten = seiten(davor + (k until bis).map { Gewertet(auf[it].first, true, spiel, Stand(it - k, 0, true), true, 1.0) })
            val wer = seiten.vorn
            val aus = ArrayList(davor)
            val punkte = intArrayOf(0, 0)
            for (i in k until bis) {
                val seite = auf[i].first
                val a = if (seite == Seite.VORN) wer[i] else 1 - wer[i]
                val p = if (seite == Seite.VORN) vorn[i] else 1 - vorn[i]
                val falsch = verdacht[i] > 0.1 && (auf[i].second == Haelfte.EINSTAND) != (punkte.sum() % 2 == 0) // einzelner Aufschlag von der falschen Hälfte
                aus += Gewertet(seite, p >= 0.5, spiel, Stand(punkte[a], punkte[1 - a], true, ziel), true, max(p, 1 - p), !falsch, if (falsch) 0.9 else 0.0)
                if (falsch) continue
                punkte[if (p >= 0.5) a else 1 - a]++
                if (aus.last().nachher.vorbei) break
            }
            // Den nächsten Satz beginnt, wer im Tiebreak nicht als Erster aufgeschlagen hat
            val m = aus.size
            val auf = if (auf[k].first == Seite.VORN) 1 - wer[k] else wer[k]
            return aus + spiele(m, bis, spiel + 1, if (m == bis) null else auf xor seiten.erster xor (if (this.auf[m].first == Seite.VORN) 0 else 1))
        }
    }

    /** Zählt Spiele und Sätze mit, einen gezählten Punkt nach dem anderen. anfang: gewonnene Spiele vor dem ersten, beginn: was mit ihm beginnt. */
    private class Satzzaehler(anfang: List<Int>, beginn: Satzbeginn?) {
        var spiele = anfang; private set
        /** Beendete Sätze; ein Match-Tiebreak steht mit seinen Punkten da. */
        val saetze = ArrayList<List<Int>>()
        /** Satzende und Tiebreak kommen erst, wo der Nutzer es sagt. */
        var aufAnsage = false; private set
        private var leer = anfang.all { it == 0 } // noch nichts gespielt in diesem Satz

        init { beginne(beginn, false) }

        /**
         * vorn: Spieler, der bei g vorn steht. naechster, beginn: der nächste gezählte Punkt und was der Nutzer mit ihm beginnen lässt.
         * Kommt dann ein neues Spiel?
         */
        fun nach(g: Gewertet, vorn: Int, naechster: Gewertet?, beginn: Satzbeginn?): Boolean {
            val n = g.nachher
            leer = false
            // Lässt der Nutzer den Tiebreak erst später beginnen, war das bisher keiner
            val sieger = if (beginn?.art == Satzbeginn.Art.TIEBREAK && n.tiebreak && !n.vorbei) null else spielsieger(g, vorn, naechster)
            if (sieger != null) {
                val neu = mehr(spiele, sieger)
                if (n.matchTiebreak) beende(listOf(n.auf, n.rueck).let { if ((g.seite == Seite.VORN) == (vorn == 0)) it else it.reversed() })
                else if (n.tiebreak || !aufAnsage && satzende(neu)) beende(neu)
                else spiele = neu
            }
            beginne(beginn, n.matchTiebreak)
            return sieger != null || beginn != null && beginn.art != Satzbeginn.Art.WEITER
        }

        private fun beende(ergebnis: List<Int>) { saetze += ergebnis; spiele = listOf(0, 0); leer = true; aufAnsage = false }

        private fun beginne(b: Satzbeginn?, nachMatchTiebreak: Boolean) {
            when (b?.art) {
                null -> Unit
                Satzbeginn.Art.SATZ, Satzbeginn.Art.MATCH_TIEBREAK -> {
                    if (!leer) beende(spiele)
                    if (b.davor != null && saetze.isNotEmpty()) saetze[saetze.size - 1] = b.davor
                }
                // Dazu steht es immer gleich; mehr als 6:6 heißt, dass Spiele zu viel gezählt wurden
                Satzbeginn.Art.TIEBREAK -> spiele = max(spiele[0], spiele[1]).let { m -> List(2) { min(m, 6) } }
                Satzbeginn.Art.WEITER -> {
                    if (leer && saetze.isNotEmpty() && !nachMatchTiebreak) { spiele = saetze.removeAt(saetze.size - 1); leer = false; aufAnsage = true }
                    else if (spiele == listOf(6, 6)) aufAnsage = true
                }
            }
        }
    }

    /** Wechselt der Aufschlag vor dem i-ten Punkt eines Tiebreaks (ab 0)? */
    private fun andererAufschlaeger(i: Int) = i % 2 == 1

    private fun satzende(spiele: List<Int>) = max(spiele[0], spiele[1]).let { it >= 6 && abs(spiele[0] - spiele[1]) >= 2 || it == 7 }

    /** Gewinnt dieser Spieler mit dem laufenden Spiel den Satz? Endet er nur auf Ansage, gilt: mit zwei Spielen Vorsprung. */
    internal fun satzgewinn(t: Tafelstand, sieger: Int, tiebreak: Boolean): Boolean {
        val neu = mehr(t.spiele, sieger)
        return tiebreak || if (t.aufAnsage) max(neu[0], neu[1]) >= 6 && neu[sieger] - neu[1 - sieger] >= 2 else satzende(neu)
    }

    private fun mehr(spiele: List<Int>, sieger: Int) = spiele.mapIndexed { s, x -> if (s == sieger) x + 1 else x }

    /**
     * Je gezähltem Punkt, welcher Spieler vorn steht. Zuerst gilt, was der Nutzer sagt, dann die Kleidung; ist sie nicht zu
     * unterscheiden, der Spielstand: Ein neues Spiel mit Aufschlag von derselben Seite heißt Seitenwechsel. Im Tiebreak steht fest,
     * wer aufschlägt; daraus folgt ebenso, wo er steht. Folgen dort nach einem Wechsel nur noch wenige Punkte, etwa bei 7:0 oder 10:3,
     * hält die Kleidung sie für Ausreißer. Zweimal nacheinander kommt der Aufschlag aber nur um einen Wechsel herum von der anderen Seite.
     * Zählt der Spielstand schon nach Spielern ([Gewertet.vorn]), sind Kleidung und Angaben darin verrechnet.
     * bild: je Punkt, welcher Spieler nach einem Bild vorn steht; er zählt wie in [Anfangsstand].
     */
    private fun werVorn(stand: List<Gewertet>, gesagt: List<Boolean?>, kleidung: List<Int?>, bild: List<Int?>): Seiten {
        var jetzt = 0
        var erster = if (bild.all { it == null }) 0 else null // so übersetzen sich die Spieler in unsere
        var bezug: Int? = null // so übersetzt sich die Zählung der Kleidung in unsere
        var letzter = 0 // gezählter Punkt; Fehlalarme sagen nichts über den Spielstand
        var schon = false // hat der Nutzer seitdem etwas zum Wechsel gesagt?
        var vorletzter = -1
        var trotzdem = false // im Tiebreak gewechselt, obwohl die Kleidung nichts davon zeigt; gilt bis zum nächsten Wechsel
        val aus = ArrayList<Int>()
        for (k in stand.indices) {
            val g = gesagt[k]; val h = kleidung[k]; val b = bezug
            val genau = stand[k].vorn?.takeIf { stand[k].zaehlt }
            if (genau != null) {
                if (erster == null) erster = genau xor jetzt
                jetzt = genau xor erster
                bezug = null
            } else if (k > 0) {
                val v = stand[k].vorher; val davor = stand[letzter].vorher
                val neues = stand[k].zaehlt && stand[k].spiel != stand[letzter].spiel
                // Den nächsten Satz beginnt, wer im Tiebreak nicht als Erster aufgeschlagen hat
                val anderer = if (neues) !davor.tiebreak || (davor.auf + davor.rueck + 1) / 2 % 2 == 0 else andererAufschlaeger(v.auf + v.rueck)
                val gewechselt = (neues || v.tiebreak) && anderer == (stand[k].seite == stand[letzter].seite)
                val nummer = v.auf + v.rueck
                if (!v.tiebreak || nummer % 6 == 0) trotzdem = false
                val versteckt = v.tiebreak && nummer % 6 == 0 && vorletzter >= 0 && stand[k].zaehlt && stand[vorletzter].spiel == stand[k].spiel &&
                    stand[k].seite != stand[letzter].seite && stand[letzter].seite != stand[vorletzter].seite && aus[letzter] == aus[vorletzter]
                if (g != null) { if (g) jetzt = 1 - jetzt; bezug = null; schon = true; trotzdem = false }
                else if (h != null && b != null && !trotzdem) { if (versteckt && h xor b == jetzt) { trotzdem = true; jetzt = 1 - jetzt } else jetzt = h xor b }
                else if (gewechselt && !schon) jetzt = 1 - jetzt
            }
            if (stand[k].zaehlt) { if (k > letzter) vorletzter = letzter; letzter = k; schon = false }
            if (h != null && bezug == null) bezug = h xor jetzt
            if (erster == null) bild[k]?.let { erster = it xor jetzt }
            aus += jetzt
        }
        if (erster == null) { // Bilder gibt es nur von späteren Punkten; so lange weiß nur die Kleidung, wer das ist
            val i = bild.indexOfFirst { it != null }; val j = aus.indices.firstOrNull { kleidung[it] != null }
            erster = kleidung[i]?.let { h -> j?.let { kleidung[it]!! xor h xor bild[i]!! xor aus[it] } }
        }
        return Seiten(aus, erster ?: 0)
    }

    /** vorn: je Punkt, wer vorn steht (siehe [Punktzeile.werVorn]). erster: wer das beim ersten Punkt ist, gezählt wie in [Anfangsstand]. */
    private class Seiten(val vorn: List<Int>, val erster: Int)

    private fun offen(t: Double) = Punktende(0.5, t, Punktvorschlag.OFFEN)

    /** Ein übersehener Aufschlag. werVorn: siehe [Punktzeile.werVorn]. */
    data class Fehlender(val seite: Seite, val haelfte: Haelfte, val werVorn: Int)

    /**
     * Welcher Aufschlag zur Zeit t am ehesten fehlt: der nächste im laufenden Spiel, von derselben Seite, aber von der anderen
     * Hälfte. Ist das Spiel aus und fehlt dem folgenden der Anfang, ist es dessen erster; dazwischen wechseln vielleicht die Seiten.
     */
    fun fehlender(zeilen: List<Punktzeile>, t: Double): Fehlender {
        val davor = zeilen.lastOrNull { it.gewertet != null && it.punkt.t < t }
        val danach = zeilen.firstOrNull { it.gewertet != null && it.punkt.t >= t }
        fun andere(h: Haelfte) = if (h == Haelfte.EINSTAND) Haelfte.VORTEIL else Haelfte.EINSTAND
        val g = davor?.gewertet
        return when {
            danach != null && (g == null || g.nachher.vorbei && danach.gewertet!!.spiel != g.spiel && danach.fehltDavor > 0) ->
                Fehlender(danach.punkt.seite, if (g == null) andere(danach.punkt.haelfte) else Haelfte.EINSTAND, danach.werVorn)
            davor != null -> Fehlender(davor.punkt.seite, andere(davor.punkt.haelfte), davor.werVorn)
            else -> Fehlender(Seite.HINTEN, Haelfte.EINSTAND, 0)
        }
    }

    /** Welcher Spieler hat mit diesem Punkt ein Spiel gewonnen? null: Es geht weiter. naechste: der nächste gezählte Punkt. */
    internal fun spielsieger(z: Punktzeile, naechste: Punktzeile?): Int? = spielsieger(z.gewertet!!, z.werVorn, naechste?.gewertet)

    private fun spielsieger(g: Gewertet, vorn: Int, naechste: Gewertet?): Int? {
        val n = g.nachher
        if (if (naechste == null) !(g.bekannt && n.vorbei) else naechste.spiel == g.spiel) return null
        // Fehlt der letzte Punkt eines Spiels, hat es wohl gewonnen, wer vorn lag
        val s = if (!g.bekannt || n.vorbei || n.auf == n.rueck) g.gewinner else if (n.auf > n.rueck) g.seite else g.seite.andere
        return if (s == Seite.VORN) vorn else 1 - vorn
    }

    /**
     * Was wann auf der Anzeigetafel steht: Während des Ballwechsels der Stand davor, kurz nach seinem Ende der neue.
     * Der Vorsprung eines neuen Spiels steht erst mit dessen erstem Punkt da: Nach 40:15 käme sonst 30:0. Fehlt der letzte Punkt eines
     * Spiels, bleibt so lange der Stand nach dem letzten gesehenen.
     * anfang: gewonnene Spiele vor dem ersten Punkt. vorsprung: siehe [Anfangsstand].
     */
    fun tafel(zeilen: List<Punktzeile>, anfang: List<Int> = listOf(0, 0), vorsprung: List<Int>? = null): List<Tafelstand> {
        val aus = ArrayList<Tafelstand>()
        val zaehlen = zeilen.indices.filter { zeilen[it].gewertet != null }
        val zaehler = Satzzaehler(anfang, zaehlen.firstOrNull()?.let { zeilen[it].beginn })
        fun punkte(s: Stand, auf: Int) = listOf(s.auf, s.rueck).map { if (s.tiebreak) "$it" else if (it == 4) "AD" else Punktzeile.ZAHL[it] }.let { if (auf == 0) it else it.reversed() }
        fun neuesSpiel(naechste: Punktzeile?): List<String> {
            val tiebreak = naechste?.gewertet?.vorher?.tiebreak ?: (zaehler.spiele == listOf(6, 6) && !zaehler.aufAnsage)
            return List(2) { if (vorsprung == null || tiebreak) "0" else "" }
        }
        for ((k, i) in zaehlen.withIndex()) {
            val z = zeilen[i]; val g = z.gewertet!!; val auf = z.spieler(g.seite)
            val start = if (k == 0) 0.0 else max(aus.last().ab, z.punkt.t - 2)
            aus += Tafelstand(start, i, false, z.werVorn, auf, zaehler.saetze.toList(), zaehler.spiele, if (g.bekannt) punkte(g.vorher, auf) else null, g.vorher.matchTiebreak, zaehler.aufAnsage)

            val naechste = zaehlen.getOrNull(k + 1)?.let { zeilen[it] }
            val saetze = zaehler.saetze.toList(); val spiele = zaehler.spiele
            val spielEnde = zaehler.nach(g, z.werVorn, naechste?.gewertet, naechste?.beginn)
            val fehlt = spielEnde && g.bekannt && !g.nachher.vorbei // der letzte Punkt des Spiels
            val ende = if (z.punkt.offen) z.punkt.aufschlaege.last() + 8 else z.ausgang.t + 1.5
            val dann = if (fehlt) auf else naechste?.let { it.spieler(it.gewertet!!.seite) } ?: g.nachher.run { if (spielEnde || tiebreak && andererAufschlaeger(this.auf + rueck)) 1 - auf else auf }
            aus += Tafelstand(
                max(start, minOf(ende, (naechste?.punkt?.t ?: Double.POSITIVE_INFINITY) - 2)), i, true, z.werVorn, dann, if (fehlt) saetze else zaehler.saetze.toList(), if (fehlt) spiele else zaehler.spiele,
                if (spielEnde && !fehlt) neuesSpiel(naechste) else if (g.bekannt) punkte(g.nachher, auf) else null, (fehlt || !spielEnde) && g.nachher.matchTiebreak, zaehler.aufAnsage,
            )
        }
        return aus
    }

    /** Zu welchem Satz im Video gehört jeder Punkt (ab 0)? */
    fun saetze(zeilen: List<Punktzeile>, anfang: List<Int> = listOf(0, 0)): List<Int> {
        val je = tafel(zeilen, anfang).filter { !it.danach }.associate { it.zeile to it.saetze.size }
        var satz = 0
        return zeilen.indices.map { i -> je[i]?.also { satz = it } ?: satz }
    }

    /** Alle Aufschläge: Zeit [s] und ob es der zweite war (null: unbekannt). */
    fun aufschlaege(zeilen: List<Punktzeile>): List<Pair<Double, Boolean?>> = zeilen.flatMap { z -> z.punkt.aufschlaege.mapIndexed { i, t -> t to z.zweiterVersuch(i) } }

    /** Von wann bis wann [s] dauert jedes Spiel? Das erste ab 0, jedes bis zum Beginn des nächsten. */
    fun spiele(zeilen: List<Punktzeile>): List<ClosedFloatingPointRange<Double>> {
        val beginn = zeilen.filter { it.gewertet != null }.groupBy { it.gewertet!!.spiel }.values.map { g -> g.minOf { it.punkt.t } }.sorted()
        return beginn.indices.map { (if (it == 0) 0.0 else beginn[it])..(beginn.getOrNull(it + 1) ?: Double.POSITIVE_INFINITY) }
    }

    /**
     * Eine Zeile je Punkt für die Messdaten-Datei: Vorschläge und Angaben, damit sich die Erkennung am PC messen lässt.
     * vorher: Stand vor dem Punkt als Zahl der Punkte, Aufschläger zuerst; leer, wenn unbekannt. satz_davor: Spiele je Spieler wie bei spieler_vorn.
     */
    fun datei(zeilen: List<Punktzeile>): String = buildString {
        fun s(x: Seite?) = when (x) { Seite.VORN -> "vorn"; Seite.HINTEN -> "hinten"; null -> "" }
        val uhr = zeilen.any { it.angabe?.uhr != null } // die Spalte gibt es nur, wenn etwas von der Garmin-Uhr kam
        append("punkt;zeit_s;aufschlag;haelfte;ball_vorn;ende_s;grund;vorher;gewertet;stand;angabe;eigen;spieler_vorn;wechsel_angabe;schlaege;zweiter_angabe;favorit;abschluss;winner_angabe;fehlalarm;fehlt_davor;bild_angabe;beginn_angabe;satz_davor_angabe;gesehen_angabe${if (uhr) ";uhr" else ""}\n")
        for ((i, z) in zeilen.withIndex()) {
            val p = z.punkt
            append(listOf(i + 1, "%.2f".format(java.util.Locale.US, p.t), s(p.seite), if (p.haelfte == Haelfte.EINSTAND) "einstand" else "vorteil",
                "%.3f".format(java.util.Locale.US, p.ende.vorn), "%.2f".format(java.util.Locale.US, p.ende.t), p.ende.grund,
                z.gewertet?.takeIf { it.bekannt }?.vorher?.let { "${it.auf}:${it.rueck}" } ?: "", s(z.gewertet?.gewinner), z.stand,
                if (z.angabe?.zaehlt == false) "zählt nicht" else s(z.angabe?.gewinner), if (z.eigen) 1 else 0, z.werVorn, z.angabe?.wechsel?.let { if (it) 1 else 0 } ?: "",
                p.ende.schlaege, z.angabe?.zweiter?.let { if (it) 1 else 0 } ?: "", if (z.favorit) 1 else 0,
                z.abschluss?.text?.lowercase() ?: "", z.angabe?.winner?.let { if (it) 1 else 0 } ?: "",
                "%.2f".format(java.util.Locale.US, z.fehlalarm), z.fehltDavor, z.angabe?.aVorn?.let { if (it) 1 else 0 } ?: "",
                z.angabe?.beginn?.art?.name?.lowercase() ?: "", z.angabe?.beginn?.davor?.joinToString(":") ?: "", z.angabe?.gesehen?.let { if (it) 1 else 0 } ?: "").joinToString(";"))
            append(if (uhr) ";" + (z.angabe?.uhr?.text ?: "") else "").append('\n')
        }
    }

    /** Gemessene Farben der Oberteile für die Messdaten-Datei, damit sich auch die Seitenwechsel am PC nachrechnen lassen. */
    fun farben(vorschlaege: List<Punktvorschlag>): String = buildString {
        append("zeit_s;seite;y;u;v\n")
        for (p in vorschlaege) for ((seite, h) in listOf("hinten" to p.hemdHinten, "vorn" to p.hemdVorn)) if (h != null) {
            append("%.2f;%s;%s\n".format(java.util.Locale.US, p.t, seite, h.joinToString(";")))
        }
    }
}
