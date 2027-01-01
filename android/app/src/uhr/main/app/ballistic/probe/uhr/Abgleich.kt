package app.ballistic.probe.uhr

import app.ballistic.core.CourtHalf
import app.ballistic.core.Match
import app.ballistic.core.PointEnd
import app.ballistic.core.Side
import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Seite
import app.ballistic.kern.Spielstand
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** Ein Punkt, wie ihn die Uhr am Ende zählt; Zurückgenommenes ist schon weg. zeit: wann der Knopf gedrückt wurde [s seit 1970, Uhr]. */
internal class Uhrpunkt(
    val zeit: Double, val ich: Boolean, /** mit dem 2. Aufschlag */ val zweiter: Boolean, val doppelfehler: Boolean,
    /** „Fehler“ gedrückt und gleich zurückgenommen, weil der Aufschlag wiederholt wurde: Es blieb der 1., auch wenn das Video zwei sieht. */ val wiederholt: Boolean = false,
) {
    /** null: An der Uhr stand der 1., aber vielleicht wurde der Fehler davor nur nicht eingegeben. */
    val versuch get() = if (zweiter) true else if (wiederholt) false else null

    companion object {
        /** Wer so schnell wieder drückt, berichtigt noch: Zwischen zwei Aufschlägen lagen in echten Matches mindestens 11 s. */
        private const val KETTE = 12

        /** Ist der letzte Druck so lange her, wurde seitdem ein weiterer Punkt gespielt. */
        private const val WEITERER = 20

        /**
         * Nimmt der Nutzer Punkte zurück und gibt sie gleich wieder ein, zählt für jeden, wann er ihn zum ersten Mal eingab. Neu ist dann
         * nur, was dazwischen dazukam, weil er es vergessen hatte. Hat er sich vertippt, steht an derselben Stelle der andere Gewinner. Fiel
         * es ihm erst nach dem nächsten Punkt auf, ist der letzte auf jeden Fall neu.
         */
        fun aus(alle: List<Eingabe>): List<Uhrpunkt> {
            val match = alle.filter { it.art != Art.HIGHLIGHT.nr } // zählt nichts und trennt auch nicht, was zusammengehört
            val zeiten = ArrayList<Long>()
            val wer = ArrayList<Int>()
            var vorher: List<Pair<Long, Int>>? = null // vor dem ersten Zurück dieser Kette
            var kleinste = 0
            var begann = 0L
            var zuletzt = 0L
            fun kette() {
                val v = vorher ?: return
                val alt = v.drop(kleinste)
                val neu = wer.drop(kleinste).let { if (wer.size > v.size && begann - v.last().first > WEITERER) it.dropLast(1) else it }
                // Längste gemeinsame Folge der Gewinner; was zwischen zwei Gemeinsamen gleich viele sind, ist ebenso dasselbe
                val l = Array(alt.size + 1) { IntArray(neu.size + 1) }
                for (a in alt.indices.reversed()) for (b in neu.indices.reversed()) l[a][b] = if (alt[a].second == neu[b]) l[a + 1][b + 1] + 1 else max(l[a + 1][b], l[a][b + 1])
                val gleich = arrayListOf(-1 to -1)
                var a = 0; var b = 0
                while (a < alt.size && b < neu.size) if (alt[a].second == neu[b] && l[a][b] == l[a + 1][b + 1] + 1) gleich += a++ to b++ else if (l[a + 1][b] >= l[a][b + 1]) a++ else b++
                gleich += alt.size to neu.size
                for ((x, y) in gleich.zipWithNext()) {
                    if (y.second < neu.size) zeiten[kleinste + y.second] = alt[y.first].first
                    if (y.first - x.first == y.second - x.second) for (q in 1 until y.first - x.first) zeiten[kleinste + x.second + q] = alt[x.first + q].first
                }
                vorher = null
            }
            var m: Match? = null
            val wiederholt = HashSet<Int>() // Nummern der Punkte
            for ((e, danach) in match.zip(Uhrpost.staende(match))) {
                if (vorher != null && e.zeit - zuletzt > KETTE) kette()
                val n = danach?.points?.size ?: 0
                if (n < zeiten.size) wiederholt.removeAll { it >= n } else if (e.art == Art.ZURUECK.nr && e.zeit - zuletzt <= KETTE) wiederholt += n // Der Stand blieb, also ging ein Aufschlagfehler zurück, und zwar noch vor dem nächsten Aufschlag
                if (n < zeiten.size) {
                    if (vorher == null) { vorher = zeiten.zip(wer); kleinste = zeiten.size; begann = e.zeit }
                    while (zeiten.size > n) { zeiten.removeAt(zeiten.size - 1); wer.removeAt(wer.size - 1) }
                    kleinste = min(kleinste, n)
                } else if (n > zeiten.size) { zeiten += e.zeit; wer += danach!!.points.last().winner }
                zuletzt = e.zeit
                m = danach
            }
            kette()
            return m?.points.orEmpty().mapIndexed { i, p -> Uhrpunkt(zeiten[i] + 0.5, p.winner == 0, p.serveNumber == 2, p.end == PointEnd.DOUBLE_FAULT, i in wiederholt) }
        }
    }
}

