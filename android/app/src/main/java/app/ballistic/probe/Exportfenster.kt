package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import app.ballistic.kern.Anlass
import app.ballistic.kern.Einschub
import app.ballistic.kern.KnapperBall
import app.ballistic.kern.Kurzplan
import app.ballistic.kern.Kurzszene
import app.ballistic.kern.Kurzvideo
import app.ballistic.kern.Punktfilter
import app.ballistic.kern.Schnellschlag
import app.ballistic.kern.Schnellste
import app.ballistic.kern.Schnitt
import app.ballistic.kern.Schnittfolge
import app.ballistic.kern.Schnittregel
import app.ballistic.kern.Szenenwahl
import app.ballistic.kern.Tafelzeiten
import app.ballistic.kern.Tempowahl
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.KNOPF_ENG
import app.ballistic.probe.Bausteine.auswahl
import app.ballistic.probe.Bausteine.haken
import app.ballistic.probe.Bausteine.karte
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.mehrfach
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Filterwahl.Companion.SCHNELLSTE
import app.ballistic.probe.Filterwahl.Companion.schlagname
import app.ballistic.probe.Filterwahl.Companion.tempo
import java.util.concurrent.FutureTask
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/** Fragt, was vom Video gespeichert wird: ein vorgeschlagenes Kurzvideo, Punkt für Punkt, Schlag für Schlag oder alles. Daneben läuft die [Vorschau]. */
@SuppressLint("SetTextI18n")
object Exportfenster {
    /** teile: null heißt das ganze Video. zusatz: Ende des Dateinamens. titel: siehe [Titelkarte.zu]. */
    class Wahl(val teile: List<ClosedFloatingPointRange<Double>>?, val zusatz: String, val anzeige: Anzeige, val einlagen: List<Einlage>, val titel: List<List<Wischkarte>>)

    private const val PUNKTE = 0
    private const val SCHLAEGE = 1
    private const val GANZ = 2
    private const val KURZ = 3 // steht vorn; die Zahlen sind gespeichert
    private val ARTEN = listOf(KURZ to "Kurzvideo", PUNKTE to "Punkt für Punkt", SCHLAEGE to "Schlag für Schlag", GANZ to "Ganzes Video")

    /** Wie lang ein Kurzvideo höchstens wird [s]; [MATCH]: Match-Highlights, so lang sie werden. */
    private const val MATCH = 0
    private val LAENGEN = listOf(60, 90, 120, MATCH)

    /** Ballspur im Kurzvideo; die Zahlen sind gespeichert. */
    private val SPUREN = listOf("Aus", "In der Zeitlupe", "Immer")

    private const val ALLE = 0
    private const val HIGHLIGHTS = 1
    private const val FILTER = 2

    /** Mehr Tempi passen nicht in die Zeile. */
    private const val MAX_TEMPI = 5

    /** Die Tempi für die Zeile unter den Knöpfen; ~ heißt wie in der Statistik: geschätzt. */
    private fun tempi(s: List<Schnellschlag>) = if (s.isEmpty()) "" else
        " Tempo: " + s.take(MAX_TEMPI).joinToString(", ") { "${if (it.geschaetzt) "~" else ""}${it.kmh.roundToInt()}" } + (if (s.size > MAX_TEMPI) " …" else "") + " km/h."

    /** Für den Dateinamen. */
    private fun name(w: Wertung, f: Punktfilter) = Filterwahl.worte(w, f).joinToString(" ").ifEmpty { "Auswahl" }.take(80)

    private fun merker(ctx: Context) = ctx.getSharedPreferences("export", Context.MODE_PRIVATE)

    /** Alles, was sich in den Einstellungen wählen lässt [s]. weiter: So lange läuft eine Szene nach dem letzten Schlag weiter, siehe [Kurzvideo]. */
    private data class Zeiten(val tafeln: Tafelzeiten, val weiter: Double, val vorspann: Double)

    /** Zur Wahl; die Vorgabe aus [Tafelzeiten] und [Kurzvideo.WEITER] ist jeweils dabei. */
    private val TITELZEITEN = listOf(1.5, 2.0, 2.5, 3.0, 4.0)
    private val STATISTIKZEITEN = listOf(6.0, 10.0, 12.0, 15.0, 20.0)
    private val WEITERZEITEN = listOf(2.0, 3.0, 4.0, 5.0, 6.0, 8.0)
    private val VORSPANNZEITEN = listOf(3.0, 4.0, 5.0, 6.0, 8.0)
    private const val VORSPANN = 5.0

