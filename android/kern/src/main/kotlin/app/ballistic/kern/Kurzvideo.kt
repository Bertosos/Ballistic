package app.ballistic.kern

import kotlin.math.max
import kotlin.math.min

/** Weshalb eine Szene ins Kurzvideo kommt; was zuerst steht, ist wichtiger. weitere: So heißt sie, wenn der Nutzer eine der nächstbesten nimmt. */
enum class Anlass(val text: String, val weitere: String = text) {
    /** nur in den Match-Highlights */ SATZGEWINN("Satzgewinn"),
    LAENGSTER("Längster Ballwechsel", "Langer Ballwechsel"), HIGHLIGHT("Highlight"), BREAK("Break"), AUFSCHLAG("Härtester Aufschlag", "Harter Aufschlag"), KNAPP("Knapper Ball"),
    ZWEITER("Zweitlängster Ballwechsel", "Langer Ballwechsel"), VORHAND("Schnellste Vorhand", "Schnelle Vorhand"), RUECKHAND("Schnellste Rückhand", "Schnelle Rückhand"),
    /** abgewehrt, nur in den Match-Highlights */ BREAKBALL("Breakball"),
}

/** Ein Schlag noch einmal in Zeitlupe [s]: von kurz vor dem Treffen bis kurz nach dem Aufsprung, mit Ballspur ab dem Schlag. */
class Zeitlupe(val von: Double, val schlag: Double, val bis: Double) {
    fun dauer(fps: Double) = (bis - von) / tempo(fps)

    companion object {
        /** So langsam, dass es noch flüssig aussieht; langsamer als ein Drittel dauert zu lang. */
        fun tempo(fps: Double) = (25 / fps).coerceIn(1.0 / 3, 0.5)
    }
}

/**
 * zeile: Nummer in der Punkteliste; teil [s]; stelle: um diesen Ballkontakt geht es, sonst -1; ganz: Der ganze Punkt ist zu sehen.
 * platz: der wievielte seiner Art er im Match ist, in den Match-Highlights im Satz, ab 0. lupe: Dieser Schlag lässt sich danach in Zeitlupe
 * zeigen; lohnt: Das schlägt die App auch vor. auch: weshalb er noch dabei ist.
 */
class Kurzszene(
    val anlass: Anlass, val zeile: Int, val teil: ClosedFloatingPointRange<Double>, val stelle: Int = -1, val ganz: Boolean = true, val platz: Int = 0, val lupe: Zeitlupe? = null,
    val lohnt: Boolean = false, val auch: List<Anlass> = emptyList(),
) {
    val dauer get() = teil.endInclusive - teil.start

    /** Liegen mehrere dicht beieinander, gibt die kleinste den Titel: ein Break vor einem Ballwechsel, der nur lang war. */
    internal val rang get() = (if (anlass == Anlass.LAENGSTER && platz > 0) Anlass.ZWEITER else anlass).ordinal

    /** Was wirklich zu sehen ist: Nach einem Tausch steht beim längsten Ballwechsel vielleicht der zweitlängste. */
    val titel get() = name(anlass)
    val weitere get() = auch.map(::name)

    private fun name(a: Anlass) = when {
        a == Anlass.LAENGSTER || a == Anlass.ZWEITER -> when (platz) { 0 -> Anlass.LAENGSTER.text; 1 -> Anlass.ZWEITER.text; else -> a.weitere }
        platz == 0 -> a.text
        else -> a.weitere
    }

    internal fun mit(teil: ClosedFloatingPointRange<Double> = this.teil, ganz: Boolean = this.ganz, platz: Int = this.platz, lupe: Zeitlupe? = this.lupe, lohnt: Boolean = this.lohnt) =
        Kurzszene(anlass, zeile, teil, stelle, ganz, platz, lupe, lohnt, auch)
}

/** Eine Szene zur Wahl: ob sie ins Video kommt und ob ihr Schlag danach noch einmal in Zeitlupe läuft. */
data class Szenenwahl(val szene: Kurzszene, val dabei: Boolean, val langsam: Boolean = false)

