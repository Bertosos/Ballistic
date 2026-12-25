package app.ballistic.probe

import android.content.Context
import android.net.Uri
import app.ballistic.kern.Angabe
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktetafel
import app.ballistic.kern.Punktfilter
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Schlagart
import app.ballistic.kern.Satzbeginn
import app.ballistic.kern.Seite
import app.ballistic.kern.Stand
import app.ballistic.kern.Statistik
import app.ballistic.kern.Tafelstand
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** Namen der beiden Spieler und wer von ihnen Linkshänder ist. */
data class Spielerpaar(val a: String, val b: String, val linksA: Boolean = false, val linksB: Boolean = false)

/** anker: Bei dem Punkt zu dieser Zeit ist geklärt, wer vorn steht; null: noch nicht gefragt. */
class Spielernamen(val paar: Spielerpaar, val anker: Double? = null, val aVorn: Boolean = false) {
    val a get() = paar.a
    val b get() = paar.b
}

/**
 * Punkteliste eines Videos: die Vorschläge der Auswertung und was der Nutzer dazu sagt. Seine Angaben liegen in einer eigenen
 * kleinen Datei, damit sie eine neue Auswertung überstehen. Jede Änderung wird sofort gespeichert.
 */
class Wertung(ctx: Context, val erg: Ergebnis) {
    private val datei = datei(ctx, erg.uri)
    private var angaben = emptyList<Angabe>()
    val uri get() = erg.uri

    /** So viele Spiele hatten die beiden (siehe [Punktzeile.werVorn]) schon vor dem Video gewonnen. */
    var spieleAnfang = listOf(0, 0); private set
    var namen: Spielernamen? = null; private set

    /** Namen sind eingegeben, aber noch niemandem zugeordnet. */
    val ungeklaert get() = namen != null && namen?.anker == null && zeilen.isNotEmpty()

    /** Spielstand beim ersten Punkt des Videos; null: unbekannt. */
    var anfang: Stand? = Stand(0, 0); private set
    var zeilen = emptyList<Punktzeile>(); private set
    val offen get() = zeilen.count { !it.sicher }

    init {
        runCatching { if (datei.exists()) lies(JSONObject(datei.readText()))
            angaben = Punktetafel.rette(angaben, erg.punkte) }
        rechne()
    }

    private fun rechne() { zeilen = Punktetafel.zeilen(erg.punkte, angaben, anfang, spieleAnfang) }

    private fun aendere(neu: List<Angabe>, stand: Stand? = anfang) {
        angaben = neu
        anfang = stand
        rechne()
        speichere()
    }

    private fun sage(z: Punktzeile, neu: Angabe.() -> Angabe) =
        aendere(angaben.filter { it !== z.angabe } + listOf((z.angabe ?: Angabe(z.punkt.t, z.punkt.seite, z.punkt.haelfte)).neu()).filter { !it.leer })

    /** gewinner null und zaehlt: wieder der Vorschlag. Gewann doch der andere, gilt auch nicht mehr, wie der Punkt endete. */
    fun setze(z: Punktzeile, gewinner: Seite?, zaehlt: Boolean = true) =
        sage(z) { copy(gewinner = gewinner, zaehlt = zaehlt, winner = winner.takeIf { gewinner != null && gewinner == z.gewertet?.gewinner }) }

    /** Endete der Punkt mit einem Winner oder mit einem Fehler des anderen? Damit steht auch der Gewinner fest. null: wie erkannt. */
    fun setzeEnde(z: Punktzeile, winner: Boolean?) = sage(z) { copy(gewinner = if (winner == null) gewinner else z.gewertet?.gewinner, winner = winner) }

    fun fuegeHinzu(t: Double, seite: Seite, haelfte: Haelfte) = aendere(angaben + Angabe(t, seite, haelfte, eigen = true))
    fun loesche(z: Punktzeile) = aendere(angaben.filter { it !== z.angabe })