/**
 * Legt die Punkte der Uhr auf die Punkte, die im Video erkannt wurden. Die Uhr weiß nur, wann gedrückt wurde, das Video, wann gespielt
 * wurde. Meist gehört ein Druck zum Punkt gleich davor, aber:
 *  - Ein Punkt wurde vergessen und später nachgetragen, gleich nach dem nächsten oder erst Punkte danach, davor oder dahinter eingereiht.
 *  - Das Video hat einen Punkt übersehen oder einen zu viel erkannt.
 *  - Er wurde zurückgenommen und neu eingegeben (siehe [Uhrpunkt.aus]).
 * Gesucht ist die Erklärung, die insgesamt am besten passt (Viterbi der Zeit nach über alles, was offen sein kann). Jede zählt mit, der
 * wievielte Punkt gerade gespielt wird: Damit steht fest, wer aufschlägt und von welcher Hälfte, egal in welcher Reihenfolge gedrückt
 * wurde. Dazu kommt, wen das Video für den Gewinner hält. Aus der Summe über alle Erklärungen folgt, wie sicher jede Zuordnung ist. Die
 * Kosten sind negative Logarithmen geschätzter Häufigkeiten.
 */
internal class Abgleich private constructor(
    val paare: List<Paar>, /** Im Video erkannt, an der Uhr nicht gezählt */ val nurVideo: List<Int>, /** An der Uhr gezählt, im Video nicht gefunden */ val nurUhr: List<Uebersehen>,
    /** So stand es an der Uhr vor dem ersten Punkt des Videos, wie bei [Anfangsstand] zuerst der Spieler, der dort vorn steht */ val anfang: Anfangsstand,
    val ichVornAmAnfang: Boolean, /** An der Uhr war beim Start der falsche Aufschläger gewählt */ val andersrum: Boolean,
) {
    /** video: Nummer in der Liste der erkannten Punkte. nachgetragen: erst gedrückt, als schon ein weiterer Punkt gespielt war. */
    class Paar(val video: Int, val uhr: Int, val gewinner: Seite, /** siehe [Uhrpunkt.versuch] */ val zweiter: Boolean?, val doppelfehler: Boolean, val sicher: Boolean, val nachgetragen: Boolean, val ichVorn: Boolean,
        /** Von dort wurde nach der Uhr aufgeschlagen */ val seite: Seite, val haelfte: Haelfte)

    /** t: ungefähr, aus der Zeit des Drucks geschätzt [s im Video]; null: Dafür ist zwischen den erkannten Punkten kein Platz. */
    class Uebersehen(val uhr: Int, val t: Double?, val seite: Seite, val haelfte: Haelfte, val gewinner: Seite, val zweiter: Boolean?, val ichVorn: Boolean)

    /** Wie es nach den Tennisregeln beim n-ten Punkt steht. teil: Darin wechselt niemand die Seite, also ein Spiel oder sechs Punkte im Tiebreak. */
    private class Lage(val ichAuf: Boolean, val haelfte: Haelfte, val teil: Int, val regelVorn: Boolean)

    /** offen: gespielt, aber noch nicht eingegeben; alt: So viele davon liegen schon mindestens einen Punkt zurück. rang: so viele Punkte wurden schon gespielt. */
    private data class Zustand(val offen: List<Int>, val alt: Int, val rang: Int)
    private class Kante(val von: Zustand, val nach: Zustand, val kosten: Double, val video: Int = -1)
    private class Ereignis(val t: Double, val art: Int, val i: Int)
    /** Je Teil, wie wahrscheinlich der Nutzer vorn steht und wie wahrscheinlich von vorn aufgeschlagen wird. */
    private class Seiten(val ichVorn: DoubleArray, val aufVorn: DoubleArray)

    private class Lauf(
        /** je Punkt im Video: Nummer an der Uhr oder -1 */ val zu: IntArray, /** je Punkt im Video und je Punkt der Uhr, den es dort nicht gibt: der wievielte er war, sonst -1 */ val rang: IntArray, val rangUhr: IntArray,
        val kosten: Double, /** je Punkt im Video: Nummer an der Uhr -> Wahrscheinlichkeit */ val anteil: List<Map<Int, Double>>,
    )

    private class Rechnung(val beginnt: Match, val uhr: List<Uhrpunkt>, val video: List<Punktvorschlag>, val zeit: List<Double>, val los: Double, val dauer: Double, andersrum: Boolean) {
        private val ereignisse = (video.indices.flatMap { j -> listOf(Ereignis(video[j].t, SCHLAEGT_AUF, j), Ereignis(ende(j), ZU_ENDE, j)) } + uhr.indices.map { Ereignis(zeit[it], GEDRUECKT, it) }).sortedBy { it.t }

        /** Welcher Punkt der wievielte ist, hängt nur davon ab, wie viele davor waren, nicht davon, wann er gedrückt wurde. */
        val lage: List<Lage> = ArrayList<Lage>().apply {
            var teil = -1; var imSpiel = 0
            val punkte = zaehle(uhr).points
            for ((n, p) in punkte.withIndex()) {
                val neu = n == 0 || punkte[n - 1].let { it.setNo != p.setNo || it.gameNo != p.gameNo }
                imSpiel = if (neu) 0 else imSpiel + 1
                if (neu || p.isTiebreak && imSpiel % 6 == 0) teil++
                add(Lage((p.server == 0) != andersrum, if (p.serveSide == CourtHalf.DEUCE) Haelfte.EINSTAND else Haelfte.VORTEIL, teil, (p.server == 0) == (p.serverSide == Side.NEAR)))
            }
        }

        fun zaehle(punkte: List<Uhrpunkt>): Match = punkte.fold(beginnt) { m, p -> if (m.isOver) m else m.point(if (p.ich) 0 else 1) }

        /** Nach einem Punkt wird oft noch ein Ball zurückgespielt, das erkannte Ende liegt dann zu spät. Aber nie nach dem nächsten Aufschlag. */
        fun ende(j: Int) = max(video[j].ende.t, video[j].aufschlaege.last() + 1).coerceAtMost(video.getOrNull(j + 1)?.let { it.t - 0.1 } ?: Double.MAX_VALUE).coerceAtLeast(video[j].t + 0.1)

        /** Für wie wahrscheinlich das Video es hält, dass der vordere Spieler gewonnen hat, sonst der hintere. */
        private fun gewinnt(j: Int, vorn: Boolean) = video[j].ende.vorn.coerceIn(0.06, 0.94).let { if (vorn) it else 1 - it }

        /** Passt dieser Aufschlag zum n-ten Punkt? */
        private fun passt(j: Int, n: Int, seiten: Seiten?): Double {
            val l = lage.getOrNull(n) ?: return 0.0
            val c = -ln((if (l.haelfte == video[j].haelfte) HAELFTE else 1 - HAELFTE) / 0.5)
            if (seiten == null) return c
            val auf = seiten.aufVorn[l.teil].let { if (video[j].seite == Seite.VORN) it else 1 - it }
            return c - ln((auf * SEITE + (1 - auf) * (1 - SEITE)) / 0.5)
        }

        /** Passt der Gewinner? beim: wie es bei diesem Punkt steht. Beim ersten Mal ist das unbekannt, und wo der Nutzer steht, sagt nur der Aufschläger. */
        private fun paar(i: Int, j: Int, beim: List<Lage>?, seiten: Seiten?): Double {
            val vorn = if (beim == null || seiten == null) (if (lage[i].ichAuf == (video[j].seite == Seite.VORN)) 1.0 else 0.0) else seiten.ichVorn[beim[j].teil]
            return -GEWINNER * ln((vorn * gewinnt(j, uhr[i].ich) + (1 - vorn) * gewinnt(j, !uhr[i].ich)) / 0.5)
        }

        fun laufe(beim: List<Lage>? = null, seiten: Seiten? = null): Lauf {
            val schichten = ArrayList<List<Kante>>()
            val anfang = Zustand(emptyList(), 0, 0)
            var kosten = hashMapOf(anfang to 0.0)
            val kostenJe = arrayListOf(kosten)
            for ((n, e) in ereignisse.withIndex()) {
                val kanten = ArrayList<Kante>()
                for (z in kosten.keys) when (e.art) {
                    SCHLAEGT_AUF -> {
                        kanten += Kante(z, z, if (e.t < los) 0.05 else -ln(Spielstand.verdacht(video[e.i]).coerceAtLeast(0.02)))
                        if (e.t >= los) {
                            val voll = z.offen.size == OFFEN
                            kanten += Kante(z, Zustand((if (voll) z.offen.drop(1) else z.offen) + e.i, if (voll) max(0, z.alt - 1) else z.alt, z.rang + 1), passt(e.i, z.rang, seiten) + if (voll) NIE else 0.0)
                        }
                    }
                    ZU_ENDE -> {
                        val davor = z.offen.count { it < e.i }
                        kanten += Kante(z, z.copy(alt = max(z.alt, davor)), if (davor > z.alt) VERGESSEN else 0.0)
                    }
                    else -> {
                        val fertig = z.offen.count { ende(it) - 1 <= e.t }
                        var rest = 1 // so oft wird gedrückt, bevor der nächste Punkt beginnt
                        for (q in n + 1 until ereignisse.size) if (ereignisse[q].art == SCHLAEGT_AUF) break else if (ereignisse[q].art == GEDRUECKT) rest++
                        for ((k, j) in z.offen.withIndex()) {
                            val spaet = ende(j) - 1 - e.t
                            val c = if (spaet > 0) 0.3 + min(2.5, 0.4 * spaet)
                            else if (fertig == 1) if (k < z.alt) 0.4 else (0.08 * (-spaet - 8)).coerceIn(0.0, 2.0) // meist drückt man gleich danach
                            else if (rest >= 2) if (k == 0) 0.5 else if (k == fertig - 1) 0.9 else 1.3
                            else if (k == fertig - 1) 0.3 else 1.5
                            kanten += Kante(z, z.copy(offen = z.offen - j, alt = if (k < z.alt) z.alt - 1 else z.alt), c + paar(e.i, j, beim, seiten), j)
                        }
                        kanten += Kante(z, z.copy(rang = z.rang + 1), if (e.t < video.first().t || e.t > ende(video.lastIndex) + 15) 0.1 else UEBERSEHEN)
                    }
                }
                val neu = HashMap<Zustand, Double>()
                for (k in kanten) { val c = kosten.getValue(k.von) + k.kosten; if (c < (neu[k.nach] ?: Double.MAX_VALUE)) neu[k.nach] = c }
                // Nur die aussichtsreichsten weiter verfolgen; was lange offen ist, wird wohl nicht mehr eingegeben
                val aussicht = neu.entries.map { (z, c) -> c + z.alt * NIE / 2 to z }.sortedBy { it.first }
                for ((q, x) in aussicht.withIndex()) if (q >= HOECHSTENS || x.first > aussicht[0].first + STRAHL) neu.remove(x.second)
                schichten += kanten.filter { it.nach in neu }
                kosten = neu
                kostenJe += neu
            }
            // Der beste Weg zurück
            fun schluss(z: Zustand) = NIE * z.offen.size
            var z = kosten.keys.minBy { kosten.getValue(it) + schluss(it) }
            val bester = kosten.getValue(z) + schluss(z)
            val zu = IntArray(video.size) { -1 }; val rang = IntArray(video.size) { -1 }; val rangUhr = IntArray(uhr.size) { -1 }
            for (n in schichten.indices.reversed()) {
                val k = schichten[n].filter { it.nach == z }.minBy { kostenJe[n].getValue(it.von) + it.kosten }
                val e = ereignisse[n]
                if (k.video >= 0) zu[k.video] = e.i
                else if (e.art == SCHLAEGT_AUF && k.nach.rang > k.von.rang) rang[e.i] = k.von.rang
                else if (e.art == GEDRUECKT) rangUhr[e.i] = k.von.rang
                z = k.von
            }
            // Summe über alle Wege, vorwärts und rückwärts
            var hin = mapOf(anfang to 1.0)
            val hinJe = arrayListOf(hin)
            for (s in schichten) {
                val neu = HashMap<Zustand, Double>()
                for (k in s) hin[k.von]?.let { neu.merge(k.nach, it * exp(-k.kosten), Double::plus) }
                val summe = neu.values.sum()
                hin = neu.mapValues { it.value / summe }
                hinJe += hin
            }
            val anteil = List(video.size) { HashMap<Int, Double>() }
            var her = hin.mapValues { exp(-schluss(it.key)) }
            for (n in schichten.indices.reversed()) {
                val neu = HashMap<Zustand, Double>()
                var alles = 0.0
                val hier = ArrayList<Pair<Int, Double>>()
                for (k in schichten[n]) {
                    val x = (her[k.nach] ?: continue) * exp(-k.kosten)
                    neu.merge(k.von, x, Double::plus)
                    val w = (hinJe[n][k.von] ?: 0.0) * x
                    alles += w
                    if (k.video >= 0) hier += k.video to w
                }
                for ((j, w) in hier) anteil[j].merge(ereignisse[n].i, w / alles, Double::plus)
                val gross = neu.values.max()
                her = neu.mapValues { it.value / gross }
            }
            return Lauf(zu, rang, rangUhr, bester, anteil)
        }

        /** Wie es bei jedem Punkt des Videos steht; bei Fehlalarmen wie beim Punkt danach. */
        fun beim(lauf: Lauf): List<Lage> {
            var n = 0
            return video.indices.map { j -> if (lauf.rang[j] >= 0) n = lauf.rang[j] + 1; lage[(if (lauf.rang[j] >= 0) lauf.rang[j] else n).coerceAtMost(lage.size - 1)] }
        }

        /**
         * Wo der Nutzer steht, sagen: wer nach der Uhr aufschlägt (für alle Punkte eines Teils zugleich falsch, wenn sich der Nutzer verzählt
         * hat, darum nur einmal), wer nach dem Video die Punkte gewann, und die Regel, wann gewechselt wird.
         */
        fun seiten(lauf: Lauf, beim: List<Lage>): Seiten {
            val n = lage.last().teil + 1
            val regel = BooleanArray(n); val ichAuf = BooleanArray(n); val gemischt = BooleanArray(n)
            for (l in lage.reversed()) { regel[l.teil] = l.regelVorn; ichAuf[l.teil] = l.ichAuf }
            for (l in lage) if (l.ichAuf != ichAuf[l.teil]) gemischt[l.teil] = true // Tiebreak
            val auf = DoubleArray(n); val gewonnen = DoubleArray(n)
            for ((j, i) in lauf.zu.withIndex()) if (i >= 0) {
                val gewicht = lauf.anteil[j][i] ?: 0.0
                val t = beim[j].teil
                auf[t] += gewicht * ln(SEITE / (1 - SEITE)) * if ((video[j].seite == Seite.VORN) == (beim[j].ichAuf == ichAuf[t])) 1 else -1
                gewonnen[t] += gewicht * ln(gewinnt(j, uhr[i].ich) / gewinnt(j, !uhr[i].ich)) * GEWINNER
            }
            val fuer = DoubleArray(n) { t -> gewonnen[t] + auf[t].coerceIn(-AUFSCHLAEGER, AUFSCHLAEGER) * if (ichAuf[t]) 1 else -1 }
            fun weiter(p: Double, k: Int, l: Int): Double { val g = if (regel[k] == regel[l]) REGEL else 1 - REGEL; return p * g + (1 - p) * (1 - g) }
            fun mit(p: Double, x: Double): Double { val o = p / (1 - p) * exp(x.coerceIn(-20.0, 20.0)); return (o / (1 + o)).coerceIn(1e-9, 1 - 1e-9) }
            val hin = DoubleArray(n); val her = DoubleArray(n) { 0.5 }
            for (k in 0 until n) hin[k] = mit(if (k == 0) 0.5 else weiter(hin[k - 1], k - 1, k), fuer[k])
            for (k in n - 2 downTo 0) her[k] = weiter(mit(her[k + 1], fuer[k + 1]), k + 1, k)
            val ichVorn = DoubleArray(n) { k -> mit(hin[k], ln(her[k] / (1 - her[k]))) }
            return Seiten(ichVorn, DoubleArray(n) { t -> if (gemischt[t]) 0.5 else mit(if (ichAuf[t]) ichVorn[t].coerceIn(0.2, 0.8) else 1 - ichVorn[t].coerceIn(0.2, 0.8), auf[t]) })
        }
    }

    private class Loesung(val r: Rechnung, val lauf: Lauf, val beim: List<Lage>, val ichVorn: DoubleArray, val andersrum: Boolean)

    companion object {
        private const val SCHLAEGT_AUF = 0
        private const val ZU_ENDE = 1
        private const val GEDRUECKT = 2
        private const val OFFEN = 4 // so viele nicht eingegebene Punkte merkt es sich höchstens
        private const val STRAHL = 10.0
        private const val HOECHSTENS = 80
        private const val VERGESSEN = 3.7 // Der nächste Punkt ist vorbei, und dieser ist noch nicht eingegeben
        private const val NIE = 2.5 // und wird es auch nicht mehr
        private const val UEBERSEHEN = 3.2 // Das Video zeigt den Punkt nicht
        private const val HAELFTE = 0.95 // so oft erkennt das Video die Hälfte des Aufschlags
        private const val SEITE = 0.96 // und wer aufschlägt
        private const val AUFSCHLAEGER = 3.5 // So sicher stimmt der Aufschläger an der Uhr
        private const val GEWINNER = 0.8 // Das Video irrt sich in ähnlichen Punkten ähnlich
        private const val REGEL = 0.95 // so oft wechseln die Spieler die Seiten nach der Regel
        private const val GEDACHT = 12.0 // s zwischen Aufschlag und Druck, ungefähr
        private const val ANDERSRUM = 5.0
        private const val SICHER = 0.88

        /**
         * match: die Eingaben eines Matches. beginn: Uhrzeit [s seit 1970, nach der Uhr], als das Video begann. dauer: Länge des Videos [s].
         * null: Es passt nicht zusammen, oder es überschneidet sich nicht.
         */
        fun rechne(match: List<Eingabe>, video: List<Punktvorschlag>, beginn: Double, dauer: Double): Abgleich? {
            val uhr = Uhrpunkt.aus(match)
            val beginnt = Uhrpost.staende(match.take(1)).singleOrNull()
            if (uhr.isEmpty() || video.isEmpty() || beginnt == null) return null
            val zeit = uhr.map { it.zeit - beginn }
            if (zeit.none { it > 0 && it < dauer + 20 }) return null
            val los = match.first().zeit - beginn - 2
            val (so, anders) = listOf(false, true).map { loese(Rechnung(beginnt, uhr, video, zeit, los, dauer, it), it) }
            return fasse(if (anders.lauf.kosten + ANDERSRUM < so.lauf.kosten) anders else so).takeIf { it.paare.size * 2 >= video.count { p -> p.t >= los } }
        }

        private fun loese(r: Rechnung, andersrum: Boolean): Loesung {
            var lauf = r.laufe()
            var n = 0
            while (true) {
                val beim = r.beim(lauf)
                val seiten = r.seiten(lauf, beim)
                if (n++ == 4) return Loesung(r, lauf, beim, seiten.ichVorn, andersrum)
                val vorher = lauf
                lauf = r.laufe(beim, seiten)
                if (n > 1 && vorher.zu.contentEquals(lauf.zu) && vorher.rang.contentEquals(lauf.rang)) return Loesung(r, lauf, beim, seiten.ichVorn, andersrum)
            }
        }

        private fun fasse(e: Loesung): Abgleich {
            val r = e.r; val zu = e.lauf.zu
            fun vorn(l: Lage) = e.ichVorn[l.teil] > 0.5
            fun gewinner(i: Int, l: Lage) = if (r.uhr[i].ich == vorn(l)) Seite.VORN else Seite.HINTEN
            fun auf(l: Lage) = if (l.ichAuf == vorn(l)) Seite.VORN else Seite.HINTEN
            val paare = r.video.indices.filter { zu[it] >= 0 }.map { j ->
                val i = zu[j]; val l = e.beim[j]
                val p = e.lauf.anteil[j].entries.sumOf { (k, x) -> if (r.uhr[k].ich == r.uhr[i].ich) x else 0.0 }
                Paar(j, i, gewinner(i, l), r.uhr[i].versuch, r.uhr[i].doppelfehler, p >= SICHER && max(e.ichVorn[l.teil], 1 - e.ichVorn[l.teil]) >= SICHER && auf(l) == r.video[j].seite,
                    (j + 1 until r.video.size).any { r.ende(it) < r.zeit[i] && zu[it] >= 0 }, vorn(l), auf(l), l.haelfte)
            }
            val rechtzeitig = paare.filter { !it.nachgetragen }.map { r.zeit[it.uhr] - r.video[it.video].t }.sorted()
            val ueblich = if (rechtzeitig.isEmpty()) GEDACHT else rechtzeitig[rechtzeitig.size / 2]
            val nurUhr = r.uhr.indices.filter { e.lauf.rangUhr[it] >= 0 && r.zeit[it] > 5 && r.zeit[it] < r.dauer + 5 }.map { i ->
                val n = e.lauf.rangUhr[i]; val l = r.lage[n.coerceAtMost(r.lage.size - 1)]
                val von = r.video.indices.lastOrNull { zu[it] >= 0 && e.lauf.rang[it] < n }?.let { r.ende(it) + 1 } ?: 0.0
                val bis = min(r.video.indices.firstOrNull { zu[it] >= 0 && e.lauf.rang[it] > n }?.let { r.video[it].t - 3 } ?: r.dauer, r.zeit[i] - 1)
                Uebersehen(i, if (bis > von) (r.zeit[i] - ueblich).coerceIn(von, bis) else null, auf(l), l.haelfte, gewinner(i, l), r.uhr[i].versuch, vorn(l))
            }
            // Wie stand es vor dem ersten Punkt, den das Video zeigt oder zeigen müsste?
            val erster = (paare.map { e.lauf.rang[it.video] } + nurUhr.filter { it.t != null }.map { e.lauf.rangUhr[it.uhr] }).min()
            val ichVorn = vorn(r.lage[erster.coerceAtMost(r.lage.size - 1)])
            return Abgleich(paare, r.video.indices.filter { zu[it] < 0 }, nurUhr, stand(r.zaehle(r.uhr.filterIndexed { i, _ -> e.lauf.rangUhr[i] in 0 until erster }), ichVorn), ichVorn, e.andersrum)
        }

        /** Zuerst der Spieler, der vorn steht. Im Tiebreak zählt die Punkteliste immer von vorn, dort bleiben die Punkte weg. */
        private fun stand(m: Match, ichVorn: Boolean): Anfangsstand {
            var (a, b) = if (m.inTiebreak) listOf(0, 0) else listOf(m.currentPoints.p1, m.currentPoints.p2)
            if (a >= 3 && b >= 3) { val d = (a - b).coerceIn(-1, 1); a = 3 + max(d, 0); b = 3 + max(-d, 0) }
            val s = Anfangsstand(listOf(a, b), listOf(m.currentGames.p1, m.currentGames.p2), angegeben = true)
            return if (ichVorn) s else s.umgekehrt
        }
    }
}
