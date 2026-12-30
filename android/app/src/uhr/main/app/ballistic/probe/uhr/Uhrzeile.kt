package app.ballistic.probe.uhr

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.TextView
import app.ballistic.probe.Bausteine.GELB
import app.ballistic.probe.Bausteine.GRUEN
import app.ballistic.probe.Bausteine.HELL
import app.ballistic.probe.Bausteine.px
import app.ballistic.probe.Bausteine.symbol
import app.ballistic.probe.Bausteine.text
import app.ballistic.probe.R

/** Für die Seite „Aufnehmen“: Hängt das Handy erst oben, ist es zu spät, nach der Verbindung zu sehen. Wer keine Uhr benutzt, sieht nichts davon. */
internal fun Context.uhrzeile(dienst: Uhrdienst = Uhrdienst.von(this)): TextView = text(16f, HELL, "").apply {
    gravity = Gravity.CENTER_VERTICAL; compoundDrawablePadding = px(10)
    val zeige = {
        val da = dienst.garmin && dienst.uhren.containsValue(true)
        visibility = if (dienst.an) View.VISIBLE else View.GONE
        text = if (da) "Garmin-Uhr verbunden" else "Garmin-Uhr nicht verbunden"
        setCompoundDrawables(context.symbol(R.drawable.punkt, if (da) GRUEN else GELB, 12), null, null, null)
    }
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { dienst.geaendert += zeige; zeige() }
        override fun onViewDetachedFromWindow(v: View) { dienst.geaendert -= zeige }
    })
    zeige()
}