    /** Haben die Spieler vor diesem Punkt die Seiten gewechselt? */
    fun setzeWechsel(z: Punktzeile, ja: Boolean) = sage(z) { copy(wechsel = ja) }

    /** Lief der Punkt mit dem 2. Aufschlag? Etwa nach einem Netzroller stimmt die Zahl der Versuche nicht. */
    fun setzeAufschlag(z: Punktzeile, zweiter: Boolean) = sage(z) { copy(zweiter = zweiter) }

    /** Beginnt mit diesem Punkt ein Satz oder ein Tiebreak? null: wie gezählt. */
    fun setzeBeginn(z: Punktzeile, beginn: Satzbeginn?) = sage(z) { copy(beginn = beginn) }

    fun setzeFavorit(z: Punktzeile, ja: Boolean) = sage(z) { copy(favorit = ja) }

    /** Nummern der als Highlight markierten Punkte. */
    val favoriten get() = zeilen.indices.filter { zeilen[it].favorit }

    fun punktbild() = Punktbild(Punktetafel.spiele(zeilen), zeilen.map { it.punkt.t }, Punktetafel.aufschlaege(zeilen), tafel(), arten())

    /** Je Spieler (siehe [Punktzeile.werVorn]). Solange offen ist, wer wer ist, gelten beide als Rechtshänder. */
    val linkshaender: List<Boolean> get() {
        val p = namen?.paar ?: return listOf(false, false)
        if (p.linksA == p.linksB) return listOf(p.linksA, p.linksB)
        val z = zeilen.firstOrNull()
        val vornIstA = z?.let { istA(it, Seite.VORN) } ?: return listOf(false, false)
        return List(2) { if ((it == z.werVorn) == vornIstA) p.linksA else p.linksB }
    }

    private fun arten(): Map<Double, Schlagart> = buildMap {
        val links = linkshaender
        for (m in erg.marken) {
            val s = m.seite ?: continue
            val z = zeilen.lastOrNull { it.punkt.t <= m.t } ?: zeilen.firstOrNull()
            Schlagart.aus(m.rechts, m.haltung, links[z?.spieler(s) ?: 0])?.let { put(m.t, it) }
        }
    }

    /** Neue Namen gelten erst, wenn sie zugeordnet sind; dieselben bleiben, wie sie waren. */
    fun nenne(neu: Spielerpaar?) {
        val alt = namen?.takeIf { it.a == neu?.a && it.b == neu.b }
        namen = neu?.let { Spielernamen(it, alt?.anker, alt?.aVorn ?: false) }
        aendere(if (alt == null) angaben.map { it.copy(aVorn = null) }.filter { !it.leer } else angaben)
    }

    /** Auf Bildern gezeigt: bei welchem Punkt auf welcher Seite, und ist es der erste der beiden Namen? ersetze: Frühere gelten nicht mehr. */
    fun zeige(bilder: List<Triple<Punktzeile, Seite, Boolean>>, ersetze: Boolean) {
        val n = namen ?: return
        val neu = LinkedHashMap<Punktzeile, Boolean>()
        for ((z, s, istA) in bilder) neu.putIfAbsent(z, istA == (s == Seite.VORN))
        if (neu.isEmpty()) return
        val bleibt = angaben.filter { a -> neu.keys.none { it.angabe === a } }.map { if (ersetze) it.copy(aVorn = null) else it }
        val (z, aVorn) = neu.entries.first()
        if (ersetze) namen = Spielernamen(n.paar, z.punkt.t, aVorn)
        aendere((bleibt + neu.map { (q, a) -> (q.angabe ?: Angabe(q.punkt.t, q.punkt.seite, q.punkt.haelfte)).copy(aVorn = a) }).filter { !it.leer })
    }

