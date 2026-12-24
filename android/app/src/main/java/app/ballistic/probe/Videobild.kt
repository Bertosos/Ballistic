package app.ballistic.probe

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout

/**
 * Das Video im richtigen Seitenverhältnis mit seinem [Abspieler], darüber die auflage. Der Abspieler lebt so lange wie die
 * Bildfläche. beiBild: Dieses Bild ist jetzt zu sehen.
 */
@SuppressLint("ViewConstructor")
class Videobild(
    ctx: Context, private val e: Ergebnis, auflage: View, private val beiStart: (Abspieler) -> Unit, private val beiBild: (Int) -> Unit,
    private val beiPause: () -> Unit, private val beiFehler: (Throwable) -> Unit,
) : FrameLayout(ctx) {
    val video = TextureView(ctx)
    var spieler: Abspieler? = null; private set
    var nachgezogen = 0; private set // so oft blieb die Anzeige hinter dem Bild zurück (für den Gerätetest)
    private var gemeldet = -1

    private fun melde(i: Int) { gemeldet = i; beiBild(i) }

    init {
        for (v in listOf(video, auflage)) addView(v, LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        video.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, b: Int, h: Int) {
                spieler = Abspieler(ctx, e.uri, e.zeitenUs, Surface(st),
                    beiPause = { post { beiPause() } },
                    // Ersetzt ein Bild das vorige im letzten Moment, meldet Android es nicht mehr: dann hier nachziehen
                    beiRuhe = {
                        video.postDelayed({
                            val p = spieler
                            if (p != null && !p.spielt && gemeldet != p.gezeigt) { nachgezogen++; melde(p.gezeigt) }
                        }, 100)
                    },
                    beiFehler = { post { beiFehler(it) } }).also(beiStart)
            }
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, b: Int, h: Int) = Unit
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean { beende(); return true }
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                // st.timestamp gehört hier noch zum vorigen Bild, deshalb zählt der Abspieler mit
                spieler?.let { melde(it.gezeigt) }
            }
        }
    }

    /** Gibt den Decoder sofort frei. */
    fun beende() {
        spieler?.beende()
        spieler = null
    }

    override fun onMeasure(bm: Int, hm: Int) {
        val b = MeasureSpec.getSize(bm); val h = MeasureSpec.getSize(hm)
        setMeasuredDimension(b, h)
        val m = minOf(b.toFloat() / e.breite, h.toFloat() / e.hoehe)
        for (i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec((m * e.breite).toInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((m * e.hoehe).toInt(), MeasureSpec.EXACTLY),
        )
    }
}
