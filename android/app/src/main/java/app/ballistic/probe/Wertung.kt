package app.ballistic.probe

import android.content.Context
import android.net.Uri
import app.ballistic.kern.Anfangsstand
import app.ballistic.kern.Angabe
import app.ballistic.kern.Haelfte
import app.ballistic.kern.Punktetafel
import app.ballistic.kern.Punktetafel.hatAufschlag
import app.ballistic.kern.Punktfilter
import app.ballistic.kern.Punktvorschlag
import app.ballistic.kern.Punktzeile
import app.ballistic.kern.Schlagart
import app.ballistic.kern.Satzbeginn
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Seite
import app.ballistic.kern.Statistik
import app.ballistic.kern.Tafelstand
import app.ballistic.kern.Uhrteil
import app.ballistic.kern.Zeitlupe
import app.ballistic.kern.rundeGanz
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

    var namen: Spielernamen? = null; private set

    /** Namen sind eingegeben, aber noch niemandem zugeordnet. */
    val ungeklaert get() = namen != null && namen?.anker == null && zeilen.isNotEmpty()

    /** Nach einer neuen Auswertung gibt es Abschnitte, aus denen noch niemand ein Bild zugeordnet hat; gefragt wird danach nur einmal. */
    val neueBilder get() = !ungeklaert && namen != null && gefragtNach != kennung && Spielersuche.abschnitte(zeilen).any { b -> b.none { it.angabe?.vornIstA != null } }
    private val kennung = erg.punkte.map { Math.round(it.t * 10) }.hashCode()
    private var gefragtNach: Int? = null

    /** Gehört den Spielern, nicht den Seiten: Sind die Namen zugeordnet, kommt der erste zuerst, sonst der, der beim ersten Punkt vorn steht. */
    private var beginn = Anfangsstand()

    /** Spielstand beim ersten Punkt des Videos, je Spieler wie bei [Punktzeile.werVorn]. */
    val anfang: Anfangsstand get() = if (a == 1) beginn.umgekehrt else beginn

    /** Welcher Spieler (siehe [Punktzeile.werVorn]) der erste der beiden Namen ist; null: noch nicht zugeordnet. */
    private var a: Int? = null

    /** Was der Nutzer für den Anfang seines Highlight-Videos eingegeben hat; null: noch nichts. */
    var vorspann: Vorspann?
        get() = eingegeben
        set(v) { eingegeben = v; speichere() }
    private var eingegeben: Vorspann? = null

    /** Zeiten [s] der Aufsprünge, deren Animation der Nutzer im gespeicherten Video haben will. */
    private var baelle = emptyList<Double>()

    /** Dateinamen der Bilder, auf denen der Nutzer niemanden erkannt hat. */
    var unklar = emptySet<String>(); private set
    var zeilen = emptyList<Punktzeile>(); private set
    val offen get() = zeilen.count { !it.sicher }

    init {
        val j = runCatching { if (datei.exists()) JSONObject(datei.readText()) else null }.getOrNull()
        runCatching { if (j != null) lies(j)
            angaben = Punktetafel.rette(angaben, erg.punkte) }
        rechne()
        if (j != null && !j.has("beginn")) runCatching { uebernimmAlten(j) }
    }

    private fun rechne() {
        haltAnker()
        zeilen = Punktetafel.zeilen(erg.punkte, angaben, beginn)
        a = if (namen == null) null else Punktetafel.werIstA(zeilen.mapNotNull { z -> z.angabe?.aVorn?.let { z to it } })
    }

    /** Erkennt eine neue Auswertung keinen Punkt mit Bild wieder, gilt für den nächsten, was der Nutzer damals sagte. */
    private fun haltAnker() {
        val n = namen ?: return
        val anker = n.anker ?: return
        fun List<Punktvorschlag>.von(x: Angabe) = firstOrNull { p -> p.seite == x.seite && p.hatAufschlag(x.t, x.seite) }
        if (angaben.any { it.aVorn != null && (it.eigen || erg.punkte.von(it) != null) }) return
        val p = erg.punkte.minByOrNull { abs(it.t - anker) } ?: return
        val schon = angaben.firstOrNull { p.hatAufschlag(it.t, it.seite) }
        angaben = angaben.filter { it !== schon } + (schon ?: Angabe(p.t, p.seite, p.haelfte)).copy(aVorn = n.aVorn)
    }

    private fun aendere(neu: List<Angabe>) {
        angaben = neu
        rechne()
        speichere()
    }

    /** bleibt: Dabei wechselt niemand die Seite. */
    private fun sage(z: Punktzeile, bleibt: Boolean = false, neu: Angabe.() -> Angabe) {
        val alle = angaben.filter { it !== z.angabe } + listOf((z.angabe ?: Angabe(z.punkt.t, z.punkt.seite, z.punkt.haelfte)).neu()).filter { !it.leer }
        aendere(if (bleibt) Punktetafel.ohneTausch(erg.punkte, zeilen, alle, beginn) else alle)
    }

    /**
     * gewinner null und zaehlt: wieder der Vorschlag. Gewann doch der andere, gilt auch nicht mehr, wie der Punkt endete. Auf dem Knopf
     * steht ein Name: Wer dort als Gewinner angetippt wird, bleibt es, auch wenn sich der Spielstand damit ganz anders liest.
     */
    fun setze(z: Punktzeile, gewinner: Seite?, zaehlt: Boolean = true) = sage(z, bleibt = true) {
        copy(gewinner = gewinner, zaehlt = zaehlt, uhr = uhr?.copy(sicher = null), winner = winner.takeIf { gewinner != null && gewinner == z.gewertet?.gewinner }, gesehen = if (gewinner == null) null else istA(z, Seite.VORN))
    }

    /** Endete der Punkt mit einem Winner oder mit einem Fehler des anderen? Damit steht auch der Gewinner fest. null: wie erkannt. */
    fun setzeEnde(z: Punktzeile, winner: Boolean?) = sage(z, bleibt = true) {
        if (winner == null) copy(winner = null) else copy(gewinner = z.gewertet?.gewinner, uhr = uhr?.copy(sicher = null), winner = winner, gesehen = istA(z, Seite.VORN))
    }

    /** istA: Schlägt der erste der beiden Namen auf? null, solange sie nicht zugeordnet sind. */
    fun fuegeHinzu(t: Double, seite: Seite, haelfte: Haelfte, istA: Boolean?) =
        aendere(angaben + Angabe(t, seite, haelfte, eigen = true, aVorn = istA?.let { it == (seite == Seite.VORN) }))

    fun loesche(z: Punktzeile) = aendere(angaben.filter { it !== z.angabe })

    /** Haben die Spieler vor diesem Punkt die Seiten gewechselt? */
    fun setzeWechsel(z: Punktzeile, ja: Boolean) = abHier(z) { copy(wechsel = ja, uhr = uhr?.copy(wechsel = false)) }

    /** Von diesem Punkt an sagt der Nutzer selbst, wie es mit den Seiten weitergeht. Was er dort vorher gesehen hat, gilt nicht mehr. */
    private fun abHier(z: Punktzeile, neu: Angabe.() -> Angabe) {
        val danach = zeilen.filter { it.punkt.t > z.punkt.t }.mapNotNull { it.angabe }
        angaben = angaben.map { a -> if (danach.any { it === a }) a.copy(gesehen = null) else a }.filter { !it.leer }
        sage(z) { copy(gesehen = null).neu() }
        // Vielleicht steht jetzt auch davor jeder woanders
        aendere(angaben.map { a -> if (a.gesehen == null) a else a.copy(gesehen = zeilen.firstOrNull { it.angabe === a }?.let { istA(it, Seite.VORN) }) })
    }

    /** Lief der Punkt mit dem 2. Aufschlag? Etwa nach einem Netzroller stimmt die Zahl der Versuche nicht. */
    fun setzeAufschlag(z: Punktzeile, zweiter: Boolean) = sage(z, bleibt = true) { copy(zweiter = zweiter, uhr = uhr?.copy(zweiter = false)) }

    /** Garmin-Uhr: was der Nutzer bisher sagt, mitsamt dem, was von der Uhr kam (siehe app.ballistic.probe.uhr.Uhrangaben). */
    val alleAngaben: List<Angabe> get() = angaben

    /** Garmin-Uhr: neu gilt statt aller Angaben bisher. anfang: Stand am Anfang wie bei [anfang]; null: bleibt. */
    fun ersetze(neu: List<Angabe>, anfang: Anfangsstand?) { aendere(neu); if (anfang != null) beginneMit(anfang) }

    /** Beginnt mit diesem Punkt ein Satz oder ein Tiebreak? null: wie gezählt. */
    fun setzeBeginn(z: Punktzeile, beginn: Satzbeginn?) = abHier(z) { copy(beginn = beginn) }

    fun setzeFavorit(z: Punktzeile, ja: Boolean) = sage(z) { copy(favorit = ja, uhr = uhr?.copy(stern = false)) }

    /** Eine neue Auswertung kann den Aufsprung ein wenig verschieben. */
    private fun derselbe(t: Double, m: Marke) = abs(t - m.t) < 0.15

    fun markiert(m: Marke) = baelle.any { derselbe(it, m) }

    fun markiere(m: Marke, ja: Boolean) {
        baelle = baelle.filter { !derselbe(it, m) } + if (ja) listOf(m.t) else emptyList()
        speichere()
    }

    /** Alle knappen Bälle des Videos samt den markierten oder nur die markierten; markieren kann man auch andere. */
    fun baelle(nurMarkierte: Boolean): List<Marke> = erg.marken.filter { !nurMarkierte && erg.knapp(it) || erg.film(it) != null && markiert(it) }

    private var knappe: Pair<List<Punktzeile>, List<List<Marke>>>? = null

    /** Knappe Bälle je Punkt. */
    fun knappe(punkt: Int): List<Marke> = (knappe?.takeIf { it.first === zeilen }?.second
        ?: zeilen.indices.map { i -> Schnitt.knappe(zeilen, i, erg.ball).map { erg.marken[it] } }.also { knappe = zeilen to it }).getOrNull(punkt).orEmpty()

    /** Welche Animationen beim Speichern dazukommen sollen und wo; siehe [Exportfenster.animationen]. */
    fun einlagen(wahl: Int): List<Einlage> = if (wahl == Einlage.KEINE) emptyList() else baelle(nurMarkierte = wahl == Einlage.MARKIERTE).map {
        einlage(it, Schnitt.einschub(zeilen, erg.ball, it.t))
    }

    /** Animation zu diesem Aufsprung, frühestens ab nach [s]. */
    fun einlage(m: Marke, nach: Double) = Einlage(erg.film(m)!!, rundeGanz(m.t * erg.fps), rundeGanz(nach * erg.fps))

    /** Zeitlupe, frühestens ab nach [s]. */
    fun einlage(l: Zeitlupe, nach: Double) = Einlage(l, rundeGanz(l.schlag * erg.fps), rundeGanz(nach * erg.fps))

    /** Nummern der als Highlight markierten Punkte. */
    val favoriten get() = zeilen.indices.filter { zeilen[it].favorit }

    /** spannend: Der neue Spielstand steht erst nach dem letzten Schlag da, siehe [Schnitt.spannend]. */
    fun punktbild(spannend: Boolean = false) = Punktbild(Punktetafel.spiele(zeilen), zeilen.map { it.punkt.t }, Punktetafel.aufschlaege(zeilen), if (spannend) spannendeTafel() else tafel(), arten())

    private fun spannendeTafel() = staende().let { s -> s.zip(Schnitt.spannend(zeilen, erg.ball, s)) { stand, ab -> Tafelbild(ab, bild(stand).zeilen) } }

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
        if (alt == null) beginn = anfang
        namen = neu?.let { Spielernamen(it, alt?.anker, alt?.aVorn ?: false) }
        aendere(if (alt == null) angaben.map { it.copy(aVorn = null, gesehen = null) }.filter { !it.leer } else angaben)
    }

    /**
     * Auf Bildern gezeigt: bei welchem Punkt auf welcher Seite, und ist es der erste der beiden Namen? ersetze: Frühere gelten nicht mehr.
     * ringsum: Sie sagen auch etwas über die Punkte dazwischen (siehe [Punktetafel.gesehenNach]).
     */
    fun zeige(bilder: List<Triple<Punktzeile, Seite, Boolean>>, ersetze: Boolean, ringsum: Boolean = true) {
        val n = namen ?: return
        val neu = LinkedHashMap<Punktzeile, Boolean>()
        for ((z, s, istA) in bilder) neu.putIfAbsent(z, istA == (s == Seite.VORN))
        if (neu.isEmpty()) return
        val gesehen = if (!ringsum || a == null) emptyMap() else Punktetafel.gesehenNach(zeilen, zeilen.map { istA(it, Seite.VORN)!! }, neu.mapKeys { (z, _) -> zeilen.indexOf(z) })
        val bleibt = angaben.filter { a -> neu.keys.none { it.angabe === a } }.map { x ->
            x.copy(aVorn = if (ersetze) null else x.aVorn, gesehen = gesehen[zeilen.indexOfFirst { it.angabe === x }] ?: x.gesehen)
        }
        val (z, aVorn) = neu.entries.first()
        if (a == null && Punktetafel.werIstA(neu.toList()) == 1) beginn = beginn.umgekehrt // ab jetzt gehört er dem Namen
        if (ersetze || n.anker == null) namen = Spielernamen(n.paar, z.punkt.t, aVorn)
        aendere((bleibt + neu.map { (q, a) -> (q.angabe ?: Angabe(q.punkt.t, q.punkt.seite, q.punkt.haelfte)).run { copy(aVorn = a, gesehen = if (this.gesehen == null) null else a) } }).filter { !it.leer })
    }

    /** wer (0 oder 1, siehe [Punktzeile.werVorn]) ist der erste der beiden Namen oder der zweite. */
    fun ordneZu(wer: Int, istA: Boolean) {
        val z = zeilen.firstOrNull() ?: return
        zeige(listOf(Triple(z, if (z.werVorn == wer) Seite.VORN else Seite.HINTEN, istA)), ersetze = true)
    }

    /** Bei diesem Punkt stehen die beiden andersherum. Das gilt für das ganze Spiel, denn darin wechselt niemand die Seiten. */
    fun vertausche(z: Punktzeile) {
        val istA = istA(z, Seite.VORN) ?: return
        val g = z.gewertet
        val spiel = if (g == null || g.vorher.tiebreak) listOf(z) else zeilen.filter { it.gewertet?.spiel == g.spiel }
        zeige(spiel.map { Triple(it, Seite.VORN, !istA) }, ersetze = false, ringsum = false)
    }

    /** Je gezeigtem Bild, ob darauf niemand zu erkennen war. */
    fun merkeUnklar(bilder: Map<String, Boolean>) {
        unklar = unklar - bilder.keys + bilder.filterValues { it }.keys
        speichere()
    }

    fun frageErledigt() { gefragtNach = kennung; speichere() }

    /** Ist es der erste der beiden Namen, der bei diesem Punkt auf dieser Seite steht? null: noch nicht zugeordnet. */
    fun istA(z: Punktzeile, s: Seite): Boolean? = a?.let { z.spieler(s) == it }

    /** Welcher Aufschlag zur Zeit t am ehesten fehlt, und ob ihn der erste der beiden Namen schlägt; null: noch nicht zugeordnet. */
    fun fehlender(t: Double): Pair<Punktetafel.Fehlender, Boolean?> {
        val f = Punktetafel.fehlender(zeilen, t)
        return f to a?.let { (f.werVorn == it) == (f.seite == Seite.VORN) }
    }

    /** Name des Spielers auf dieser Seite, sonst "vorn" oder "hinten". */
    fun wer(z: Punktzeile, s: Seite): String = istA(z, s)?.let { if (it) namen!!.a else namen!!.b } ?: Punktzeile.wer(s)

    /** Je Punkt, zu welchem Satz im Video er gehört (ab 0). */
    val saetze: List<Int> get() = Punktetafel.saetze(zeilen, anfang.spiele)

    /** Spiele je Satz, im Match-Tiebreak Punkte, jeweils für beide Spieler (siehe [Punktzeile.werVorn]). Der letzte Satz ist vielleicht noch nicht zu Ende. */
    val satzstaende: List<List<Int>> get() = staende().lastOrNull()?.let { t ->
        val laufend = if (t.matchTiebreak) t.punkte?.map { it.toInt() } else null
        (t.saetze + listOf(laufend ?: t.spiele)).take((saetze.maxOrNull() ?: 0) + 1)
    }.orEmpty()

    /** „1. Satz · Anna 4:3 Ben“ vor diesem Punkt; ohne Namen nur die Zahlen. */
    fun standVor(zeile: Int): String {
        val spiele = spieleVor(zeile) ?: return ""
        return "${saetze[zeile] + 1}. Satz · " + if (a == null) spiele else "${spieler(reihe[0])} $spiele ${spieler(reihe[1])}"
    }

    /** „4:3“: gewonnene Spiele in diesem Satz vor diesem Punkt. */
    fun spieleVor(zeile: Int): String? = staende().firstOrNull { it.zeile == zeile && !it.danach }?.let { t -> reihe.joinToString(":") { "${t.spiele[it]}" } }

    /** satz: ab 0; null: das ganze Video. */
    fun statistik(satz: Int? = null) = Statistik.aus(zeilen, erg.ball, linkshaender, satz?.let { s -> saetze.withIndex().filter { it.value == s }.map { it.index }.toSet() })

    /** Nummern der Punkte, auf die der Filter passt. */
    fun finde(f: Punktfilter): List<Int> = f.finde(zeilen, anfang.spiele, erg.ball, linkshaender)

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
        ?: Punktetafel.tafel(zeilen, anfang.spiele, anfang.vorsprung).also { gemerkt = zeilen to it }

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

    /** So steht es beim ersten Punkt, je Spieler wie bei [Punktzeile.werVorn]. */
    fun beginneMit(s: Anfangsstand) { beginn = if (a == 1) s.umgekehrt else s; aendere(angaben) }

    /** Highlights bleiben, und wer auf den Bildern zu sehen ist. */
    fun verwirf() {
        beginn = Anfangsstand()
        aendere(angaben.filter { !it.eigen }.map { Angabe(it.t, it.seite, it.haelfte, favorit = it.favorit, aVorn = it.aVorn) }.filter { !it.leer })
    }

    fun fehlt(z: Punktzeile) = if (z.fehltDavor == 1) "Hier fehlt wohl ein Punkt" else "Hier fehlen wohl ${z.fehltDavor} Punkte"

    /** Der Punkt, der zur Zeit t läuft. */
    fun bei(t: Double): Int = zeilen.indexOfLast { it.punkt.t <= t + 0.3 }

    private fun speichere() {
        val j = JSONObject().put("angaben", JSONArray(angaben.map {
            JSONObject().put("t", it.t).put("aufschlag", it.seite.name).put("haelfte", it.haelfte.name).put("gewinner", it.gewinner?.name ?: "")
                .put("zaehlt", it.zaehlt).put("eigen", it.eigen).putOpt("wechsel", it.wechsel).putOpt("zweiter", it.zweiter).putOpt("winner", it.winner).put("favorit", it.favorit).putOpt("aVorn", it.aVorn)
                .putOpt("beginn", it.beginn?.art?.name).putOpt("satzDavor", it.beginn?.davor?.joinToString(",")).putOpt("gesehen", it.gesehen).putOpt("uhr", it.uhr?.text)
        }))
        j.put("beginn", beginn.run { JSONObject().putOpt("punkte", punkte?.joinToString(",")).put("spiele", spiele.joinToString(",")).putOpt("vorsprung", vorsprung?.joinToString(",")).put("angegeben", angegeben) })
        j.putOpt("gefragt", gefragtNach)
        if (baelle.isNotEmpty()) j.put("baelle", JSONArray(baelle))
        if (unklar.isNotEmpty()) j.put("unklar", JSONArray(unklar.toList()))
        vorspann?.let { j.put("vorspann", JSONObject().put("a", it.a).put("b", it.b).put("datum", it.datum).put("ort", it.ort)) }
        namen?.let { j.put("namen", JSONObject().put("a", it.a).put("b", it.b).put("linksA", it.paar.linksA).put("linksB", it.paar.linksB).putOpt("anker", it.anker).put("aVorn", it.aVorn)) }
        val neu = File(datei.path + ".neu")
        neu.writeText(j.toString())
        check(neu.renameTo(datei)) { "Speichern fehlgeschlagen" }
    }

    private fun lies(j: JSONObject) {
        j.optJSONObject("beginn")?.run { beginn = Anfangsstand(paar(optString("punkte")), paar(optString("spiele")) ?: listOf(0, 0), paar(optString("vorsprung")), optBoolean("angegeben")) }
        gefragtNach = if (j.has("gefragt")) j.getInt("gefragt") else null
        baelle = j.optJSONArray("baelle")?.let { l -> List(l.length()) { l.getDouble(it) } }.orEmpty()
        unklar = j.optJSONArray("unklar")?.let { l -> List(l.length()) { l.getString(it) } }.orEmpty().toSet()
        val l = j.getJSONArray("angaben")
        angaben = List(l.length()) { i ->
            l.getJSONObject(i).run {
                Angabe(getDouble("t"), Seite.valueOf(getString("aufschlag")), Haelfte.valueOf(getString("haelfte")),
                    getString("gewinner").takeIf { it.isNotEmpty() }?.let { Seite.valueOf(it) }, getBoolean("zaehlt"), getBoolean("eigen"),
                    if (has("wechsel")) getBoolean("wechsel") else null, if (has("zweiter")) getBoolean("zweiter") else null, optBoolean("favorit"), if (has("winner")) getBoolean("winner") else null, if (has("aVorn")) getBoolean("aVorn") else null,
                    Satzbeginn.Art.entries.firstOrNull { it.name == optString("beginn") }?.let { Satzbeginn(it, paar(optString("satzDavor"))) },
                    if (has("gesehen")) getBoolean("gesehen") else null, if (has("uhr")) Uhrteil.aus(getString("uhr")) else null)
            }
        }
        eingegeben = j.optJSONObject("vorspann")?.run { Vorspann(getString("a"), getString("b"), getString("datum"), getString("ort")) }
        namen = j.optJSONObject("namen")?.run { Spielernamen(paar(this), if (has("anker")) getDouble("anker") else null, getBoolean("aVorn")) }
    }

    private fun paar(s: String) = s.split(",").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 }

    /** Bis 0.24 stand hier der Aufschläger zuerst, und die Spiele waren schon damals je Spieler gezählt. */
    private fun uebernimmAlten(j: JSONObject) {
        val erster = zeilen.firstOrNull { it.gewertet != null } ?: return
        val punkte = paar(j.optString("anfang"))?.let { if (erster.spieler(erster.punkt.seite) == 0) it else it.reversed() }
        val alt = Anfangsstand(punkte, paar(j.optString("spiele")) ?: listOf(0, 0), angegeben = punkte != null && punkte.any { it > 0 })
        if (alt != Anfangsstand()) { beginn = if (a == 1) alt.umgekehrt else alt; rechne() }
    }

    /** Bericht mit der Punkteliste, wie sie gerade ist. Die Messdaten-Datei bekommt ihn ohne Namen. */
    fun bericht(mitNamen: Boolean = true): String {
        if (zeilen.isEmpty()) return erg.bericht
        fun name(z: Punktzeile, s: Seite) = if (mitNamen) wer(z, s) else Punktzeile.wer(s)
        val punkte = zeilen.withIndex().joinToString("") { (i, z) ->
            (if (z.fehltDavor > 0) "\n       ${fehlt(z)}" else "") + (if (z.wechsel) "\n       Seitenwechsel" else "") + (z.beginn?.let { "\n       ${it.art.text}, von dir angegeben" } ?: "") + "\n%4d.  %s  %-14s  %s".format(i + 1, uhr(z.punkt.t), z.stand { name(z, it) }, when {
                z.gewertet == null -> if (z.verworfen) "Aufschlag passt nicht zum Spielstand" + (if (z.sicher) "" else " ?") else ""
                z.bestaetigt -> "Punkt ${name(z, z.gewertet!!.gewinner)}, ${when (z.angabe?.uhr?.sicher) { null -> "von dir angegeben"; true -> "von der Uhr"; false -> "von der Uhr ?" }}" + (z.angabe?.winner?.let { if (it) ": Winner" else ": Fehler ${name(z, z.gewertet!!.gewinner.andere)}" } ?: "")
                else -> "Punkt ${name(z, z.gewertet!!.gewinner)}${if (z.sicher) "" else " ?"}, ${if (mitNamen) grund(z) else z.ausgang.grund}"
            })
        }
        val kopf = erg.bericht.substringBefore("\n\n")
        val spieler = reihe.map { it to spieler(it, mitNamen) }
        val je = (saetze.maxOrNull() ?: 0).let { letzter -> if (letzter == 0) "" else (0..letzter).joinToString("") { "\n\n${it + 1}. Satz · " + statistik(it).text(spieler) } }
        return "$kopf\n\n" + (if (anfang == Anfangsstand()) "" else "Stand am Anfang (${reihe.joinToString(" : ") { spieler(it, mitNamen) }}): ${Anfangsfrage.kurz(this)}\n\n") + "Punkte (Stand nach dem Punkt, Aufschläger zuerst; ? = unsicher):$punkte\n\n" +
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
