package app.ballistic.probe

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.ballistic.probe.Bausteine.GRAU
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.KNOPF
import app.ballistic.probe.Bausteine.knopf
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.Bausteine.zeichenknopf

/** Zeigt die Animation zu einem Aufsprung und blättert durch die knappen Bälle des Videos. */
@SuppressLint("SetTextI18n", "ViewConstructor")
class Ballfenster(ctx: Context, private val e: Ergebnis, private val w: Wertung, erster: Marke) : Dialog(ctx, R.style.Schaltpult_Voll) {
    private val alle = (w.baelle(nurMarkierte = false) + erster).distinct().sortedBy { it.t }
    internal var ball = erster; private set
    private var spieler: Filmspieler? = null
    internal val fertig get() = spieler?.fertig == true

    internal val bild = object : TextureView(ctx) {
        override fun onMeasure(bm: Int, hm: Int) {
            val b = View.MeasureSpec.getSize(bm); val h = View.MeasureSpec.getSize(hm)
            val m = minOf(b.toFloat() / e.breite, h.toFloat() / e.hoehe)
            setMeasuredDimension((m * e.breite).toInt(), (m * e.hoehe).toInt())
        }
    }
    private val titel = ctx.text(21f, HELL, "", fett = true).apply { includeFontPadding = false }
    private val stand = ctx.text(16f, GRAU, "")
    private val hinweis = ctx.text(17f, HELL, "").apply { gravity = Gravity.CENTER; visibility = View.GONE }
    private val zurueck = ctx.zeichenknopf("Voriger knapper Ball", R.drawable.sym_zurueck) { blaettere(-1) }
    private val vor = ctx.zeichenknopf("Nächster knapper Ball", R.drawable.sym_vor) { blaettere(1) }
    private val stern: Knopf = ctx.knopf("Beim Speichern dabei", R.drawable.sym_stern) { w.markiere(ball, !w.markiert(ball)); zeigeStand() }

    init {
        bild.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, b: Int, h: Int) {
                st.setDefaultBufferSize(e.breite, e.hoehe)
                spieler = Filmspieler(ctx, e, Surface(st)) { t ->
                    bild.post {
                        hinweis.text = "Die Animation geht auf diesem Gerät nicht:\n${t.message ?: t}"
                        hinweis.visibility = View.VISIBLE
                    }
                }.also { it.start() }
                spiele()
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, b: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { spieler?.beende(); spieler = null; return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
        setContentView(LinearLayout(ctx).apply {
            setBackgroundColor(Bausteine.TIEF)
            keepScreenOn = true
            haltAbstand()
            addView(FrameLayout(ctx).apply {
                addView(bild, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
                addView(hinweis, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
            }, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Bausteine.FLAECHE)
                setPadding(ctx.px(10), ctx.px(8), ctx.px(10), ctx.px(8))
                addView(titel)
                addView(stand)
                addView(LinearLayout(ctx).apply {
                    isBaselineAligned = false
                    addView(zurueck, LinearLayout.LayoutParams(ctx.px(KNOPF), ctx.px(KNOPF)))
                    addView(ctx.knopf("Nochmal", R.drawable.sym_nochmal, Art.HAUPT) { spiele() }.apply { setPadding(ctx.px(3), 0, ctx.px(3), 0); passendeSchrift() }, LinearLayout.LayoutParams(0, ctx.px(KNOPF), 1f).apply { setMargins(ctx.px(5), 0, ctx.px(5), 0) })
                    addView(vor, LinearLayout.LayoutParams(ctx.px(KNOPF), ctx.px(KNOPF)))
                }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.px(6) })
                addView(stern.apply { setPadding(ctx.px(4), 0, ctx.px(4), 0); passendeSchrift() }, LinearLayout.LayoutParams(MATCH_PARENT, ctx.px(KNOPF)).apply { topMargin = ctx.px(5) })
                addView(ScrollView(ctx).apply { addView(ctx.text(15f, GRAU, "Flug und Aufsprung sind gemessen, der Ring zeigt die Unsicherheit. Form und Größe des Abdrucks sind geschätzt.")) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = ctx.px(8) })
                addView(ctx.knopf("Schließen", art = Art.LINIE) { dismiss() }, LinearLayout.LayoutParams(MATCH_PARENT, ctx.px(KNOPF)).apply { topMargin = ctx.px(5) })
            }, LinearLayout.LayoutParams(ctx.px(212), MATCH_PARENT))
        })
        zeigeStand()
    }

    private fun blaettere(d: Int) {
        ball = alle.getOrNull(alle.indexOf(ball) + d) ?: return
        zeigeStand()
        spiele()
    }

    private fun spiele() { e.film(ball)?.let { spieler?.spiele(it) } }

    private fun zeigeStand() {
        val i = alle.indexOf(ball)
        val punkt = w.bei(ball.t)
        titel.text = if (alle.size > 1) "Knapper Ball ${i + 1} von ${alle.size}" else "Knapper Ball"
        stand.text = listOfNotNull(if (punkt >= 0) "Punkt ${punkt + 1}" else null, Ergebnis.uhr(ball.t)).joinToString(" · ")
        zurueck.isEnabled = i > 0
        vor.isEnabled = i < alle.size - 1
        val an = w.markiert(ball)
        stern.isSelected = an
        stern.bild = if (an) R.drawable.sym_sternvoll else R.drawable.sym_stern
    }
}