    /** wer (0 oder 1, siehe [Punktzeile.werVorn]) ist der erste der beiden Namen oder der zweite. */
    fun ordneZu(wer: Int, istA: Boolean) {
        val n = namen ?: return
        val z = zeilen.firstOrNull() ?: return
        namen = Spielernamen(n.paar, z.punkt.t, (z.werVorn == wer) == istA)
        speichere()
    }

    /** Ist es der erste der beiden Namen, der bei diesem Punkt auf dieser Seite steht? null: noch nicht zugeordnet. */
    fun istA(z: Punktzeile, s: Seite): Boolean? {
        val n = namen ?: return null
        val anker = n.anker ?: return null
        val bezug = zeilen.minByOrNull { abs(it.punkt.t - anker) } ?: return null
        return ((z.werVorn == bezug.werVorn) == n.aVorn) == (s == Seite.VORN)
    }

    /** Name des Spielers auf dieser Seite, sonst "vorn" oder "hinten". */
    fun wer(z: Punktzeile, s: Seite): String = istA(z, s)?.let { if (it) namen!!.a else namen!!.b } ?: Punktzeile.wer(s)

    /** Je Punkt, zu welchem Satz im Video er gehört (ab 0). */
    val saetze: List<Int> get() = Punktetafel.saetze(zeilen, spieleAnfang)

    /** Spiele je Satz, im Match-Tiebreak Punkte, jeweils für beide Spieler (siehe [Punktzeile.werVorn]). Der letzte Satz ist vielleicht noch nicht zu Ende. */
    val satzstaende: List<List<Int>> get() = staende().lastOrNull()?.let { t ->
        val laufend = if (t.matchTiebreak) t.punkte?.map { it.toInt() } else null
        (t.saetze + listOf(laufend ?: t.spiele)).take((saetze.maxOrNull() ?: 0) + 1)
    }.orEmpty()

    /** satz: ab 0; null: das ganze Video. */
    fun statistik(satz: Int? = null) = Statistik.aus(zeilen, erg.ball, linkshaender, satz?.let { s -> saetze.withIndex().filter { it.value == s }.map { it.index }.toSet() })

    /** Nummern der Punkte, auf die der Filter passt. */
    fun finde(f: Punktfilter): List<Int> = f.finde(zeilen, spieleAnfang, erg.ball, linkshaender)

    /** Name eines der beiden Spieler (siehe [Punktzeile.werVorn]) ohne Bezug auf einen Punkt, denn die Seiten wechseln. */
    fun spieler(p: Int, mitNamen: Boolean = true): String {
        val z = zeilen.firstOrNull()
        val s = if (z == null || z.werVorn == p) Seite.VORN else Seite.HINTEN
        return if (mitNamen && z != null && istA(z, s) != null) wer(z, s) else "Zuerst ${Punktzeile.wer(s)}"
    }

    /** Alle Stände der Anzeigetafel. Mit Namen steht der erste oben, sonst der Spieler, der zuerst vorn war. */
    fun tafel(): List<Tafelbild> = staende().map { bild(it) }

    /** Tafel nach diesem Punkt für die Punkteliste; wer ihn verloren hat, ist matt. */
    fun tafelNach(zeile: Int): List<Tafelzeile>? {
        val g = zeilen[zeile].gewertet ?: return null
        val davor = staende().first { it.zeile == zeile && !it.danach }
        val sieger = if (g.gewinner == Seite.VORN) davor.vorn else 1 - davor.vorn
        return bild(staende().first { it.zeile == zeile && it.danach }, davor.aufschlag, 1 - sieger).zeilen
    }

    private var gemerkt: Pair<List<Punktzeile>, List<Tafelstand>>? = null
    private fun staende(): List<Tafelstand> = gemerkt?.takeIf { it.first === zeilen }?.second
        ?: Punktetafel.tafel(zeilen, spieleAnfang).also { gemerkt = zeilen to it }

