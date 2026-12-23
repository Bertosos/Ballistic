package app.ballistic.probe

import android.content.Context
import android.net.Uri
import android.view.Surface

/**
 * Bildgenauer Player: Zeitlupe, Einzelbilder vor und zurück, Sprung zu jedem Bild. Eigener Decoder, weil
 * der MediaPlayer von Android weder jedes Bild trifft noch sagt, welches gerade zu sehen ist.
 */
class Abspieler(
    private val ctx: Context, private val uri: Uri, private val zeiten: LongArray, private val flaeche: Surface,
    private val beiPause: () -> Unit, private val beiFehler: (Throwable) -> Unit,
) {
    private val sperre = Object()
    private var ziel = 0 // gewünschtes Bild; -1 = keines
    private var unterwegs = -1 // Bild, das gerade gesucht wird; -1 = keines
    private var laeuft = false
    private var ende = false
    @Volatile var tempo = 1.0
    @Volatile private var bild = -1 // zuletzt gelesen

    /** Zuletzt an die Anzeige geschicktes Bild. */
    @Volatile var gezeigt = 0; private set

    val spielt get() = synchronized(sperre) { laeuft }

    private val faden = Thread(::schleife, "abspieler").apply { start() }

    fun springe(i: Int) = synchronized(sperre) { ziel = i.coerceIn(0, zeiten.size - 1); sperre.notifyAll() }

    /** Ein Bild vor (+1) oder zurück (-1), hält dabei an. */
    fun schritt(d: Int) = synchronized(sperre) {
        laeuft = false
        // Beim schnellen Tippen vom Bild aus zählen, das gerade erst gesucht wird, sonst geht ein Tipp verloren
        ziel = ((if (ziel >= 0) ziel else if (unterwegs >= 0) unterwegs else bild) + d).coerceIn(0, zeiten.size - 1)
        sperre.notifyAll()
    }

    fun spiele(an: Boolean) = synchronized(sperre) {
        if (an && bild >= zeiten.size - 1) ziel = 0
        laeuft = an
        sperre.notifyAll()
    }

    fun beende() {
        synchronized(sperre) { ende = true; sperre.notifyAll() }
        faden.join(3000)
    }

    private fun nummer(us: Long): Int {
        val k = zeiten.binarySearch(us)
        return if (k >= 0) k else (-k - 1).coerceAtMost(zeiten.size - 1)
    }

    private fun schleife() {
        try {
            Dekoder(ctx, uri, flaeche).use { d -> schleife(d) }
        } catch (t: Throwable) {
            if (!synchronized(sperre) { ende }) beiFehler(t)
        }
    }

    private fun schleife(d: Dekoder) {
        var uhr = 0L // wann das zuletzt gezeigte Bild fällig war (ns)
        while (true) {
            val z: Int
            synchronized(sperre) {
                while (!ende && ziel < 0 && !laeuft) { uhr = 0; sperre.wait() }
                if (ende) return
                z = ziel
                unterwegs = z
                ziel = -1
            }
            if (z >= 0) {
                uhr = 0
                if (z != bild) zeigeGenau(d, z)
                synchronized(sperre) { unterwegs = -1 }
                continue
            }
            val o = d.naechstes()
            if (o < 0) {
                synchronized(sperre) { laeuft = false }
                beiPause()
                continue
            }
            val i = nummer(d.zeitUs)
            val jetzt = System.nanoTime()
            val dauer = ((zeiten[i] - zeiten[maxOf(0, i - 1)]) * 1000 / tempo).toLong()
            uhr = if (uhr == 0L || jetzt - uhr > 200_000_000 + dauer) jetzt else uhr + dauer
            // In Zeitlupe lange warten, aber auf Pause, Sprung oder neues Tempo sofort reagieren
            synchronized(sperre) {
                while (laeuft && ziel < 0 && !ende) {
                    val rest = (uhr - System.nanoTime()) / 1_000_000
                    if (rest <= 0) break
                    sperre.wait(rest)
                }
            }
            // Mehr als 60 Bilder je Sekunde zeigt der Bildschirm kaum: verspätete Bilder überspringen
            val sichtbar = System.nanoTime() - uhr < 12_000_000 || i == zeiten.size - 1
            if (sichtbar) gezeigt = i
            d.zeige(o, sichtbar)
            bild = i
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
