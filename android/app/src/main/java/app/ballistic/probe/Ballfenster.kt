package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.ballistic.kern.KnapperBall
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import java.util.concurrent.Semaphore

/** Zeigt die Animation zu einem Aufsprung und blättert durch die knappen Bälle des Videos. */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Ballfenster(ctx: Context, private val e: Ergebnis, private val w: Wertung, erster: Marke) : Dialog(ctx, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen) {
    private val alle = (w.baelle(nurMarkierte = false) + erster).distinct().sortedBy { it.t }
    internal var ball = erster; private set
    private var maler: Maler? = null

    /** Bis zum Urteil gelaufen und stehen geblieben. */
    @Volatile internal var fertig = false; private set

    internal val bild = object : TextureView(ctx) {
        override fun onMeasure(bm: Int, hm: Int) {
            val b = View.MeasureSpec.getSize(bm); val h = View.MeasureSpec.getSize(hm)
            val m = minOf(b.toFloat() / e.breite, h.toFloat() / e.hoehe)
            setMeasuredDimension((m * e.breite).toInt(), (m * e.hoehe).toInt())
        }
    }
    private val stand = ctx.text(13f, HELL, "")
    private val hinweis = ctx.text(14f, HELL, "").apply { gravity = Gravity.CENTER; visibility = View.GONE }
    private val zurueck = ctx.knopf("⏮") { blaettere(-1) }.apply { contentDescription = "Voriger knapper Ball" }
    private val vor = ctx.knopf("⏭") { blaettere(1) }.apply { contentDescription = "Nächster knapper Ball" }
    private val stern = ctx.knopf("") { w.markiere(ball, !w.markiert(ball)); zeigeStand() }

    init {
        bild.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, b: Int, h: Int) {
                st.setDefaultBufferSize(e.breite, e.hoehe)
                maler = Maler(Surface(st)).also { it.start() }
                spiele()
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, b: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { maler?.beende(); maler = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        setContentView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            keepScreenOn = true
            haltAbstand()
            addView(FrameLayout(ctx).apply {
                addView(bild, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
                addView(hinweis, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
            }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
            addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ctx.px(14), 0, ctx.px(8), 0)
                addView(LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(stand)
                    addView(ctx.text(11f, GRAU, "Flug und Aufsprung sind gemessen, der Ring zeigt die Unsicherheit. Form und Größe des Abdrucks sind geschätzt."))
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                for (k in listOf(zurueck, ctx.knopf("Nochmal") { spiele() }, vor, stern, ctx.knopf("Schließen") { dismiss() })) addView(k)
            })
        })
        zeigeStand()
    }

    private fun blaettere(d: Int) {
        ball = alle.getOrNull(alle.indexOf(ball) + d) ?: return
        zeigeStand()
        spiele()
    }

    private fun spiele() {
        fertig = false
        e.film(ball)?.let { maler?.spiele(it) }
    }

    private fun zeigeStand() {
        val i = alle.indexOf(ball)
        val punkt = w.bei(ball.t)
        stand.text = listOfNotNull(if (alle.size > 1) "${i + 1} von ${alle.size}" else null, if (punkt >= 0) "Punkt ${punkt + 1}" else null, Ergebnis.uhr(ball.t)).joinToString(" · ")
        for ((k, geht) in listOf(zurueck to (i > 0), vor to (i < alle.size - 1))) { k.isEnabled = geht; k.alpha = if (geht) 1f else 0.4f }
        val an = w.markiert(ball)
        stern.text = if (an) "★ Beim Speichern dabei" else "☆ Beim Speichern dabei"
        stern.setTextColor(if (an) GELB else Color.WHITE)
    }

    /** Eigener Thread mit eigenem Decoder, solange das Fenster zu sehen ist. */
    private inner class Maler(private val flaeche: Surface) : Thread("animation") {
        @Volatile private var ende = false
        @Volatile private var wunsch: KnapperBall? = null
        private val wecker = Semaphore(0)

        fun spiele(f: KnapperBall) { wunsch = f; wecker.release() }

        fun beende() {
            ende = true
            wecker.release()
            join(3000)
        }

        override fun run() {
            try {
                Mischer(flaeche, e.breite, e.hoehe, drosseln = false).use { m ->
                    Dekoder(context.applicationContext, e.uri, m.videoFlaeche).use { d ->
                        val film = Ballfilm(e, m, d)
                        while (true) {
                            wecker.acquire()
                            wecker.drainPermits()
                            if (ende) break
                            val f = wunsch ?: continue
                            wunsch = null
                            fertig = false
                            film.beginne(f)
                            val start = SystemClock.elapsedRealtimeNanos()
                            while (!ende && wunsch == null) {
                                val s = (SystemClock.elapsedRealtimeNanos() - start) / 1e9
                                film.male(s)
                                m.zeige((s * 1e6).toLong())
                                if (s >= KnapperBall.DAUER) { fertig = true; break }
                                // Schneller als der Bildschirm muss es nicht sein
                                sleep(maxOf(0L, 15 - (SystemClock.elapsedRealtimeNanos() - start - (s * 1e9).toLong()) / 1_000_000))
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                if (ende) return
                Log.w("Ballfenster", "Animation", t)
                bild.post {
                    hinweis.text = "Die Animation geht auf diesem Gerät nicht:\n${t.message ?: t}"
                    hinweis.visibility = View.VISIBLE
                }
            } finally { flaeche.release() }
        }
    }
}