/** Eine Tafel mit der Statistik. satz: ab 0, null: das ganze Match; nach: Sie kommt nach so vielen Teilen. */
class Statistiktafel(val satz: Int?, val nach: Int) {
    val dauer get() = if (satz == null) 8.0 else 6.0 // s
}

/**
 * auswahl: je Anlass, der vorkommt, die Szene, die an der Reihe ist. teile [s]: aufsteigend, ohne Überlappung.
 * animationen: Stelle des knappen Balls und ab wann [s] sie läuft. zeitlupen: ebenso. mitTitel: Vor jedem Teil steht ein Titel. dauer: mit allem.
 * tafeln: nur in den Match-Highlights.
 */
class Kurzplan(
    val auswahl: List<Szenenwahl>, val teile: List<ClosedFloatingPointRange<Double>>, val animationen: List<Pair<Int, Double>>, val mitTitel: Boolean = false,
    val zeitlupen: List<Pair<Zeitlupe, Double>> = emptyList(), private val fps: Double = 30.0, val tafeln: List<Statistiktafel> = emptyList(),
) {
    val szenen get() = auswahl.filter { it.dabei }.map { it.szene }
    val dauer get() = teile.sumOf { it.endInclusive - it.start } + animationen.size * KnapperBall.DAUER + zeitlupen.sumOf { it.first.dauer(fps) } + tafeln.sumOf { it.dauer } + if (mitTitel) teile.size * Kurzvideo.TITEL else 0.0

    /** Je Teil, was darin zu sehen ist, das Wichtigste zuerst: Liegen Szenen dicht beieinander, sind sie ein Teil. */
    val gruppen: List<List<Kurzszene>> get() = teile.map { t -> szenen.filter { it.teil.start in t }.sortedBy { it.rang } }
}

/**
 * Schlägt ein kurzes Video vom Match vor: der längste Ballwechsel, ein Highlight (sonst der zweitlängste), ein Break, der härteste Aufschlag,
 * ein knapper Ball mit Animation, und wenn noch Platz ist, die schnellste Vorhand und Rückhand. Alles in der Reihenfolge des Matches, damit
 * der eingeblendete Spielstand stimmt. Den Schlag, um den es geht, gibt es danach auf Wunsch in Zeitlupe. [plane] macht den Vorschlag; was der
 * Nutzer danach ändert, geht mit [stelleZusammen], und alles andere bleibt, wie es ist.
 * Dazu die Match-Highlights ohne Grenze für die Länge, siehe [planeMatch]. spiele: gewonnene Spiele vor dem ersten Punkt.
 */