    private fun zeiten(ctx: Context) = merker(ctx).run {
        fun zeit(name: String, wahl: List<Double>, sonst: Double) = getFloat(name, sonst.toFloat()).toDouble().takeIf { it in wahl } ?: sonst
        val tafeln = Tafelzeiten.VORGABE.let { Tafelzeiten(zeit("titelzeit", TITELZEITEN, it.titel), zeit("satzzeit", STATISTIKZEITEN, it.satz), zeit("matchzeit", STATISTIKZEITEN, it.match)) }
        Zeiten(tafeln, zeit("weiter", WEITERZEITEN, Kurzvideo.WEITER), zeit("vorspannzeit", VORSPANNZEITEN, VORSPANN))
    }

    private fun merke(ctx: Context, z: Zeiten) = merker(ctx).edit().putFloat("titelzeit", z.tafeln.titel.toFloat()).putFloat("satzzeit", z.tafeln.satz.toFloat()).putFloat("matchzeit", z.tafeln.match.toFloat())
        .putFloat("weiter", z.weiter.toFloat()).putFloat("vorspannzeit", z.vorspann.toFloat()).apply()

    /** Was selten jemand ändert, steht nicht auf der ersten Seite. */
    private fun einstellungen(ctx: Context, jetzt: Zeiten, geaendert: (Zeiten) -> Unit) = Blatt(ctx, "Einstellungen: Zeiten in Sekunden").apply {
        var z = jetzt
        fun reihe(titel: String, wahl: List<Double>, an: Double, tu: (Double) -> Unit) = inhalt.addView(
            ctx.karte(titel, ctx.auswahl(wahl.map { if (it % 1.0 == 0.0) "${it.toInt()}" else "$it".replace('.', ',') }, wahl.indexOf(an)) { tu(wahl[it]); merke(ctx, z); geaendert(z) }), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = ctx.px(8) },
        )
        reihe("Ende: Sekunden nach dem letzten Schlag", WEITERZEITEN, z.weiter) { z = z.copy(weiter = it) }
        reihe("So lange steht der Vorspann", VORSPANNZEITEN, z.vorspann) { z = z.copy(vorspann = it) }
        reihe("So lange steht ein Titel", TITELZEITEN, z.tafeln.titel) { z = z.copy(tafeln = z.tafeln.copy(titel = it)) }
        reihe("Statistik nach einem Satz", STATISTIKZEITEN, z.tafeln.satz) { z = z.copy(tafeln = z.tafeln.copy(satz = it)) }
        reihe("Statistik am Ende", STATISTIKZEITEN, z.tafeln.match) { z = z.copy(tafeln = z.tafeln.copy(match = it)) }
        hinweis("Die Statistik gibt es in den Match-Highlights. Deine Szenen bleiben, nur die Länge des Videos ändert sich.")
        antwort("Fertig", haupt = true)
        show()
    }

    /** So, wie zuletzt gewählt; gilt auch für „Clip“ in der Punkteliste. */
    fun regel(ctx: Context) = merker(ctx).run { Schnittregel(getInt("vorlauf", 2).toDouble(), getInt("nachlauf", 2).toDouble(), getBoolean("fehlaufschlaege", true)) }

    /** Welche Animationen dazukommen, siehe [Einlage]; gilt auch für „Clip“. Wer einen Ball mit „Beim Speichern dabei“ markiert hat, will ihn auch sehen. */
    fun animationen(ctx: Context, w: Wertung) = merker(ctx).getInt("animationen", Einlage.KEINE).let { if (it == Einlage.KEINE && w.baelle(nurMarkierte = true).isNotEmpty()) Einlage.MARKIERTE else it }

    fun uhr(s: Double) = s.roundToInt().let { "%d:%02d".format(it / 60, it % 60) }

    /** Die große Vorschau schließt sich mit „Zurück“ zuerst selbst. */
    private class Fenster(ctx: Context, gehe: (Bereich) -> Unit) : Bereichsfenster(ctx, Bereich.EXPORT, gehe) {
        lateinit var vorschau: Vorschau

        override fun verdeckt() = vorschau.halte()

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        @SuppressLint("GestureBackNavigation")
        override fun onBackPressed() { if (vorschau.gross) vorschau.gross = false else super.onBackPressed() }
    }

    /** punkt: Nummer des Punkts, der gerade zu sehen ist, oder -1. beiAenderung: Ein Highlight kam dazu oder fiel weg. */
    internal fun zeige(ctx: Context, e: Ergebnis, w: Wertung, bisher: Anzeige, punkt: Int, beiAenderung: () -> Unit = {}, gehe: (Bereich) -> Unit = {}, speichere: (Wahl) -> Unit): Bereichsfenster = with(ctx) {
        val merker = merker(ctx)
        val dialog = Fenster(ctx, gehe)
        dialog.volumeControlStream = AudioManager.STREAM_MUSIC // die Lautstärketasten gelten der Vorschau
        val anzeige = bisher.kopie()
        val gezaehlt = w.zeilen.indices.filter { w.zeilen[it].gewertet != null }
        val gemerkt = w.favoriten // beim Öffnen; wer hier herausfällt, bleibt in der Liste stehen und kann zurück
        fun highlights() = "Highlights ${w.favoriten.size}"
        val hatPunkte = gezaehlt.isNotEmpty()
        var art = if (hatPunkte) merker.getInt("art", PUNKTE) else GANZ
        lateinit var filterwahl: Filterwahl
        val welche = listOfNotNull<Pair<String, () -> List<Int>?>>(
            "Alle ${gezaehlt.size}" to { null }, highlights() to { w.favoriten }, "Filter" to { w.finde(filterwahl.filter()) }, if (punkt >= 0) "Nur Punkt ${punkt + 1}" to { listOf(punkt) } else null,
        )

        var auswahl = 0
        var einzeln: Int? = null // nur diesen Punkt zeigt die Vorschau; gespeichert werden trotzdem alle gewählten
        var spieler: Int? = null
        var schlaege = Schnitt.Schlaege.ALLE
        var schnellste: Int? = null
        var regel = regel(ctx)
        val knappe = w.baelle(nurMarkierte = false).size
        val markierte = w.baelle(nurMarkierte = true).size
        var animationen = animationen(ctx, w)

        // Kurzvideo: Vorschlag des Kerns und was der Nutzer daran geändert hat
        var kurzlaenge = merker.getInt("kurzlaenge", 90).takeIf { it in LAENGEN } ?: 90
        var mitTitel = merker.getBoolean("kurztitel", true)
        var mitLupe = merker.getBoolean("kurzlupe", true)
        var mitStatistik = merker.getBoolean("matchstatistik", true)
        var zeiten = zeiten(ctx)
        fun titel() = if (mitTitel) zeiten.tafeln.titel else 0.0
        var mitVorspann = merker.getBoolean("vorspann", false)
        // Den Tag der Aufnahme zu lesen, dauert bei großen Videos einen Augenblick
        val datum = FutureTask { Vorspann.datum(ctx.applicationContext, e.uri, e.name) }.also { if (w.vorspann == null) thread { it.run() } }
        /** Was der Nutzer eingegeben hat, sonst ein Vorschlag dafür. */
        fun vorspann() = w.vorspann ?: Vorspann(w.namen?.a.orEmpty(), w.namen?.b.orEmpty(), datum.get(), merker.getString("ort", "").orEmpty())
        fun vorspannkarte() = Titelkarte.vorspann(ctx, vorspann(), zeiten.vorspann)
        fun vorspanndauer() = if (mitVorspann) zeiten.vorspann else 0.0
        var spur = anzeige.spur
        var kurzspur = merker.getInt("kurzspur", 1).coerceIn(SPUREN.indices)
        var szenenwahl: List<Szenenwahl>? = null // null: Ein neuer Vorschlag ist fällig. Was der Nutzer ändert, ändert sonst nichts
        var wahllaenge = 0 // Für diese Länge ist er
        val angefasst = HashSet<Anlass>() // Darüber hat der Nutzer selbst entschieden, das gilt auch bei anderer Länge
        var einzelneSzene: Anlass? = null
        // Ebenso für die Match-Highlights, dort je Punkt
        val gewuenschtePunkte = HashMap<Int, Boolean>()
        val langsamePunkte = HashMap<Int, Boolean>()
        var einzelnerPunkt: Int? = null
        var tafel: Int? = null // diese Statistik zeigt die Vorschau; -1: die zum ganzen Match
        var zeigtVorspann = false
        fun nichtsEinzeln() { einzelneSzene = null; einzelnerPunkt = null; tafel = null; zeigtVorspann = false }
        fun neuesKurzvideo() = w.zeilen to Kurzvideo(w.zeilen, e.ball, e.dauer, w.linkshaender, e.fps, w.anfang.spiele, zeiten.weiter)
        var kurz = neuesKurzvideo()
        fun kurzvideo(): Kurzvideo {
            if (kurz.first !== w.zeilen) { kurz = neuesKurzvideo(); wahllaenge = 0 } // Ein Highlight kam dazu oder fiel weg
            return kurz.second
        }
        fun match() = art == KURZ && kurzlaenge == MATCH
        fun wahl(): List<Szenenwahl> {
            val v = kurzvideo()
            if (wahllaenge != kurzlaenge) {
                szenenwahl = v.plane(kurzlaenge - vorspanndauer(), szenenwahl.orEmpty().filter { it.szene.anlass in angefasst }, titel(), mitLupe).auswahl
                wahllaenge = kurzlaenge
            }
            return szenenwahl!!
        }
        fun aendere(a: Anlass, tu: (Szenenwahl) -> Szenenwahl) { szenenwahl = wahl().map { if (it.szene.anlass == a) tu(it) else it }; angefasst += a }
        fun matchplan(punkte: Map<Int, Boolean>, statistik: Boolean) = kurzvideo().planeMatch(punkte, if (statistik) zeiten.tafeln.copy(titel = titel()) else Tafelzeiten(titel()), mitLupe,
            if (animationen == Einlage.KEINE) emptyList() else w.baelle(nurMarkierte = animationen == Einlage.MARKIERTE).map { e.marken.indexOf(it) }, langsamePunkte)
        fun plan(): Kurzplan = if (match()) matchplan(gewuenschtePunkte, mitStatistik) else kurzvideo().stelleZusammen(wahl(), titel())
        /** Nur diese Szene, auch wenn sie nicht dabei ist. */
        fun planEinzeln(s: Kurzszene) = if (match()) matchplan(kurzvideo().match.associate { it.zeile to (it.zeile == s.zeile) }, false) else kurzvideo().stelleZusammen(wahl().filter { it.szene.anlass == s.anlass }.map { it.copy(dabei = true) }, titel())
        /** mitAllem: auch der Vorspann, nicht nur Titel und Statistik. */
        fun karten(p: Kurzplan, mitAllem: Boolean = true) = Titelkarte.zu(ctx, w, p, match(), if (mitAllem && mitVorspann && p.teile.isNotEmpty()) vorspannkarte() else null)
        fun einlagen(p: Kurzplan) = p.zeitlupen.map { (l, nach) -> w.einlage(l, nach) } + p.animationen.map { (stelle, nach) -> w.einlage(e.marken[stelle], nach) }
        fun einlagen() = if (art == KURZ) einlagen(plan()) else w.einlagen(animationen)

        fun teile(punkte: List<Int>? = welche[auswahl].second()) = when (art) {
            PUNKTE -> Schnitt.ohnePausen(w.zeilen, e.ball, e.dauer, regel, punkte)
            SCHLAEGE -> Schnitt.schlaege(w.zeilen, e.ball, e.dauer, regel, spieler, punkte, schlaege, w.linkshaender, schnellste)
            KURZ -> plan().teile
            else -> null
        }
        /** So viele Animationen und Zeitlupen kommen in diesen Teilen des Videos dazu. */
        fun filme(teile: List<ClosedFloatingPointRange<Double>>?) = Schnittfolge.aus(teile, e.fps, e.zeitenUs.size)?.let { f ->
            Einschub.plane(f.teile, einlagen().map { Einschub.Stelle(it.bild, it.nach) }).count { it.bilder == null }
        } ?: 0
        fun schlagname() = schnellste?.let { tempo(w, Tempowahl(schlaege, it)) } ?: schlagname(schlaege)
        fun zusatz() = when {
            art == GANZ -> "ballistic"
            art == KURZ -> if (match()) "Match-Highlights" else "Kurzvideo"
            auswahl == ALLE -> if (art == PUNKTE) "ohne Pausen" else schlagname()
            else -> when (auswahl) { HIGHLIGHTS -> "Highlights"; FILTER -> name(w, filterwahl.filter()); else -> "Punkt ${punkt + 1}" } + if (art == SCHLAEGE) " ${schlagname()}" else ""
        } + if (art == SCHLAEGE && spieler != null) " ${w.spieler(spieler!!)}" else ""

        val stand = text(16f, GRAU, "").apply { gravity = Gravity.CENTER_VERTICAL; maxLines = 5; includeFontPadding = false; setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, TypedValue.COMPLEX_UNIT_SP) }
        val nurTeile = ArrayList<View>() // gilt nicht für das ganze Video
        val nurSchlaege = ArrayList<View>()
        val nurKurz = ArrayList<View>()
        val nichtKurz = ArrayList<View>()
        val nurMatch = ArrayList<View>()
        val nichtMatch = ArrayList<View>() // Teile des Kurzvideos
        var animationswahl: View? = null
        lateinit var speichern: Knopf
        val neben = ArrayList<View>() // macht der großen Vorschau Platz
        lateinit var liste: Highlightliste
        lateinit var kurzliste: Kurzliste
        lateinit var matchliste: Matchliste
        lateinit var vorspannzeile: Szenenzeile
        val spielstand by lazy { w.punktbild(spannend = true) } // In den Highlights soll er nichts verraten
        val vorschau = Vorschau(ctx, e, w, anzeige, beiGross = { gross -> neben.forEach { it.visibility = if (gross) View.GONE else View.VISIBLE } }, beiPunkt = { liste.laeuft = it })
        dialog.vorschau = vorschau

        fun zeichne(weiter: Boolean = false) {
            val sucht = art == PUNKTE || art == SCHLAEGE
            nurTeile.forEach { it.visibility = if (sucht) View.VISIBLE else View.GONE }
            nurKurz.forEach { it.visibility = if (art == KURZ) View.VISIBLE else View.GONE }
            nichtKurz.forEach { it.visibility = if (art == KURZ) View.GONE else View.VISIBLE }
            nurMatch.forEach { it.visibility = if (match()) View.VISIBLE else View.GONE }
            nichtMatch.forEach { it.visibility = if (art == KURZ && !match()) View.VISIBLE else View.GONE }
            animationswahl?.visibility = if (art == KURZ && !match()) View.GONE else View.VISIBLE
            nurSchlaege.forEach { it.visibility = if (art == SCHLAEGE) View.VISIBLE else View.GONE }
            filterwahl.visibility = if (sucht && auswahl == FILTER) View.VISIBLE else View.GONE
            liste.visibility = if (sucht && auswahl == HIGHLIGHTS && gemerkt.isNotEmpty()) View.VISIBLE else View.GONE
            if (liste.visibility == View.GONE) einzeln = null
            filterwahl.mitTempo = art == PUNKTE // sonst sucht schnellste die Schläge selbst aus
            val t = teile()
            val punkte = welche[auswahl].second()
            val schnell = when {
                art == SCHLAEGE && schnellste != null -> Schnellste.finde(w.zeilen, e.ball, schlaege, schnellste!!, spieler, punkte, w.linkshaender)
                art == PUNKTE && auswahl == FILTER -> filterwahl.filter().tempo(w.zeilen, punkte!!, e.ball, w.linkshaender)
                else -> emptyList()
            }
            val bilder = Schnittfolge.aus(t, e.fps, e.zeitenUs.size)
            val lupen = if (art == KURZ) plan().zeitlupen.size else 0
            val filme = filme(t) - lupen
            anzeige.spur = if (art == KURZ) kurzspur == 2 else spur
            anzeige.lupenspur = kurzspur > 0
            anzeige.liste = if (art == KURZ) spielstand else bisher.liste
            val dauer = t?.sumOf { it.endInclusive - it.start } ?: e.dauer
            val leer = t != null && t.isEmpty()
            val plan = if (art == KURZ) plan() else null
            val szene = plan?.auswahl?.map { it.szene }?.firstOrNull { if (match()) it.zeile == einzelnerPunkt else it.anlass == einzelneSzene }
            if (szene == null) { einzelneSzene = null; einzelnerPunkt = null }
            val zuSehen = szene?.let(::planEinzeln) ?: plan
            vorschau.zeige(if (szene != null) Schnittfolge.aus(zuSehen!!.teile, e.fps, e.zeitenUs.size) else einzeln?.let { Schnittfolge.aus(teile(listOf(it)), e.fps, e.zeitenUs.size) } ?: bilder.takeIf { einzeln == null }, weiter,
                if (zuSehen != null) einlagen(zuSehen) else einlagen(), if (zuSehen != null) karten(zuSehen, mitAllem = szene == null) else emptyList())
            val angesehen = if (match()) plan?.tafeln?.firstOrNull { (it.satz ?: -1) == tafel } else null
            if (angesehen == null) tafel = null else { vorschau.halte(); vorschau.tafel = Statistikkarte.fuer(ctx, w, angesehen) }
            if (art == KURZ) {
                if (zeigtVorspann) { vorschau.halte(); vorschau.tafel = vorspannkarte() }
                val was = if (mitVorspann || zeigtVorspann) vorspann() else w.vorspann
                vorspannzeile.zeige("Vorspann", was?.zeile ?: "Wer gegen wen, Datum und Ort", mitVorspann, null, zeigtVorspann)
                zeigtVorspann = false
            }
            if (match()) matchliste.zeige(plan!!, einzelnerPunkt, tafel)
            else if (plan != null) kurzliste.zeige(plan, einzelneSzene, angefasst) { kurzvideo().naechste(plan.auswahl, it) != null }
            if (liste.visibility == View.VISIBLE) liste.zeige(einzeln, gemerkt.filter { filme(teile(listOf(it))) > 0 }.toSet())
            speichern.isEnabled = !leer
            // Genau so lang, wie es die Vorschau zeigt: Im Plan fehlt je Szene ein Bild
            val kurzdauer = if (plan == null || bilder == null) null else Ablauf(ctx, e, bilder.teile, einlagen(plan), karten(plan)).dauer
            speichern.text = if (leer) "Speichern" else "Speichern (${uhr(kurzdauer ?: (dauer + filme * KnapperBall.DAUER))})"
            stand.setTextColor(if (leer) GELB else GRAU)
            stand.text = when {
                leer && plan != null -> if (plan.auswahl.isEmpty()) "In diesem Video gibt es noch keine Punkte dafür." else "Nichts ausgewählt: Setz bei einer Szene den Haken."
                plan != null && match() -> plan.szenen.map { w.saetze[it.zeile] }.distinct().size.let { n -> "${plan.szenen.size} ${if (plan.szenen.size == 1) "Szene" else "Szenen"} aus ${if (n == 1) "einem Satz" else "$n Sätzen"}, in der Reihenfolge des Matches" } + when (plan.tafeln.size) { 0 -> ""; 1 -> ", am Ende die Statistik"; else -> ", nach jedem Satz und am Ende die Statistik" } + "."
                plan != null -> "${plan.szenen.size} ${if (plan.szenen.size == 1) "Szene" else "Szenen"} in der Reihenfolge des Matches${if (!plan.mitTitel) "" else if (plan.teile.size == 1) ", mit Titel davor" else ", mit ${plan.teile.size} Titeln"}." + if (plan.dauer > kurzlaenge + 0.5) " Mit deiner Auswahl länger als ${uhr(kurzlaenge.toDouble())}." else ""
                leer && auswahl == HIGHLIGHTS && gemerkt.isEmpty() -> "Noch kein Highlight. Markiere einen Ballwechsel im Player mit „Highlight“."
                leer && auswahl == HIGHLIGHTS && w.favoriten.isEmpty() -> "Kein Highlight mehr dabei. Mit dem Stern kommt ein Ballwechsel wieder dazu."
                leer -> "Dazu gibt es in diesem Video nichts."
                t == null -> "Das ganze Video, ${uhr(dauer)}."
                else -> (if (auswahl == FILTER) "${punkte!!.size} von ${gezaehlt.size} Punkten${if (w.offen > 0) " (${w.offen} noch unsicher, siehe Punkteliste)" else ""}: " else "") + "${t.size} ${if (t.size == 1) "Abschnitt" else "Abschnitte"}, zusammen ${uhr(dauer)} von ${uhr(e.dauer)}." + tempi(schnell)
            } + if (filme + lupen == 0) { if (animationen == Einlage.KEINE || leer || plan != null) "" else " Ohne Animation: Von den knappen Bällen ist hier keiner dabei." } else " Dazu " + listOfNotNull(
                if (filme == 0) null else if (filme == 1) "eine Animation" else "$filme Animationen", if (lupen == 0) null else if (lupen == 1) "eine Zeitlupe" else "$lupen Zeitlupen",
            ).joinToString(" und ") + " nach dem Ballwechsel."
            if (plan != null && !match() && plan.dauer + vorspanndauer() > kurzlaenge + 0.5) stand.append(" Länger als ${uhr(kurzlaenge.toDouble())} min, weil du es so gewählt hast.")
        }

        /** Nach der Eingabe steht er gleich in der Vorschau. */
        fun frageVorspann(weiter: String = "Fertig", abgebrochen: () -> Unit = {}, danach: () -> Unit = {}) = Vorspann.frage(ctx, vorspann(), weiter, abgebrochen) {
            w.vorspann = it
            merker.edit().putString("ort", it.ort).apply()
            nichtsEinzeln(); zeigtVorspann = true
            zeichne()
            danach()
        }

        val beide = w.reihe.map { w.spieler(it) }
        fun wer(i: Int) = if (i == 0) null else w.reihe[i - 1]
        filterwahl = Filterwahl(ctx, w) { zeichne() }

        val sekunden = listOf("0", "1", "2", "3", "4")
        val inhalt = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), 0, px(4), px(8))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(6), 0, px(6), px(2))
                addView(LinearLayout(ctx).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(text(15f, GRAU, "Wie lang höchstens?").apply { typeface = Schrift.mittel(ctx) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                    addView(knopf("Einstellungen", R.drawable.sym_regler, Art.NACKT) {
                        einstellungen(ctx, zeiten) {
                            val anderesEnde = it.weiter != zeiten.weiter
                            zeiten = it
                            if (anderesEnde) { kurz = neuesKurzvideo(); szenenwahl = szenenwahl?.let { x -> kurz.second.mitDiesemEnde(x) } }
                            zeichne(weiter = true)
                        }
                    }.apply { contentDescription = "Einstellungen: Zeiten für Szenen, Titel und Statistik" }, LinearLayout.LayoutParams(WRAP_CONTENT, px(KNOPF_ENG)))
                })
                addView(auswahl(LAENGEN.map { if (it == MATCH) "Match-Highlights" else uhr(it.toDouble()) + " min" }, LAENGEN.indexOf(kurzlaenge)) { kurzlaenge = LAENGEN[it]; nichtsEinzeln(); zeichne() }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF_ENG)))
            }.also { nurKurz += it })
            vorspannzeile = Szenenzeile(ctx, "Vorspann", spiele = { nichtsEinzeln(); zeigtVorspann = true; zeichne() }, dabei = { an ->
                mitVorspann = an
                nichtsEinzeln()
                zeigtVorspann = an && w.vorspann != null
                // Beim ersten Mal gleich fragen: Der Ort steht nirgends im Video
                if (an && w.vorspann == null) frageVorspann(abgebrochen = { mitVorspann = false; zeichne() })
                zeichne(weiter = true)
            }, langsam = {}, tausche = { frageVorspann() }, tauschname = "Vorspann ändern", tauschbild = R.drawable.sym_stift).apply { tauschbar = true }
            addView(vorspannzeile.also { nurKurz += it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(px(6), px(5), px(6), 0) })
            kurzliste = Kurzliste(ctx, w, spiele = { nichtsEinzeln(); einzelneSzene = it; zeichne(); vorschau.spieleAb() }, dabei = { a, an -> aendere(a) { it.copy(dabei = an) }; zeichne(weiter = true) },
                langsam = { a, an -> aendere(a) { it.copy(langsam = an) }; zeichne(weiter = true) },
                tausche = { a ->
                    kurzvideo().naechste(wahl(), a)?.let { neu ->
                        // Wer die Zeitlupe selbst an- oder ausgeschaltet hat, behält das
                        aendere(a) { it.copy(szene = neu, langsam = neu.lupe != null && if (it.langsam == (mitLupe && it.szene.lohnt)) mitLupe && neu.lohnt else it.langsam) }
                    }
                    einzelneSzene = a
                    zeichne()
                })
            addView(kurzliste.also { nichtMatch += it })
            matchliste = Matchliste(ctx, w, spiele = { nichtsEinzeln(); einzelnerPunkt = it; zeichne(); vorschau.spieleAb() }, dabei = { i, an -> gewuenschtePunkte[i] = an; tafel = null; zeichne(weiter = true) },
                langsam = { i, an -> langsamePunkte[i] = an; tafel = null; zeichne(weiter = true) },
                statistik = { nichtsEinzeln(); tafel = it ?: -1; zeichne() })
            addView(matchliste.also { nurMatch += it })
            addView(haken("Statistik nach jedem Satz und am Ende", mitStatistik) { mitStatistik = it; zeichne() }.also { nurMatch += it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginStart = px(6) })
            addView(haken("Titel vor jeder Szene", mitTitel) { mitTitel = it; zeichne() }.also { nurKurz += it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginStart = px(6) })
            addView(haken("Danach Zeitlupe, wo sie lohnt", mitLupe) { an -> mitLupe = an; langsamePunkte.clear(); szenenwahl = szenenwahl?.let { kurzvideo().mitZeitlupe(it, an) }; zeichne() }.also { nurKurz += it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginStart = px(6) })
            addView(karte("Ballspur", auswahl(SPUREN, kurzspur) { kurzspur = it; zeichne() }).also { nurKurz += it })
            val reihe = auswahl(welche.map { it.first }) { auswahl = it; einzeln = null; zeichne() }.apply { (getChildAt(HIGHLIGHTS) as Knopf).bild = R.drawable.sym_stern }
            addView(karte("Welche Ballwechsel?", reihe).also { nurTeile += it })
            liste = Highlightliste(ctx, w, gemerkt, spiele = { einzeln = it; zeichne(); vorschau.spieleAb() }, stern = { i ->
                w.setzeFavorit(w.zeilen[i], !w.zeilen[i].favorit)
                (reihe.getChildAt(HIGHLIGHTS) as Button).text = highlights()
                zeichne(weiter = true)
                beiAenderung()
            })
            addView(liste)
            addView(karte("Wessen Schläge?", auswahl(listOf("Beide") + beide) { spieler = wer(it); zeichne() }).also { nurSchlaege += it })
            addView(karte("Welche Schläge?", auswahl(Schnitt.Schlaege.entries.map { it.text }) { schlaege = Schnitt.Schlaege.entries[it]; zeichne() }).also { nurSchlaege += it })
            addView(karte("Nur die schnellsten? (nur mit verlässlichem Tempo)", auswahl(SCHNELLSTE.map { it.first }) { schnellste = SCHNELLSTE[it].second; zeichne() }).also { nurSchlaege += it })
            addView(filterwahl)
            addView(karte("Beginn: Sekunden vorher", auswahl(sekunden, regel.vorlauf.toInt()) { regel = regel.copy(vorlauf = it.toDouble()); zeichne() }).also { nurTeile += it })
            addView(karte("Ende: Sekunden danach", auswahl(sekunden, regel.nachlauf.toInt()) { regel = regel.copy(nachlauf = it.toDouble()); zeichne() }).also { nurTeile += it })
            addView(haken("Verpasste erste Aufschläge zeigen", regel.fehlaufschlaege) { regel = regel.copy(fehlaufschlaege = it); zeichne() }.also { nurTeile += it }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginStart = px(6) })
            if (knappe + markierte > 0) addView(karte("Knappe Bälle als Animation zeigen?", auswahl(listOf("Nein", if (knappe == 1) "Den einen" else "Alle $knappe", "Markierte $markierte"), animationen) { animationen = it; zeichne() }.apply { (getChildAt(2) as Knopf).bild = R.drawable.sym_stern }).also { animationswahl = it })
            val einblenden = listOf<Triple<String, Boolean, (Boolean) -> Unit>>(
                Triple("Spielstand", anzeige.stand) { anzeige.stand = it }, Triple("Platzkarte", anzeige.karte) { anzeige.karte = it }, Triple("Ballspur", spur) { spur = it },
                Triple("Platzlinien", anzeige.linien) { anzeige.linien = it }, Triple("In/Out", anzeige.inOut) { anzeige.inOut = it },
            )
            val schalter = mehrfach(einblenden.map { it.first }, { einblenden[it].second }) { i, an -> einblenden[i].third(an); zeichne() }
            nichtKurz += schalter.getChildAt(einblenden.indexOfFirst { it.first == "Ballspur" })
            addView(karte("Einblenden", schalter))
        }
        fun speichereJetzt() {
            merker.edit().putInt("vorlauf", regel.vorlauf.toInt()).putInt("nachlauf", regel.nachlauf.toInt()).putBoolean("fehlaufschlaege", regel.fehlaufschlaege).putInt("animationen", animationen).putInt("kurzlaenge", kurzlaenge).putInt("kurzspur", kurzspur).putBoolean("kurztitel", mitTitel).putBoolean("kurzlupe", mitLupe).putBoolean("matchstatistik", mitStatistik).putBoolean("vorspann", mitVorspann)
                .apply { if (hatPunkte) putInt("art", art) }.apply()
            vorschau.beende()
            dialog.dismiss()
            speichere(Wahl(teile(), zusatz(), anzeige, einlagen(), if (art == KURZ) karten(plan()) else emptyList()))
        }
        speichern = knopf("Speichern", R.drawable.sym_speicher, Art.HAUPT) {
            // Beim nächsten Video ist der Vorspann noch an, aber Ort und Datum hat noch niemand bestätigt
            if (art == KURZ && mitVorspann && w.vorspann == null) frageVorspann("Speichern") { speichereJetzt() } else speichereJetzt()
        }.apply { passendeSchrift(19f) }
        val links = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            if (hatPunkte) addView(auswahl(ARTEN.map { it.second }, ARTEN.indexOfFirst { it.first == art }) { art = ARTEN[it].first; zeichne() }.apply {
                // Gleich breit: Nach Textlänge verteilt bliebe für „Kurzvideo“, das als einziges nicht umbrechen kann, zu wenig
                for (k in 0 until childCount) (getChildAt(k) as Knopf).zweizeilig().let { (it.layoutParams as LinearLayout.LayoutParams).weight = 1f }
            }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF)).apply { setMargins(px(12), px(6), px(10), px(2)) })
            else addView(text(22f, HELL, "Video speichern", fett = true).apply { gravity = Gravity.CENTER_VERTICAL }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF)).apply { setMargins(px(12), px(6), px(10), px(2)) })
            addView(ScrollView(ctx).apply { addView(inhalt) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }.also { neben += it }
        neben += dialog.leiste
        dialog.stelle(links to 1.32f, LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(6), 0, px(8), 0)
            addView(speichern.also { neben += it }, LinearLayout.LayoutParams(MATCH_PARENT, px(KNOPF)).apply { topMargin = px(6); bottomMargin = px(6) })
            addView(vorschau, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(stand.also { neben += it }, LinearLayout.LayoutParams(MATCH_PARENT, px(62)).apply { bottomMargin = px(4) })
        } to 1f)
        zeichne()
        dialog.show()
        dialog
    }
}
