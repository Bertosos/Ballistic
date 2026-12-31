package app.ballistic.probe

import android.app.Activity
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Macht den Bildschirm schwarz, wenn eine Weile niemand tippt. Der erste Tipper macht wieder hell und löst sonst nichts aus.
 * Beim Auswerten bleibt er so an: Ist er ganz aus, zählt Android die App zum Hintergrund und erlaubt ihr meist nur drei der acht
 * Prozessorkerne. Beim Aufnehmen ist es der Übergang, bis er ausgeht.
 * nach: so lange [ms], null: gerade nicht. gewechselt: Es wurde dunkel (true) oder wieder hell.
 */
class Dunkel(private val a: Activity, private val nach: () -> Long? = { nachMs }, private val gewechselt: (Boolean) -> Unit = {}) {
    private val zeile = TextView(a).apply { setTextColor(Color.rgb(90, 90, 90)); textSize = 15f; typeface = Schrift.normal(a); gravity = Gravity.CENTER }
    /** Liegt schwarz über allem anderen. */
    val decke = FrameLayout(a).apply { setBackgroundColor(Color.BLACK); visibility = View.GONE; addView(zeile, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)) }
    val an get() = decke.visibility == View.VISIBLE

    private var ort = 0
    private val verdunkle = object : Runnable {
        override fun run() {
            val ms = nach() ?: return
            if (!a.hasWindowFocus()) { decke.postDelayed(this, ms); return } // etwas anderes liegt davor, zum Beispiel eine Frage von Android
            schalte(true)
            wandere.run()
        }
    }
    /** Dieselben Stellen dauernd zu beleuchten, brennt sich in OLED-Bildschirme ein. */
    private val wandere = object : Runnable {
        override fun run() {
            if (!an) return
            val (x, y) = ORTE[ort++ % ORTE.size]
            zeile.layoutParams = FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, x or y).apply { val r = (40 * a.resources.displayMetrics.density).toInt(); setMargins(r, r, r, r) }
            decke.postDelayed(this, 60_000)
        }
    }

    fun melde(stand: String) { (stand + "\nTippen macht wieder hell").let { if (zeile.text.toString() != it) zeile.text = it } }

    /** Hell, und ohne weitere Berührung nach einer Weile wieder dunkel. */
    fun hell() {
        beende()
        nach()?.let { decke.postDelayed(verdunkle, it) }
    }

    /** Hell, und es bleibt hell. */
    fun beende() {
        decke.removeCallbacks(verdunkle)
        decke.removeCallbacks(wandere)
        if (an) schalte(false)
    }

    /** Im Dunkeln geht keine Berührung weiter: Darunter liegt „Abbrechen“. */
    fun schluckt(e: MotionEvent): Boolean {
        if (!an) return false
        if (e.actionMasked == MotionEvent.ACTION_UP) hell()
        return true
    }

    private fun schalte(dunkel: Boolean) {
        decke.visibility = if (dunkel) View.VISIBLE else View.GONE
        a.window.attributes = a.window.attributes.apply { screenBrightness = if (dunkel) 0f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        if (Build.VERSION.SDK_INT >= 30) a.window.insetsController?.run {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (dunkel) hide(WindowInsets.Type.navigationBars()) else show(WindowInsets.Type.navigationBars())
        }
        gewechselt(dunkel)
    }

    companion object {
        internal var nachMs = 20_000L // der Gerätetest wartet nicht so lange
        private val ORTE = listOf(Gravity.CENTER_HORIZONTAL to Gravity.CENTER_VERTICAL, Gravity.LEFT to Gravity.TOP, Gravity.RIGHT to Gravity.BOTTOM, Gravity.RIGHT to Gravity.TOP, Gravity.LEFT to Gravity.BOTTOM)
    }
}
