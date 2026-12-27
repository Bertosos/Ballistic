package app.ballistic.probe

import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.Surface
import app.ballistic.kern.Schnittfolge
import kotlin.math.abs

/**
 * Was der [Abspieler] der Reihe nach zeigt; dieselben Bilder dürfen mehrmals vorkommen. tempo: 1 wie aufgenommen, kleiner ist Zeitlupe.
 * halte: Vorher steht das erste Bild still, für jeden Eintrag so lange [s]; null: bis jemand [Abspieler.weiter] ruft.
 */
class Strecke(val bilder: IntRange, val tempo: Double = 1.0, val halte: List<Double?> = emptyList())

/** Ein Bild in der wievielten [Strecke]; 0, wenn es keine gibt. */
class Ort(val strecke: Int, val bild: Int)

/** Der wievielte Halt einer [Strecke] dran ist und seit wann [ns]; ab = 0: Er hat noch nicht begonnen. nr = Anzahl der Halte: alle vorbei. */
class Halt(val nr: Int, val ab: Long)

/**
 * Bildgenauer Player: Zeitlupe, Einzelbilder vor und zurück, Sprung zu jedem Bild. Eigener Decoder, weil
 * der MediaPlayer von Android weder jedes Bild trifft noch sagt, welches gerade zu sehen ist. Ton gibt es bei
 * normalem Tempo ([Begleitton]); in Zeitlupe wäre er nur ein Brummen. beiRuhe: Das zuletzt geschickte Bild bleibt stehen.
 */
