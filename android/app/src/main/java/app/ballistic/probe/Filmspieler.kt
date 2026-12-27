package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.TextureView
import app.ballistic.kern.KnapperBall
import java.util.concurrent.Semaphore

/** Spielt Animationen auf diese Fläche, in einem eigenen Thread mit eigenem Decoder. beiEnde: nach jeder. Beide Rückrufe kommen nicht im Hauptthread. */
internal class Filmspieler(private val ctx: Context, private val e: Ergebnis, private val flaeche: Surface, private val beiEnde: () -> Unit = {}, private val beiFehler: (Throwable) -> Unit) : Thread("animation") {
    @Volatile private var schluss = false
    @Volatile private var wunsch: KnapperBall? = null
    private val wecker = Semaphore(0)

    /** So weit [s] ist sie; -1: Noch ist nichts zu sehen. */
    @Volatile var stand = -1.0; private set

    /** Bis zum Urteil gelaufen und stehen geblieben. */
    @Volatile var fertig = false; private set

    fun spiele(f: KnapperBall) { fertig = false; wunsch = f; wecker.release() }

    fun beende() {
        schluss = true
        wecker.release()
        join(3000)
    }

    override fun run() {
        try {
            Mischer(flaeche, e.breite, e.hoehe, drosseln = false).use { m ->
                Dekoder(ctx.applicationContext, e.uri, m.videoFlaeche).use { d ->
                    val film = Ballfilm(e, m, d)
                    while (true) {
                        wecker.acquire()
                        wecker.drainPermits()
                        if (schluss) break
                        val f = wunsch ?: continue
                        wunsch = null
                        fertig = false
                        film.beginne(f)
                        val start = SystemClock.elapsedRealtimeNanos()
                        while (!schluss && wunsch == null) {
                            val s = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
                            film.male(s)
                            m.zeige((s * 1e6).toLong())
                            stand = s
                            if (s >= KnapperBall.DAUER) { fertig = true; beiEnde(); break }
                            // Schneller als der Bildschirm muss es nicht sein
                            sleep(maxOf(0L, 15 - (SystemClock.elapsedRealtimeNanos() - start - (s * 1e9).toLong()) / 1_000_000))
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (schluss) return
            Log.w("Filmspieler", "Animation", t)
            beiFehler(t)
        } finally { flaeche.release() }
    }
}

/** Zeigt eine Animation, solange es im Fenster ist, und bis zu ihrem ersten Bild das, was darunter liegt. beiEnde: Sie ist fertig oder geht nicht. */
@SuppressLint("ViewConstructor")
internal class Filmbild(ctx: Context, private val e: Ergebnis, val einlage: Einlage, private val beiEnde: () -> Unit) : TextureView(ctx), TextureView.SurfaceTextureListener {
    private var spieler: Filmspieler? = null
    val stand get() = spieler?.stand ?: -1.0

    init { isOpaque = false; surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(st: SurfaceTexture, b: Int, h: Int) {
        st.setDefaultBufferSize(e.breite, e.hoehe)
        spieler = Filmspieler(context, e, Surface(st), beiEnde) { beiEnde() }.also { it.start(); it.spiele(einlage.film!!) }
    }
    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, b: Int, h: Int) = Unit
    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { spieler?.beende(); spieler = null; return true }
    override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
}
