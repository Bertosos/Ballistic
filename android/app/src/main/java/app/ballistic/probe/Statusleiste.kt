package app.ballistic.probe

import android.app.Activity
import android.content.ComponentCallbacks
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.WindowInsets

/**
 * Stellt man die Schriftgröße oder das Design des Handys um, baut Android seine Statusleiste neu auf. Öffnet man gleich danach den Player,
 * hält Android sie für ausgeblendet und zeichnet sie trotzdem weiter, über „Zurück“ und „Filter“ (gemessen im Emulator mit Android 16).
 * Noch einmal ausblenden bewirkt dann nichts, erst einblenden und gleich wieder ausblenden.
 */
internal object Statusleiste {
    private const val NEU = ActivityInfo.CONFIG_FONT_SCALE or ActivityInfo.CONFIG_DENSITY or ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_LOCALE or ActivityInfo.CONFIG_LAYOUT_DIRECTION
    private const val FRISCH_MS = 15_000L
    private val NACH_MS = listOf(1000L, 3000L) // so lange braucht sie, bis sie wieder steht

    private var bisher: Configuration? = null
    private var geaendert = -FRISCH_MS

    /** Ab jetzt merken, wann sich die Einstellungen geändert haben, auch wenn gerade kein Fenster offen ist. */
    fun beobachte(ctx: Context) {
        if (bisher != null) return
        val app = ctx.applicationContext
        bisher = Configuration(app.resources.configuration)
        app.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(neu: Configuration) {
                if (neu.diff(bisher) and NEU != 0) geaendert = SystemClock.elapsedRealtime()
                bisher = Configuration(neu)
            }
            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = Unit
        })
    }

    /** Das Fenster ist gerade nach vorn gekommen und soll ohne Statusleiste sein. */
    fun raeumeWeg(a: Activity) {
        if (Build.VERSION.SDK_INT < 30 || SystemClock.elapsedRealtime() - geaendert > FRISCH_MS) return
        for (ms in NACH_MS) a.window.decorView.postDelayed({
            if (!a.isDestroyed && a.hasWindowFocus()) a.window.insetsController?.run { show(WindowInsets.Type.statusBars()); hide(WindowInsets.Type.statusBars()) }
        }, ms)
    }
}
