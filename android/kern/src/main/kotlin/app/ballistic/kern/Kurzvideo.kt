package app.ballistic.kern

import kotlin.math.max
import kotlin.math.min

/**
 * Weshalb eine Szene ins Kurzvideo kommt; was zuerst steht, ist wichtiger. text: So heißt sie im Video, und das verrät nie, wie sie ausgeht.
 * weitere: ebenso, wenn der Nutzer eine der nächstbesten nimmt. ausgang: wie sie ausging, nur für die Liste in der App.
 */
enum class Anlass(val text: String, val weitere: String = text, val ausgang: String? = null) {
    /** nur in den Match-Highlights */ SATZGEWINN("Satzball", ausgang = "Satzgewinn"),
    LAENGSTER("Längster Ballwechsel", "Langer Ballwechsel"), HIGHLIGHT("Highlight"), BREAK("Breakball", ausgang = "Break"), AUFSCHLAG("Härtester Aufschlag", "Harter Aufschlag"), KNAPP("Knapper Ball"),
    ZWEITER("Zweitlängster Ballwechsel", "Langer Ballwechsel"), VORHAND("Schnellste Vorhand", "Schnelle Vorhand"), RUECKHAND("Schnellste Rückhand", "Schnelle Rückhand"),
    /** abgewehrt, nur in den Match-Highlights */ BREAKBALL("Breakball", ausgang = "abgewehrt"), SATZBALL("Satzball", ausgang = "abgewehrt"),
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
 * zeigen; lohnt: Das schlägt die App auch vor. auch: weshalb er noch dabei ist. chance: Dieser Spieler (siehe [Punktzeile.werVorn]) hat den Break- oder Satzball.
 */
class Kurzszene(
    val anlass: Anlass, val zeile: Int, val teil: ClosedFloatingPointRange<Double>, val stelle: Int = -1, val ganz: Boolean = true, val platz: Int = 0, val lupe: Zeitlupe? = null,
    val lohnt: Boolean = false, val auch: List<Anlass> = emptyList(), val chance: Int? = null,
) {
    val dauer get() = teil.endInclusive - teil.start

    /** Liegen mehrere dicht beieinander, gibt die kleinste den Titel: ein Break vor einem Ballwechsel, der nur lang war. */
    internal val rang get() = (if (anlass == Anlass.LAENGSTER && platz > 0) Anlass.ZWEITER else anlass).ordinal

    /** Was wirklich zu sehen ist: Nach einem Tausch steht beim längsten Ballwechsel vielleicht der zweitlängste. */
    val titel get() = name(anlass)
    val weitere get() = auch.map(::name)

    /** Wie sie ausging, nicht fürs Video. */
    val ausgang get() = (listOf(anlass) + auch).mapNotNull { it.ausgang }.distinct()

    private fun name(a: Anlass) = when {
        a == Anlass.LAENGSTER || a == Anlass.ZWEITER -> when (platz) { 0 -> Anlass.LAENGSTER.text; 1 -> Anlass.ZWEITER.text; else -> a.weitere }
        platz == 0 -> a.text
        else -> a.weitere
    }

    internal fun mit(teil: ClosedFloatingPointRange<Double> = this.teil, ganz: Boolean = this.ganz, platz: Int = this.platz, lupe: Zeitlupe? = this.lupe, lohnt: Boolean = this.lohnt) =
        Kurzszene(anlass, zeile, teil, stelle, ganz, platz, lupe, lohnt, auch, chance)
}

/** Eine Szene zur Wahl: ob sie ins Video kommt und ob ihr Schlag danach noch einmal in Zeitlupe läuft. */
data class Szenenwahl(val szene: Kurzszene, val dabei: Boolean, val langsam: Boolean = false)

/** Wie lange etwas steht [s]: ein Titel vor einer Szene, die Statistik nach einem Satz und die am Ende. 0: Das gibt es nicht. */
data class Tafelzeiten(val titel: Double = 0.0, val satz: Double = 0.0, val match: Double = 0.0) {
    companion object { val VORGABE = Tafelzeiten(titel = 2.5, satz = 10.0, match = 12.0) }
}

/** Eine Tafel mit der Statistik. satz: ab 0, null: das ganze Match; nach: Sie kommt nach so vielen Teilen; dauer [s]. */
class Statistiktafel(val satz: Int?, val nach: Int, val dauer: Double)

/**
 * auswahl: je Anlass, der vorkommt, die Szene, die an der Reihe ist. teile [s]: aufsteigend, ohne Überlappung.
 * animationen: Stelle des knappen Balls und ab wann [s] sie läuft. zeitlupen: ebenso. titel [s]: So lange steht einer vor jedem Teil; 0: keiner.
 * dauer: mit allem. tafeln: nur in den Match-Highlights.
 */
class Kurzplan(
    val auswahl: List<Szenenwahl>, val teile: List<ClosedFloatingPointRange<Double>>, val animationen: List<Pair<Int, Double>>, val titel: Double = 0.0,
    val zeitlupen: List<Pair<Zeitlupe, Double>> = emptyList(), private val fps: Double = 30.0, val tafeln: List<Statistiktafel> = emptyList(),
) {
    val szenen get() = auswahl.filter { it.dabei }.map { it.szene }
    val dauer get() = teile.sumOf { it.endInclusive - it.start } + animationen.size * KnapperBall.DAUER + zeitlupen.sumOf { it.first.dauer(fps) } + tafeln.sumOf { it.dauer } + teile.size * titel
    val mitTitel get() = titel > 0

    /** Je Teil, was darin zu sehen ist, das Wichtigste zuerst: Liegen Szenen dicht beieinander, sind sie ein Teil. */
    val gruppen: List<List<Kurzszene>> get() = teile.map { t -> szenen.filter { it.teil.start in t }.sortedBy { it.rang } }
}

/**
 * Schlägt ein kurzes Video vom Match vor: der längste Ballwechsel, ein Highlight (sonst der zweitlängste), ein Break, der härteste Aufschlag,
 * ein knapper Ball mit Animation, die schnellste Vorhand und Rückhand, soweit Platz ist. Zu sehen ist jeweils der ganze Ballwechsel, und
 * kein Punkt kommt zweimal vor: Sind zwei Szenen aus demselben, sind sie ein Teil. Alles in der Reihenfolge des Matches, damit der eingeblendete
 * Spielstand stimmt. Den Schlag, um den es geht, gibt es danach auf Wunsch in Zeitlupe. [plane] macht den Vorschlag; was der
 * Nutzer danach ändert, geht mit [stelleZusammen], und alles andere bleibt, wie es ist.
 * Dazu die Match-Highlights ohne Grenze für die Länge, siehe [planeMatch]. spiele: gewonnene Spiele vor dem ersten Punkt.
 * weiter [s]: So lange läuft ein Ballwechsel nach dem letzten erkannten Schlag weiter. Manchmal kommt noch einer, den die App nicht erkannt hat.
 */
class Kurzvideo(
    private val zeilen: List<Punktzeile>, private val ball: List<Ballkontakt>, private val dauer: Double, private val linkshaender: List<Boolean> = listOf(false, false),
    private val fps: Double = 30.0, private val spiele: List<Int> = listOf(0, 0), private val weiter: Double = WEITER,
) {
    private val gezaehlt = zeilen.indices.filter { zeilen[it].gewertet != null }
    private val moegliche = Anlass.entries.associateWith(::suche)

    /**
     * Der ganze Punkt i. In einem geschnittenen Video folgt vielleicht schon nach 2 s der nächste: Dann nur bis dorthin, wo dessen Szene beginnt,
     * sonst wäre am Ende noch jemand beim Aufschlagen zu sehen.
     */
    private fun teil(i: Int): ClosedFloatingPointRange<Double> {
        val kurz = Schnitt.punkt(zeilen, i, ball, dauer, REGEL)
        val lang = Schnitt.punkt(zeilen, i, ball, dauer, REGEL.copy(nachlauf = REGEL.nachlauf + max(0.0, weiter - MINDESTENS)))
        val naechster = zeilen.getOrNull(i + 1)?.punkt?.t ?: Double.MAX_VALUE
        return kurz.start..max(kurz.endInclusive, min(lang.endInclusive, naechster - REGEL.vorlauf))
    }

    private fun ganz(a: Anlass, i: Int, k: Int = -1) = Kurzszene(a, i, teil(i), k, chance = if (a == Anlass.BREAK) breakchance(i) else null)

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
    private fun breakchance(i: Int) = zeilen[i].run { spieler(gewertet!!.seite.andere) }

    private fun suche(a: Anlass): List<Kurzszene> {
        val lange = laengste(gezaehlt)
        fun schnell(w: Schnitt.Schlaege) = Schnellste.finde(zeilen, ball, w, ZUR_WAHL, linkshaender = linkshaender, jePunkt = true)
        val alle = when (a) {
            Anlass.LAENGSTER, Anlass.ZWEITER -> lange.take(ZUR_WAHL).map { ganz(a, it) }
            Anlass.HIGHLIGHT -> gezaehlt.filter { zeilen[it].favorit }.sortedByDescending { zeilen[it].schlaege ?: 0 }.map { ganz(a, it) }
            Anlass.BREAK -> laengste(gezaehlt.filter(::istBreak)).take(ZUR_WAHL).map { ganz(a, it) }
            Anlass.BREAKBALL, Anlass.SATZGEWINN, Anlass.SATZBALL -> emptyList()
            Anlass.AUFSCHLAG -> schnell(Schnitt.Schlaege.AUFSCHLAG).map { ganz(a, it.zeile, it.stelle) }
            Anlass.VORHAND -> schnell(Schnitt.Schlaege.VORHAND).map { ganz(a, it.zeile, it.stelle) }
            Anlass.RUECKHAND -> schnell(Schnitt.Schlaege.RUECKHAND).map { ganz(a, it.zeile, it.stelle) }
            Anlass.KNAPP -> gezaehlt.flatMap { i -> Schnitt.knappe(zeilen, i, ball).map { i to it } }.sortedBy { (i, k) -> rang(i, k) }.take(ZUR_WAHL).map { (i, k) -> ganz(a, i, k) }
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

    /** Nur das Stück bis kurz nach dem knappen Ball, wenn für den ganzen Ballwechsel kein Platz ist: Die Animation braucht auch noch welchen. */
    private fun wenig(s: Kurzszene): Kurzszene {
        val t = ball[s.stelle].t
        val von = max(min(s.teil.start, t - VOR_SCHLAG), t - VOR_KNAPP)
        return s.mit(max(0.0, von)..min(dauer, t + NACH_KNAPP), ganz = false).takeIf { it.dauer < s.dauer } ?: s
    }

    /** Von jedem Punkt ein Stück, das alle seine Szenen umfasst: So ist nichts davon zweimal zu sehen. */
    private fun jePunkt(szenen: List<Kurzszene>) = szenen.groupBy { it.zeile }.mapValues { (_, s) -> s.minOf { it.teil.start }..s.maxOf { it.teil.endInclusive } }
    private fun teile(szenen: List<Kurzszene>) = Schnitt.verbinde(jePunkt(szenen).values.toList(), LUECKE)

    private fun gesamt(w: Collection<Szenenwahl>, titel: Double) = teile(w.map { it.szene }).sumOf { it.endInclusive - it.start + titel } +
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

    private fun gekuerzt(s: Kurzszene) = if (s.anlass in GANZE) kuerze(s, (if (s.anlass == Anlass.BREAK) BREAK_LANG else LANG) + max(weiter, MINDESTENS)) else s

    /** Dieselben Szenen, die mit einem anderen [weiter] geplant wurden, mit diesem hier; sonst ändert sich nichts. */
    fun mitDiesemEnde(wahl: List<Szenenwahl>) = wahl.map { w ->
        val s = w.szene
        if (s.anlass == Anlass.KNAPP && !s.ganz) w else w.copy(szene = s.mit(s.teil.start..max(teil(s.zeile).endInclusive, s.teil.start + 1)))
    }

    /**
     * Der Vorschlag. laenge [s]: So lang soll es höchstens werden. fest: Darüber hat der Nutzer schon entschieden, egal wie lang es wird.
     * titel [s]: So lange steht einer vor jeder Szene und zählt mit. zeitlupe: Dazu die entscheidenden Schläge noch einmal langsam, soweit Platz
     * ist, je Punkt einen.
     */
    fun plane(laenge: Double, fest: Collection<Szenenwahl> = emptyList(), titel: Double = 0.0, zeitlupe: Boolean = false): Kurzplan {
        val gesetzt = fest.associateBy { it.szene.anlass }
        val kandidat = LinkedHashMap<Anlass, Szenenwahl>()
        for (a in Anlass.entries) {
            val alle = moegliche.getValue(a)
            // Ein Highlight oder Break soll lieber ein anderer Ballwechsel sein als der längste. Der härteste Aufschlag dagegen bleibt der härteste:
            // Fiel er im längsten Ballwechsel, sind beide eine Szene
            val andere = if (a in GANZE && a != Anlass.LAENGSTER) GANZE.mapNotNull { (gesetzt[it] ?: kandidat[it])?.szene?.zeile } else emptyList()
            val beste = alle.firstOrNull { it.zeile !in andere } ?: alle.firstOrNull().takeIf { a != Anlass.ZWEITER }
            kandidat[a] = gesetzt[a] ?: beste?.let { Szenenwahl(gekuerzt(it), false, zeitlupe && it.lohnt) } ?: continue
        }
        val dabei = LinkedHashMap<Anlass, Szenenwahl>()
        fun passt(neu: Szenenwahl) = gesamt(dabei.filterKeys { it != neu.szene.anlass }.values + neu, titel) <= laenge
        fun lupeFrei(s: Kurzszene) = !animiert(s, dabei.values) && dabei.values.none { it.langsam && it.szene.zeile == s.zeile && it.szene.anlass != s.anlass }
        for ((a, w) in kandidat) if (a in gesetzt && w.dabei) dabei[a] = w
        // Der zweitlängste kommt zuletzt an die Reihe: Er braucht den meisten Platz und zeigt am wenigsten Neues
        for ((a, w) in kandidat.entries.sortedBy { it.key == Anlass.ZWEITER }) {
            if (a in gesetzt || a == Anlass.ZWEITER && Anlass.HIGHLIGHT in dabei) continue
            val formen = if (a == Anlass.KNAPP) listOf(w.szene, wenig(w.szene)) else listOf(w.szene)
            val lupen = if (a in FUELLER) listOf(false) else listOf(w.langsam && lupeFrei(w.szene), false).distinct()
            dabei[a] = lupen.flatMap { l -> formen.map { Szenenwahl(it, true, l) } }.firstOrNull(::passt) ?: continue
        }
        // Eine Szene, die doch noch besser wird, falls Platz bleibt: Zeitlupe, das Ende eines gekürzten Ballwechsels
        for (a in FUELLER) if (a !in gesetzt && kandidat[a]?.langsam == true) dabei[a]?.takeIf { lupeFrei(it.szene) }?.copy(langsam = true)?.takeIf(::passt)?.let { dabei[a] = it }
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
    fun stelleZusammen(wahl: List<Szenenwahl>, titel: Double = 0.0): Kurzplan {
        val jePunkt = jePunkt(wahl.filter { it.dabei }.map { it.szene })
        val auswahl = wahl.map { w -> jePunkt[w.szene.zeile]?.takeIf { w.dabei && it != w.szene.teil }?.let { w.copy(szene = w.szene.mit(it, ganz = it == ganz(w.szene.anlass, w.szene.zeile).teil)) } ?: w }
        val dabei = auswahl.filter { it.dabei }
        val teile = teile(dabei.map { it.szene })
        val szenen = dabei.map { it.szene }
        val filme = szenen.filter { it.anlass == Anlass.KNAPP }.map { it.stelle to nach(teile, szenen, it, ball[it.stelle].t) }
        return Kurzplan(auswahl, teile, filme, titel, gelupt(dabei).map { it.lupe!! to nach(teile, szenen, it, it.lupe.schlag) }, fps)
    }

    /** Zeitlupe überall, wo sie lohnt, je Punkt eine, oder nirgends. */
    fun mitZeitlupe(wahl: List<Szenenwahl>, an: Boolean): List<Szenenwahl> {
        val schon = HashSet<Int>()
        return wahl.map { w -> w.copy(langsam = an && w.szene.lohnt && !animiert(w.szene, wahl.filter { it.dabei }) && (!w.dabei || schon.add(w.szene.zeile))) }
    }

    /**
     * Die nächstbeste statt der Szene, die dafür jetzt in wahl steht; null: Es gibt keine andere. Ein Punkt, der schon dabei ist, kommt nicht noch
     * einmal infrage, außer für den besten Schlag seiner Art: Der steht dann mit im Titel.
     */
    fun naechste(wahl: List<Szenenwahl>, a: Anlass): Kurzszene? {
        val alle = moegliche.getValue(a)
        val jetzt = wahl.firstOrNull { it.szene.anlass == a }?.szene ?: return null
        val belegt = wahl.filter { it.dabei && it.szene.anlass != a }.mapTo(HashSet()) { it.szene.zeile }
        val n = alle.indexOfFirst { it.zeile == jetzt.zeile && it.stelle == jetzt.stelle }
        return (1 until alle.size).map { alle[(n + it) % alle.size] }.firstOrNull { it.zeile !in belegt || a !in GANZE && it.platz == 0 }?.let(::gekuerzt)
    }

    /** Zeitlupe und Animation zum Schlag oder Ball zur Zeit t kommen, wenn die Szene zu Ende ist: Mitten hinein unterbräche sie den Ballwechsel. */
    private fun nach(teile: List<ClosedFloatingPointRange<Double>>, szenen: List<Kurzszene>, s: Kurzszene, t: Double): Double {
        val teil = teile.first { s.teil.start in it }
        val naechste = szenen.filter { it.zeile > s.zeile && it.teil.start in teil }.minOfOrNull { it.teil.start }
        val nach = if (naechste == null) teil.endInclusive else max(Schnitt.einschub(zeilen, ball, t), min(s.teil.endInclusive, naechste))
        return nach.coerceIn(t, teil.endInclusive)
    }

    /** Je Punkt der Satz im Video, ab 0. */
    private val saetze by lazy { Punktetafel.saetze(zeilen, spiele) }

    /**
     * Was für die Match-Highlights infrage kommt, in der Reihenfolge des Matches: aus jedem Satz die längsten Ballwechsel, alle Highlights, alle
     * Break- und Satzbälle, auch die abgewehrten: Sonst wüsste man beim Titel „Satzball“ schon, wie es ausgeht. Dabei ist zunächst alles bis auf die Ballwechsel, die nicht zu den [LANGE_JE_SATZ] längsten gehören.
     */
    val match: List<Kurzszene> by lazy {
        val stand = Punktetafel.tafel(zeilen, spiele).groupBy { it.zeile }
        val gewonnen = stand.filterValues { t -> t.first().saetze.size < t.last().saetze.size }.keys
        val satzball = gezaehlt.associateWith { i -> satzballVon(zeilen[i], zeilen[i].gewertet!!, stand.getValue(i).first()) }
        var ab = 0.0 // In einem geschnittenen Video beginnt der nächste Satz vielleicht sofort; dazwischen kommt trotzdem die Statistik
        gezaehlt.groupBy { saetze[it] }.values.flatMap { satz ->
            val lange = laengste(satz)
            satz.mapNotNull { i ->
                val platz = lange.indexOf(i)
                val warum = listOfNotNull(
                    if (i in gewonnen) Anlass.SATZGEWINN else Anlass.SATZBALL.takeIf { satzball[i] != null }, if (istBreak(i)) Anlass.BREAK else Anlass.BREAKBALL.takeIf { istBreakball(i) },
                    Anlass.LAENGSTER.takeIf { platz == 0 }, Anlass.HIGHLIGHT.takeIf { zeilen[i].favorit }, Anlass.LAENGSTER.takeIf { platz in 1 until LANGE_ZUR_WAHL },
                )
                if (warum.isEmpty()) return@mapNotNull null
                val teil = teil(i).let { max(it.start, ab)..max(it.endInclusive, ab + 0.1) }
                val (lupe, lohnt) = schlussschlag(i)
                Kurzszene(warum[0], i, teil, platz = max(0, platz), lupe = lupe, lohnt = lohnt, auch = warum.drop(1), chance = satzball[i] ?: if (istBreakball(i)) breakchance(i) else null)
            }.also { ab = (it.maxOfOrNull { s -> s.teil.endInclusive } ?: ab) + 0.1 }
        }
    }

    /**
     * Match-Highlights, so lang sie eben werden: Satz für Satz, danach jeweils die Statistik und am Ende die des ganzen Matches. gewuenscht: Nummern in der
     * Punkteliste, die der Nutzer selbst an- oder abgewählt hat; langsam: ebenso die Zeitlupe dazu. knappe: zu diesen Ballkontakten gehört eine
     * Animation, wenn sie vorkommen.
     */
    fun planeMatch(
        gewuenscht: Map<Int, Boolean> = emptyMap(), zeiten: Tafelzeiten = Tafelzeiten(), zeitlupe: Boolean = false, knappe: List<Int> = emptyList(), langsam: Map<Int, Boolean> = emptyMap(),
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
            if (zeiten.satz > 0 && saetze.last() > 0) tafeln += Statistiktafel(satz, teile.size, zeiten.satz)
        }
        if (zeiten.match > 0 && teile.isNotEmpty()) tafeln += Statistiktafel(null, teile.size, zeiten.match)
        val filme = knappe.mapNotNull { k -> dabei.lastOrNull { ball[k].t in it.teil }?.let { k to nach(teile, dabei, it, ball[k].t) } }
        val lupen = gelupt(auswahl.filter { it.dabei }).filter { it.lupe!!.schlag in it.teil }.map { it.lupe!! to nach(teile, dabei, it, it.lupe.schlag) }
        return Kurzplan(auswahl, teile, filme, zeiten.titel, lupen, fps, tafeln)
    }

    companion object {
        private val REGEL = Schnittregel(vorlauf = 1.5, nachlauf = 1.0, fehlaufschlaege = false)
        private const val ZUR_WAHL = 10 // so viele je Anlass lassen sich nacheinander nehmen
        const val WEITER = 5.0 // s
        private const val MINDESTENS = 2.0 // s; so lange geht es nach dem letzten Schlag auch dann weiter, wenn gleich der nächste Punkt beginnt; soviel wie in REGEL
        const val LANG = 23.0 // s bis zum letzten Schlag; länger wird ein Ballwechsel nur, wenn sonst Platz übrig bleibt
        private const val BREAK_LANG = 10.0 // s; ebenso, denn beim Break zählt vor allem das Ende
        private const val VOR_SCHLAG = 1.5 // s; spätestens so früh beginnt die Szene mit einem knappen Ball
        private const val VOR_LUPE = 0.3; private const val NACH_LUPE = 0.4 // s um den Schlag in Zeitlupe, gemessen im Original
        private val GANZE = listOf(Anlass.LAENGSTER, Anlass.HIGHLIGHT, Anlass.BREAK, Anlass.ZWEITER) // der ganze Ballwechsel, soweit Platz ist
        private const val LANGE_ZUR_WAHL = 5; private const val LANGE_JE_SATZ = 3 // so viele lange Ballwechsel je Satz bieten die Match-Highlights an, und so viele sind von selbst dabei
        private val SCHLAEGE = listOf(Anlass.AUFSCHLAG, Anlass.VORHAND, Anlass.RUECKHAND) // Hier geht es um einen einzelnen Schlag
        private val FUELLER = listOf(Anlass.VORHAND, Anlass.RUECKHAND) // Ihre Zeitlupe nimmt keiner anderen Szene den Platz
        private const val VOR_KNAPP = 5.0; private const val NACH_KNAPP = 1.0 // s um den Aufsprung; dann kommt die Animation
        private const val VOR_KURZ = 0.7 // s; so lange vor einem Schlag beginnt ein gekürzter Ballwechsel
        private const val LUECKE = 1.0 // s; kürzere Lücken bleiben drin
    }
}