class Kurzvideo(
    private val zeilen: List<Punktzeile>, private val ball: List<Ballkontakt>, private val dauer: Double, private val linkshaender: List<Boolean> = listOf(false, false),
    private val fps: Double = 30.0, private val spiele: List<Int> = listOf(0, 0),
) {
    private val gezaehlt = zeilen.indices.filter { zeilen[it].gewertet != null }
    private val moegliche = Anlass.entries.associateWith(::suche)

    private fun ganz(a: Anlass, i: Int) = Kurzszene(a, i, Schnitt.punkt(zeilen, i, ball, dauer, REGEL))

    /**
     * Rund um diesen Schlag: der ganze Ballwechsel, wenn er kurz genug ist, sonst ein Stück davon. Es beginnt kurz vor einem Schlag und endet
     * kurz nach einem Ballkontakt, nie vor dem Aufsprung zu diesem Schlag. vor, nach [s]: höchstens so weit davor und danach.
     */
    private fun umSchlag(a: Anlass, i: Int, k: Int, vor: Double, nach: Double): Kurzszene {
        val punkt = Schnitt.punkt(zeilen, i, ball, dauer, REGEL)
        val t = ball[k].t
        if (punkt.endInclusive - punkt.start <= vor + nach) return Kurzszene(a, i, punkt, k)
        val ab = max(punkt.start, t - vor)
        val von = if (ab <= punkt.start) ab else ball.firstOrNull { !it.aufsprung && it.t - VOR_KURZ >= ab && it.t < t }?.t?.minus(VOR_KURZ) ?: ab
        val auf = ball.drop(k + 1).firstOrNull()?.t?.coerceIn(t + 0.3, t + 2.0) ?: (t + 2.0)
        val letzter = ball.lastOrNull { it.t in auf..t + nach - NACH_KONTAKT }?.t ?: auf
        val bis = if (t + nach >= punkt.endInclusive) punkt.endInclusive else letzter + NACH_KONTAKT
        return Kurzszene(a, i, max(0.0, von)..min(dauer, bis), k, ganz = false)
    }

    /** Mehr davon, wenn Platz ist, sonst weniger. */
    private fun viel(a: Anlass, i: Int, k: Int) = if (a == Anlass.AUFSCHLAG) umSchlag(a, i, k, VOR_AUFSCHLAG, GANZ - VOR_AUFSCHLAG) else umSchlag(a, i, k, GANZ / 2, GANZ / 2)
    private fun wenig(s: Kurzszene) = umSchlag(s.anlass, s.zeile, s.stelle, if (s.anlass == Anlass.AUFSCHLAG) VOR_AUFSCHLAG else WENIG, WENIG).let { if (it.dauer < s.dauer) s.mit(it.teil, it.ganz) else s }

    private fun lupe(k: Int): Zeitlupe {
        val t = ball[k].t
        val auf = ball.getOrNull(k + 1)?.t?.takeIf { it < t + 2 } ?: (t + 1.0)
        return Zeitlupe(max(0.0, t - VOR_LUPE), t, min(dauer, auf + NACH_LUPE))
    }

    /** Der letzte Schlag des Punkts; dazu, ob nichts mehr zurückkam. Einen Fehler braucht niemand unaufgefordert in Zeitlupe. */
    private fun schlussschlag(i: Int): Pair<Zeitlupe?, Boolean> {
        val z = zeilen[i]
        val k = ball.indexOfLast { !it.aufsprung && it.t < z.ausgang.t + 0.05 && it.t > z.punkt.aufschlaege.last() - 0.05 }
        if (k < 0) return null to false
        return lupe(k) to (z.abschluss != Abschluss.FEHLER && z.abschluss != Abschluss.DOPPELFEHLER && ball.getOrNull(k + 1)?.run { aufsprung && !aus } == true)
    }

    /** Ohne Asse, Doppelfehler und Punkte, deren Schläge niemand gezählt hat. */
    private fun laengste(punkte: List<Int>) = punkte.filter { (zeilen[it].schlaege ?: 0) > 1 }.sortedByDescending { zeilen[it].schlaege }

    private fun istBreakball(i: Int) = zeilen[i].gewertet?.let { Lage.BREAKBALL.gilt(it) } == true
    private fun istBreak(i: Int) = istBreakball(i) && !zeilen[i].gewertet!!.aufschlaeger

    private fun suche(a: Anlass): List<Kurzszene> {
        val lange = laengste(gezaehlt)
        fun schnell(w: Schnitt.Schlaege) = Schnellste.finde(zeilen, ball, w, ZUR_WAHL, linkshaender = linkshaender, jePunkt = true)
        val alle = when (a) {
            Anlass.LAENGSTER, Anlass.ZWEITER -> lange.take(ZUR_WAHL).map { ganz(a, it) }
            Anlass.HIGHLIGHT -> gezaehlt.filter { zeilen[it].favorit }.sortedByDescending { zeilen[it].schlaege ?: 0 }.map { ganz(a, it) }
            Anlass.BREAK -> laengste(gezaehlt.filter(::istBreak)).take(ZUR_WAHL).map { ganz(a, it) }
            Anlass.BREAKBALL, Anlass.SATZGEWINN -> emptyList()
            Anlass.AUFSCHLAG -> schnell(Schnitt.Schlaege.AUFSCHLAG).map { viel(a, it.zeile, it.stelle) }
            Anlass.VORHAND -> schnell(Schnitt.Schlaege.VORHAND).map { viel(a, it.zeile, it.stelle) }
            Anlass.RUECKHAND -> schnell(Schnitt.Schlaege.RUECKHAND).map { viel(a, it.zeile, it.stelle) }
            Anlass.KNAPP -> gezaehlt.flatMap { i -> Schnitt.knappe(zeilen, i, ball).map { i to it } }.sortedBy { (i, k) -> rang(i, k) }.take(ZUR_WAHL).map { (i, k) -> knapp(i, k) }
        }
        return alle.mapIndexed { n, s ->
            val (lupe, lohnt) = when (a) {
                in SCHLAEGE -> lupe(s.stelle) to true
                Anlass.KNAPP -> null to false // Dafür gibt es die Animation
                else -> schlussschlag(s.zeile)
            }
            s.mit(platz = n, lupe = lupe, lohnt = lohnt)
        }
    }

    /** Kam auf diesen Aufsprung nichts mehr zurück? */
    private fun letzter(i: Int, k: Int) = ball[k].t > zeilen[i].punkt.aufschlaege.last() && ball.none { !it.aufsprung && it.t > ball[k].t && it.t < zeilen[i].ausgang.t + 1 }

    /** Am liebsten ein Ball, der den Punkt gewann, dann einer, der ihn sonst entschied. */
    private fun rang(i: Int, k: Int) = if (!letzter(i, k)) 2 else if (zeilen[i].abschluss in listOf(Abschluss.WINNER, Abschluss.ASS)) 0 else 1

    private fun knapp(i: Int, k: Int): Kurzszene {
        val punkt = Schnitt.punkt(zeilen, i, ball, dauer, REGEL)
        val t = ball[k].t
        val von = max(min(punkt.start, t - VOR_SCHLAG), t - VOR_KNAPP)
        return Kurzszene(Anlass.KNAPP, i, max(0.0, von)..min(dauer, t + NACH_KNAPP), k, ganz = von <= punkt.start)
    }

    private fun gesamt(w: Collection<Szenenwahl>, titel: Boolean) = Schnitt.verbinde(w.map { it.szene.teil }, LUECKE).sumOf { it.endInclusive - it.start + if (titel) TITEL else 0.0 } +
        w.count { it.szene.anlass == Anlass.KNAPP } * KnapperBall.DAUER + gelupt(w).sumOf { it.lupe!!.dauer(fps) }

    /** Jeder Schlag nur einmal. */
    private fun gelupt(w: Collection<Szenenwahl>) = w.filter { it.langsam && it.szene.lupe != null }.map { it.szene }.distinctBy { it.lupe!!.schlag }

    /** Diesen Schlag zeigt schon die Animation. */
    private fun animiert(s: Kurzszene, w: Collection<Szenenwahl>) = s.lupe?.run { w.any { it.szene.anlass == Anlass.KNAPP && ball[it.szene.stelle].t in schlag..bis } } == true

    /** Nur das Ende, höchstens so lang; es beginnt kurz vor einem Schlag. */
    private fun kuerze(s: Kurzszene, laenge: Double): Kurzszene {
        if (s.dauer <= laenge) return s
        val ab = s.teil.endInclusive - laenge
        val t = ball.firstOrNull { !it.aufsprung && it.t - VOR_KURZ >= ab }?.t?.minus(VOR_KURZ)?.takeIf { it < s.teil.endInclusive - laenge / 2 } ?: ab
        return s.mit(t..s.teil.endInclusive, ganz = false)
    }

    private fun gekuerzt(s: Kurzszene) = if (s.anlass in GANZE) kuerze(s, if (s.anlass == Anlass.BREAK) BREAK_LANG else LANG) else s

    /**
     * Der Vorschlag. laenge [s]: So lang soll es höchstens werden. fest: Darüber hat der Nutzer schon entschieden, egal wie lang es wird.
     * titel: Vor jeder Szene steht ein Titel und zählt mit. zeitlupe: Dazu die entscheidenden Schläge noch einmal langsam, soweit Platz ist.
     */
    fun plane(laenge: Double, fest: Collection<Szenenwahl> = emptyList(), titel: Boolean = false, zeitlupe: Boolean = false): Kurzplan {
        val gesetzt = fest.associateBy { it.szene.anlass }
        val kandidat = LinkedHashMap<Anlass, Szenenwahl>()
        for (a in Anlass.entries) {
            // Der zweitlängste ist der längste von denen, die nicht schon als etwas anderes infrage kommen
            fun frei(s: Kurzszene) = a != Anlass.ZWEITER || listOf(Anlass.LAENGSTER, Anlass.BREAK).none { kandidat[it]?.szene?.zeile == s.zeile }
            kandidat[a] = gesetzt[a] ?: moegliche.getValue(a).firstOrNull(::frei)?.let { Szenenwahl(gekuerzt(it), false, zeitlupe && it.lohnt) } ?: continue
        }
        val dabei = LinkedHashMap<Anlass, Szenenwahl>()
        fun passt(neu: Szenenwahl) = gesamt(dabei.filterKeys { it != neu.szene.anlass }.values + neu, titel) <= laenge
        for ((a, w) in kandidat) if (a in gesetzt && w.dabei) dabei[a] = w
        for ((a, w) in kandidat) {
            if (a in gesetzt || a == Anlass.ZWEITER && Anlass.HIGHLIGHT in dabei) continue
            val formen = if (a in SCHLAEGE) listOf(w.szene, wenig(w.szene)) else listOf(w.szene)
            val lupen = if (a in FUELLER) listOf(false) else listOf(w.langsam && !animiert(w.szene, dabei.values), false).distinct()
            dabei[a] = lupen.flatMap { l -> formen.map { Szenenwahl(it, true, l) } }.firstOrNull(::passt) ?: continue
        }
        // Eine Szene, die doch noch besser wird, falls Platz bleibt: mehr vom Ballwechsel, Zeitlupe, das Ende eines gekürzten
        for (a in SCHLAEGE) if (a !in gesetzt) dabei[a]?.copy(szene = kandidat.getValue(a).szene)?.takeIf(::passt)?.let { dabei[a] = it }
        for (a in FUELLER) if (a !in gesetzt && kandidat[a]?.langsam == true) dabei[a]?.takeIf { !animiert(it.szene, dabei.values) }?.copy(langsam = true)?.takeIf(::passt)?.let { dabei[a] = it }
        for (a in GANZE) {
            val w = dabei[a]?.takeIf { a !in gesetzt && !it.szene.ganz } ?: continue
            val voll = moegliche.getValue(a).first { it.zeile == w.szene.zeile }
            val rest = laenge - gesamt(dabei.values, titel)
            if (rest > 1) w.copy(szene = kuerze(voll, w.szene.dauer + rest)).takeIf { it.szene.dauer > w.szene.dauer && passt(it) }?.let { dabei[a] = it }
        }
        // Kam der knappe Ball erst danach dazu, zeigt schon die Animation diesen Schlag
        for ((a, w) in dabei.toMap()) if (a !in gesetzt && w.langsam && animiert(w.szene, dabei.values)) dabei[a] = w.copy(langsam = false)
        return stelleZusammen(kandidat.map { (a, w) -> dabei[a] ?: w }, titel)
    }

    /** Genau diese Szenen, so lang es eben wird. */
    fun stelleZusammen(wahl: List<Szenenwahl>, titel: Boolean = false): Kurzplan {
        val dabei = wahl.filter { it.dabei }
        val teile = Schnitt.verbinde(dabei.map { it.szene.teil }, LUECKE)
        val filme = dabei.filter { it.szene.anlass == Anlass.KNAPP }.map { it.szene.stelle to nach(teile, it.szene, ball[it.szene.stelle].t) }
        return Kurzplan(wahl, teile, filme, titel, gelupt(dabei).map { it.lupe!! to nach(teile, it, it.lupe.schlag) }, fps)
    }

    /** Zeitlupe überall, wo sie lohnt, oder nirgends. */
    fun mitZeitlupe(wahl: List<Szenenwahl>, an: Boolean) = wahl.map { w -> w.copy(langsam = an && w.szene.lohnt && !animiert(w.szene, wahl.filter { it.dabei })) }

    /** Die nächstbeste statt der Szene, die dafür jetzt in wahl steht; null: Es gibt keine andere. Ein Ballwechsel, der schon dabei ist, kommt nicht noch einmal infrage. */
    fun naechste(wahl: List<Szenenwahl>, a: Anlass): Kurzszene? {
        val alle = moegliche.getValue(a)
        val jetzt = wahl.firstOrNull { it.szene.anlass == a }?.szene ?: return null
        val belegt = if (a !in GANZE) emptySet() else wahl.filter { it.dabei && it.szene.anlass in GANZE && it.szene.anlass != a }.mapTo(HashSet()) { it.szene.zeile }
        val n = alle.indexOfFirst { it.zeile == jetzt.zeile && it.stelle == jetzt.stelle }
        return (1 until alle.size).map { alle[(n + it) % alle.size] }.firstOrNull { it.zeile !in belegt }?.let(::gekuerzt)
    }

    /** Läuft der Ballwechsel nach der Zeit t noch weiter, kommt der Einschub erst an seinem Ende. */
    private fun nach(teile: List<ClosedFloatingPointRange<Double>>, s: Kurzszene, t: Double): Double {
        val teil = teile.first { s.teil.start in it }
        val nach = if (teil.endInclusive > s.teil.endInclusive + 0.1) Schnitt.einschub(zeilen, ball, t) else s.teil.endInclusive
        return nach.coerceIn(t, teil.endInclusive)
    }

    /** Je Punkt der Satz im Video, ab 0. */
    private val saetze by lazy { Punktetafel.saetze(zeilen, spiele) }

    /**
     * Was für die Match-Highlights infrage kommt, in der Reihenfolge des Matches: aus jedem Satz die längsten Ballwechsel, alle Highlights, alle
     * Breakbälle und der Punkt zum Satzgewinn. Dabei ist zunächst alles bis auf die Ballwechsel, die nicht zu den [LANGE_JE_SATZ] längsten gehören.
     */
    val match: List<Kurzszene> by lazy {
        val gewonnen = Punktetafel.tafel(zeilen, spiele).groupBy { it.zeile }.filterValues { t -> t.first().saetze.size < t.last().saetze.size }.keys
        var ab = 0.0 // In einem geschnittenen Video beginnt der nächste Satz vielleicht sofort; dazwischen kommt trotzdem die Statistik
        gezaehlt.groupBy { saetze[it] }.values.flatMap { satz ->
            val lange = laengste(satz)
            satz.mapNotNull { i ->
                val platz = lange.indexOf(i)
                val warum = listOfNotNull(
                    Anlass.SATZGEWINN.takeIf { i in gewonnen }, Anlass.BREAK.takeIf { istBreak(i) }, Anlass.LAENGSTER.takeIf { platz == 0 }, Anlass.HIGHLIGHT.takeIf { zeilen[i].favorit },
                    Anlass.BREAKBALL.takeIf { istBreakball(i) && !istBreak(i) }, Anlass.LAENGSTER.takeIf { platz in 1 until ZUR_WAHL },
                )
                if (warum.isEmpty()) return@mapNotNull null
                val teil = Schnitt.punkt(zeilen, i, ball, dauer, REGEL).let { max(it.start, ab)..max(it.endInclusive, ab + 0.1) }
                val (lupe, lohnt) = schlussschlag(i)
                Kurzszene(warum[0], i, teil, platz = max(0, platz), lupe = lupe, lohnt = lohnt, auch = warum.drop(1))
            }.also { ab = (it.maxOfOrNull { s -> s.teil.endInclusive } ?: ab) + 0.1 }
        }
    }

    /**
     * Match-Highlights, so lang sie eben werden: Satz für Satz, danach jeweils die Statistik und am Ende die des ganzen Matches. gewuenscht: Nummern in der
     * Punkteliste, die der Nutzer selbst an- oder abgewählt hat; langsam: ebenso die Zeitlupe dazu. knappe: zu diesen Ballkontakten gehört eine
     * Animation, wenn sie vorkommen.
     */
    fun planeMatch(
        gewuenscht: Map<Int, Boolean> = emptyMap(), titel: Boolean = false, zeitlupe: Boolean = false, statistik: Boolean = true, knappe: List<Int> = emptyList(),
        langsam: Map<Int, Boolean> = emptyMap(),
    ): Kurzplan {
        fun animiert(l: Zeitlupe) = knappe.any { ball[it].t in l.schlag..l.bis }
        val auswahl = match.map { s ->
            Szenenwahl(s, gewuenscht[s.zeile] ?: (s.anlass != Anlass.LAENGSTER || s.platz < LANGE_JE_SATZ), s.lupe != null && (langsam[s.zeile] ?: (zeitlupe && s.lohnt && !animiert(s.lupe))))
        }
        val dabei = auswahl.filter { it.dabei }.map { it.szene }
        val teile = ArrayList<ClosedFloatingPointRange<Double>>()
        val tafeln = ArrayList<Statistiktafel>()
        for ((satz, szenen) in dabei.groupBy { saetze[it.zeile] }) {
            teile += Schnitt.verbinde(szenen.map { it.teil }, LUECKE)
            if (statistik && saetze.last() > 0) tafeln += Statistiktafel(satz, teile.size)
        }
        if (statistik && teile.isNotEmpty()) tafeln += Statistiktafel(null, teile.size)
        fun nach(t: Double) = Schnitt.einschub(zeilen, ball, t).coerceIn(t, teile.first { t in it }.endInclusive)
        val filme = knappe.filter { k -> teile.any { ball[k].t in it } }
        val lupen = gelupt(auswahl.filter { it.dabei }).map { it.lupe!! }.filter { l -> teile.any { l.schlag in it } }
        return Kurzplan(auswahl, teile, filme.map { it to nach(ball[it].t) }, titel, lupen.map { it to nach(it.schlag) }, fps, tafeln)
    }

    companion object {
        private val REGEL = Schnittregel(vorlauf = 1.5, nachlauf = 1.0, fehlaufschlaege = false)
        private const val ZUR_WAHL = 5
        const val TITEL = 1.4 // s; so lange verdeckt der Titel alles, davor und danach wischt er über die Szenen
        const val LANG = 25.0 // s; länger wird ein Ballwechsel nur, wenn sonst Platz übrig bleibt
        private const val BREAK_LANG = 12.0 // s; ebenso, denn beim Break zählt vor allem das Ende
        private const val GANZ = 10.0 // s; so viel ist um einen einzelnen Schlag zu sehen, kürzere Ballwechsel ganz
        private const val WENIG = 4.0 // s davor und danach, wenn dafür kein Platz ist
        private const val NACH_KONTAKT = 0.8 // s; dann ist ein solches Stück zu Ende
        private const val VOR_AUFSCHLAG = 1.5 // s
        private const val VOR_SCHLAG = 1.5 // s; spätestens so früh beginnt die Szene mit einem knappen Ball
        private const val VOR_LUPE = 0.3; private const val NACH_LUPE = 0.4 // s um den Schlag in Zeitlupe, gemessen im Original
        private val GANZE = listOf(Anlass.LAENGSTER, Anlass.HIGHLIGHT, Anlass.BREAK, Anlass.ZWEITER) // der ganze Ballwechsel, soweit Platz ist
        private const val LANGE_JE_SATZ = 3 // so viele lange Ballwechsel sind in den Match-Highlights von selbst dabei
        private val SCHLAEGE = listOf(Anlass.AUFSCHLAG, Anlass.VORHAND, Anlass.RUECKHAND) // Hier geht es um einen einzelnen Schlag
        private val FUELLER = listOf(Anlass.VORHAND, Anlass.RUECKHAND) // Ihre Zeitlupe nimmt keiner anderen Szene den Platz
        private const val VOR_KNAPP = 5.0; private const val NACH_KNAPP = 1.0 // s um den Aufsprung; dann kommt die Animation
        private const val VOR_KURZ = 0.7 // s; so lange vor einem Schlag beginnt ein gekürzter Ballwechsel
        private const val LUECKE = 1.0 // s; kürzere Lücken bleiben drin
    }
}