class Abspieler(
    private val ctx: Context, private val uri: Uri, private val zeiten: LongArray, private val flaeche: Surface,
    private val beiPause: () -> Unit, private val beiRuhe: () -> Unit, private val beiFehler: (Throwable) -> Unit,
) {
    private val sperre = Object()
    private var ziel: Ort? = Ort(0, 0) // gewünschtes Bild
    private var unterwegs: Ort? = null // das gerade gesucht wird
    private var laeuft = false
    private var ende = false
    private var genug = false // Der Halt ohne feste Dauer ist zu Ende
    private var strecken: List<Strecke>? = null // nur das abspielen; null: alles
    private var nr = 0 // in dieser Strecke
    @Volatile var tempo = 1.0
    @Volatile private var bild = -1 // zuletzt gelesen

    /** Zuletzt an die Anzeige geschicktes Bild. */
    @Volatile var ort = Ort(0, 0); private set
    val gezeigt get() = ort.bild

    /** Hört man gerade den Ton? Und wie weit war er dem Bild zuletzt voraus (ms)? */
    @Volatile var tonLaeuft = false; private set
    @Volatile var tonVoraus = 0.0; private set

    val spielt get() = synchronized(sperre) { laeuft }

    /** Was vor der jetzigen Strecke steht. */
    @Volatile var halt = Halt(0, 0); private set

    /** Ein Halt begann oder ging zu Ende, oder dasselbe Bild gehört jetzt zu einer anderen Strecke. Nicht im Hauptthread. */
    @Volatile var beiWechsel: () -> Unit = {}

    private val faden = Thread(::schleife, "abspieler").apply { start() }

    /** Ab jetzt nur das abspielen, eins nach dem anderen. Steht danach auf dem ersten Bild. */
    fun zeige(s: List<Strecke>) = synchronized(sperre) { strecken = s; laeuft = false; geheZu(Ort(0, s[0].bilder.first)) }

    /** Ab jetzt nur das abspielen. Ist das Bild in der Strecke von dort zu sehen, bleibt es, wo es ist, sonst geht es dorthin. */
    fun beschraenke(s: List<Strecke>, dort: Ort) = synchronized(sperre) {
        strecken = s
        nr = dort.strecke
        if (ziel != null || unterwegs != null || bild !in s[nr].bilder) geheZu(dort) else ort = Ort(nr, ort.bild)
    }

    /** Beim Abspielen nur noch diese Ausschnitte zeigen, null: wieder alles. Das Bild bleibt, wo es ist. */
    fun beschraenke(f: Schnittfolge?) = synchronized(sperre) {
        strecken = f?.teile?.map { Strecke(it) }
        nr = strecke(bild)
        ziel = ziel?.let { Ort(strecke(it.bild), it.bild) }
        sperre.notifyAll()
    }

    /** Die mit diesem Bild; liegt es dazwischen, die nächste. Nur mit [sperre] und wenn sie aufsteigend geordnet sind. */
    private fun strecke(i: Int) = strecken?.let { s -> s.indexOfFirst { i <= it.bilder.last }.let { if (it < 0) s.size - 1 else it } } ?: 0

    private fun geheZu(o: Ort) { ziel = o; sperre.notifyAll() }

    fun springe(i: Int) = synchronized(sperre) { i.coerceIn(0, zeiten.size - 1).let { geheZu(Ort(strecke(it), it)) } }

    fun springe(o: Ort) = synchronized(sperre) { geheZu(o) }

    /** Ein Bild vor (+1) oder zurück (-1), hält dabei an. */
    fun schritt(d: Int) = synchronized(sperre) { laeuft = false; ruecke(d) }

    /** So viele Bilder vor oder zurück; ein laufendes Video läuft dort weiter. Beim schnellen Tippen zählt das Bild, das gerade erst gesucht wird, sonst geht ein Tipp verloren. */
    fun ruecke(d: Int) = synchronized(sperre) { springe(((ziel ?: unterwegs)?.bild ?: bild) + d) }

    fun spiele(an: Boolean) = synchronized(sperre) {
        // Am Ende von vorn, außer es wurde gerade woandershin gesprungen
        if (an && ziel == null && offen() == null && nach(Ort(nr, bild)) == null) ziel = Ort(0, strecken?.first()?.bilder?.first ?: 0)
        laeuft = an
        sperre.notifyAll()
    }

    /** Der Halt ohne feste Dauer ist zu Ende. */
    fun weiter() = synchronized(sperre) { genug = true; sperre.notifyAll() }

    fun beende() {
        synchronized(sperre) { ende = true; sperre.notifyAll() }
        faden.join(3000)
    }

    /** Was beim Abspielen danach kommt; null: Schluss. Nur mit [sperre]. */
    private fun nach(o: Ort): Ort? {
        val s = strecken ?: return if (o.bild >= zeiten.size - 1) null else Ort(0, o.bild + 1)
        val jetzt = s[o.strecke].bilder
        return if (o.bild < jetzt.last) Ort(o.strecke, maxOf(o.bild + 1, jetzt.first)) else s.getOrNull(o.strecke + 1)?.let { Ort(o.strecke + 1, it.bilder.first) }
    }

    /** Die Strecke, wenn vor ihr noch etwas steht. Nur mit [sperre]. */
    private fun offen() = strecken?.get(nr)?.takeIf { bild == it.bilder.first && halt.nr < it.halte.size }

    private fun nummer(us: Long): Int {
        val k = zeiten.binarySearch(us)
        return if (k >= 0) k else (-k - 1).coerceAtMost(zeiten.size - 1)
    }

    private fun schleife() {
        try {
            Dekoder(ctx, uri, flaeche).use { d ->
                try { schleife(d) } finally { tonLaeuft = false; ton?.close() }
            }
        } catch (t: Throwable) {
            if (!synchronized(sperre) { ende }) beiFehler(t)
        }
    }

    private var ton: Begleitton? = null // nur im eigenen Thread
    private var tonGesucht = false

    /** Der Ton darf das Abspielen nie verhindern: Klemmt er, läuft das Bild allein weiter. */
    private fun <T> mitTon(tu: (Begleitton) -> T): T? {
        if (!tonGesucht) { tonGesucht = true; ton = Begleitton.oeffne(ctx, uri) }
        val wert = try {
            ton?.let(tu)
        } catch (t: RuntimeException) {
            Log.w("Abspieler", "Ton aufgegeben", t)
            ton?.close()
            ton = null
            null
        }
        tonLaeuft = ton?.an == true
        return wert
    }

    private fun schleife(d: Dekoder) {
        var uhr = 0L // wann das zuletzt gezeigte Bild fällig war (ns)
        var verschoben = 0L // so weit hat der Ton die Uhr seit seinem Start verstellt (ns)
        var haenger = 0 // so oft liefen Bild und Ton zuletzt auseinander
        var letzterHaenger = 0L

        while (true) {
            var z: Ort? = null
            val spielt: Boolean
            val offen: Strecke?
            synchronized(sperre) {
                if (ende) return
                ziel?.let {
                    z = it
                    unterwegs = it
                    ziel = null
                    nr = it.strecke
                    halt = Halt(0, 0)
                }
                spielt = laeuft
                offen = offen()
            }
            if (z != null || !spielt || offen != null) {
                uhr = 0
                haenger = 0
                if (tonLaeuft) mitTon { it.halte() }
            }
            z?.let {
                if (it.bild != bild) zeigeGenau(d, it) else { ort = it; beiWechsel() }
                synchronized(sperre) { unterwegs = null }
            }
            if (z != null) continue
            if (!spielt) {
                beiRuhe()
                mitTon { } // schon öffnen, damit er bei ▶ gleich da ist
                synchronized(sperre) { while (!ende && ziel == null && !laeuft) sperre.wait() }
                continue
            }
            if (offen != null) {
                val n = halt.nr; val ab = System.nanoTime(); val dauer = offen.halte[n]
                synchronized(sperre) { genug = false }
                halt = Halt(n, ab)
                beiWechsel()
                val vorbei = warte(if (dauer == null) Long.MAX_VALUE else ab + (dauer * 1e9).toLong())
                halt = if (vorbei) Halt(n + 1, 0) else Halt(0, 0)
                beiWechsel()
                continue
            }
            // Am Ende einer Strecke geht es gleich mit der nächsten weiter
            var schluss = false
            val langsam: Double
            val sprung = synchronized(sperre) {
                val n = nach(Ort(nr, bild))
                val springt = strecken != null && n?.bild != bild + 1
                if (springt) { if (ziel == null) { if (n == null) { laeuft = false; schluss = true } else ziel = n } }
                else if (n != null && n.strecke != nr) { nr = n.strecke; halt = Halt(0, 0) }
                langsam = tempo * (strecken?.get(nr)?.tempo ?: 1.0)
                springt
            }
            if (schluss) beiPause()
            if (sprung) continue
            val o = d.naechstes()
            if (o < 0) {
                synchronized(sperre) { laeuft = false }
                beiPause()
                continue
            }
            val i = nummer(d.zeitUs)
            if (langsam != 1.0) {
                if (tonLaeuft) mitTon { it.halte() }
            } else if (!tonLaeuft && haenger < 3) {
                when (mitTon { it.spieleAb(zeiten[i]) }) {
                    true -> { uhr = 0; verschoben = 0 }
                    false -> { mitTon { it.halte() }; haenger = 3; letzterHaenger = System.nanoTime(); uhr = 0 } // kommt nicht in Gang
                    null -> Unit
                }
            }
            val jetzt = System.nanoTime()
            val dauer = ((zeiten[i] - zeiten[maxOf(0, i - 1)]) * 1000 / langsam).toLong()
            uhr = if (uhr == 0L || jetzt - uhr > 200_000_000 + dauer) jetzt else uhr + dauer
            var takt = if (tonLaeuft) mitTon { it.faellig(zeiten[i]) } else null
            if (takt != null) {
                // Die Tonuhr springt in ganzen ms, deshalb sanft folgen. Sie stellt das Bild nur nach und bremst es nie: Steht
                // sie, geht sie falsch oder kommt das Bild nicht mit, setzt der Ton neu an; hilft das nicht, bleibt er bis zur
                // nächsten Pause aus.
                val schub = (takt - uhr) / 8
                if (abs(verschoben + schub) > 250_000_000 || abs(takt - uhr) > 500_000_000) {
                    mitTon { it.halte() }
                    haenger = if (jetzt - letzterHaenger > 10_000_000_000) 1 else haenger + 1
                    letzterHaenger = jetzt
                    takt = null
                } else {
                    uhr += schub
                    verschoben += schub
                }
            }
            warte(uhr)
            if (takt != null) tonVoraus = (System.nanoTime() - takt) / 1e6
            // Mehr als 60 Bilder je Sekunde zeigt der Bildschirm kaum: verspätete Bilder überspringen, nur nicht das letzte einer Strecke
            val hier = synchronized(sperre) { Ort(nr, i) }
            val sichtbar = System.nanoTime() - uhr < 12_000_000 || synchronized(sperre) { nach(hier) }?.strecke != hier.strecke
            if (sichtbar) ort = hier
            d.zeige(o, sichtbar)
            bild = i
        }
    }

    /** Bis zu dieser Zeit [ns], in Zeitlupe auch lange, aber auf Pause, Sprung oder neues Tempo sofort reagieren. false: Es ging früher weiter. */
    private fun warte(bis: Long): Boolean = synchronized(sperre) {
        while (laeuft && ziel == null && !ende) {
            val rest = (bis - System.nanoTime()) / 1_000_000
            if (rest <= 0 || bis == Long.MAX_VALUE && genug) return true
            sperre.wait(rest)
        }
        false
    }

    private fun zeigeGenau(d: Dekoder, o: Ort) {
        val z = o.bild
        // Kurze Wege vorwärts einfach weiterlesen, sonst ab dem Schlüsselbild davor
        if (z <= bild || z > bild + 30 || bild < 0) d.springe(zeiten[z])
        while (true) {
            val p = d.naechstes()
            if (p < 0) return
            val i = nummer(d.zeitUs)
            val da = i >= z
            if (da) ort = Ort(o.strecke, i)
            d.zeige(p, da)
            bild = i
            if (da) return
        }
    }
}
