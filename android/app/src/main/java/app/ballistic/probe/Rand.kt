package app.ballistic.probe

import android.os.Build
import android.view.View
import android.view.WindowInsets

/** Inhalt aus Statusleiste, Navigationsleiste und Kameraloch heraushalten: Ab Android 15 zeichnen Apps darunter. */
fun View.haltAbstand() = setOnApplyWindowInsetsListener { v, i ->
    if (Build.VERSION.SDK_INT >= 30) {
        val r = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        v.setPadding(r.left, r.top, r.right, r.bottom)
    } else {
        @Suppress("DEPRECATION")
        v.setPadding(i.systemWindowInsetLeft, i.systemWindowInsetTop, i.systemWindowInsetRight, i.systemWindowInsetBottom)
    }
    i
}