    /** Die beiden Spieler (siehe [Punktzeile.werVorn]) von oben nach unten. */
    val reihe: List<Int> get() {
        val z = zeilen.firstOrNull() ?: return listOf(0, 1)
        val vornIstA = istA(z, Seite.VORN) ?: return listOf(0, 1)
        return if (vornIstA) listOf(z.werVorn, 1 - z.werVorn) else listOf(1 - z.werVorn, z.werVorn)
    }

    private fun bild(s: Tafelstand, aufschlag: Int = s.aufschlag, matt: Int = -1) = Tafelbild(s.ab, reihe.map { p ->
        Tafelzeile(wer(zeilen[s.zeile], if (s.vorn == p) Seite.VORN else Seite.HINTEN), s.saetze.map { it[p] }, s.spiele[p], s.punkte?.get(p), aufschlag == p, matt == p)
    })

    /** Warum dieser Gewinner vorgeschlagen wird, mit Namen. */
    fun grund(z: Punktzeile) = if (istA(z, Seite.VORN) == null) z.ausgang.grund
    else z.ausgang.grund.replace(Regex("\\b(vorn|hinten)\\b")) { wer(z, if (it.value == "vorn") Seite.VORN else Seite.HINTEN) }

    fun beginneBei(s: Stand?) = aendere(angaben, s)
    fun beginneMitSpielen(spiele: List<Int>) { spieleAnfang = spiele; aendere(angaben, anfang) }

    /** Highlights bleiben, und wer auf den Bildern zu sehen ist. */
    fun verwirf() {
        spieleAnfang = listOf(0, 0)
        aendere(angaben.filter { !it.eigen }.map { Angabe(it.t, it.seite, it.haelfte, favorit = it.favorit, aVorn = it.aVorn) }.filter { !it.leer }, Stand(0, 0))
    }

    fun fehlt(z: Punktzeile) = if (z.fehltDavor == 1) "Hier fehlt wohl ein Punkt" else "Hier fehlen wohl ${z.fehltDavor} Punkte"

    /** Der Punkt, der zur Zeit t läuft. */
    fun bei(t: Double): Int = zeilen.indexOfLast { it.punkt.t <= t + 0.3 }

    private fun speichere() {
        val j = JSONObject().put("anfang", anfang?.let { "${it.auf},${it.rueck}" } ?: "?").put("angaben", JSONArray(angaben.map {
            JSONObject().put("t", it.t).put("aufschlag", it.seite.name).put("haelfte", it.haelfte.name).put("gewinner", it.gewinner?.name ?: "")
                .put("zaehlt", it.zaehlt).put("eigen", it.eigen).putOpt("wechsel", it.wechsel).putOpt("zweiter", it.zweiter).putOpt("winner", it.winner).put("favorit", it.favorit).putOpt("aVorn", it.aVorn)
                .putOpt("beginn", it.beginn?.art?.name).putOpt("satzDavor", it.beginn?.davor?.joinToString(","))
        }))
        j.put("spiele", spieleAnfang.joinToString(","))
        namen?.let { j.put("namen", JSONObject().put("a", it.a).put("b", it.b).put("linksA", it.paar.linksA).put("linksB", it.paar.linksB).putOpt("anker", it.anker).put("aVorn", it.aVorn)) }
        val neu = File(datei.path + ".neu")
        neu.writeText(j.toString())
        check(neu.renameTo(datei)) { "Speichern fehlgeschlagen" }
    }

