package app.ballistic.probe

import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.Surface
import app.ballistic.kern.Schnittfolge
import kotlin.math.abs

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
    private var ziel = 0 // gewünschtes Bild; -1 = keines
    private var unterwegs = -1 // Bild, das gerade gesucht wird; -1 = keines
    private var laeuft = false
    private var ende = false
    private var folge: Schnittfolge? = null // nur diese Ausschnitte abspielen; null: alles
    @Volatile var tempo = 1.0
    @Volatile private var bild = -1 // zuletzt gelesen

    /** Zuletzt an die Anzeige geschicktes Bild. */
    @Volatile var gezeigt = 0; private set

    /** Hört man gerade den Ton? Und wie weit war er dem Bild zuletzt voraus (ms)? */
    @Volatile var tonLaeuft = false; private set
    @Volatile var tonVoraus = 0.0; private set

    val spielt get() = synchronized(sperre) { laeuft }

    /** So lange [s] steht beim Abspielen das erste Bild jedes Ausschnitts still, darüber der Titel; 0: gar nicht. Dann wird beiVorspann gerufen, nicht im Hauptthread. */
    @Volatile var vorspann = 0.0
    @Volatile var beiVorspann: () -> Unit = {}

    /** Seit wann [ns] es steht; 0: noch nicht. */
    @Volatile var vorspannAb = 0L; private set

    private val faden = Thread(::schleife, "abspieler").apply { start() }

    /** Ab jetzt nur diese Ausschnitte abspielen, einen nach dem anderen. Steht danach auf dem ersten Bild. */
    fun zeige(f: Schnittfolge) = synchronized(sperre) { folge = f; laeuft = false; ziel = f.bild(0); sperre.notifyAll() }

    /** Beim Abspielen nur noch diese Ausschnitte zeigen, null: wieder alles. Das Bild bleibt, wo es ist. */
    fun beschraenke(f: Schnittfolge?) = synchronized(sperre) { folge = f; sperre.notifyAll() }

    fun springe(i: Int) = synchronized(sperre) { ziel = i.coerceIn(0, zeiten.size - 1); sperre.notifyAll() }

    /** Ein Bild vor (+1) oder zurück (-1), hält dabei an. */
    fun schritt(d: Int) = synchronized(sperre) { laeuft = false; ruecke(d) }

    /** So viele Bilder vor oder zurück; ein laufendes Video läuft dort weiter. */
    fun ruecke(d: Int) = synchronized(sperre) {
        // Beim schnellen Tippen vom Bild aus zählen, das gerade erst gesucht wird, sonst geht ein Tipp verloren
        ziel = ((if (ziel >= 0) ziel else if (unterwegs >= 0) unterwegs else bild) + d).coerceIn(0, zeiten.size - 1)
        sperre.notifyAll()
    }

    fun spiele(an: Boolean) = synchronized(sperre) {
        if (an && ziel < 0 && nach(bild) < 0) ziel = folge?.bild(0) ?: 0 // am Ende von vorn, außer es wurde gerade woandershin gesprungen
        laeuft = an
        sperre.notifyAll()
    }

    fun beende() {
        synchronized(sperre) { ende = true; sperre.notifyAll() }
        faden.join(3000)
    }

    /** Welches Bild beim Abspielen nach diesem kommt; -1: Schluss. Nur mit [sperre]. */
    private fun nach(i: Int): Int = folge.let { if (it != null) it.nach(i) else if (i >= zeiten.size - 1) -1 else i + 1 }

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
            var z = -1
            val spielt: Boolean
            synchronized(sperre) {
                if (ende) return
                if (ziel >= 0) {
                    z = ziel
                    unterwegs = z
                    ziel = -1
                }
                spielt = laeuft
            }
            if (z >= 0 || !spielt) {
                uhr = 0
                haenger = 0
                vorspannAb = 0
                if (tonLaeuft) mitTon { it.halte() }
            }
            if (z >= 0) {
                if (z != bild) zeigeGenau(d, z)
                synchronized(sperre) { unterwegs = -1 }
                continue
            }
            if (!spielt) {
                beiRuhe()
                mitTon { } // schon öffnen, damit er bei ▶ gleich da ist
                synchronized(sperre) { while (!ende && ziel < 0 && !laeuft) sperre.wait() }
                continue
            }
            if (vorspann > 0 && vorspannAb == 0L && synchronized(sperre) { folge?.teile?.any { it.first == bild } == true }) {
                vorspannAb = System.nanoTime()
                beiVorspann()
                warte(vorspannAb + (vorspann * 1e9).toLong())
                continue
            }
            // Am Ende eines Ausschnitts geht es gleich mit dem nächsten weiter
            var schluss = false
            val sprung = synchronized(sperre) {
                val n = nach(bild)
                if (folge == null || n == bild + 1) false else {
                    if (ziel < 0) { if (n < 0) { laeuft = false; schluss = true } else ziel = n }
                    true
                }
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
            if (tempo != 1.0) {
                if (tonLaeuft) mitTon { it.halte() }
            } else if (!tonLaeuft && haenger < 3) {
                when (mitTon { it.spieleAb(zeiten[i]) }) {
                    true -> { uhr = 0; verschoben = 0 }
                    false -> { mitTon { it.halte() }; haenger = 3; letzterHaenger = System.nanoTime(); uhr = 0 } // kommt nicht in Gang
                    null -> Unit
                }
            }
            val jetzt = System.nanoTime()
            val dauer = ((zeiten[i] - zeiten[maxOf(0, i - 1)]) * 1000 / tempo).toLong()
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
            // Mehr als 60 Bilder je Sekunde zeigt der Bildschirm kaum: verspätete Bilder überspringen
            val sichtbar = System.nanoTime() - uhr < 12_000_000 || synchronized(sperre) { nach(i) } < 0
            if (sichtbar) gezeigt = i
            d.zeige(o, sichtbar)
            bild = i
        }
    }

    /** Bis zu dieser Zeit [ns], in Zeitlupe auch lange, aber auf Pause, Sprung oder neues Tempo sofort reagieren. */
    private fun warte(bis: Long) = synchronized(sperre) {
        while (laeuft && ziel < 0 && !ende) {
            val rest = (bis - System.nanoTime()) / 1_000_000
            if (rest <= 0) break
            sperre.wait(rest)
        }
    }

    private fun zeigeGenau(d: Dekoder, z: Int) {
        // Kurze Wege vorwärts einfach weiterlesen, sonst ab dem Schlüsselbild davor
        if (z <= bild || z > bild + 30 || bild < 0) d.springe(zeiten[z])
        while (true) {
            val o = d.naechstes()
            if (o < 0) return
            val i = nummer(d.zeitUs)
            val da = i >= z
            if (da) gezeigt = i
            d.zeige(o, da)
            bild = i
            if (da) return
        }
    }
}