    private fun lies(j: JSONObject) {
        anfang = j.getString("anfang").takeIf { it != "?" }?.split(",")?.let { (a, b) -> Stand(a.toInt(), b.toInt()) }
        fun paar(s: String) = s.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }
        spieleAnfang = paar(j.optString("spiele")) ?: listOf(0, 0)
        val l = j.getJSONArray("angaben")
        angaben = List(l.length()) { i ->
            l.getJSONObject(i).run {
                Angabe(getDouble("t"), Seite.valueOf(getString("aufschlag")), Haelfte.valueOf(getString("haelfte")),
                    getString("gewinner").takeIf { it.isNotEmpty() }?.let { Seite.valueOf(it) }, getBoolean("zaehlt"), getBoolean("eigen"),
                    if (has("wechsel")) getBoolean("wechsel") else null, if (has("zweiter")) getBoolean("zweiter") else null, optBoolean("favorit"), if (has("winner")) getBoolean("winner") else null, if (has("aVorn")) getBoolean("aVorn") else null,
                    Satzbeginn.Art.entries.firstOrNull { it.name == optString("beginn") }?.let { Satzbeginn(it, paar(optString("satzDavor"))) })
            }
        }
        namen = j.optJSONObject("namen")?.run { Spielernamen(paar(this), if (has("anker")) getDouble("anker") else null, getBoolean("aVorn")) }
    }

    /** Bericht mit der Punkteliste, wie sie gerade ist. Die Messdaten-Datei bekommt ihn ohne Namen. */
    fun bericht(mitNamen: Boolean = true): String {
        if (zeilen.isEmpty()) return erg.bericht
        fun name(z: Punktzeile, s: Seite) = if (mitNamen) wer(z, s) else Punktzeile.wer(s)
        val punkte = zeilen.withIndex().joinToString("") { (i, z) ->
            (if (z.fehltDavor > 0) "\n       ${fehlt(z)}" else "") + (if (z.wechsel) "\n       Seitenwechsel" else "") + (z.beginn?.let { "\n       ${it.art.text}, von dir angegeben" } ?: "") + "\n%4d.  %s  %-14s  %s".format(i + 1, uhr(z.punkt.t), z.stand { name(z, it) }, when {
                z.gewertet == null -> if (z.verworfen) "Aufschlag passt nicht zum Spielstand" + (if (z.sicher) "" else " ?") else ""
                z.bestaetigt -> "Punkt ${name(z, z.gewertet!!.gewinner)}, von dir angegeben" + (z.angabe?.winner?.let { if (it) ": Winner" else ": Fehler ${name(z, z.gewertet!!.gewinner.andere)}" } ?: "")
                else -> "Punkt ${name(z, z.gewertet!!.gewinner)}${if (z.sicher) "" else " ?"}, ${if (mitNamen) grund(z) else z.ausgang.grund}"
            })
        }
        val kopf = erg.bericht.substringBefore("\n\n")
        val spieler = reihe.map { it to spieler(it, mitNamen) }
        val je = (saetze.maxOrNull() ?: 0).let { letzter -> if (letzter == 0) "" else (0..letzter).joinToString("") { "\n\n${it + 1}. Satz · " + statistik(it).text(spieler) } }
        return "$kopf\n\nPunkte (Stand nach dem Punkt, Aufschläger zuerst; ? = unsicher):$punkte\n\n" +
            statistik().text(spieler) + je + "\n\nLinkshänder: " +
            reihe.filter { linkshaender[it] }.joinToString { spieler(it, mitNamen) }.ifEmpty { "keiner" } + "\n\n" + erg.bericht.substringAfter("\n\n", "")
    }

    fun alsDatei() = Punktetafel.datei(zeilen)
    fun farben() = Punktetafel.farben(erg.punkte)

    companion object {
        private fun datei(ctx: Context, uri: Uri) = File(File(ctx.filesDir, "wertungen").apply { mkdirs() }, Ergebnis.kennung(uri) + ".json")

        fun uhr(t: Double) = Ergebnis.uhr(t)

        private fun paar(j: JSONObject) = Spielerpaar(j.getString("a"), j.getString("b"), j.optBoolean("linksA"), j.optBoolean("linksB"))

        /** Namen aus einer früheren Auswertung dieses Videos. */
        fun namen(ctx: Context, uri: Uri): Spielerpaar? = runCatching { paar(JSONObject(datei(ctx, uri).readText()).getJSONObject("namen")) }.getOrNull()
    }
}
